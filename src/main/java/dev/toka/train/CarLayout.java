package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/**
 * The blocks of one standing car: a body with a one-block connection at each end, 3 wide, the floor in the layer of
 * the rail, so one walks one block above it, and three more blocks above the floor, the roof included. Pure: positions are
 * counted from the rail the car starts on.
 */
final class CarLayout {
    static final int BODY = 11, LENGTH = BODY + 2;
    private static final int CONCRETE = 236, SEAT = 164, DOOR = 400, WINDOW = 167;
    private static final int GRAY = 7, BLUE = 11, BLACK = 15;
    private static final int OPEN = 8;

    /** The doors shutting the way through at the two outer ends of a set: at the head, and at the other end. */
    static final int FRONT_DOOR = 2, REAR_DOOR = 3;

    /**
     * @param side -1 for a block of the left doors, 1 of the right doors, {@link #FRONT_DOOR} or {@link #REAR_DOOR} for
     *             one of an end door, 0 otherwise; id 0 is room that has to stay free
     */
    record Cell(int x, int y, int z, int id, int data, int side) {}

    private CarLayout() {}

    /** Whether a block of a car is part of a bench. */
    static boolean bench(Cell cell) {
        return cell.id() == SEAT;
    }

    /** Whether a block of a car is one of its side windows. */
    static boolean window(Cell cell) {
        return cell.id() == WINDOW;
    }

    /** The bit a door has among the open ones. */
    static int doorBit(int side) {
        return switch (side) {
            case -1 -> 1;
            case 1 -> 2;
            case FRONT_DOOR -> 4;
            case REAR_DOOR -> 8;
            default -> 0;
        };
    }

    /**
     * Whether a request for a side reaches a door: 0 means both side doors when opening, and every door there is when
     * shutting.
     */
    static boolean reaches(int asked, boolean open, int door) {
        if (door == 0) return false;
        return asked == 0 ? !open || door == -1 || door == 1 : asked == door;
    }

    /**
     * The work equipment a block of a car stands for, or null: the platform and the crane of the maintenance car on
     * its sides, the collector on the roof and the sensors under the floor of the inspection car.
     *
     * @param along blocks from the front of the car's own model, {@code across} from its middle line
     */
    static String equipment(int along, int height, int across, int length) {
        int middle = length / 2;
        boolean side = Math.abs(across) == 1;
        if (side && height == 1 && Math.abs(along - middle) <= 2) return "lift";
        if (side && height == 1 && (along == length - 3 || along == length - 2)) return "boom";
        if (height == 3 && Math.abs(along - middle) <= 1) return "bow";
        if (side && height == 0 && Math.abs(along - middle) <= 2) return "sensor";
        return null;
    }

    /** Data of the cab door, an iron trapdoor standing on the side of the cab that is away from the head. */
    static int cabDoor(Track.Side heading) {
        return panel(heading);
    }

    /** Data of an open trapdoor lying against the given side of its block. */
    private static int panel(Track.Side side) {
        return OPEN | switch (side) {
            case WEST -> 0;
            case EAST -> 1;
            case NORTH -> 2;
            case SOUTH -> 3;
        };
    }

    /** Data of stairs whose high back is on the given side. */
    private static int back(Track.Side side) {
        return switch (side) {
            case EAST -> 0;
            case WEST -> 1;
            case SOUTH -> 2;
            case NORTH -> 3;
        };
    }

    /**
     * A seat counted in the car it is in: forward of its middle and right of the way, both as the set drives, which is
     * against the heading. {@code driver} marks the chair of the driver.
     */
    record Spot(int car, double forward, double right, boolean driver, int length) {
        /** How far along the set from the head end, in the heading. */
        double along() {
            return car * length + length / 2 - forward;
        }
    }

    static List<Spot> spots(Track.Side heading, int cars) {
        return spots(heading, cars, CarBody.STANDARD);
    }

    static List<Spot> spots(Track.Side heading, int cars, CarBody body) {
        return spots(heading, cars, body, false);
    }

    static List<Spot> spots(Track.Side heading, int cars, CarBody body, boolean doubleCab) {
        Track.Side right = right(heading);
        List<Spot> spots = new ArrayList<>();
        for (Cell cell : cells(heading, cars, body, doubleCab)) {
            if (!bench(cell) || cell.y() != 1) continue;
            int along = cell.x() * heading.dx + cell.z() * heading.dz, across = cell.x() * right.dx + cell.z() * right.dz;
            // The chair at the far desk is the driver's, not a passenger's.
            if (doubleCab && along == body.length * cars - 3 && across == -1) continue;
            int car = along / body.length;
            spots.add(new Spot(car, car * body.length + body.length / 2 - along, -across, along == 2 && across == 1, body.length));
        }
        return spots;
    }

    /**
     * The seat for somebody who clicked the set at a place: the driver's chair when asked for and free, else the free
     * passenger seat closest to the place; null when none is free.
     */
    static Spot pick(List<Spot> spots, java.util.function.Predicate<Spot> free, boolean chair, int car, double forward, double right) {
        if (spots.isEmpty()) return null;
        int length = spots.getFirst().length();
        double along = car * length + length / 2 - forward;
        Spot best = null;
        double distance = Double.MAX_VALUE;
        for (Spot spot : spots) {
            if (!free.test(spot)) continue;
            if (spot.driver()) {
                if (chair) return spot;
                continue;
            }
            double a = spot.along() - along, b = spot.right() - right, near = a * a + b * b;
            if (near < distance) {
                best = spot;
                distance = near;
            }
        }
        return best;
    }

    static Track.Side right(Track.Side heading) {
        return switch (heading) {
            case NORTH -> Track.Side.EAST;
            case EAST -> Track.Side.SOUTH;
            case SOUTH -> Track.Side.WEST;
            case WEST -> Track.Side.NORTH;
        };
    }

    /**
     * A set of cars one behind the other; the way through is shut at the two outer ends. The head is the end the set is
     * counted from: there the seats face it, and the driver has a desk on the left.
     */
    static List<Cell> cells(Track.Side heading, int cars) {
        return cells(heading, cars, CarBody.STANDARD);
    }

    static List<Cell> cells(Track.Side heading, int cars, CarBody body) {
        return cells(heading, cars, body, false);
    }

    /** @param doubleCab whether the far end has a driver's place too, the head one turned about */
    static List<Cell> cells(Track.Side heading, int cars, CarBody body, boolean doubleCab) {
        Track.Side right = right(heading);
        List<Cell> cells = new ArrayList<>();
        for (int step = 0; step < body.length * cars; step++) {
            int along = step % body.length;
            boolean connection = along == 0 || along == body.length - 1;
            boolean end = step == 0 || step == body.length * cars - 1;
            for (int across = -1; across <= 1; across++) {
                int x = heading.dx * step + right.dx * across, z = heading.dz * step + right.dz * across;
                Track.Side outward = across > 0 ? right : right.opposite();
                cells.add(new Cell(x, 0, z, CONCRETE, connection ? BLUE : GRAY, 0));
                cells.add(new Cell(x, 3, z, CONCRETE, connection ? BLUE : BLACK, 0));
                for (int y = 1; y <= 2; y++) {
                    if (across == 0 && !end) cells.add(new Cell(x, y, z, 0, 0, 0));
                    else if (connection) cells.add(new Cell(x, y, z, CONCRETE, BLUE,
                            across != 0 ? 0 : step == 0 ? FRONT_DOOR : REAR_DOOR));
                    else if (body.door(along)) cells.add(new Cell(x, y, z, DOOR, panel(outward), across));
                    else if (y == 1 && step <= 2) {
                        // Forward is against the heading, so the driver's left is the right of the heading.
                        if (step == 1 && across == 1) cells.add(new Cell(x, y, z, CONCRETE, BLACK, 0));
                        else cells.add(new Cell(x, y, z, SEAT, back(heading), 0));
                    } else if (y == 1 && doubleCab && body.length * cars - 1 - step <= 2) {
                        if (body.length * cars - 1 - step == 1 && across == -1) cells.add(new Cell(x, y, z, CONCRETE, BLACK, 0));
                        else cells.add(new Cell(x, y, z, SEAT, back(heading.opposite()), 0));
                    } else if (y == 1) cells.add(new Cell(x, y, z, SEAT, back(outward), 0));
                    else cells.add(new Cell(x, y, z, WINDOW, panel(outward), 0));
                }
            }
        }
        return cells;
    }
}
