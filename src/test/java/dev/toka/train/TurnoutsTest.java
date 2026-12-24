package dev.toka.train;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class TurnoutsTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static final Track.Pos LEVER = new Track.Pos(9, 64, 9), SIGN = new Track.Pos(-8, 65, 9);

    private static Turnouts.Turnout at(int number, int x) {
        return new Turnouts.Turnout(number, "世界", new Track.Pos(x, 64, 0), true, null, null);
    }

    private Path file() {
        return folder.getRoot().toPath().resolve("switches.yml");
    }

    @Test public void numbersAreNeverGivenTwiceByThemselves() {
        var turnouts = new Turnouts(file());
        assertEquals(1, turnouts.next());
        turnouts.put(at(1, 0));
        turnouts.put(at(2, 1));
        turnouts.put(at(4, 2));
        assertEquals(3, turnouts.next());
        turnouts.remove(2);
        assertNull(turnouts.remove(2));
        turnouts = new Turnouts(file());
        assertEquals(3, turnouts.next());
        turnouts.put(at(3, 3));
        assertEquals(5, turnouts.next());
        // Chosen by hand, a number that is free now is fine.
        assertNull(turnouts.get(2));
        turnouts.put(at(2, 1));
        assertEquals(4, turnouts.all().size());
    }

    @Test public void bindingsAreKept() {
        var turnouts = new Turnouts(file());
        turnouts.put(at(1, 0).withSign(SIGN, false).withLever(LEVER));
        turnouts.put(at(2, 5).withLever(LEVER));
        var again = new Turnouts(file());
        assertEquals(turnouts.all(), again.all());
        assertEquals(1, again.withSign("世界", SIGN).number());
        assertNull(again.withSign("other", SIGN));
        assertEquals(List.of(1, 2), again.withLever("世界", LEVER).stream().map(Turnouts.Turnout::number).toList());
        assertEquals(2, again.at("世界", new Track.Pos(5, 64, 0)).number());
    }

    @Test public void aFailedSaveChangesNothing() throws Exception {
        Files.createDirectories(file().resolve("in the way"));
        assertThrows(IllegalStateException.class, () -> new Turnouts(file()));
        Files.delete(file().resolve("in the way"));
        Files.delete(file());
        var turnouts = new Turnouts(file());
        Files.createDirectories(file().resolve("in the way"));
        assertThrows(IllegalStateException.class, () -> turnouts.put(at(1, 0)));
        assertEquals(List.of(), turnouts.all());
        assertEquals(1, turnouts.next());
    }

    @Test public void thePowerWhenBoundIsTheFirstDirection() {
        for (boolean bound : new boolean[]{true, false}) {
            var turnout = at(3, 0).withSign(SIGN, bound);
            assertFalse(turnout.thrown(bound));
            assertTrue(turnout.thrown(!bound));
        }
    }

    @Test public void signText() {
        assertEquals(new SwitchSign("西門 北", "往本線", "往車庫"), SwitchSign.parse("道岔 西門 北,往本線, 往車庫"));
        assertEquals(new SwitchSign("", "a", "b"), SwitchSign.parse("Switch,a,b"));
        assertEquals(new SwitchSign("北", "a", "b"), SwitchSign.parse("道岔　北,a,b"));
        for (String bad : new String[]{null, "", "3", "道岔", "道岔,a", "道岔,a,", "道岔,,b", "道岔,a,b,c", "速限,a,b", "switches,a,b"})
            assertNull(bad, SwitchSign.parse(bad));
    }

    @Test public void faceMarksTheCurrentDirection() {
        var sign = new SwitchSign("西門北", "本線", "車庫");
        java.util.function.BiFunction<String, Object[], String> text = (key, args) -> key.substring(12) + List.of(args);
        assertArrayEquals(new String[]{"named[3, 西門北]", "current[本線]", "other[車庫]", "click[]"}, sign.face(3, false, text));
        assertArrayEquals(new String[]{"named[3, 西門北]", "other[本線]", "current[車庫]", "click[]"}, sign.face(3, true, text));
        assertArrayEquals(new String[]{"title[西門北]", "other[本線]", "other[車庫]", "unbound[]"}, sign.face(null, false, text));
        assertEquals("number[3]", new SwitchSign("", "a", "b").face(3, false, text)[0]);
    }

    @Test public void lockedWithinTheStoppingDistanceAndUnderATrain() {
        assertEquals(50, TurnoutLock.stopping(1, 0.01), 1e-9);
        assertEquals(TurnoutLock.Why.COMING, TurnoutLock.check(50 + TurnoutLock.MARGIN, 50, true));
        assertEquals(TurnoutLock.Why.FREE, TurnoutLock.check(50.1 + TurnoutLock.MARGIN, 50, true));
        assertEquals(TurnoutLock.Why.FREE, TurnoutLock.check(3, 0, false));
        assertEquals(TurnoutLock.Why.OCCUPIED, TurnoutLock.check(0, 0, false));
        assertEquals(TurnoutLock.Why.FREE, TurnoutLock.check(TurnoutLock.ELSEWHERE, 50, true));
        assertEquals(TurnoutLock.Why.OCCUPIED, TurnoutLock.Why.COMING.or(TurnoutLock.Why.OCCUPIED).or(TurnoutLock.Why.FREE));
    }

    @Test public void aCalledTrainIsSetOnItsWayToTheSignOnly() {
        var rails = new java.util.ArrayList<Track.Pos>();
        for (int x = 0; x <= 60; x++) rails.add(new Track.Pos(x, 64, 0));
        var line = new Line(rails.stream().map(pos -> Trains.point(null, pos)).toList());
        var train = new Train(null, null, line, rails, (x, y, z) -> 1, 100, null);
        train.destination(rails.get(30), 30);
        assertEquals(TurnoutLock.Why.COMING, train.lock(rails.get(10)));
        assertEquals(TurnoutLock.Why.COMING, train.lock(rails.get(28)));
        assertEquals(TurnoutLock.Why.FREE, train.lock(rails.get(40)));
        assertEquals(TurnoutLock.Why.FREE, train.lock(new Track.Pos(40, 64, 5)));
        train.switched(rails.get(28));
        assertEquals(61, line.size());
        train.switched(rails.get(40));
        assertEquals(41, line.size());
        // On a recorded route it keeps to the route, and only what is close is locked.
        var recorded = new Line(rails.stream().map(pos -> Trains.point(null, pos)).toList());
        var scheduled = new Train(null, "loop", recorded, rails, (x, y, z) -> 1, 0, null);
        assertEquals(TurnoutLock.Why.COMING, scheduled.lock(rails.get(10)));
        assertEquals(TurnoutLock.Why.FREE, scheduled.lock(rails.get(28)));
        scheduled.switched(rails.get(28));
        assertEquals(61, recorded.size());
    }
}
