package dev.toka.train;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** The registered switches by number, kept in switches.yml. */
final class Turnouts {
    static final int MOST = 9999;

    /**
     * @param powered whether the rail had power when the switch led where the first direction of its sign says
     * @param sign    or null
     * @param lever   or null
     */
    record Turnout(int number, String world, Track.Pos rail, boolean powered, Track.Pos sign, Track.Pos lever) {
        /** Whether it leads to the second direction of its sign. */
        boolean thrown(boolean poweredNow) {
            return poweredNow != powered;
        }

        Turnout withSign(Track.Pos pos, boolean poweredNow) {
            return new Turnout(number, world, rail, poweredNow, pos, lever);
        }

        Turnout withLever(Track.Pos pos) {
            return new Turnout(number, world, rail, powered, sign, pos);
        }
    }

    private final Path file;
    private final TreeMap<Integer, Turnout> turnouts = new TreeMap<>();
    /** Every number ever given, so that none is given again by itself. */
    private final TreeSet<Integer> used = new TreeSet<>();

    Turnouts(Path file) {
        this.file = file;
        load();
    }

    void load() {
        var read = new TreeMap<Integer, Turnout>();
        var numbers = new TreeSet<Integer>();
        try {
            if (Files.exists(file) && new Yaml(new SafeConstructor(new LoaderOptions())).load(Files.readString(file)) instanceof Map<?, ?> all) {
                if (all.get("used") instanceof List<?> list) list.forEach(n -> numbers.add(Integer.parseInt(String.valueOf(n))));
                if (all.get("switches") instanceof Map<?, ?> each) each.forEach((key, value) -> {
                    int number = Integer.parseInt(String.valueOf(key));
                    var one = (Map<?, ?>) value;
                    read.put(number, new Turnout(number, String.valueOf(one.get("world")), pos(one.get("rail")),
                            Boolean.TRUE.equals(one.get("powered")), pos(one.get("sign")), pos(one.get("lever"))));
                });
            }
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException("Cannot read switches.yml", error);
        }
        numbers.addAll(read.keySet());
        turnouts.clear();
        turnouts.putAll(read);
        used.clear();
        used.addAll(numbers);
    }

    private static Track.Pos pos(Object text) {
        if (text == null) return null;
        String[] part = String.valueOf(text).split(",");
        return new Track.Pos(Integer.parseInt(part[0]), Integer.parseInt(part[1]), Integer.parseInt(part[2]));
    }

    private static String text(Track.Pos pos) {
        return pos.x() + "," + pos.y() + "," + pos.z();
    }

    List<Turnout> all() {
        return List.copyOf(turnouts.values());
    }

    Turnout get(int number) {
        return turnouts.get(number);
    }

    Turnout at(String world, Track.Pos rail) {
        return find(world, t -> rail.equals(t.rail())).stream().findFirst().orElse(null);
    }

    Turnout withSign(String world, Track.Pos sign) {
        return find(world, t -> sign.equals(t.sign())).stream().findFirst().orElse(null);
    }

    /** One lever may work several switches. */
    List<Turnout> withLever(String world, Track.Pos lever) {
        return find(world, t -> lever.equals(t.lever()));
    }

    private List<Turnout> find(String world, java.util.function.Predicate<Turnout> test) {
        return turnouts.values().stream().filter(t -> t.world().equals(world) && test.test(t)).toList();
    }

    /** The lowest number never given before. */
    int next() {
        int number = 1;
        while (used.contains(number)) number++;
        return number;
    }

    void put(Turnout turnout) {
        var before = turnouts.put(turnout.number(), turnout);
        boolean fresh = used.add(turnout.number());
        try {
            save();
        } catch (IllegalStateException failed) {
            if (before == null) turnouts.remove(turnout.number());
            else turnouts.put(turnout.number(), before);
            if (fresh) used.remove(turnout.number());
            throw failed;
        }
    }

    /** What was removed, or null. */
    Turnout remove(int number) {
        Turnout gone = turnouts.remove(number);
        if (gone == null) return null;
        try {
            save();
        } catch (IllegalStateException failed) {
            turnouts.put(number, gone);
            throw failed;
        }
        return gone;
    }

    private void save() {
        var each = new LinkedHashMap<Integer, Object>();
        turnouts.forEach((number, t) -> {
            var one = new LinkedHashMap<String, Object>();
            one.put("world", t.world());
            one.put("rail", text(t.rail()));
            one.put("powered", t.powered());
            if (t.sign() != null) one.put("sign", text(t.sign()));
            if (t.lever() != null) one.put("lever", text(t.lever()));
            each.put(number, one);
        });
        var all = new LinkedHashMap<String, Object>();
        all.put("used", List.copyOf(used));
        all.put("switches", each);
        var options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setAllowUnicode(true);
        try {
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(temp, new Yaml(options).dump(all));
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot save switches.yml", error);
        }
    }
}
