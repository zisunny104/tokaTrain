package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.blockentity.BlockEntitySign;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.level.Level;
import cn.nukkit.math.Vector3;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The call sign, a function sign of tokaSigns (type 51): line 1 train, line 2 the cars, lines 3 and 4 optional. tokaSigns
 * creates, protects, repairs and removes it; this class gives its face and what a click does. Reached by reflection.
 */
final class Signs implements Listener {
    static final int TYPE = 51;
    private static final String BOUND = "tokaTrainAt";

    /** @param side where the train comes from, or null; @param route a recorded route, or empty */
    record Code(int cars, Track.Side side, String route) {
        /** The cars, then a side and a route in either order, both optional: "3", "3,北", "3,,loop". Null when it is not of that form. */
        static Code parse(String text) {
            if (text == null) return null;
            String[] part = text.strip().split("[,，]", -1);
            if (part.length > 3 || !part[0].strip().matches("\\d{1,2}") || part[0].strip().matches("0+")) return null;
            Track.Side side = null;
            String route = "";
            for (int i = 1; i < part.length; i++) {
                String word = part[i].strip();
                if (word.isEmpty()) continue;
                Track.Side found = Signs.side(word);
                if (found != null && side == null) side = found;
                else if (found == null && route.isEmpty() && Routes.validName(word)) route = word;
                else return null;
            }
            return new Code(Integer.parseInt(part[0].strip()), side, route);
        }
    }

    private final Main plugin;
    private final Map<UUID, Track.Pos> binding = new HashMap<>();
    private final Map<UUID, Long> used = new HashMap<>();
    private Class<?> api;

    Signs(Main plugin) {
        this.plugin = plugin;
    }

    static Track.Side side(String text) {
        return switch (text == null ? "" : text.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "北", "n", "north" -> Track.Side.NORTH;
            case "南", "s", "south" -> Track.Side.SOUTH;
            case "西", "w", "west" -> Track.Side.WEST;
            case "東", "e", "east" -> Track.Side.EAST;
            default -> null;
        };
    }

    boolean register() {
        try {
            var signs = plugin.getServer().getPluginManager().getPlugin("tokaSigns");
            if (signs == null || !signs.isEnabled()) return false;
            ClassLoader loader = signs.getClass().getClassLoader();
            Class<?> main = Class.forName("dev.toka.signs.Main", true, loader);
            Class<?> action = Class.forName("dev.toka.signs.Main$Action", true, loader);
            Class<?> definition = Class.forName("dev.toka.signs.Main$Definition", true, loader);
            Object execute = Proxy.newProxyInstance(loader, new Class[]{action}, (p, m, a) ->
                    m.getDeclaringClass() == Object.class ? plain(p, m, a) : execute((Player) a[0], a[1]));
            Object prepare = Proxy.newProxyInstance(loader, new Class[]{definition}, (p, m, a) ->
                    m.getDeclaringClass() == Object.class ? plain(p, m, a) : face(a[1]));
            // Line 2 the cars, line 3 the side, line 4 the route.
            main.getMethod("registerCodeLines", int.class, int.class).invoke(null, TYPE, 3);
            main.getMethod("registerAction", int.class, action).invoke(null, TYPE, execute);
            main.getMethod("registerDefinition", int.class, definition).invoke(null, TYPE, prepare);
            api = main;
            return true;
        } catch (ReflectiveOperationException | LinkageError | IllegalStateException error) {
            plugin.getLogger().warning("tokaSigns: " + error);
            return false;
        }
    }

    void unregister() {
        if (api == null) return;
        try {
            api.getMethod("unregisterCodeLines", int.class).invoke(null, TYPE);
            api.getMethod("unregisterAction", int.class).invoke(null, TYPE);
            api.getMethod("unregisterDefinition", int.class).invoke(null, TYPE);
        } catch (ReflectiveOperationException | LinkageError ignored) {
        }
        api = null;
    }

    private static Object plain(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "toString" -> "tokaTrain sign";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> null;
        };
    }

    private static Object read(Object record, String name) throws ReflectiveOperationException {
        return record.getClass().getMethod(name).invoke(record);
    }

    /** The four lines of the sign, or null so that tokaSigns refuses a code that cannot work. */
    private String[] face(Object record) throws ReflectiveOperationException {
        Code code = Code.parse((String) read(record, "code"));
        if (code == null || code.cars() > plugin.trains().maxCars()) return null;
        String where = !code.route().isEmpty() ? plugin.text("face.route", code.route())
                : code.side() != null ? plugin.text("face.from", plugin.text("face." + code.side().name())) : plugin.text("face.here");
        return new String[]{plugin.text("face.title"), plugin.text("face.cars", code.cars()), where,
                plugin.text("face.fare", plugin.getConfig().getLong("fare.price", 5))};
    }

    /** The next sign the player clicks calls its train to this rail. */
    void bind(Player player, Track.Pos rail) {
        binding.put(player.getUniqueId(), rail);
    }

    private boolean execute(Player player, Object record) throws ReflectiveOperationException {
        Level level = plugin.getServer().getLevelByName((String) read(record, "world"));
        if (level == null) return false;
        var at = new Track.Pos((Integer) read(record, "x"), (Integer) read(record, "y"), (Integer) read(record, "z"));
        if (!(level.getBlockEntityIfLoaded(new Vector3(at.x(), at.y(), at.z())) instanceof BlockEntitySign sign)) return false;
        Track.Pos bound = binding.remove(player.getUniqueId());
        if (bound != null && player.hasPermission("tokatrain.admin")) {
            sign.namedTag.putString(BOUND, bound.x() + "," + bound.y() + "," + bound.z());
            sign.setDirty();
            plugin.tell(player, "sign.bound", bound.x(), bound.y(), bound.z());
            return true;
        }
        if (!player.hasPermission("tokatrain.use")) {
            plugin.tell(player, "sign.noPermission");
            return true;
        }
        long now = System.currentTimeMillis();
        Long last = used.get(player.getUniqueId());
        if (last != null && now - last < 3000) return true;
        used.put(player.getUniqueId(), now);
        Code code = Code.parse((String) read(record, "code"));
        if (code == null) return false;
        Trains.Result result;
        if (!code.route().isEmpty()) {
            result = plugin.trains().run(code.route(), code.cars());
        } else {
            Track.Pos stop = rail(sign, level, at);
            result = stop == null ? Trains.Result.NO_RAIL : plugin.trains().call(level, stop, code.side(), facing(player), code.cars());
        }
        plugin.tell(player, "result." + result.name());
        return true;
    }

    /** The bound rail of the sign, else the nearest rail around it. */
    private Track.Pos rail(BlockEntitySign sign, Level level, Track.Pos at) {
        String bound = sign.namedTag.getString(BOUND);
        if (!bound.isEmpty()) {
            String[] part = bound.split(",");
            return new Track.Pos(Integer.parseInt(part[0]), Integer.parseInt(part[1]), Integer.parseInt(part[2]));
        }
        int radius = Math.max(1, Math.min(8, plugin.getConfig().getInt("sign-search-radius", 4)));
        var rails = Trains.rails(level);
        Track.Pos best = null;
        for (int x = -radius; x <= radius; x++)
            for (int y = -3; y <= 2; y++)
                for (int z = -radius; z <= radius; z++) {
                    var pos = new Track.Pos(at.x() + x, at.y() + y, at.z() + z);
                    if ((best == null || pos.distanceSquared(at) < best.distanceSquared(at)) && rails.shape(pos.x(), pos.y(), pos.z()) >= 0) best = pos;
                }
        return best;
    }

    private static Track.Side facing(Player player) {
        double yaw = (player.getYaw() % 360 + 360) % 360;
        if (yaw >= 45 && yaw < 135) return Track.Side.WEST;
        if (yaw >= 135 && yaw < 225) return Track.Side.NORTH;
        if (yaw >= 225 && yaw < 315) return Track.Side.EAST;
        return Track.Side.SOUTH;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        binding.remove(event.getPlayer().getUniqueId());
        used.remove(event.getPlayer().getUniqueId());
    }
}
