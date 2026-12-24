package dev.toka.train;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class DriveTest {
    @Test public void equipmentCapsBothManualAndAutomaticTravel() {
        south(0,900);
        for (String key : new String[]{"lift","bow","sensor"}) {
            var state = new Equipment.State();
            assertTrue(state.change(key,false));
            for (boolean manual : new boolean[]{true,false}) {
                Drive d = drive();
                d.manual = manual;
                for (int i=0;i<250;i++) {
                    d.tick(2,state.limit()/72.0);
                    assertTrue(d.speed*72 <= state.limit()+1e-8);
                }
                assertEquals(key.equals("lift") ? 5 : 40,d.speed*72,1e-6);
            }
        }
    }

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

    @Test public void reachesEightyAndBrakesToTheLastRail() {
        south(0, 900);
        Drive d = drive();
        double peak = 0;
        for (int tick = 0; tick < 2000; tick++) {
            double previous = d.position;
            Drive.State state = d.tick(2, 1.2);
            assertTrue(d.position - previous <= 80.0 / 72 + 1e-8);
            peak = Math.max(peak, d.speed);
            if (state == Drive.State.END) break;
        }
        assertEquals(80, peak * 72, 1e-8);
        assertEquals(888, d.position, 1e-8);
        assertEquals(0, d.speed, 0);
        assertEquals(0.7, Drive.speedLimit(0.7), 0);
    }

    @Test public void brakesBeforeBendAndHoldsUntilTailClears() {
        south(0, 500);
        world.put(new Track.Pos(0, 0, 500), 9);
        for (int x = 1; x <= 500; x++) world.put(new Track.Pos(x, 0, 500), 1);
        Drive d = drive();
        double before = 0, corner = 0, tail = 0, after = 0;
        for (int tick = 0; tick < 3000; tick++) {
            double head = d.path.distance(d.position + 12);
            if (d.tick(2, 1.2) == Drive.State.END) break;
            assertEquals(d.speed, d.path.distance(d.position + 12) - head, 1e-7);
            if (head < 330) before = Math.max(before, d.speed);
            if (head > 490 && head < 495) corner = d.speed;
            if (head > 506 && head < 508) tail = d.speed;
            if (head > 750) after = Math.max(after, d.speed);
        }
        assertEquals(Drive.MAX_SPEED, before, 1e-7);
        assertTrue(corner > 0 && corner < 0.5);
        assertTrue(tail > 0 && tail < 0.5);
        assertEquals(Drive.MAX_SPEED, after, 1e-7);
        assertEquals(500, d.front().x());
    }

    @Test public void waitsAcrossCurvedChunkBoundaryWithoutTakingStraightRail() {
        var straight = new ArrayList<Track.Pos>();
        for (int z = 0; z < 20; z++) {
            Track.Pos rail = new Track.Pos(15, 0, z);
            world.put(rail, z == 14 ? 9 : 0);
            if (z < LENGTH) straight.add(rail);
        }
        loaded = false;
        Drive d = new Drive(rails, new Drive.Ground() {
            public boolean powered(Track.Pos p) { return false; }
            public boolean loaded(int x, int z) { return x == 0 || loaded; }
        }, straight, false, (p, side) -> true);
        assertEquals(Drive.State.WAITING, run(d, 2));
        assertEquals(14, d.front().z());
        loaded = true;
        world.put(new Track.Pos(16, 0, 14), 1);
        assertEquals(Drive.State.END, run(d, 2));
        assertEquals(new Track.Pos(16, 0, 14), d.front());
    }

    @Test public void eightCarsStayCoupledOverReverseBendsAndGrades() {
        checkCouplings(CarBody.STANDARD);
        checkCouplings(CarBody.LONG);
    }

    private void checkCouplings(CarBody body) {
        CarPath path = new CarPath(body);
        for (int i = 0; i < 480; i++) {
            double t = (i - 150) / 30.0;
            path.add(new Line.Point(10 * Math.sin(t), 4 * Math.cos(t * 1.5), i));
        }
        double[] last = new double[8];
        for (double head = 120; head < 460; head += 0.5) {
            double middle = head;
            CarPath.Pose front = null;
            for (int car = 0; car < 8; car++) {
                CarPath.Pose pose = path.atLength(middle);
                if (front != null) {
                    assertTrue(path.room(front, pose) >= 0.049);
                    assertEquals(0, path.separation(front, pose), 0.001);
                    double[] a = front.point(-(body.length / 2.0), 0, 0), b = pose.point((body.length / 2.0), 0, 0);
                    assertTrue(Math.hypot(Math.hypot(a[0]-b[0], a[1]-b[1]), a[2]-b[2]) < 0.2);
                }
                if (head > 120) assertEquals(0.5, middle - last[car], 0.03);
                last[car] = middle;
                front = pose;
                middle = path.follow(middle);
            }
        }
    }

    @Test public void eightCarsStopCentredAtStationAfterHighSpeedApproach() {
        south(0, 1100);
        var straight = new ArrayList<Track.Pos>();
        for (int z = 0; z < 104; z++) straight.add(new Track.Pos(0, 0, z));
        Drive d = new Drive(rails, new Drive.Ground() {
            public boolean powered(Track.Pos p) { return p.z() >= 800 && p.z() <= 803; }
            public boolean loaded(int x, int z) { return true; }
        }, straight, true, (p, side) -> true);
        Drive.State state = Drive.State.MOVING;
        double peak = 0;
        for (int tick = 0; tick < 2000 && state == Drive.State.MOVING; tick++) {
            state = d.tick(0, Drive.MAX_SPEED);
            peak = Math.max(peak, d.speed);
        }
        assertEquals(Drive.MAX_SPEED, peak, 1e-8);
        assertEquals(Drive.State.ARRIVED, state);
        assertEquals(853, d.head().z());
        assertTrue(d.standable());
    }

    @Test public void crestAndValleyHaveLowerLimitsThanStraightGrades() {
        CarPath path = new CarPath();
        for (int i = 0; i < 300; i++)
            path.add(new Line.Point(0, Math.abs(Math.min(i, 200 - i)), i));
        double max = Drive.MAX_SPEED;
        assertEquals(max, path.safeSpeed(path.distance(40), 13, max, 12, 0.004), 1e-6);
        assertTrue(path.safeSpeed(path.distance(100), 13, max, 12, 0.004) < 0.5);
        assertTrue(path.safeSpeed(path.distance(200), 13, max, 12, 0.004) < 0.5);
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

    /** A line south with a switch at z 200: straight on, or to the east. */
    private Track.Pos junction() {
        south(0, 900);
        for (int x = 1; x < 400; x++) world.put(new Track.Pos(x, 0, 200), 1);
        return new Track.Pos(0, 0, 200);
    }

    @Test public void aSwitchThrownFarEnoughAheadIsFollowed() {
        Track.Pos rail = junction();
        Drive d = drive();
        for (int i = 0; i < 200; i++) d.tick(2, 0.5);
        assertEquals(TurnoutLock.Why.FREE, d.lock(rail, true));
        world.put(rail, 9);
        d.switched(rail);
        for (int i = 0; i < 3000 && d.tick(2, 0.5) != Drive.State.END; i++) { }
        assertEquals(new Track.Pos(399, 0, 200), d.front());
    }

    @Test public void aSwitchTooCloseIsLockedAndNotFollowed() {
        Track.Pos rail = junction();
        Drive d = drive();
        while (d.lock(rail, true) == TurnoutLock.Why.FREE) d.tick(2, 0.5);
        assertEquals(TurnoutLock.Why.COMING, d.lock(rail, true));
        assertEquals(TurnoutLock.Why.FREE, d.lock(rail, false));
        assertTrue(d.approaches(rail));
        world.put(rail, 9);
        d.switched(rail);
        while (d.lock(rail, true) == TurnoutLock.Why.COMING) d.tick(2, 0.5);
        assertEquals(TurnoutLock.Why.OCCUPIED, d.lock(rail, false));
        while (d.lock(rail, true) == TurnoutLock.Why.OCCUPIED) d.tick(2, 0.5);
        // The tail has left it, straight on.
        assertEquals(TurnoutLock.Why.FREE, d.lock(rail, true));
        assertEquals(0, d.front().x());
        assertTrue(d.position > 200);
    }

    @Test public void anAskedStopBeyondAThrownSwitchIsLookedForAgain() {
        Track.Pos rail = junction();
        // Nowhere to stand before the switch.
        for (int z = 14; z < 200; z += 2) world.put(new Track.Pos(0, 0, z), 4);
        Drive d = drive();
        d.position = 130;
        d.tick(2, 0.5);
        assertTrue(d.stop());
        world.put(rail, 9);
        d.switched(rail);
        assertTrue(d.asked());
        for (int i = 0; i < 3000 && d.tick(0, 0.5) != Drive.State.ARRIVED; i++) { }
        assertEquals(200, d.front().z());
        assertTrue(d.front().x() > 0);
    }
}
