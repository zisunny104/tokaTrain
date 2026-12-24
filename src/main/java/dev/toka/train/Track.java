package dev.toka.train;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** How rail blocks connect. Pure: the world is only asked for the shape of a rail. */
final class Track {
    record Pos(int x, int y, int z) {
        double distanceSquared(Pos other) {
            double dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /** The shape (0-9, the vanilla rail orientation) of the rail at a position, or -1 where there is no rail or no loaded chunk. */
    interface Rails {
        int shape(int x, int y, int z);
    }

    enum Side {
        NORTH(0, -1), SOUTH(0, 1), WEST(-1, 0), EAST(1, 0);

        final int dx, dz;

        Side(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
        }

        Side opposite() {
            return switch (this) {
                case NORTH -> SOUTH;
                case SOUTH -> NORTH;
                case WEST -> EAST;
                case EAST -> WEST;
            };
        }
    }

    private static final Side[][] ENDS = {
            {Side.NORTH, Side.SOUTH}, {Side.EAST, Side.WEST}, {Side.EAST, Side.WEST}, {Side.EAST, Side.WEST}, {Side.NORTH, Side.SOUTH},
            {Side.NORTH, Side.SOUTH}, {Side.SOUTH, Side.EAST}, {Side.SOUTH, Side.WEST}, {Side.NORTH, Side.WEST}, {Side.NORTH, Side.EAST}};
    private static final Side[] UPHILL = {null, null, Side.EAST, Side.WEST, Side.NORTH, Side.SOUTH, null, null, null, null};

    private Track() {}

    static boolean slope(int shape) {
        return shape >= 2 && shape <= 5;
    }

    /** The rail joined to this one on a side, or null. */
    static Pos neighbour(Rails rails, Pos at, Side side) {
        int shape = rails.shape(at.x(), at.y(), at.z());
        if (shape < 0 || (side != ENDS[shape][0] && side != ENDS[shape][1])) return null;
        int x = at.x() + side.dx, z = at.z() + side.dz;
        // Level or downhill from here; one up only from the high end of a slope.
        int[] heights = UPHILL[shape] == side ? new int[]{at.y() + 1, at.y()} : new int[]{at.y(), at.y() - 1};
        for (int y : heights) {
            int next = rails.shape(x, y, z);
            if (next < 0) continue;
            Side back = side.opposite();
            if (next >= ENDS.length || (back != ENDS[next][0] && back != ENDS[next][1])) continue;
            if (y < at.y() && UPHILL[next] != back) continue;
            return new Pos(x, y, z);
        }
        return null;
    }

    /** On how many sides a rail lies next to this one, up or down a step included, joined or not: 3 make a switch. */
    static int around(Rails rails, Pos at) {
        int sides = 0;
        for (Side side : Side.values())
            for (int y = at.y() - 1; y <= at.y() + 1; y++)
                if (rails.shape(at.x() + side.dx, y, at.z() + side.dz) >= 0) {
                    sides++;
                    break;
                }
        return sides;
    }

    static List<Pos> neighbours(Rails rails, Pos at) {
        List<Pos> found = new ArrayList<>(2);
        for (Side side : Side.values()) {
            Pos next = neighbour(rails, at, side);
            if (next != null) found.add(next);
        }
        return found;
    }

    /** The rail after {@code current} for something coming from {@code previous}, or null at the end of the line. */
    static Pos next(Rails rails, Pos previous, Pos current) {
        for (Pos candidate : neighbours(rails, current)) if (!candidate.equals(previous)) return candidate;
        return null;
    }

    /**
     * Like {@link #next}, and where the rails do not meet there, as at a switch set the other way, on to whatever rail
     * lies where this one points: a set of cars is not thrown off by that. Null only where there is no rail at all.
     */
    static Pos onward(Rails rails, Pos previous, Pos current) {
        return onward(rails, previous, current, (x, z) -> {});
    }

    static Pos onward(Rails rails, Pos previous, Pos current, java.util.function.BiConsumer<Integer, Integer> missing) {
        int shape = rails.shape(current.x(), current.y(), current.z());
        if (shape < 0 || shape >= ENDS.length) {
            missing.accept(current.x() >> 4, current.z() >> 4);
            return null;
        }
        // Out of the end of this rail that does not lead back; straight on if neither end leads back.
        Side travel = null;
        for (Side side : Side.values())
            if (current.x() - previous.x() == side.dx && current.z() - previous.z() == side.dz) travel = side;
        if (travel == null) return null;
        Side back = travel.opposite();
        // Only a rail that leads back says where to go on. A curve facing elsewhere is crossed straight: following one
        // of its ends would turn off the line, and which way would depend on the direction of travel.
        Side out = travel;
        if (ENDS[shape][0] == back || ENDS[shape][1] == back) {
            out = ENDS[shape][0] == back ? ENDS[shape][1] : ENDS[shape][0];
        }
        Pos joined = neighbour(rails, current, out);
        if (joined != null) return joined;
        // A switch facing away can still be crossed, but a curved exit never jumps straight ahead.
        int x = current.x() + out.dx, z = current.z() + out.dz;
        if (rails.shape(x, current.y(), z) >= 0) return new Pos(x, current.y(), z);
        missing.accept(x >> 4, z >> 4);
        return null;
    }

    /** The rails from a start going out of one side, the start included, at most {@code length} of them. */
    static List<Pos> trace(Rails rails, Pos start, Side side, int length) {
        List<Pos> path = new ArrayList<>(List.of(start));
        Pos current = neighbour(rails, start, side);
        Pos previous = start;
        while (current != null && path.size() < length && !current.equals(start)) {
            path.add(current);
            Pos ahead = next(rails, previous, current);
            previous = current;
            current = ahead;
        }
        return path;
    }

    /**
     * The unbroken run of matching rails through a start, such as the powered rails that make a station, ordered from the
     * lower x or z to the higher; empty when the start does not match.
     */
    static List<Pos> stretch(Rails rails, java.util.function.Predicate<Pos> matches, Pos start) {
        if (!matches.test(start)) return List.of();
        var run = new java.util.LinkedList<>(List.of(start));
        boolean front = true;
        for (Pos first : neighbours(rails, start)) {
            Pos previous = start, current = first;
            while (current != null && run.size() < 128 && !run.contains(current) && matches.test(current)) {
                if (front) run.addFirst(current);
                else run.addLast(current);
                Pos ahead = next(rails, previous, current);
                previous = current;
                current = ahead;
            }
            front = false;
        }
        Pos a = run.getFirst(), b = run.getLast();
        if (a.x() + a.z() > b.x() + b.z()) java.util.Collections.reverse(run);
        return new ArrayList<>(run);
    }

    /** The shortest way along the rails, without the start and with the goal; empty when it is farther than {@code limit}. */
    static List<Pos> way(Rails rails, Pos start, Pos goal, int limit) {
        Map<Pos, Pos> from = new HashMap<>();
        from.put(start, start);
        var queue = new ArrayDeque<Pos>(List.of(start));
        for (int depth = 0; depth < limit && !queue.isEmpty(); depth++) {
            for (int n = queue.size(); n > 0; n--) {
                Pos at = queue.poll();
                for (Pos next : neighbours(rails, at)) {
                    if (from.putIfAbsent(next, at) != null) continue;
                    if (next.equals(goal)) {
                        List<Pos> way = new ArrayList<>();
                        for (Pos step = goal; !step.equals(start); step = from.get(step)) way.add(0, step);
                        return way;
                    }
                    queue.add(next);
                }
            }
        }
        return List.of();
    }
}
