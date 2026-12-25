package dev.toka.train;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The ride tickets of the players, and the purchases whose payment is not settled yet, in {@code tickets.yml}. Each ticket
 * is one ride and runs out at its own time. Every change is written before it counts: when the file cannot be written,
 * nothing changes. A file that cannot be read is never overwritten.
 */
final class TicketStore {
    /** A purchase begun and not settled: the money may or may not have left the wallet. */
    record Pending(UUID player, String currency, long price) {}

    private final Path file;
    /** The times the tickets of each player run out, in milliseconds. */
    private Map<UUID, List<Long>> tickets = new TreeMap<>();
    private Map<String, Pending> pending = new LinkedHashMap<>();
    private boolean usable = true;

    TicketStore(Path file) {
        this.file = file;
    }

    /** Reads the file; on failure the store is unusable and refuses every change. */
    void load() throws IOException {
        usable = false;
        var read = new TreeMap<UUID, List<Long>>();
        var open = new LinkedHashMap<String, Pending>();
        if (Files.exists(file)) {
            try {
                var options = new LoaderOptions();
                options.setAllowDuplicateKeys(false);
                Map<?, ?> root = map(new Yaml(new SafeConstructor(options)).load(Files.readString(file, StandardCharsets.UTF_8)));
                for (var entry : map(root.get("tickets")).entrySet()) {
                    var times = new ArrayList<Long>();
                    for (Object time : (List<?>) entry.getValue()) times.add(((Number) time).longValue());
                    read.put(UUID.fromString(String.valueOf(entry.getKey())), times);
                }
                for (var entry : map(root.get("pending")).entrySet()) {
                    Map<?, ?> one = map(entry.getValue());
                    open.put(String.valueOf(entry.getKey()), new Pending(UUID.fromString(String.valueOf(one.get("player"))),
                            String.valueOf(one.get("currency")), ((Number) one.get("price")).longValue()));
                }
            } catch (RuntimeException wrong) {
                throw new IOException("tickets.yml: " + wrong.getMessage(), wrong);
            }
        }
        tickets = read;
        pending = open;
        usable = true;
    }

    private static Map<?, ?> map(Object value) {
        if (value == null) return Map.of();
        return (Map<?, ?>) value;
    }

    boolean usable() {
        return usable;
    }

    /** How many tickets of the player have not run out. */
    int count(UUID player, long now) {
        return (int) tickets.getOrDefault(player, List.of()).stream().filter(time -> time > now).count();
    }

    /**
     * Takes the ticket that runs out first.
     *
     * @return how many are left, or -1 when the player has none
     */
    int use(UUID player, long now) throws IOException {
        if (count(player, now) == 0) return -1;
        var left = new ArrayList<>(tickets.get(player));
        left.removeIf(time -> time <= now);
        left.remove(Collections.min(left));
        var next = new TreeMap<>(tickets);
        if (left.isEmpty()) next.remove(player);
        else next.put(player, left);
        save(next, pending);
        return left.size();
    }

    /** Notes a purchase before any money moves. */
    void begin(String operation, Pending purchase) throws IOException {
        var next = new LinkedHashMap<>(pending);
        next.put(operation, purchase);
        save(tickets, next);
    }

    /** Gives the ticket of a paid purchase and closes the purchase, both in one write. */
    void grant(String operation, long expires, long now) throws IOException {
        Pending purchase = pending.get(operation);
        if (purchase == null) throw new IOException("Unknown purchase " + operation);
        var times = new ArrayList<>(tickets.getOrDefault(purchase.player(), List.of()));
        times.removeIf(time -> time <= now);
        times.add(expires);
        var next = new TreeMap<>(tickets);
        next.put(purchase.player(), times);
        var open = new LinkedHashMap<>(pending);
        open.remove(operation);
        save(next, open);
    }

    /** Closes a purchase without a ticket: nothing was paid, or it was paid back. */
    void drop(String operation) throws IOException {
        if (!pending.containsKey(operation)) return;
        var open = new LinkedHashMap<>(pending);
        open.remove(operation);
        save(tickets, open);
    }

    Map<String, Pending> pending() {
        return Collections.unmodifiableMap(pending);
    }

    private void save(Map<UUID, List<Long>> nextTickets, Map<String, Pending> nextPending) throws IOException {
        if (!usable) throw new IOException("tickets.yml could not be read; it is not overwritten");
        var owned = new LinkedHashMap<String, Object>();
        nextTickets.forEach((player, times) -> owned.put(player.toString(), new ArrayList<>(times)));
        var open = new LinkedHashMap<String, Object>();
        nextPending.forEach((operation, one) -> {
            var values = new LinkedHashMap<String, Object>();
            values.put("player", one.player().toString());
            values.put("currency", one.currency());
            values.put("price", one.price());
            open.put(operation, values);
        });
        var root = new LinkedHashMap<String, Object>();
        root.put("tickets", owned);
        root.put("pending", open);
        var options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        NpcSettings.write(file, new Yaml(options).dump(root));
        tickets = new TreeMap<>(nextTickets);
        pending = new LinkedHashMap<>(nextPending);
    }
}
