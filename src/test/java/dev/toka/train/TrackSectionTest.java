package dev.toka.train;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class TrackSectionTest {
    /** Concrete under the rail, slabs beside it, a wire four above. */
    private static final TrackSection SECTION = new TrackSection(List.of(
            new TrackSection.Part(0, -1, 236, 7), new TrackSection.Part(-1, -1, 44, 0), new TrackSection.Part(1, -1, 44, 0),
            new TrackSection.Part(0, 4, 101, 0)));

    private static int id(java.util.Map<Track.Pos, int[]> blocks, int x, int y, int z) {
        return blocks.get(new Track.Pos(x, y, z))[0];
    }

    @Test
    public void followsAStraightLine() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        plan.add(RailPlan.Kind.STRAIGHT, 3);
        var blocks = SECTION.along(plan.rails());
        assertEquals(12, blocks.size());
        assertEquals(236, id(blocks, 1, 63, 0));
        assertEquals(44, id(blocks, 1, 63, 1));
        assertEquals(101, id(blocks, 2, 68, 0));
    }

    @Test
    public void slopesGetALayerMoreAndTheWireStaysHigh() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        plan.add(RailPlan.Kind.UP, 3);
        var blocks = SECTION.along(plan.rails());
        assertEquals(236, id(blocks, 1, 64, 0));
        assertEquals(236, id(blocks, 1, 63, 0));
        // Over the first rail the wire is as high as the next one asks for.
        assertEquals(101, id(blocks, 0, 69, 0));
        assertNull(blocks.get(new Track.Pos(0, 68, 0)));
    }

    @Test
    public void aCurveIsFilledAllRound() {
        var corner = new RailPlan.Rail(new Track.Pos(0, 64, 0), 7, false, Track.Side.SOUTH);
        var blocks = SECTION.along(java.util.List.of(corner));
        assertEquals(8 + 2, blocks.size());
    }

    @Test
    public void slabSidesBecomeOneBlockBesideARisingRail() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        plan.add(RailPlan.Kind.STRAIGHT, 1);
        plan.add(RailPlan.Kind.UP, 1);
        var blocks = SECTION.along(plan.rails());
        assertEquals(44, id(blocks, 0, 63, 1));
        assertEquals(43, id(blocks, 1, 63, 1));
    }

    @Test
    public void aBaseBlockBringsItsOwnSlabs() {
        var plan = new RailPlan(new Track.Pos(0, 64, 0), Track.Side.EAST);
        plan.add(RailPlan.Kind.STRAIGHT, 1);
        var bare = new TrackSection(List.of());
        var grey = bare.sided(236, 8, part -> false).along(plan.rails());
        assertEquals(236, id(grey, 0, 63, 0));
        assertEquals(0, grey.get(new Track.Pos(0, 63, 1))[1]);
        assertEquals(44, id(grey, 0, 63, -1));
        var cobble = bare.sided(4, 0, part -> false).along(plan.rails());
        assertEquals(3, cobble.get(new Track.Pos(0, 63, -1))[1]);
        // Land beside the rail gives way; what somebody built stays; any other base changes nothing.
        var ground = new TrackSection(List.of(new TrackSection.Part(-1, -1, 2, 0), new TrackSection.Part(1, -1, 98, 0)));
        var sided = ground.sided(4, 0, part -> part.id() == 2).along(plan.rails());
        assertEquals(44, id(sided, 0, 63, -1));
        assertEquals(98, id(sided, 0, 63, 1));
        assertEquals(0, bare.sided(236, 7, part -> false).size());
    }

    @Test
    public void readsWhatStandsAround() {
        var section = TrackSection.read((across, up) -> up == -1 ? new int[]{236, 7} : null);
        assertEquals(3, section.size());
    }
}
