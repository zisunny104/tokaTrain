package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.blockentity.BlockEntitySign;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.SignChangeEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.utils.TextFormat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The call signs. Line 1 [train] or [礦車], line 2 the number of cars, line 3 the side the train comes from (empty puts
 * it there at once), line 4 optionally a recorded route to run instead.
 */
final class Signs implements Listener {
    static final String HEADER = "§1[礦車]";
    private static final String BOUND = "tokaTrainAt";

    private final Main plugin;
    private final Map<UUID, Track.Pos> binding = new HashMap<>();
    private final Map<UUID, Long> used = new HashMap<>();

    Signs(Main plugin) {
        this.plugin = plugin;
    }

    static boolean header(String line) {
        String text = line == null ? "" : TextFormat.clean(line).strip();
        return text.equalsIgnoreCase("[train]") || text.equals("[礦車]");
    }

    static Track.Side side(String text) {
        return switch (text == null ? "" : text.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "北", "n", "north" -> Track.Side.NORTH;
            case "南", "s", "south" -> Track.Side.SOUTH;
            case "西", "w", "west" -> Track.Side.WEST;
            case "東", "e", "east" -> Track.Side.EAST;
            default -> null;
        };
    }

    static int cars(String text) {
        String digits = text == null ? "" : text.replaceAll("\\D", "");
        return digits.isEmpty() || digits.length() > 3 ? 1 : Math.max(1, Integer.parseInt(digits));
    }

    /** The next sign the player touches calls its train to this rail. */
    void bind(Player player, Track.Pos rail) {
        binding.put(player.getUniqueId(), rail);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWrite(SignChangeEvent event) {
        if (!header(event.getLine(0))) return;
        Player player = event.getPlayer();
        if (!player.hasPermission("tokatrain.sign")) {
            event.setCancelled();
            plugin.tell(player, "sign.noPermission");
            return;
        }
        event.setLine(0, HEADER);
        plugin.tell(player, "sign.made", cars(event.getLine(1)));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTouch(PlayerInteractEvent event) {
        if (event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getBlock();
        if (block.getLevel() == null || !(block.getLevel().getBlockEntityIfLoaded(block) instanceof BlockEntitySign sign)) return;
        String[] lines = sign.getText();
        if (!header(lines[0])) return;
        event.setCancelled();
        Player player = event.getPlayer();
        Track.Pos bound = binding.remove(player.getUniqueId());
        if (bound != null && player.hasPermission("tokatrain.sign")) {
            sign.namedTag.putString(BOUND, bound.x() + "," + bound.y() + "," + bound.z());
            sign.setDirty();
            plugin.tell(player, "sign.bound", bound.x(), bound.y(), bound.z());
            return;
        }
        if (!player.hasPermission("tokatrain.use")) {
            plugin.tell(player, "sign.noPermission");
            return;
        }
        long now = System.currentTimeMillis();
        Long last = used.put(player.getUniqueId(), now);
        if (last != null && now - last < 3000) return;
        String route = TextFormat.clean(lines[3]).strip();
        Trains.Result result;
        if (!route.isEmpty()) {
            result = plugin.trains().run(route, cars(lines[1]));
        } else {
            Track.Pos stop = rail(sign);
            if (stop == null) result = Trains.Result.NO_RAIL;
            else result = plugin.trains().call(block.getLevel(), stop, side(TextFormat.clean(lines[2])), facing(player), cars(lines[1]));
        }
        plugin.tell(player, "result." + result.name());
    }

    /** The bound rail of the sign, else the nearest rail around it. */
    private Track.Pos rail(BlockEntitySign sign) {
        String bound = sign.namedTag.getString(BOUND);
        if (!bound.isEmpty()) {
            String[] part = bound.split(",");
            return new Track.Pos(Integer.parseInt(part[0]), Integer.parseInt(part[1]), Integer.parseInt(part[2]));
        }
        int radius = Math.max(1, Math.min(8, plugin.getConfig().getInt("sign-search-radius", 4)));
        var rails = Trains.rails(sign.getLevel());
        var at = new Track.Pos(sign.getFloorX(), sign.getFloorY(), sign.getFloorZ());
        Track.Pos best = null;
        for (int x = -radius; x <= radius; x++)
            for (int y = -3; y <= 2; y++)
                for (int z = -radius; z <= radius; z++) {
                    var pos = new Track.Pos(at.x() + x, at.y() + y, at.z() + z);
                    if ((best == null || pos.distanceSquared(at) < best.distanceSquared(at)) && rails.shape(pos.x(), pos.y(), pos.z()) >= 0) best = pos;
                }
        return best;
    }

    private static Track.Side facing(Player player) {
        double yaw = (player.getYaw() % 360 + 360) % 360;
        if (yaw >= 45 && yaw < 135) return Track.Side.WEST;
        if (yaw >= 135 && yaw < 225) return Track.Side.NORTH;
        if (yaw >= 225 && yaw < 315) return Track.Side.EAST;
        return Track.Side.SOUTH;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        binding.remove(event.getPlayer().getUniqueId());
        used.remove(event.getPlayer().getUniqueId());
    }
}
