package dev.toka.train;

import cn.nukkit.level.Level;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A row of cars driven along a line, the first car leading. */
final class Train {
    /** Blocks between the middles of two cars. */
    static final double SPACING = 1.5;
    private static final int END_TICKS = 100;

    /** 0 not a powered rail, 1 a powered rail without power, 2 with power. */
    interface Power {
        int at(Track.Pos pos);
    }

    private final Power power;
    private boolean held;
    /** Set when the head reaches a stop on the way, until it is asked for. */
    private boolean reached;
    private double start;

    final Level level;
    final String route;
    private final Line line;
    private final List<TrainCart> carts = new ArrayList<>();
    /** Distance on the line where the head waits, and for how many ticks. */
    private final TreeMap<Double, Integer> stops = new TreeMap<>();
    /** Rails to check or to extend along; null for a line off the rails. */
    private final Track.Rails rails;
    private final List<Track.Pos> blocks;
    private int extendLimit;
    private double head;
    /** The rail a called train is coming to, and the distance its head waits at there. */
    private Track.Pos destination;
    private double arrival;
    private int waiting, ended, blocked, unseen;

    Train(Level level, String route, Line line, List<Track.Pos> blocks, Track.Rails rails, int extendLimit, Power power) {
        this.power = power;
        this.level = level;
        this.route = route;
        this.line = line;
        this.blocks = blocks == null ? null : new ArrayList<>(blocks);
        this.rails = rails;
        this.extendLimit = extendLimit;
    }

    void stop(double distance, int ticks) {
        stops.merge(distance, ticks, Integer::max);
    }

    void stops(Map<Double, Integer> all) {
        all.forEach(this::stop);
    }

    void destination(Track.Pos pos, double distance) {
        destination = pos;
        arrival = distance;
    }

    /** Whether the train was called to the rail and has not left it yet. */
    boolean bound(Track.Pos pos) {
        return pos.equals(destination) && head <= arrival + 4;
    }

    /** Puts the cars on the line, the last one at its start. False when a car cannot be created. */
    boolean spawn(int count) {
        head = Math.min(line.length(), (count - 1) * SPACING);
        for (int i = 0; i < count; i++) {
            Line.Point point = line.at(head - i * SPACING);
            var chunk = level.getChunk((int) Math.floor(point.x()) >> 4, (int) Math.floor(point.z()) >> 4, false);
            if (chunk == null) return false;
            var cart = new TrainCart(chunk, cn.nukkit.entity.Entity.getDefaultNBT(new cn.nukkit.math.Vector3(point.x(), point.y(), point.z())));
            if (!carts.isEmpty()) cart.paid = carts.get(0).paid;
            carts.add(cart);
            cart.spawnToAll();
        }
        // The stop the head is already on is waited at first.
        takeStop(-1, head);
        start = head;
        place();
        return true;
    }

    private void takeStop(double from, double to) {
        for (Iterator<Map.Entry<Double, Integer>> it = stops.entrySet().iterator(); it.hasNext(); ) {
            var stop = it.next();
            if (stop.getKey() <= from || stop.getKey() > to) continue;
            head = stop.getKey();
            waiting = stop.getValue();
            reached |= from >= 0;
            it.remove();
            return;
        }
    }

    /** Where the train has just come to a stop, once for each stop; else null. */
    Line.Point reached() {
        if (!reached) return null;
        reached = false;
        return line.at(head);
    }

    /** False when the train is finished and has to be removed. */
    boolean tick(double speed, List<Train> others) {
        // A hit does nothing while anyone is aboard.
        if (ridden()) carts.forEach(cart -> cart.broken = false);
        // One car gone takes the whole train with it.
        if (carts.isEmpty() || carts.stream().anyMatch(cart -> cart.closed || cart.broken)) return false;
        // Powered rails are a station: without power the train holds once its middle reaches the middle of them.
        if (power != null && blocks != null) {
            int state = station(head - (carts.size() - 1) * SPACING / 2);
            if (state == 1) {
                held = true;
                if (waiting > 0) waiting--;
                return true;
            }
            if (held && state == 2) waiting = 0;
            held = false;
        }
        if (waiting > 0) {
            waiting--;
            return true;
        }
        extend();
        if (head >= line.length()) return ++ended < END_TICKS;
        double target = Math.min(line.length(), head + speed);
        Line.Point front = line.at(Math.min(line.length(), target + 1));
        for (Train other : others)
            if (other != this && other.level == level && other.occupies(front))
                return ++blocked < 20 * 60;
        blocked = 0;
        if (rails != null && blocks != null) {
            Track.Pos ahead = blocks.get(Math.min(blocks.size() - 1, line.indexAt(target) + 1));
            // A rail that was taken away ends the run; an unloaded chunk does too, as nothing is there to look at.
            if (rails.shape(ahead.x(), ahead.y(), ahead.z()) < 0) return false;
        }
        double before = head;
        head = target;
        takeStop(before, target);
        place();
        return true;
    }

    /** The power of the station the distance is in, from its middle on; 0 before the middle and off powered rails. */
    private int station(double distance) {
        int at = Math.min(blocks.size() - 1, line.indexAt(distance + 0.5));
        if (power.at(blocks.get(at)) == 0) return 0;
        int first = at, last = at;
        while (first > 0 && power.at(blocks.get(first - 1)) != 0) first--;
        while (last < blocks.size() - 1 && power.at(blocks.get(last + 1)) != 0) last++;
        double middle = (line.distanceOf(first) + line.distanceOf(last)) / 2;
        return distance + 0.001 < middle ? 0 : power.at(blocks.get(line.indexAt(middle + 0.001)));
    }

    /** A train without a recorded route finds its rails a little ahead of itself, so switches count as they are then. */
    private void extend() {
        // A station ahead is read to its far end, to know where its middle is.
        while (extendLimit > 0 && blocks != null && blocks.size() > 1
                && (line.length() - head < 4 || power != null && power.at(blocks.get(blocks.size() - 1)) != 0)) {
            Track.Pos next = Track.next(rails, blocks.get(blocks.size() - 2), blocks.get(blocks.size() - 1));
            if (next == null) return;
            blocks.add(next);
            line.add(Trains.point(rails, next));
            extendLimit--;
        }
    }

    /** How far off a rail on the way is, 0 for one under the train and {@link TurnoutLock#ELSEWHERE} for any other. */
    private double distanceTo(Track.Pos pos) {
        if (blocks == null) return near(new Line.Point(pos.x() + 0.5, pos.y(), pos.z() + 0.5), 1.5) ? 0 : TurnoutLock.ELSEWHERE;
        int at = onTheWay(pos);
        if (at < 0) return TurnoutLock.ELSEWHERE;
        return line.distanceOf(at) <= head + 1 ? 0 : line.distanceOf(at) - head;
    }

    private int onTheWay(Track.Pos pos) {
        double tail = head - (carts.size() - 1) * SPACING;
        for (int i = line.indexAt(Math.max(0, tail - 1)); i < blocks.size(); i++)
            if (blocks.get(i).equals(pos) && line.distanceOf(i) > tail - 1) return i;
        return -1;
    }

    /** Whether the rails up to there were settled when the train was called: they lead to where it was called to. */
    private boolean settled(double distance) {
        return route == null && head + distance <= arrival;
    }

    /** Whether a switch at that rail has to stay as it is for this train, which stops within a tick. */
    TurnoutLock.Why lock(Track.Pos pos) {
        double distance = distanceTo(pos);
        if (distance > 0 && settled(distance)) return TurnoutLock.Why.COMING;
        return TurnoutLock.check(distance, 0, !held && waiting == 0);
    }

    /** A switch was set the other way: a train without a recorded route follows it as it is now if it is far enough. */
    void switched(Track.Pos pos) {
        if (route != null || blocks == null || distanceTo(pos) == TurnoutLock.ELSEWHERE || lock(pos) != TurnoutLock.Why.FREE) return;
        int keep = onTheWay(pos) + 1;
        extendLimit += blocks.size() - keep;
        blocks.subList(keep, blocks.size()).clear();
        line.truncate(keep);
    }

    /** Whether the train has gone more than a few blocks from where it was made. */
    boolean departed() {
        return head - start > 4;
    }

    private boolean occupies(Line.Point point) {
        return near(point, 1);
    }

    boolean near(Line.Point point, double distance) {
        for (TrainCart cart : carts) {
            double dx = cart.x - point.x(), dy = cart.y - TrainCart.ON_RAIL - point.y(), dz = cart.z - point.z();
            if (dx * dx + dy * dy + dz * dz < distance * distance) return true;
        }
        return false;
    }

    private void place() {
        for (int i = 0; i < carts.size(); i++) {
            double distance = head - i * SPACING;
            Line.Point point = line.at(distance);
            carts.get(i).place(point.x(), point.y(), point.z(), line.yaw(distance));
        }
    }

    boolean ridden() {
        return carts.stream().anyMatch(cart -> !cart.getPassengers().isEmpty());
    }

    /** True once nobody was near for the given number of checks, one a second. */
    boolean abandoned(double radius, int seconds) {
        if (ridden() || carts.isEmpty()) {
            unseen = 0;
            return false;
        }
        TrainCart front = carts.get(0);
        boolean near = level.getPlayers().values().stream().anyMatch(p -> p.distanceSquared(front) <= radius * radius);
        unseen = near ? 0 : unseen + 1;
        return unseen >= seconds;
    }

    void remove() {
        carts.forEach(TrainCart::close);
        carts.clear();
    }
}
