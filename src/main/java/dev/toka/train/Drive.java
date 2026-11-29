package dev.toka.train;

import cn.nukkit.block.Block;
import cn.nukkit.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * One run of a set of cars: where it is on the rails and where it will stop. Positions count rails: at 0 the set stands
 * where it started, and the tail of a set at position s is on rail s, its head on rail s + length - 1.
 */
final class Drive {
    private static final double ACCELERATION = 0.004;
    /** What running without power or brake loses each tick: from 0.4 to a halt takes about 40 seconds. */
    private static final double COASTING = 0.0005;
    /** How many rails ahead of the head are read. */
    private static final int AHEAD = 160, LIMIT = 20000;

    final CarPath path = new CarPath();
    private final List<Track.Pos> blocks = new ArrayList<>();
    private final Level level;
    private final Track.Rails rails;
    private final int length;
    private final boolean stations;
    /** Whether the cars fit as blocks with the head on a rail, heading from there toward the tail. */
    private final java.util.function.BiPredicate<Track.Pos, Track.Side> fits;
    private boolean reversing, searchedEnd;
    /** A lever at or below this brakes as hard as there is, whatever else was asked. */
    static final double EMERGENCY = -8;

    double position, speed;
    /** Set while a driver holds the speed; else it runs by itself up to the most. */
    boolean manual;
    /** Whether a stop was asked for: then it runs there by itself. */
    private boolean asked;
    /** The position to stop at, or -1 while none is known. */
    private int target = -1;
    private boolean end, left, halted;
    private int scanned;

    /** @param straight the rails under the set, from its tail to its head */
    Drive(Level level, List<Track.Pos> straight, boolean stations, java.util.function.BiPredicate<Track.Pos, Track.Side> fits) {
        this.fits = fits;
        this.level = level;
        this.rails = Trains.rails(level);
        this.length = straight.size();
        this.stations = stations;
        straight.forEach(this::add);
        scanned = length;
        extend();
    }

    private void add(Track.Pos pos) {
        blocks.add(pos);
        path.add(Trains.point(rails, pos));
    }

    private void extend() {
        while (!end && blocks.size() < Math.min(LIMIT, position + length + AHEAD)) {
            Track.Pos current = blocks.get(blocks.size() - 1);
            Track.Pos next = Track.onward(rails, blocks.get(blocks.size() - 2), current);
            if (next == null) {
                // An unloaded chunk is not the end of the line.
                if (level.getChunkIfLoaded((current.x() + Integer.signum(current.x() - blocks.get(blocks.size() - 2).x())) >> 4,
                        (current.z() + Integer.signum(current.z() - blocks.get(blocks.size() - 2).z())) >> 4) != null) end = true;
                return;
            }
            add(next);
        }
        if (blocks.size() >= LIMIT) end = true;
    }

    /** The rail at the head and the ones around where it should go on, for the log. */
    String ahead() {
        Track.Pos head = blocks.get(length - 1), behind = blocks.get(length - 2);
        var text = new StringBuilder("head " + head.x() + " " + head.y() + " " + head.z() + " shape " + shape(head));
        int dx = head.x() - behind.x(), dz = head.z() - behind.z();
        for (int step = 1; step <= 3; step++)
            text.append(", +").append(step).append(" shape ")
                    .append(rails.shape(head.x() + dx * step, head.y(), head.z() + dz * step));
        return text.toString();
    }

    /** Whether the whole set can stand as blocks at a position: flat, straight rails all one way. */
    private boolean canStand(int at) {
        if (at < 0 || at + length > blocks.size()) return false;
        int shape = shape(blocks.get(at));
        if (shape != 0 && shape != 1) return false;
        for (int i = at + 1; i < at + length; i++) if (shape(blocks.get(i)) != shape) return false;
        return fits.test(blocks.get(at + length - 1), toward(at + length - 1));
    }

    private Track.Side toward(int head) {
        Track.Pos front = blocks.get(head), behind = blocks.get(head - 1);
        for (Track.Side side : Track.Side.values())
            if (front.x() + side.dx == behind.x() && front.z() + side.dz == behind.z()) return side;
        return Track.Side.SOUTH;
    }

    private int shape(Track.Pos pos) {
        return rails.shape(pos.x(), pos.y(), pos.z());
    }

    private boolean powered(int index) {
        Track.Pos pos = blocks.get(index);
        return level.getBlockIdAt(pos.x(), pos.y(), pos.z()) == Block.POWERED_RAIL;
    }

    /** Looks for the next station ahead: the set stops with its middle at the middle of the powered rails. */
    private void findStation() {
        if (!stations || target >= 0) return;
        // The station it starts from is left first.
        while (!left && scanned < blocks.size()) {
            if (!powered(scanned)) left = true;
            else scanned++;
        }
        while (scanned < blocks.size() && !powered(scanned)) scanned++;
        if (scanned >= blocks.size()) return;
        int last = scanned;
        while (last + 1 < blocks.size() && powered(last + 1)) last++;
        // Its far end is not read yet.
        if (last == blocks.size() - 1 && !end) return;
        int at = (int) Math.round((scanned + last) / 2.0 - (length - 1) / 2.0);
        if (at >= position + speed * speed / (2 * ACCELERATION) && canStand(at)) target = at;
        else scanned = last + 1;
    }

    /** Stops at the first place ahead the set can stand. False when none is in what is known of the line. */
    boolean stop() {
        if (reversing) return true;
        for (int at = (int) Math.ceil(position + speed * speed / (2 * ACCELERATION)); at + length <= blocks.size(); at++) {
            if (canStand(at)) {
                target = at;
                asked = true;
                return true;
            }
        }
        return false;
    }

    /**
     * Moves on by one tick. True once it has come to rest, either at its stop or where the line gives no way on.
     *
     * @param lever what the driver does: above 0 speeds up, below 0 brakes, 0 coasts
     */
    boolean tick(double lever, double most) {
        if (reversing) {
            speed = 0.1;
            position = Math.max(target, position - speed);
            if (position > target) return false;
            speed = 0;
            reversing = false;
            return true;
        }
        extend();
        findStation();
        double limit = blocks.size() - length;
        // Searched once: looking for room is not for every tick.
        if (end && target < 0 && !searchedEnd) {
            searchedEnd = true;
            for (int at = (int) limit; at >= position; at--) {
                if (canStand(at)) {
                    target = at;
                    break;
                }
            }
        }
        double goal = target >= 0 ? target : limit;
        double braking = Math.sqrt(2 * ACCELERATION * Math.max(0, goal - position));
        double wanted = lever <= EMERGENCY ? speed + ACCELERATION * EMERGENCY
                : !manual || asked ? speed + ACCELERATION
                : speed + (lever > 0 ? ACCELERATION * lever / 2 : lever < 0 ? ACCELERATION * lever : -COASTING);
        // Never faster than it can still stop at the goal from, and not so slow near it that it never gets there.
        speed = Math.max(0, Math.min(Math.min(most, wanted), Math.max(0.02, braking)));
        // Braked to a stand on the way: it waits there for the lever.
        if (speed == 0 && position < goal) return false;
        position = Math.min(goal, position + speed);
        if (position < goal) return false;
        speed = 0;
        // Waiting for chunks ahead is not an arrival.
        return target >= 0 || end;
    }

    /** Goes back to the last place behind where the set can stand. False when there is none. */
    boolean back() {
        for (int at = (int) Math.floor(position); at >= 0; at--) {
            if (canStand(at)) {
                target = at;
                asked = true;
                reversing = true;
                return true;
            }
        }
        return false;
    }

    /** Forgets where it was going to stop, to drive on after it could not stand. */
    void resume() {
        target = -1;
        asked = false;
        reversing = false;
        searchedEnd = false;
    }

    /** Where it is and what the rails there are like, for the log. */
    String where() {
        var text = new StringBuilder("rail " + Math.round(position) + ", " + blocks.size() + " read, line " + (end ? "ends" : "goes on") + "; head end");
        int head = Math.min(blocks.size() - 1, (int) position + length - 1);
        for (int i = Math.max(0, head - 5); i <= Math.min(blocks.size() - 1, head + 2); i++) {
            Track.Pos pos = blocks.get(i);
            text.append(" [").append(pos.x()).append(' ').append(pos.y()).append(' ').append(pos.z()).append(" s").append(shape(pos)).append(']');
        }
        return text.toString();
    }

    /** Whether it knows where it is going to stop. */
    boolean stopping() {
        return asked || target >= 0;
    }

    /** Whether it rests where it can be built as blocks again. */
    boolean standable() {
        return position == Math.floor(position) && canStand((int) position);
    }

    /** The rail at the head end, once at rest. */
    Track.Pos head() {
        return blocks.get((int) position + length - 1);
    }

    /** The way from the head end toward the tail, once at rest. */
    Track.Side heading() {
        Track.Pos head = head(), behind = blocks.get((int) position + length - 2);
        for (Track.Side side : Track.Side.values())
            if (head.x() + side.dx == behind.x() && head.z() + side.dz == behind.z()) return side;
        return Track.Side.SOUTH;
    }

    /** The rails under the set from tail to head, to set off again from here. */
    List<Track.Pos> under() {
        return List.copyOf(blocks.subList((int) position, (int) position + length));
    }
}
