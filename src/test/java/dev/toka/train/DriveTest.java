package dev.toka.train;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class DriveTest {
    private static final int LENGTH = 13;
    private final Map<Track.Pos, Integer> world = new HashMap<>();
    private final Track.Rails rails = (x, y, z) -> world.getOrDefault(new Track.Pos(x, y, z), -1);
    private boolean loaded = true;

    private void south(int from, int to) {
        for (int z = from; z <= to; z++) world.put(new Track.Pos(0, 0, z), 0);
    }

    /** A set standing on rails 0 to 12 of a line to the south, its head toward the higher z; parking needs shape 0. */
    private Drive drive() {
        var straight = new ArrayList<Track.Pos>();
        for (int z = 0; z < LENGTH; z++) straight.add(new Track.Pos(0, 0, z));
        var drive = new Drive(rails, new Drive.Ground() {
            @Override
            public boolean powered(Track.Pos pos) {
                return false;
            }

            @Override
            public boolean loaded(int chunkX, int chunkZ) {
                return loaded;
            }
        }, straight, false, (head, toward) -> true);
        drive.manual = true;
        return drive;
    }

    private static Drive.State run(Drive drive, double lever) {
        for (int i = 0; i < 5000; i++) {
            Drive.State state = drive.tick(lever, 0.7);
            if (state != Drive.State.MOVING) return state;
        }
        return Drive.State.MOVING;
    }

    /** A switch at 15: set to turn east into a short branch, or straight on. */
    private void switched(boolean turned) {
        world.put(new Track.Pos(0, 0, 15), turned ? 9 : 0);
    }

    @Test public void theEndOfTheLineIsDrivenToAndNotSnappedBack() {
        south(0, 20);
        // A curve at the end: nowhere ahead takes the whole set.
        world.put(new Track.Pos(0, 0, 21), 9);
        world.put(new Track.Pos(1, 0, 21), 1);
        var drive = drive();
        assertEquals(Drive.State.END, run(drive, 2));
        assertEquals(10, drive.position, 1e-9);
        assertEquals(0, drive.remaining());
        assertFalse(drive.standable());
        assertFalse(drive.settle());
        assertEquals(10, drive.position, 1e-9);
        assertTrue(drive.back());
        assertEquals(Drive.State.ARRIVED, run(drive, 0));
        assertTrue(drive.standable());
    }

    @Test public void brakingComesToAStandAnywhere() {
        south(0, 80);
        var drive = drive();
        for (int i = 0; i < 60; i++) drive.tick(2, 0.7);
        assertEquals(Drive.State.STOPPED, run(drive, -2));
        assertEquals(0, drive.speed, 1e-9);
        double at = drive.position;
        assertTrue(drive.settle());
        assertTrue(Math.abs(drive.position - at) < 1);
        assertTrue(drive.standable());
    }

    @Test public void coastingToAStandIsAStopAndStandingAtNeutralIsNot() {
        south(0, 80);
        var drive = drive();
        assertEquals(Drive.State.MOVING, drive.tick(0, 0.7));
        for (int i = 0; i < 20; i++) drive.tick(2, 0.7);
        assertEquals(Drive.State.STOPPED, run(drive, 0));
    }

    @Test public void aSwitchSetWhileHaltedCountsWhenDrivingOn() {
        south(0, 60);
        world.put(new Track.Pos(1, 0, 15), 1);
        switched(true);
        var drive = drive();
        assertEquals(4, drive.remaining());
        assertEquals(Drive.State.END, run(drive, 2));
        assertEquals(1, drive.front().x());
        drive = drive();
        switched(false);
        drive.resume();
        assertEquals(60 - LENGTH + 1, drive.remaining());
        assertEquals(Drive.State.END, run(drive, 2));
        assertEquals(new Track.Pos(0, 0, 60), drive.front());
    }

    @Test public void aStopAskedForCanBeTakenBack() {
        south(0, 80);
        var drive = drive();
        for (int i = 0; i < 20; i++) drive.tick(2, 0.7);
        assertTrue(drive.stop());
        assertTrue(drive.asked());
        drive.cancelStop();
        assertFalse(drive.asked());
        assertFalse(drive.stopping());
        assertTrue(drive.stop());
        assertEquals(Drive.State.ARRIVED, run(drive, 0));
        assertTrue(drive.standable());
    }

    @Test public void anUnloadedChunkIsWaitedForButTheBrakeStillHalts() {
        south(0, 30);
        loaded = false;
        var drive = drive();
        assertEquals(Drive.State.WAITING, run(drive, 2));
        assertEquals(-1, drive.remaining());
        assertEquals(Drive.State.STOPPED, drive.tick(-2, 0.7));
        south(31, 50);
        assertEquals(Drive.State.MOVING, drive.tick(2, 0.7));
    }
}
