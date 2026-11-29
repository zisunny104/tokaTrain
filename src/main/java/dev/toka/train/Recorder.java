package dev.toka.train;

import cn.nukkit.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Records a route as an administrator walks it. On rails only rail blocks are kept and gaps between two samples are
 * filled along the rails, so the way taken at a switch is the way walked and does not depend on how it is set later.
 */
final class Recorder {
    private static final int LIMIT = 5000, GAP = 32;

    static final class Take {
        final String name, world;
        final boolean rails;
        final List<Track.Pos> points = new ArrayList<>();
        final Map<Integer, Integer> stops = new TreeMap<>();

        Take(String name, String world, boolean rails) {
            this.name = name;
            this.world = world;
            this.rails = rails;
        }
    }

    private final Main plugin;
    private final Map<UUID, Take> takes = new HashMap<>();

    Recorder(Main plugin) {
        this.plugin = plugin;
    }

    Take get(Player player) {
        return takes.get(player.getUniqueId());
    }

    void start(Player player, String name, boolean rails) {
        takes.put(player.getUniqueId(), new Take(name, player.getLevel().getFolderName(), rails));
        sample(player, takes.get(player.getUniqueId()));
    }

    Take end(Player player) {
        return takes.remove(player.getUniqueId());
    }

    void tick() {
        if (takes.isEmpty()) return;
        takes.keySet().removeIf(id -> plugin.getServer().getPlayer(id).map(player -> !player.isOnline()).orElse(true));
        takes.forEach((id, take) -> plugin.getServer().getPlayer(id).ifPresent(player -> sample(player, take)));
    }

    private void sample(Player player, Take take) {
        if (!player.getLevel().getFolderName().equals(take.world) || take.points.size() >= LIMIT) return;
        var feet = new Track.Pos(player.getFloorX(), (int) Math.floor(player.y + 0.01), player.getFloorZ());
        Track.Pos last = take.points.isEmpty() ? null : take.points.get(take.points.size() - 1);
        if (!take.rails) {
            if (last == null || last.distanceSquared(feet) >= 1) take.points.add(feet);
            return;
        }
        var rails = Trains.rails(player.getLevel());
        if (rails.shape(feet.x(), feet.y(), feet.z()) < 0) {
            feet = new Track.Pos(feet.x(), feet.y() - 1, feet.z());
            if (rails.shape(feet.x(), feet.y(), feet.z()) < 0) return;
        }
        if (last == null) {
            take.points.add(feet);
        } else if (!last.equals(feet)) {
            // Walking back over what was recorded takes it off again.
            int seen = take.points.lastIndexOf(feet);
            if (seen >= 0 && seen >= take.points.size() - 8 && take.stops.keySet().stream().allMatch(i -> i <= seen))
                take.points.subList(seen + 1, take.points.size()).clear();
            else take.points.addAll(Track.way(rails, last, feet, GAP));
        }
    }
}
