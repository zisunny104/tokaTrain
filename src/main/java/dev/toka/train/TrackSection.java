package dev.toka.train;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a line is made of, seen across it: the bed under and beside the rail and what hangs above. Read off a piece of
 * line that stands, and repeated along a planned one. Pure.
 */
final class TrackSection {
    /** How far across, down and up from the rail a section is read. */
    static final int WIDTH = 1, DOWN = 2, UP = 7;

    /** @param across to the right of the way of the line; @param up from the layer of the rail */
    record Part(int across, int up, int id, int data) {}

    /** The block at a place counted from the rail, or null where there is none that belongs to the line. */
    interface Blocks {
        int[] at(int across, int up);
    }

    private final List<Part> parts;

    TrackSection(List<Part> parts) {
        this.parts = List.copyOf(parts);
    }

    static TrackSection read(Blocks blocks) {
        var parts = new ArrayList<Part>();
        for (int up = -DOWN; up <= UP; up++)
            for (int across = -WIDTH; across <= WIDTH; across++) {
                if (across == 0 && up == 0) continue;
                int[] block = blocks.at(across, up);
                if (block != null) parts.add(new Part(across, up, block[0], block[1]));
            }
        return new TrackSection(parts);
    }

    int size() {
        return parts.size();
    }

    /** From two above the rail up is what hangs over the line. */
    private static boolean overhead(Part part) {
        return part.up() >= 2;
    }

    /**
     * Every block that goes with the rails of a plan, by place, as id and data. The middle of the line wins over what is
     * beside it; a curve is filled all round; a slope gets the lowest layer once more underneath, and what hangs above
     * follows the highest of the rail and its neighbours, so it is never lower over a car than on the flat.
     */
    Map<Track.Pos, int[]> along(List<RailPlan.Rail> line) {
        var rails = new java.util.HashSet<Track.Pos>();
        line.forEach(rail -> rails.add(rail.pos()));
        Map<Track.Pos, int[]> middle = new LinkedHashMap<>(), beside = new LinkedHashMap<>();
        int lowest = parts.stream().mapToInt(Part::up).min().orElse(0);
        for (int i = 0; i < line.size(); i++) {
            var rail = line.get(i);
            var pos = rail.pos();
            int high = pos.y();
            if (i > 0) high = Math.max(high, line.get(i - 1).pos().y());
            if (i + 1 < line.size()) high = Math.max(high, line.get(i + 1).pos().y());
            boolean slope = rail.shape() >= 2 && rail.shape() <= 5, curve = rail.shape() > 5;
            var right = CarLayout.right(rail.heading());
            for (var part : parts) {
                int y = (overhead(part) ? high : pos.y()) + part.up();
                var block = new int[]{part.id(), part.data()};
                if (part.across() == 0) {
                    middle.putIfAbsent(new Track.Pos(pos.x(), y, pos.z()), block);
                    if (slope && part.up() == lowest && lowest < 0) middle.putIfAbsent(new Track.Pos(pos.x(), y - 1, pos.z()), block);
                    continue;
                }
                var places = new ArrayList<Track.Pos>();
                if (curve) {
                    // Round a curve what is beside goes all round, except what hangs above.
                    if (!overhead(part))
                        for (int dx = -1; dx <= 1; dx++)
                            for (int dz = -1; dz <= 1; dz++)
                                if (dx != 0 || dz != 0) places.add(new Track.Pos(pos.x() + dx, y, pos.z() + dz));
                } else places.add(new Track.Pos(pos.x() + right.dx * part.across(), y, pos.z() + right.dz * part.across()));
                for (var place : places) {
                    beside.putIfAbsent(place, block);
                    if (slope && part.up() == lowest && lowest < 0)
                        beside.putIfAbsent(new Track.Pos(place.x(), place.y() - 1, place.z()), block);
                }
            }
        }
        beside.putAll(middle);
        beside.keySet().removeAll(rails);
        return beside;
    }
}
