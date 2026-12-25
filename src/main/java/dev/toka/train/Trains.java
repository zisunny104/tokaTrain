package dev.toka.train;

import cn.nukkit.block.Block;
import cn.nukkit.level.Level;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.utils.Rail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The running trains: calling, route departures and the per tick driving. */
final class Trains {
    enum Result { OK, HERE, NO_SIDE, NO_RAIL, TOO_SHORT, FULL, NO_ROUTE, NO_WORLD }

    private final Main plugin;
    private final List<Train> trains = new ArrayList<>();
    private final Map<String, Integer> since = new HashMap<>();
    private int ticks;

    Trains(Main plugin) {
        this.plugin = plugin;
    }

    /** The rails of a world, looking only at loaded chunks. */
    static Track.Rails rails(Level level) {
        return (x, y, z) -> {
            BaseFullChunk chunk = (BaseFullChunk) level.getChunkIfLoaded(x >> 4, z >> 4);
            if (chunk == null) return -1;
            int id = chunk.getBlockId(x & 15, y, z & 15);
            if (!Rail.isRailBlock(id)) return -1;
            int data = chunk.getBlockData(x & 15, y, z & 15);
            // Powered, activator and detector rails keep their switch state in the fourth bit.
            int shape = id == Block.RAIL ? data : data & 7;
            return shape <= 9 ? shape : -1;
        };
    }

    static Line.Point point(Track.Rails rails, Track.Pos pos) {
        return new Line.Point(pos.x() + 0.5, pos.y() + (rails != null && Track.slope(rails.shape(pos.x(), pos.y(), pos.z())) ? 0.5 : 0), pos.z() + 0.5);
    }

    private static Line line(Track.Rails rails, List<Track.Pos> blocks) {
        return new Line(blocks.stream().map(p -> point(rails, p)).toList());
    }

    private int setting(String key, int fallback, int min, int max) {
        return Math.max(min, Math.min(max, plugin.getConfig().getInt(key, fallback)));
    }

    int maxCars() {
        return setting("max-cars", 8, 1, 16);
    }

    private static int needed(int cars) {
        return (int) Math.ceil((cars - 1) * Train.SPACING) + 1;
    }

    /** A train that comes along the rail to {@code stop} and goes on toward {@code onward}. */
    Result call(Level level, Track.Pos stop, Track.Side onward, int count) {
        if (trains.size() >= setting("max-trains", 16, 1, 64)) return Result.FULL;
        Track.Rails rails = rails(level);
        if (rails.shape(stop.x(), stop.y(), stop.z()) < 0) return Result.NO_RAIL;
        if (Track.neighbours(rails, stop).isEmpty()) return Result.TOO_SHORT;
        // Powered rails by the stop are a station: the train waits with its middle at the middle of them.
        Train.Power power = powered(level);
        List<Track.Pos> platform = power == null ? List.of() : Track.stretch(rails, pos -> power.at(pos) != 0, stop);
        int size = platform.size();
        if (size > 0) stop = platform.get(size / 2);
        Track.Pos station = stop;
        if (waiting(level, station)) return Result.HERE;
        int cars = Math.max(1, Math.min(maxCars(), count));
        int length = needed(cars);
        Track.Side ahead = sideToward(rails, stop, onward);
        // It starts back along the rail, on the side away from where it is to go, as far as the rail and loaded chunks allow.
        Track.Side behind = null;
        for (Track.Side side : Track.Side.values())
            if (side != ahead && Track.neighbour(rails, stop, side) != null) behind = side;
        double offset = 0;
        if (size > 0) {
            stop = platform.get(ahead.dx + ahead.dz > 0 ? (size - 1) / 2 : size / 2);
            offset = size % 2 == 0 ? 0.5 : 0;
        }
        List<Track.Pos> blocks = new ArrayList<>(behind == null ? List.of(stop) : Track.trace(rails, stop, behind, setting("approach-distance", 32, 0, 128) + length + size));
        Collections.reverse(blocks);
        int at = blocks.size() - 1;
        List<Track.Pos> forward = Track.trace(rails, stop, ahead, length + size + 1);
        blocks.addAll(forward.subList(1, forward.size()));
        if (blocks.size() < length) return Result.TOO_SHORT;
        Line line = line(rails, blocks);
        Train train = new Train(level, null, line, blocks, rails, setting("max-length", 1000, 16, 10000), power);
        // The head stops half a train past the sign, so the middle of the train is next to it.
        double middle = Math.min(line.length(), line.distanceOf(at) + offset + (cars - 1) * Train.SPACING / 2);
        double arrival = Math.max(middle, (cars - 1) * Train.SPACING);
        train.stop(arrival, setting("boarding-seconds", 15, 3, 600) * 20);
        train.destination(station, arrival);
        return add(train, cars);
    }

    /** Whether a train already stands at the rail or is on its way to it. */
    private boolean waiting(Level level, Track.Pos stop) {
        var point = new Line.Point(stop.x() + 0.5, stop.y(), stop.z() + 0.5);
        return trains.stream().anyMatch(train -> train.level == level && (train.bound(stop) || train.near(point, 2.5)));
    }

    /** What powered rails say to a train, or null when they are to be ignored. */
    private Train.Power powered(Level level) {
        if (!plugin.getConfig().getBoolean("powered-rails", true)) return null;
        return pos -> {
            BaseFullChunk chunk = (BaseFullChunk) level.getChunkIfLoaded(pos.x() >> 4, pos.z() >> 4);
            if (chunk == null || chunk.getBlockId(pos.x() & 15, pos.y(), pos.z() & 15) != Block.POWERED_RAIL) return 0;
            return (chunk.getBlockData(pos.x() & 15, pos.y(), pos.z() & 15) & 8) != 0 ? 2 : 1;
        };
    }

    /** The wanted side if the rail goes that way, else one it does go: curves and ends do not have every side. */
    static Track.Side sideToward(Track.Rails rails, Track.Pos at, Track.Side wanted) {
        if (Track.neighbour(rails, at, wanted) != null) return wanted;
        for (Track.Side side : Track.Side.values())
            if (side != wanted.opposite() && Track.neighbour(rails, at, side) != null) return side;
        for (Track.Side side : Track.Side.values())
            if (Track.neighbour(rails, at, side) != null) return side;
        return wanted;
    }

    /** A train at the start of a recorded route. */
    Result run(String name, int count) {
        Routes.Route route = plugin.routes().get(name);
        if (route == null) return Result.NO_ROUTE;
        if (trains.size() >= setting("max-trains", 16, 1, 64)) return Result.FULL;
        if (trains.stream().anyMatch(t -> name.equals(t.route) && !t.departed())) return Result.HERE;
        Level level = plugin.getServer().getLevelByName(route.world());
        if (level == null) return Result.NO_WORLD;
        Track.Pos first = route.points().get(0);
        if (!level.loadChunk(first.x() >> 4, first.z() >> 4, false)) return Result.NO_WORLD;
        Track.Rails rails = route.rails() ? rails(level) : null;
        Line line = line(rails, route.points());
        int cars = Math.max(1, Math.min(maxCars(), count));
        if (line.length() < (cars - 1) * Train.SPACING) return Result.TOO_SHORT;
        Train train = new Train(level, name, line, route.rails() ? route.points() : null, rails, 0, route.rails() ? powered(level) : null);
        route.stops().forEach((index, seconds) -> {
            if (index >= 0 && index < line.size()) train.stop(Math.max(line.distanceOf(index), (cars - 1) * Train.SPACING), seconds * 20);
        });
        train.stop((cars - 1) * Train.SPACING, setting("boarding-seconds", 15, 3, 600) * 20);
        return add(train, cars);
    }

    private Result add(Train train, int cars) {
        if (!train.spawn(cars)) {
            train.remove();
            return Result.NO_WORLD;
        }
        trains.add(train);
        return Result.OK;
    }

    void tick() {
        ticks++;
        if (!trains.isEmpty()) {
            double speed = Math.max(0.05, Math.min(0.8, plugin.getConfig().getDouble("speed", 0.3)));
            speed = Math.min(speed, plugin.models().maximum() / 72.0);
            for (var it = trains.iterator(); it.hasNext(); ) {
                Train train = it.next();
                if (!train.tick(speed, trains)) {
                    train.remove();
                    it.remove();
                    continue;
                }
                Line.Point stop = train.reached();
                if (stop != null && plugin.npcs() != null)
                    plugin.npcs().arrived(train.level, new cn.nukkit.math.Vector3(stop.x(), stop.y(), stop.z()));
            }
        }
        if (ticks % 20 == 0) {
            int radius = setting("idle-radius", 96, 16, 512), seconds = setting("idle-seconds", 30, 5, 3600);
            trains.removeIf(train -> {
                if (!train.abandoned(radius, seconds)) return false;
                train.remove();
                return true;
            });
            departures(radius);
        }
    }

    /** Called once a second. A route departs only when somebody is near it and its last train is gone. */
    private void departures(int radius) {
        for (String name : plugin.routes().names()) {
            Routes.Route route = plugin.routes().get(name);
            if (route.every() <= 0) continue;
            int passed = since.merge(name, 1, Integer::sum);
            if (passed < route.every()) continue;
            if (trains.stream().anyMatch(t -> name.equals(t.route))) continue;
            Level level = plugin.getServer().getLevelByName(route.world());
            if (level == null || !watched(level, route, radius)) continue;
            if (run(name, route.cars()) == Result.OK) since.put(name, 0);
        }
    }

    private static boolean watched(Level level, Routes.Route route, int radius) {
        var players = level.getPlayers().values();
        if (players.isEmpty()) return false;
        List<Integer> places = new ArrayList<>(route.stops().keySet());
        places.add(0);
        for (int index : places) {
            if (index < 0 || index >= route.points().size()) continue;
            Track.Pos p = route.points().get(index);
            for (var player : players) {
                double dx = player.x - p.x(), dz = player.z - p.z();
                if (dx * dx + dz * dz <= (double) radius * radius) return true;
            }
        }
        return false;
    }

    TurnoutLock.Why lock(String world, Track.Pos rail) {
        var why = TurnoutLock.Why.FREE;
        for (Train train : trains) if (train.level.getFolderName().equals(world)) why = why.or(train.lock(rail));
        return why;
    }

    void switched(String world, Track.Pos rail) {
        for (Train train : trains) if (train.level.getFolderName().equals(world)) train.switched(rail);
    }

    int count() {
        return trains.size();
    }

    int clear() {
        int count = trains.size();
        trains.forEach(Train::remove);
        trains.clear();
        return count;
    }
}
