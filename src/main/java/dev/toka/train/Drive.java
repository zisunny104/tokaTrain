package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/**
 * One run of a set of cars: where it is on the rails and where it will stop. Positions count rails: at 0 the set stands
 * where it started, and the tail of a set at position s is on rail s, its head on rail s + length - 1.
 */
final class Drive {
    /**
     * What a tick came to: on its way; held by a chunk ahead that is not loaded; brought to a stand on the way; at the
     * place it was to stop at; or at the end of the line.
     */
    enum State { MOVING, WAITING, STOPPED, ARRIVED, END }

    /** What the run asks of the world besides the rails. */
    interface Ground {
        boolean powered(Track.Pos pos);

        boolean loaded(int chunkX, int chunkZ);
    }

    private final double acceleration, brakingRate;
    /** What running without power or brake loses each tick: from 0.4 to a halt takes about 40 seconds. */
    private static final double COASTING = 0.0005;
    static final double MAX_SPEED = 80.0 / 72;
    private static final int LIMIT = 20000;

    static double speedLimit(double configured) {
        return Double.isFinite(configured) ? Math.max(1.0 / 72, Math.min(MAX_SPEED, configured)) : MAX_SPEED;
    }

    private double headDistance(double tail) {
        return path.distance(tail + length - 1);
    }

    private double stoppingDistance() {
        return TurnoutLock.stopping(speed, brakingRate);
    }

    final CarPath path;
    private final List<Track.Pos> blocks = new ArrayList<>();
    private final Ground ground;
    private final Track.Rails rails;
    private final int length;
    private final boolean stations;
    /** Whether the cars fit as blocks with the head on a rail, heading from there toward the tail. */
    private final java.util.function.BiPredicate<Track.Pos, Track.Side> fits;
    private boolean reversing;
    /** A lever at or below this brakes as hard as there is, whatever else was asked. */
    static final double EMERGENCY = -8;

    double position, speed;
    /** Set while a driver holds the speed; else it runs by itself up to the most. */
    boolean manual;
    /** Whether a stop was asked for: then it runs there by itself. */
    private boolean asked;
    /** The position to stop at, or -1 while none is known. */
    private int target = -1;
    private boolean end, left;
    private int scanned;

    /** @param straight the rails under the set, from its tail to its head */
    Drive(Track.Rails rails, Ground ground, List<Track.Pos> straight, boolean stations,
            java.util.function.BiPredicate<Track.Pos, Track.Side> fits) {
        this(rails, ground, straight, stations, fits, TrainModels.STANDARD);
    }

    Drive(Track.Rails rails, Ground ground, List<Track.Pos> straight, boolean stations,
            java.util.function.BiPredicate<Track.Pos, Track.Side> fits, TrainModels.Model model) {
        path = new CarPath(model.body());
        acceleration = model.powerPerTick();
        brakingRate = model.brakePerTick();
        this.fits = fits;
        this.ground = ground;
        this.rails = rails;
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
        double horizon = headDistance(position) + Math.max(96, stoppingDistance() + length + 40);
        if (blocks.size() >= LIMIT) { end = true; return; }
        if (end || path.distance(blocks.size() - 1) >= horizon) return;
        // Rebuild the smoothed end in small batches rather than once per appended rail.
        do {
            Track.Pos current = blocks.get(blocks.size() - 1);
            end = true;
            Track.Pos next = Track.onward(rails, blocks.get(blocks.size() - 2), current,
                    (x, z) -> end = ground.loaded(x, z));
            if (next == null) return;
            end = false;
            add(next);
        } while (blocks.size() < LIMIT && (blocks.size() % 8 != 0 || path.distance(blocks.size() - 1) < horizon));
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
        return ground.powered(blocks.get(index));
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
        if (at + length > blocks.size() && !end) return;
        if (at >= position && at + length <= blocks.size()
                && headDistance(at) >= headDistance(position) + stoppingDistance() && canStand(at)) target = at;
        else scanned = last + 1;
    }

    /** Stops at the first place ahead the set can stand. False when none is in what is known of the line. */
    boolean stop() {
        if (reversing) return true;
        for (int at = (int) Math.ceil(path.place(headDistance(position) + stoppingDistance()) - length + 1); at + length <= blocks.size(); at++) {
            if (canStand(at)) {
                target = at;
                asked = true;
                return true;
            }
        }
        return false;
    }

    /** Whether a stop was asked for that the driver can still take back. */
    boolean asked() {
        return asked && !reversing;
    }

    /** Takes back a stop that was asked for: the lever is in charge again. */
    void cancelStop() {
        if (!asked()) return;
        asked = false;
        target = -1;
    }

    /**
     * Moves on by one tick. It comes to rest where it was to stop, where the line gives no way on, or where the driver
     * brings it to a stand; it is never sent anywhere it was not asked to go.
     *
     * @param lever what the driver does: above 0 speeds up, below 0 brakes, 0 coasts
     */
    State tick(double lever, double most) {
        if (reversing) {
            speed = Math.min(0.1, speedLimit(most));
            double next = headDistance(position) - speed;
            position = next <= headDistance(target) ? target : path.place(next) - length + 1;
            if (position > target) return State.MOVING;
            speed = 0;
            reversing = false;
            return State.ARRIVED;
        }
        extend();
        findStation();
        double limit = blocks.size() - length;
        double goal = target >= 0 ? target : limit;
        double head = headDistance(position), destination = headDistance(goal);
        double braking = Math.sqrt(2 * brakingRate * Math.max(0, destination - head));
        double wanted = lever <= EMERGENCY ? speed + brakingRate * EMERGENCY
                : !manual || asked ? speed + acceleration
                : speed + (lever > 0 ? acceleration * lever / 2 : lever < 0 ? brakingRate * lever : -COASTING);
        double before = speed;
        double safe = path.safeSpeed(head, length, speedLimit(most), stoppingDistance() + 12, brakingRate);
        // Never faster than it can still stop at the goal from, and not so slow near it that it never gets there.
        speed = Math.max(0, Math.min(Math.min(safe, wanted), Math.max(0.02, braking)));
        if (speed == 0 && position < goal) return before > 0 || lever < 0 ? State.STOPPED : State.MOVING;
        if (position < goal) position = head + speed >= destination ? goal : path.place(head + speed) - length + 1;
        if (position < goal) return State.MOVING;
        speed = 0;
        if (target >= 0) return State.ARRIVED;
        if (end) return State.END;
        // Waiting for chunks ahead is not an arrival, but the brake still brings it to a stand.
        return lever < 0 ? State.STOPPED : State.WAITING;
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

    /**
     * Forgets where it was going to stop and reads the line beyond the head again, to drive on from a halt: a switch may
     * have been set the other way since.
     */
    void resume() {
        target = -1;
        asked = false;
        reversing = false;
        speed = 0;
        readFrom((int) Math.ceil(position) + length);
    }

    /** Reads the line again from that rail on. */
    private void readFrom(int keep) {
        if (keep < blocks.size()) {
            blocks.subList(keep, blocks.size()).clear();
            path.truncate(keep);
        }
        end = false;
        scanned = Math.max(length, Math.min(scanned, blocks.size()));
        extend();
    }

    /** Where a rail first comes in what the set is on or still runs over; -1 when it does not. */
    private int onTheWay(Track.Pos pos) {
        int first = reversing ? target : (int) Math.floor(position);
        int last = reversing ? (int) Math.ceil(position) + length : blocks.size();
        for (int i = Math.max(0, first); i < last; i++) if (blocks.get(i).equals(pos)) return i;
        return -1;
    }

    /** How far off a rail on the way is, 0 for one under the set and {@link TurnoutLock#ELSEWHERE} for any other. */
    double distanceTo(Track.Pos pos) {
        int at = onTheWay(pos);
        if (at < 0) return TurnoutLock.ELSEWHERE;
        if (at < Math.floor(position)) return path.distance(position) - path.distance(at);
        return at < Math.ceil(position) + length ? 0 : path.distance(at) - headDistance(position);
    }

    /** Whether a switch at that rail has to stay as it is for this set. */
    TurnoutLock.Why lock(Track.Pos pos, boolean moving) {
        double distance = distanceTo(pos);
        // Going back it keeps to the rails it came over.
        if (reversing && distance > 0 && distance < TurnoutLock.ELSEWHERE) return TurnoutLock.Why.COMING;
        return TurnoutLock.check(distance, stoppingDistance(), moving);
    }

    /** Whether a switch is close enough ahead for the driver to be told, with time left before it is locked. */
    boolean approaches(Track.Pos pos) {
        double distance = distanceTo(pos);
        return !reversing && distance > 0 && distance <= stoppingDistance() + TurnoutLock.MARGIN + 32;
    }

    /** A switch was set the other way: one still far enough ahead is followed as it is now. */
    void switched(Track.Pos pos) {
        if (reversing || distanceTo(pos) == TurnoutLock.ELSEWHERE || lock(pos, true) != TurnoutLock.Why.FREE) return;
        int at = onTheWay(pos);
        boolean stop = asked, beyond = target >= 0 && target + length > at;
        if (beyond) {
            target = -1;
            asked = false;
        }
        readFrom(at + 1);
        if (beyond && stop) stop();
    }

    /** Moves onto the rail it is partly on where the set can stand, the nearer one first; false when neither takes it. */
    boolean settle() {
        int below = (int) Math.floor(position), above = (int) Math.ceil(position);
        int near = position - below < 0.5 ? below : above;
        for (int at : new int[]{near, near == below ? above : below}) {
            if (!canStand(at)) continue;
            position = at;
            speed = 0;
            return true;
        }
        return false;
    }

    /** How many rails are left before the end of the line, or -1 while no end is in sight. */
    int remaining() {
        return end ? (int) Math.floor(blocks.size() - length - position) : -1;
    }

    /** The rail the head is on or just past. */
    Track.Pos front() {
        return blocks.get(Math.min(blocks.size() - 1, (int) position + length - 1));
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
