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

    @Test public void aSetWithTwoCabsIsTheSameFromEitherEnd() {
        for (int cars = 1; cars <= 2; cars++) {
            int length = CarBody.STANDARD.length * cars;
            var from = new java.util.HashSet<String>();
            for (var cell : CarLayout.cells(Track.Side.SOUTH, cars, CarBody.STANDARD, true))
                if (cell.id() != 0) from.add(cell.x() + "," + cell.y() + "," + cell.z() + "," + cell.id());
            var back = new java.util.HashSet<String>();
            for (var cell : CarLayout.cells(Track.Side.NORTH, cars, CarBody.STANDARD, true))
                if (cell.id() != 0) back.add(cell.x() + "," + cell.y() + "," + (cell.z() + length - 1) + "," + cell.id());
            org.junit.Assert.assertEquals(from, back);
        }
    }

    @Test public void equipmentIsSwitchedWhereItIsDrawn() {
        int length = CarBody.STANDARD.length;
        org.junit.Assert.assertEquals("lift", CarLayout.equipment(6, 1, 1, length));
        org.junit.Assert.assertEquals("boom", CarLayout.equipment(11, 1, -1, length));
        org.junit.Assert.assertEquals("bow", CarLayout.equipment(6, 3, 0, length));
        org.junit.Assert.assertEquals("sensor", CarLayout.equipment(5, 0, -1, length));
        // The cab, the aisle floor and the doors keep what a click on them did before.
        org.junit.Assert.assertNull(CarLayout.equipment(2, 1, 1, length));
        org.junit.Assert.assertNull(CarLayout.equipment(6, 0, 0, length));
        org.junit.Assert.assertNull(CarLayout.equipment(3, 1, 1, length));
    }

    @Test public void serviceBodyHasOneBlockDoors() {
        var cells = CarLayout.cells(Track.Side.SOUTH, 1, CarBody.SERVICE);
        assertEquals(java.util.List.of(3, 9), cells.stream().filter(c -> c.side() == 1 && c.y() == 1)
                .map(CarLayout.Cell::z).sorted().toList());
    }

    @Test public void onlyTheOuterEndsOfASetAreShut() {
        var cells = CarLayout.cells(Track.Side.SOUTH, 3);
        var shut = cells.stream().filter(c -> c.x() == 0 && c.y() == 2 && c.id() != 0).map(CarLayout.Cell::z).sorted().toList();
        assertEquals(java.util.List.of(0, CarLayout.LENGTH * 3 - 1), shut);
    }

    @Test public void endDoorsOpenOneByOneAndShutWithTheRest() {
        var cells = CarLayout.cells(Track.Side.SOUTH, 2);
        assertEquals(2, cells.stream().filter(c -> c.side() == CarLayout.FRONT_DOOR).count());
        assertEquals(2, cells.stream().filter(c -> c.side() == CarLayout.REAR_DOOR && c.z() == CarLayout.LENGTH * 2 - 1).count());
        // "both" opens the side doors only; shutting everything reaches the end doors too
        org.junit.Assert.assertFalse(CarLayout.reaches(0, true, CarLayout.FRONT_DOOR));
        org.junit.Assert.assertTrue(CarLayout.reaches(0, false, CarLayout.REAR_DOOR));
        org.junit.Assert.assertTrue(CarLayout.reaches(0, true, -1));
        org.junit.Assert.assertFalse(CarLayout.reaches(1, false, CarLayout.FRONT_DOOR));
        assertEquals(15, java.util.stream.IntStream.of(-1, 1, CarLayout.FRONT_DOOR, CarLayout.REAR_DOOR).map(CarLayout::doorBit).sum());
    }

    @Test public void boardingAHaltedSetPicksTheChairOrTheNearestFreeBench() {
        for (var heading : Track.Side.values()) {
            var spots = CarLayout.spots(heading, 2);
            assertEquals(1, spots.stream().filter(CarLayout.Spot::driver).count());
            assertEquals(0, spots.stream().filter(CarLayout.Spot::driver).findFirst().orElseThrow().car());
        }
        var spots = CarLayout.spots(Track.Side.SOUTH, 2);
        var chair = CarLayout.pick(spots, s -> true, true, 0, 4, 0);
        org.junit.Assert.assertTrue(chair.driver());
        var bench = CarLayout.pick(spots, s -> true, false, 0, 4, -1);
        org.junit.Assert.assertFalse(bench.driver());
        var other = CarLayout.pick(spots, s -> !s.equals(bench), false, 0, 4, -1);
        org.junit.Assert.assertNotEquals(bench, other);
        assertEquals(1, CarLayout.pick(spots, s -> true, false, 1, 0, 1).car());
        org.junit.Assert.assertNull(CarLayout.pick(spots, s -> false, true, 0, 0, 0));
    }

    @Test public void longBodyDoorsAndSeatsAlignInEveryDirection() {
        for (var direction : Track.Side.values()) {
            var cells = CarLayout.cells(direction, 2, CarBody.LONG);
            assertEquals(30 * 3 * 4, cells.size());
            var doors = cells.stream().filter(c -> c.side() == 1 && c.y() == 1)
                    .map(c -> c.x() * direction.dx + c.z() * direction.dz).sorted().toList();
            assertEquals(java.util.List.of(3,4,10,11,18,19,25,26), doors);
            var spots = CarLayout.spots(direction, 2, CarBody.LONG);
            assertEquals(35, spots.size());
            assertEquals(1, spots.stream().filter(CarLayout.Spot::driver).count());
            for (var seat : spots) {
                org.junit.Assert.assertFalse(doors.contains((int) seat.along()));
                assertEquals(seat, CarLayout.pick(spots, s -> true, seat.driver(), seat.car(), seat.forward(), seat.right()));
            }
        }
    }

    @Test public void rightOfNorthIsEast() {
        var door = CarLayout.cells(Track.Side.NORTH, 1).stream().filter(c -> c.side() == 1).findFirst().orElseThrow();
        assertEquals(1, door.x());
        assertEquals(-3, door.z());
    }
}
