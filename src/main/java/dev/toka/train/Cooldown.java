package dev.toka.train;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/** How long each player has to wait before the same thing can be asked for again; forgotten on a restart. */
final class Cooldown {
    private final Map<UUID, Long> until = new HashMap<>();
    private final LongSupplier millis;

    Cooldown(LongSupplier millis) {
        this.millis = millis;
    }

    /** Whole seconds left, rounded up; 0 when the player may go on. */
    long left(UUID player) {
        long left = until.getOrDefault(player, 0L) - millis.getAsLong();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    void start(UUID player, long seconds) {
        long now = millis.getAsLong();
        until.values().removeIf(end -> end <= now);
        if (seconds > 0) until.put(player, now + seconds * 1000);
    }
}
