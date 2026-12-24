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
 * A command names a set by its number, which is that of its file; without one it is for the set the sender is in, or
 * else the nearest one close by.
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
        // Coupled sets are written down by name; the chain is made again once all are read.
        for (StandingCar set : sets) {
            if (set.aheadName() == null) continue;
            sets.stream().filter(other -> other.name().equals(set.aheadName())).findFirst().ifPresent(other -> other.link(set));
        }
        sets.forEach(StandingCar::prune);
    }

    /** Couples a set to whichever stands against it. */
    StandingCar.Result couple(StandingCar set) {
        StandingCar.Result why = StandingCar.Result.NOT_ADJACENT;
        for (StandingCar other : sets) {
            if (other.leader() == set.leader()) continue;
            StandingCar.Result result = set.couple(other);
            if (result == StandingCar.Result.COUPLED) return result;
            if (result != StandingCar.Result.NOT_ADJACENT) why = result;
        }
        return why;
    }

    /** The parked set standing just beyond the head of a train on its way, or null. */
    StandingCar ahead(StandingCar train) {
        Track.Pos beyond = train.beyondHead();
        return sets.stream().filter(set -> set.occupies(train.world(), beyond)).findFirst().orElse(null);
    }

    int count() { return sets.size(); }

    List<StandingCar> all() { return List.copyOf(sets); }

    TurnoutLock.Why lock(String world, Track.Pos rail) {
        var why = TurnoutLock.Why.FREE;
        for (StandingCar set : sets) why = why.or(set.lock(world, rail));
        return why;
    }

    void switched(String world, Track.Pos rail) {
        sets.forEach(set -> set.switched(world, rail));
    }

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

    /** How far, in blocks, a set may be to be meant without its number. */
    private static final double REACH = 16;

    /** The numbers in use, smallest first. */
    List<Integer> numbers() {
        var numbers = new ArrayList<Integer>();
        for (int n = 1; n <= most(); n++)
            if (files.contains(file(n))) numbers.add(n);
        return numbers;
    }

    StandingCar numbered(int n) {
        int at = n < 1 ? -1 : files.indexOf(file(n));
        return at < 0 ? null : sets.get(at);
    }

    /** The set meant by a command without a number, or null: the console can only mean one when there is just one. */
    StandingCar near(CommandSender sender) {
        if (!(sender instanceof Player player)) return sets.size() == 1 ? sets.get(0) : null;
        return sets.stream().filter(set -> set.distance(player) <= REACH * REACH)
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
