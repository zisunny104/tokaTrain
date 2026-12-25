package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.level.LevelLoadEvent;
import cn.nukkit.event.plugin.PluginEnableEvent;
import cn.nukkit.level.Level;
import cn.nukkit.level.Location;
import cn.nukkit.plugin.Plugin;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * The connection to tokaNPC, reached by reflection; without tokaNPC nothing happens. It offers the train actions to the
 * roles and places the conductors of {@link NpcSettings}. tokaNPC forgets both when either plugin stops.
 */
final class NpcLink implements Listener {
    private static final String NPC = "tokaNPC";
    private final Main plugin;
    private final NpcSettings settings;
    private final Wallet wallet;
    private final TicketStore tickets;
    private final TicketOffice office;
    private final TicketWindows windows;
    private final Cooldown runs = new Cooldown(System::currentTimeMillis);
    /** The last failure to show a driver NPC, so that it is logged once. */
    private String driverFailure = "";
    /** The API of tokaNPC once it has been reached, else null. */
    private Class<?> api;

    NpcLink(Main plugin, NpcSettings settings, Wallet wallet, TicketStore tickets, TicketOffice office, TicketWindows windows) {
        this.plugin = plugin;
        this.settings = settings;
        this.wallet = wallet;
        this.tickets = tickets;
        this.office = office;
        this.windows = windows;
    }

    NpcSettings settings() {
        return settings;
    }

    @EventHandler public void onPluginEnable(PluginEnableEvent event) {
        if (event.getPlugin().getName().equals("tokaEconomy")) plugin.getServer().getScheduler().scheduleTask(plugin, office::recover);
        if (event.getPlugin().getName().equals(NPC)) plugin.getServer().getScheduler().scheduleTask(plugin, this::start);
    }

    /** A conductor in a world that was not there yet. */
    @EventHandler public void onLevelLoad(LevelLoadEvent event) {
        String world = event.getLevel().getFolderName();
        plugin.getServer().getScheduler().scheduleTask(plugin, () -> settings.conductors().forEach((key, one) -> {
            if (one.world().equals(world)) place(key);
        }));
    }

    /** Registers the actions and places the conductors, if tokaNPC runs. */
    void start() {
        Plugin npc = plugin.getServer().getPluginManager().getPlugin(NPC);
        if (npc == null || !npc.isEnabled()) return;
        try {
            api = Class.forName("dev.toka.npc.Main", true, npc.getClass().getClassLoader());
            register();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            warn(failure);
            api = null;
            return;
        }
        placeAll();
    }

    /** Shows every conductor again, after a change of the settings or the language. */
    void placeAll() {
        settings.conductors().keySet().forEach(this::place);
    }

    /** Shows one conductor as it is set now. False when it cannot be shown, which the log explains. */
    boolean place(String key) {
        NpcSettings.Conductor one = settings.conductors().get(key);
        if (!available() || one == null) return false;
        Level level = plugin.getServer().getLevelByName(one.world());
        if (level == null) return false;
        try {
            api.getMethod("placeRole", Plugin.class, String.class, String.class, Location.class, Map.class).invoke(null, plugin, key,
                    one.pack(), new Location(one.x(), one.y(), one.z(), one.yaw(), 0, level), NpcSettings.overrides(one, plugin::text));
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            warn(failure);
            return false;
        }
    }

    void remove(String key) {
        if (!available()) return;
        try {
            api.getMethod("removeRole", Plugin.class, String.class).invoke(null, plugin, key);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            warn(failure);
        }
    }

    /**
     * Shows the driver NPC of a set and hands back its entity, to be seated at the desk. Null when it is turned off,
     * tokaNPC is not there or the role cannot be shown. A click on it only says the greeting of its role pack.
     *
     * @param set the name of the set, such as car-2
     */
    Entity driver(String set, Location at) {
        if (settings.driverPack().isEmpty() || !available()) return null;
        try {
            String key = "driver-" + set;
            Entity shown = (Entity) api.getMethod("roleEntity", Plugin.class, String.class).invoke(null, plugin, key);
            if (shown != null) return shown;
            var overrides = new LinkedHashMap<String, Object>();
            overrides.put("look-at-player", false);
            overrides.put("buttons", java.util.List.of());
            overrides.put("reactions", java.util.List.of());
            if (!settings.driverName().isEmpty()) overrides.put("name", settings.driverName());
            api.getMethod("placeRole", Plugin.class, String.class, String.class, Location.class, Map.class)
                    .invoke(null, plugin, key, settings.driverPack(), at, overrides);
            return (Entity) api.getMethod("roleEntity", Plugin.class, String.class).invoke(null, plugin, key);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            // Asked for again and again while a train runs: the same trouble is only said once.
            String what = String.valueOf(failure.getCause() == null ? failure : failure.getCause());
            if (!what.equals(driverFailure)) warn(failure);
            driverFailure = what;
            return null;
        }
    }

    /** Keeps the place of a driver NPC up with its train, so that tokaNPC does not drop it for the chunk left behind. */
    void moveDriver(String set, Location to) {
        if (!available()) return;
        try {
            api.getMethod("moveRole", Plugin.class, String.class, Location.class).invoke(null, plugin, "driver-" + set, to);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            warn(failure);
        }
    }

    void removeDriver(String set) {
        remove("driver-" + set);
    }

    /** How near, in blocks, a conductor is to an arriving train to notice it, and a player to the conductor. */
    private static final double ARRIVAL_REACH = 24;

    /** Tells the conductors near a train that has come to a stop: their role packs may react to {@code train.arrive}. */
    void arrived(Level level, cn.nukkit.math.Vector3 at) {
        if (!available()) return;
        settings.conductors().forEach((key, one) -> {
            var here = new cn.nukkit.math.Vector3(one.x(), one.y(), one.z());
            if (!one.world().equals(level.getFolderName()) || here.distanceSquared(at) > ARRIVAL_REACH * ARRIVAL_REACH) return;
            for (Player player : level.getPlayers().values()) {
                if (player.distanceSquared(here) > ARRIVAL_REACH * ARRIVAL_REACH) continue;
                try {
                    api.getMethod("react", String.class, Player.class, String.class)
                            .invoke(null, "tokatrain:" + key, player, "train.arrive");
                } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
                    warn(failure);
                    return;
                }
            }
        });
    }

    /** Whether tokaNPC can be called now. */
    boolean available() {
        Plugin npc = plugin.getServer().getPluginManager().getPlugin(NPC);
        return api != null && npc != null && npc.isEnabled();
    }

    Class<?> api() {
        return api;
    }

    private void warn(Throwable failure) {
        Throwable cause = failure.getCause() == null ? failure : failure.getCause();
        plugin.getLogger().warning(NPC + ": " + cause);
    }

    private void register() throws ReflectiveOperationException {
        offer("fare", new String[0], new String[0], this::usable, (player, args) -> done(fare(player)));
        offer("run", new String[]{"route"}, new String[]{"cars"}, this::usable, (player, args) -> done(run(player, args)));
        offer("ticket", new String[0], new String[0], (player, args) -> usable(player, args) && ticketPrice() > 0 && wallet.present(),
                (player, args) -> ticket(player));
        var check = api.getMethod("registerActionCheck", Plugin.class, String.class, Function.class);
        Function<Map<String, String>, String> route = args -> plugin.routes().get(args.get("route")) == null
                ? plugin.text("result.NO_ROUTE") : args.containsKey("cars") && !args.get("cars").matches("\\d{1,2}")
                ? plugin.text("cmd.cartUsage") : null;
        check.invoke(null, plugin, "train.run", route);
    }

    private void offer(String id, String[] required, String[] optional, BiPredicate<Player, Map<String, String>> available,
                       BiFunction<Player, Map<String, String>, CompletionStage<Map<String, String>>> run) throws ReflectiveOperationException {
        api.getMethod("registerAction", Plugin.class, String.class, String.class, String.class, String[].class, String[].class, BiPredicate.class, BiFunction.class)
                .invoke(null, plugin, "train." + id, plugin.text("npc.action." + id + ".name"), plugin.text("npc.action." + id + ".text"),
                        required, optional, available, run);
    }

    private boolean usable(Player player, Map<String, String> args) {
        return player.hasPermission("tokatrain.use");
    }

    private static CompletionStage<Map<String, String>> done(Map<String, String> result) {
        return CompletableFuture.completedFuture(result);
    }

    /** What a ride costs this player and what they have. */
    Map<String, String> fare(Player player) {
        if (!player.hasPermission("tokatrain.use")) return Map.of("result", "closed");
        long price = plugin.getConfig().getLong("fare.price", 5);
        if (price <= 0 || player.hasPermission("tokatrain.free")) return Map.of("result", "free");
        if (!wallet.present()) return Map.of("result", "nowallet");
        String currency = plugin.getConfig().getString("fare.currency", "money");
        Long balance = wallet.balance(player.getUniqueId(), currency);
        if (balance == null) return Map.of("result", "failed");
        var out = new LinkedHashMap<String, String>();
        out.put("result", "done");
        out.put("price", Long.toString(price));
        out.put("currency", wallet.name(currency));
        out.put("balance", Long.toString(balance));
        int held = tickets.count(player.getUniqueId(), System.currentTimeMillis());
        if (held > 0) {
            // Another line for somebody with tickets: the next ride takes one instead of money.
            out.put("result", "ticket");
            out.put("count", Integer.toString(held));
        }
        return out;
    }

    private long ticketPrice() {
        return plugin.getConfig().getLong("ticket.price", 5);
    }

    /** Asks before selling one ticket. Null when the player cancels, so that nothing is said. */
    CompletionStage<Map<String, String>> ticket(Player player) {
        long price = ticketPrice();
        if (!player.hasPermission("tokatrain.use") || price <= 0 || !wallet.present() || !tickets.usable()) return done(Map.of("result", "closed"));
        String currency = plugin.getConfig().getString("fare.currency", "money");
        int days = Math.max(1, Math.min(3650, plugin.getConfig().getInt("ticket.days", 30)));
        int maximum = Math.max(1, Math.min(1000, plugin.getConfig().getInt("ticket.max-held", 10)));
        Long balance = wallet.balance(player.getUniqueId(), currency);
        if (balance == null) return done(Map.of("result", "failed"));
        int held = tickets.count(player.getUniqueId(), System.currentTimeMillis());
        if (held >= maximum) return done(Map.of("result", "toomany", "count", Integer.toString(held)));
        String name = wallet.name(currency);
        return windows.ask(player, plugin.text("npc.ticket.title"), plugin.text("npc.ticket.content", price, name, days, balance, held),
                plugin.text("management.confirm"), plugin.text("management.cancel")).thenCompose(yes -> {
            if (!yes || !plugin.isEnabled() || !player.isOnline()) return done(null);
            return office.buy(player.getUniqueId(), currency, price, days * 86_400_000L, maximum).thenApply(outcome -> {
                var out = new LinkedHashMap<String, String>();
                out.put("result", switch (outcome) {
                    case BOUGHT -> "done";
                    case BUSY -> "busy";
                    case TOO_MANY -> "toomany";
                    case NO_MONEY -> "nomoney";
                    case REFUNDED -> "refunded";
                    case UNSETTLED -> "unsettled";
                    case FAILED -> "failed";
                });
                out.put("price", Long.toString(price));
                out.put("currency", name);
                out.put("days", Integer.toString(days));
                out.put("count", Integer.toString(tickets.count(player.getUniqueId(), System.currentTimeMillis())));
                return out;
            });
        });
    }

    /** Calls a train at the start of a route, by the same rules as /cart run, once per player in a while. */
    Map<String, String> run(Player player, Map<String, String> args) {
        if (!player.hasPermission("tokatrain.use")) return Map.of("result", "closed");
        long left = runs.left(player.getUniqueId());
        if (left > 0) return Map.of("result", "cooldown", "seconds", Long.toString(left));
        int cars;
        try {
            cars = Integer.parseInt(args.getOrDefault("cars", "1"));
        } catch (NumberFormatException wrong) {
            return Map.of("result", "failed");
        }
        Trains.Result result = plugin.trains().run(args.get("route"), cars);
        if (result == Trains.Result.OK) runs.start(player.getUniqueId(), plugin.getConfig().getLong("npc.run-cooldown", 60));
        return Map.of("result", code(result));
    }

    static String code(Trains.Result result) {
        return switch (result) {
            case OK -> "done";
            case HERE -> "here";
            case FULL -> "full";
            case NO_ROUTE -> "noroute";
            case TOO_SHORT -> "tooshort";
            case NO_WORLD -> "noworld";
            default -> "failed";
        };
    }

    /** Reloads npcs.yml for /train reload. */
    void reload() {
        var before = java.util.List.copyOf(settings.conductors().keySet());
        try {
            settings.load();
        } catch (IOException failure) {
            plugin.getLogger().warning(failure.getMessage());
            return;
        }
        before.stream().filter(key -> !settings.conductors().containsKey(key)).forEach(this::remove);
        start();
    }
}
