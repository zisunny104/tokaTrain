package dev.toka.train;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import static org.junit.Assert.*;

public class FareConfigTest {
    @Rule public TemporaryFolder folder=new TemporaryFolder();
    @Test public void changingFarePreservesOtherSettingsAndComments() throws Exception {
        Path file=folder.newFile().toPath();
        String source="# server\r\nspeed: 0.3\r\nfare: # price\r\n  # keep this\r\n  price: 5 # amount\r\n  currency: money # currency\r\n  extra: true\r\nnext: keep\r\n";
        Files.writeString(file,source);var snapshot=FareConfig.read(file);
        FareConfig.save(file,snapshot,0,"gold");String result=Files.readString(file);
        assertTrue(result.contains("speed: 0.3\r\n"));assertTrue(result.contains("# keep this\r\n"));
        assertTrue(result.contains("price: 0 # amount\r\n"));assertTrue(result.contains("currency: 'gold' # currency\r\n"));
        assertTrue(result.contains("extra: true\r\nnext: keep\r\n"));
        assertEquals(0,FareConfig.read(file).price());assertEquals("gold",FareConfig.read(file).currency());
    }
    @Test public void externalChangesPreventSavingAndLeaveLatestFileIntact() throws Exception {
        Path file=folder.newFile().toPath();Files.writeString(file,"fare:\n  price: 5\n  currency: money\n");
        var snapshot=FareConfig.read(file);String external=snapshot.source()+"speed: 0.4\n";Files.writeString(file,external);
        try{FareConfig.save(file,snapshot,10,"gold");fail("Stale form");}catch(FareConfig.Changed expected){}
        assertEquals(external,Files.readString(file));
    }
    @Test public void omittedFareFieldsUseDefaultsAndCanBeAddedWithoutResettingSettings() throws Exception {
        Path file=folder.newFile().toPath();Files.writeString(file,"speed: 0.7\n# final comment\n");
        var snapshot=FareConfig.read(file);assertEquals(5,snapshot.price());
        FareConfig.save(file,snapshot,25,"money");assertTrue(Files.readString(file).startsWith(snapshot.source()));
        assertEquals(25,FareConfig.read(file).price());
        Files.writeString(file,"fare:\n  extra: keep\nnext: true\n");
        FareConfig.save(file,FareConfig.read(file),7,"money");assertTrue(Files.readString(file).contains("extra: keep\n"));
        assertEquals(7,FareConfig.read(file).price());
    }
    @Test public void invalidValuesAndUnsupportedLayoutsNeverOverwriteTheFile() throws Exception {
        Path file=folder.newFile().toPath();String source="fare: {price: 5, currency: money}\nother: keep\n";Files.writeString(file,source);
        var snapshot=FareConfig.read(file);
        for(long price:new long[]{-1,5})try{FareConfig.save(file,snapshot,price,"money");fail("Invalid or unsupported");}catch(IllegalArgumentException expected){}
        try{FareConfig.save(file,snapshot,5,"money\nextra: true");fail("Injection");}catch(IllegalArgumentException expected){}
        assertEquals(source,Files.readString(file));
    }
}
