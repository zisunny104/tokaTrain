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

/** The Tab completion of /train; built again when the route names change. */
final class Completion {
    private final Main plugin;
    private List<String> shown;
    private List<String> shownModels;

    Completion(Main plugin) {
        this.plugin = plugin;
    }

    void refresh() {
        List<String> routes = plugin.routes().names();
        List<String> models = List.copyOf(plugin.models().entries().keySet());
        if ((routes.equals(shown) && models.equals(shownModels)) || !(plugin.getCommand("train") instanceof Command command)) return;
        shown = List.copyOf(routes);
        shownModels = models;
        var forms = new ArrayList<CommandParameter[]>();
        forms.add(new CommandParameter[]{word("action", "TokaTrainHelpPage", "help"), CommandParameter.newType("page", true, CommandParamType.INT)});
        forms.add(new CommandParameter[]{word("action", "TokaTrainBasic", "help", "admin", "list", "bind", "clear", "reload", "status")});
        var route = named("route", "TokaTrainRoute", routes);
        var cars = CommandParameter.newType("cars", true, CommandParamType.INT);
        forms.add(new CommandParameter[]{word("action", "TokaTrainRun", "run"), route, cars});
        forms.add(new CommandParameter[]{word("action", "TokaTrainInfo", "info"), route});
        forms.add(new CommandParameter[]{word("action", "TokaTrainRename", "rename"), route, CommandParameter.newType("newName", CommandParamType.STRING)});
        var schedule = word("action", "TokaTrainSchedule", "schedule");
        forms.add(new CommandParameter[]{schedule, route, CommandParameter.newType("seconds", CommandParamType.INT), cars});
        forms.add(new CommandParameter[]{schedule, route, word("off", "TokaTrainOff", "off"), cars});
        forms.add(new CommandParameter[]{word("action", "TokaTrainDelete", "delete"), route});
        var record = word("action", "TokaTrainRecord", "record");
        forms.add(new CommandParameter[]{record, word("step", "TokaTrainRecordStart", "start"),
                CommandParameter.newType("name", CommandParamType.STRING), optional("free", "TokaTrainFree", "free")});
        forms.add(new CommandParameter[]{record, word("step", "TokaTrainRecordStop", "stop"),
                CommandParameter.newType("seconds", CommandParamType.INT)});
        forms.add(new CommandParameter[]{record, word("step", "TokaTrainRecordEnd", "save", "cancel")});
        var car = word("action", "TokaTrainCar", "car");
        forms.add(new CommandParameter[]{car, word("what", "TokaTrainCarPlace", "place"), cars});
        forms.add(new CommandParameter[]{car, word("what", "TokaTrainCarShow", "show"), cars,
                optional("model", "TokaTrainModel", models.toArray(String[]::new))});
        var number = CommandParameter.newType("number", true, CommandParamType.INT);
        forms.add(new CommandParameter[]{car, word("what", "TokaTrainCarDoors", "open"),
                word("side", "TokaTrainCarSide", "left", "right", "both", "front", "rear"), number});
        forms.add(new CommandParameter[]{car, word("what", "TokaTrainCarDo", "start", "stop", "turn", "back", "close", "couple", "uncouple", "delete"), number});
        forms.add(new CommandParameter[]{car, word("what", "TokaTrainCarList", "list")});
        var build = word("action", "TokaTrainBuild", "build");
        forms.add(new CommandParameter[]{build, word("step", "TokaTrainBuildStep", "straight", "up", "down", "station"),
                CommandParameter.newType("blocks", true, CommandParamType.INT)});
        forms.add(new CommandParameter[]{build, word("step", "TokaTrainBuildRamp", "ramp"),
                CommandParameter.newType("height", CommandParamType.INT), CommandParameter.newType("distance", true, CommandParamType.INT)});
        forms.add(new CommandParameter[]{build, word("step", "TokaTrainBuildTurn", "left", "right"),
                CommandParameter.newType("size", true, CommandParamType.INT)});
        forms.add(new CommandParameter[]{build, word("step", "TokaTrainBuildShift", "shift"),
                word("side", "TokaTrainBuildShiftSide", "left", "right"), CommandParameter.newType("blocks", true, CommandParamType.INT)});
        forms.add(new CommandParameter[]{build, word("step", "TokaTrainBuildDo", "start", "to", "pick", "back", "confirm", "cancel", "undo")});
        var built = new HashMap<String, CommandParameter[]>();
        for (int i = 0; i < forms.size(); i++) built.put("form" + i, forms.get(i));
        // Swapped in whole: the network thread encodes the command list at any moment.
        command.setCommandParameters(built);
        plugin.getServer().getOnlinePlayers().values().forEach(Player::sendCommandData);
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
