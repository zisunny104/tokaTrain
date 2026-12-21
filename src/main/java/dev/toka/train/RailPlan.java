package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/** A piece of line to be laid, worked out from its steps: straight on, turns, climbs. Pure. */
final class RailPlan {
    static final int MAX = 256;

    enum Kind { STRAIGHT, LEFT, RIGHT, UP, DOWN, STATION, SHIFT_LEFT, SHIFT_RIGHT }

    /** The sizes of a bend: the rails it takes along each of its two legs. Coupled cars run into each other below the least. */
    static final int CURVE = 32, MIN_CURVE = 25, MAX_CURVE = 96;
    /** A bend is a superellipse: past 2, a circle, it eases in from straight; much past this its middle gets too sharp. */
    private static final double EASE = 2.3;
    /** The most a shift moves the line sideways, and the rails it runs on for each block of that. */
    static final int MAX_SHIFT = 16, SHIFT_RUN = 4;

    record Step(Kind kind, int count) {}

    /** @param shape the vanilla rail orientation; @param heading the way the line runs on from this rail */
    record Rail(Track.Pos pos, int shape, boolean powered, Track.Side heading) {}

    /** The most the couplers of two cars may miss each other by, sideways and up and down, and be pulled apart. */
    static final double MAX_SIDEWAYS = 1.0, MAX_HEIGHT = 0.9, MAX_APART = 0.25;
    /** Straight rails taken to run on before and after a plan when it is tried with cars. */
    private static final int LEAD = 20;

    /** The worst the couplers of two cars come to on a plan. */
    record Strain(double sideways, double height, double apart) {
        boolean tooMuch() {
            return sideways > MAX_SIDEWAYS || height > MAX_HEIGHT || apart > MAX_APART;
        }
    }

    private final Track.Pos start;
    private final Track.Side heading;
    private final List<Step> steps = new ArrayList<>();
    /** Where in the steps each thing added begins. */
    private final List<Integer> marks = new ArrayList<>();

    RailPlan(Track.Pos start, Track.Side heading) {
        this.start = start;
        this.heading = heading;
    }

    /**
     * False when the count is out of range or the line would get longer than {@link #MAX} rails; nothing is added then.
     * The count of a turn is its size, that of a shift how far the line moves sideways.
     */
    boolean add(Kind kind, int count) {
        boolean turn = kind == Kind.LEFT || kind == Kind.RIGHT, shift = kind == Kind.SHIFT_LEFT || kind == Kind.SHIFT_RIGHT;
        if (count < (turn ? MIN_CURVE : 1) || count > (turn ? MAX_CURVE : shift ? MAX_SHIFT : MAX)) return false;
        var step = new Step(kind, count);
        if (cost(step) > MAX - length()) return false;
        marks.add(steps.size());
        steps.add(step);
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
        return steps.stream().mapToInt(RailPlan::cost).sum();
    }

    private static int cost(Step step) {
        List<Boolean> aside = aside(step);
        return aside == null ? step.count() : aside.size();
    }

    /** For a turn or a shift, whether each of its rails is left sideways rather than the way it came; else null. */
    private static List<Boolean> aside(Step step) {
        return switch (step.kind()) {
            case LEFT, RIGHT -> bend(step.count());
            case SHIFT_LEFT, SHIFT_RIGHT -> {
                List<Boolean> rails = new ArrayList<>();
                for (int i = 0; i < step.count(); i++) {
                    rails.add(true);
                    for (int run = 0; run < SHIFT_RUN; run++) rails.add(false);
                }
                yield rails;
            }
            default -> null;
        };
    }

    /** The rails of a quarter turn: the superellipse stepped onto blocks that touch by their sides. */
    private static List<Boolean> bend(int size) {
        List<Boolean> rails = new ArrayList<>();
        int forward = 0, side = 0, samples = size * 64;
        for (int i = 1; i <= samples; i++) {
            double t = Math.PI / 2 * i / samples;
            long ahead = Math.round(size * Math.pow(Math.sin(t), 2 / EASE));
            long across = Math.round(size * (1 - Math.pow(Math.max(0, Math.cos(t)), 2 / EASE)));
            for (; forward < ahead; forward++) rails.add(false);
            for (; side < across; side++) rails.add(true);
        }
        // The last rail is left the new way.
        rails.add(true);
        return rails;
    }

    /** Takes the last step away; false when there is none. */
    boolean back() {
        if (marks.isEmpty()) return false;
        int from = marks.remove(marks.size() - 1);
        while (steps.size() > from) steps.remove(steps.size() - 1);
        return true;
    }

    /** Where the next rail would go. */
    Track.Pos end() {
        List<Rail> rails = rails();
        if (rails.isEmpty()) return start;
        Rail last = rails.get(rails.size() - 1);
        Track.Side on = last.heading();
        // A rising rail ends a block up; a falling one lies at the height it leads on at.
        int y = last.pos().y() + (last.shape() == ascending(on) ? 1 : 0);
        return new Track.Pos(last.pos().x() + on.dx, y, last.pos().z() + on.dz);
    }

    /** The way the line runs on from its end. */
    Track.Side way() {
        List<Rail> rails = rails();
        return rails.isEmpty() ? heading : rails.get(rails.size() - 1).heading();
    }

    /** How many things were added, to go back to or to make one of. */
    int marked() {
        return marks.size();
    }

    void backTo(int mark) {
        while (marks.size() > mark) back();
    }

    /** Makes everything added since then one step. */
    void join(int mark) {
        while (marks.size() > mark + 1) marks.remove(marks.size() - 1);
    }

    List<Rail> rails() {
        List<Rail> rails = new ArrayList<>();
        int x = start.x(), y = start.y(), z = start.z();
        Track.Side way = heading;
        for (Step step : steps) {
            List<Boolean> aside = aside(step);
            if (aside != null) {
                Track.Side forward = way, right = CarLayout.right(way);
                Track.Side to = step.kind() == Kind.RIGHT || step.kind() == Kind.SHIFT_RIGHT ? right : right.opposite();
                for (boolean turned : aside) {
                    Track.Side out = turned ? to : forward;
                    int shape = way == out ? (out.dz != 0 ? 0 : 1) : curve(way.opposite(), out);
                    rails.add(new Rail(new Track.Pos(x, y, z), shape, false, out));
                    x += out.dx;
                    z += out.dz;
                    way = out;
                }
                continue;
            }
            for (int i = 0; i < step.count(); i++) {
                int at = y, shape;
                switch (step.kind()) {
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

    /** Runs two coupled cars along the plan as it stands, with straight level rails at both ends of it. */
    Strain strain() {
        List<Rail> rails = rails();
        if (rails.isEmpty()) return new Strain(0, 0, 0);
        // Check raw bogie geometry so visual compensation cannot hide a sharp grade.
        var path = new CarPath(CarBody.STANDARD, false);
        for (int i = LEAD; i > 0; i--)
            path.add(new Line.Point(start.x() - heading.dx * i + .5, start.y(), start.z() - heading.dz * i + .5));
        for (Rail rail : rails)
            path.add(new Line.Point(rail.pos().x() + .5, rail.pos().y() + (Track.slope(rail.shape()) ? .5 : 0), rail.pos().z() + .5));
        Track.Pos next = end();
        Track.Side on = way();
        for (int i = 0; i < LEAD; i++)
            path.add(new Line.Point(next.x() + on.dx * i + .5, next.y(), next.z() + on.dz * i + .5));
        double sideways = 0, height = 0, apart = 0, end = path.distance(path.size() - 1) - CarPath.COUPLER;
        for (double at = 3 * CarPath.COUPLER; at < end; at += 0.25) {
            var front = path.atLength(at);
            var rear = path.atLength(path.follow(at));
            double[] a = front.point(-CarPath.COUPLER, 0, 0), b = rear.point(CarPath.COUPLER, 0, 0);
            double dx = front.dx() + rear.dx(), dz = front.dz() + rear.dz(), n = Math.max(1e-9, Math.hypot(dx, dz));
            sideways = Math.max(sideways, Math.abs((a[0] - b[0]) * dz - (a[2] - b[2]) * dx) / n);
            height = Math.max(height, Math.abs(a[1] - b[1]));
            apart = Math.max(apart, CarPath.gap(front, rear));
        }
        return new Strain(sideways, height, apart);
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
