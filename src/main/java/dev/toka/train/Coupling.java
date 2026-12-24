package dev.toka.train;

/** Whether two standing trains touch end to end on one straight. Pure. */
final class Coupling {
    private Coupling() {}

    /**
     * @param a the head of one train, which runs on from there the way {@code aWay} points for {@code aLength} blocks
     * @return 1 when the other train stands behind it, -1 when in front of its head, 0 when they do not touch
     */
    static int meets(Track.Pos a, Track.Side aWay, int aLength, Track.Pos b, Track.Side bWay, int bLength) {
        if (bWay != aWay && bWay != aWay.opposite()) return 0;
        // The end of the other train that is nearest the head of the first one, and the farthest, along its way.
        Track.Pos near = bWay == aWay ? b : far(b, bWay, bLength), away = bWay == aWay ? far(b, bWay, bLength) : b;
        if (far(a, aWay, aLength + 1).equals(near)) return 1;
        return far(away, aWay, 2).equals(a) ? -1 : 0;
    }

    private static Track.Pos far(Track.Pos from, Track.Side way, int length) {
        return new Track.Pos(from.x() + way.dx * (length - 1), from.y(), from.z() + way.dz * (length - 1));
    }
}
