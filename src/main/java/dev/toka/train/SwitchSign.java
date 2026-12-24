package dev.toka.train;

import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

/**
 * What is written on the sign of a switch: line 2 the function and an optional name, line 3 where the switch leads when
 * the sign is bound, line 4 where it leads once thrown. Pure.
 */
record SwitchSign(String name, String first, String second) {
    /** From lines 2 to 4 joined with commas; null when it is not the sign of a switch or a direction is missing. */
    static SwitchSign parse(String code) {
        String[] line = code == null ? new String[0] : code.split(",", -1);
        if (line.length != 3 || line[1].isBlank() || line[2].isBlank()) return null;
        String[] word = line[0].strip().split("[\\s\\u3000]+", 2);
        if (!word[0].toLowerCase(Locale.ROOT).equals("switch") && !word[0].equals("道岔")) return null;
        return new SwitchSign(word.length > 1 ? word[1] : "", line[1].strip(), line[2].strip());
    }

    /** The sign as players read it. */
    SwitchSign shown(UnaryOperator<String> place, UnaryOperator<String> toward) {
        return new SwitchSign(place.apply(name), toward.apply(first), toward.apply(second));
    }

    /** Where the switch leads. */
    String toward(boolean thrown) {
        return thrown ? second : first;
    }

    /** @param number the switch it is bound to, or null; @param text the language file */
    String[] face(Integer number, boolean thrown, BiFunction<String, Object[], String> text) {
        String title = number == null ? text.apply("switch.face.title", new Object[]{name})
                : name.isEmpty() ? text.apply("switch.face.number", new Object[]{number})
                : text.apply("switch.face.named", new Object[]{number, name});
        return new String[]{title.stripTrailing(),
                text.apply(number != null && !thrown ? "switch.face.current" : "switch.face.other", new Object[]{first}),
                text.apply(number != null && thrown ? "switch.face.current" : "switch.face.other", new Object[]{second}),
                text.apply(number == null ? "switch.face.unbound" : "switch.face.click", new Object[0])};
    }
}
