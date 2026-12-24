package dev.toka.train;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PackInstallerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final UUID uuid = UUID.randomUUID();

    private void add(String id, UUID key, int v) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(id + "/train.yml"));
            zip.write(("id: "+id+"\nuuid: "+key+"\nformat: 1\nversion: "+v+".0.0\nname: Test\nmax-speed: 80\nacceleration: 1\nbraking: 1\n").getBytes());
        }
        PackInstaller.install(temp.getRoot().toPath().resolve("trains"),new ByteArrayInputStream(bytes.toByteArray()));
    }

    @Test public void bundled() throws IOException {
        Path root = temp.getRoot().toPath();
        var warnings = new ArrayList<String>();
        PackInstaller.startup(root, warnings::add);
        PackInstaller.startup(root, warnings::add);
        assertTrue(warnings.toString(),warnings.isEmpty());
        var car = TrainModels.read(root.resolve("trains/trackcheck/train.yml"));
        var tower = TrainModels.read(root.resolve("trains/catenary/train.yml"));
        assertFalse(tower.controls().doors());
        assertEquals("lift",tower.controls().five());
        assertEquals("boom",tower.controls().six());
        assertTrue(car.controls().doors());
        assertEquals("left",car.controls().five());
        assertNotEquals(car.identity().uuid(),tower.identity().uuid());
        assertEquals(Set.of(5,7),car.rows());
        assertEquals("toka:trackcheck",car.entity());
        assertTrue(Files.exists(root.resolve("trains/trackcheck/resource_pack/manifest.json")));
        assertFalse(Files.exists(root.resolve("pack-backups")));
    }

    @Test public void equipmentInterlocks() {
        var state = new Equipment.State();
        assertFalse(state.change("boom",true));
        assertTrue(state.change("lift",false));
        assertTrue(state.change("beacon",true));
        assertTrue(state.change("lights",true));
        assertFalse(state.change("reset",true));
        assertEquals(196,state.code());
        for(int i=0;i<3;i++) {
            state.change("boom",false);
            assertEquals(0,state.limit());
        }
        state.change("boom",false);
        assertEquals(5,state.limit());
        state.change("reset",false);
        assertEquals(80,state.limit());
        assertEquals(0,state.code());
        assertEquals(Equipment.DEFAULT, Equipment.read(Map.of()));
        assertThrows(IllegalArgumentException.class,()->Equipment.read(Map.of("controls",
            Map.of("doors",false,"slot-5","left","slot-6","boom","menu",List.of("boom")))));
    }

    @Test public void upgrade() throws IOException {
        Path root = temp.getRoot().toPath();
        Path file = Files.createDirectories(root.resolve("trains")).resolve("demo/train.yml");
        add("demo",uuid,1);
        assertThrows(IOException.class,()->add("demo",UUID.randomUUID(),2));
        assertThrows(IOException.class,()->add("other",uuid,2));
        assertThrows(IOException.class,()->add("../escape",uuid,2));
        add("demo",uuid,2);
        add("demo",uuid,1);
        assertTrue(Files.readString(file).contains("2.0.0"));
        try (var paths = Files.walk(root.resolve("pack-backups"))) {
            assertTrue(paths.anyMatch(p -> p.endsWith("train.yml")));
        }
        Files.writeString(file,"# local",StandardOpenOption.APPEND);
        assertThrows(IOException.class,()->add("demo",uuid,3));
        assertTrue(Files.readString(file).endsWith("# local"));
    }
    @Test public void anOlderStandardPackIsReplacedAndKeptAside() throws Exception {
        var root = java.nio.file.Files.createTempDirectory("standard");
        var jar = root.resolve("plugin.jar");
        try (var out = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(jar))) {
            out.putNextEntry(new java.util.zip.ZipEntry("trains/standard/resource_pack/manifest.json"));
            out.write("{\"header\":{\"uuid\":\"a\",\"version\":[0,22,0]}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        var installed = root.resolve("trains/standard/resource_pack");
        java.nio.file.Files.createDirectories(installed);
        String old = "{\"header\": {\"uuid\": \"a\", \"version\": [\n 0,\n 21,\n 0\n ]}}";
        java.nio.file.Files.writeString(installed.resolve("manifest.json"), old);
        TrainPacks.extract(root, jar.toFile());
        org.junit.Assert.assertTrue(java.nio.file.Files.readString(installed.resolve("manifest.json")).contains("22"));
        org.junit.Assert.assertEquals(old, java.nio.file.Files.readString(installed.resolveSibling("resource_pack.previous").resolve("manifest.json")));
        // Somebody's own pack, under another id, is left alone.
        java.nio.file.Files.writeString(installed.resolve("manifest.json"), old.replace("\"a\"", "\"b\""));
        TrainPacks.extract(root, jar.toFile());
        org.junit.Assert.assertTrue(java.nio.file.Files.readString(installed.resolve("manifest.json")).contains("\"b\""));
    }
}
