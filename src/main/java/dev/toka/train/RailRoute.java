package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/**
 * Works out the way from where a plan ends to a goal, arriving there the wanted way: wide turns, gentle shifts and
 * eased ramps only. What cannot be done is answered with what to change. Pure.
 */
final class RailRoute {
    enum Trouble { THERE, BEHIND, FORWARD, SIDE, CORNER, SHIFT, CLIMB, LONG, ROUGH }

    /** A level piece of the way; a straight may be of no length, and may take a climb. */
    record Leg(RailPlan.Kind kind, int count, int climb) {}

    /** The way found, or else what stands against it and the numbers that say what to change. */
    record Answer(List<Leg> legs, Trouble trouble, int[] numbers) {
        static Answer no(Trouble trouble, int... numbers) {
            return new Answer(null, trouble, numbers);
        }
    }

    /** The least a way is across that takes two turns. */
    private static final int ACROSS = 2 * RailPlan.MIN_CURVE + 1;

    /** How many shapes are tried with cars before giving up: each try takes the server a moment. */
    private static final int TRIES = 16;

    private RailRoute() {}

    /**
     * Adds the way to the plan as one step, or nothing.
     *
     * @param goal   where the rail after the last one is to be
     * @param facing the way the line is to run on there
     */
    static Answer find(RailPlan plan, Track.Pos goal, Track.Side facing) {
        Track.Pos at = plan.end();
        Track.Side heading = plan.way(), right = CarLayout.right(heading);
        int dx = goal.x() - at.x(), dz = goal.z() - at.z(), climb = goal.y() - at.y();
        int ahead = dx * heading.dx + dz * heading.dz, across = dx * right.dx + dz * right.dz;
        if (ahead == 0 && across == 0 && climb == 0 && facing == heading) return Answer.no(Trouble.THERE);
        int min = RailPlan.MIN_CURVE, max = RailPlan.MAX_CURVE, wide = Math.abs(across);
        var toward = across > 0 ? RailPlan.Kind.RIGHT : RailPlan.Kind.LEFT;
        var away = across > 0 ? RailPlan.Kind.LEFT : RailPlan.Kind.RIGHT;

        // The shapes that reach the goal on the level, the widest turns first.
        List<List<Leg>> shapes = new ArrayList<>();
        if (facing == heading) {
            if (wide == 0) {
                if (ahead < 0) return Answer.no(Trouble.BEHIND, ACROSS);
                shapes.add(List.of(straight(ahead)));
            } else if (ahead >= RailPlan.SHIFT_RUN * wide) {
                var kind = across > 0 ? RailPlan.Kind.SHIFT_RIGHT : RailPlan.Kind.SHIFT_LEFT;
                int spare = ahead - RailPlan.SHIFT_RUN * wide;
                shapes.add(List.of(straight(spare / 2), new Leg(kind, wide, 0), straight(spare - spare / 2)));
            } else if (wide >= ACROSS && ahead >= ACROSS) {
                for (int size = Math.min(max, Math.min((wide - 1) / 2, (ahead - 1) / 2)); size >= min; size--) {
                    int spare = ahead - 2 * size - 1;
                    shapes.add(List.of(straight(spare / 2), new Leg(toward, size, 0), straight(wide - 2 * size - 1),
                            new Leg(away, size, 0), straight(spare - spare / 2)));
                }
            } else if (ahead < 0) {
                return Answer.no(Trouble.BEHIND, ACROSS);
            } else if (wide >= ACROSS) {
                return Answer.no(Trouble.FORWARD, ACROSS - ahead);
            } else {
                return Answer.no(Trouble.SHIFT, wide, RailPlan.SHIFT_RUN * wide, RailPlan.SHIFT_RUN * wide - ahead,
                        ahead / RailPlan.SHIFT_RUN);
            }
        } else if (facing == right || facing == right.opposite()) {
            // Toward the side the line is to face; behind that side it cannot be reached with one turn.
            int sideways = facing == right ? across : -across;
            var kind = facing == right ? RailPlan.Kind.RIGHT : RailPlan.Kind.LEFT;
            int largest = Math.min(max, Math.min(ahead, sideways - 1));
            if (largest < min) return Answer.no(Trouble.CORNER, Math.max(0, min - ahead), Math.max(0, min + 1 - sideways));
            for (int size = largest; size >= min; size--)
                shapes.add(List.of(straight(ahead - size), new Leg(kind, size, 0), straight(sideways - size - 1)));
        } else {
            if (wide < ACROSS) return Answer.no(Trouble.SIDE, ACROSS, ACROSS - wide);
            int before = Math.max(0, ahead + 1), after = Math.max(0, -ahead - 1);
            // More straight at both ends keeps the goal and gives a climb more room.
            for (int size = Math.min(max, (wide - 1) / 2); size >= min; size--)
                for (int more : new int[]{0, 8, 24, 48})
                    shapes.add(List.of(straight(before + more), new Leg(toward, size, 0), straight(wide - 2 * size - 1),
                            new Leg(toward, size, 0), straight(after + more)));
        }

        boolean fitted = false, tooLong = false;
        int room = 0, tried = 0;
        for (int least : new int[]{RailPlan.USUAL, RailPlan.STEEP}) {
            for (List<Leg> shape : shapes) {
                room = Math.max(room, shape.stream().filter(leg -> leg.kind() == RailPlan.Kind.STRAIGHT).mapToInt(Leg::count).sum());
                List<Leg> legs = climbing(shape, climb, least);
                if (legs == null) continue;
                fitted = true;
                if (tried >= TRIES) return Answer.no(Trouble.ROUGH);
                int mark = plan.marked();
                if (!lay(plan, legs, least)) {
                    tooLong = true;
                    plan.backTo(mark);
                    continue;
                }
                tried++;
                if (plan.strain().tooMuch()) {
                    plan.backTo(mark);
                    continue;
                }
                plan.join(mark);
                return new Answer(legs, null, new int[0]);
            }
        }
        if (tooLong) return Answer.no(Trouble.LONG, RailPlan.MAX);
        if (!fitted) {
            int high = Math.abs(climb), need = RailPlan.rampLength(high, RailPlan.USUAL), fits = 0;
            while (fits < high && RailPlan.rampLength(fits + 1, RailPlan.STEEP) <= room) fits++;
            return Answer.no(Trouble.CLIMB, high, need, room, Math.max(1, need - room), fits);
        }
        return Answer.no(Trouble.ROUGH);
    }

    private static Leg straight(int count) {
        return new Leg(RailPlan.Kind.STRAIGHT, count, 0);
    }

    /** The shape with the climb shared out over its straights, the longest first; null when they cannot hold it. */
    private static List<Leg> climbing(List<Leg> shape, int climb, int middle) {
        List<Leg> legs = new ArrayList<>(shape);
        int left = Math.abs(climb);
        while (left > 0) {
            int best = -1;
            for (int i = 0; i < legs.size(); i++) {
                Leg leg = legs.get(i);
                if (leg.kind() == RailPlan.Kind.STRAIGHT && leg.climb() == 0 && (best < 0 || leg.count() > legs.get(best).count())) best = i;
            }
            if (best < 0) return null;
            int high = 0;
            while (high < left && RailPlan.rampLength(high + 1, middle) <= legs.get(best).count()) high++;
            if (high == 0) return null;
            legs.set(best, new Leg(RailPlan.Kind.STRAIGHT, legs.get(best).count(), climb > 0 ? high : -high));
            left -= high;
        }
        return legs;
    }

    /** False when the plan would get too long. */
    private static boolean lay(RailPlan plan, List<Leg> legs, int least) {
        for (Leg leg : legs) {
            if (leg.climb() != 0) {
                // As gentle as the straight allows.
                int middle = Math.max(least, RailPlan.fit(Math.abs(leg.climb()), leg.count()));
                if (!plan.ramp(leg.climb(), middle, leg.count())) return false;
            } else if (leg.kind() == RailPlan.Kind.SHIFT_LEFT || leg.kind() == RailPlan.Kind.SHIFT_RIGHT) {
                for (int left = leg.count(); left > 0; left -= RailPlan.MAX_SHIFT)
                    if (!plan.add(leg.kind(), Math.min(left, RailPlan.MAX_SHIFT))) return false;
            } else if (leg.count() > 0 && !plan.add(leg.kind(), leg.count())) {
                return false;
            }
        }
        return true;
    }
}
