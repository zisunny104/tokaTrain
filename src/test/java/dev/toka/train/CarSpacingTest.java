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
    public void coupledCarsMeetThroughABend() {
        // Rails stepped into a quarter circle of 32 blocks, with straight rail before and after it.
        CarPath path = new CarPath();
        for (int x = -50; x < 0; x++) path.add(new Line.Point(x, 0, 0));
        int px = 0, pz = 0;
        path.add(new Line.Point(0, 0, 0));
        for (double a = 0; a <= Math.PI / 2; a += 0.001) {
            int x = (int) Math.round(32 * Math.sin(a)), z = (int) Math.round(32 - 32 * Math.cos(a));
            while (x != px || z != pz) {
                if (x != px) px += Integer.signum(x - px);
                else pz += Integer.signum(z - pz);
                path.add(new Line.Point(px, 0, pz));
            }
        }
        for (int z = pz + 1; z < pz + 50; z++) path.add(new Line.Point(px, 0, z));
        for (double middle = 30; middle < path.distance(path.size() - 1) - 10; middle += 0.5) {
            CarPath.Pose front = path.atLength(middle), rear = path.atLength(path.follow(middle));
            assertEquals(0, CarPath.gap(front, rear), 0.01);
            org.junit.Assert.assertTrue(CarPath.clearance(front, rear) > 0);
        }
    }

    @Test
    public void aCarTipsWithTheSlope() {
        CarPath path = new CarPath();
        for (int i = 0; i < 60; i++) path.add(new Line.Point(0, i < 20 ? 0 : (i - 20) / 4.0, i));
        assertEquals(0, path.atLength(8).pitch(), 1e-9);
        assertEquals(14, path.atLength(40).pitch(), 0.1);
        assertEquals(0, CarPath.gap(path.atLength(30), path.atLength(path.follow(30))), 0.01);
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
