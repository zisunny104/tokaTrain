package dev.toka.train;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RailPlanTest {
    /** Every rail of a plan joins the next one both ways, as the train reads them. */
    private static void joined(RailPlan plan) {
        var line = plan.rails();
        Map<Track.Pos, Integer> world = new HashMap<>();
        line.forEach(rail -> world.put(rail.pos(), rail.shape()));
        Track.Rails rails = (x, y, z) -> world.getOrDefault(new Track.Pos(x, y, z), -1);
        for (int i = 0; i + 1 < line.size(); i++) {
            var here = line.get(i).pos();
            var there = line.get(i + 1).pos();
            assertTrue("on from " + i, Track.neighbours(rails, here).contains(there));
            assertTrue("back from " + (i + 1), Track.neighbours(rails, there).contains(here));
        }
    }

    @Test
    public void turnsAndClimbsJoinEveryWayRound() {
        for (Track.Side heading : Track.Side.values())
            for (RailPlan.Kind turn : new RailPlan.Kind[]{RailPlan.Kind.LEFT, RailPlan.Kind.RIGHT}) {
                var plan = new RailPlan(new Track.Pos(0, 64, 0), heading);
                plan.add(RailPlan.Kind.STRAIGHT, 3);
                plan.add(RailPlan.Kind.UP, 4);
                plan.add(RailPlan.Kind.STRAIGHT, 2);
                plan.add(turn, RailPlan.MIN_CURVE);
                plan.add(RailPlan.Kind.STRAIGHT, 2);
                plan.add(RailPlan.Kind.DOWN, 4);
                plan.add(RailPlan.Kind.STATION, 3);
                joined(plan);
                var line = plan.rails();
                assertEquals(64, line.get(line.size() - 1).pos().y());
            }
    }

    @Test
    public void rampsJoinFitTheirDistanceAndComeBackAsOneStep() {
        for (int height : new int[]{1, 2, 5, -5}) {
            var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.NORTH);
            plan.add(RailPlan.Kind.STRAIGHT, 2);
            int middle = RailPlan.fit(Math.abs(height), 40);
            assertTrue(plan.ramp(height, middle, 40));
            joined(plan);
            var line = plan.rails();
            assertEquals(42, line.size());
            assertEquals(64 + height, line.get(line.size() - 1).pos().y());
            plan.back();
            assertEquals(2, plan.rails().size());
        }
        assertEquals(23, RailPlan.rampLength(5, RailPlan.USUAL));
        assertEquals(0, RailPlan.fit(10, 20));
    }

    @Test
    public void aCarOnACurveNeedsMoreThanThreeWide() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        plan.add(RailPlan.Kind.STRAIGHT, 20);
        plan.add(RailPlan.Kind.RIGHT, RailPlan.MIN_CURVE);
        plan.add(RailPlan.Kind.STRAIGHT, 20);
        var line = plan.rails();
        var middle = line.get(line.size() / 2).pos();
        // Off the rails of a bend, above them: the car body sticks out there.
        assertTrue(RailBuilder.swept(line).contains(new Track.Pos(middle.x() - 1, 65, middle.z() + 1)));
    }

    @Test
    public void aTurnEasesInAndEndsSquare() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        assertTrue(plan.add(RailPlan.Kind.RIGHT, 32));
        plan.add(RailPlan.Kind.STRAIGHT, 1);
        joined(plan);
        var line = plan.rails();
        // As far along as it is across, and then straight on the new way.
        assertEquals(new Track.Pos(32, 64, 33), line.get(line.size() - 1).pos());
        assertEquals(Track.Side.SOUTH, line.get(line.size() - 1).heading());
        // It leaves the straight no more than a block in the first third of its way.
        assertTrue(line.stream().filter(r -> r.pos().x() <= 10).allMatch(r -> r.pos().z() <= 1));
    }

    @Test
    public void aShiftMovesOverAndKeepsItsHeading() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.NORTH);
        assertTrue(plan.add(RailPlan.Kind.SHIFT_LEFT, 3));
        plan.add(RailPlan.Kind.STRAIGHT, 1);
        joined(plan);
        var end = plan.rails().get(plan.rails().size() - 1);
        assertEquals(new Track.Pos(-3, 64, -3 * RailPlan.SHIFT_RUN), end.pos());
        assertEquals(Track.Side.NORTH, end.heading());
    }

    private static RailPlan.Strain tried(java.util.function.Consumer<RailPlan> steps) {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        plan.add(RailPlan.Kind.STRAIGHT, 20);
        steps.accept(plan);
        return plan.strain();
    }

    @Test
    public void whatTheCommandsLayOnItsOwnSuitsCoupledCars() {
        for (int size : new int[]{RailPlan.MIN_CURVE, RailPlan.CURVE, 64, RailPlan.MAX_CURVE})
            assertFalse("turn " + size, tried(p -> p.add(RailPlan.Kind.RIGHT, size)).tooMuch());
        for (int blocks = 1; blocks <= RailPlan.MAX_SHIFT; blocks++) {
            int n = blocks;
            assertFalse("shift " + n, tried(p -> p.add(RailPlan.Kind.SHIFT_LEFT, n)).tooMuch());
        }
        for (int middle = RailPlan.STEEP; middle <= RailPlan.GENTLE; middle++)
            for (int height : new int[]{1, 2, 4, 8, -1, -8}) {
                int gap = middle;
                assertFalse("ramp " + height + " " + gap, tried(p -> p.ramp(height, gap, 0)).tooMuch());
            }
    }

    @Test
    public void whatWouldPullTheCarsOutOfLineIsFound() {
        assertTrue(tried(p -> {
            p.add(RailPlan.Kind.SHIFT_RIGHT, 2);
            p.add(RailPlan.Kind.SHIFT_LEFT, 2);
        }).tooMuch());
        assertFalse(tried(p -> {
            p.add(RailPlan.Kind.SHIFT_RIGHT, 2);
            p.add(RailPlan.Kind.STRAIGHT, 20);
            p.add(RailPlan.Kind.SHIFT_LEFT, 2);
        }).tooMuch());
        assertTrue(tried(p -> p.add(RailPlan.Kind.UP, 4)).tooMuch());
    }

    /** A way found ends where and how it was asked, joins all along and suits coupled cars; one not found changes nothing. */
    private static RailRoute.Answer routed(Track.Side heading, int x, int y, int z, Track.Side facing) {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), heading);
        var goal = new Track.Pos(x, 64 + y, z);
        var answer = RailRoute.find(plan, goal, facing);
        if (answer.trouble() != null) {
            assertEquals(0, plan.rails().size());
            return answer;
        }
        assertEquals(goal, plan.end());
        assertEquals(facing, plan.way());
        joined(plan);
        assertFalse(plan.strain().tooMuch());
        assertEquals(1, plan.marked());
        return answer;
    }

    @Test
    public void aWayIsFoundForEveryKindOfGoal() {
        var east = Track.Side.EAST;
        assertEquals(null, routed(east, 60, 0, 0, east).trouble());
        assertEquals(null, routed(east, 60, 4, 0, east).trouble());
        assertEquals(null, routed(east, 60, 0, 5, east).trouble());
        assertEquals(null, routed(east, 90, -3, -12, east).trouble());
        assertEquals(null, routed(east, 70, 3, 80, east).trouble());
        assertEquals(null, routed(east, 40, 0, 50, Track.Side.SOUTH).trouble());
        assertEquals(null, routed(east, 70, 5, -60, Track.Side.NORTH).trouble());
        assertEquals(null, routed(east, 10, 0, 60, Track.Side.WEST).trouble());
        assertEquals(null, routed(east, -10, 2, -70, Track.Side.WEST).trouble());
    }

    @Test
    public void everyAnswerAroundTheStartHoldsUp() {
        int found = 0;
        for (Track.Side heading : Track.Side.values())
            for (Track.Side facing : Track.Side.values())
                for (int x = -80; x <= 80; x += 31)
                    for (int z = -80; z <= 80; z += 31)
                        for (int y : new int[]{0, 3, -5})
                            if (routed(heading, x, y, z, facing).trouble() == null) found++;
        assertTrue("found " + found, found > 100);
    }

    @Test
    public void whatCannotBeDoneSaysWhy() {
        var east = Track.Side.EAST;
        assertEquals(RailRoute.Trouble.THERE, routed(east, 0, 0, 0, east).trouble());
        assertEquals(RailRoute.Trouble.BEHIND, routed(east, -20, 0, 0, east).trouble());
        assertEquals(RailRoute.Trouble.SHIFT, routed(east, 10, 0, 8, east).trouble());
        assertEquals(RailRoute.Trouble.CORNER, routed(east, 10, 0, 40, Track.Side.SOUTH).trouble());
        assertEquals(RailRoute.Trouble.SIDE, routed(east, 0, 0, 20, Track.Side.WEST).trouble());
        var steep = routed(east, 20, 15, 0, east);
        assertEquals(RailRoute.Trouble.CLIMB, steep.trouble());
        assertEquals(15, steep.numbers()[0]);
        assertEquals(RailRoute.Trouble.LONG, routed(east, 400, 0, 0, east).trouble());
    }

    @Test
    public void framesCoverTheWholeLine() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        plan.add(RailPlan.Kind.STRAIGHT, 10);
        plan.add(RailPlan.Kind.RIGHT, RailPlan.CURVE);
        var line = plan.rails().stream().map(RailPlan.Rail::pos).toList();
        var boxes = TrackFrames.boxes(line);
        assertEquals(4, boxes.size());
        for (var pos : line)
            assertTrue(boxes.stream().anyMatch(b -> pos.x() >= b[0] && pos.y() >= b[1] && pos.z() >= b[2]
                    && pos.x() <= b[3] && pos.y() <= b[4] && pos.z() <= b[5]));
        assertEquals(1, TrackFrames.boxes(java.util.List.of(line.get(0))).size());
    }

    @Test
    public void backAndLimit() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        assertFalse(plan.back());
        assertFalse(plan.add(RailPlan.Kind.STRAIGHT, RailPlan.MAX + 1));
        assertFalse(plan.add(RailPlan.Kind.STRAIGHT, 0));
        assertFalse(plan.add(RailPlan.Kind.LEFT, RailPlan.MIN_CURVE - 1));
        assertFalse(plan.add(RailPlan.Kind.SHIFT_LEFT, RailPlan.MAX_SHIFT + 1));
        plan.add(RailPlan.Kind.STRAIGHT, 5);
        plan.add(RailPlan.Kind.UP, 2);
        plan.back();
        assertEquals(5, plan.rails().size());
    }
}
