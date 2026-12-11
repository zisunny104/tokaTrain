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
    /** What the land is made of: never part of a line that is read, and the bed may take its place. */
    private static final Set<Integer> NATURAL = Set.of(Block.AIR, Block.STONE, Block.GRASS, Block.DIRT, Block.PODZOL,
            Block.SAND, Block.GRAVEL, Block.BEDROCK, Block.WATER, Block.STILL_WATER, Block.LAVA,
            Block.STILL_LAVA, Block.LOG, Block.LOG2, Block.LEAVES, Block.LEAVES2, Block.TALL_GRASS, Block.SNOW_LAYER,
            Block.SNOW_BLOCK, Block.ICE, Block.CLAY_BLOCK, Block.DANDELION, Block.RED_FLOWER, Block.DOUBLE_PLANT);

    private record Session(String world, RailPlan plan, TrackSection section, Set<Track.Pos> shown) {}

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
            TrackSection section = read(player.getLevel(), start, heading);
            sessions.put(name, new Session(player.getLevel().getFolderName(), new RailPlan(start, heading),
                    section == null ? plain() : section, new LinkedHashSet<>()));
            plugin.tell(player, "build.started", start.x(), start.y(), start.z(), plugin.text("side." + heading.name()));
            plugin.tell(player, section == null ? "build.plain" : "build.section", section == null ? 0 : section.size());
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
            case "ramp", "up", "down" -> {
                // Up and down are ramps too, so that no climb is laid without its gentle ends.
                int height = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                if (action.equals("down")) height = -Math.abs(height);
                int distance = args.length > 3 && action.equals("ramp") ? Integer.parseInt(args[3]) : 0;
                int high = Math.abs(height);
                if (high < 1 || high > RailPlan.MAX) {
                    plugin.tell(player, "cmd.usage");
                    return;
                }
                int middle = distance == 0 ? RailPlan.USUAL : RailPlan.fit(high, distance);
                if (middle == 0) {
                    plugin.tell(player, "build.rampShort", RailPlan.rampLength(high, RailPlan.STEEP));
                    return;
                }
                if (!session.plan().ramp(height, middle, distance)) {
                    plugin.tell(player, "build.tooLong", RailPlan.MAX);
                    return;
                }
                if (rough(player, session)) return;
                show(player, session);
                plugin.tell(player, "build.ramp", high, Math.max(distance, RailPlan.rampLength(high, middle)), middle);
                if (middle < RailPlan.USUAL) plugin.tell(player, "build.steep");
            }
            case "left", "right" -> {
                var kind = RailPlan.Kind.valueOf(action.toUpperCase(Locale.ROOT));
                int size = args.length > 2 ? Integer.parseInt(args[2]) : RailPlan.CURVE;
                if (size < RailPlan.MIN_CURVE || size > RailPlan.MAX_CURVE) {
                    plugin.tell(player, "build.curveSize", RailPlan.MIN_CURVE, RailPlan.MAX_CURVE);
                    return;
                }
                if (!session.plan().add(kind, size)) {
                    plugin.tell(player, "build.tooLong", RailPlan.MAX);
                    return;
                }
                if (rough(player, session)) return;
                show(player, session);
                plugin.tell(player, "build.curve", size);
            }
            case "shift" -> {
                var kind = switch (args[2].toLowerCase(Locale.ROOT)) {
                    case "left" -> RailPlan.Kind.SHIFT_LEFT;
                    case "right" -> RailPlan.Kind.SHIFT_RIGHT;
                    default -> null;
                };
                int blocks = args.length > 3 ? Integer.parseInt(args[3]) : 1;
                if (kind == null || blocks < 1 || blocks > RailPlan.MAX_SHIFT) {
                    plugin.tell(player, "cmd.usage");
                    return;
                }
                if (!session.plan().add(kind, blocks)) {
                    plugin.tell(player, "build.tooLong", RailPlan.MAX);
                    return;
                }
                if (!rough(player, session)) show(player, session);
            }
            case "straight", "station" -> {
                var kind = RailPlan.Kind.valueOf(action.toUpperCase(Locale.ROOT));
                int count = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                if (!session.plan().add(kind, count)) {
                    plugin.tell(player, "build.tooLong", RailPlan.MAX);
                    return;
                }
                if (rough(player, session)) return;
                show(player, session);
                if (kind == RailPlan.Kind.STATION && count < CarLayout.LENGTH)
                    plugin.tell(player, "build.shortStation", CarLayout.LENGTH);
            }
            default -> plugin.tell(player, "cmd.usage");
        }
    }

    /** Takes back what was just added, and says so, when coupled cars would miss each other badly on it. */
    private boolean rough(Player player, Session session) {
        var strain = session.plan().strain();
        if (!strain.tooMuch()) return false;
        session.plan().back();
        plugin.tell(player, "build.rough", String.format(Locale.ROOT, "%.1f", strain.sideways()),
                String.format(Locale.ROOT, "%.1f", strain.height()));
        return true;
    }

    /** What is never part of a bed: nothing, liquids and what grows or lies loose on top. */
    private static final Set<Integer> LOOSE = Set.of(Block.AIR, Block.WATER, Block.STILL_WATER, Block.LAVA,
            Block.STILL_LAVA, Block.TALL_GRASS, Block.SNOW_LAYER, Block.DANDELION, Block.RED_FLOWER, Block.DOUBLE_PLANT);

    /** Plain stone is land; its other kinds are built with. */
    private static boolean natural(int id, int data) {
        return NATURAL.contains(id) && (id != Block.STONE || data == 0);
    }

    /** The section of the straight, level rail the builder stands on; null when there is none to read. */
    private TrackSection read(Level level, Track.Pos at, Track.Side heading) {
        int id = level.getBlockIdAt(at.x(), at.y(), at.z());
        if (!cn.nukkit.utils.Rail.isRailBlock(id)) return null;
        int shape = level.getBlockDataAt(at.x(), at.y(), at.z()) & (id == Block.RAIL ? 15 : 7);
        if (shape != (heading.dz != 0 ? 0 : 1)) return null;
        var right = CarLayout.right(heading);
        TrackSection section = TrackSection.read((across, up) -> {
            int x = at.x() + right.dx * across, y = at.y() + up, z = at.z() + right.dz * across;
            int block = level.getBlockIdAt(x, y, z);
            // The layers under the rail are read as they are, gravel and all; elsewhere land is not part of the line.
            if ((up < 0 ? LOOSE.contains(block) : natural(block, level.getBlockDataAt(x, y, z))) || cn.nukkit.utils.Rail.isRailBlock(block)) return null;
            return new int[]{block, level.getBlockDataAt(x, y, z)};
        });
        return section.size() == 0 ? null : section;
    }

    /** With nothing to read: a block under the rail. */
    private TrackSection plain() {
        return new TrackSection(List.of(new TrackSection.Part(0, -1, plugin.getConfig().getInt("build-support", Block.STONE_BRICKS), 0)));
    }

    private Check check(Level level, RailPlan plan, TrackSection section) {
        Map<Track.Pos, int[]> support = new LinkedHashMap<>(), rails = new LinkedHashMap<>();
        Set<Track.Pos> blocked = new LinkedHashSet<>(), narrow = new LinkedHashSet<>(), own = new LinkedHashSet<>();
        boolean unloaded = false;
        var line = plan.rails();
        line.forEach(rail -> own.add(rail.pos()));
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
            else if (below.getId() != Block.AIR && !below.canBeReplaced() && !below.isSolid()) blocked.add(under);
        }
        var planned = section.along(line);
        for (var space : swept(line)) {
            if (own.contains(space) || planned.containsKey(space) || level.getChunkIfLoaded(space.x() >> 4, space.z() >> 4) == null) continue;
            int block = level.getBlockIdAt(space.x(), space.y(), space.z());
            if (block != Block.AIR && !cn.nukkit.utils.Rail.isRailBlock(block)) narrow.add(space);
        }
        planned.forEach((pos, block) -> {
            if (level.getChunkIfLoaded(pos.x() >> 4, pos.z() >> 4) == null || pos.y() <= level.getMinBlockY()
                    || pos.y() >= level.getMaxBlockY()) return;
            Block there = level.getBlock(new Vector3(pos.x(), pos.y(), pos.z()));
            if (there.getId() == block[0] && there.getDamage() == block[1]) return;
            // The bed may take the place of land; anything somebody built stays as it is.
            boolean bed = natural(there.getId(), there.getDamage()) && there.getId() != Block.LOG && there.getId() != Block.LOG2
                    && line.stream().anyMatch(rail -> Math.abs(rail.pos().x() - pos.x()) <= 1
                    && Math.abs(rail.pos().z() - pos.z()) <= 1 && rail.pos().y() > pos.y());
            if (there.getId() == Block.AIR || there.canBeReplaced() || bed) support.put(pos, block);
        });
        return new Check(support, rails, blocked, narrow, unloaded);
    }

    /** Every block a moving car passes through on its way along the line, placed as the driving places it. */
    static Set<Track.Pos> swept(List<RailPlan.Rail> line) {
        Set<Track.Pos> passed = new LinkedHashSet<>();
        if (line.size() < 2) return passed;
        var path = new CarPath();
        for (var rail : line) {
            var pos = rail.pos();
            path.add(new Line.Point(pos.x() + 0.5, pos.y() + (rail.shape() >= 2 && rail.shape() <= 5 ? 0.5 : 0), pos.z() + 0.5));
        }
        double reach = CarLayout.LENGTH / 2.0 - 0.1;
        for (double middle = 0; middle <= line.size() - 1; middle += 0.5) {
            CarPath.Pose pose = path.pose(middle);
            int floor = (int) Math.floor(pose.y() + 0.25);
            for (double forward = -reach; forward <= reach; forward += 0.8)
                for (double right = -1.4; right <= 1.4; right += 0.7) {
                    double[] at = pose.local(forward, right);
                    for (int up = 1; up <= 3; up++)
                        passed.add(new Track.Pos((int) Math.floor(at[0]), floor + up, (int) Math.floor(at[1])));
                }
        }
        return passed;
    }

    private void show(Player player, Session session) {
        Level level = player.getLevel();
        hide(player, session);
        Check check = check(level, session.plan(), session.section());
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
        Check check = check(level, session.plan(), session.section());
        if (check.unloaded() || !check.blocked().isEmpty()) {
            show(player, session);
            plugin.tell(player, "build.refused");
            return;
        }
        clear(player);
        var changes = new ArrayList<Change>();
        // The support goes first, so that no rail is ever without ground.
        for (var part : List.of(check.support(), check.rails()))
            // From below, so that what falls always has something under it.
            part.entrySet().stream().sorted(java.util.Comparator.comparingInt(e -> e.getKey().y())).forEach(entry -> {
                var pos = entry.getKey();
                var block = entry.getValue();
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
