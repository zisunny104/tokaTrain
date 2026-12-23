package dev.toka.train;

import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class TrainModelsTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void migrationPreservesSettingsAndRunsOnce() throws Exception {
        Path dir = folder.newFolder().toPath(), config = dir.resolve("config.yml");
        String old = "car-speed: 0.7 # note\r\nspeed: 0.3\r\nfare:\r\n  price: 6\r\n";
        Files.writeString(config, old);
        TrainModels models = TrainModels.load(dir, Assert::fail);
        assertEquals(80, models.maximum());
        assertEquals(0.7, models.limit(models.resolve("standard")), 1e-8);
        String updated = Files.readString(config);
        assertTrue(updated.contains("max-speed: 80 # note\r\nspeed: 0.3\r\nfare:\r\n  price: 6"));
        assertEquals(models, TrainModels.load(dir, Assert::fail));
        assertEquals(updated, Files.readString(config));
        try (var backups = Files.newDirectoryStream(dir, "*.bak")) {
            var it = backups.iterator();
            assertEquals(old, Files.readString(it.next()));
            assertFalse(it.hasNext());
        }
    }

    @Test public void reloadKeepsCustomModelsAndRejectsBadParameters() throws Exception {
        Path dir = folder.newFolder().toPath(), files = Files.createDirectory(dir.resolve("models"));
        Files.writeString(dir.resolve("config.yml"), "max-speed: 70\ndefault-model: metro\n");
        String metro = "name: Metro\nmax-speed: 120\nacceleration: 1.0\nbraking: 1.2\n";
        Files.writeString(files.resolve("metro.yml"), metro);
        Files.writeString(files.resolve("bad.yml"), metro.replace("1.2", ".nan"));
        List<String> warnings = new ArrayList<>();
        TrainModels models = TrainModels.load(dir, warnings::add);
        assertEquals(1, warnings.size());
        assertFalse(models.entries().containsKey("bad"));
        var model = models.resolve("missing");
        assertEquals("metro", model.id());
        assertEquals(70, models.limit(model) * 72, 1e-8);
        assertEquals(metro, Files.readString(files.resolve("metro.yml")));
        assertEquals(0.0025, model.powerPerTick(), 1e-8);
        assertEquals(0.003, model.brakePerTick(), 1e-8);
    }

    @Test public void bodyAndOverridesLoadWithoutChangingStandard() throws Exception {
        Path dir = folder.newFolder().toPath(), files = Files.createDirectory(dir.resolve("models"));
        Files.writeString(dir.resolve("config.yml"), "max-speed: 80\ndefault-model: standard\n");
        Files.writeString(files.resolve("express.yml"), """
                name: Express
                body: long
                max-speed: 80
                acceleration: 1
                braking: 1.2
                pantograph: false
                click-doors: true
                door-seconds: 0
                seat-height: 1.4
                """);
        var models = TrainModels.load(dir, Assert::fail);
        var express = models.resolve("express");
        assertEquals(CarBody.LONG, express.body());
        assertFalse(express.pantograph());
        assertTrue(express.clickDoors());
        assertEquals(0, express.doorSeconds().intValue());
        assertEquals(1.4, express.seatHeight(), 1e-8);
        assertEquals(CarBody.STANDARD, express.withBody(CarBody.STANDARD).body());
        assertEquals(TrainModels.STANDARD, models.resolve("standard"));
    }

    @Test public void standardUsesSamePackFilesAndPreservesEdits() throws Exception {
        Path dir = folder.newFolder().toPath();
        Files.writeString(dir.resolve("config.yml"), "max-speed: 80\ndefault-model: standard\n");
        assertEquals(TrainModels.STANDARD, TrainModels.load(dir, Assert::fail).resolve("standard"));
        Path pack = dir.resolve("trains/standard");
        Files.writeString(pack.resolve("seats.yml"), "rows: [5, 7]\nseat-height: 1.4\n");
        Files.writeString(pack.resolve("doors.yml"), "click-doors: false\ndoor-seconds: 4\n");
        Files.writeString(pack.resolve("train.yml"), Files.readString(pack.resolve("train.yml")).replace("80", "65"));
        var saved = TrainModels.load(dir, Assert::fail).resolve("standard");
        assertEquals(65, saved.speed(), 0);
        assertTrue(saved.availableRow(5));
        assertFalse(saved.availableRow(6));
        assertEquals(1.4, saved.seatHeight(), 0);
        assertFalse(saved.clickDoors());
        assertEquals(4, saved.doorSeconds().intValue());
        assertEquals(saved, TrainModels.load(dir, Assert::fail).resolve("standard"));
    }

    @Test public void modelCarCapNeverRaisesTheServers() throws Exception {
        assertEquals(8, TrainModels.STANDARD.maxCars(8));
        Path spec = folder.newFolder("work").toPath().resolve("train.yml");
        Files.writeString(spec, "id: work\nname: Work\nmax-speed: 80\nacceleration: 1.6\nbraking: 1.6\nmax-cars: 2\n");
        var capped = TrainModels.read(spec);
        assertEquals(2, capped.maxCars(8));
        assertEquals(1, capped.maxCars(1));
    }

    @Test public void weakBrakesCanStopFromEighty() {
        var model = new TrainModels.Model("slow", "Slow", 80, 1, 0.2);
        var straight = new ArrayList<Track.Pos>();
        for (int z = 0; z < 13; z++) straight.add(new Track.Pos(0,0,z));
        Drive d = new Drive((x,y,z) -> x == 0 && y == 0 && z <= 2400 ? 0 : -1, new Drive.Ground() {
            public boolean powered(Track.Pos pos) { return false; }
            public boolean loaded(int x, int z) { return true; }
        }, straight, false, (p,s) -> true, model);
        double peak = 0;
        Drive.State state = Drive.State.MOVING;
        for (int i = 0; i < 6000 && state == Drive.State.MOVING; i++) {
            double before = d.speed;
            state = d.tick(2, Drive.MAX_SPEED);
            if (i == 0) assertEquals(0.0025, d.speed, 1e-8);
            if (before > 0.03) assertTrue(before - d.speed < 0.00052);
            peak = Math.max(peak, d.speed);
        }
        assertEquals(Drive.MAX_SPEED, peak, 1e-8);
        assertEquals(Drive.State.END, state);
        assertEquals(2400, d.head().z());
    }
}
