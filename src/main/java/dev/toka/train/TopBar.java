package dev.toka.train;

import cn.nukkit.Player;
import cn.nukkit.plugin.Plugin;

/**
 * One line in the top display of tokaDisplay, which every plugin shares. Looked up each time, as it may be reloaded;
 * without tokaDisplay nothing is shown.
 */
final class TopBar {
    private static final String KEY = "tokaTrain:status";
    /** How long a line stays unless it is sent again, so that none is left over. */
    private static final int SECONDS = 3;
    private final Plugin plugin;
    private boolean warned;

    TopBar(Plugin plugin) {
        this.plugin = plugin;
    }

    void show(Player player, String text) {
        call("pin", new Class<?>[]{Player.class, String.class, String.class, int.class, int.class, float.class, String.class},
                player, KEY, text, SECONDS, 10, -1f, "");
    }

    void remove(Player player) {
        call("unpin", new Class<?>[]{Player.class, String.class}, player, KEY);
    }

    private void call(String name, Class<?>[] types, Object... arguments) {
        Plugin display = plugin.getServer().getPluginManager().getPlugin("tokaDisplay");
        if (display == null || !display.isEnabled()) return;
        try {
            Class.forName("dev.toka.display.Main", true, display.getClass().getClassLoader()).getMethod(name, types)
                    .invoke(null, arguments);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (!warned) plugin.getLogger().warning("tokaDisplay: " + error);
            warned = true;
        }
    }
}
