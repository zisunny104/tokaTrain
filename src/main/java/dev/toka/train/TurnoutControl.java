package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.block.BlockLever;
import cn.nukkit.blockentity.BlockEntitySign;
import cn.nukkit.command.CommandSender;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.level.Level;
import cn.nukkit.math.Vector3;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The registered switches in the world: /train switch, binding a sign and a lever, throwing by a click on either, the
 * lock while a train is there, the face of the signs and what a driver is told ahead of one. Redstone works the rail as
 * ever and is only watched.
 */
final class TurnoutControl implements Listener {
    /** How long after /train switch add a click still binds, and the least time between two throws, in ticks. */
    private static final int BINDING = 60 * 20, AGAIN = 8;

    private record State(boolean powered, int shape) {}

    /** A player about to click what belongs to a switch; what was clicked already is not wanted any more. */
    private record Binding(int number, int until, boolean sign, boolean lever) {}

    private final Main plugin;
    private final Turnouts turnouts;
    private final Map<Integer, State> seen = new HashMap<>();
    private final Map<UUID, Binding> bindings = new HashMap<>();
    private final Map<UUID, Integer> clicked = new HashMap<>();
    /** What each driver has been told of the switches still ahead, so that it is said once. */
    private Map<String, String> told = new HashMap<>();

    TurnoutControl(Main plugin, Turnouts turnouts) {
        this.plugin = plugin;
        this.turnouts = turnouts;
    }

    int count() {
        return turnouts.all().size();
    }

    void reload() {
        turnouts.load();
        seen.clear();
        bindings.clear();
    }

    private static Vector3 at(Track.Pos pos) {
        return new Vector3(pos.x(), pos.y(), pos.z());
    }

    private static Track.Pos pos(Block block) {
        return new Track.Pos(block.getFloorX(), block.getFloorY(), block.getFloorZ());
    }

    private Level level(Turnouts.Turnout t) {
        return plugin.getServer().getLevelByName(t.world());
    }

    // ---- /train switch

    void command(CommandSender sender, String[] args) {
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (args.length > 3) plugin.tell(sender, "cmd.usage");
                else if (sender instanceof Player player) add(player, args.length > 2 ? Integer.valueOf(args[2]) : null);
                else plugin.tell(sender, "cmd.playerOnly");
            }
            case "remove" -> {
                int number = Integer.parseInt(args[2]);
                var gone = turnouts.remove(number);
                if (gone == null) {
                    plugin.tell(sender, "switch.none", number);
                    return;
                }
                seen.remove(number);
                bindings.values().removeIf(b -> b.number() == number);
                draw(gone);
                plugin.tell(sender, "switch.removed", number);
            }
            case "list" -> {
                if (turnouts.all().isEmpty()) plugin.tell(sender, "switch.empty");
                for (var t : turnouts.all()) {
                    var sign = text(t);
                    State state = look(t);
                    plugin.tell(sender, "switch.line", t.number(), sign == null ? "" : sign.name(), t.world(), t.rail().x(), t.rail().y(), t.rail().z(),
                            sign == null ? plugin.text("switch.noSign") : state == null ? "-" : sign.toward(t.thrown(state.powered())),
                            t.lever() == null ? plugin.text("switch.withoutLever") : "");
                }
            }
            default -> plugin.tell(sender, "cmd.usage");
        }
    }

    private void add(Player player, Integer wanted) {
        String world = player.getLevel().getFolderName();
        Track.Pos rail = Main.railUnder(player);
        if (rail == null) {
            plugin.tell(player, "result.NO_RAIL");
            return;
        }
        var t = turnouts.at(world, rail);
        if (t != null && wanted != null && wanted != t.number()) {
            plugin.tell(player, "switch.already", t.number());
            return;
        }
        if (t == null) {
            if (player.getLevel().getBlockIdAt(rail.x(), rail.y(), rail.z()) != Block.RAIL || Track.around(Trains.rails(player.getLevel()), rail) < 3) {
                plugin.tell(player, "switch.notSwitch");
                return;
            }
            int number = wanted != null ? wanted : turnouts.next();
            if (number < 1 || number > Turnouts.MOST || turnouts.get(number) != null) {
                plugin.tell(player, "switch.badNumber", number, Turnouts.MOST);
                return;
            }
            t = new Turnouts.Turnout(number, world, rail, player.getLevel().isBlockPowered(at(rail)), null, null);
            turnouts.put(t);
        }
        bindings.put(player.getUniqueId(), new Binding(t.number(), plugin.getServer().getTick() + BINDING, true, true));
        plugin.tell(player, "switch.bindNow", t.number());
    }

    // ---- clicks

    private Binding binding(Player player) {
        Binding binding = bindings.get(player.getUniqueId());
        if (binding == null || plugin.getServer().getTick() <= binding.until()) return binding;
        bindings.remove(player.getUniqueId());
        return null;
    }

    private void bound(Player player, Turnouts.Turnout t, Binding left, String key) {
        turnouts.put(t);
        if (left.sign() || left.lever()) bindings.put(player.getUniqueId(), left);
        else bindings.remove(player.getUniqueId());
        update(t);
        plugin.tell(player, key, t.number());
    }

    /** A click on the sign of a switch. */
    void signClicked(Player player, String world, Track.Pos sign) {
        var t = turnouts.withSign(world, sign);
        Binding binding = binding(player);
        if (binding != null && binding.sign()) {
            var wanted = turnouts.get(binding.number());
            if (!wanted.world().equals(world)) plugin.tell(player, "switch.otherWorld", wanted.number());
            else if (t != null && t != wanted) plugin.tell(player, "switch.signTaken", t.number());
            else {
                State state = look(wanted);
                Track.Pos old = wanted.sign();
                // The sign it already has keeps the direction it was bound with.
                bound(player, wanted.withSign(sign, state == null || sign.equals(old) ? wanted.powered() : state.powered()),
                        new Binding(binding.number(), binding.until(), false, binding.lever()), "switch.signBound");
                // The sign it had before is on its own again.
                if (old != null && !old.equals(sign)) draw(world, old);
            }
        } else if (t == null) plugin.hint(player, "switch.unbound");
        else if (t.lever() == null) plugin.hint(player, "switch.noLever", t.number());
        else throwLever(player, level(t), t.lever());
    }

    /**
     * Any player may work the lever of a switch, also where the land is protected, so the click is taken here before the
     * protection sees it and the lever moved by hand; the rail and the trains then know at once.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onLever(PlayerInteractEvent event) {
        if (event.getAction() != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK || !(event.getBlock() instanceof BlockLever)) return;
        Player player = event.getPlayer();
        // Sneaking with something in the hand builds against it.
        if (player.isSpectator() || player.sneakToBlockInteract() && !player.getInventory().getItemInHand().isNull()) return;
        Track.Pos lever = pos(event.getBlock());
        String world = player.getLevel().getFolderName();
        Binding binding = binding(player);
        if (binding != null && binding.lever()) {
            event.setCancelled();
            var t = turnouts.get(binding.number());
            if (!t.world().equals(world)) plugin.tell(player, "switch.otherWorld", t.number());
            else bound(player, t.withLever(lever), new Binding(binding.number(), binding.until(), binding.sign(), false), "switch.leverBound");
            return;
        }
        if (turnouts.withLever(world, lever).isEmpty()) return;
        event.setCancelled();
        throwLever(player, player.getLevel(), lever);
    }

    private void throwLever(Player player, Level level, Track.Pos place) {
        int now = plugin.getServer().getTick();
        Integer last = clicked.put(player.getUniqueId(), now);
        if (last != null && now - last < AGAIN || level == null) return;
        var moved = turnouts.withLever(level.getFolderName(), place);
        for (var t : moved) {
            var why = plugin.trains().lock(t.world(), t.rail()).or(plugin.sets().lock(t.world(), t.rail()));
            if (why == TurnoutLock.Why.FREE) continue;
            plugin.hint(player, "switch." + why.name(), t.number());
            return;
        }
        if (!level.loadChunk(place.x() >> 4, place.z() >> 4, false) || !(level.getBlock(at(place)) instanceof BlockLever lever)) {
            plugin.hint(player, "switch.noLever", moved.get(0).number());
            return;
        }
        lever.onActivate(player.getInventory().getItemInHand(), player);
        moved.forEach(this::update);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        bindings.remove(event.getPlayer().getUniqueId());
        clicked.remove(event.getPlayer().getUniqueId());
    }

    // ---- watching

    /** How the switch is set now, or null while the ground around it is not loaded. */
    private State look(Turnouts.Turnout t) {
        Level level = level(t);
        if (level == null) return null;
        // Power can come through a block next to the rail.
        for (int dx = -2; dx <= 2; dx += 4)
            for (int dz = -2; dz <= 2; dz += 4)
                if (level.getChunkIfLoaded(t.rail().x() + dx >> 4, t.rail().z() + dz >> 4) == null) return null;
        return new State(level.isBlockPowered(at(t.rail())), Trains.rails(level).shape(t.rail().x(), t.rail().y(), t.rail().z()));
    }

    /** Takes in how the switch is set: trains further off read the line anew, and its sign shows it. */
    private void update(Turnouts.Turnout t) {
        State now = look(t);
        if (now == null) return;
        State before = seen.put(t.number(), now);
        // No rail there is a parked set standing in for it, or one taken away: nothing to turn onto.
        if (before != null && now.shape() >= 0 && now.shape() != before.shape()) {
            plugin.trains().switched(t.world(), t.rail());
            plugin.sets().switched(t.world(), t.rail());
        }
        draw(t);
    }

    void tick() {
        turnouts.all().forEach(this::update);
        tellDrivers();
    }

    private SwitchSign text(Turnouts.Turnout t) {
        var sign = t.sign() == null ? null : SwitchSign.parse(plugin.signs().facility(t.world(), t.sign()));
        return sign == null ? null : sign.shown(plugin::place, plugin::toward);
    }

    /** The four lines of a switch sign as the switch is set now. */
    String[] face(SwitchSign sign, String world, Track.Pos place) {
        var t = turnouts.withSign(world, place);
        State state = t == null ? null : look(t);
        if (state == null && t != null) state = seen.get(t.number());
        return sign.shown(plugin::place, plugin::toward)
                .face(t == null ? null : t.number(), state != null && t.thrown(state.powered()), plugin::text);
    }

    private void draw(Turnouts.Turnout t) {
        if (t.sign() != null) draw(t.world(), t.sign());
    }

    private void draw(String world, Track.Pos place) {
        Level level = plugin.getServer().getLevelByName(world);
        if (level == null || !(level.getBlockEntityIfLoaded(at(place)) instanceof BlockEntitySign entity)) return;
        var sign = SwitchSign.parse(plugin.signs().facility(world, place));
        if (sign == null) return;
        String[] lines = face(sign, world, place);
        if (Arrays.equals(lines, entity.getText())) return;
        entity.setText(lines);
        entity.spawnToAll();
    }

    /** Tells whoever drives toward a switch where it leads, once unless it is thrown meanwhile. */
    private void tellDrivers() {
        var now = new HashMap<String, String>();
        for (StandingCar set : plugin.sets().all()) {
            Player driver = set.runningDriver();
            if (driver == null) continue;
            var ahead = turnouts.all().stream().filter(t -> set.approaches(t.world(), t.rail()))
                    .sorted(Comparator.comparingDouble(t -> set.distanceTo(t.world(), t.rail()))).toList();
            var fresh = new java.util.ArrayList<String>();
            for (var t : ahead) {
                String key = driver.getName() + "#" + t.number(), text = describe(t);
                now.put(key, text);
                if (!text.equals(told.get(key))) fresh.add(text);
            }
            if (!fresh.isEmpty()) plugin.hint(driver, "switch.ahead", String.join(plugin.text("switch.aheadJoin"), fresh));
        }
        told = now;
    }

    private String describe(Turnouts.Turnout t) {
        var sign = text(t);
        State state = look(t);
        if (sign == null || state == null) return "#" + t.number();
        String toward = sign.toward(t.thrown(state.powered()));
        // The sign may say it already.
        return plugin.text("switch.aheadOne", t.number(), toward.startsWith("往") ? toward.substring(1) : toward.startsWith("to ") ? toward.substring(3) : toward);
    }
}
