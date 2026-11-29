package dev.toka.train;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class TrackTest {
    private final Map<Track.Pos, Integer> world = new HashMap<>();
    private final Track.Rails rails = (x, y, z) -> world.getOrDefault(new Track.Pos(x, y, z), -1);

    private Track.Pos rail(int x, int y, int z, int shape) {
        var pos = new Track.Pos(x, y, z);
        world.put(pos, shape);
        return pos;
    }

    @Test public void followsStraightSlopeAndCurve() {
        var a = rail(0, 0, 0, 1);
        var b = rail(1, 0, 0, 2);          // rises to the east
        var c = rail(2, 1, 0, 7);          // turns from west to south
        var d = rail(2, 1, 1, 0);
        assertEquals(List.of(a, b, c, d), Track.trace(rails, a, Track.Side.EAST, 20));
        assertEquals(List.of(d, c, b, a), Track.trace(rails, d, Track.Side.NORTH, 20));
        assertNull(Track.next(rails, c, d));
        assertEquals(List.of(b, c, d), Track.way(rails, a, d, 8));
    }

    @Test public void railsThatDoNotFaceEachOtherDoNotConnect() {
        var a = rail(0, 0, 0, 1);
        rail(1, 0, 0, 0);
        assertNull(Track.neighbour(rails, a, Track.Side.EAST));
    }

    @Test public void aSwitchSetTheOtherWayDoesNotEndTheLine() {
        var a = rail(0, 0, 0, 1);
        var b = rail(1, 0, 0, 1);
        var turned = rail(2, 0, 0, 8);     // joins north and west: nothing to the east
        var curve = rail(3, 0, 0, 6);      // joins south and east, not facing back
        assertEquals(turned, Track.onward(rails, a, b));
        var c = rail(2, 0, 5, 1);
        var d = rail(3, 0, 5, 1);
        var away = rail(4, 0, 5, 0);       // lies across the way
        assertEquals(away, Track.onward(rails, c, d));
        assertNull(Track.onward(rails, b, new Track.Pos(9, 0, 0)));
    }

    @Test public void aCurveFacingElsewhereIsCrossedStraight() {
        var a = rail(0, 0, 0, 1);
        var curve = rail(1, 0, 0, 6);      // joins south and east, approached from the west
        rail(1, 0, 1, 0);                  // a line to the south of it
        var ahead = rail(2, 0, 0, 1);
        assertEquals(ahead, Track.onward(rails, a, curve));
    }

    @Test public void aRingIsNotTracedForever() {
        var a = rail(0, 0, 0, 6);
        rail(1, 0, 0, 7);
        rail(1, 0, 1, 8);
        rail(0, 0, 1, 9);
        assertEquals(4, Track.trace(rails, a, Track.Side.EAST, 100).size());
    }

    @Test public void lineByDistance() {
        var line = new Line(List.of(new Line.Point(0, 0, 0), new Line.Point(2, 0, 0), new Line.Point(2, 0, 2)));
        assertEquals(4, line.length(), 1e-9);
        assertEquals(1, line.at(3).z(), 1e-9);
        assertEquals(90, line.yaw(3), 1e-9);
        assertEquals(0, line.yaw(1), 1e-9);
    }

    @Test public void headingComesFromTheSignOrTheEndOfTheLine() {
        var a = rail(0, 0, 0, 1);
        rail(1, 0, 0, 1);
        assertEquals(Track.Side.EAST, Signs.heading(rails, a, null, null));
        assertEquals(Track.Side.WEST, Signs.heading(rails, a, Track.Side.WEST, null));
        rail(-1, 0, 0, 1);
        assertNull(Signs.heading(rails, a, null, null));
        assertEquals(Track.Side.EAST, Trains.sideToward(rails, a, Track.Side.EAST));
    }

    @Test public void stationIsTheUnbrokenRunInOneOrder() {
        for (int x = 0; x < 6; x++) rail(x, 0, 0, 1);
        java.util.function.Predicate<Track.Pos> powered = pos -> pos.x() >= 1 && pos.x() <= 4;
        var run = List.of(new Track.Pos(1, 0, 0), new Track.Pos(2, 0, 0), new Track.Pos(3, 0, 0), new Track.Pos(4, 0, 0));
        for (var start : run) assertEquals(run, Track.stretch(rails, powered, start));
        assertEquals(List.of(), Track.stretch(rails, powered, new Track.Pos(0, 0, 0)));
    }

    @Test public void signText() {
        assertEquals(Track.Side.NORTH, Signs.side("北"));
        assertNull(Signs.side(""));
        assertEquals(new Signs.Code(3, null, ""), Signs.Code.parse("3"));
        assertEquals(new Signs.Code(3, Track.Side.NORTH, ""), Signs.Code.parse("3,北"));
        assertEquals(new Signs.Code(2, null, "loop"), Signs.Code.parse("2，loop"));
        assertNull(Signs.Code.parse("loop"));
        assertEquals(new Signs.Code(3, null, "loop"), Signs.Code.parse("3,,loop"));
        assertEquals(new Signs.Code(3, Track.Side.WEST, "loop"), Signs.Code.parse("3,西,loop"));
    }
}
