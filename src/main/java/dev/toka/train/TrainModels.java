package dev.toka.train;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

record TrainModels(int maximum, String defaultId, Map<String, Model> entries) {
    record Model(String id, String name, double speed, double acceleration, double braking,
                 CarBody body, Boolean pantograph, Boolean clickDoors, Integer doorSeconds, Double seatHeight,
                 String entity, Set<Integer> rows, PackInstaller.Identity identity, Equipment controls, Integer carCap, Boolean doubleCab) {
        boolean availableRow(int row) { return rows == null || rows.contains(row); }
        Model(String id, String name, double speed, double acceleration, double braking) {
            this(id, name, speed, acceleration, braking, CarBody.STANDARD, null, null, null, null, "toka:car", null, PackInstaller.identity(id, Map.of()), Equipment.DEFAULT, null, null);
        }

        Model withBody(CarBody fixed) {
            return new Model(id, name, speed, acceleration, braking, fixed, pantograph, clickDoors, doorSeconds, seatHeight, entity, rows, identity, controls, carCap, doubleCab);
        }
        /** The most cars of this model in one set, never more than the server allows. */
        int maxCars(int server) { return carCap == null ? server : Math.min(server, carCap); }
        double powerPerTick() { return acceleration / 400; }
        double brakePerTick() { return braking / 400; }
    }

    static final Model STANDARD = new Model("standard", "Standard", 80, 1.6, 1.6);
    static final TrainModels DEFAULTS = new TrainModels(80, "standard", Map.of("standard", STANDARD));

    double limit(Model model) { return Math.min(maximum, model.speed()) / 72; }
    Model resolve(String id) { return entries.getOrDefault(id, entries.get(defaultId)); }

    static Map<?, ?> parse(String source) {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Object data = new Yaml(new SafeConstructor(options)).load(source);
        if (data instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException("Expected YAML mapping");
    }

    private static double number(Map<?, ?> data, String key, double min, double max) {
        double value = Double.parseDouble(String.valueOf(data.get(key)));
        if (!Double.isFinite(value) || value < min || value > max)
            throw new IllegalArgumentException(key + " outside " + min + ".." + max);
        return value;
    }

    private static Boolean flag(Map<?, ?> data, String key) {
        if (!data.containsKey(key)) return null;
        if (data.get(key) instanceof Boolean value) return value;
        throw new IllegalArgumentException("Invalid " + key);
    }

    static Model read(Path file) throws IOException {
        Path directory = file.getParent();
        String id = directory.getFileName().toString();
        if (!id.matches("[a-z][a-z0-9_-]{0,31}")) throw new IllegalArgumentException("Invalid model ID");
        Map<Object,Object> data = new LinkedHashMap<>(parse(Files.readString(file)));
        for (String section : List.of("seats.yml", "doors.yml")) {
            Path path = directory.resolve(section);
            if (Files.isRegularFile(path)) {
                var values = parse(Files.readString(path));
                for (String key : section.equals("seats.yml") ? List.of("rows", "seat-height") : List.of("click-doors", "door-seconds"))
                    if (values.containsKey(key)) data.put(key, values.get(key));
            }
        }
        String entity = String.valueOf(data.getOrDefault("entity", "toka:car"));
        if (!entity.matches("[a-z][a-z0-9_]{0,31}:[a-z][a-z0-9_]{0,47}") || entity.startsWith("minecraft:"))
            throw new IllegalArgumentException("Invalid car entity");
        if (!(data.get("name") instanceof String name) || name.isBlank() || name.length() > 48 || name.contains("\n"))
            throw new IllegalArgumentException("Invalid model name");
        CarBody body = data.containsKey("body") ? CarBody.parse(String.valueOf(data.get("body"))) : CarBody.STANDARD;
        Set<Integer> rows = null;
        if (!"all".equals(data.getOrDefault("rows", "all"))) {
            if (!(data.get("rows") instanceof List<?> values)) throw new IllegalArgumentException("Invalid seat rows");
            var selected = new HashSet<Integer>();
            for (Object item : values) {
                int row = Integer.parseInt(item.toString());
                if (row < 1 || row >= body.length - 1 || body.door(row) || !selected.add(row))
                    throw new IllegalArgumentException("Invalid seat row " + row);
            }
            rows = Set.copyOf(selected);
        }
        Integer seconds = data.containsKey("door-seconds") ? Integer.valueOf(String.valueOf(data.get("door-seconds"))) : null;
        if (seconds != null && (seconds < 0 || seconds > 3600)) throw new IllegalArgumentException("Invalid door-seconds");
        Integer carCap = data.containsKey("max-cars") ? (int) number(data, "max-cars", 1, 16) : null;
        return new Model(id, name, number(data, "max-speed", 1, 500),
                number(data, "acceleration", 0.2, 5), number(data, "braking", 0.2, 5), body,
                flag(data, "pantograph"), flag(data, "click-doors"), seconds,
                data.containsKey("seat-height") ? number(data, "seat-height", 1, 2) : null, entity, rows, PackInstaller.identity(id, data), Equipment.read(data), carCap, flag(data, "double-cab"));
    }

    static TrainModels load(Path folder, Consumer<String> warn) throws IOException {
        Path file = folder.resolve("config.yml"), directory = folder.resolve("trains");
        String source = Files.readString(file);
        var config = parse(source);
        int maximum = config.containsKey("max-speed") ? (int) number(config, "max-speed", 1, 80) : 80;
        if (config.containsKey("max-speed") && number(config, "max-speed", 1, 80) != maximum)
            throw new IllegalArgumentException("max-speed must be an integer");
        String selected = config.containsKey("default-model") ? String.valueOf(config.get("default-model")) : "standard";
        double old = !config.containsKey("max-speed") && config.containsKey("car-speed")
                ? Math.max(0.05, Drive.speedLimit(Double.parseDouble(config.get("car-speed").toString()))) * 72 : 80;
        TrainPacks.install(folder, java.math.BigDecimal.valueOf(old).setScale(2, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString());
        var models = new TreeMap<String, Model>();
        try (var files = Files.newDirectoryStream(directory, Files::isDirectory)) {
            var seen = new HashSet<UUID>();
            for (Path path : java.util.stream.StreamSupport.stream(files.spliterator(), false)
                    .sorted(Comparator.comparing(p -> p.endsWith("standard") ? "" : p.toString())).toList()) {
                try {
                    var model = read(path.resolve("train.yml"));
                    if (!seen.add(model.identity().uuid())) throw new IllegalArgumentException("Duplicate pack UUID");
                    models.put(model.id(), model);
                } catch (IOException | RuntimeException invalid) {
                    warn.accept(path.getFileName() + ": " + invalid.getMessage());
                }
            }
        }
        if (!models.containsKey(selected)) {
            if (!models.containsKey("standard")) throw new IllegalArgumentException("Unavailable default-model " + selected);
            warn.accept("Unavailable default-model " + selected + ", using standard");
            selected = "standard";
        }
        if (!config.containsKey("max-speed") || !config.containsKey("default-model")) {
            String nl = source.contains("\r\n") ? "\r\n" : "\n";
            String updated = source.replace("# 展示車廂的最高速（每刻前進的格數；0.7 約 50 km/h，上限 1.2 約 86 km/h）。駕駛用前進、後退鍵控制快慢。", "# 全服列車速限，單位 km/h（1–80）。")
                    .replace("# 展示車廂每刻前進的格數，20 TPS 時最高 80 km/h。", "# 全服列車速限，單位 km/h（1–80）。");
            if (!config.containsKey("max-speed")) {
                var legacy = Pattern.compile("(?m)^car-speed[ \\t]*:[^\\r\\n]*").matcher(updated);
                if (legacy.find()) {
                    int comment = legacy.group().indexOf('#');
                    updated = legacy.replaceFirst(java.util.regex.Matcher.quoteReplacement("max-speed: 80"
                            + (comment < 0 ? "" : " " + legacy.group().substring(comment))));
                }
                else updated += nl + "max-speed: 80" + nl;
            }
            if (!config.containsKey("default-model")) updated += nl + "default-model: standard" + nl;
            var check = parse(updated);
            if (!check.containsKey("max-speed") || !check.containsKey("default-model"))
                throw new IOException("Unsupported config.yml layout");
            Path temp = Files.createTempFile(folder, "speed-", ".tmp");
            try {
                Files.writeString(temp, updated);
                if (!source.equals(Files.readString(file))) throw new IOException("config.yml changed");
                Files.copy(file, Files.createTempFile(folder, "config-before-models-", ".bak"), StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(temp); }
        }
        return new TrainModels(maximum, selected, Collections.unmodifiableMap(models));
    }
}
