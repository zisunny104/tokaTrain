package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.event.block.BlockPlaceEvent;
import cn.nukkit.event.entity.EntityExplodeEvent;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.level.Level;
import cn.nukkit.math.Vector3;
import cn.nukkit.network.protocol.types.AuthInputAction;
import cn.nukkit.utils.Config;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Cars standing as real blocks, one set at a time while they are being tried out. A set shown by entities can drive off:
 * its blocks are taken away, the rails put back, and the entities and whoever sits in them move along the line. It is then
 * in one of two states: running, or halted, which is at a stand anywhere on the line, still as entities, free to get off
 * and board. Only parking, where the line lets it stand, builds the blocks again. The floor takes the place of the rail
 * under the middle; everything else goes into free space, and ground already beside the rail is left as the floor there.
 * Where the cars stand and which rails they took is written down before the first block is set, to put everything back.
 */
final class StandingCar implements Listener {
    enum Result { FULL, NO_BACK, OK, EXISTS, NONE, NO_STRAIGHT, NOT_FREE, NOT_LOADED, SHORT_STATION, NO_ENTITY, MOVING, NOT_SHELL, NO_SEAT, NOT_MOVING, NO_STOP, END, TURNED, NOT_PARKED, PARKED, BOOM, NO_DOORS }

    private record Rail(int id, int data) {}

    private record Place(String world, Track.Pos origin, Track.Side heading, int cars, boolean shell) {}

    private final Main plugin;
    private final File file;
    private Place place;
    /** Open doors: 1 the left ones, 2 the right ones. */
    private int open;
    /** @param car for a {@link CarModel#JOINT} the car behind the place it covers */
    private record Skin(CarModel entity, int car, boolean backward, boolean joint, int variant) {}

    /** Somebody aboard a moving set: where the seat is in which car, forward of its middle and right of the way. */
    private record Rider(CarSeat seat, Player player, int car, double forward, double right) {}

    /** Where the middle of each car was last worked out to be, and for what. */
    private CarPath.Pose[] poses = new CarPath.Pose[0];
    private Drive coupledDrive;
    private double coupledAt;
    private int coupledSize;
    private final java.util.List<Skin> skins = new java.util.ArrayList<>();
    private final java.util.List<Rider> riders = new java.util.ArrayList<>();
    /** The run of a set that has driven off; its blocks are not there while this is set. */
    private Drive drive;
    private cn.nukkit.scheduler.TaskHandler running;
    /** Why a halted set stands: braked, end, noDriver, noStop, noRoom or notLoaded. */
    private String reason = "braked";
    /** Set while a running set waits for the chunk ahead. */
    private boolean waiting;
    /** Set when some entity of a halted set could not be made, its chunk not being loaded. */
    private boolean incomplete;
    /** Who sat in the driver's chair last, to be given it back when boarding a halted set. */
    private String lastDriver = "";
    /** Who has the state of the train at the top of the screen. */
    private final java.util.Set<Player> shown = new java.util.HashSet<>();
    private final TopBar topBar;
    private final java.util.List<CarSeat> seats = new java.util.ArrayList<>();
    /** Counts the door changes, so that doors somebody else has moved since are not shut by an earlier click. */
    private final int[] doorChange = new int[9];
    private final Map<String, Integer> clicked = new HashMap<>();
    /** Read back as on its way when the server stopped: the blocks have to be built again where it left from. */
    private boolean away;

    /** What an administrator reads about a set, without being anywhere near it. */
    record Summary(String model, int cars, String world, int x, int y, int z, String state) {}

    Summary summary() {
        Track.Pos at = drive == null ? place.origin() : drive.head();
        String model = place.shell() ? settings().name() : plugin.text("set.plain");
        String state = drive != null ? plugin.text(running != null ? "set.running" : "set.halted")
                : plugin.text(open == 0 ? "set.parked" : "set.parkedOpen");
        return new Summary(model, place.cars(), place.world(), at.x(), at.y(), at.z(), state);
    }

    /** Loads the ground a set stands on, so that it can be worked with nobody near; false when that cannot be done. */
    boolean load() {
        Level level = level();
        if (level == null) return false;
        for (Track.Pos pos : cells.keySet())
            if (!level.loadChunk(pos.x() >> 4, pos.z() >> 4, false)) return false;
        return true;
    }

    boolean exists() {
        return place != null;
    }

    private boolean own(cn.nukkit.entity.Entity riding) {
        return riding instanceof CarSeat seat && seat.car == this;
    }

    /** How far the set is, squared: below 0 for somebody in it, the largest number for another world. */
    double distance(Player player) {
        if (own(player.riding)) return -1;
        Level level = level();
        if (level == null || player.level != level) return Double.MAX_VALUE;
        double nearest = Double.MAX_VALUE;
        if (drive != null) {
            for (Skin skin : skins) nearest = Math.min(nearest, player.distanceSquared(skin.entity()));
        }
        if (nearest < Double.MAX_VALUE) return nearest;
        Track.Side heading = place.heading();
        for (int i = 0; i < place.cars(); i++) {
            int middle = i * body.length + body.length / 2;
            nearest = Math.min(nearest, player.distanceSquared(new Vector3(place.origin().x() + heading.dx * middle + 0.5,
                    place.origin().y() + 1, place.origin().z() + heading.dz * middle + 0.5)));
        }
        return nearest;
    }

    /** Whether the set is on its way, which is when nobody gets up. */
    boolean held() {
        return drive != null && running != null;
    }

    /** Whether it is at a stand on the line without being parked. */
    boolean halted() {
        return drive != null && running == null;
    }

    /** Whether it stands as blocks. */
    boolean resting() {
        return place != null && drive == null;
    }

    /** Whether the driver's keys have reached the server since setting off, for the log. */
    private boolean keysSeen;
    private static final String[] DESK = {"left", "right", "both", "close", "depart", "leave", "turn", "ends"},
            RUNNING = {"emergency", "stop", "keep"}, HALTED = {"depart", "park", "back", "leave"};
    /** Hotbar slots, counted from 0, each with one job: park, the lever, the doors, the window, change ends, emergency. */
    private static final int PARK_SLOT = 0, BRAKE = 1, NEUTRAL = 2, POWER = 3, LEFT_DOORS = 4, RIGHT_DOORS = 5, DESK_SLOT = 6,
            TURN_SLOT = 7, EMERGENCY_SLOT = 8;
    /** How many ticks a slot has to stay picked before it acts; the emergency brake does not wait as long. */
    private static final int DWELL = 20, EMERGENCY_DWELL = 6;
    /** Who each desk form that is open belongs to. */
    private final Map<Integer, Desk> desks = new HashMap<>();

    private record Desk(String player, String[] buttons) {}
    /** The blocks of the standing car by position. */
    private final Map<Track.Pos, CarLayout.Cell> cells = new HashMap<>();
    /** The rails the floor stands in for, to be put back. */
    private final Map<Track.Pos, Rail> taken = new HashMap<>();

    private String packUuid = "";
    private String modelId = "standard";
    private TrainModels.Model activeModel;

    private CarBody body = CarBody.STANDARD;

    void model(String id) {
        modelId = id;
        packUuid = plugin.models().resolve(id).identity().uuid().toString();
        body = plugin.models().resolve(id).body();
    }

    boolean packPresent() { return !place.shell() || available(); }

    private boolean available() {
        var model = plugin.models().entries().get(modelId);
        return model != null && model.identity().uuid().toString().equalsIgnoreCase(packUuid) && CarModel.available(model.entity());
    }

    private boolean passengerSeat(CarLayout.Cell cell) {
        if (!CarLayout.bench(cell)) return false;
        int along = cell.x() * place.heading().dx + cell.z() * place.heading().dz;
        return settings().availableRow(along % body.length);
    }

    private TrainModels.Model settings() {
        return place.shell() ? plugin.models().resolve(modelId) : TrainModels.STANDARD;
    }

    /**
     * Whether there is a driver's place at both ends: on every set of two cars or more, whose last car is turned
     * about, and on a single one unless its model has one end only.
     */
    boolean doubleCab() {
        return place != null && place.shell() && (place.cars() > 1 || !Boolean.FALSE.equals(settings().doubleCab()));
    }

    StandingCar(Main plugin, File file) {
        this.plugin = plugin;
        this.file = file;
        this.topBar = new TopBar(plugin);
        if (!file.exists()) return;
        Config config = new Config(file, Config.YAML);
        if (!config.exists("world")) return;
        // Cars written down without a format stood one block higher.
        int y = config.getInt("y") + (config.getInt("format", 1) < 2 ? 1 : 0);
        if (config.getBoolean("shell", false)) body = CarBody.parse(config.getString("body", "standard"));
        modelId = config.getString("model", "standard");
        packUuid = config.getString("pack-uuid", "");
        for (var candidate : plugin.models().entries().values()) {
            String uuid = candidate.identity().uuid().toString();
            if (packUuid.isEmpty() ? candidate.id().equals(modelId) : uuid.equalsIgnoreCase(packUuid)) {
                packUuid = uuid;
                modelId = candidate.id();
                break;
            }
        }
        remember(new Place(config.getString("world"), new Track.Pos(config.getInt("x"), y, config.getInt("z")),
                Track.Side.valueOf(config.getString("heading")), config.getInt("cars", 1), config.getBoolean("shell", false)));
        if (!controls().doors()) remember(place);
        open = controls().doors() ? config.getInt("doors", 0) : 0;
        away = config.getBoolean("away", false);
        for (String text : config.getStringList("kept")) cells.remove(position(text.split(",")));
        for (String text : config.getStringList("rails")) {
            String[] part = text.split(",");
            taken.put(position(part), new Rail(Integer.parseInt(part[3]), Integer.parseInt(part[4])));
        }
    }

    private static Track.Pos position(String[] part) {
        return new Track.Pos(Integer.parseInt(part[0]), Integer.parseInt(part[1]), Integer.parseInt(part[2]));
    }

    private static String text(Track.Pos pos) {
        return pos.x() + "," + pos.y() + "," + pos.z();
    }

    private void remember(Place next) {
        place = next;
        cells.clear();
        taken.clear();
        if (next == null) return;
        for (CarLayout.Cell cell : CarLayout.cells(next.heading(), next.cars(), body, doubleCab()))
            // Under an entity the same places are filled, with blocks that cannot be seen, and the way through is lit.
            cells.put(new Track.Pos(next.origin().x() + cell.x(), next.origin().y() + cell.y(), next.origin().z() + cell.z()),
                    next.shell() ? unseen(next.heading(), cell) : cell);
    }

    private CarLayout.Cell unseen(Track.Side heading, CarLayout.Cell cell) {
        // Below a window the wall is one block, which nobody gets over under a roof two blocks up: the window is left open,
        // out of the way of aiming and looking out.
        if (CarLayout.window(cell) || Math.abs(cell.side()) == 1 && !controls().doors()) return new CarLayout.Cell(cell.x(), cell.y(), cell.z(), 0, 0, 0);
        if (cell.id() != 0) return new CarLayout.Cell(cell.x(), cell.y(), cell.z(), Block.BARRIER, 0, cell.side());
        // An entity gives no light: every fourth block of the way through has an unseen light at head height.
        int along = cell.x() * heading.dx + cell.z() * heading.dz;
        return cell.y() == 2 && along % 4 == 2 ? new CarLayout.Cell(cell.x(), cell.y(), cell.z(), Block.LIGHT_BLOCK, 15, 0) : cell;
    }

    private void write() {
        Config config = new Config(file, Config.YAML);
        var all = new java.util.LinkedHashMap<String, Object>();
        // A set on its way is written down where it left from: should the server stop, it stands there again.
        if (place != null) {
            all.put("world", place.world());
            all.put("x", place.origin().x());
            all.put("y", place.origin().y());
            all.put("z", place.origin().z());
            all.put("heading", place.heading().name());
            all.put("cars", place.cars());
            all.put("format", 2);
            all.put("shell", place.shell());
            if (place.shell()) {
                all.put("model", modelId);
                if (!packUuid.isEmpty()) all.put("pack-uuid", packUuid);
                all.put("body", body.id);
            }
        }
        if (place != null && drive != null) all.put("away", true);
        else if (place != null) {
            all.put("doors", open);
            all.put("kept", CarLayout.cells(place.heading(), place.cars(), body, doubleCab()).stream()
                    .map(c -> new Track.Pos(place.origin().x() + c.x(), place.origin().y() + c.y(), place.origin().z() + c.z()))
                    .filter(pos -> !cells.containsKey(pos)).map(StandingCar::text).toList());
            all.put("rails", taken.entrySet().stream().map(e -> text(e.getKey()) + "," + e.getValue().id() + "," + e.getValue().data()).toList());
        }
        config.setAll(all);
        config.save();
    }

    private static boolean loaded(Level level, Iterable<Track.Pos> positions) {
        for (Track.Pos pos : positions) if (level.getChunkIfLoaded(pos.x() >> 4, pos.z() >> 4) == null) return false;
        return true;
    }

    private static Vector3 at(Track.Pos pos) {
        return new Vector3(pos.x(), pos.y(), pos.z());
    }

    /**
     * Builds the cars running the way the player looks: in the middle of the station when the player stands on its
     * powered rails and stations are on, else starting at the player's feet. A station shorter than the set does not
     * stop it; SHORT_STATION says the cars were placed and reach past it.
     */
    Result place(Player player, int cars, boolean shell) {
        if (place != null) return Result.EXISTS;
        if (shell && (!CarModel.registered() || !available())) return Result.NO_ENTITY;
        Level level = player.getLevel();
        Track.Side heading = Signs.facing(player.getYaw());
        var origin = new Track.Pos(player.getFloorX(), player.getFloorY(), player.getFloorZ());
        var rails = Trains.rails(level);
        int straight = heading.dz != 0 ? 0 : 1;
        int length = body.length * cars;
        boolean stations = shell ? plugin.getConfig().getBoolean("car-stations", false) : plugin.getConfig().getBoolean("powered-rails", true);
        var station = stations ? Track.stretch(rails, pos -> level.getBlockIdAt(pos.x(), pos.y(), pos.z()) == Block.POWERED_RAIL, origin)
                : java.util.List.<Track.Pos>of();
        if (!station.isEmpty()) {
            // The run is ordered toward higher x or z; count from the end the cars start at.
            Track.Pos first = station.get(heading.dx + heading.dz > 0 ? 0 : station.size() - 1);
            int spare = Math.floorDiv(station.size() - length, 2);
            origin = new Track.Pos(first.x() + heading.dx * spare, first.y(), first.z() + heading.dz * spare);
        }
        for (int along = 0; along < length; along++) {
            int shape = rails.shape(origin.x() + heading.dx * along, origin.y(), origin.z() + heading.dz * along);
            if (shape != straight) return Result.NO_STRAIGHT;
        }
        remember(new Place(level.getFolderName(), origin, heading, cars, shell));
        open = 0;
        Result blocked = !loaded(level, cells.keySet()) ? Result.NOT_LOADED : survey(level, origin, heading);
        if (blocked != null) {
            remember(null);
            return blocked;
        }
        write();
        cells.forEach((pos, cell) -> {
            if (cell.id() != 0) level.setBlock(at(pos), Block.get(cell.id(), cell.data()), true, false);
        });
        // Whoever stood on a rail that is now floor is lifted onto it.
        for (Player other : level.getPlayers().values())
            if (taken.containsKey(new Track.Pos(other.getFloorX(), other.getFloorY(), other.getFloorZ()))) other.teleport(other.add(0, 1, 0));
        refresh();
        return !station.isEmpty() && station.size() < length ? Result.SHORT_STATION : Result.OK;
    }

    /**
     * Sorts out what is in the way: rails under the middle are noted to be taken, other floor blocks that are there
     * already are left out of the car. Returns NOT_FREE for anything else, null when it can be built.
     */
    private Result survey(Level level, Track.Pos origin, Track.Side heading) {
        for (var it = cells.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            Track.Pos pos = entry.getKey();
            int id = level.getBlockIdAt(pos.x(), pos.y(), pos.z());
            if (id == Block.AIR) continue;
            if (pos.y() != origin.y()) return Result.NOT_FREE;
            boolean middle = heading.dz != 0 ? pos.x() == origin.x() : pos.z() == origin.z();
            if (cn.nukkit.utils.Rail.isRailBlock(id)) {
                if (!middle) return Result.NOT_FREE;
                taken.put(pos, new Rail(id, level.getBlockDataAt(pos.x(), pos.y(), pos.z())));
            } else {
                it.remove();
            }
        }
        return null;
    }

    private Level level() {
        return place == null ? null : plugin.getServer().getLevelByName(place.world());
    }

    /**
     * Opens or closes doors: -1 left, 1 right (as seen in the direction the cars were set down), an end door of
     * {@link CarLayout}, or 0 for both sides when opening and every door when shutting.
     */
    Result doors(int side, boolean open) {
        if (!controls().doors() || (Math.abs(side)>1 && !controls().actions().isEmpty())) return Result.NO_DOORS;
        Level level = level();
        if (level == null) return Result.NONE;
        if (drive != null) return running != null ? Result.MOVING : Result.NOT_PARKED;
        if (!loaded(level, cells.keySet())) return Result.NOT_LOADED;
        cells.forEach((pos, cell) -> {
            if (!CarLayout.reaches(side, open, cell.side())) return;
            int now = level.getBlockIdAt(pos.x(), pos.y(), pos.z());
            if (open && now == cell.id()) level.setBlock(at(pos), Block.get(Block.AIR), true, false);
            if (!open && now == Block.AIR) level.setBlock(at(pos), Block.get(cell.id(), cell.data()), true, false);
        });
        int bits = side != 0 ? CarLayout.doorBit(side) : open ? 3 : 15;
        this.open = open ? this.open | bits : this.open & ~bits;
        for (int bit = 1; bit < doorChange.length; bit <<= 1)
            if ((bits & bit) != 0) doorChange[bit]++;
        write();
        reshape();
        refresh();
        return Result.OK;
    }

    /** Takes the car away; a block somebody changed in the meantime is left as it is. */
    Result remove() {
        Level level = level();
        if (level == null) return Result.NONE;
        for (Track.Pos pos : cells.keySet())
            if (!level.loadChunk(pos.x() >> 4, pos.z() >> 4, false)) return Result.NOT_LOADED;
        discard();
        clearBlocks(level);
        remember(null);
        write();
        hide();
        seats.forEach(seat -> {
            if (!seat.closed) seat.close();
        });
        seats.clear();
        return Result.OK;
    }

    /** The equipment of this set that a click on one of its blocks switches, or null. */
    private String deviceAt(Track.Pos pos) {
        if (!place.shell() || controls().actions().isEmpty()) return null;
        Track.Side heading = place.heading(), right = CarLayout.right(heading);
        int dx = pos.x() - place.origin().x(), dz = pos.z() - place.origin().z();
        int step = dx * heading.dx + dz * heading.dz, car = step / body.length, along = step % body.length;
        // The cars behind the first are drawn turned about.
        String device = CarLayout.equipment(car == 0 ? along : body.length - 1 - along, pos.y() - place.origin().y(),
                dx * right.dx + dz * right.dz, body.length);
        return device != null && controls().actions().contains(device) ? device : null;
    }

    /** The two blocks of the way into the head cab, on a set whose model has a partition there. */
    private java.util.List<Track.Pos> cabDoorway() {
        if (place == null || !place.shell() || !controls().doors()) return java.util.List.of();
        int x = place.origin().x() + place.heading().dx * 2, z = place.origin().z() + place.heading().dz * 2;
        return java.util.List.of(new Track.Pos(x, place.origin().y() + 1, z), new Track.Pos(x, place.origin().y() + 2, z));
    }

    /** Whether the cab is locked: somebody sits at the desk. */
    private boolean cabLocked() {
        return drive == null && seats.stream().anyMatch(seat -> !seat.closed && seat.driver);
    }

    /** Whether a block of the set lies in the cab, behind its door. */
    private boolean inCab(Track.Pos pos) {
        int along = (pos.x() - place.origin().x()) * place.heading().dx + (pos.z() - place.origin().z()) * place.heading().dz;
        return !cabDoorway().isEmpty() && along <= 2;
    }

    /** Shuts the cab door behind a driver and opens it when the desk is left. */
    private void cabDoor(Level level) {
        if (level == null) return;
        boolean shut = cabLocked();
        for (Track.Pos pos : cabDoorway()) {
            if (level.getChunkIfLoaded(pos.x() >> 4, pos.z() >> 4) == null) continue;
            int now = level.getBlockIdAt(pos.x(), pos.y(), pos.z());
            // Redstone turns the trapdoor flat; it is stood up again.
            boolean moved = now == Block.IRON_TRAPDOOR
                    && level.getBlockDataAt(pos.x(), pos.y(), pos.z()) != CarLayout.cabDoor(place.heading());
            if (shut && (now == Block.AIR || moved))
                level.setBlock(at(pos), Block.get(Block.IRON_TRAPDOOR, CarLayout.cabDoor(place.heading())), true, false);
            else if (!shut && drive == null && now == Block.IRON_TRAPDOOR)
                level.setBlock(at(pos), Block.get(Block.AIR), true, false);
        }
    }

    private void clearBlocks(Level level) {
        for (Track.Pos pos : cabDoorway())
            if (level.getBlockIdAt(pos.x(), pos.y(), pos.z()) == Block.IRON_TRAPDOOR)
                level.setBlock(at(pos), Block.get(Block.AIR), true, false);
        cells.forEach((pos, cell) -> {
            int now = level.getBlockIdAt(pos.x(), pos.y(), pos.z());
            // A car stood up by an older version still has barriers where this one leaves room.
            if (cell.id() != 0 ? now == cell.id() : place.shell() && now == Block.BARRIER)
                level.setBlock(at(pos), Block.get(Block.AIR), true, false);
        });
        taken.forEach((pos, rail) -> {
            if (level.getBlockIdAt(pos.x(), pos.y(), pos.z()) == Block.AIR)
                level.setBlock(at(pos), Block.get(rail.id(), rail.data()), true, false);
        });
    }

    /**
     * Keeps a line at the top of the screen of everybody aboard, saying what the train is doing, and for the driver the
     * state and the keys above the hotbar.
     */
    private void status() {
        Level level = level();
        var aboard = new java.util.HashSet<Player>();
        if (level != null) {
            for (Player player : level.getPlayers().values())
                if (own(player.riding) && !player.riding.closed || drive == null && inside(player)) aboard.add(player);
        }
        boolean bar = plugin.getConfig().getBoolean("status-bar", true);
        shown.removeIf(player -> {
            if (bar && aboard.contains(player)) return false;
            if (player.isOnline()) topBar.remove(player);
            return true;
        });
        if (aboard.isEmpty()) return;
        // Door bit 1 is the side on the right of somebody facing the head, bit 2 the left one.
        String text = plugin.text(drive == null ? new String[]{"status.closed", "status.openRight", "status.openLeft", "status.openBoth"}[open & 3]
                : running == null ? "status.halted" : drive.stopping() ? "status.stopping" : "status.driving");
        if (drive == null && !controls().doors()) text = plugin.text("equipment.parked");
        if (equipment.limit()<80) text += " · "+equipment.limit()+" km/h";
        if (drive == null && (open & 12) != 0) text += plugin.text("status.openEnd");
        // Blocks a tick, said as kilometres an hour with a block for a metre.
        if (drive != null) text += " §f" + Math.round(drive.speed * 20 * 3.6) + " km/h";
        // The top is about the train, the line above the hotbar about driving it.
        for (Player player : aboard) {
            if (bar) {
                topBar.show(player, text);
                shown.add(player);
            }
            if (player.riding instanceof CarSeat seat && seat.car == this && seat.driver)
                plugin.deskLine(player, plugin.text("status.driver") + " " + deskState(seat) + "\n" + keys("line.keys"));
        }
    }

    /** What the driver reads about the set right now. */
    private String deskState(CarSeat seat) {
        if (drive == null) return plugin.text("line.parked");
        if (running == null) return plugin.text("line.halted", plugin.text("why." + reason));
        String text = seat.emergency ? plugin.text("status.emergency")
                : plugin.text(seat.notch < 0 ? "status.brake" : seat.notch > 0 ? "status.power" : "status.coast");
        if (drive.asked()) text += " " + plugin.text("line.parking");
        if (waiting) text += " " + plugin.text("line.waiting");
        int left = drive.remaining();
        if (left >= 0) text += " " + plugin.text("line.remaining", left);
        return text;
    }

    /** For when the plugin goes: nothing keeps moving and nobody stays held. */
    void shutdown() {
        shown.forEach(player -> {
            if (player.isOnline()) topBar.remove(player);
        });
        shown.clear();
        discard();
        hide();
        seats.forEach(seat -> {
            if (!seat.closed) seat.close();
        });
        seats.clear();
    }

    /** Drops the run altogether. */
    private void discard() {
        stopTask();
        drive = null;
        riders.clear();
    }

    private void stopTask() {
        if (running != null) running.cancel();
        running = null;
        waiting = false;
    }

    private static float yaw(Track.Side side) {
        return switch (side) {
            case SOUTH -> 0;
            case WEST -> 90;
            case NORTH -> 180;
            case EAST -> 270;
        };
    }

    /**
     * Puts the entities on cars that have them and are missing theirs, after a restart or once the chunk is loaded
     * again: one in the middle of each car, and an end piece on each outer end of the set,
     * the front being the end the cars were set down from.
     */
    void refresh() {
        if (place.shell() && !available() && drive == null) return;
        status();
        Level level = level();
        if (level == null) return;
        if (drive != null) {
            // A running set moves its own; a halted one has to be given them back after its chunk was away.
            if (running == null) redress(level);
            return;
        }
        if (away && !restore(level)) return;
        cabDoor(level);
        if (!place.shell() || !CarModel.registered()) return;
        boolean lost = skins.isEmpty() || skins.stream().anyMatch(skin -> skin.entity().closed);
        if (!lost && !incomplete) return;
        Track.Side heading = place.heading();
        var positions = new Vector3[place.cars()];
        boolean all = true;
        for (int i = 0; i < place.cars(); i++) {
            int middle = i * body.length + body.length / 2;
            positions[i] = new Vector3(place.origin().x() + heading.dx * middle + 0.5, place.origin().y() + 1,
                    place.origin().z() + heading.dz * middle + 0.5);
            if (level.getChunkIfLoaded(positions[i].getFloorX() >> 4, positions[i].getFloorZ() >> 4) == null) all = false;
        }
        // Not over and over while part of it stays unloaded.
        if (!lost && !all) return;
        hide();
        for (int i = 0; i < place.cars(); i++)
            if (level.getChunkIfLoaded(positions[i].getFloorX() >> 4, positions[i].getFloorZ() >> 4) != null) dress(level, positions[i], i);
        incomplete = !all;
    }

    private Vector3 onLine(int car) {
        CarPath.Pose pose = poseOf(car);
        return new Vector3(pose.x(), pose.y() + 1, pose.z());
    }

    private void redress(Level level) {
        boolean lost = skins.isEmpty() || skins.stream().anyMatch(skin -> skin.entity().closed);
        if (!lost && !incomplete) return;
        boolean all = true;
        for (int i = 0; i < place.cars(); i++) {
            Vector3 position = onLine(i);
            if (level.getChunkIfLoaded(position.getFloorX() >> 4, position.getFloorZ() >> 4) == null) all = false;
        }
        // Not over and over while part of it stays unloaded.
        if (!lost && !all) return;
        hide();
        for (int i = 0; i < place.cars(); i++) {
            Vector3 position = onLine(i);
            if (level.getChunkIfLoaded(position.getFloorX() >> 4, position.getFloorZ() >> 4) != null) dress(level, position, i);
        }
        incomplete = !all;
        moveSkins();
    }

    private void dress(Level level, Vector3 position, int car) {
        if (car > 0) {
            skin(level, position, car, false, CarModel.JOINT);
            // It is made where the car is, which is loaded, and then moved to its place.
            Skin joint = skins.get(skins.size() - 1);
            if (drive == null) {
                Track.Side heading = place.heading();
                double along = car * body.length - 0.5;
                carry(joint.entity(), place.origin().x() + heading.dx * along + 0.5, place.origin().y() + 1,
                        place.origin().z() + heading.dz * along + 0.5, joint.entity().yaw);
            }
        }
        // The head car looks toward the head, which swaps which of its sides the door bits mean.
        if (car == 0) skin(level, position, car, true, CarModel.HEAD);
        else skin(level, position, car, false, car == place.cars() - 1 && doubleCab() ? CarModel.HEAD : 0);
        // Every other car draws current, and a car on its own as well.
        Boolean pantograph = settings().pantograph();
        if ((pantograph != null ? pantograph : plugin.getConfig().getBoolean("pantograph", true)) && (place.cars() == 1 || fromSameEnd(car) % 2 == 1))
            skin(level, position, car, false, CarModel.PANTOGRAPH);
        if (car == 0) skin(level, position, car, true, CarModel.FRONT);
        if (car == place.cars() - 1) skin(level, position, car, false, CarModel.BACK);
    }

    /** Which geometry a part shows with these doors open, given the one it has with all of them shut. */
    static int look(int shut, int open, boolean backward) {
        if (shut == 0) return open & 3;
        // The head car looks toward the head, which swaps which of its sides the door bits mean.
        if (shut == CarModel.HEAD) return CarModel.HEAD + (backward ? (open & 1) << 1 | (open & 2) >> 1 : open & 3);
        if (shut == CarModel.FRONT) return (open & 4) != 0 ? CarModel.FRONT_OPEN : CarModel.FRONT;
        if (shut == CarModel.BACK) return (open & 8) != 0 ? CarModel.BACK_OPEN : CarModel.BACK;
        return shut;
    }

    private void reshape() {
        for (Skin skin : skins) if (!skin.entity().closed)
            skin.entity().shape(shapeOf(skin.variant(), skin.backward()));
    }

    /** The car counted from the same end of the line whichever way the set faces, so roof gear stays put. */
    private int fromSameEnd(int car) {
        return place.heading().dx + place.heading().dz > 0 ? car : place.cars() - 1 - car;
    }

    private void moveSkins() {
        for (Skin skin : skins) {
            if (skin.entity().closed) continue;
            CarPath.Pose pose = poseOf(skin.car());
            if (skin.joint()) pose = drive.path.connector(poseOf(skin.car() - 1), pose);
            skin.entity().tip(pose.modelPitch(skin.backward()));
            carry(skin.entity(), pose.x(), pose.y() + 1, pose.z(), (pose.yaw() + (skin.backward() ? 0 : 180)) % 360);
        }
    }

    /** Builds the blocks of a set read back as on its way; false while the ground is taken, to be tried again. */
    private boolean restore(Level level) {
        for (Track.Pos pos : cells.keySet())
            if (!level.loadChunk(pos.x() >> 4, pos.z() >> 4, false)) return false;
        if (survey(level, place.origin(), place.heading()) != null) {
            remember(place);
            return false;
        }
        away = false;
        open = 0;
        write();
        cells.forEach((pos, cell) -> {
            if (cell.id() != 0) level.setBlock(at(pos), Block.get(cell.id(), cell.data()), true, false);
        });
        return true;
    }

    private int shapeOf(int variant, boolean backward) {
        // The work cars' own models have both desks already; the standard car has a shape for it.
        if (variant == CarModel.HEAD && place.cars() == 1 && doubleCab() && CarModel.IDENTIFIER.equals(settings().entity()))
            return (body == CarBody.LONG ? CarModel.LONG_TWIN : CarModel.TWIN) + look(variant, open, backward) - CarModel.HEAD;
        return body.variantOffset + look(variant, open, backward) + 32 * equipment.code();
    }

    /** @param backward whether it looks toward the head of the set, which is the way the set drives */
    private void skin(Level level, Vector3 position, int car, boolean backward, int variant) {
        var chunk = level.getChunk(position.getFloorX() >> 4, position.getFloorZ() >> 4, false);
        var skin = new CarModel(chunk, cn.nukkit.entity.Entity.getDefaultNBT(position));
        skin.setRotation(yaw(backward ? place.heading().opposite() : place.heading()), 0);
        skin.appearance(settings().entity());
        skin.shape(shapeOf(variant, backward));
        skin.spawnToAll();
        skins.add(new Skin(skin, car, backward, variant == CarModel.JOINT, variant));
    }

    /** Takes the entities away; the blocks stay. */
    void hide() {
        skins.forEach(skin -> {
            if (!skin.entity().closed) skin.entity().close();
        });
        skins.clear();
    }

    private boolean part(Block block) {
        return place != null && block.getLevel() != null && block.getLevel().getFolderName().equals(place.world())
                && cells.containsKey(new Track.Pos(block.getFloorX(), block.getFloorY(), block.getFloorZ()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (part(event.getBlock())) event.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (part(event.getBlock())) event.setCancelled();
    }

    /**
     * A click on a door opens that side, one on a bench from inside the car sits down. Protection of the land does not
     * keep passengers from either, and a click never swings the trapdoors the doors and windows are made of.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTouch(PlayerInteractEvent event) {
        if (event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || !part(event.getBlock())) return;
        event.setCancelled();
        Player player = event.getPlayer();
        int now = plugin.getServer().getTick();
        Integer last = clicked.put(player.getName(), now);
        if (last != null && now - last < 8 || player.isSneaking()) return;
        Block block = event.getBlock();
        var pos = new Track.Pos(block.getFloorX(), block.getFloorY(), block.getFloorZ());
        CarLayout.Cell original = original(pos);
        if (original == null) return;
        int spot = driverSpot(pos);
        if (place.shell() && !available()) return;
        if (player.riding == null) {
            String device = deviceAt(pos);
            if (device != null) operate(player, device);
            else if (cabLocked() && cabDoorway().contains(pos)) plugin.hint(player, "car.cabLocked");
            else if (original.side() != 0 && controls().doors()) clickDoor(player, original.side());
            else if (spot != 0 && inside(player)) sit(player, driverChair(), true);
            else if (rearSpot(pos)) {
                if (seats.stream().anyMatch(seat -> !seat.closed && seat.driver)) plugin.hint(player, "car.driverTaken");
                else if (inside(player)) takeOtherEnd(player);
            }
            else if (passengerSeat(original) && inside(player)) sit(player, pos, false);
            else if (middle(original) && inside(player)) sitNear(player, pos, 3);
        }
    }

    /** The block of the car as it would be seen, also where an entity hides it. */
    private CarLayout.Cell original(Track.Pos pos) {
        for (CarLayout.Cell cell : CarLayout.cells(place.heading(), place.cars(), body, doubleCab()))
            if (place.origin().x() + cell.x() == pos.x() && place.origin().y() + cell.y() == pos.y()
                    && place.origin().z() + cell.z() == pos.z()) return cell;
        return null;
    }

    /** Whether a block is part of the floor of the way through, a bigger thing to aim at than a bench. */
    private boolean middle(CarLayout.Cell cell) {
        return cell.y() == 0 && (place.heading().dz != 0 ? cell.x() == 0 : cell.z() == 0);
    }

    private boolean free(Track.Pos bench) {
        return seats.stream().noneMatch(seat -> !seat.closed && seat.getFloorX() == bench.x() && seat.getFloorZ() == bench.z());
    }

    /** Sits down on the free bench closest to that block of the floor; the driver's chair is not given away like this. */
    private void sitNear(Player player, Track.Pos floor, double reach) {
        Track.Pos best = null;
        double distance = reach * reach;
        for (CarLayout.Cell cell : CarLayout.cells(place.heading(), place.cars(), body, doubleCab())) {
            if (!passengerSeat(cell)) continue;
            var pos = new Track.Pos(place.origin().x() + cell.x(), place.origin().y() + cell.y(), place.origin().z() + cell.z());
            double dx = pos.x() - floor.x(), dz = pos.z() - floor.z();
            // Of the two sides, the one nearer to where the player stands.
            double near = dx * dx + dz * dz + player.distanceSquared(new Vector3(pos.x() + 0.5, pos.y(), pos.z() + 0.5)) / 1000;
            if (near < distance && cells.containsKey(pos) && free(pos) && driverSpot(pos) == 0 && !rearSpot(pos) && !(cabLocked() && inCab(pos))) {
                best = pos;
                distance = near;
            }
        }
        if (best != null) sit(player, best, false);
    }

    private boolean inside(Player player) {
        return cells.containsKey(new Track.Pos(player.getFloorX(), (int) Math.floor(player.y + 0.1), player.getFloorZ()));
    }

    /** Whether a block is the chair or the desk at the far end, where there is one. */
    private boolean rearSpot(Track.Pos pos) {
        if (!doubleCab()) return false;
        Track.Side heading = place.heading(), right = CarLayout.right(heading);
        int length = body.length * place.cars();
        for (int back = 1; back <= 2; back++)
            if (pos.equals(new Track.Pos(place.origin().x() + heading.dx * (length - 1 - back) - right.dx,
                    place.origin().y() + 1, place.origin().z() + heading.dz * (length - 1 - back) - right.dz))) return true;
        return false;
    }

    /** The driver changes ends and the set stays where it is: it is counted from the other end from now on. */
    private void takeOtherEnd(Player player) {
        Result result = turn();
        if (result == Result.TURNED) sit(player, driverChair(), true);
        else plugin.hint(player, "car." + result.name());
    }

    /** The chair of the driver: second block of the body, on the right of the heading. */
    private Track.Pos driverChair() {
        Track.Side heading = place.heading(), right = CarLayout.right(heading);
        return new Track.Pos(place.origin().x() + heading.dx * 2 + right.dx, place.origin().y() + 1,
                place.origin().z() + heading.dz * 2 + right.dz);
    }

    /** Not 0 for a block of the driver's place, the chair or the desk before it. */
    private int driverSpot(Track.Pos pos) {
        Track.Pos chair = driverChair();
        Track.Side heading = place.heading();
        if (pos.equals(chair)) return 1;
        return pos.equals(new Track.Pos(chair.x() - heading.dx, chair.y(), chair.z() - heading.dz)) ? 2 : 0;
    }

    /**
     * A set on the line is entities only, so a click meant for it lands on whatever is behind or below, and a block in
     * the hand would be built there. Any click on it, or through it, boards a halted set and builds nothing; sneaking
     * builds as usual.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBoard(PlayerInteractEvent event) {
        boolean onBlock = event.getAction() == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK;
        if (!onBlock && event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_AIR || drive == null) return;
        Player player = event.getPlayer();
        if (player.riding != null || player.isSneaking() || !player.getLevel().getFolderName().equals(place.world())) return;
        boolean empty = player.getInventory().getItemInHand().getId() == Block.AIR;
        Vector3 eye = player.add(0, player.getEyeHeight(), 0);
        Vector3 end;
        Hit hit = null;
        if (onBlock) {
            Block block = event.getBlock();
            // The lever of a switch beside the line has to stay usable.
            if (block.canBeActivated()) return;
            end = block.add(0.5, 0.5, 0.5);
            hit = aimed(end, -1, 2.5);
            if (hit == null && !empty) hit = aimed(block.getSide(event.getFace()).add(0.5, 0.5, 0.5), -0.5, 4.5);
        } else {
            if (!empty) return;
            end = eye.add(player.getDirectionVector().multiply(5));
        }
        // Looking through the side of the car at something beyond it.
        Vector3 way = end.subtract(eye);
        for (double along = 0.5, length = way.length(); hit == null && along < length; along += 0.5)
            hit = aimed(eye.add(way.multiply(along / length)), 0.75, 4.2);
        if (hit == null) return;
        event.setCancelled();
        int now = plugin.getServer().getTick();
        Integer last = clicked.put(player.getName(), now);
        if (last != null && now - last < 8) return;
        if (halted()) board(player, hit.car(), hit.forward(), hit.right());
        else plugin.hint(player, "car.MOVING");
    }

    private record Hit(int car, double forward, double right) {}

    /** The car of a set on the line that a point is in, between two heights over its rails; null for none. */
    private Hit aimed(Vector3 point, double low, double high) {
        for (int car = 0; car < place.cars(); car++) {
            CarPath.Pose pose = poseOf(car);
            double dx = point.x - pose.x(), dz = point.z - pose.z();
            double forward = dx * pose.dx() + dz * pose.dz(), right = dz * pose.dx() - dx * pose.dz();
            double height = point.y - pose.y() - pose.slope() * forward;
            if (Math.abs(forward) <= body.length / 2.0 && Math.abs(right) <= 1.6 && height >= low && height <= high)
                return new Hit(car, forward, right);
        }
        return null;
    }

    private void board(Player player, int car, double forward, double right) {
        if (!CarModel.registered()) return;
        riders.removeIf(rider -> rider.seat().closed || !rider.player().isOnline());
        boolean chair = driver() == null && (player.getName().equals(lastDriver) || car == 0 && forward >= 2);
        CarLayout.Spot spot = CarLayout.pick(CarLayout.spots(place.heading(), place.cars(), body, doubleCab()),
                free -> (free.driver() || settings().availableRow((int) free.along() % body.length))
                        && riders.stream().noneMatch(r -> r.car() == free.car() && r.forward() == free.forward() && r.right() == free.right())
                        && (!free.driver() || driver() == null),
                chair, car, forward, right);
        if (spot == null) {
            plugin.hint(player, "car.NO_SEAT");
            return;
        }
        CarPath.Pose pose = poseOf(spot.car());
        double[] at = pose.point(spot.forward(), spot.right(), 0);
        CarSeat seat = mount(player, new Vector3(at[0], at[1] + 1, at[2]), aisle(pose, spot.forward()), spot.driver());
        riders.add(new Rider(seat, player, spot.car(), spot.forward(), spot.right()));
        status();
    }

    private static Vector3 aisle(CarPath.Pose pose, double forward) {
        double[] at = pose.point(forward, 0, 0);
        return new Vector3(at[0], at[1] + 0.2, at[2]);
    }

    /** Somebody who got up from a seat of a set on the line. */
    void gotUp(CarSeat seat) {
        riders.removeIf(rider -> rider.seat() == seat);
        if (drive == null) cabDoor(level());
    }

    private final Equipment.State equipment = new Equipment.State();

    Equipment controls() {
        if (place == null || !place.shell()) return Equipment.DEFAULT;
        return (drive == null ? settings() : activeModel).controls();
    }

    String shortcut(int slot) {
        return slot==LEFT_DOORS ? controls().five() : slot==RIGHT_DOORS ? controls().six() : null;
    }

    private String deskText() {
        if (controls().actions().isEmpty())
            return plugin.text(drive == null ? "desk.content" : held() ? "desk.running" : "desk.stopped");
        String summary = settings().name() + " · " + Math.min(equipment.limit(), Math.round(plugin.models().limit(settings()) * 72)) + " km/h";
        if (drive == null) return summary;
        return summary + "\n" + plugin.text(held() ? "desk.running" : "desk.stoppedService");
    }

    private String keys(String original) {
        String twin = doubleCab() ? "Twin" : "";
        if (controls().actions().isEmpty()) return plugin.text(original + twin);
        return plugin.text("desk.equipmentKeys" + twin, plugin.text("slot." + shortcut(4)), plugin.text("slot." + shortcut(5)));
    }

    private void operate(Player player, String action) {
        operate(player, action, false);
    }

    private void operate(Player player, String action, boolean shortcut) {
        if (!controls().actions().contains(action) && !action.equals("reset")) return;
        if (!(shortcut ? equipment.toggle(action, held()) : equipment.change(action, held()))) {
            plugin.hint(player,"car.MOVING");
            return;
        }
        reshape();
        player.getLevel().addSound(player, cn.nukkit.level.Sound.RANDOM_CLICK);
        plugin.hint(player,"equipment.changed",label(action));
        status();
    }

    private String label(String action) {
        if (action.equals("reset")) return plugin.text("slot.reset");
        int value = equipment.value(action);
        String state = switch(action) {
            case "boom" -> new String[]{"off","up","left","right"}[value];
            case "lift" -> new String[]{"off","low","high"}[value];
            default -> value==0 ? "off" : "on";
        };
        return plugin.text("slot."+action)+"  "+plugin.text("equipment."+state);
    }

    private void desk(Player player) {
        String[] buttons = buttons();
        var window = new FormWindowSimple(plugin.text("desk.title"),
                deskText() + "\n\n" + keys("desk.keys"));
        for (String button : buttons) window.addButton(new ElementButton(button.startsWith("@") ? label(button.substring(1)) : plugin.text("desk." + button)));
        int id = player.showFormWindow(window);
        if (id < 0) return;
        desks.put(id, new Desk(player.getName(), buttons));
    }

    private String[] buttons() {
        String[] base = drive == null ? DESK : held() ? RUNNING : HALTED;
        var config = controls();
        if (doubleCab()) base = java.util.Arrays.stream(base).filter(key -> !key.equals("turn")).toArray(String[]::new);
        if (config.actions().isEmpty()) return base;
        var result = new java.util.ArrayList<String>();
        for (String key : config.actions()) result.add("@"+key);
        result.add("@reset");
        for (String key : base)
            if (!key.equals("ends") && (config.doors() || !java.util.Set.of("left","right","both","close").contains(key))) result.add(key);
        return result.toArray(String[]::new);
    }

    /**
     * The forward and back of the driver, read from the input itself: clients differ in which of its fields they fill
     * while riding.
     */
    @EventHandler
    public void onInput(cn.nukkit.event.server.DataPacketReceiveEvent event) {
        if (!(event.getPacket() instanceof cn.nukkit.network.protocol.PlayerAuthInputPacket input)) return;
        if (!(event.getPlayer().riding instanceof CarSeat seat) || seat.car != this || !seat.driver) return;
        double forward = input.getMotion() == null ? 0 : input.getMotion().getY();
        if (Math.abs(forward) < 0.5 && input.getRawMoveVector() != null) forward = input.getRawMoveVector().getY();
        if (Math.abs(forward) < 0.5) {
            var keys = input.getInputData();
            if (keys.contains(AuthInputAction.UP)) forward = 1;
            else if (keys.contains(AuthInputAction.DOWN)) forward = -1;
        }
        double before = seat.lever;
        seat.lever = Double.isFinite(forward) ? Math.max(-1, Math.min(1, forward)) : 0;
        if (Math.abs(seat.lever) > 0.5 && drive != null) keysSeen = true;
        // At N, a new press of forward drives on from a halt, as it speeds up on the way.
        if (halted() && seat.lever > 0.5 && before <= 0.5 && seat.notch == 0 && !seat.emergency) {
            Result result = depart();
            if (result != Result.OK) plugin.hint(event.getPlayer(), "car." + result.name());
        }
    }

    @EventHandler
    public void onDesk(PlayerFormRespondedEvent event) {
        Player player = event.getPlayer();
        Desk shown = desks.get(event.getFormID());
        if (shown == null || !shown.player().equals(player.getName())) return;
        desks.remove(event.getFormID());
        if (!(event.getResponse() instanceof FormResponseSimple response)) return;
        if (place == null || !(player.riding instanceof CarSeat seat && seat.car == this && seat.driver)) return;
        // The train changed under an open desk: its buttons mean something else now. It is not opened again unasked.
        if (!java.util.Arrays.equals(shown.buttons(), buttons())) {
            plugin.hint(player, "car.deskChanged");
            return;
        }
        int button = response.getClickedButtonId();
        if (button < 0 || button >= shown.buttons().length) return;
        // Left and right as the driver sees them: the other way round from the heading.
        if (shown.buttons()[button].startsWith("@")) {
            operate(player, shown.buttons()[button].substring(1));
            desk(player);
            return;
        }
        switch (shown.buttons()[button]) {
            case "left" -> plugin.hint(player, "car." + doors(1, true).name());
            case "right" -> plugin.hint(player, "car." + doors(-1, true).name());
            case "both" -> plugin.hint(player, "car." + doors(0, true).name());
            case "close" -> plugin.hint(player, "car." + doors(0, false).name());
            case "ends" -> plugin.hint(player, "car." + ends().name());
            case "depart" -> plugin.hint(player, "car." + depart().name());
            case "turn" -> changeEnds(player);
            case "park", "stop" -> park(player);
            case "back" -> plugin.hint(player, "car." + back().name());
            case "keep" -> {
                if (drive != null) drive.cancelStop();
            }
            case "emergency" -> {
                // The slot shows it, and picking the coasting one again releases it.
                player.getInventory().setHeldItemIndex(EMERGENCY_SLOT);
                plugin.hotbar().showSoon(player);
                seat.emergency = true;
                seat.notch = 0;
                plugin.hint(player, "car.emergency");
            }
            case "leave" -> {
                seat.driver = false;
                plugin.hotbar().restore(player);
                seat.dismountEntity(player);
            }
            default -> { }
        }
    }

    /** Opens both end doors, or shuts them if one is open. */
    private Result ends() {
        boolean open = (this.open & 12) == 0;
        Result result = doors(CarLayout.FRONT_DOOR, open);
        return result != Result.OK ? result : doors(CarLayout.REAR_DOOR, open);
    }

    private Track.Pos cellPos(int x, int y, int z) {
        return new Track.Pos(place.origin().x() + x, place.origin().y() + y, place.origin().z() + z);
    }

    /** Closes the doors, seats whoever stands inside and drives toward the head. */
    Result depart() {
        if (equipment.limit()==0) return Result.BOOM;
        Level level = level();
        if (level == null) return Result.NONE;
        if (drive != null && running != null) return Result.MOVING;
        if (!place.shell()) return Result.NOT_SHELL;
        if (!available()) return Result.NO_ENTITY;
        if (drive == null && !trackAhead(level)) return Result.END;
        if (drive != null) {
            // Halted on the line: drive on from the same run, reading the switches ahead as they are now.
            drive.manual = driver() != null;
            drive.resume();
            if (drive.manual) power(driver());
            running = plugin.getServer().getScheduler().scheduleRepeatingTask(plugin, this::move, 1);
            status();
            return Result.OK;
        }
        if (drive == null) {
            if (!loaded(level, cells.keySet())) return Result.NOT_LOADED;
            if (open != 0) doors(0, false);
            seats.removeIf(seat -> seat.closed);
            for (Player player : java.util.List.copyOf(level.getPlayers().values())) {
                if (player.riding != null || !inside(player)) continue;
                var here = new Track.Pos(player.getFloorX(), place.origin().y() + 1, player.getFloorZ());
                sitNear(player, here, 20);
                if (player.riding == null) return Result.NO_SEAT;
            }
        }
        Track.Side heading = place.heading();
        int length = body.length * place.cars();
        var straight = new java.util.ArrayList<Track.Pos>(length);
        for (int along = length - 1; along >= 0; along--)
            straight.add(cellPos(heading.dx * along, 0, heading.dz * along));
        collectRiders(level);
        clearBlocks(level);
        cells.clear();
        taken.clear();
        activeModel = settings().withBody(body);
        drive = new Drive(Trains.rails(level), ground(level), straight, plugin.getConfig().getBoolean("car-stations", false),
                (head, toward) -> fits(level, head, toward), activeModel);
        // With nobody at the desk, as when started by command, it runs by itself.
        drive.manual = driver() != null;
        if (drive.manual) {
            driver().seat().lever = 0;
            power(driver());
        }
        keysSeen = false;
        plugin.getLogger().info("train departs, " + riders.size() + " aboard, " + (drive.manual ? "driven" : "by itself")
                + ", " + (drive.path.size() - length) + " rails ahead read; " + drive.ahead());
        if (drive.manual) plugin.hint(driver().player(), "car.drive");
        write();
        running = plugin.getServer().getScheduler().scheduleRepeatingTask(plugin, this::move, 1);
        status();
        return Result.OK;
    }

    private static Drive.Ground ground(Level level) {
        return new Drive.Ground() {
            @Override
            public boolean powered(Track.Pos pos) {
                return level.getBlockIdAt(pos.x(), pos.y(), pos.z()) == Block.POWERED_RAIL;
            }

            @Override
            public boolean loaded(int chunkX, int chunkZ) {
                return level.getChunkIfLoaded(chunkX, chunkZ) != null;
            }
        };
    }

    /** Whether a rail goes on beyond the head. */
    private boolean trackAhead(Level level) {
        Track.Side heading = place.heading();
        for (int y = -1; y <= 1; y++) {
            Track.Pos pos = cellPos(-heading.dx, y, -heading.dz);
            if (cn.nukkit.utils.Rail.isRailBlock(level.getBlockIdAt(pos.x(), pos.y(), pos.z()))) return true;
        }
        return false;
    }

    /**
     * Makes the other end the head, so the set can go back. The driver moves to the desk over there; passengers stay on
     * their benches.
     */
    Result turn() {
        if (equipment.limit()==0) return Result.BOOM;
        Level level = level();
        if (level == null) return Result.NONE;
        if (drive != null) return running != null ? Result.MOVING : Result.NOT_PARKED;
        if (!place.shell()) return Result.NOT_SHELL;
        if (!loaded(level, cells.keySet())) return Result.NOT_LOADED;
        if (open != 0) doors(0, false);
        // Water or anything else that got in would stop the look at the ground halfway, and the rails with it.
        if (foreign(level)) return Result.NOT_FREE;
        Place from = place;
        Track.Side heading = from.heading();
        int length = body.length * from.cars();
        Track.Pos other = cellPos(heading.dx * (length - 1), 0, heading.dz * (length - 1));
        clearBlocks(level);
        remember(new Place(from.world(), other, heading.opposite(), from.cars(), true));
        // The same ground held the set a moment ago, so this finds the rails again and nothing in the way.
        survey(level, other, heading.opposite());
        write();
        cells.forEach((pos, cell) -> {
            if (cell.id() != 0) level.setBlock(at(pos), Block.get(cell.id(), cell.data()), true, false);
        });
        Track.Pos chair = driverChair();
        Track.Side right = CarLayout.right(place.heading());
        for (CarSeat seat : seats) {
            if (seat.closed) continue;
            if (seat.driver) {
                carry(seat, chair.x() + 0.5, chair.y(), chair.z() + 0.5, yaw(place.heading().opposite()));
                seat.aisle = new Vector3(chair.x() - right.dx + 0.5, chair.y(), chair.z() - right.dz + 0.5);
            } else if (driverSpot(new Track.Pos(seat.getFloorX(), seat.getFloorY(), seat.getFloorZ())) != 0) {
                seat.close();
            } else {
                // The benches face the new head.
                carry(seat, seat.x, seat.y, seat.z, yaw(place.heading().opposite()));
            }
        }
        // The desk is at the other end now, maybe where somebody stands.
        stepAside(level);
        hide();
        refresh();
        return Result.TURNED;
    }

    /** Whether something that is not the set's own lies in the room above its floor. */
    private boolean foreign(Level level) {
        for (var entry : cells.entrySet()) {
            Track.Pos pos = entry.getKey();
            if (pos.y() == place.origin().y()) continue;
            int now = level.getBlockIdAt(pos.x(), pos.y(), pos.z());
            if (now != Block.AIR && now != entry.getValue().id() && now != Block.BARRIER
                    && !(now == Block.IRON_TRAPDOOR && cabDoorway().contains(pos))) return true;
        }
        return false;
    }

    /** Notes where everybody sits, counted in the car it is in, and holds them to their seats. */
    private void collectRiders(Level level) {
        riders.clear();
        Track.Side heading = place.heading(), right = CarLayout.right(heading);
        for (CarSeat seat : seats) {
            if (seat.closed || !(seat.getPassenger() instanceof Player player)) continue;
            int dx = seat.getFloorX() - place.origin().x(), dz = seat.getFloorZ() - place.origin().z();
            int along = dx * heading.dx + dz * heading.dz, across = dx * right.dx + dz * right.dz;
            int car = along / body.length;
            // Forward and right as the set drives: both the other way round from the heading.
            riders.add(new Rider(seat, player, car, car * body.length + body.length / 2 - along, -across));
        }
    }

    private Rider driver() {
        for (Rider rider : riders)
            if (rider.seat().driver && !rider.seat().closed && rider.player().isOnline())
                return rider;
        return null;
    }

    private CarPath.Pose poseOf(int car) {
        if (drive != coupledDrive || drive.position != coupledAt || drive.path.size() != coupledSize || poses.length != place.cars()) {
            coupledDrive = drive;
            coupledAt = drive.position;
            coupledSize = drive.path.size();
            if (poses.length != place.cars()) poses = new CarPath.Pose[place.cars()];
            double middle = drive.path.distance(drive.position + body.length * place.cars() - 1) - body.length / 2;
            for (int i = 0; i < poses.length; i++) {
                if (i > 0) middle = drive.path.follow(middle);
                poses[i] = drive.path.atLength(middle);
            }
        }
        return poses[car];
    }

    private void move() {
        Level level = level();
        if (level == null || drive == null) return;
        Rider driver = driver();
        // A driver who is gone brings it to a stand where it is.
        boolean gone = drive.manual && driver == null;
        double lever = gone ? -2 : 0;
        if (driver != null) {
            CarSeat seat = driver.seat();
            // The keys work the lever only while it rests at coasting.
            lever = seat.emergency ? Drive.EMERGENCY : seat.notch != 0 ? seat.notch
                    : seat.lever > 0.5 ? 2 : seat.lever < -0.5 ? -2 : 0;
        }
        Drive.State state = drive.tick(lever,
                Math.min(plugin.models().limit(activeModel), equipment.limit()/72.0));
        waiting = state == Drive.State.WAITING;
        if (plugin.getServer().getTick() % 5 == 0) status();
        moveSkins();
        riders.removeIf(rider -> rider.seat().closed || !rider.player().isOnline());
        for (Rider rider : riders) {
            CarPath.Pose pose = poseOf(rider.car());
            double[] at = pose.point(rider.forward(), rider.right(), 0);
            carry(rider.seat(), at[0], at[1] + 1, at[2], pose.yaw());
        }
        switch (state) {
            case STOPPED -> halt(gone ? "noDriver" : "braked");
            case ARRIVED -> {
                stopTask();
                Result result = arrive(level);
                if (result != Result.OK) halt(why(result));
            }
            case END -> {
                stopTask();
                // With nobody driving it parks at the end if it can; a driver decides that for themselves.
                if (drive.manual || !drive.standable() || arrive(level) != Result.OK) halt("end");
            }
            default -> { }
        }
    }

    private static String why(Result result) {
        return result == Result.NOT_FREE ? "noRoom" : result == Result.NOT_LOADED ? "notLoaded" : "noStop";
    }

    /** Leaves the set standing on the line as it is, and says why. */
    private void halt(String why) {
        stopTask();
        drive.speed = 0;
        reason = why;
        Track.Pos front = drive.front();
        plugin.getLogger().info("train halted (" + why + ") after " + Math.round(drive.position) + " rails, input "
                + (keysSeen ? "seen" : "never seen") + ", " + drive.where());
        for (Rider rider : riders) {
            if (rider.seat().closed) continue;
            rider.seat().aisle = aisle(poseOf(rider.car()), rider.forward());
            if (!rider.seat().driver) plugin.hint(rider.player(), controls().doors() ? "car.halted" : "status.halted");
            else {
                if (why.equals("end")) neutral(rider);
                plugin.hint(rider.player(), !controls().doors() && why.equals("braked") ? "halt.brakedService" : "halt." + why, front.x(), front.y(), front.z());
            }
        }
        status();
    }

    private static void carry(cn.nukkit.entity.Entity entity, double x, double y, double z, double yaw) {
        entity.setPosition(new Vector3(x, y, z));
        entity.setRotation(yaw, 0);
        entity.updatePassengers();
        entity.updateMovement();
    }

    /** Parks: builds the blocks again where the set is. When it cannot stand there, nothing changes and it says why. */
    private Result arrive(Level level) {
        if (!drive.standable()) return Result.NO_STOP;
        Place from = place;
        remember(new Place(from.world(), drive.head(), drive.heading(), from.cars(), true));
        boolean here = loaded(level, cells.keySet());
        if (!here || survey(level, place.origin(), place.heading()) != null) {
            cells.clear();
            taken.clear();
            place = from;
            return here ? Result.NOT_FREE : Result.NOT_LOADED;
        }
        plugin.getLogger().info("train parks after " + Math.round(drive.position) + " rails, input " + (keysSeen ? "seen" : "never seen"));
        drive = null;
        open = 0;
        write();
        cells.forEach((pos, cell) -> {
            if (cell.id() != 0) level.setBlock(at(pos), Block.get(cell.id(), cell.data()), true, false);
        });
        Track.Side heading = place.heading(), right = CarLayout.right(heading);
        for (Rider rider : riders) {
            if (rider.seat().closed) continue;
            int along = rider.car() * body.length + body.length / 2 - (int) Math.round(rider.forward());
            int across = -(int) Math.round(rider.right());
            Track.Pos bench = cellPos(heading.dx * along + right.dx * across, 1, heading.dz * along + right.dz * across);
            carry(rider.seat(), bench.x() + 0.5, bench.y(), bench.z() + 0.5, yaw(heading.opposite()));
            rider.seat().aisle = new Vector3(bench.x() - right.dx * across + 0.5, bench.y(), bench.z() - right.dz * across + 0.5);
            plugin.hint(rider.player(), "car.arrived");
            if (rider.seat().driver) neutral(rider);
        }
        riders.clear();
        stepAside(level);
        hide();
        refresh();
        return Result.OK;
    }

    /** Whoever stood where the blocks have just been built is put in the way through. */
    private void stepAside(Level level) {
        Track.Side heading = place.heading();
        Track.Pos origin = place.origin();
        for (Player player : java.util.List.copyOf(level.getPlayers().values())) {
            if (player.riding != null) continue;
            int x = player.getFloorX(), y = (int) Math.floor(player.y + 0.1), z = player.getFloorZ();
            boolean stuck = false;
            for (int up = 0; up <= 1; up++) {
                CarLayout.Cell cell = cells.get(new Track.Pos(x, y + up, z));
                if (cell != null && cell.id() != 0 && cell.id() != Block.LIGHT_BLOCK) stuck = true;
            }
            if (!stuck) continue;
            int along = Math.max(1, Math.min(body.length * place.cars() - 2,
                    (x - origin.x()) * heading.dx + (z - origin.z()) * heading.dz));
            player.teleport(new Vector3(origin.x() + heading.dx * along + 0.5, origin.y() + 1, origin.z() + heading.dz * along + 0.5));
        }
    }

    private void neutral(Rider driver) {
        lever(driver, 0, NEUTRAL);
    }

    private void power(Rider driver) {
        lever(driver, 2, POWER);
    }

    private void lever(Rider driver, int notch, int slot) {
        driver.seat().notch = notch;
        driver.seat().emergency = false;
        driver.player().getInventory().setHeldItemIndex(slot);
        plugin.hotbar().showSoon(driver.player());
    }

    /** Whether the cars could be built with the head on that rail; a chunk that is not loaded is found out on arriving. */
    private boolean fits(Level level, Track.Pos head, Track.Side toward) {
        for (CarLayout.Cell cell : CarLayout.cells(toward, place.cars(), body, doubleCab())) {
            int x = head.x() + cell.x(), y = head.y() + cell.y(), z = head.z() + cell.z();
            if (level.getChunkIfLoaded(x >> 4, z >> 4) == null) continue;
            int id = level.getBlockIdAt(x, y, z);
            if (id == Block.AIR) continue;
            // The same as survey(): only the ground beside the rail and the rail under the middle may be there.
            if (y != head.y()) return false;
            if (cn.nukkit.utils.Rail.isRailBlock(id) && (toward.dz != 0 ? cell.x() != 0 : cell.z() != 0)) return false;
        }
        return true;
    }

    /** A halted set returns to the last place it can stand, and parks there. */
    Result back() {
        if (equipment.limit()==0) return Result.BOOM;
        if (drive == null || running != null) return Result.NOT_MOVING;
        if (!drive.back()) return Result.NO_BACK;
        // Nobody's lever is in this: it goes there by itself.
        drive.manual = false;
        running = plugin.getServer().getScheduler().scheduleRepeatingTask(plugin, this::move, 1);
        return Result.OK;
    }

    /** Parks: at once when halted somewhere it can stand, else at the next such place when running. */
    Result park() {
        Level level = level();
        if (level == null) return Result.NONE;
        if (drive == null) return Result.PARKED;
        if (running != null) return drive.stop() ? Result.OK : Result.NO_STOP;
        if (!drive.settle()) return Result.NO_STOP;
        Result result = arrive(level);
        if (result != Result.OK) {
            reason = why(result);
            status();
        }
        return result;
    }

    private void park(Player player) {
        boolean moving = held();
        Result result = park();
        plugin.hint(player, result == Result.OK && moving ? "car.parking"
                : result == Result.NO_STOP && !moving ? "halt.noStop" : "car." + result.name());
    }

    /** Presses in a row that get somebody off a moving train, and the longest gap between two of them in ticks. */
    private static final int JUMP_PRESSES = 3, JUMP_GAP = 60;

    /**
     * Somebody pressed to get up on the way. They are held, and told how many more presses will get them off anyway;
     * true on the last of them. One press by accident does nothing.
     */
    boolean insists(CarSeat seat, Player player) {
        int now = plugin.getServer().getTick();
        seat.presses = seat.presses > 0 && now - seat.answered <= JUMP_GAP ? seat.presses + 1 : 1;
        seat.answered = now;
        if (seat.presses >= JUMP_PRESSES) return true;
        plugin.hint(player, seat.driver ? "car.keepSeatedDriver"
                : player.hasPermission("tokatrain.admin") ? "car.keepSeatedAdmin" : "car.keepSeated", JUMP_PRESSES - seat.presses);
        return false;
    }

    /** Whether the doors are the train's own: somebody is at the controls, or it is out on the line. */
    private boolean doorsTaken() {
        return drive != null || seats.stream().anyMatch(seat -> !seat.closed && seat.driver && !seat.getPassengers().isEmpty());
    }

    private void clickDoor(Player player, int side) {
        if (doorsTaken()) {
            plugin.hint(player, "car.driverDoors");
            return;
        }
        var model = settings();
        boolean enabled = model.clickDoors() != null ? model.clickDoors() : plugin.getConfig().getBoolean("click-doors", true);
        if (!enabled || (open & CarLayout.doorBit(side)) != 0
                || doors(side, true) != Result.OK) return;
        int seconds = model.doorSeconds() != null ? model.doorSeconds() : plugin.getConfig().getInt("door-seconds", 10);
        if (seconds > 0) shutLater(side, doorChange[CarLayout.doorBit(side)], seconds * 20);
    }

    private void shutLater(int side, int change, int ticks) {
        plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
            if (place == null || change != doorChange[CarLayout.doorBit(side)]) return;
            if (blocked(side)) shutLater(side, change, 20);
            else doors(side, false);
        }, ticks);
    }

    /** Whether somebody stands in a doorway of that side. */
    private boolean blocked(int side) {
        Level level = level();
        if (level == null) return false;
        for (var entry : cells.entrySet()) {
            if (entry.getValue().side() != side) continue;
            Track.Pos pos = entry.getKey();
            var box = new cn.nukkit.math.SimpleAxisAlignedBB(pos.x(), pos.y(), pos.z(), pos.x() + 1, pos.y() + 1, pos.z() + 1);
            for (Player player : level.getPlayers().values())
                if (player.boundingBox.intersectsWith(box)) return true;
        }
        return false;
    }

    private void sit(Player player, Track.Pos bench, boolean driver) {
        if (!CarModel.registered()) return;
        seats.removeIf(seat -> seat.closed);
        if (!free(bench)) return;
        if (!driver && cabLocked() && inCab(bench)) {
            plugin.hint(player, "car.cabLocked");
            return;
        }
        // The aisle is the middle line of the car, beside the bench.
        boolean alongZ = place.heading().dz != 0;
        var aisle = new Vector3((alongZ ? place.origin().x() : bench.x()) + 0.5, bench.y(),
                (alongZ ? bench.z() : place.origin().z()) + 0.5);
        mount(player, new Vector3(bench.x() + 0.5, bench.y(), bench.z() + 0.5), aisle, driver);
        if (driver) cabDoor(player.getLevel());
    }

    private CarSeat mount(Player player, Vector3 position, Vector3 aisle, boolean driver) {
        seats.removeIf(seat -> seat.closed);
        var chunk = player.getLevel().getChunk(position.getFloorX() >> 4, position.getFloorZ() >> 4, false);
        Double height = settings().seatHeight();
        var seat = new CarSeat(plugin, this, chunk, cn.nukkit.entity.Entity.getDefaultNBT(position), aisle,
                height != null ? height.floatValue() : (float) plugin.getConfig().getDouble("seat-height", 1.5));
        seat.driver = driver;
        seat.spawnToAll();
        seats.add(seat);
        seat.mountEntity(player);
        seat.scheduleUpdate();
        if (driver) {
            lastDriver = player.getName();
            player.getInventory().setHeldItemIndex(NEUTRAL);
            plugin.hotbar().show(player);
            plugin.hotbar().showSoon(player);
            plugin.hint(player, controls().actions().isEmpty() ? doubleCab() ? "desk.seatedTwin" : "desk.seated" : "equipment.seated");
        }
        return seat;
    }

    /**
     * The hotbar is the driver's desk, one job for each slot: 1 park, 2 brake, 3 coasting, 4 power (which also departs),
     * 5-6 doors, 7 the window, 8 change ends, 9 emergency.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLever(cn.nukkit.event.player.PlayerItemHeldEvent event) {
        if (!(event.getPlayer().riding instanceof CarSeat seat) || seat.car != this || !seat.driver) return;
        int slot = event.getSlot();
        Player player = event.getPlayer();
        plugin.hotbar().showSoon(player);
        // Every change of the selection starts the wait over, also one that comes back to the same slot.
        int picked = ++seat.picked;
        if (slot == PARK_SLOT || slot >= LEFT_DOORS && slot <= TURN_SLOT || slot == POWER && !held()) {
            // Only where the selection stays: scrolling past does nothing.
            plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
                if (picked == seat.picked) use(player, seat, slot);
            }, DWELL);
            return;
        }
        if (slot == EMERGENCY_SLOT) {
            // Also only where the selection stays: the wheel goes round from the first slot to the last.
            plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
                if (picked != seat.picked || !player.isOnline() || player.riding != seat || !seat.driver || seat.car != this
                        || player.getInventory().getHeldItemIndex() != slot) return;
                seat.emergency = true;
                seat.notch = 0;
                status();
            }, EMERGENCY_DWELL);
            return;
        }
        // Taking hold of the lever again takes back a stop that was asked for.
        if (held() && drive.asked()) {
            drive.cancelStop();
            plugin.hint(player, "car.parkCancelled");
        }
        // An emergency brake stays on until the lever is back at coasting, so that scrolling past it does not release it.
        if (slot == NEUTRAL) seat.emergency = false;
        seat.notch = slot == BRAKE ? -2 : slot == POWER ? 2 : 0;
        status();
    }

    /** A slot that acts once the selection stays on it. */
    private void use(Player player, CarSeat seat, int slot) {
        if (!player.isOnline() || player.riding != seat || !seat.driver || seat.car != this || player.getInventory().getHeldItemIndex() != slot) return;
        if (slot == POWER) {
            // Power from a stand: this departs, or drives on.
            if (seat.emergency) {
                select(player, EMERGENCY_SLOT);
                plugin.hint(player, "car.emergency");
                return;
            }
            seat.notch = 2;
            if (held()) return;
            Result result = depart();
            if (result == Result.OK) return;
            seat.notch = 0;
            select(player, NEUTRAL);
            plugin.hint(player, "car." + result.name());
            return;
        }
        // The selection goes back to the lever, ready to be picked again.
        select(player, seat.emergency ? EMERGENCY_SLOT : seat.notch < 0 ? BRAKE : seat.notch > 0 ? POWER : NEUTRAL);
        switch (slot) {
            case DESK_SLOT -> desk(player);
            case PARK_SLOT -> park(player);
            case TURN_SLOT -> changeEnds(player);
            default -> {
                // Left and right as the driver sees them, as on the desk. Bit 2 of the open doors is the left side.
                String key = shortcut(slot);
                if (!"left".equals(key) && !"right".equals(key)) {
                    operate(player, key, true);
                    return;
                }
                int side = "left".equals(key) ? 1 : -1;
                Result result = doors(side, (open & CarLayout.doorBit(side)) == 0);
                if (result != Result.OK) plugin.hint(player, "car." + result.name());
            }
        }
    }

    private void changeEnds(Player player) {
        plugin.hint(player, doubleCab() ? "car.walkOver" : "car." + turn().name());
    }

    private void select(Player player, int slot) {
        player.getInventory().setHeldItemIndex(slot);
        plugin.hotbar().showSoon(player);
    }

    private void keepHands(Player player, cn.nukkit.event.Cancellable event) {
        if (!(player.riding instanceof CarSeat)) return;
        event.setCancelled();
        plugin.hint(player, "car.noBuild");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRiderBreak(BlockBreakEvent event) {
        keepHands(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRiderPlace(BlockPlaceEvent event) {
        keepHands(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRiderEmpty(cn.nukkit.event.player.PlayerBucketEmptyEvent event) {
        keepHands(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRiderFill(cn.nukkit.event.player.PlayerBucketFillEvent event) {
        keepHands(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRiderHit(cn.nukkit.event.entity.EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player) keepHands(player, event);
    }

    /** Somebody sent elsewhere is no longer aboard. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(cn.nukkit.event.player.PlayerTeleportEvent event) {
        if (event.getPlayer().riding instanceof CarSeat seat && seat.car == this) seat.close();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        event.getBlockList().removeIf(this::part);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(cn.nukkit.event.block.BlockExplodeEvent event) {
        event.getBlockList().removeIf(this::part);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucket(cn.nukkit.event.player.PlayerBucketEmptyEvent event) {
        if (part(event.getBlockClicked())) event.setCancelled();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(cn.nukkit.event.block.LiquidFlowEvent event) {
        if (part(event.getTo())) event.setCancelled();
    }

    /** Neither the arm of a piston nor what it moves may end up in the set, and nothing of the set is moved. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiston(cn.nukkit.event.block.BlockPistonEvent event) {
        var way = event.isExtending() ? event.getDirection() : event.getDirection().getOpposite();
        if (event.isExtending() && part(event.getBlock().getSide(event.getDirection()))
                || event.getDestroyedBlocks().stream().anyMatch(this::part)
                || event.getBlocks().stream().anyMatch(block -> part(block) || part(block.getSide(way))))
            event.setCancelled();
    }

    @EventHandler
    public void onPower(cn.nukkit.event.block.BlockRedstoneEvent event) {
        // The trapdoor changes after this is told, so it is looked at a tick later.
        if (part(event.getBlock()) && drive == null)
            plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> {
                if (place != null && drive == null) cabDoor(level());
            }, 1);
    }
}
