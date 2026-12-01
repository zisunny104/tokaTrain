package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.PluginBase;
import dev.toka.i18n.Messages;

import java.io.File;
import java.util.Locale;

public final class Main extends PluginBase {
    private Messages messages;
    private Routes routes;
    private Trains trains;
    private Signs signs;
    private Recorder recorder;
    private Cars cars;
    private DriverHotbar hotbar;
    private RailBuilder builder;

    @Override
    public void onLoad() {
        CarModel.register();
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        messages = new Messages(getClass().getClassLoader(), getDataFolder().toPath(), getConfig().getString("language", "zh-TW"), getLogger()::warning);
        routes = new Routes(new File(getDataFolder(), "routes.yml"));
        trains = new Trains(this);
        signs = new Signs(this);
        recorder = new Recorder(this);
        hotbar = new DriverHotbar(this);
        getServer().getPluginManager().registerEvents(hotbar, this);
        getServer().getScheduler().scheduleRepeatingTask(this, hotbar::tick, 20);
        cars = new Cars(this);
        builder = new RailBuilder(this);
        getServer().getPluginManager().registerEvents(builder, this);
        getServer().getPluginManager().registerEvents(signs, this);
        // tokaSigns may be enabled after this plugin: try once more when every plugin is up.
        if (!signs.register()) getServer().getScheduler().scheduleDelayedTask(this, () -> {
            if (!signs.register()) getLogger().warning(messages.text("sign.noService"));
        }, 1);
        getServer().getPluginManager().registerEvents(new Fares(this), this);
        var completion = new Completion(this);
        completion.refresh();
        getServer().getScheduler().scheduleRepeatingTask(this, completion::refresh, 100);
        getServer().getScheduler().scheduleRepeatingTask(this, trains::tick, 1);
        getServer().getScheduler().scheduleRepeatingTask(this, cars::refresh, 20);
        getServer().getScheduler().scheduleRepeatingTask(this, recorder::tick, 4);
        getServer().getScheduler().scheduleRepeatingTask(this, signs::poll, 5);
    }

    @Override
    public void onDisable() {
        if (signs != null) signs.unregister();
        if (trains != null) trains.clear();
        if (hotbar != null) hotbar.restoreAll();
        if (cars != null) cars.shutdown();
        if (builder != null) builder.clearAll();
    }

    String text(String key, Object... args) {
        return messages.text(key, args);
    }

    String language() {
        return messages.language();
    }

    Routes routes() {
        return routes;
    }

    DriverHotbar hotbar() {
        return hotbar;
    }

    Trains trains() {
        return trains;
    }

    void tell(CommandSender sender, String key, Object... args) {
        // What was done is there to be seen.
        if (key.equals("car.OK")) return;
        sender.sendMessage(messages.text(key, args));
    }

    /** Until which tick a passing word holds the line above the hotbar. */
    private final java.util.Map<String, Integer> hintUntil = new java.util.HashMap<>();

    /** What the driver always sees above the hotbar; a passing word goes first. */
    void deskLine(Player player, String text) {
        if (getServer().getTick() >= hintUntil.getOrDefault(player.getName(), 0)) player.sendActionBar(text, 0, 30, 5);
    }

    /** A passing word to somebody aboard, above the hotbar: the chat would fill up with these. */
    void hint(Player player, String key, Object... args) {
        if (key.equals("car.OK")) return;
        String text = messages.text(key, args);
        // Longer ones stay longer.
        int stay = Math.max(40, Math.min(160, text.length() * 2));
        hintUntil.put(player.getName(), getServer().getTick() + stay + 15);
        player.sendActionBar(text, 5, stay, 10);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (action.equals("help")) {
            messages.lines("help.user").forEach(sender::sendMessage);
            if (sender.hasPermission("tokatrain.admin")) messages.lines("help.admin").forEach(sender::sendMessage);
            return true;
        }
        if (action.equals("list")) {
            if (routes.names().isEmpty()) tell(sender, "route.none");
            for (String name : routes.names()) {
                var route = routes.get(name);
                tell(sender, "route.line", name, route.world(), route.points().size(), route.stops().size(), route.every(), route.cars());
            }
            tell(sender, "running", trains.count());
            return true;
        }
        if (!sender.hasPermission("tokatrain.admin")) {
            tell(sender, "cmd.noPermission");
            return true;
        }
        try {
            switch (action) {
                case "run" -> tell(sender, "result." + trains.run(args[1], args.length > 2 ? Integer.parseInt(args[2]) : 1).name());
                case "record" -> record(sender, args);
                case "schedule" -> schedule(sender, args);
                case "delete", "remove" -> tell(sender, routes.remove(args[1]) ? "route.deleted" : "result.NO_ROUTE", args[1]);
                case "bind" -> bind(sender);
                case "car" -> car(sender, args);
                case "build" -> {
                    if (sender instanceof Player player) builder.command(player, args);
                    else tell(sender, "cmd.playerOnly");
                }
                case "clear" -> tell(sender, "cleared", trains.clear());
                case "reload" -> {
                    reloadConfig();
                    messages.language(getConfig().getString("language", "zh-TW"));
                    messages.reload();
                    routes.load();
                    tell(sender, "reloaded");
                }
                default -> tell(sender, "cmd.usage");
            }
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException wrong) {
            tell(sender, "cmd.usage");
        }
        return true;
    }

    /** /train car place|show [cars]|remove|open left|right|both|front|rear|close|start|stop|turn|back: the standing cars. */
    private void car(CommandSender sender, String[] args) {
        StandingCar.Result result;
        String action = args[1].toLowerCase(Locale.ROOT);
        StandingCar car = cars.near(sender);
        if (car == null && !action.equals("place") && !action.equals("show")) {
            tell(sender, "car.NONE");
            return;
        }
        switch (action) {
            case "place", "show" -> {
                if (!(sender instanceof Player player)) {
                    tell(sender, "cmd.playerOnly");
                    return;
                }
                int length = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                if (length < 1 || length > trains.maxCars()) {
                    tell(sender, "cmd.usage");
                    return;
                }
                result = cars.place(player, length, action.equals("show"));
            }
            case "remove", "delete" -> result = cars.remove(car);
            case "close" -> result = car.doors(0, false);
            case "start" -> result = car.depart();
            case "turn" -> result = car.turn();
            case "back" -> result = car.back();
            case "stop" -> result = car.park();
            case "open" -> {
                String side = args[2].toLowerCase(Locale.ROOT);
                if (!java.util.List.of("left", "right", "both", "front", "rear").contains(side)) {
                    tell(sender, "cmd.usage");
                    return;
                }
                // The front is the end set down from: the train faces against that way, so its sides are the other way round.
                result = car.doors(switch (side) {
                    case "left" -> 1;
                    case "right" -> -1;
                    case "front" -> CarLayout.FRONT_DOOR;
                    case "rear" -> CarLayout.REAR_DOOR;
                    default -> 0;
                }, true);
            }
            default -> {
                tell(sender, "cmd.usage");
                return;
            }
        }
        tell(sender, "car." + result.name());
    }

    private void bind(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            tell(sender, "cmd.playerOnly");
            return;
        }
        var rails = Trains.rails(player.getLevel());
        for (int down = 0; down <= 1; down++) {
            var pos = new Track.Pos(player.getFloorX(), player.getFloorY() - down, player.getFloorZ());
            if (rails.shape(pos.x(), pos.y(), pos.z()) < 0) continue;
            signs.bind(player, pos);
            tell(sender, "sign.bindNow");
            return;
        }
        tell(sender, "result.NO_RAIL");
    }

    private void record(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            tell(sender, "cmd.playerOnly");
            return;
        }
        String step = args[1].toLowerCase(Locale.ROOT);
        if (step.equals("start")) {
            if (!Routes.validName(args[2])) {
                tell(sender, "record.badName");
                return;
            }
            boolean rails = !(args.length > 3 && args[3].equalsIgnoreCase("free"));
            recorder.start(player, args[2], rails);
            tell(sender, rails ? "record.started" : "record.startedFree", args[2]);
            return;
        }
        var take = recorder.get(player);
        if (take == null) {
            tell(sender, "record.notRecording");
            return;
        }
        switch (step) {
            case "stop" -> {
                int seconds = Math.max(1, Math.min(3600, Integer.parseInt(args[2])));
                if (take.points.isEmpty()) {
                    tell(sender, "record.tooShort");
                    return;
                }
                take.stops.put(take.points.size() - 1, seconds);
                tell(sender, "record.stopMarked", take.stops.size(), seconds);
            }
            case "save" -> {
                if (take.points.size() < 2) {
                    tell(sender, "record.tooShort");
                    return;
                }
                var old = routes.get(take.name);
                routes.put(take.name, new Routes.Route(take.world, take.rails, java.util.List.copyOf(take.points), java.util.Map.copyOf(take.stops),
                        old == null ? 0 : old.every(), old == null ? 1 : old.cars()));
                recorder.end(player);
                tell(sender, "record.saved", take.name, take.points.size(), take.stops.size());
            }
            case "cancel" -> {
                recorder.end(player);
                tell(sender, "record.cancelled");
            }
            default -> tell(sender, "cmd.usage");
        }
    }

    private void schedule(CommandSender sender, String[] args) {
        var route = routes.get(args[1]);
        if (route == null) {
            tell(sender, "result.NO_ROUTE");
            return;
        }
        int seconds = args[2].equalsIgnoreCase("off") ? 0 : Math.max(10, Math.min(86400, Integer.parseInt(args[2])));
        int cars = args.length > 3 ? Math.max(1, Math.min(trains.maxCars(), Integer.parseInt(args[3]))) : route.cars();
        routes.put(args[1], route.timetable(seconds, cars));
        tell(sender, seconds == 0 ? "schedule.off" : "schedule.on", args[1], seconds, cars);
    }
}
