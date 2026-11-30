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
    /** Where in the steps each thing added begins. */
    private final List<Integer> marks = new ArrayList<>();

    RailPlan(Track.Pos start, Track.Side heading) {
        this.start = start;
        this.heading = heading;
    }

    /** False when the line would get longer than {@link #MAX} rails; nothing is added then. A turn is one rail. */
    boolean add(Kind kind, int count) {
        if (kind == Kind.LEFT || kind == Kind.RIGHT) count = 1;
        if (count < 1 || count > MAX - length()) return false;
        marks.add(steps.size());
        steps.add(new Step(kind, count));
        return true;
    }

    /** Level rails after each rising rail in the middle of a ramp: the gentlest and the steepest offered. */
    static final int GENTLE = 6, STEEP = 1, USUAL = 2;

    /** Level rails following the rising rail {@code i} of {@code height}: more at both ends than in the middle. */
    private static int gap(int i, int height, int middle) {
        int fromEnd = Math.min(i, height - 1 - i);
        return fromEnd == 0 ? middle + 3 : fromEnd == 1 ? middle + 1 : middle;
    }

    /** How many rails a ramp takes. */
    static int rampLength(int height, int middle) {
        int length = 0;
        for (int i = 0; i < height; i++) length += 1 + gap(i, height, middle);
        return length;
    }

    /** The gentlest ramp that fits a distance, as its middle gap; 0 when even the steepest does not. */
    static int fit(int height, int distance) {
        for (int middle = GENTLE; middle >= STEEP; middle--) if (rampLength(height, middle) <= distance) return middle;
        return 0;
    }

    /**
     * A climb (or, below zero, a descent) that begins and ends gently, as one step; level rail makes up a distance longer
     * than the ramp, half before and half after. False when it would get too long.
     */
    boolean ramp(int height, int middle, int distance) {
        int high = Math.abs(height);
        if (high < 1 || high > MAX) return false;
        int spare = Math.max(0, distance - rampLength(high, middle));
        List<Step> parts = new ArrayList<>();
        if (spare / 2 > 0) parts.add(new Step(Kind.STRAIGHT, spare / 2));
        for (int i = 0; i < high; i++) {
            parts.add(new Step(height > 0 ? Kind.UP : Kind.DOWN, 1));
            parts.add(new Step(Kind.STRAIGHT, gap(i, high, middle)));
        }
        if (spare - spare / 2 > 0) parts.add(new Step(Kind.STRAIGHT, spare - spare / 2));
        if (parts.stream().mapToInt(Step::count).sum() > MAX - length()) return false;
        marks.add(steps.size());
        steps.addAll(parts);
        return true;
    }

    private int length() {
        return steps.stream().mapToInt(Step::count).sum();
    }

    /** Takes the last step away; false when there is none. */
    boolean back() {
        if (marks.isEmpty()) return false;
        int from = marks.remove(marks.size() - 1);
        while (steps.size() > from) steps.remove(steps.size() - 1);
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
