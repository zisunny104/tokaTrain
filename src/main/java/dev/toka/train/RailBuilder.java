package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.level.Level;
import cn.nukkit.math.Vector3;
import com.google.gson.JsonParser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * /train build: lays a piece of line step by step. Until confirmed only the builder sees it: the rails and their support,
 * and red glass where something stands in the way. Nothing is ever dug away.
 */
final class RailBuilder implements Listener {
    private static final int UNDOS = 5, SHOWN_RED = 200;

    private record Session(String world, RailPlan plan, Set<Track.Pos> shown) {}

    private record Change(Track.Pos pos, int oldId, int oldData, int newId, int newData) {}

    private record Done(String world, List<Change> changes) {}

    /** What laying the plan would take (id and data by place) and what stands in its way. */
    private record Check(Map<Track.Pos, int[]> support, Map<Track.Pos, int[]> rails, Set<Track.Pos> blocked,
                         Set<Track.Pos> narrow, boolean unloaded) {}

    private final Main plugin;
    private final Map<String, Session> sessions = new HashMap<>();
    private final Map<String, Deque<Done>> done = new HashMap<>();

    RailBuilder(Main plugin) {
        this.plugin = plugin;
    }

    void command(Player player, String[] args) {
        String action = args[1].toLowerCase(Locale.ROOT);
        String name = player.getName();
        if (action.equals("start")) {
            clear(player);
            var start = new Track.Pos(player.getFloorX(), player.getFloorY(), player.getFloorZ());
            var heading = Signs.facing(player.getYaw());
            sessions.put(name, new Session(player.getLevel().getFolderName(), new RailPlan(start, heading), new LinkedHashSet<>()));
            plugin.tell(player, "build.started", start.x(), start.y(), start.z(), plugin.text("side." + heading.name()));
            return;
        }
        if (action.equals("undo")) {
            undo(player);
            return;
        }
        Session session = sessions.get(name);
        if (session == null) {
            plugin.tell(player, "build.none");
            return;
        }
        if (action.equals("cancel")) {
            clear(player);
            plugin.tell(player, "build.cancelled");
            return;
        }
        if (!session.world().equals(player.getLevel().getFolderName())) {
            plugin.tell(player, "build.otherWorld", session.world());
            return;
        }
        switch (action) {
            case "confirm" -> confirm(player, session);
            case "back" -> {
                if (!session.plan().back()) plugin.tell(player, "build.empty");
                else show(player, session);
            }
            case "straight", "left", "right", "up", "down", "station" -> {
                var kind = RailPlan.Kind.valueOf(action.toUpperCase(Locale.ROOT));
                int count = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                if (!session.plan().add(kind, count)) {
                    plugin.tell(player, "build.tooLong", RailPlan.MAX);
                    return;
                }
                show(player, session);
                if (kind == RailPlan.Kind.STATION && count < CarLayout.LENGTH)
                    plugin.tell(player, "build.shortStation", CarLayout.LENGTH);
            }
            default -> plugin.tell(player, "cmd.usage");
        }
    }

    private Check check(Level level, RailPlan plan) {
        Map<Track.Pos, int[]> support = new LinkedHashMap<>(), rails = new LinkedHashMap<>();
        Set<Track.Pos> blocked = new LinkedHashSet<>(), narrow = new LinkedHashSet<>(), own = new LinkedHashSet<>();
        boolean unloaded = false;
        var line = plan.rails();
        line.forEach(rail -> own.add(rail.pos()));
        int ground = plugin.getConfig().getInt("build-support", Block.STONE_BRICKS);
        var seen = new LinkedHashSet<Track.Pos>();
        for (var rail : line) {
            var pos = rail.pos();
            if (level.getChunkIfLoaded(pos.x() >> 4, pos.z() >> 4) == null || pos.y() <= level.getMinBlockY()
                    || pos.y() >= level.getMaxBlockY() - 4) {
                unloaded = true;
                continue;
            }
            int id = rail.powered() ? Block.POWERED_RAIL : Block.RAIL;
            Block there = level.getBlock(new Vector3(pos.x(), pos.y(), pos.z()));
            // The line crossing itself cannot be laid.
            if (!seen.add(pos)) blocked.add(pos);
            else if (there.getId() != id || there.getDamage() != rail.shape()) {
                if (there.getId() != Block.AIR && !there.canBeReplaced()) blocked.add(pos);
                else rails.put(pos, new int[]{id, rail.shape()});
            }
            var under = new Track.Pos(pos.x(), pos.y() - 1, pos.z());
            Block below = level.getBlock(new Vector3(under.x(), under.y(), under.z()));
            if (own.contains(under)) blocked.add(under);
            else if (below.getId() == Block.AIR || below.canBeReplaced()) support.put(under, new int[]{ground, 0});
            else if (!below.isSolid()) blocked.add(under);
            // A car is three wide and three high above the layer of the rail.
            var across = CarLayout.right(rail.heading());
            int along = rail.shape() > 5 ? 1 : 0;
            int top = rail.shape() >= 2 && rail.shape() <= 5 ? 4 : 3;
            for (int a = -1; a <= 1; a++)
                for (int b = -along; b <= along; b++)
                    for (int up = 1; up <= top; up++) {
                        var space = new Track.Pos(pos.x() + across.dx * a + rail.heading().dx * b, pos.y() + up,
                                pos.z() + across.dz * a + rail.heading().dz * b);
                        int block = level.getBlockIdAt(space.x(), space.y(), space.z());
                        if (block != Block.AIR && !own.contains(space) && !cn.nukkit.utils.Rail.isRailBlock(block)) narrow.add(space);
                    }
        }
        return new Check(support, rails, blocked, narrow, unloaded);
    }

    private void show(Player player, Session session) {
        Level level = player.getLevel();
        hide(player, session);
        Check check = check(level, session.plan());
        var ghosts = new ArrayList<Block>();
        check.support().forEach((pos, block) -> ghosts.add(ghost(level, pos, block[0], block[1])));
        check.rails().forEach((pos, block) -> ghosts.add(ghost(level, pos, block[0], block[1])));
        var red = new LinkedHashSet<>(check.blocked());
        red.addAll(check.narrow());
        red.stream().limit(SHOWN_RED).forEach(pos -> ghosts.add(ghost(level, pos, Block.STAINED_GLASS, 14)));
        ghosts.forEach(block -> session.shown().add(new Track.Pos(block.getFloorX(), block.getFloorY(), block.getFloorZ())));
        if (!ghosts.isEmpty()) level.sendBlocks(new Player[]{player}, ghosts.toArray(new Block[0]));
        report(player, level, session, check);
    }

    /** A block that is only sent, never set. */
    private static Block ghost(Level level, Track.Pos pos, int id, int data) {
        Block block = Block.get(id, data);
        block.x = pos.x();
        block.y = pos.y();
        block.z = pos.z();
        block.level = level;
        return block;
    }

    private void report(Player player, Level level, Session session, Check check) {
        var line = session.plan().rails();
        if (line.isEmpty()) {
            plugin.tell(player, "build.empty");
            return;
        }
        var last = line.get(line.size() - 1);
        plugin.tell(player, "build.status", line.size(), last.pos().x(), last.pos().y(), last.pos().z(),
                plugin.text("side." + last.heading().name()));
        if (check.unloaded()) plugin.tell(player, "build.unloaded");
        if (!check.blocked().isEmpty()) plugin.tell(player, "build.blocked", check.blocked().size());
        if (!check.narrow().isEmpty()) plugin.tell(player, "build.narrow", check.narrow().size());
        var claims = claims(level.getFolderName(), line);
        if (!claims.isEmpty()) plugin.tell(player, "build.claims", String.join("、", claims));
    }

    /** The names of the claims the line runs through; nothing without a tokaLand that tells them. */
    private Set<String> claims(String world, List<RailPlan.Rail> line) {
        var names = new LinkedHashSet<String>();
        var land = plugin.getServer().getPluginManager().getPlugin("tokaLand");
        if (land == null || !land.isEnabled()) return names;
        try {
            // API: tokaLand's claim outlines as JSON
            String json = (String) land.getClass().getMethod("mapLayerJson").invoke(null);
            for (var element : JsonParser.parseString(json).getAsJsonArray()) {
                var claim = element.getAsJsonObject();
                if (!claim.get("world").getAsString().equals(world)) continue;
                for (var part : claim.getAsJsonArray("boxes")) {
                    var box = part.getAsJsonArray();
                    if (line.stream().anyMatch(rail -> rail.pos().x() >= box.get(0).getAsInt() && rail.pos().x() <= box.get(2).getAsInt()
                            && rail.pos().z() >= box.get(1).getAsInt() && rail.pos().z() <= box.get(3).getAsInt()))
                        names.add(claim.get("name").getAsString());
                }
            }
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            plugin.getLogger().debug("tokaLand claims not read: " + unavailable);
        }
        return names;
    }

    private void confirm(Player player, Session session) {
        Level level = player.getLevel();
        Check check = check(level, session.plan());
        if (check.unloaded() || !check.blocked().isEmpty()) {
            show(player, session);
            plugin.tell(player, "build.refused");
            return;
        }
        clear(player);
        var changes = new ArrayList<Change>();
        // The support goes first, so that no rail is ever without ground.
        for (var part : List.of(check.support(), check.rails()))
            part.forEach((pos, block) -> {
                changes.add(new Change(pos, level.getBlockIdAt(pos.x(), pos.y(), pos.z()),
                        level.getBlockDataAt(pos.x(), pos.y(), pos.z()), block[0], block[1]));
                level.setBlock(new Vector3(pos.x(), pos.y(), pos.z()), Block.get(block[0], block[1]), true, false);
            });
        if (changes.isEmpty()) {
            plugin.tell(player, "build.empty");
            return;
        }
        var history = done.computeIfAbsent(player.getName(), key -> new ArrayDeque<>());
        history.push(new Done(level.getFolderName(), changes));
        while (history.size() > UNDOS) history.removeLast();
        plugin.getLogger().info("rail build by " + player.getName() + " in " + level.getFolderName() + ": " + changes.size()
                + " blocks from " + changes.get(0).pos());
        plugin.tell(player, "build.built", check.rails().size(), check.support().size());
    }

    private void undo(Player player) {
        var history = done.get(player.getName());
        if (history == null || history.isEmpty()) {
            plugin.tell(player, "build.noUndo");
            return;
        }
        Done last = history.peek();
        Level level = plugin.getServer().getLevelByName(last.world());
        if (level == null || last.changes().stream().anyMatch(c -> level.getChunkIfLoaded(c.pos().x() >> 4, c.pos().z() >> 4) == null)) {
            plugin.tell(player, "build.unloaded");
            return;
        }
        history.pop();
        int kept = 0;
        for (int i = last.changes().size() - 1; i >= 0; i--) {
            Change change = last.changes().get(i);
            var pos = change.pos();
            // What somebody changed since is left alone.
            if (level.getBlockIdAt(pos.x(), pos.y(), pos.z()) != change.newId()
                    || level.getBlockDataAt(pos.x(), pos.y(), pos.z()) != change.newData()) {
                kept++;
                continue;
            }
            level.setBlock(new Vector3(pos.x(), pos.y(), pos.z()), Block.get(change.oldId(), change.oldData()), true, false);
        }
        plugin.tell(player, "build.undone", last.changes().size() - kept, kept);
    }

    /** Shows the real blocks again where the builder was shown others. */
    private void hide(Player player, Session session) {
        Level level = player.getLevel();
        if (!session.shown().isEmpty() && session.world().equals(level.getFolderName()))
            level.sendBlocks(new Player[]{player},
                    session.shown().stream().map(p -> new Vector3(p.x(), p.y(), p.z())).toArray(Vector3[]::new));
        session.shown().clear();
    }

    private void clear(Player player) {
        Session session = sessions.remove(player.getName());
        if (session != null) hide(player, session);
    }

    void clearAll() {
        plugin.getServer().getOnlinePlayers().values().forEach(this::clear);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getName());
    }
}
