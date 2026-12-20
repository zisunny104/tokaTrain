package dev.toka.train;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

final class FareConfig {
    record Snapshot(String source, long price, String currency) {}
    static final class Changed extends IOException {}
    private FareConfig() {}

    static Snapshot read(Path path) throws IOException { return parse(Files.readString(path, StandardCharsets.UTF_8)); }

    private static Snapshot parse(String source) {
        var options = new LoaderOptions(); options.setAllowDuplicateKeys(false);
        Object document = new Yaml(new SafeConstructor(options)).load(source);
        if (!(document instanceof Map<?, ?> root)) throw new IllegalArgumentException("Invalid configuration");
        Object section = root.get("fare");
        Map<?, ?> fare = section == null ? Map.of() : section instanceof Map<?, ?> map ? map : null;
        if (fare == null) throw new IllegalArgumentException("Invalid fare section");
        Object price = fare.containsKey("price") ? fare.get("price") : 5;
        Object currency = fare.containsKey("currency") ? fare.get("currency") : "money";
        return new Snapshot(source, Long.parseLong(String.valueOf(price)), String.valueOf(currency));
    }

    static void validate(long price, String currency) {
        if (price < 0 || currency == null || !currency.matches("[a-z0-9]{2,16}"))
            throw new IllegalArgumentException("Invalid fare");
    }

    static String update(Snapshot expected, long price, String currency) {
        validate(price, currency);
        String source = expected.source(), newline = source.contains("\r\n") ? "\r\n" : "\n";
        Matcher header = Pattern.compile("(?m)^fare[ \\t]*:[ \\t]*(?:#[^\\r\\n]*)?(?:\\r?\\n|$)").matcher(source);
        String result;
        if (!header.find()) {
            var options = new LoaderOptions(); options.setAllowDuplicateKeys(false);
            Map<?, ?> root = new Yaml(new SafeConstructor(options)).load(source);
            if (root.containsKey("fare")) throw new IllegalArgumentException("Unsupported fare layout");
            result = source + (source.endsWith("\n") ? "" : newline) + "fare:" + newline
                    + "  price: " + price + newline + "  currency: '" + currency + "'" + newline;
        } else {
            int start = header.end();
            if (header.find()) throw new IllegalArgumentException("Duplicate fare section");
            Matcher next = Pattern.compile("(?m)^[^\\s#][^\\r\\n]*:").matcher(source);
            int end = next.find(start) ? next.start() : source.length();
            String block = source.substring(start, end);
            Matcher indentation = Pattern.compile("(?m)^( +)[^ #\\r\\n][^:\\r\\n]*:").matcher(block);
            String indent = indentation.find() ? indentation.group(1) : "  ";
            block = field(block, indent, "price", Long.toString(price), newline);
            block = field(block, indent, "currency", "'" + currency + "'", newline);
            String separator = start > 0 && source.charAt(start - 1) != '\n' ? newline : "";
            result = source.substring(0, start) + separator + block + source.substring(end);
        }
        Snapshot checked = parse(result);
        if (checked.price() != price || !checked.currency().equals(currency)) throw new IllegalArgumentException("Fare readback differs");
        return result;
    }

    private static String field(String block, String indent, String key, String value, String newline) {
        Matcher field = Pattern.compile("(?m)^(" + Pattern.quote(indent + key) + "[ \\t]*:[ \\t]*)([^\\r\\n]*)(\\r?)$").matcher(block);
        if (!field.find()) return block + (block.isEmpty() || block.endsWith("\n") ? "" : newline) + indent + key + ": " + value + newline;
        int start = field.start(), end = field.end();
        String prefix = field.group(1), previous = field.group(2), carriage = field.group(3);
        int comment = previous.indexOf('#');
        String suffix = comment < 0 ? "" : " " + previous.substring(comment);
        if (field.find()) throw new IllegalArgumentException("Duplicate fare field");
        return block.substring(0, start) + prefix + value + suffix + carriage + block.substring(end);
    }

    static void save(Path path, Snapshot expected, long price, String currency) throws IOException {
        String next = update(expected, price, currency);
        if (!Files.readString(path, StandardCharsets.UTF_8).equals(expected.source())) throw new Changed();
        Path temporary = Files.createTempFile(path.toAbsolutePath().getParent(), "fare-", ".tmp");
        try {
            Files.writeString(temporary, next, StandardCharsets.UTF_8);
            if (!Files.readString(path, StandardCharsets.UTF_8).equals(expected.source())) throw new Changed();
            try { Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }
}
