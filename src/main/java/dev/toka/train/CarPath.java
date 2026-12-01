package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/**
 * The rails a set of cars moves over, one entry per rail, addressed by a fraction of that count. Cars ride on two bogies:
 * a car is placed between the two points under them and looks from one to the other, which takes it around curves.
 * The points are smoothed, so a zig-zag of curved rails is run as the diagonal it stands for. Pure.
 */
final class CarPath {
    /** Distance of a bogie from the middle of its car. */
    static final double BOGIE = 4;

    /** The middle of a car on the rails and the unit vector it runs toward. */
    record Pose(double x, double y, double z, double dx, double dz) {
        /** The yaw of an entity looking the way the car runs. */
        double yaw() {
            double yaw = Math.toDegrees(Math.atan2(-dx, dz));
            return yaw < 0 ? yaw + 360 : yaw;
        }

        /** A point of the car, given forward of its middle and to the right of the way it runs. */
        double[] local(double forward, double right) {
            return new double[]{x + dx * forward - dz * right, z + dz * forward + dx * right};
        }
    }

    private final List<Line.Point> points = new ArrayList<>();

    void add(Line.Point point) {
        points.add(point);
    }

    /** Forgets every rail from that one on. */
    void truncate(int size) {
        points.subList(size, points.size()).clear();
    }

    int size() {
        return points.size();
    }

    private Line.Point smooth(int i) {
        if (i <= 0 || i >= points.size() - 1) return points.get(Math.max(0, Math.min(points.size() - 1, i)));
        Line.Point a = points.get(i - 1), b = points.get(i), c = points.get(i + 1);
        return new Line.Point((a.x() + 2 * b.x() + c.x()) / 4, (a.y() + 2 * b.y() + c.y()) / 4, (a.z() + 2 * b.z() + c.z()) / 4);
    }

    /** The point at a place between rails; past either end the line goes on straight. */
    Line.Point at(double t) {
        int i = (int) Math.floor(t);
        i = Math.max(0, Math.min(points.size() - 2, i));
        Line.Point a = smooth(i), b = smooth(i + 1);
        double part = t - i;
        return new Line.Point(a.x() + (b.x() - a.x()) * part, a.y() + (b.y() - a.y()) * part, a.z() + (b.z() - a.z()) * part);
    }

    Pose pose(double middle) {
        Line.Point front = at(middle + BOGIE), rear = at(middle - BOGIE);
        double dx = front.x() - rear.x(), dz = front.z() - rear.z(), length = Math.hypot(dx, dz);
        if (length == 0) length = 1;
        return new Pose((front.x() + rear.x()) / 2, (front.y() + rear.y()) / 2, (front.z() + rear.z()) / 2, dx / length, dz / length);
    }
}
