package dev.toka.train;

import cn.nukkit.utils.Config;
import cn.nukkit.utils.ConfigSection;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Recorded routes with their stops and timetable, kept in routes.yml. */
final class Routes {
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,24}");

    /**
     * @param points   block positions in the order of travel
     * @param stops    index of a point and the seconds the head waits there
     * @param rails    whether the points are rails, which are checked while running
     * @param every    seconds between departures, 0 for no timetable
     */
    record Route(String world, boolean rails, List<Track.Pos> points, Map<Integer, Integer> stops, int every, int cars) {
        Route timetable(int seconds, int count) {
            return new Route(world, rails, points, stops, seconds, count);
        }
    }

    private final File file;

    /** The file's modification time as this object last read or wrote it; a hand edit makes it differ. */
    private long stamp;

    boolean changedOnDisk() {
        return file.exists() && file.lastModified() != stamp;
    }

    private void touched() {
        stamp = file.exists() ? file.lastModified() : 0;
    }
    private final Map<String, Route> routes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    Routes(File file) {
        this.file = file;
        load();
    }

    static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    void load() {
        routes.clear();
        touched();
        if (!file.exists()) return;
        Config config = new Config(file, Config.YAML);
        for (String name : config.getKeys(false)) {
            if (!validName(name)) continue;
            ConfigSection section = config.getSection(name);
            List<Track.Pos> points = new ArrayList<>();
            for (String text : section.getStringList("points")) {
                String[] part = text.split(",");
                if (part.length == 3) points.add(new Track.Pos(Integer.parseInt(part[0]), Integer.parseInt(part[1]), Integer.parseInt(part[2])));
            }
            Map<Integer, Integer> stops = new TreeMap<>();
            for (String text : section.getStringList("stops")) {
                String[] part = text.split(":");
                if (part.length == 2) stops.put(Integer.parseInt(part[0]), Integer.parseInt(part[1]));
            }
            if (points.size() > 1)
                routes.put(name, new Route(section.getString("world"), section.getBoolean("rails", true), points, stops, section.getInt("every", 0), section.getInt("cars", 1)));
        }
    }

    List<String> names() {
        return new ArrayList<>(routes.keySet());
    }

    Route get(String name) {
        return name == null ? null : routes.get(key(name));
    }

    /** The name as it was recorded: Tab completion can only offer it in lower case. */
    private String key(String name) {
        if (routes.containsKey(name)) return name;
        return routes.keySet().stream().filter(name::equalsIgnoreCase).findFirst().orElse(name);
    }

    void put(String name, Route route) {
        routes.put(key(name), route);
        save();
    }

    boolean remove(String name) {
        if (routes.remove(key(name)) == null) return false;
        save();
        return true;
    }

    private void save() {
        Config config = new Config(file, Config.YAML);
        var all = new LinkedHashMap<String, Object>();
        routes.forEach((name, route) -> {
            var one = new LinkedHashMap<String, Object>();
            one.put("world", route.world());
            one.put("rails", route.rails());
            one.put("every", route.every());
            one.put("cars", route.cars());
            one.put("stops", route.stops().entrySet().stream().map(e -> e.getKey() + ":" + e.getValue()).toList());
            one.put("points", route.points().stream().map(p -> p.x() + "," + p.y() + "," + p.z()).toList());
            all.put(name, one);
        });
        config.setAll(all);
        config.save();
        touched();
    }
}
