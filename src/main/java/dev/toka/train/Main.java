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
    private TrainWindows windows;
    private TrainModels models = TrainModels.DEFAULTS;
    TrainModels models() { return models; }

    private void loadModels() {
        try {
            models = TrainModels.load(getDataFolder().toPath(), getLogger()::warning);
        } catch (java.io.IOException | RuntimeException e) {
            throw new IllegalStateException("Cannot load train models: " + e.getMessage(), e);
        }
    }
    int carSets() { return cars == null ? 0 : cars.count(); }
    Cars sets() { return cars; }
    private Signs signs;
    private Recorder recorder;
    private Cars cars;
    private DriverHotbar hotbar;
    private RailBuilder builder;

    @Override
    public void onLoad() {
        saveDefaultConfig();
        try { PackInstaller.startup(getDataFolder().toPath(), getLogger()::warning); }
        catch (java.io.IOException e) { getLogger().warning(e.getMessage()); }
        loadModels();
        try {
            TrainPacks.extract(getDataFolder().toPath(), getFile());
            TrainPacks.register(getDataFolder().toPath(), models, getServer().getResourcePackManager(), getLogger()::warning);
        } catch (java.io.IOException e) { throw new IllegalStateException("Cannot install standard pack", e); }
        CarModel.register();
        for (var model : models.entries().values())
            if (!CarModel.register(model.entity())) getLogger().warning("Cannot register " + model.entity());
    }

    @Override
    public void onEnable() {
        reloadConfig();
        messages = new Messages(getClass().getClassLoader(), getDataFolder().toPath(), getConfig().getString("language", "zh-TW"), getLogger()::warning);
        registerCommand("train", "tokatrain.use;tokatrain.admin", messages.text("registration.train.description"), messages.text("registration.train.usage"), "cart");
        routes = new Routes(new File(getDataFolder(), "routes.yml"));
        trains = new Trains(this);
        signs = new Signs(this);
        recorder = new Recorder(this);
        hotbar = new DriverHotbar(this);
        getServer().getPluginManager().registerEvents(hotbar, this);
        getServer().getScheduler().scheduleRepeatingTask(this, hotbar::tick, 20);
        cars = new Cars(this);
        windows = new TrainWindows(this);
        getServer().getPluginManager().registerEvents(windows, this);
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
        getServer().getScheduler().scheduleRepeatingTask(this, this::writeStatus, 1200);
        // A hand edit of routes.yml is picked up without /train reload.
        getServer().getScheduler().scheduleRepeatingTask(this, () -> {
            if (routes.changedOnDisk()) {
                routes.load();
                getLogger().info("§broutes.yml §a已重新讀取，共 §a" + routes.names().size() + " §b條");
            }
        }, 100);
        getServer().getScheduler().scheduleRepeatingTask(this, cars::refresh, 20);
        getServer().getScheduler().scheduleRepeatingTask(this, recorder::tick, 4);
        getServer().getScheduler().scheduleRepeatingTask(this, signs::poll, 5);
    }

    @Override
    public void onDisable() {
        if (windows != null) windows.close();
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
        if (args.length == 0) {
            tell(sender,"entry.description");
            tell(sender,"entry.help");
            if(sender instanceof Player && sender.hasPermission("tokatrain.admin"))tell(sender,"entry.admin");
            return true;
        }
        String action = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (action.equals("help")) {
            if(args.length>2){tell(sender,"entry.help");return true;}
            var lines=new java.util.ArrayList<>(messages.lines("help.user"));
            if (sender.hasPermission("tokatrain.admin")) lines.addAll(messages.lines("help.admin"));
            if(!lines.isEmpty())sender.sendMessage(lines.removeFirst());
            var page=dev.toka.i18n.Pager.of(lines,6,dev.toka.i18n.Pager.parse(args.length>1?args[1]:null,1));
            page.lines().forEach(sender::sendMessage);
            tell(sender,"entry.page",page.page(),page.pages());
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
                case "admin" -> {
                    if(args.length!=1){tell(sender,"entry.help");return true;}
                    if(sender instanceof Player player)windows.open(player);else tell(sender,"cmd.playerOnly");
                }
                case "run" -> tell(sender, "result." + trains.run(args[1], args.length > 2 ? Integer.parseInt(args[2]) : 1).name());
                case "record" -> record(sender, args);
                case "schedule" -> schedule(sender, args);
                case "delete", "remove" -> tell(sender, routes.remove(args[1]) ? "route.deleted" : "result.NO_ROUTE", args[1]);
                case "info" -> info(sender, args[1]);
                case "status" -> {
                    writeStatus();
                    tell(sender, "state.line", getDescription().getVersion(), routes.names().size(), trains.count());
                }
                case "rename" -> rename(sender, args[1], args[2]);
                case "bind" -> bind(sender);
                case "car" -> car(sender, args);
                case "build" -> {
                    if (sender instanceof Player player) builder.command(player, args);
                    else tell(sender, "cmd.playerOnly");
                }
                case "clear" -> tell(sender, "cleared", trains.clear());
                case "reload" -> {
                    loadModels();
                    reloadConfig();
                    messages.language(getConfig().getString("language", "zh-TW"));
                    messages.reload();
                    routes.load();
                    writeStatus();
                    tell(sender, "reloaded");
                }
                default -> tell(sender, "cmd.usage");
            }
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException wrong) {
            tell(sender, "cmd.usage");
        } catch (Routes.Changed changed) {
            tell(sender,"management.changed");
        } catch (IllegalStateException failure) {
            tell(sender,"management.failed");getLogger().warning("train operation: "+failure);
        }
        return true;
    }

    private void info(CommandSender sender, String name) {
        var route = routes.get(name);
        if (route == null) {
            tell(sender, "result.NO_ROUTE", name);
            return;
        }
        tell(sender, "route.line", name, route.world(), route.points().size(), route.stops().size(), route.every(), route.cars());
        var stops = new java.util.ArrayList<String>();
        route.stops().forEach((index, seconds) -> stops.add(index + ":" + seconds + "s"));
        tell(sender, "route.stops", stops.isEmpty() ? "-" : String.join(" ", stops));
    }

    private void rename(CommandSender sender, String from, String to) {
        var route = routes.get(from);
        if (route == null) {
            tell(sender, "result.NO_ROUTE", from);
        } else if (!Routes.validName(to) || routes.get(to) != null) {
            tell(sender, "route.badRename", to);
        } else {
            routes.rename(from, to);
            tell(sender, "route.renamed", from, to);
        }
    }

    /** Read-only state for the administrator: plugins/tokaTrain/status.json. */
    void writeStatus() {
        var json = new java.util.LinkedHashMap<String, Object>();
        json.put("version", getDescription().getVersion());
        json.put("time", java.time.Instant.now().toString());
        json.put("routes", routes.names().size());
        json.put("running", trains.count());
        var sets = new java.util.ArrayList<java.util.Map<String, Object>>();
        for (int n : cars == null ? java.util.List.<Integer>of() : cars.numbers()) {
            var set = cars.numbered(n).summary();
            var one = new java.util.LinkedHashMap<String, Object>();
            one.put("number", n);
            one.put("model", set.model());
            one.put("cars", set.cars());
            one.put("world", set.world());
            one.put("position", java.util.List.of(set.x(), set.y(), set.z()));
            one.put("state", set.state());
            sets.add(one);
        }
        json.put("sets", sets);
        var timetable = new java.util.LinkedHashMap<String, Object>();
        for (String name : routes.names()) {
            var route = routes.get(name);
            if (route.every() > 0) timetable.put(name, route.every() + "s x" + route.cars());
        }
        json.put("timetable", timetable);
        try {
            java.nio.file.Files.writeString(new File(getDataFolder(), "status.json").toPath(),
                    new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(json), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException | RuntimeException failed) {
            getLogger().warning("status.json: " + failed.getMessage());
        }
    }

    /** /train car place|show [cars]|remove|open left|right|both|front|rear|close|start|stop|turn|back: the standing cars. */
    private void car(CommandSender sender, String[] args) {
        StandingCar.Result result;
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("list")) {
            if (args.length != 2) tell(sender, "cmd.usage");
            else listCars(sender);
            return;
        }
        boolean making = action.equals("place") || action.equals("show");
        // The number of a set comes last: after the side for "open", else right after the action.
        int at = action.equals("open") ? 3 : 2;
        boolean named = !making && args.length > at;
        if (!making && args.length > at + 1) {
            tell(sender, "cmd.usage");
            return;
        }
        StandingCar car = named ? cars.numbered(Integer.parseInt(args[at])) : making ? null : cars.near(sender);
        if (car == null && !making) {
            tell(sender, named ? "car.noSet" : "car.NONE");
            return;
        }
        if (named && !car.load()) {
            tell(sender, "car.NOT_LOADED");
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
                boolean shell = action.equals("show");
                String model = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : models.defaultId();
                if (args.length > (shell ? 4 : 3) || !models.entries().containsKey(model)) {
                    tell(sender, "cmd.usage");
                    return;
                }
                // A set of plain cars has no model, so only the shown ones have a model's own limit.
                int most = models.entries().get(model).maxCars(trains.maxCars());
                if (shell && length > most) {
                    tell(sender, "car.modelMax", models.entries().get(model).name(), most);
                    return;
                }
                result = cars.place(player, length, shell, model);
            }
            case "remove", "delete" -> result = cars.remove(car);
            case "close" -> result = car.doors(0, false);
            case "start" -> result = car.depart();
            case "couple" -> result = cars.couple(car);
            case "uncouple" -> result = car.uncouple();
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
        // By number or from the console there is nothing to see, so it is said.
        if (result == StandingCar.Result.OK && (named || !(sender instanceof Player))) tell(sender, "car.done");
        else if (result == StandingCar.Result.NO_STRAIGHT || result == StandingCar.Result.SHORT_STATION) {
            // Only placing gives these two, so the set asked for is the one in the arguments.
            int each = models.entries().get(args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : models.defaultId()).body().length;
            tell(sender, "car." + result.name(), each, each * (args.length > 2 ? Integer.parseInt(args[2]) : 1));
        } else tell(sender, "car." + result.name());
    }

    private void listCars(CommandSender sender) {
        var numbers = cars.numbers();
        if (numbers.isEmpty()) tell(sender, "car.noSets");
        for (int n : numbers) {
            var set = cars.numbered(n).summary();
            tell(sender, "set.line", n, set.model(), set.cars(), set.world(), set.x(), set.y(), set.z(), set.state());
        }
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

    /** Commands are registered here, not in plugin.yml, so that their texts come from the language files. */
    private void registerCommand(String name, String permission, String description, String usage, String... aliases) {
        if (getCommand(name) != null) return;
        var command = new cn.nukkit.command.PluginCommand<>(name, this);
        command.setDescription(description);
        command.setUsage(usage);
        if (permission != null) command.setPermission(permission);
        if (aliases.length > 0) command.setAliases(aliases);
        getServer().getCommandMap().register(getDescription().getName(), command);
    }
}
