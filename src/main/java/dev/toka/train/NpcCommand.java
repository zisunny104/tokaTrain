package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** {@code /train npc ...}: places and sets up the conductors of this plugin. Only for administrators. */
final class NpcCommand {
    private final Main plugin;
    private final NpcLink link;

    NpcCommand(Main plugin, NpcLink link) {
        this.plugin = plugin;
        this.link = link;
    }

    /** The role packs installed in tokaNPC, for the completion; empty without tokaNPC. */
    List<String> packs() {
        Plugin npc = plugin.getServer().getPluginManager().getPlugin("tokaNPC");
        if (npc == null) return List.of();
        File[] folders = new File(npc.getDataFolder(), "npcs").listFiles(File::isDirectory);
        if (folders == null) return List.of();
        return Arrays.stream(folders).map(File::getName).filter(name -> name.matches("[a-z][a-z0-9_-]{0,31}")).sorted().toList();
    }

    /** @param args the whole of /train, beginning with "npc" */
    void run(CommandSender sender, String[] args) {
        var settings = link.settings();
        String step = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        String key = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        try {
            switch (step) {
                case "list" -> list(sender);
                case "driver" -> driver(sender, args);
                case "place" -> place(sender, key, args);
                case "move", "remove", "service", "name", "title" -> {
                    NpcSettings.Conductor one = settings.conductors().get(key);
                    if (one == null) {
                        plugin.tell(sender, args.length > 2 ? "npc.none" : "npc.usage", key);
                        return;
                    }
                    change(sender, step, key, one, args);
                }
                default -> plugin.tell(sender, "npc.usage");
            }
        } catch (IOException failure) {
            plugin.tell(sender, "management.failed");
            plugin.getLogger().warning(failure.getMessage());
        }
    }

    private void list(CommandSender sender) {
        var all = link.settings().conductors();
        if (all.isEmpty()) plugin.tell(sender, "npc.empty");
        all.forEach((key, one) -> plugin.tell(sender, "npc.line", key, one.pack(), one.world(), (int) Math.floor(one.x()),
                (int) Math.floor(one.y()), (int) Math.floor(one.z()), one.services().isEmpty() ? "-" : String.join(" ", one.services())));
        if (!link.available()) plugin.tell(sender, "npc.noPlugin");
    }

    /** {@code /train npc driver <pack> [name]} or {@code off}. */
    private void driver(CommandSender sender, String[] args) throws IOException {
        if (args.length < 3) {
            plugin.tell(sender, "npc.usage");
            return;
        }
        boolean off = args[2].equalsIgnoreCase("off");
        link.settings().driver(off ? "" : args[2], off || args.length < 4 ? "" : String.join(" ", Arrays.copyOfRange(args, 3, args.length)));
        plugin.tell(sender, off ? "npc.driverOff" : "npc.driverOn");
        if (!off && !link.available()) plugin.tell(sender, "npc.noPlugin");
    }

    private void place(CommandSender sender, String key, String[] args) throws IOException {
        if (!(sender instanceof Player player)) {
            plugin.tell(sender, "cmd.playerOnly");
            return;
        }
        if (args.length < 4) {
            plugin.tell(sender, "npc.usage");
            return;
        }
        if (!NpcSettings.validKey(key)) {
            plugin.tell(sender, "npc.badKey", key);
            return;
        }
        if (link.settings().conductors().containsKey(key)) {
            plugin.tell(sender, "npc.exists", key);
            return;
        }
        String name = args.length > 4 ? String.join(" ", Arrays.copyOfRange(args, 4, args.length)) : "";
        link.settings().put(key, new NpcSettings.Conductor(args[3], player.getLevel().getFolderName(), player.x, player.y, player.z,
                player.yaw, "", name, List.of()));
        show(sender, key);
    }

    private void show(CommandSender sender, String key) {
        boolean shown = link.place(key);
        plugin.tell(sender, shown ? "npc.saved" : link.available() ? "npc.refused" : "npc.savedOnly", key);
    }

    private void change(CommandSender sender, String step, String key, NpcSettings.Conductor one, String[] args) throws IOException {
        var settings = link.settings();
        switch (step) {
            case "remove" -> {
                settings.remove(key);
                link.remove(key);
                plugin.tell(sender, "npc.removed", key);
                return;
            }
            case "move" -> {
                if (!(sender instanceof Player player)) {
                    plugin.tell(sender, "cmd.playerOnly");
                    return;
                }
                settings.put(key, one.at(player.getLevel().getFolderName(), player.x, player.y, player.z, player.yaw));
            }
            case "name", "title" -> {
                if (args.length < 4) {
                    plugin.tell(sender, "npc.usage");
                    return;
                }
                String text = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
                if (text.equals("-")) text = "";
                settings.put(key, step.equals("name") ? one.called(one.title(), text) : one.called(text, one.name()));
            }
            default -> {
                List<String> services = service(sender, one, args);
                if (services == null) return;
                settings.put(key, one.offering(services));
            }
        }
        show(sender, key);
    }

    /** The services after {@code /train npc service <key> ...}, or null when the command was wrong and said so. */
    private List<String> service(CommandSender sender, NpcSettings.Conductor one, String[] args) {
        String service = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "";
        var services = new ArrayList<>(one.services());
        if (service.equals("clear") && args.length == 4) return List.of();
        if ((service.equals("fare") || service.equals("ticket")) && args.length == 4) {
            services.remove(service);
            services.add(service);
            return services;
        }
        if (service.equals("run") && (args.length == 5 || args.length == 6)) {
            String route = args[4];
            if (plugin.routes().get(route) == null || route.contains(":")) {
                plugin.tell(sender, "result.NO_ROUTE");
                return null;
            }
            int cars = args.length == 6 ? Math.max(1, Math.min(plugin.trains().maxCars(), Integer.parseInt(args[5]))) : 1;
            services.removeIf(old -> old.startsWith("run:" + route + ":"));
            services.add("run:" + route + ":" + cars);
            return services;
        }
        plugin.tell(sender, "npc.usage");
        return null;
    }
}
