package dev.toka.train;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CouplingTest {
    private static final Track.Pos HEAD = new Track.Pos(0, 64, 0);

    private static int meets(int x, int z, Track.Side way) {
        return Coupling.meets(HEAD, Track.Side.SOUTH, 13, new Track.Pos(x, 64, z), way, 26);
    }

    @Test
    public void trainsTouchingEndToEndAreFoundWhicheverWayTheyFace() {
        // It covers z 0..12; the other one is 26 long.
        assertEquals(1, meets(0, 13, Track.Side.SOUTH));
        assertEquals(1, meets(0, 38, Track.Side.NORTH));
        assertEquals(-1, meets(0, -26, Track.Side.SOUTH));
        assertEquals(-1, meets(0, -1, Track.Side.NORTH));
    }

    @Test
    public void gapsAndOtherTracksDoNotCouple() {
        assertEquals(0, meets(0, 14, Track.Side.SOUTH));
        assertEquals(0, meets(0, -2, Track.Side.NORTH));
        assertEquals(0, meets(1, 13, Track.Side.SOUTH));
        assertEquals(0, meets(0, 13, Track.Side.EAST));
    }
}
