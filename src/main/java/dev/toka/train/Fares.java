package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.entity.EntityVehicleEnterEvent;

/**
 * The fare, taken from the wallet (the city pass shows it) when a player boards, once for each train. Ride tickets can
 * later be checked here before money is taken. Without tokaEconomy riding is free.
 */
final class Fares implements Listener {
    private final Main plugin;

    Fares(Main plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBoard(EntityVehicleEnterEvent event) {
        if (!(event.getVehicle() instanceof TrainCart cart) || !(event.getEntity() instanceof Player player)) return;
        long price = plugin.getConfig().getLong("fare.price", 5);
        if (price <= 0 || player.hasPermission("tokatrain.free") || cart.paid.contains(player.getUniqueId())) return;
        var economy = plugin.getServer().getPluginManager().getPlugin("tokaEconomy");
        if (economy == null || !economy.isEnabled()) return;
        String currency = plugin.getConfig().getString("fare.currency", "money");
        try {
            ClassLoader loader = economy.getClass().getClassLoader();
            Class<?> api = Class.forName("dev.toka.economy.Economy", true, loader);
            Class<?> cause = Class.forName("dev.toka.economy.Cause", true, loader);
            Object why = cause.getMethod("of", String.class, String.class).invoke(null, "train-fare", "tokaTrain");
            Object result = api.getMethod("withdraw", Player.class, String.class, long.class, cause).invoke(null, player, currency, price, why);
            String name = (String) api.getMethod("currencyName", String.class, String.class).invoke(null, currency, plugin.language());
            if ((Boolean) result.getClass().getMethod("ok").invoke(result)) {
                cart.paid.add(player.getUniqueId());
                plugin.tell(player, "fare.paid", price, name, result.getClass().getMethod("balance").invoke(result));
            } else {
                event.setCancelled();
                plugin.tell(player, "fare.refused", price, name);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // Nobody rides for free by accident, and nobody pays twice: boarding is refused and the cause is logged.
            event.setCancelled();
            plugin.getLogger().warning("fare: " + failure);
            plugin.tell(player, "fare.unavailable");
        }
    }
}
