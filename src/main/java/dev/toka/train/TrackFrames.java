package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.level.Level;
import cn.nukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;

/**
 * Frames round the points and the line being planned, drawn through BoundingBoxAPI when that plugin is there; without it
 * nothing is drawn and nothing fails. The plugin is reached by reflection, so tokaTrain does not depend on it.
 */
final class TrackFrames {
    /** The most boxes BoundingBoxAPI shows one player unless set otherwise. */
    private static final int BOXES = 4;
    /** Boxes stay while the plan does, but not for ever. */
    private static final int SECONDS = 600;
    private static final String TAG = "tokatrain-";

    private TrackFrames() {}

    /** The boxes of a line: it is cut into as many runs as there are boxes, each from its lowest rail to a car's height. */
    static List<int[]> boxes(List<Track.Pos> line) {
        List<int[]> boxes = new ArrayList<>();
        int runs = Math.min(BOXES, line.size());
        for (int run = 0; run < runs; run++) {
            int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (var pos : line.subList(line.size() * run / runs, line.size() * (run + 1) / runs)) {
                int[] at = {pos.x(), pos.y(), pos.z()};
                for (int i = 0; i < 3; i++) {
                    box[i] = Math.min(box[i], at[i]);
                    box[i + 3] = Math.max(box[i + 3], at[i]);
                }
            }
            box[4] += 3;
            boxes.add(box);
        }
        return boxes;
    }

    static void show(Plugin from, Player player, Level level, List<int[]> boxes) {
        clear(from, player);
        Plugin api = api(from);
        if (api == null) return;
        try {
            var show = api.getClass().getMethod("showBox", Player.class, Level.class, int.class, int.class, int.class,
                    int.class, int.class, int.class, String.class, int.class);
            for (int i = 0; i < boxes.size(); i++) {
                int[] box = boxes.get(i);
                show.invoke(api, player, level, box[0], box[1], box[2], box[3], box[4], box[5], TAG + i, SECONDS);
            }
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            from.getLogger().debug("BoundingBoxAPI cannot be used: " + unavailable);
        }
    }

    static void clear(Plugin from, Player player) {
        Plugin api = api(from);
        if (api == null) return;
        try {
            var clear = api.getClass().getMethod("clearBox", Player.class, String.class);
            for (int i = 0; i < BOXES; i++) clear.invoke(api, player, TAG + i);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            from.getLogger().debug("BoundingBoxAPI cannot be used: " + unavailable);
        }
    }

    private static Plugin api(Plugin from) {
        Plugin plugin = from.getServer().getPluginManager().getPlugin("BoundingBoxAPI");
        return plugin != null && plugin.isEnabled() ? plugin : null;
    }
}
