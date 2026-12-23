package dev.toka.train;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DoorLookTest {
    @Test public void doorsOnlyChangeThePartsThatHaveThem() {
        assertEquals(1, StandingCar.look(0, 1));
        assertEquals(CarModel.HEAD + 2, StandingCar.look(CarModel.HEAD, 1));
        assertEquals(CarModel.HEAD + 1, StandingCar.look(CarModel.HEAD, 2));
        assertEquals(CarModel.FRONT_OPEN, StandingCar.look(CarModel.FRONT, 4));
        assertEquals(CarModel.BACK_OPEN, StandingCar.look(CarModel.BACK, 8));
        assertEquals(CarModel.BACK, StandingCar.look(CarModel.BACK, 7));
        assertEquals(CarModel.PANTOGRAPH, StandingCar.look(CarModel.PANTOGRAPH, 15));
        assertEquals(CarModel.JOINT, StandingCar.look(CarModel.JOINT, 15));
    }
}
