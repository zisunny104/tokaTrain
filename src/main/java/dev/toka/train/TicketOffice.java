package dev.toka.train;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Sells ride tickets so that nobody pays twice and nobody pays for nothing. A purchase is written down, then paid, then
 * the ticket is given in one write. A purchase left open (a stop, a failed write, an unclear answer) is never charged
 * again: it is paid back when money had left the wallet, and forgotten when it had not. Server thread only.
 */
final class TicketOffice {
    /** The wallet; both calls may complete on any thread. */
    interface Payments {
        /** Takes the price once per operation; the result is {@code OK} or the status of the economy. */
        CompletionStage<String> charge(UUID player, String currency, long price, String operation);

        /** Pays back the charge of an operation once: {@code OK}, {@link #NOT_CHARGED} or a status to try again later. */
        CompletionStage<String> refund(UUID player, String operation);
    }

    static final String OK = "OK", NOT_CHARGED = "NOT_CHARGED";

    /** How a purchase ended. */
    enum Outcome {
        BOUGHT,
        /** Another purchase of the player is still being paid. */
        BUSY,
        /** The player holds as many tickets as allowed. */
        TOO_MANY,
        /** The wallet did not have the price; nothing was paid. */
        NO_MONEY,
        /** Nothing was paid. */
        FAILED,
        /** Paid, the ticket could not be saved, and the money is back. */
        REFUNDED,
        /** It is not known whether money left the wallet; it is paid back later if it did. */
        UNSETTLED
    }

    private final TicketStore store;
    private final Payments payments;
    private final Executor serverThread;
    private final LongSupplier millis;
    private final Supplier<String> operations;
    private final Consumer<String> log;
    /** Purchases being worked on, which {@link #recover} leaves alone. */
    private final Set<String> working = new HashSet<>();
    private final Set<UUID> buying = new HashSet<>();

    TicketOffice(TicketStore store, Payments payments, Executor serverThread, LongSupplier millis, Supplier<String> operations,
                 Consumer<String> log) {
        this.store = store;
        this.payments = payments;
        this.serverThread = serverThread;
        this.millis = millis;
        this.operations = operations;
        this.log = log;
    }

    /**
     * Buys one ticket.
     *
     * @param lasts   milliseconds the ticket is good for
     * @param maximum most tickets a player may hold
     * @return completes on the server thread once payment and saving are settled
     */
    CompletionStage<Outcome> buy(UUID player, String currency, long price, long lasts, int maximum) {
        if (buying.contains(player)) return ended(Outcome.BUSY);
        if (!store.usable() || price <= 0) return ended(Outcome.FAILED);
        if (store.count(player, millis.getAsLong()) >= maximum) return ended(Outcome.TOO_MANY);
        String operation = operations.get();
        try {
            store.begin(operation, new TicketStore.Pending(player, currency, price));
        } catch (IOException failure) {
            log.accept("ticket purchase not started: " + failure);
            return ended(Outcome.FAILED);
        }
        buying.add(player);
        working.add(operation);
        var done = new CompletableFuture<Outcome>();
        call(() -> payments.charge(player, currency, price, operation), (status, failure) -> {
            if (failure != null) {
                log.accept("ticket payment unclear, " + operation + ": " + failure);
                finish(player, operation, done, Outcome.UNSETTLED);
            } else if (!status.equals(OK)) {
                forget(operation);
                finish(player, operation, done, status.equals("INSUFFICIENT_FUNDS") ? Outcome.NO_MONEY : Outcome.FAILED);
            } else {
                try {
                    long now = millis.getAsLong();
                    store.grant(operation, now + lasts, now);
                    finish(player, operation, done, Outcome.BOUGHT);
                } catch (IOException unsaved) {
                    log.accept("ticket not saved, paying back " + operation + ": " + unsaved);
                    call(() -> payments.refund(player, operation), (back, refused) -> {
                        boolean repaid = refused == null && (back.equals(OK) || back.equals(NOT_CHARGED));
                        if (repaid) forget(operation);
                        else log.accept("ticket refund waits, " + operation + ": " + (refused == null ? back : refused));
                        finish(player, operation, done, repaid ? Outcome.REFUNDED : Outcome.UNSETTLED);
                    });
                }
            }
        });
        return done;
    }

    /** Settles the purchases left open: pays back what was paid and forgets the rest. Safe to call again and again. */
    void recover() {
        if (!store.usable()) return;
        for (Map.Entry<String, TicketStore.Pending> entry : Map.copyOf(store.pending()).entrySet()) {
            String operation = entry.getKey();
            if (!working.add(operation)) continue;
            call(() -> payments.refund(entry.getValue().player(), operation), (status, failure) -> {
                if (failure == null && (status.equals(OK) || status.equals(NOT_CHARGED))) {
                    forget(operation);
                    if (status.equals(OK)) log.accept("unfinished ticket purchase paid back, " + operation + " " + entry.getValue());
                } else log.accept("ticket purchase still open, " + operation + ": " + (failure == null ? status : failure));
                working.remove(operation);
            });
        }
    }

    /** Runs a call to the wallet and brings its answer back to the server thread. */
    private void call(Supplier<CompletionStage<String>> wallet, java.util.function.BiConsumer<String, Throwable> answer) {
        CompletionStage<String> stage;
        try {
            stage = wallet.get();
        } catch (RuntimeException failure) {
            stage = CompletableFuture.failedFuture(failure);
        }
        stage.whenComplete((status, failure) -> serverThread.execute(() -> answer.accept(status, failure)));
    }

    /** When this write fails the purchase stays open, and recovery finds it settled. */
    private void forget(String operation) {
        try {
            store.drop(operation);
        } catch (IOException failure) {
            log.accept("ticket purchase not closed, " + operation + ": " + failure);
        }
    }

    private void finish(UUID player, String operation, CompletableFuture<Outcome> done, Outcome outcome) {
        working.remove(operation);
        buying.remove(player);
        done.complete(outcome);
    }

    private static CompletionStage<Outcome> ended(Outcome outcome) {
        return CompletableFuture.completedFuture(outcome);
    }
}
