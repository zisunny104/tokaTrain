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
