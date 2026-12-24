package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.form.element.*;
import cn.nukkit.form.response.*;
import cn.nukkit.form.window.*;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

final class TrainWindows implements Listener, AutoCloseable {
    private record Pending(int id, Consumer<PlayerFormRespondedEvent> handler) {}
    private record Button(String key, String icon, Runnable action) {}
    private record EconomyState(boolean missing, boolean available, List<String> currencies) {}
    private final Main plugin;
    private final Map<UUID, Pending> pending = new HashMap<>();
    TrainWindows(Main plugin) { this.plugin = plugin; }
    private String t(String key, Object... args) { return plugin.text("management." + key, args); }
    private boolean allowed(Player player) {
        if (!plugin.isEnabled() || !player.isOnline()) return false;
        if (player.hasPermission("tokatrain.admin")) return true;
        plugin.tell(player, "cmd.noPermission"); return false;
    }
    private void show(Player player, FormWindow window, Consumer<PlayerFormRespondedEvent> handler) {
        if (!allowed(player)) return;
        int id = player.showFormWindow(window);
        if (id >= 0) pending.put(player.getUniqueId(), new Pending(id, handler));
    }
    private Button button(String key, Runnable action) {
        String icon = switch (key) {
            case "back", "previous" -> "textures/ui/arrow_left";
            case "next" -> "textures/ui/arrow_right";
            case "routes", "run" -> "textures/items/minecart_normal";
            case "fare" -> "textures/items/gold_ingot";
            case "delete", "close" -> "textures/ui/cancel";
            default -> "textures/items/book_written";
        };
        return new Button(t(key), icon, action);
    }
    private void menu(Player player, String title, String body, List<Button> buttons) {
        var window = new FormWindowSimple(title, body);
        for (var button : buttons) window.addButton(new ElementButton(button.key(), new ElementButtonImageData("path", button.icon())));
        show(player, window, event -> {
            if (event.wasClosed() || !(event.getResponse() instanceof FormResponseSimple response)) return;
            int choice = response.getClickedButtonId();
            if (choice >= 0 && choice < buttons.size()) buttons.get(choice).action().run();
        });
    }
    void open(Player player) {
        menu(player, t("title"), "", List.of(button("overview", () -> overview(player)),
                button("routes", () -> routes(player, 0)), button("fare", () -> fare(player)),
                button("sets", () -> sets(player, 0)),
                new Button("/train car show", "textures/items/minecart_normal", () -> models(player, 0)), button("close", () -> {})));
    }
    private void models(Player player, int requested) {
        if (!allowed(player)) return;
        TrainModels snapshot = plugin.models();
        var list = List.copyOf(snapshot.entries().values());
        int pages = Math.max(1, (list.size() + 7) / 8), page = Math.max(0, Math.min(requested, pages - 1));
        var buttons = new ArrayList<Button>();
        for (var model : list.subList(page * 8, Math.min(list.size(), page * 8 + 8))) {
            String speed = java.math.BigDecimal.valueOf(Math.min(snapshot.maximum(), model.speed())).stripTrailingZeros().toPlainString();
            String label = model.name() + " · " + model.id() + "\n" + speed + " km/h";
            buttons.add(new Button(label, "textures/items/minecart_normal", () -> {
                if (!snapshot.equals(plugin.models())) { player.sendMessage(t("changed")); return; }
                int max = model.maxCars(plugin.trains().maxCars());
                var form = new FormWindowCustom(model.name());
                form.addElement(new ElementInput(t("cars"), "1–" + max, "1"));
                show(player, form, event -> {
                    if (event.wasClosed() || !(event.getResponse() instanceof FormResponseCustom response)) return;
                    if (!snapshot.equals(plugin.models())) { player.sendMessage(t("changed")); return; }
                    try {
                        int count = Integer.parseInt(input(response, 0));
                        if (count < 1 || count > max) throw new IllegalArgumentException();
                        dispatch(player, "train car show " + count + " " + model.id());
                    } catch (IllegalArgumentException invalid) { player.sendMessage(t("invalid")); }
                });
            }));
        }
        if (page > 0) buttons.add(button("previous", () -> models(player, page - 1)));
        if (page + 1 < pages) buttons.add(button("next", () -> models(player, page + 1)));
        buttons.add(button("back", () -> open(player)));
        menu(player, "/train car show " + (page + 1) + "/" + pages, "", buttons);
    }

    private void overview(Player player) {
        if (!allowed(player)) return;
        menu(player, t("overview"), t("overviewBody", plugin.getDescription().getVersion(), plugin.routes().names().size(),
                plugin.trains().count(), plugin.carSets()), List.of(button("back", () -> open(player))));
    }
    private void routes(Player player, int requested) {
        if (!allowed(player)) return;
        List<String> names = plugin.routes().names();
        int pages = Math.max(1, (names.size() + 7) / 8), page = Math.max(0, Math.min(requested, pages - 1));
        List<Button> buttons = new ArrayList<>(); buttons.add(button("back", () -> open(player)));
        for (String name : names.subList(page * 8, Math.min(names.size(), (page + 1) * 8))) {
            var route = plugin.routes().get(name);
            buttons.add(new Button(name + "\n" + route.world(), "textures/items/minecart_normal", () -> detail(player, name, page)));
        }
        if (page > 0) buttons.add(button("previous", () -> routes(player, page - 1)));
        if (page + 1 < pages) buttons.add(button("next", () -> routes(player, page + 1)));
        menu(player, t("routes") + " " + (page + 1) + "/" + pages, names.isEmpty() ? plugin.text("route.none") : "", buttons);
    }
    private boolean current(Player player, String name, Routes.Route expected, int page) {
        if (!allowed(player)) return false;
        if (Objects.equals(expected, plugin.routes().get(name))) return true;
        player.sendMessage(t("changed")); routes(player, page); return false;
    }
    private void detail(Player player, String name, int page) {
        if (!allowed(player)) return;
        var route = plugin.routes().get(name);
        if (route == null) { player.sendMessage(t("changed")); routes(player, page); return; }
        String body = plugin.text("route.line", name, route.world(), route.points().size(), route.stops().size(), route.every(), route.cars());
        menu(player, name, body, List.of(
                button("run", () -> { if(current(player,name,route,page)) { dispatch(player,"train run " + name + " " + route.cars()); detail(player,name,page); } }),
                button("schedule", () -> { if(current(player,name,route,page)) schedule(player,name,route,page); }),
                button("rename", () -> { if(current(player,name,route,page)) rename(player,name,route,page); }),
                button("delete", () -> { if(current(player,name,route,page)) confirm(player,t("deleteAsk",name), () -> {
                    if(current(player,name,route,page)){dispatch(player,"train delete "+name);routes(player,page);}
                }, () -> detail(player,name,page)); }), button("back", () -> routes(player,page))));
    }
    private void dispatch(Player player, String command) { if (allowed(player)) plugin.getServer().dispatchCommand(player, command); }
    private void schedule(Player player, String name, Routes.Route expected, int page) {
        var window = new FormWindowCustom(t("schedule"));
        window.addElement(new ElementInput(t("interval"), "0, 10–86400", Integer.toString(expected.every())));
        window.addElement(new ElementInput(t("cars"), "1–" + plugin.trains().maxCars(), Integer.toString(expected.cars())));
        show(player, window, event -> {
            if (event.wasClosed()) { detail(player,name,page); return; }
            if (!(event.getResponse() instanceof FormResponseCustom response) || !current(player,name,expected,page)) return;
            try {
                int seconds = Integer.parseInt(input(response,0)), cars = Integer.parseInt(input(response,1));
                if ((seconds != 0 && (seconds < 10 || seconds > 86400)) || cars < 1 || cars > plugin.trains().maxCars()) throw new IllegalArgumentException();
                dispatch(player,"train schedule " + name + " " + (seconds == 0 ? "off" : seconds) + " " + cars);
                detail(player,name,page);
            } catch (IllegalArgumentException failure) { player.sendMessage(t("invalid")); schedule(player,name,expected,page); }
        });
    }
    private void sets(Player player, int requested) {
        if (!allowed(player)) return;
        var numbers = plugin.sets().numbers();
        int pages = Math.max(1, (numbers.size() + 7) / 8), page = Math.max(0, Math.min(requested, pages - 1));
        var buttons = new ArrayList<Button>();
        buttons.add(button("back", () -> open(player)));
        for (int n : numbers.subList(page * 8, Math.min(numbers.size(), (page + 1) * 8)))
            buttons.add(new Button(line(n), "textures/items/minecart_normal", () -> set(player, n)));
        if (page > 0) buttons.add(button("previous", () -> sets(player, page - 1)));
        if (page + 1 < pages) buttons.add(button("next", () -> sets(player, page + 1)));
        menu(player, t("sets") + " " + (page + 1) + "/" + pages, numbers.isEmpty() ? plugin.text("car.noSets") : "", buttons);
    }
    private String line(int n) {
        var set = plugin.sets().numbered(n).summary();
        return plugin.text("set.line", n, set.model(), set.cars(), set.world(), set.x(), set.y(), set.z(), set.state());
    }
    private void set(Player player, int n) {
        if (!allowed(player)) return;
        if (plugin.sets().numbered(n) == null) { player.sendMessage(t("changed")); sets(player, 0); return; }
        var buttons = new ArrayList<Button>();
        for (String[] action : new String[][]{{"setOpenLeft", "open left"}, {"setOpenRight", "open right"}, {"setClose", "close"},
                {"setStart", "start"}, {"setStop", "stop"}, {"setTurn", "turn"}, {"setBack", "back"},
                {"setCouple", "couple"}, {"setUncouple", "uncouple"}})
            buttons.add(button(action[0], () -> { dispatch(player, "train car " + action[1] + " " + n); set(player, n); }));
        buttons.add(button("setRemove", () -> confirm(player, t("setRemoveAsk", n),
                () -> { dispatch(player, "train car delete " + n); sets(player, 0); }, () -> set(player, n))));
        buttons.add(button("back", () -> sets(player, 0)));
        menu(player, t("sets") + " #" + n, line(n), buttons);
    }
    private void rename(Player player, String name, Routes.Route expected, int page) {
        var window = new FormWindowCustom(t("rename")); window.addElement(new ElementInput(t("name"), name, name));
        show(player, window, event -> {
            if(event.wasClosed()){detail(player,name,page);return;}
            if(!(event.getResponse() instanceof FormResponseCustom response) || !current(player,name,expected,page))return;
            try {
                String next=input(response,0);
                if(next.equals(name)){detail(player,name,page);return;}
                if(!Routes.validName(next)||plugin.routes().get(next)!=null)throw new IllegalArgumentException();
                dispatch(player,"train rename "+name+" "+next);routes(player,page);
            }catch(IllegalArgumentException failure){player.sendMessage(t("invalid"));rename(player,name,expected,page);}
        });
    }
    private void confirm(Player player, String content, Runnable yes, Runnable no) {
        show(player, new FormWindowModal(t("confirm"), content, t("confirm"), t("cancel")), event -> {
            if(!event.wasClosed() && event.getResponse() instanceof FormResponseModal response && response.getClickedButtonId()==0)yes.run();else no.run();
        });
    }
    private EconomyState economy() {
        var economy=plugin.getServer().getPluginManager().getPlugin("tokaEconomy");
        if(economy==null||!economy.isEnabled())return new EconomyState(true,false,List.of());
        try {
            var api=Class.forName("dev.toka.economy.Economy",true,economy.getClass().getClassLoader());
            Object result=api.getMethod("currencies").invoke(null);
            if(!(result instanceof List<?> values))return new EconomyState(false,false,List.of());
            List<String> codes=values.stream().filter(String.class::isInstance).map(String.class::cast).toList();
            return new EconomyState(false,!codes.isEmpty(),codes);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){return new EconomyState(false,false,List.of());}
    }
    private Path config() { return plugin.getDataFolder().toPath().resolve("config.yml"); }
    private void fare(Player player) {
        if(!allowed(player))return;
        try {
            FareConfig.Snapshot snapshot=FareConfig.read(config()); EconomyState economy=economy();
            var window=new FormWindowCustom(t("fare"));
            window.addElement(new ElementInput(t("price"),"0",Long.toString(snapshot.price())));
            window.addElement(new ElementInput(t("currency"),"money",snapshot.currency()));
            window.addElement(new ElementLabel(t("fareRule")));
            if(economy.missing())window.addElement(new ElementLabel(t("economyMissing")));
            else if(!economy.available())window.addElement(new ElementLabel(t("economyUnavailable")));
            else window.addElement(new ElementLabel(t("currencies",String.join(", ",economy.currencies()))));
            show(player,window,event->{
                if(event.wasClosed()){open(player);return;}
                if(!(event.getResponse() instanceof FormResponseCustom response))return;
                try {
                    long price=Long.parseLong(input(response,0));String currency=input(response,1);
                    FareConfig.validate(price,currency);
                    if(economy.available()&&!economy.currencies().contains(currency))throw new IllegalArgumentException();
                    confirm(player,t("fareConfirm",price,currency),()->saveFare(player,snapshot,price,currency),()->fare(player));
                }catch(IllegalArgumentException failure){player.sendMessage(t("invalid"));fare(player);}
            });
        }catch(Exception failure){failed(player,failure);}
    }
    private void saveFare(Player player,FareConfig.Snapshot expected,long price,String currency) {
        if(!allowed(player))return;
        try {
            EconomyState economy=economy();
            if(!economy.missing()&&(!economy.available()||!economy.currencies().contains(currency))){player.sendMessage(t("economyUnavailable"));fare(player);return;}
            FareConfig.save(config(),expected,price,currency);plugin.reloadConfig();
            player.sendMessage(t("saved"));open(player);
        }catch(FareConfig.Changed changed){player.sendMessage(t("changed"));fare(player);}
        catch(Exception failure){failed(player,failure);}
    }
    private static String input(FormResponseCustom response,int index) {
        String value=response.getInputResponse(index);return value==null?"":value.strip();
    }
    private void failed(Player player,Exception failure) {
        player.sendMessage(t("failed"));plugin.getLogger().warning("train management: "+failure);
    }
    @EventHandler public void onResponse(PlayerFormRespondedEvent event) {
        Player player=event.getPlayer();Pending shown=pending.get(player.getUniqueId());
        if(shown==null||shown.id()!=event.getFormID())return;
        pending.remove(player.getUniqueId());
        if(!allowed(player))return;
        try{shown.handler().accept(event);}catch(RuntimeException failure){failed(player,failure);}
    }
    @EventHandler public void onQuit(PlayerQuitEvent event) { pending.remove(event.getPlayer().getUniqueId()); }
    @Override public void close() { pending.clear(); }
}
