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
                plan.add(turn, 1);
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
        plan.add(RailPlan.Kind.RIGHT, 1);
        plan.add(RailPlan.Kind.STRAIGHT, 20);
        // Three blocks inside the corner, off both legs.
        assertTrue(RailBuilder.swept(plan.rails()).contains(new Track.Pos(17, 65, 3)));
    }

    @Test
    public void backAndLimit() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        assertFalse(plan.back());
        assertFalse(plan.add(RailPlan.Kind.STRAIGHT, RailPlan.MAX + 1));
        assertFalse(plan.add(RailPlan.Kind.STRAIGHT, 0));
        plan.add(RailPlan.Kind.STRAIGHT, 5);
        plan.add(RailPlan.Kind.UP, 2);
        plan.back();
        assertEquals(5, plan.rails().size());
    }
}
