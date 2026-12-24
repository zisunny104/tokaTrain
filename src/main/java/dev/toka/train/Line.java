package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/** The points a train runs along, addressed by the distance from the first one. */
final class Line {
    record Point(double x, double y, double z) {}

    private final List<Point> points = new ArrayList<>();
    private final List<Double> distances = new ArrayList<>();

    Line(List<Point> initial) {
        initial.forEach(this::add);
    }

    void add(Point point) {
        if (points.isEmpty()) {
            distances.add(0.0);
        } else {
            Point last = points.get(points.size() - 1);
            double step = Math.sqrt(sq(point.x - last.x) + sq(point.y - last.y) + sq(point.z - last.z));
            if (step == 0) return;
            distances.add(length() + step);
        }
        points.add(point);
    }

    /** Forgets every point from that one on. */
    void truncate(int size) {
        points.subList(size, points.size()).clear();
        distances.subList(size, distances.size()).clear();
    }

    private static double sq(double v) {
        return v * v;
    }

    double length() {
        return distances.isEmpty() ? 0 : distances.get(distances.size() - 1);
    }

    int size() {
        return points.size();
    }

    Point point(int index) {
        return points.get(index);
    }

    double distanceOf(int index) {
        return distances.get(index);
    }

    /** The index of the last point at or before a distance. */
    int indexAt(double distance) {
        int low = 0, high = points.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (distances.get(middle) <= distance) low = middle;
            else high = middle - 1;
        }
        return low;
    }

    Point at(double distance) {
        double d = Math.max(0, Math.min(length(), distance));
        int i = indexAt(d);
        if (i >= points.size() - 1) return points.get(points.size() - 1);
        Point a = points.get(i), b = points.get(i + 1);
        double part = (d - distances.get(i)) / (distances.get(i + 1) - distances.get(i));
        return new Point(a.x + (b.x - a.x) * part, a.y + (b.y - a.y) * part, a.z + (b.z - a.z) * part);
    }

    /** The heading of travel at a distance, in the degrees minecarts use. */
    double yaw(double distance) {
        if (points.size() < 2) return 0;
        int i = Math.min(indexAt(Math.max(0, distance)), points.size() - 2);
        Point a = points.get(i), b = points.get(i + 1);
        double yaw = Math.toDegrees(Math.atan2(b.z - a.z, b.x - a.x));
        return yaw < 0 ? yaw + 360 : yaw;
    }
}
