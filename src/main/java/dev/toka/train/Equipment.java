package dev.toka.train;

import java.util.*;

record Equipment(boolean doors, List<String> actions, String five, String six) {
    static final Equipment DEFAULT = new Equipment(true, List.of(), "left", "right");
    static final List<String> DEVICES = List.of("sensor","bow","lift","boom","lights","beacon");
    static Equipment read(Map<?,?> data) {
        if (!data.containsKey("controls")) return DEFAULT;
        if (!(data.get("controls") instanceof Map<?,?> map)
                || !(map.get("doors") instanceof Boolean doors)
                || !(map.get("menu") instanceof List<?> menu))
            throw new IllegalArgumentException("Invalid controls");
        var list = menu.stream().map(String::valueOf).toList();
        if (!DEVICES.containsAll(list) || list.isEmpty() || new HashSet<>(list).size()!=list.size())
            throw new IllegalArgumentException("Invalid device menu");
        var allowed = new HashSet<>(list);
        allowed.add("reset");
        if (doors) allowed.addAll(List.of("left","right"));
        String a = String.valueOf(map.get("slot-5")), b = String.valueOf(map.get("slot-6"));
        if (!allowed.contains(a) || !allowed.contains(b) || a.equals(b))
            throw new IllegalArgumentException("Invalid equipment slots");
        return new Equipment(doors,list,a,b);
    }

    static final class State {
        int sensor, bow, lift, boom, lights, beacon;
        int code() { return sensor + 2*bow + 4*lift + 16*boom + 64*lights + 128*beacon; }
        int limit() { return boom!=0 ? 0 : lift!=0 ? 5 : sensor+bow!=0 ? 40 : 80; }
        int value(String key) {
            return switch(key) {
                case "sensor" -> sensor;
                case "bow" -> bow;
                case "lift" -> lift;
                case "boom" -> boom;
                case "lights" -> lights;
                case "beacon" -> beacon;
                default -> 0;
            };
        }
        /** The hotbar shortcut: whatever is out is stowed at once, else it is put out; the desk steps through positions. */
        boolean toggle(String key, boolean moving) {
            if (value(key) == 0) return change(key, moving);
            if (moving && !key.equals("lights") && !key.equals("beacon")) return false;
            if (key.equals("lift")) lift = 0;
            else if (key.equals("boom")) boom = 0;
            else return change(key, moving);
            return true;
        }
        boolean change(String key, boolean moving) {
            if (moving && !key.equals("lights") && !key.equals("beacon")) return false;
            switch(key) {
                case "sensor" -> sensor ^= 1;
                case "bow" -> bow ^= 1;
                case "lift" -> lift = (lift+1)%3;
                case "boom" -> boom = (boom+1)%4;
                case "lights" -> lights ^= 1;
                case "beacon" -> beacon ^= 1;
                case "reset" -> sensor = bow = lift = boom = lights = beacon = 0;
                default -> { return false; }
            }
            return true;
        }
    }
}
