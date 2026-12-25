package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.data.CommandEnum;
import cn.nukkit.command.data.CommandParamType;
import cn.nukkit.command.data.CommandParameter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** The Tab completion of /train and /cart; built again when the route names change. */
final class Completion {
    private final Main plugin;
    private List<String> shown;
    private List<String> shownModels;
    private List<String> shownNpcs;

    Completion(Main plugin) {
        this.plugin = plugin;
    }

    void refresh() {
        List<String> routes = plugin.routes().names();
        List<String> models = List.copyOf(plugin.models().entries().keySet());
        List<String> keys = List.copyOf(plugin.npcSettings().conductors().keySet());
        List<String> packs = plugin.npcCommand().packs();
        var npcs = new ArrayList<>(keys);
        npcs.add("|");
        npcs.addAll(packs);
        if (routes.equals(shown) && models.equals(shownModels) && npcs.equals(shownNpcs)) return;
        if (!(plugin.getCommand("train") instanceof Command train) || !(plugin.getCommand("cart") instanceof Command cart)) return;
        shown = List.copyOf(routes);
        shownModels = models;
        shownNpcs = npcs;
        var count = CommandParameter.newType("cars", true, CommandParamType.INT);
        var number = CommandParameter.newType("number", true, CommandParamType.INT);
        var page = CommandParameter.newType("page", true, CommandParamType.INT);

        var sets = new ArrayList<CommandParameter[]>();
        sets.add(new CommandParameter[]{word("action", "TokaTrainHelpPage", "help"), page});
        sets.add(new CommandParameter[]{word("action", "TokaTrainBasic", "help", "admin", "list", "reload")});
        sets.add(new CommandParameter[]{word("action", "TokaTrainPlace", "place"), count,
                optional("model", "TokaTrainModel", models.toArray(String[]::new))});
        var open = word("action", "TokaTrainOpen", "open");
        sets.add(new CommandParameter[]{open, word("side", "TokaTrainSide", "left", "right", "front", "rear"), number});
        sets.add(new CommandParameter[]{open, number});
        sets.add(new CommandParameter[]{word("action", "TokaTrainDo", "start", "stop", "turn", "back", "close", "couple", "uncouple", "remove"), number});
        var turnout = word("action", "TokaTrainSwitch", "switch");
        sets.add(new CommandParameter[]{turnout, word("step", "TokaTrainSwitchAdd", "add"), number});
        sets.add(new CommandParameter[]{turnout, word("step", "TokaTrainSwitchRemove", "remove"), CommandParameter.newType("number", CommandParamType.INT)});
        sets.add(new CommandParameter[]{turnout, word("step", "TokaTrainSwitchList", "list")});
        var build = word("action", "TokaTrainBuild", "build");
        sets.add(new CommandParameter[]{build, word("step", "TokaTrainBuildStep", "straight", "up", "down", "station"),
                CommandParameter.newType("blocks", true, CommandParamType.INT)});
        sets.add(new CommandParameter[]{build, word("step", "TokaTrainBuildRamp", "ramp"),
                CommandParameter.newType("height", CommandParamType.INT), CommandParameter.newType("distance", true, CommandParamType.INT)});
        sets.add(new CommandParameter[]{build, word("step", "TokaTrainBuildTurn", "left", "right"),
                CommandParameter.newType("size", true, CommandParamType.INT)});
        sets.add(new CommandParameter[]{build, word("step", "TokaTrainBuildShift", "shift"),
                word("side", "TokaTrainBuildShiftSide", "left", "right"), CommandParameter.newType("blocks", true, CommandParamType.INT)});
        sets.add(new CommandParameter[]{build, word("step", "TokaTrainBuildDo", "start", "to", "pick", "back", "confirm", "cancel", "undo")});

        var npc = word("action", "TokaTrainNpc", "npc");
        var key = named("key", "TokaTrainNpcKey", keys);
        var text = CommandParameter.newType("text", CommandParamType.RAWTEXT);
        sets.add(new CommandParameter[]{npc, word("step", "TokaTrainNpcList", "list")});
        var driverStep = word("step", "TokaTrainNpcDriver", "driver");
        sets.add(new CommandParameter[]{npc, driverStep, word("off", "TokaTrainNpcDriverOff", "off")});
        sets.add(new CommandParameter[]{npc, driverStep, named("pack", "TokaTrainNpcDriverPack", packs),
                CommandParameter.newType("name", true, CommandParamType.RAWTEXT)});
        sets.add(new CommandParameter[]{npc, word("step", "TokaTrainNpcPlace", "place"), CommandParameter.newType("key", CommandParamType.STRING),
                named("pack", "TokaTrainNpcPack", packs), CommandParameter.newType("name", true, CommandParamType.RAWTEXT)});
        sets.add(new CommandParameter[]{npc, word("step", "TokaTrainNpcDo", "move", "remove"), key});
        sets.add(new CommandParameter[]{npc, word("step", "TokaTrainNpcText", "name", "title"), key, text});
        var service = word("step", "TokaTrainNpcService", "service");
        sets.add(new CommandParameter[]{npc, service, key, word("service", "TokaTrainNpcServiceName", "fare", "ticket", "clear")});
        sets.add(new CommandParameter[]{npc, service, key, word("service", "TokaTrainNpcServiceRun", "run"),
                named("route", "TokaTrainNpcRoute", routes), count});

        var lines = new ArrayList<CommandParameter[]>();
        lines.add(new CommandParameter[]{word("action", "TokaCartHelpPage", "help"), page});
        lines.add(new CommandParameter[]{word("action", "TokaCartBasic", "help", "list", "bind", "clear", "status")});
        var route = named("route", "TokaCartRoute", routes);
        lines.add(new CommandParameter[]{word("action", "TokaCartRun", "run"), route, count});
        lines.add(new CommandParameter[]{word("action", "TokaCartInfo", "info"), route});
        lines.add(new CommandParameter[]{word("action", "TokaCartRename", "rename"), route, CommandParameter.newType("newName", CommandParamType.STRING)});
        var schedule = word("action", "TokaCartSchedule", "schedule");
        lines.add(new CommandParameter[]{schedule, route, CommandParameter.newType("seconds", CommandParamType.INT), count});
        lines.add(new CommandParameter[]{schedule, route, word("off", "TokaCartOff", "off"), count});
        lines.add(new CommandParameter[]{word("action", "TokaCartDelete", "delete"), route});
        var record = word("action", "TokaCartRecord", "record");
        lines.add(new CommandParameter[]{record, word("step", "TokaCartRecordStart", "start"),
                CommandParameter.newType("name", CommandParamType.STRING), optional("free", "TokaCartFree", "free")});
        lines.add(new CommandParameter[]{record, word("step", "TokaCartRecordStop", "stop"),
                CommandParameter.newType("seconds", CommandParamType.INT)});
        lines.add(new CommandParameter[]{record, word("step", "TokaCartRecordEnd", "save", "cancel")});

        offer(train, sets);
        offer(cart, lines);
        plugin.getServer().getOnlinePlayers().values().forEach(Player::sendCommandData);
    }

    private static void offer(Command command, List<CommandParameter[]> forms) {
        var built = new HashMap<String, CommandParameter[]>();
        for (int i = 0; i < forms.size(); i++) built.put("form" + i, forms.get(i));
        // Swapped in whole: the network thread encodes the command list at any moment.
        command.setCommandParameters(built);
    }

    private static CommandParameter word(String label, String name, String... values) {
        return CommandParameter.newEnum(label, false, new CommandEnum(name, values));
    }

    private static CommandParameter optional(String label, String name, String... values) {
        return CommandParameter.newEnum(label, true, new CommandEnum(name, values));
    }

    /** The names that exist now as a list to pick from; plain text while there are none. */
    private static CommandParameter named(String label, String name, List<String> names) {
        // The client refuses a list with a capital letter in it (and crashes); the lookup ignores case.
        List<String> offered = names.stream().map(n -> n.toLowerCase(Locale.ROOT)).distinct().sorted().toList();
        return offered.isEmpty() ? CommandParameter.newType(label, CommandParamType.STRING)
                : CommandParameter.newEnum(label, false, new CommandEnum(name, offered));
    }
}
