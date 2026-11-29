package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.inventory.InventoryTransactionEvent;
import cn.nukkit.event.player.PlayerDropItemEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerItemConsumeEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.item.Item;
import cn.nukkit.item.ItemID;
import cn.nukkit.network.protocol.InventorySlotPacket;
import cn.nukkit.network.protocol.types.ContainerIds;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the driver sees in the hotbar: one item named after what each slot does. Only the screen of the driver is told;
 * the inventory on the server is never changed, so nothing can be lost, whatever happens. While the items are shown the
 * driver cannot use, drop or move items, since the real one under the picture would be the one acted on.
 */
final class DriverHotbar implements Listener {
    /** Slots 1 to 9 in order; the first changes with what the train is doing, the eighth is left as it is. */
    private static final String[] NAMES = {"go", "brake", "neutral", "power", "left", "right", "desk", null, "emergency"};
    private static final int[][] ITEMS = {{0, 0}, {35, 4}, {35, 0}, {35, 5}, {ItemID.WOODEN_DOOR, 0}, {ItemID.SPRUCE_DOOR, 0}, {ItemID.COMPASS, 0}, null, {152, 0}};

    private final Main plugin;
    private final Set<Player> shown = new HashSet<>();

    DriverHotbar(Main plugin) {
        this.plugin = plugin;
    }

    private static boolean drives(Player player) {
        return player.isOnline() && player.riding instanceof CarSeat seat && !seat.closed && seat.driver;
    }

    /** Shows the items, again if need be: the server sends the real ones now and then. */
    void show(Player player) {
        if (!plugin.getConfig().getBoolean("driver-hotbar-items", true) || !drives(player)) return;
        shown.add(player);
        String go = ((CarSeat) player.riding).car.goAction();
        for (int slot = 0; slot < NAMES.length; slot++) {
            if (NAMES[slot] == null) continue;
            boolean first = slot == 0;
            int id = !first ? ITEMS[slot][0] : go.equals("stop") ? ItemID.CLOCK : go.equals("turn") ? ItemID.ARROW : ItemID.EMERALD;
            Item item = Item.get(id, ITEMS[slot][1], 1);
            item.setCustomName(plugin.text("slot." + (first ? go : NAMES[slot])));
            var packet = new InventorySlotPacket();
            packet.inventoryId = ContainerIds.INVENTORY;
            packet.slot = slot;
            packet.item = item;
            player.dataPacket(packet);
        }
    }

    /** The same, after whatever is being handled now has had its say. */
    void showSoon(Player player) {
        if (plugin.isEnabled()) plugin.getServer().getScheduler().scheduleDelayedTask(plugin, () -> show(player), 1);
    }

    /** Gives the real hotbar back. */
    void restore(Player player) {
        if (shown.remove(player) && player.isOnline()) player.getInventory().sendContents(player);
    }

    void tick() {
        for (Player player : List.copyOf(shown)) {
            if (drives(player)) show(player);
            else restore(player);
        }
    }

    void restoreAll() {
        List.copyOf(shown).forEach(this::restore);
    }

    private void keep(Player player, cn.nukkit.event.Cancellable event) {
        if (!shown.contains(player)) return;
        if (!drives(player)) {
            restore(player);
            return;
        }
        event.setCancelled();
        showSoon(player);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        keep(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsume(PlayerItemConsumeEvent event) {
        keep(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        keep(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(InventoryTransactionEvent event) {
        keep(event.getTransaction().getSource(), event);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        shown.remove(event.getPlayer());
    }
}
