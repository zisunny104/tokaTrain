package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.event.entity.EntityVehicleEnterEvent;
import cn.nukkit.plugin.Plugin;
import cn.nukkit.plugin.PluginManager;
import cn.nukkit.Server;
import cn.nukkit.utils.Config;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.HashSet;
import java.util.UUID;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** The order in which a ride is paid for. */
public class FaresTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private final Main plugin = mock(Main.class);
    private final Player player = mock(Player.class);
    private final TrainCart cart = mock(TrainCart.class);
    private final UUID id = UUID.randomUUID();

    private TicketStore storeWithOneTicket() throws IOException {
        var tickets = new TicketStore(folder.getRoot().toPath().resolve("tickets.yml"));
        tickets.load();
        tickets.begin("op", new TicketStore.Pending(id, "money", 5));
        tickets.grant("op", System.currentTimeMillis() + 60_000, System.currentTimeMillis());
        return tickets;
    }

    private void board(TicketStore tickets, boolean free) {
        var config = mock(Config.class);
        when(config.getLong("fare.price", 5)).thenReturn(5L);
        when(plugin.getConfig()).thenReturn(config);
        var server = mock(Server.class);
        var plugins = mock(PluginManager.class);
        var economy = mock(Plugin.class);
        when(economy.isEnabled()).thenReturn(true);
        when(plugins.getPlugin("tokaEconomy")).thenReturn(economy);
        when(server.getPluginManager()).thenReturn(plugins);
        when(plugin.getServer()).thenReturn(server);
        when(player.getUniqueId()).thenReturn(id);
        when(player.hasPermission("tokatrain.free")).thenReturn(free);
        var event = mock(EntityVehicleEnterEvent.class);
        when(event.getVehicle()).thenReturn(cart);
        when(event.getEntity()).thenReturn(player);
        new Fares(plugin, tickets).onBoard(event);
        verify(event, never()).setCancelled();
    }

    @Test public void aTicketPaysOnceForATrain() throws IOException {
        TicketStore tickets = storeWithOneTicket();
        cart.paid = new HashSet<>();
        board(tickets, false);
        assertEquals(0, tickets.count(id, System.currentTimeMillis()));
        assertTrue(cart.paid.contains(id));
        verify(plugin).tell(player, "fare.ticket", 0);
    }

    @Test public void freeAndPaidRidesKeepTheTicket() throws IOException {
        TicketStore tickets = storeWithOneTicket();
        cart.paid = new HashSet<>();
        board(tickets, true);
        cart.paid.add(id);
        board(tickets, false);
        assertEquals(1, tickets.count(id, System.currentTimeMillis()));
    }
}
