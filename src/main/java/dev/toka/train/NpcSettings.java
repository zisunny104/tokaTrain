package dev.toka.train;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The NPCs that belong to tokaTrain, kept in {@code npcs.yml}. tokaNPC shows them; what each one is and does is set here,
 * so nothing has to be edited in tokaNPC. A file that cannot be read is left untouched and nothing is saved over it.
 */
final class NpcSettings {
    /** The form of a key of a conductor; the ones beginning with "driver-" are taken by the drivers. */
    private static final Pattern KEY = Pattern.compile("(?!driver-)[a-z0-9][a-z0-9-]{0,39}");

    /**
     * One conductor or station NPC.
     *
     * @param title    shown before the name, empty for the one of the role pack
     * @param name     empty for the one of the role pack
     * @param services what a click offers, each {@code fare}, {@code ticket} or {@code run:route:cars}
     */
    record Conductor(String pack, String world, double x, double y, double z, double yaw, String title, String name, List<String> services) {
        Conductor at(String world, double x, double y, double z, double yaw) {
            return new Conductor(pack, world, x, y, z, yaw, title, name, services);
        }

        Conductor called(String title, String name) {
            return new Conductor(pack, world, x, y, z, yaw, title, name, services);
        }

        Conductor offering(List<String> services) {
            return new Conductor(pack, world, x, y, z, yaw, title, name, List.copyOf(services));
        }
    }

    private final Path file;
    private final Map<String, Conductor> conductors = new TreeMap<>();
    /** The role pack of the NPC shown at the desk of a train running by itself; empty when there is none. */
    private String driverPack = "", driverName = "";
    private boolean broken;

    NpcSettings(Path file) {
        this.file = file;
    }

    static boolean validKey(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    /** Reads the file again; on failure what was read before stays and saving is refused until a later read works. */
    void load() throws IOException {
        if (!Files.exists(file)) {
            conductors.clear();
            driverPack = driverName = "";
            broken = false;
            return;
        }
        try {
            var options = new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            Object document = new Yaml(new SafeConstructor(options)).load(Files.readString(file, StandardCharsets.UTF_8));
            Map<?, ?> root = map(document);
            var read = new TreeMap<String, Conductor>();
            for (var entry : map(root.get("conductors")).entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (!validKey(key)) throw new IllegalArgumentException("Invalid key: " + key);
                Map<?, ?> one = map(entry.getValue());
                var services = new ArrayList<String>();
                if (one.get("services") instanceof List<?> list) list.forEach(service -> services.add(String.valueOf(service)));
                read.put(key, new Conductor(required(one, "pack"), required(one, "world"), number(one, "x"), number(one, "y"),
                        number(one, "z"), number(one, "yaw"), text(one, "title"), text(one, "name"), List.copyOf(services)));
            }
            Map<?, ?> driver = map(root.get("driver"));
            conductors.clear();
            conductors.putAll(read);
            driverPack = text(driver, "pack");
            driverName = text(driver, "name");
            broken = false;
        } catch (RuntimeException wrong) {
            broken = true;
            throw new IOException("npcs.yml: " + wrong.getMessage(), wrong);
        }
    }

    private static Map<?, ?> map(Object value) {
        if (value == null) return Map.of();
        if (value instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException("Expected a section, got " + value);
    }

    private static String text(Map<?, ?> map, String key) {
        Object value = map.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private static String required(Map<?, ?> map, String key) {
        String value = text(map, key);
        if (value.isEmpty()) throw new IllegalArgumentException("Missing " + key);
        return value;
    }

    private static double number(Map<?, ?> map, String key) {
        if (map.get(key) instanceof Number number) return number.doubleValue();
        throw new IllegalArgumentException("Missing " + key);
    }

    Map<String, Conductor> conductors() {
        return Collections.unmodifiableMap(conductors);
    }

    String driverPack() {
        return driverPack;
    }

    String driverName() {
        return driverName;
    }

    /** Adds or replaces a conductor and saves. */
    void put(String key, Conductor conductor) throws IOException {
        if (!validKey(key)) throw new IllegalArgumentException("Invalid key: " + key);
        var next = new TreeMap<>(conductors);
        next.put(key, conductor);
        save(next, driverPack, driverName);
    }

    /** Removes a conductor and saves; false when there is none under this key. */
    boolean remove(String key) throws IOException {
        var next = new TreeMap<>(conductors);
        if (next.remove(key) == null) return false;
        save(next, driverPack, driverName);
        return true;
    }

    /** Sets or, with an empty pack, turns off the driver NPC and saves. */
    void driver(String pack, String name) throws IOException {
        save(new TreeMap<>(conductors), pack, name);
    }

    /** Writes a new file beside the old one and swaps them; what is in memory changes only when that worked. */
    private void save(TreeMap<String, Conductor> next, String pack, String name) throws IOException {
        if (broken) throw new IOException("npcs.yml could not be read; it is not overwritten");
        var root = new LinkedHashMap<String, Object>();
        var list = new LinkedHashMap<String, Object>();
        next.forEach((key, one) -> {
            var values = new LinkedHashMap<String, Object>();
            values.put("pack", one.pack());
            values.put("world", one.world());
            values.put("x", one.x());
            values.put("y", one.y());
            values.put("z", one.z());
            values.put("yaw", one.yaw());
            values.put("title", one.title());
            values.put("name", one.name());
            values.put("services", new ArrayList<>(one.services()));
            list.put(key, values);
        });
        root.put("conductors", list);
        var driver = new LinkedHashMap<String, Object>();
        driver.put("pack", pack);
        driver.put("name", name);
        root.put("driver", driver);
        var options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setAllowUnicode(true);
        write(file, new Yaml(options).dump(root));
        conductors.clear();
        conductors.putAll(next);
        driverPack = pack;
        driverName = name;
    }

    /** Replaces a file in one step, so that a stop halfway leaves the old one. */
    static void write(Path file, String content) throws IOException {
        Path folder = file.toAbsolutePath().getParent();
        Files.createDirectories(folder);
        Path temporary = Files.createTempFile(folder, "save-", ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * The fields of a role that tokaTrain decides. A conductor with one service runs it on the click, with more it opens a
     * menu, and with none keeps what its role pack does.
     *
     * @param text the text of a language key
     */
    static Map<String, Object> overrides(Conductor conductor, Function<String, String> text) {
        var out = new LinkedHashMap<String, Object>();
        if (!conductor.title().isEmpty()) out.put("title", conductor.title());
        if (!conductor.name().isEmpty()) out.put("name", conductor.name());
        var buttons = new ArrayList<Map<String, Object>>();
        for (String service : conductor.services()) {
            String[] part = service.split(":");
            var button = new LinkedHashMap<String, Object>();
            button.put("action", "train." + part[0]);
            if (part[0].equals("run") && part.length > 2) {
                var args = new LinkedHashMap<String, Object>();
                args.put("route", part[1]);
                args.put("cars", part[2]);
                button.put("args", args);
            }
            var reply = new LinkedHashMap<String, Object>();
            for (String code : replies(part[0]))
                reply.put(code, List.of(text.apply("npc.reply." + part[0] + "." + code)));
            button.put("reply", reply);
            if (conductor.services().size() > 1)
                button.put("label", part[0].equals("run") && part.length > 1
                        ? text.apply("npc.button.run") + " " + part[1] : text.apply("npc.button." + part[0]));
            buttons.add(button);
        }
        if (buttons.size() == 1) out.put("click", buttons.getFirst());
        else if (buttons.size() > 1) out.put("buttons", buttons);
        return out;
    }

    /** The result codes of an action that have a line in the language files. */
    static List<String> replies(String action) {
        return switch (action) {
            case "fare" -> List.of("done", "ticket", "free", "nowallet", "closed", "failed");
            case "ticket" -> List.of("done", "busy", "toomany", "nomoney", "refunded", "unsettled", "closed", "failed");
            case "run" -> List.of("done", "cooldown", "here", "full", "noroute", "tooshort", "noworld", "closed", "failed");
            default -> List.of();
        };
    }
}
