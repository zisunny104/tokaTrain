package dev.toka.train;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CarLayoutTest {
    @Test public void sizeDoorsAndNoOverlap() {
        for (var heading : Track.Side.values()) {
            var cells = CarLayout.cells(heading);
            assertEquals(CarLayout.LENGTH * 3 * 4, cells.size());
            assertEquals(cells.size(), cells.stream().map(c -> c.x() + " " + c.y() + " " + c.z()).distinct().count());
            // two doors of two by two on each side
            assertEquals(8, cells.stream().filter(c -> c.side() == -1).count());
            assertEquals(8, cells.stream().filter(c -> c.side() == 1).count());
        }
    }

    @Test public void rightOfNorthIsEast() {
        var door = CarLayout.cells(Track.Side.NORTH).stream().filter(c -> c.side() == 1).findFirst().orElseThrow();
        assertEquals(1, door.x());
        assertEquals(-3, door.z());
    }
}
