package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.form.window.*;
import dev.toka.i18n.Messages;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class TrainWindowsTest {
    @Rule public TemporaryFolder folder=new TemporaryFolder();
    private final List<FormWindow> forms=new ArrayList<>();
    private Main plugin;
    private Player player;
    private TrainWindows windows;
    @Before public void setup() throws Exception {
        plugin=mock(Main.class,RETURNS_DEEP_STUBS);player=mock(Player.class);
        when(plugin.isEnabled()).thenReturn(true);when(player.isOnline()).thenReturn(true);
        when(player.hasPermission("tokatrain.admin")).thenReturn(true);when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(plugin.text(anyString(),any(Object[].class))).thenAnswer(call->call.getArgument(0));
        when(player.showFormWindow(any())).thenAnswer(call->{forms.add(call.getArgument(0));return forms.size();});
        windows=new TrainWindows(plugin);
    }
    private void answer(String response){var window=forms.getLast();window.setResponse(response);windows.onResponse(new PlayerFormRespondedEvent(player,forms.size(),window));}
    @Test public void administratorMenuHasIconsAndRevocationBlocksCallbacks() {
        windows.open(player);assertEquals(6,((FormWindowSimple)forms.getFirst()).getButtons().size());assertTrue(forms.getFirst().getJSONData().contains("textures/"));
        when(player.hasPermission("tokatrain.admin")).thenReturn(false);answer("0");assertEquals(1,forms.size());
        verify(plugin,never()).routes();verify(plugin,never()).reloadConfig();
    }
    @Test public void modelSelectionChecksForReloadAndDispatchesOnlyValidCounts() {
        when(plugin.models()).thenReturn(TrainModels.DEFAULTS);
        when(plugin.trains().maxCars()).thenReturn(8);
        windows.open(player); answer("4"); answer("0");
        when(plugin.models()).thenReturn(new TrainModels(60, "standard", TrainModels.DEFAULTS.entries()));
        answer("[\"3\"]");
        verify(player).sendMessage("management.changed");
        windows.open(player); answer("4"); answer("0"); answer("[\"9\"]");
        verify(player).sendMessage("management.invalid");
        windows.open(player); answer("4"); answer("0"); answer("[\"3\"]");
        verify(plugin.getServer(), times(1)).dispatchCommand(eq(player), anyString());
        verify(plugin.getServer()).dispatchCommand(player, "train car show 3 standard");
    }
    @Test public void staleFareConfirmationDoesNotOverwriteExternalEdits() throws Exception {
        Path directory=folder.newFolder().toPath();Path config=directory.resolve("config.yml");
        String original="speed: 0.3\nfare:\n  price: 5\n  currency: money\n";Files.writeString(config,original);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        windows.open(player);answer("2");assertTrue(forms.getLast() instanceof FormWindowCustom);
        answer("[\"10\",\"money\",null,null]");assertTrue(forms.getLast() instanceof FormWindowModal);
        String external=original+"idle-seconds: 40\n";Files.writeString(config,external);answer("true");
        assertEquals(external,Files.readString(config));verify(plugin,never()).reloadConfig();
    }
    @Test public void fareSaveRequiresConfirmationAndAppliesOnlySelectedSettings() throws Exception {
        Path directory=folder.newFolder().toPath();Path config=directory.resolve("config.yml");
        String original="speed: 0.3\nfare:\n  price: 5\n  currency: money\n";Files.writeString(config,original);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        windows.open(player);answer("2");answer("[\"10\",\"money\",null,null]");
        assertEquals(original,Files.readString(config));answer("true");assertEquals(10,FareConfig.read(config).price());
        assertTrue(Files.readString(config).contains("speed: 0.3"));verify(plugin).reloadConfig();
    }
    @Test public void changedRouteCannotBeDeletedFromAnOldConfirmation() throws Exception {
        Routes routes=new Routes(folder.newFile().toPath().toFile());
        var original=new Routes.Route("world",true,List.of(new Track.Pos(0,64,0),new Track.Pos(1,64,0)),Map.of(),0,1);
        routes.put("route",original);when(plugin.routes()).thenReturn(routes);
        windows.open(player);answer("1");answer("1");answer("3");
        assertTrue(forms.getLast() instanceof FormWindowModal);routes.put("route",original.timetable(30,2));answer("true");
        assertNotNull(routes.get("route"));assertEquals(30,routes.get("route").every());verify(plugin.getServer(),never()).dispatchCommand(any(),anyString());
    }
    @Test public void adminCommandRequiresAdministrationAndConsoleCannotOpenForms() throws Exception {
        Main handler=mock(Main.class,CALLS_REAL_METHODS);TrainWindows manager=mock(TrainWindows.class);
        var field=Main.class.getDeclaredField("messages");field.setAccessible(true);
        field.set(handler,new Messages(getClass().getClassLoader(),folder.newFolder().toPath(),"zh-TW",ignored->{}));
        field=Main.class.getDeclaredField("windows");field.setAccessible(true);field.set(handler,manager);
        Player actor=mock(Player.class);when(actor.hasPermission("tokatrain.use")).thenReturn(true);
        handler.onCommand(actor,null,"train",new String[]{"admin"});verifyNoInteractions(manager);
        when(actor.hasPermission("tokatrain.admin")).thenReturn(true);handler.onCommand(actor,null,"train",new String[]{"admin"});verify(manager).open(actor);
        var console=mock(cn.nukkit.command.CommandSender.class);when(console.hasPermission("tokatrain.admin")).thenReturn(true);
        handler.onCommand(console,null,"train",new String[]{"admin"});verify(console).sendMessage(anyString());verify(manager,times(1)).open(any());
    }
}
