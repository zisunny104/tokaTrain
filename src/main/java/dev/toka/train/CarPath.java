package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/**
 * The rails a set of cars moves over, one entry per rail. Places are given either as a fraction of that count or as the
 * length run along the smoothed line: a zig-zag has more rails than it is long, so cars are spaced by length. Cars ride on two bogies:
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

    /** Length from the first rail to each one, filled as far as asked. */
    private final List<Double> lengths = new ArrayList<>();

    void add(Line.Point point) {
        points.add(point);
        // The rail that was last is smoothed from now on.
        forget(points.size() - 2);
    }

    private void forget(int from) {
        while (lengths.size() > Math.max(0, from)) lengths.remove(lengths.size() - 1);
    }

    private double length(int i) {
        while (lengths.size() <= i) {
            int n = lengths.size();
            if (n == 0) lengths.add(0.0);
            else {
                Line.Point a = smooth(n - 1), b = smooth(n);
                lengths.add(lengths.get(n - 1) + Math.hypot(Math.hypot(b.x() - a.x(), b.z() - a.z()), b.y() - a.y()));
            }
        }
        return lengths.get(i);
    }

    /** The length run up to a place between rails. */
    double distance(double t) {
        int i = Math.max(0, Math.min(points.size() - 2, (int) Math.floor(t)));
        return length(i) + (length(i + 1) - length(i)) * (t - i);
    }

    /** The place between rails a length leads to; past either end a rail counts as one block. */
    private double place(double distance) {
        int last = points.size() - 1;
        if (distance <= 0) return distance;
        if (distance >= length(last)) return last + distance - length(last);
        int low = 0, high = last;
        while (high - low > 1) {
            int mid = (low + high) / 2;
            if (length(mid) <= distance) low = mid;
            else high = mid;
        }
        double span = length(high) - length(low);
        return span == 0 ? low : low + (distance - length(low)) / span;
    }

    /** Forgets every rail from that one on. */
    void truncate(int size) {
        points.subList(size, points.size()).clear();
        forget(size - 1);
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

    /** The car whose middle is at a place between rails, its bogies counted in rails. */
    Pose pose(double middle) {
        return between(at(middle + BOGIE), at(middle - BOGIE));
    }

    /** The car whose middle is that length along the line. */
    Pose atLength(double middle) {
        return between(at(place(middle + BOGIE)), at(place(middle - BOGIE)));
    }

    private static Pose between(Line.Point front, Line.Point rear) {
        double dx = front.x() - rear.x(), dz = front.z() - rear.z(), length = Math.hypot(dx, dz);
        if (length == 0) length = 1;
        return new Pose((front.x() + rear.x()) / 2, (front.y() + rear.y()) / 2, (front.z() + rear.z()) / 2, dx / length, dz / length);
    }
}
