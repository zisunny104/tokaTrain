package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.command.CommandSender;
import cn.nukkit.event.HandlerList;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Every set of cars there is. Each is kept in its own file, car.yml and then car-2.yml and on, and listens for itself.
 * A command is for the set the sender is in, or else the nearest one.
 */
final class Cars {
    private final Main plugin;
    private final List<StandingCar> sets = new ArrayList<>();
    private final List<File> files = new ArrayList<>();

    Cars(Main plugin) {
        this.plugin = plugin;
        for (int n = 1; n <= most(); n++) {
            File file = file(n);
            if (!file.exists()) continue;
            var set = new StandingCar(plugin, file);
            if (set.exists()) {
                if (!set.packPresent()) plugin.getLogger().warning("Missing train pack for " + file.getName());
                add(set, file);
            }
        }
    }

    int count() { return sets.size(); }

    private int most() {
        return Math.max(1, Math.min(32, plugin.getConfig().getInt("max-car-sets", 8)));
    }

    private File file(int n) {
        return new File(plugin.getDataFolder(), n == 1 ? "car.yml" : "car-" + n + ".yml");
    }

    private void add(StandingCar set, File file) {
        sets.add(set);
        files.add(file);
        plugin.getServer().getPluginManager().registerEvents(set, plugin);
    }

    StandingCar.Result place(Player player, int cars, boolean shell, String model) {
        for (int n = 1; n <= most(); n++) {
            File file = file(n);
            if (files.contains(file)) continue;
            var set = new StandingCar(plugin, file);
            if (shell) set.model(model);
            StandingCar.Result result = set.place(player, cars, shell);
            if (set.exists()) {
                add(set, file);
                set.refresh();
            }
            return result;
        }
        return StandingCar.Result.FULL;
    }

    /** The set meant by a command, or null: the console can only mean one when there is just one. */
    StandingCar near(CommandSender sender) {
        if (!(sender instanceof Player player)) return sets.size() == 1 ? sets.get(0) : null;
        return sets.stream().filter(set -> set.distance(player) < Double.MAX_VALUE)
                .min(Comparator.comparingDouble(set -> set.distance(player))).orElse(null);
    }

    StandingCar.Result remove(StandingCar set) {
        StandingCar.Result result = set.remove();
        if (result != StandingCar.Result.OK) return result;
        HandlerList.unregisterAll(set);
        int at = sets.indexOf(set);
        sets.remove(at);
        files.remove(at);
        return result;
    }

    void refresh() {
        sets.forEach(StandingCar::refresh);
    }

    void shutdown() {
        sets.forEach(StandingCar::shutdown);
    }
}
