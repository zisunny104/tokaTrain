package dev.toka.train;

import cn.nukkit.resourcepacks.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;

final class TrainPacks {
    private TrainPacks() {}

    static void install(Path root, String speed) throws IOException {
        Path packs = Files.createDirectories(root.resolve("trains"));
        Path legacy = root.resolve("models");
        if (Files.isDirectory(legacy)) {
            try (var files = Files.newDirectoryStream(legacy, "*.yml")) {
                for (Path path : files) {
                    String id = path.getFileName().toString().replaceFirst("\\.yml$", "");
                    if (!id.matches("[a-z][a-z0-9_-]{0,31}")) continue;
                    Path dest = packs.resolve(id);
                    if (Files.exists(dest.resolve("train.yml"))) continue;
                    Files.createDirectories(dest);
                    Files.copy(path, dest.resolve("train.yml"));
                }
            }
        }
        Path standard = Files.createDirectories(packs.resolve("standard"));
        for (String file : List.of("train.yml", "seats.yml", "doors.yml")) {
            Path target = standard.resolve(file);
            if (Files.exists(target)) continue;
            try (InputStream input = TrainPacks.class.getResourceAsStream("/trains/standard/" + file)) {
                if (input == null) throw new IOException("Missing bundled " + file);
                String content = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                if (file.equals("train.yml")) content = content.replace("max-speed: 80", "max-speed: " + speed);
                Files.writeString(target, content, StandardOpenOption.CREATE_NEW);
            }
        }
    }

    static void extract(Path root, File jar) throws IOException {
        String prefix = "trains/standard/resource_pack/";
        Path dest = root.resolve(prefix).normalize();
        try (ZipFile zip = new ZipFile(jar)) {
            // An installed standard pack stays, unless it is our own and older than the one in this jar.
            if (Files.exists(dest) && !outdated(zip, prefix + "manifest.json", dest.resolve("manifest.json"))) return;
            Files.createDirectories(dest.getParent());
            Path stage = Files.createTempDirectory(dest.getParent(), ".pack-");
            for (var entry : Collections.list(zip.entries())) {
                if (entry.isDirectory() || !entry.getName().startsWith(prefix)) continue;
                Path file = stage.resolve(entry.getName().substring(prefix.length())).normalize();
                if (!file.startsWith(stage)) throw new IOException("Invalid resource path");
                Files.createDirectories(file.getParent());
                try (var input = zip.getInputStream(entry)) { Files.copy(input, file); }
            }
            if (!Files.isRegularFile(stage.resolve("manifest.json"))) throw new IOException("Missing standard manifest");
            if (Files.exists(dest)) {
                // Only the last one is kept aside.
                Path previous = dest.resolveSibling(dest.getFileName() + ".previous");
                if (Files.exists(previous))
                    try (var walk = Files.walk(previous)) {
                        for (Path file : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
                    }
                Files.move(dest, previous);
            }
            Files.move(stage, dest, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    private static boolean outdated(ZipFile zip, String bundled, Path installed) throws IOException {
        var entry = zip.getEntry(bundled);
        if (entry == null || !Files.isRegularFile(installed)) return false;
        String ours;
        try (var input = zip.getInputStream(entry)) { ours = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); }
        String theirs = Files.readString(installed);
        return header(theirs, "uuid").equals(header(ours, "uuid")) && Arrays.compare(version(theirs), version(ours)) < 0;
    }

    /** The first value of a key in a manifest, which is the header's. */
    private static String header(String manifest, String key) {
        var found = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(\\[[^\\]]*\\]|\"[^\"]*\")").matcher(manifest);
        return found.find() ? found.group(1).replaceAll("\\s", "") : "";
    }

    /** A manifest version, which may start with a zero, as its three numbers. */
    private static int[] version(String manifest) {
        return Arrays.stream(header(manifest, "version").split("\\D+")).filter(part -> !part.isEmpty())
                .mapToInt(Integer::parseInt).toArray();
    }

    static Path archive(Path resources, Path cache) throws IOException {
        Files.createDirectories(cache);
        Path temp = Files.createTempFile(cache, "train-", ".tmp");
        Path result = cache.resolve(resources.getParent().getFileName() + ".zip");
        try {
            try (var out = new ZipOutputStream(Files.newOutputStream(temp)); var walk = Files.walk(resources)) {
                for (Path file : walk.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                    var entry = new ZipEntry(resources.relativize(file).toString().replace('\\', '/'));
                    entry.setTime(0);
                    out.putNextEntry(entry);
                    Files.copy(file, out);
                    out.closeEntry();
                }
            }
            Files.move(temp, result, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return result;
        } finally { Files.deleteIfExists(temp); }
    }

    static void register(Path root, TrainModels models, ResourcePackManager manager, Consumer<String> warn) {
        List<ResourcePack> packs = new ArrayList<>();
        Set<UUID> ids = new HashSet<>();
        for (String id : models.entries().keySet()) {
            Path resources = root.resolve("trains").resolve(id).resolve("resource_pack");
            if (!Files.isDirectory(resources)) continue;
            try {
                var pack = new ZippedResourcePack(archive(resources, root.resolve("pack-cache")).toFile());
                if (manager.getPackById(pack.getPackId()) != null || !ids.add(pack.getPackId()))
                    throw new IOException("Duplicate resource UUID " + pack.getPackId());
                packs.add(pack);
            } catch (IOException | RuntimeException e) {
                warn.accept(id + ": " + e.getMessage());
            }
        }
        if (!packs.isEmpty()) {
            manager.registerPackLoader(() -> List.copyOf(packs));
            manager.reloadPacks();
        }
    }
}
