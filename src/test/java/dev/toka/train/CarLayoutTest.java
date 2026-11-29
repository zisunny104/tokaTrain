package dev.toka.train;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CarLayoutTest {
    @Test public void sizeDoorsAndNoOverlap() {
        for (var heading : Track.Side.values()) {
            var cells = CarLayout.cells(heading, 1);
            assertEquals(CarLayout.LENGTH * 3 * 4, cells.size());
            assertEquals(cells.size(), cells.stream().map(c -> c.x() + " " + c.y() + " " + c.z()).distinct().count());
            // two doors of two by two on each side
            assertEquals(8, cells.stream().filter(c -> c.side() == -1).count());
            assertEquals(8, cells.stream().filter(c -> c.side() == 1).count());
        }
    }

    @Test public void onlyTheOuterEndsOfASetAreShut() {
        var cells = CarLayout.cells(Track.Side.SOUTH, 3);
        var shut = cells.stream().filter(c -> c.x() == 0 && c.y() == 2 && c.id() != 0).map(CarLayout.Cell::z).sorted().toList();
        assertEquals(java.util.List.of(0, CarLayout.LENGTH * 3 - 1), shut);
    }

    @Test public void rightOfNorthIsEast() {
        var door = CarLayout.cells(Track.Side.NORTH, 1).stream().filter(c -> c.side() == 1).findFirst().orElseThrow();
        assertEquals(1, door.x());
        assertEquals(-3, door.z());
    }
}
