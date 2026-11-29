package dev.toka.train;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CarPathTest {
    @Test public void aStraightLineKeepsTheCarOnIt() {
        var path = new CarPath();
        for (int i = 0; i < 20; i++) path.add(new Line.Point(0.5, 4, i + 0.5));
        CarPath.Pose pose = path.pose(10);
        assertEquals(10.5, pose.z(), 1e-9);
        assertEquals(0, pose.yaw(), 1e-9);
        // facing south, the right hand points west
        assertEquals(-0.5, pose.local(0, 1)[0], 1e-9);
    }

    @Test public void aZigZagIsRunAsItsDiagonal() {
        var path = new CarPath();
        for (int i = 0; i < 30; i++) path.add(new Line.Point((i + 1) / 2, 0, i / 2));
        for (double t = 8; t < 20; t += 0.25) assertEquals(315, path.pose(t).yaw(), 4);
    }

    @Test public void aCornerTurnsTheCarGradually() {
        var path = new CarPath();
        for (int i = 0; i <= 20; i++) path.add(new Line.Point(0, 0, i));
        for (int i = 1; i <= 20; i++) path.add(new Line.Point(-i, 0, 20));
        assertEquals(0, path.pose(10).yaw(), 1e-9);
        assertEquals(45, path.pose(20).yaw(), 1e-9);
        assertEquals(90, path.pose(30).yaw(), 1e-9);
    }
}
