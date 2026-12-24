package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.blockentity.BlockEntitySign;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.level.Level;
import cn.nukkit.math.Vector3;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The signs of tokaSigns this plugin gives a face and a click, reached by reflection; tokaSigns creates, protects, repairs
 * and removes them. The call sign (type cart): line 1 cart, line 2 the cars, lines 3 and 4 optional. The facility sign, a
 * kind added by this plugin: line 1 train, line 2 the function, of which there is the switch ({@link SwitchSign}).
 */
final class Signs implements Listener {
    static final String TYPE = "cart";
    private static final String BOUND = "tokaTrainAt";

    /** @param side where the train is to go, or null; @param route a recorded route, or empty */
    record Code(int cars, Track.Side side, String route) {
        /** The cars, then a side and a route in either order, both optional: "3", "3,北", "3,,loop". Null when it is not of that form. */
        static Code parse(String text) {
            if (text == null) return null;
            String[] part = text.strip().split("[,，]", -1);
            if (part.length > 3 || !part[0].strip().matches("\\d{1,2}") || part[0].strip().matches("0+")) return null;
            Track.Side side = null;
            String route = "";
            for (int i = 1; i < part.length; i++) {
                String word = part[i].strip();
                if (word.isEmpty()) continue;
                Track.Side found = Signs.side(word);
                if (found != null && side == null) side = found;
                else if (found == null && route.isEmpty() && Routes.validName(word)) route = word;
                else return null;
            }
            return new Code(Integer.parseInt(part[0].strip()), side, route);
        }
    }

    private final Main plugin;
    private final Map<UUID, Track.Pos> binding = new HashMap<>();
    private final Map<UUID, Long> used = new HashMap<>();
    private final Map<String, Boolean> signal = new HashMap<>();
    private Class<?> api;
    private static final String FACILITY = "train";
    /** Whether tokaSigns took the types. */
    private boolean facility;

    private interface Click {
        boolean on(Player player, Object record) throws ReflectiveOperationException;
    }

    private interface Face {
        String[] of(Player player, Object record) throws ReflectiveOperationException;
    }

    Signs(Main plugin) {
        this.plugin = plugin;
    }

    static Track.Side side(String text) {
        return switch (text == null ? "" : text.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "北", "n", "north" -> Track.Side.NORTH;
            case "南", "s", "south" -> Track.Side.SOUTH;
            case "西", "w", "west" -> Track.Side.WEST;
            case "東", "e", "east" -> Track.Side.EAST;
            default -> null;
        };
    }

    boolean register() {
        try {
            var signs = plugin.getServer().getPluginManager().getPlugin("tokaSigns");
            if (signs == null || !signs.isEnabled()) return false;
            Class<?> main = Class.forName("dev.toka.signs.Main", true, signs.getClass().getClassLoader());
            // Line 2 the cars, line 3 the side, line 4 the route.
            offer(main, TYPE, this::execute, (player, record) -> face(record));
            api = main;
            relabel();
            if (facility) offer(main, FACILITY, this::facilityClicked, this::facilityFace);
            return true;
        } catch (ReflectiveOperationException | LinkageError | IllegalStateException error) {
            plugin.getLogger().warning("tokaSigns: " + error);
            return false;
        }
    }

    private static void offer(Class<?> main, String type, Click click, Face face) throws ReflectiveOperationException {
        ClassLoader loader = main.getClassLoader();
        Class<?> action = Class.forName("dev.toka.signs.Main$Action", true, loader);
        Class<?> definition = Class.forName("dev.toka.signs.Main$Definition", true, loader);
        Object execute = Proxy.newProxyInstance(loader, new Class[]{action}, (p, m, a) ->
                m.getDeclaringClass() == Object.class ? plain(p, m, a) : click.on((Player) a[0], a[1]));
        Object prepare = Proxy.newProxyInstance(loader, new Class[]{definition}, (p, m, a) ->
                m.getDeclaringClass() == Object.class ? plain(p, m, a) : face.of((Player) a[0], a[1]));
        main.getMethod("registerCodeLines", String.class, int.class).invoke(null, type, 3);
        main.getMethod("registerAction", String.class, action).invoke(null, type, execute);
        main.getMethod("registerDefinition", String.class, definition).invoke(null, type, prepare);
    }

    /** Adds the facility sign to tokaSigns, or gives it its texts in the language set now. */
    void relabel() {
        if (api == null) return;
        try {
            var claim = api.getMethod("registerType", cn.nukkit.plugin.Plugin.class, String.class, String.class, String.class, String[].class);
            claim.invoke(null, plugin, TYPE, plugin.text("callSign.name"), plugin.text("callSign.guide"), new String[0]);
            claim.invoke(null, plugin, FACILITY, plugin.text("facility.name"), plugin.text("facility.guide"), new String[0]);
            facility = true;
        } catch (ReflectiveOperationException | LinkageError error) {
            // An older tokaSigns: the call sign works all the same.
            plugin.getLogger().warning(plugin.text("facility.noService"));
        }
    }

    /** What is written on lines 2 to 4 of the facility sign at a place, or null when there is none. */
    String facility(String world, Track.Pos at) {
        if (api == null || !facility) return null;
        try {
            Object registry = api.getMethod("getRegistry").invoke(null);
            var found = (java.util.Optional<?>) registry.getClass().getMethod("at", String.class, int.class, int.class, int.class)
                    .invoke(registry, world, at.x(), at.y(), at.z());
            return found.isPresent() && FACILITY.equals(read(found.get(), "type")) ? (String) read(found.get(), "code") : null;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    private static Track.Pos place(Object record) throws ReflectiveOperationException {
        return new Track.Pos((Integer) read(record, "x"), (Integer) read(record, "y"), (Integer) read(record, "z"));
    }

    /** Null, which makes tokaSigns refuse the sign, for a function there is not or one not filled in. */
    private String[] facilityFace(Player player, Object record) throws ReflectiveOperationException {
        var sign = SwitchSign.parse((String) read(record, "code"));
        if (sign != null) return plugin.switches().face(sign, (String) read(record, "world"), place(record));
        if (player != null) plugin.tell(player, "facility.refused");
        return null;
    }

    private boolean facilityClicked(Player player, Object record) throws ReflectiveOperationException {
        if (SwitchSign.parse((String) read(record, "code")) == null) return false;
        plugin.switches().signClicked(player, (String) read(record, "world"), place(record));
        return true;
    }

    void unregister() {
        if (api == null) return;
        try {
            for (String type : new String[]{TYPE, FACILITY}) api.getMethod("unregisterType", cn.nukkit.plugin.Plugin.class, String.class).invoke(null, plugin, type);
            api.getMethod("unregisterCodeLines", String.class).invoke(null, TYPE);
            api.getMethod("unregisterAction", String.class).invoke(null, TYPE);
            api.getMethod("unregisterDefinition", String.class).invoke(null, TYPE);
        } catch (ReflectiveOperationException | LinkageError ignored) {
        }
        api = null;
    }

    private static Object plain(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "toString" -> "tokaTrain sign";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> null;
        };
    }

    private static Object read(Object record, String name) throws ReflectiveOperationException {
        return record.getClass().getMethod(name).invoke(record);
    }

    /** The four lines of the sign, or null so that tokaSigns refuses a code that cannot work. */
    private String[] face(Object record) throws ReflectiveOperationException {
        Code code = Code.parse((String) read(record, "code"));
        if (code == null || code.cars() > plugin.trains().maxCars()) return null;
        String where = !code.route().isEmpty() ? plugin.text("face.route", plugin.place(code.route()))
                : code.side() != null ? plugin.text("face.to", plugin.text("face." + code.side().name())) : plugin.text("face.here");
        return new String[]{plugin.text("face.title"), plugin.text("face.cars", code.cars()), where,
                plugin.text("face.fare", plugin.getConfig().getLong("fare.price", 5))};
    }

    /** The next sign the player clicks calls its train to this rail. */
    void bind(Player player, Track.Pos rail) {
        binding.put(player.getUniqueId(), rail);
    }

    private boolean execute(Player player, Object record) throws ReflectiveOperationException {
        Level level = plugin.getServer().getLevelByName((String) read(record, "world"));
        if (level == null) return false;
        var at = new Track.Pos((Integer) read(record, "x"), (Integer) read(record, "y"), (Integer) read(record, "z"));
        if (!(level.getBlockEntityIfLoaded(new Vector3(at.x(), at.y(), at.z())) instanceof BlockEntitySign sign)) return false;
        Track.Pos bound = binding.remove(player.getUniqueId());
        if (bound != null && player.hasPermission("tokatrain.admin")) {
            sign.namedTag.putString(BOUND, bound.x() + "," + bound.y() + "," + bound.z());
            sign.setDirty();
            plugin.tell(player, "sign.bound", bound.x(), bound.y(), bound.z());
            return true;
        }
        if (!player.hasPermission("tokatrain.use")) {
            plugin.tell(player, "sign.noPermission");
            return true;
        }
        long now = System.currentTimeMillis();
        Long last = used.get(player.getUniqueId());
        if (last != null && now - last < 3000) return true;
        used.put(player.getUniqueId(), now);
        Code code = Code.parse((String) read(record, "code"));
        if (code == null) return false;
        plugin.tell(player, "result." + send(code, sign, level, at, player).name());
        return true;
    }

    /** @param player who clicked, or null for a redstone signal */
    private Trains.Result send(Code code, BlockEntitySign sign, Level level, Track.Pos at, Player player) {
        if (!code.route().isEmpty()) return plugin.trains().run(code.route(), code.cars());
        Track.Pos stop = rail(sign, level, at);
        if (stop == null) return Trains.Result.NO_RAIL;
        Track.Side onward = heading(Trains.rails(level), stop, code.side(), player);
        return onward == null ? Trains.Result.NO_SIDE : plugin.trains().call(level, stop, onward, code.cars());
    }

    /**
     * The side the train leaves to: the one on the sign; else the only one at the end of a line; else where the player
     * looks; else, looking across the track, away from where the player stands. Null when nothing decides it.
     */
    static Track.Side heading(Track.Rails rails, Track.Pos stop, Track.Side written, Player player) {
        if (written != null) return written;
        var open = java.util.Arrays.stream(Track.Side.values()).filter(side -> Track.neighbour(rails, stop, side) != null).toList();
        if (open.size() == 1) return open.get(0);
        if (player == null || open.isEmpty()) return null;
        Track.Side looking = facing(player.getYaw());
        if (open.contains(looking)) return looking;
        double dx = player.x - (stop.x() + 0.5), dz = player.z - (stop.z() + 0.5);
        return open.stream().min(java.util.Comparator.comparingDouble(side -> side.dx * dx + side.dz * dz)).orElse(null);
    }

    /** Looks for a redstone signal reaching the train signs; only the moment it comes on calls a train. */
    void poll() {
        if (api == null) return;
        try {
            Object registry = api.getMethod("getRegistry").invoke(null);
            for (Object record : (Iterable<?>) registry.getClass().getMethod("records").invoke(registry)) {
                if (!TYPE.equals(read(record, "type"))) continue;
                Level level = plugin.getServer().getLevelByName((String) read(record, "world"));
                if (level == null) continue;
                var at = new Track.Pos((Integer) read(record, "x"), (Integer) read(record, "y"), (Integer) read(record, "z"));
                if (level.getChunkIfLoaded(at.x() >> 4, at.z() >> 4) == null) continue;
                var place = new Vector3(at.x(), at.y(), at.z());
                if (!(level.getBlockEntityIfLoaded(place) instanceof BlockEntitySign sign)) continue;
                boolean now = powered(level, place);
                Boolean before = signal.put((String) read(record, "world") + " " + at, now);
                if (!now || before == null || before) continue;
                Code code = Code.parse((String) read(record, "code"));
                if (code != null) send(code, sign, level, at, null);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            plugin.getLogger().warning("redstone: " + error);
        }
    }

    /** Power at the sign, at the block under it, or at the block a wall sign hangs on. */
    private static boolean powered(Level level, Vector3 place) {
        if (level.isBlockPowered(place) || level.isBlockPowered(place.add(0, -1, 0))) return true;
        var block = level.getBlock(place);
        if (!(block instanceof cn.nukkit.block.BlockWallSign)) return false;
        int facing = block.getDamage() & 7;
        return facing >= 2 && facing <= 5 && level.isBlockPowered(place.getSideVec(cn.nukkit.math.BlockFace.fromIndex(facing).getOpposite()));
    }

    /** The bound rail of the sign, else the nearest powered rail around it, else the nearest rail. */
    private Track.Pos rail(BlockEntitySign sign, Level level, Track.Pos at) {
        String bound = sign.namedTag.getString(BOUND);
        if (!bound.isEmpty()) {
            String[] part = bound.split(",");
            return new Track.Pos(Integer.parseInt(part[0]), Integer.parseInt(part[1]), Integer.parseInt(part[2]));
        }
        int radius = Math.max(1, Math.min(8, plugin.getConfig().getInt("sign-search-radius", 4)));
        var rails = Trains.rails(level);
        Track.Pos best = null;
        boolean station = false;
        boolean stations = plugin.getConfig().getBoolean("powered-rails", true);
        for (int x = -radius; x <= radius; x++)
            for (int y = -3; y <= 2; y++)
                for (int z = -radius; z <= radius; z++) {
                    var pos = new Track.Pos(at.x() + x, at.y() + y, at.z() + z);
                    if (rails.shape(pos.x(), pos.y(), pos.z()) < 0) continue;
                    boolean powered = stations && level.getBlockIdAt(pos.x(), pos.y(), pos.z()) == cn.nukkit.block.Block.POWERED_RAIL;
                    if (best != null && (station && !powered || station == powered && pos.distanceSquared(at) >= best.distanceSquared(at))) continue;
                    best = pos;
                    station = powered;
                }
        return best;
    }

    static Track.Side facing(double degrees) {
        double yaw = (degrees % 360 + 360) % 360;
        if (yaw >= 45 && yaw < 135) return Track.Side.WEST;
        if (yaw >= 135 && yaw < 225) return Track.Side.NORTH;
        if (yaw >= 225 && yaw < 315) return Track.Side.EAST;
        return Track.Side.SOUTH;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        binding.remove(event.getPlayer().getUniqueId());
        used.remove(event.getPlayer().getUniqueId());
    }
}
