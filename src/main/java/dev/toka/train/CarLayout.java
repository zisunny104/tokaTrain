package dev.toka.train;

import java.util.ArrayList;
import java.util.List;

/**
 * The blocks of one standing car: a body of 11 between a connection of 1 at each end, 3 wide, the floor in the layer of
 * the rail, so one walks one block above it, and three more blocks above the floor, the roof included. Pure: positions are
 * counted from the rail the car starts on.
 */
final class CarLayout {
    static final int BODY = 11, LENGTH = BODY + 2;
    private static final int CONCRETE = 236, SEAT = 164, DOOR = 400, WINDOW = 167;
    private static final int ORANGE = 1, GRAY = 7, BLUE = 11, BLACK = 15;
    private static final int OPEN = 8;

    /** @param side -1 for a block of the left doors, 1 of the right doors, 0 otherwise; id 0 is room that has to stay free */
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

    /** Position in the body (1 to 11) of the two doors, each two wide. */
    private static boolean door(int along) {
        return along == 3 || along == 4 || along == 8 || along == 9;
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
        Track.Side right = right(heading);
        List<Cell> cells = new ArrayList<>();
        for (int step = 0; step < LENGTH * cars; step++) {
            int along = step % LENGTH;
            boolean connection = along == 0 || along == LENGTH - 1;
            boolean end = step == 0 || step == LENGTH * cars - 1;
            for (int across = -1; across <= 1; across++) {
                int x = heading.dx * step + right.dx * across, z = heading.dz * step + right.dz * across;
                Track.Side outward = across > 0 ? right : right.opposite();
                cells.add(new Cell(x, 0, z, CONCRETE, connection ? BLUE : GRAY, 0));
                cells.add(new Cell(x, 3, z, CONCRETE, connection ? BLUE : BLACK, 0));
                for (int y = 1; y <= 2; y++) {
                    if (across == 0 && !end) cells.add(new Cell(x, y, z, 0, 0, 0));
                    else if (connection) cells.add(new Cell(x, y, z, CONCRETE, BLUE, 0));
                    else if (door(along)) cells.add(new Cell(x, y, z, DOOR, panel(outward), across));
                    else if (y == 1 && step <= 2) {
                        // Forward is against the heading, so the driver's left is the right of the heading.
                        if (step == 1 && across == 1) cells.add(new Cell(x, y, z, CONCRETE, BLACK, 0));
                        else cells.add(new Cell(x, y, z, SEAT, back(heading), 0));
                    } else if (y == 1) cells.add(new Cell(x, y, z, SEAT, back(outward), 0));
                    else cells.add(new Cell(x, y, z, WINDOW, panel(outward), 0));
                }
            }
        }
        return cells;
    }
}
