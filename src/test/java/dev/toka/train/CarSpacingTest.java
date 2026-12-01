package dev.toka.train;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CarSpacingTest {
    @Test
    public void carsKeepTheirLengthOnAZigZag() {
        CarPath path = new CarPath();
        for (int i = 0; i < 80; i++) path.add(new Line.Point((i + 1) / 2, 0, i / 2));
        double head = path.distance(70);
        CarPath.Pose first = path.atLength(head - 6), second = path.atLength(head - 19);
        assertEquals(13, Math.hypot(first.x() - second.x(), first.z() - second.z()), 0.3);
    }

    @Test
    public void straightRailsAreOneBlockEach() {
        CarPath path = new CarPath();
        for (int i = 0; i < 40; i++) path.add(new Line.Point(0, 0, i));
        // The two end rails are not smoothed, which changes nothing on a straight.
        assertEquals(25.5, path.distance(25.5), 1e-9);
        assertEquals(20, path.atLength(20).z(), 1e-9);
    }
}
