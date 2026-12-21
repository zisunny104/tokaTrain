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
    /** Rails to either side a point is smoothed over. */
    private static final int SMOOTH = 8;
    /** From the middle of a car to its coupler and to its end wall, and from its middle line to its side wall. */
    static final double COUPLER = CarLayout.LENGTH / 2.0, WALL = 6, SIDE = 1.5;
    private final double bogie, coupler, wall;
    private final boolean alignEnds;

    CarPath() { this(CarBody.STANDARD); }

    CarPath(CarBody body) { this(body, true); }

    CarPath(CarBody body, boolean alignEnds) {
        this.alignEnds = alignEnds;
        bogie = body.bogieDistance / 2.0;
        coupler = body.length / 2.0;
        wall = coupler - 0.5;
    }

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

        // Bedrock's positive X rotation lowers the local -Z nose. Trailers face the other way.
        int modelPitch(boolean facesTravel) {
            int degrees = (int) Math.round(pitch());
            return facesTravel ? -degrees : degrees;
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

    private static final double MIN_CURVE_SPEED = 0.30;
    private static final double LATERAL_ACCELERATION = 0.018;
    private final List<Double> limits = new ArrayList<>();
    private final List<Line.Point> filtered = new ArrayList<>();
    private final List<Line.Point> points = new ArrayList<>();

    /** Length from the first rail to each one, filled as far as asked. */
    private final List<Double> lengths = new ArrayList<>();

    void add(Line.Point point) {
        points.add(point);
        // The rails that were near the end are smoothed over more from now on.
        forget(points.size() - 1 - SMOOTH);
    }

    private void forget(int from) {
        int keep = Math.max(0, from);
        while (limits.size() > Math.max(0, keep - 2)) limits.remove(limits.size() - 1);
        while (lengths.size() > keep) lengths.remove(lengths.size() - 1);
        while (filtered.size() > keep) filtered.remove(filtered.size() - 1);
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
    double place(double distance) {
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
        while (filtered.size() <= i) filtered.add(null);
        Line.Point point = filtered.get(i);
        if (point == null) filtered.set(i, point = filter(i));
        return point;
    }

    private Line.Point filter(int i) {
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

    // Compare tangents on both sides of a rail. Include vertical bends at crests and valleys.
    private double limitSquared(int i) {
        while (limits.size() <= i) limits.add(null);
        Double cached = limits.get(i);
        if (cached != null) return cached;
        Line.Point a = smooth(i - 2), b = smooth(i), c = smooth(i + 2);
        double x = b.x() - a.x(), y = b.y() - a.y(), z = b.z() - a.z();
        double u = c.x() - b.x(), v = c.y() - b.y(), w = c.z() - b.z();
        double first = Math.sqrt(x*x + y*y + z*z), second = Math.sqrt(u*u + v*v + w*w);
        double cosine = first * second == 0 ? -1 : (x*u + y*v + z*w) / (first * second);
        double bend = Math.acos(Math.max(-1, Math.min(1, cosine)));
        double cap = bend < 1e-6 ? Drive.MAX_SPEED * Drive.MAX_SPEED
                : Math.max(MIN_CURVE_SPEED * MIN_CURVE_SPEED, LATERAL_ACCELERATION * (first + second) / (2 * bend));
        limits.set(i, cap);
        return cap;
    }

    double safeSpeed(double head, int carsLength, double maximum, double ahead, double brakingRate) {
        double squared = maximum * maximum;
        int start = Math.max(2, (int) place(head - carsLength - 3));
        for (int i = start; i + 2 < size(); i++) {
            double delta = length(i) - head;
            if (delta > ahead) break;
            squared = Math.min(squared, limitSquared(i) + 2 * brakingRate * Math.max(0, delta - 3));
        }
        return Math.sqrt(squared);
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
        return between(at(middle + bogie), at(middle - bogie));
    }

    /** The car whose middle is that length along the line. */
    Pose atLength(double middle) {
        Pose base = between(at(place(middle + bogie)), at(place(middle - bogie)));
        if (!alignEnds) return base;
        // Keep the bogies' heading. Sample both coupling heights so adjoining cars
        // share the grade transition, retaining some wheel support over sharp crests.
        Line.Point nose = at(place(middle + coupler)), tail = at(place(middle - coupler));
        double front = nose.y(), rear = tail.y();
        if (base.slope() == 0 && Math.abs(front - base.y()) < 0.001 && Math.abs(rear - base.y()) < 0.001)
            return base;
        double rise = (front - rear) / (2 * coupler);
        double wheelRise = base.slope() / Math.hypot(1, base.slope());
        double sin = Math.clamp(0.8 * rise + 0.2 * wheelRise, -0.999, 0.999);
        double y = base.y() + 0.8 * ((front + rear) * 0.5 - base.y());
        // Adjust only along the heading, leaving the lateral position on curves untouched.
        double shift = 0.8 * (((nose.x() + tail.x()) * 0.5 - base.x()) * base.dx()
                + ((nose.z() + tail.z()) * 0.5 - base.z()) * base.dz());
        return new Pose(base.x() + shift * base.dx(), y, base.z() + shift * base.dz(),
                base.dx(), base.dz(), sin / Math.sqrt(1 - sin * sin));
    }

    /**
     * The length to the middle of the car coupled behind one whose middle is that length along the line: their couplers
     * meet, unless a bend is so sharp that the end walls would run into each other, which pulls them a little apart.
     */
    double follow(double middle) {
        Pose front = atLength(middle);
        double nominal = middle - 2 * coupler;
        Pose behind = atLength(nominal);
        if (Math.abs(separation(front, behind)) < 1e-7 && room(front, behind) >= ROOM) return nominal;
        double near = middle - coupler, far = middle - 2 * coupler - 8;
        double met = solve(far, near, t -> separation(front, atLength(t)) >= 0);
        if (room(front, atLength(met)) >= ROOM) return met;
        double apart = solve(far, met, t -> separation(front, atLength(t)) >= STRETCH);
        return solve(apart, met, t -> room(front, atLength(t)) >= ROOM);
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
        return gap(front, rear, COUPLER);
    }

    double separation(Pose front, Pose rear) { return gap(front, rear, coupler); }

    private static double gap(Pose front, Pose rear, double span) {
        return beyond(front, rear, rear.point(span, 0, 0), front.point(-span, 0, 0));
    }

    /** The least room between the corners of the facing end walls of two cars. */
    static double clearance(Pose front, Pose rear) {
        return clearance(front, rear, WALL);
    }

    double room(Pose front, Pose rear) { return clearance(front, rear, wall); }

    private static double clearance(Pose front, Pose rear, double span) {
        double least = Double.MAX_VALUE;
        for (double right : new double[]{-SIDE, SIDE})
            for (double up : new double[]{0, ROOF})
                least = Math.min(least, beyond(front, rear, rear.point(span, right, up), front.point(-span, right, up)));
        return least;
    }

    /** Where the folds between two coupled cars go: halfway between their couplers, turned halfway between the cars. */
    static Pose joint(Pose front, Pose rear) { return joint(front, rear, COUPLER); }

    Pose connector(Pose front, Pose rear) { return joint(front, rear, coupler); }

    private static Pose joint(Pose front, Pose rear, double span) {
        double[] a = front.point(-span, 0, 0), b = rear.point(span, 0, 0);
        double dx = front.dx() + rear.dx(), dz = front.dz() + rear.dz(), n = Math.hypot(dx, dz);
        if (n == 0) n = 1;
        return new Pose((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2, dx / n, dz / n, Math.tan(Math.toRadians((front.pitch() + rear.pitch()) / 2)));
    }

    private static Pose between(Line.Point front, Line.Point rear) {
        double dx = front.x() - rear.x(), dz = front.z() - rear.z(), length = Math.hypot(dx, dz);
        double run = length;
        if (length == 0) length = 1;
        return new Pose((front.x() + rear.x()) / 2, (front.y() + rear.y()) / 2, (front.z() + rear.z()) / 2, dx / length, dz / length,
                run == 0 ? 0 : (front.y() - rear.y()) / run);
    }
}
