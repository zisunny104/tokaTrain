package dev.toka.train;

import cn.nukkit.plugin.Plugin;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Reading from tokaEconomy, reached by reflection so that the trains load without it. */
final class Wallet implements TicketOffice.Payments {
    private static final String SOURCE = "tokaTrain";
    private final Main plugin;

    Wallet(Main plugin) {
        this.plugin = plugin;
    }

    boolean present() {
        Plugin economy = plugin.getServer().getPluginManager().getPlugin("tokaEconomy");
        return economy != null && economy.isEnabled();
    }

    private Class<?> api(String name) throws ClassNotFoundException {
        Plugin economy = plugin.getServer().getPluginManager().getPlugin("tokaEconomy");
        return Class.forName("dev.toka.economy." + name, true, economy.getClass().getClassLoader());
    }

    /** The balance of the currency of the fare, or null when it cannot be read. */
    Long balance(UUID player, String currency) {
        if (!present()) return null;
        try {
            Object result = api("Economy").getMethod("balance", UUID.class, String.class).invoke(null, player, currency);
            return (Boolean) result.getClass().getMethod("ok").invoke(result)
                    ? (Long) result.getClass().getMethod("balance").invoke(result) : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            plugin.getLogger().warning("wallet: " + failure);
            return null;
        }
    }

    /** The name of the currency in the language of the server. */
    String name(String currency) {
        if (!present()) return currency;
        try {
            return (String) api("Economy").getMethod("currencyName", String.class, String.class).invoke(null, currency, plugin.language());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return currency;
        }
    }

    @Override
    public CompletionStage<String> charge(UUID player, String currency, long price, String operation) {
        if (!present()) return CompletableFuture.completedFuture("UNAVAILABLE");
        try {
            Class<?> cause = api("Cause");
            Object future = api("Economy").getMethod("withdrawOnce", UUID.class, String.class, long.class, cause, String.class)
                    .invoke(null, player, currency, price, cause(cause, "train-ticket"), operation);
            return status((CompletionStage<?>) future);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public CompletionStage<String> refund(UUID player, String operation) {
        if (!present()) return CompletableFuture.completedFuture("UNAVAILABLE");
        try {
            Class<?> cause = api("Cause");
            Object future = api("Economy").getMethod("refundWithdrawalOnce", UUID.class, cause, String.class, cause)
                    .invoke(null, player, cause(cause, "train-ticket"), operation, cause(cause, "train-refund"));
            // The economy says with a failure that there never was such a withdrawal.
            return status((CompletionStage<?>) future).exceptionallyCompose(failure -> noReceipt(failure)
                    ? CompletableFuture.completedFuture(TicketOffice.NOT_CHARGED) : CompletableFuture.failedFuture(failure));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    static boolean noReceipt(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause())
            if (cause instanceof IllegalArgumentException && String.valueOf(cause.getMessage()).startsWith("No matching withdrawal receipt"))
                return true;
        return false;
    }

    private static Object cause(Class<?> type, String reason) throws ReflectiveOperationException {
        return type.getMethod("of", String.class, String.class).invoke(null, reason, SOURCE);
    }

    private static CompletionStage<String> status(CompletionStage<?> result) {
        return result.thenApply(value -> {
            try {
                return String.valueOf(value.getClass().getMethod("status").invoke(value));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        });
    }
}
