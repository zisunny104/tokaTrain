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
    private StandingCar car;

    private final java.util.List<CarModel> models = new java.util.ArrayList<>();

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
        car = new StandingCar(this, new File(getDataFolder(), "car.yml"));
        getServer().getPluginManager().registerEvents(car, this);
        getServer().getPluginManager().registerEvents(signs, this);
        if (!signs.register()) getLogger().warning(messages.text("sign.noService"));
        getServer().getPluginManager().registerEvents(new Fares(this), this);
        getServer().getScheduler().scheduleRepeatingTask(this, trains::tick, 1);
        getServer().getScheduler().scheduleRepeatingTask(this, recorder::tick, 4);
        getServer().getScheduler().scheduleRepeatingTask(this, signs::poll, 5);
    }

    @Override
    public void onDisable() {
        if (signs != null) signs.unregister();
        if (trains != null) trains.clear();
        clearModels();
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

    Trains trains() {
        return trains;
    }

    void tell(CommandSender sender, String key, Object... args) {
        sender.sendMessage(messages.text(key, args));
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
                case "delete" -> tell(sender, routes.remove(args[1]) ? "route.deleted" : "result.NO_ROUTE", args[1]);
                case "bind" -> bind(sender);
                case "car" -> car(sender, args);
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

    /** /train car place [cars]|remove|open left|right|both|close: the standing cars being tried out. */
    private void car(CommandSender sender, String[] args) {
        StandingCar.Result result;
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "place" -> {
                if (!(sender instanceof Player player)) {
                    tell(sender, "cmd.playerOnly");
                    return;
                }
                int cars = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                if (cars < 1 || cars > trains.maxCars()) {
                    tell(sender, "cmd.usage");
                    return;
                }
                result = car.place(player, cars);
            }
            case "remove" -> result = car.remove();
            case "model" -> {
                model(sender);
                return;
            }
            case "unmodel" -> {
                tell(sender, "model.removed", clearModels());
                return;
            }
            case "close" -> result = car.doors(0, false);
            case "open" -> {
                String side = args[2].toLowerCase(Locale.ROOT);
                if (!java.util.List.of("left", "right", "both").contains(side)) {
                    tell(sender, "cmd.usage");
                    return;
                }
                result = car.doors(side.equals("left") ? -1 : side.equals("right") ? 1 : 0, true);
            }
            default -> {
                tell(sender, "cmd.usage");
                return;
            }
        }
        tell(sender, "car." + result.name());
    }

    /** Shows a sample of the car as an entity where the player stands, along the way they look. */
    private void model(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            tell(sender, "cmd.playerOnly");
            return;
        }
        if (!CarModel.registered()) {
            tell(sender, "model.restart");
            return;
        }
        Track.Side heading = Signs.facing(player.getYaw());
        // The floor of the car is one block above what the player stands on, or above the rail.
        var position = new cn.nukkit.math.Vector3(player.getFloorX() + 0.5, player.getFloorY() + 1, player.getFloorZ() + 0.5);
        var chunk = player.getLevel().getChunk(player.getFloorX() >> 4, player.getFloorZ() >> 4, false);
        var nbt = cn.nukkit.entity.Entity.getDefaultNBT(position);
        var model = new CarModel(chunk, nbt);
        model.setRotation(heading.dz != 0 ? 0 : 90, 0);
        model.spawnToAll();
        models.add(model);
        tell(sender, "model.shown");
    }

    private int clearModels() {
        int count = models.size();
        models.forEach(CarModel::close);
        models.clear();
        return count;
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
