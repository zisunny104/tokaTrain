package dev.toka.train;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.*;

public class NpcSettingsTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static NpcSettings.Conductor conductor(String... services) {
        return new NpcSettings.Conductor("guard", "world", 1.5, 64, -2.5, 90, "列車長", "阿明", List.of(services));
    }

    @Test public void savedSettingsAreReadBack() throws IOException {
        Path file = folder.getRoot().toPath().resolve("npcs.yml");
        var settings = new NpcSettings(file);
        settings.load();
        settings.put("north", conductor("fare", "run:loop:3"));
        settings.driver("guard", "阿明");
        var again = new NpcSettings(file);
        again.load();
        assertEquals(conductor("fare", "run:loop:3"), again.conductors().get("north"));
        assertEquals("guard", again.driverPack());
        assertTrue(again.remove("north"));
        assertFalse(again.remove("north"));
    }

    @Test public void aBrokenFileIsNeverOverwritten() throws IOException {
        Path file = folder.newFile().toPath();
        Files.writeString(file, "conductors: [");
        var settings = new NpcSettings(file);
        assertThrows(IOException.class, settings::load);
        assertThrows(IOException.class, () -> settings.put("north", conductor()));
        assertEquals("conductors: [", Files.readString(file));
    }

    @Test public void keysOfDriversAreTaken() {
        assertTrue(NpcSettings.validKey("north-1"));
        assertFalse(NpcSettings.validKey("driver-car"));
        assertFalse(NpcSettings.validKey("North"));
    }

    @Test public void oneServiceIsAClickAndMoreAreAMenu() {
        Map<String, Object> one = NpcSettings.overrides(conductor("run:loop:3"), key -> key);
        Map<?, ?> click = (Map<?, ?>) one.get("click");
        assertEquals("train.run", click.get("action"));
        assertEquals(Map.of("route", "loop", "cars", "3"), click.get("args"));
        assertFalse(one.containsKey("buttons"));
        Map<String, Object> two = NpcSettings.overrides(conductor("fare", "run:loop:1"), key -> key);
        assertEquals(2, ((List<?>) two.get("buttons")).size());
        assertFalse(two.containsKey("click"));
        assertEquals(Map.of("title", "列車長", "name", "阿明"), NpcSettings.overrides(conductor(), key -> key));
    }

    @Test public void cooldownCountsDownPerPlayer() {
        long[] now = {0};
        var cooldown = new Cooldown(() -> now[0]);
        UUID one = UUID.randomUUID(), other = UUID.randomUUID();
        cooldown.start(one, 60);
        assertEquals(60, cooldown.left(one));
        assertEquals(0, cooldown.left(other));
        now[0] = 59_001;
        assertEquals(1, cooldown.left(one));
        now[0] = 60_000;
        assertEquals(0, cooldown.left(one));
    }
}
