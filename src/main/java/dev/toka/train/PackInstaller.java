package dev.toka.train;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import java.security.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class PackInstaller {
    private PackInstaller() {}

    record Identity(String id, UUID uuid, Runtime.Version version) {}

    static Identity identity(String id, Map<?,?> data) {
        if (!id.matches("[a-z][a-z0-9_-]{0,31}") || data.containsKey("id") && !id.equals(data.get("id")))
            throw new IllegalArgumentException("Invalid train ID " + id);
        if (data.containsKey("format") && !"1".equals(String.valueOf(data.get("format"))))
            throw new IllegalArgumentException("Unsupported train format");
        String version = data.containsKey("version") ? String.valueOf(data.get("version")) : "1.0.0";
        if (!version.matches("[1-9][0-9]{0,5}(\\.([1-9][0-9]{0,5}|0)){2}"))
            throw new IllegalArgumentException("Invalid version " + version);
        UUID uuid = UUID.nameUUIDFromBytes(("tokaTrain:" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (data.containsKey("uuid")) {
            String value = String.valueOf(data.get("uuid"));
            uuid = UUID.fromString(value);
            if (!uuid.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException("Invalid UUID");
        }
        return new Identity(id, uuid, Runtime.Version.parse(version.replaceFirst("(\\.0)+$", "")));
    }

    static void startup(Path root, Consumer<String> warn) throws IOException {
        Path trains = Files.createDirectories(root.resolve("trains"));
        for (String id : List.of("trackcheck","catenary")) try (var bundled = PackInstaller.class.getResourceAsStream("/bundled/"+id+".zip")) {
            if (bundled != null)
                install(trains, bundled);
        } catch (Exception e) { warn.accept(id+": " + e.getMessage()); }
        try (var files = Files.newDirectoryStream(trains, "*.zip")) {
            for (Path file : files) {
                if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) continue;
                try (var input = Files.newInputStream(file)) { install(trains, input); }
                catch (Exception e) { warn.accept(file.getFileName() + ": " + e.getMessage()); }
            }
        }
    }

    private static String digest(Path dir) throws IOException {
        MessageDigest md;
        try { md = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        try (var files = Files.walk(dir)) {
            for (var path : files.sorted().toList()) {
                if (Files.isSymbolicLink(path)) throw new IOException("Linked file");
                if (Files.isDirectory(path) || path.equals(dir.resolve(".installed"))) continue;
                md.update(dir.relativize(path).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                md.update((byte) 0);
                md.update(java.nio.ByteBuffer.allocate(8).putLong(Files.size(path)).array());
                try (var in = new DigestInputStream(Files.newInputStream(path), md)) { in.transferTo(OutputStream.nullOutputStream()); }
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    static void install(Path trains, InputStream input) throws IOException {
        Path stage = Files.createTempDirectory(trains.getParent(), ".install-");
        try {
            Path folder = null;
            try (var zip = new ZipInputStream(input)) {
                int count = 0, total = 0;
                byte[] buffer = new byte[16384];
                for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                    String name = e.getName();
                    if (++count > 1024 || !name.matches("[a-z][a-z0-9_-]{0,31}/[a-zA-Z0-9_./ -]*")
                            || name.contains("..") || name.contains("//")) throw new IOException("Invalid entry " + name);
                    Path target = stage.resolve(name).normalize();
                    if (folder == null) folder = stage.resolve(name.substring(0,name.indexOf('/')));
                    if (!target.startsWith(folder) || target.equals(folder.resolve(".installed"))) throw new IOException("Invalid structure");
                    if (e.isDirectory()) {
                        if (zip.read() != -1) throw new IOException("Invalid directory");
                        continue;
                    }
                    Files.createDirectories(target.getParent());
                    try (var out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                        for (int n; (n = zip.read(buffer)) != -1;) {
                            if ((total += n) > 32 * 1024 * 1024) throw new IOException("Pack exceeds 32 MiB");
                            out.write(buffer, 0, n);
                        }
                    }
                }
            }
            if (folder == null) throw new IOException("Empty ZIP");
            Path spec = folder.resolve("train.yml");
            if (!TrainModels.parse(Files.readString(spec)).keySet().containsAll(List.of("id","uuid","version","format")))
                throw new IOException("Missing pack identity");
            var incoming = TrainModels.read(spec).identity();
            Path dest = trains.resolve(incoming.id());
            if (Files.isSymbolicLink(dest)) throw new IOException("Linked destination");
            try (var existing = Files.newDirectoryStream(trains, Files::isDirectory)) {
                for (var dir : existing) {
                    if (dir.equals(dest) || !Files.isRegularFile(dir.resolve("train.yml"))) continue;
                    var other = identity(dir.getFileName().toString(), TrainModels.parse(Files.readString(dir.resolve("train.yml"))));
                    if (other.uuid().equals(incoming.uuid())) throw new IOException("UUID already installed as " + other.id());
                }
            }
            Path previous = null;
            if (Files.exists(dest)) {
                var current = TrainModels.read(dest.resolve("train.yml")).identity();
                if (!current.uuid().equals(incoming.uuid())) throw new IOException("ID belongs to another UUID");
                if (current.version().compareTo(incoming.version()) >= 0) return;
                Path stamp = dest.resolve(".installed");
                if (!Files.isRegularFile(stamp, NOFOLLOW_LINKS) || !digest(dest).equals(Files.readString(stamp)))
                    throw new IOException("Locally edited pack retained");
                previous = Files.createTempDirectory(Files.createDirectories(trains.getParent().resolve("pack-backups")),
                        incoming.id()+"-").resolve(incoming.id());
            }
            Files.writeString(folder.resolve(".installed"),digest(folder), StandardOpenOption.CREATE_NEW);
            if (previous != null) Files.move(dest, previous, StandardCopyOption.ATOMIC_MOVE);
            try { Files.move(folder, dest, StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException e) {
                if (previous != null) Files.move(previous, dest, StandardCopyOption.ATOMIC_MOVE);
                throw e;
            }
        } finally {
            try (var paths = Files.walk(stage)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }
}
