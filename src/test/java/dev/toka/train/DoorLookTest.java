package dev.toka.train;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DoorLookTest {
    @Test public void doorsOnlyChangeThePartsThatHaveThem() {
        assertEquals(1, StandingCar.look(0, 1, true));
        assertEquals(CarModel.HEAD + 2, StandingCar.look(CarModel.HEAD, 1, true));
        assertEquals(CarModel.HEAD + 1, StandingCar.look(CarModel.HEAD, 2, true));
        assertEquals(CarModel.FRONT_OPEN, StandingCar.look(CarModel.FRONT, 4, true));
        assertEquals(CarModel.BACK_OPEN, StandingCar.look(CarModel.BACK, 8, true));
        assertEquals(CarModel.BACK, StandingCar.look(CarModel.BACK, 7, true));
        assertEquals(CarModel.PANTOGRAPH, StandingCar.look(CarModel.PANTOGRAPH, 15, true));
        assertEquals(CarModel.JOINT, StandingCar.look(CarModel.JOINT, 15, true));
        assertEquals(CarModel.HEAD + 1, StandingCar.look(CarModel.HEAD, 1, false));
    }
}
