package dev.toka.train;

import static org.junit.Assert.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.Test;

/** Both languages have the same keys with the same arguments. */
public class LangFilesTest {
    private static Map<String, Object> read(String language) throws Exception {
        var all = new TreeMap<String, Object>();
        flatten("", new org.yaml.snakeyaml.Yaml().load(Files.readString(Path.of("src/main/resources/lang/" + language + ".yml"))), all);
        return all;
    }

    private static void flatten(String at, Object value, Map<String, Object> out) {
        if (value instanceof Map<?, ?> map) map.forEach((key, child) -> flatten(at + "." + key, child, out));
        else {
            var args = new TreeSet<String>();
            var matcher = Pattern.compile("\\$\\{\\d+}").matcher(String.valueOf(value));
            while (matcher.find()) args.add(matcher.group());
            out.put(at, args);
        }
    }

    @Test public void sameKeysAndArguments() throws Exception {
        assertEquals(read("zh-TW"), read("en-US"));
    }
}
