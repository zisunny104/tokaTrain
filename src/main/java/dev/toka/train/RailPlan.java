package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/** A piece of line to be laid, worked out from its steps: straight on, turns, climbs. Pure. */
final class RailPlan {
    static final int MAX = 256;

    enum Kind { STRAIGHT, LEFT, RIGHT, UP, DOWN, STATION }

    record Step(Kind kind, int count) {}

    /** @param shape the vanilla rail orientation; @param heading the way the line runs on from this rail */
    record Rail(Track.Pos pos, int shape, boolean powered, Track.Side heading) {}

    private final Track.Pos start;
    private final Track.Side heading;
    private final List<Step> steps = new ArrayList<>();

    RailPlan(Track.Pos start, Track.Side heading) {
        this.start = start;
        this.heading = heading;
    }

    /** False when the line would get longer than {@link #MAX} rails; nothing is added then. A turn is one rail. */
    boolean add(Kind kind, int count) {
        if (kind == Kind.LEFT || kind == Kind.RIGHT) count = 1;
        if (count < 1 || count > MAX - steps.stream().mapToInt(Step::count).sum()) return false;
        steps.add(new Step(kind, count));
        return true;
    }

    /** Takes the last step away; false when there is none. */
    boolean back() {
        if (steps.isEmpty()) return false;
        steps.remove(steps.size() - 1);
        return true;
    }

    List<Rail> rails() {
        List<Rail> rails = new ArrayList<>();
        int x = start.x(), y = start.y(), z = start.z();
        Track.Side way = heading;
        for (Step step : steps) {
            for (int i = 0; i < step.count(); i++) {
                int at = y, shape;
                switch (step.kind()) {
                    case LEFT, RIGHT -> {
                        Track.Side right = CarLayout.right(way);
                        Track.Side out = step.kind() == Kind.RIGHT ? right : right.opposite();
                        shape = curve(way.opposite(), out);
                        way = out;
                    }
                    case UP -> {
                        shape = ascending(way);
                        y++;
                    }
                    case DOWN -> {
                        shape = ascending(way.opposite());
                        at = --y;
                    }
                    default -> shape = way.dz != 0 ? 0 : 1;
                }
                rails.add(new Rail(new Track.Pos(x, at, z), shape, step.kind() == Kind.STATION, way));
                x += way.dx;
                z += way.dz;
            }
        }
        return rails;
    }

    private static int ascending(Track.Side up) {
        return switch (up) {
            case EAST -> 2;
            case WEST -> 3;
            case NORTH -> 4;
            case SOUTH -> 5;
        };
    }

    /** The shape of the curve joining two sides at right angles. */
    private static int curve(Track.Side a, Track.Side b) {
        boolean south = a == Track.Side.SOUTH || b == Track.Side.SOUTH;
        boolean east = a == Track.Side.EAST || b == Track.Side.EAST;
        return south ? (east ? 6 : 7) : (east ? 9 : 8);
    }
}
