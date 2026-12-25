package dev.toka.train;

import cn.nukkit.plugin.Plugin;

import java.util.UUID;

/** Reading from tokaEconomy, reached by reflection so that the trains load without it. */
final class Wallet {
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
}
