package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/**
 * The rails a set of cars moves over, one entry per rail. Places are given either as a fraction of that count or as the
 * length run along the smoothed line: a zig-zag has more rails than it is long, so cars are spaced by length. Cars ride on two bogies:
 * a car is placed between the two points under them and looks from one to the other, which takes it around curves.
 * The points are smoothed, so a zig-zag of curved rails is run as the diagonal it stands for, and rails stepped into a
 * wide bend as a curve. Cars are coupled end to end, and tip with the slope under their bogies. Pure.
 */
final class CarPath {
    /** Distance of a bogie from the middle of its car. */
    static final double BOGIE = 4;
    /** Rails to either side a point is smoothed over. */
    private static final int SMOOTH = 8;
    /** From the middle of a car to its coupler and to its end wall, and from its middle line to its side wall. */
    static final double COUPLER = CarLayout.LENGTH / 2.0, WALL = 6, SIDE = 1.5;
    /** The height of the roof above the floor. */
    private static final double ROOF = 2.75;
    /** The room kept between the end walls of two cars, and the most their couplers are pulled apart for it. */
    private static final double ROOM = 0.05, STRETCH = 1;

    /**
     * The middle of a car on the rails, the unit vector along the ground it runs toward, and its slope: how much it rises
     * for each block run that way.
     */
    record Pose(double x, double y, double z, double dx, double dz, double slope) {
        /** Degrees the front is raised. */
        double pitch() {
            return Math.toDegrees(Math.atan(slope));
        }

        /** The unit vector along the car. */
        double[] along() {
            double n = Math.sqrt(1 + slope * slope);
            return new double[]{dx / n, slope / n, dz / n};
        }

        /** A point fixed to the car: forward of its middle, to the right of it and above its floor. */
        double[] point(double forward, double right, double up) {
            double n = Math.sqrt(1 + slope * slope), run = (forward - up * slope) / n;
            return new double[]{x + dx * run - dz * right, y + (forward * slope + up) / n, z + dz * run + dx * right};
        }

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
        // The rails that were near the end are smoothed over more from now on.
        forget(points.size() - 1 - SMOOTH);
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
        forget(size - SMOOTH);
    }

    int size() {
        return points.size();
    }

    private Line.Point smooth(int i) {
        int reach = Math.min(SMOOTH, Math.min(i, points.size() - 1 - i));
        if (reach <= 0) return points.get(Math.max(0, Math.min(points.size() - 1, i)));
        double x = 0, y = 0, z = 0, total = 0;
        for (int j = -reach; j <= reach; j++) {
            // Binomial weights, the middle row of Pascal's triangle for the reach.
            double weight = binomial(2 * reach, reach + j);
            Line.Point p = points.get(i + j);
            x += p.x() * weight;
            y += p.y() * weight;
            z += p.z() * weight;
            total += weight;
        }
        return new Line.Point(x / total, y / total, z / total);
    }

    private static double binomial(int n, int k) {
        double value = 1;
        for (int i = 1; i <= k; i++) value = value * (n - k + i) / i;
        return value;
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

    /**
     * The length to the middle of the car coupled behind one whose middle is that length along the line: their couplers
     * meet, unless a bend is so sharp that the end walls would run into each other, which pulls them a little apart.
     */
    double follow(double middle) {
        Pose front = atLength(middle);
        double near = middle - COUPLER, far = middle - 2 * COUPLER - 8;
        double met = solve(far, near, t -> gap(front, atLength(t)) >= 0);
        if (clearance(front, atLength(met)) >= ROOM) return met;
        double apart = solve(far, met, t -> gap(front, atLength(t)) >= STRETCH);
        return solve(apart, met, t -> clearance(front, atLength(t)) >= ROOM);
    }

    /** The greatest length from low to high that passes, where lower ones pass and higher ones do not. */
    private static double solve(double low, double high, java.util.function.DoublePredicate passes) {
        for (int i = 0; i < 24; i++) {
            double mid = (low + high) / 2;
            if (passes.test(mid)) low = mid;
            else high = mid;
        }
        return low;
    }

    /** How far the second point lies beyond the first, the way two cars run on average. */
    private static double beyond(Pose front, Pose rear, double[] from, double[] to) {
        double[] a = front.along(), b = rear.along();
        double x = a[0] + b[0], y = a[1] + b[1], z = a[2] + b[2], n = Math.sqrt(x * x + y * y + z * z);
        return n == 0 ? 0 : ((to[0] - from[0]) * x + (to[1] - from[1]) * y + (to[2] - from[2]) * z) / n;
    }

    /** The room between the couplers of a car and the one behind it, negative when they pass each other. */
    static double gap(Pose front, Pose rear) {
        return beyond(front, rear, rear.point(COUPLER, 0, 0), front.point(-COUPLER, 0, 0));
    }

    /** The least room between the corners of the facing end walls of two cars. */
    static double clearance(Pose front, Pose rear) {
        double least = Double.MAX_VALUE;
        for (double right : new double[]{-SIDE, SIDE})
            for (double up : new double[]{0, ROOF})
                least = Math.min(least, beyond(front, rear, rear.point(WALL, right, up), front.point(-WALL, right, up)));
        return least;
    }

    /** Where the folds between two coupled cars go: halfway between their couplers, turned halfway between the cars. */
    static Pose joint(Pose front, Pose rear) {
        double[] a = front.point(-COUPLER, 0, 0), b = rear.point(COUPLER, 0, 0);
        double dx = front.dx() + rear.dx(), dz = front.dz() + rear.dz(), n = Math.hypot(dx, dz);
        if (n == 0) n = 1;
        return new Pose((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2, dx / n, dz / n, (front.slope() + rear.slope()) / 2);
    }

    private static Pose between(Line.Point front, Line.Point rear) {
        double dx = front.x() - rear.x(), dz = front.z() - rear.z(), length = Math.hypot(dx, dz);
        double run = length;
        if (length == 0) length = 1;
        return new Pose((front.x() + rear.x()) / 2, (front.y() + rear.y()) / 2, (front.z() + rear.z()) / 2, dx / length, dz / length,
                run == 0 ? 0 : (front.y() - rear.y()) / run);
    }
}
