package dev.toka.train;

/** Whether a switch may be thrown by hand, by where the trains are. Pure. */
final class TurnoutLock {
    /** Blocks kept free beyond the stopping distance, also enough for the line behind the switch to be read again. */
    static final double MARGIN = 16;
    /** The distance of a rail that is not on the way of a train; 0 is one under it. */
    static final double ELSEWHERE = Double.POSITIVE_INFINITY;

    /** The later ones count for more. */
    enum Why {
        FREE, COMING, OCCUPIED;

        Why or(Why other) {
            return other.compareTo(this) > 0 ? other : this;
        }
    }

    private TurnoutLock() {}

    static double stopping(double speed, double braking) {
        return speed * speed / (2 * braking);
    }

    static Why check(double distance, double stopping, boolean moving) {
        if (distance <= 0) return Why.OCCUPIED;
        return moving && distance <= stopping + MARGIN ? Why.COMING : Why.FREE;
    }
}
