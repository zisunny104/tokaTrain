package dev.toka.train;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
public class RoutesStorageTest {
 @Rule public TemporaryFolder folder=new TemporaryFolder();
 private Routes.Route route(){return new Routes.Route("world",true,List.of(new Track.Pos(0,64,0),new Track.Pos(1,64,0)),Map.of(),0,1);}
 @Test public void externalEditsArePreservedAndMemoryIsRolledBack() throws Exception {
  Path file=folder.newFolder().toPath().resolve("routes.yml");Routes first=new Routes(file.toFile());first.put("first",route());
  Routes external=new Routes(file.toFile());external.put("other",route());String latest=Files.readString(file);
  try{first.put("lost",route());fail("Stale writer");}catch(Routes.Changed expected){}
  assertNull(first.get("lost"));assertEquals(latest,Files.readString(file));first.load();assertNotNull(first.get("other"));
 }
 @Test public void failedSaveDoesNotAddAnInMemoryRoute() throws Exception {
  Path file=folder.newFolder().toPath().resolve("routes.yml");Routes routes=new Routes(file.toFile());Files.createDirectory(file);
  try{routes.put("route",route());fail("Cannot write directory");}catch(IllegalStateException expected){}
  assertNull(routes.get("route"));assertTrue(Files.isDirectory(file));
 }
 @Test public void renamePersistsOneFinalStateAndStaleRenameKeepsTheOriginal() throws Exception {
  Path file=folder.newFolder().toPath().resolve("routes.yml");Routes routes=new Routes(file.toFile());routes.put("before",route());
  assertTrue(routes.rename("before","after"));Routes loaded=new Routes(file.toFile());assertNull(loaded.get("before"));assertNotNull(loaded.get("after"));
  Files.writeString(file,Files.readString(file)+"# external\n");
  try{routes.rename("after","another");fail("Stale rename");}catch(Routes.Changed expected){}
  assertNotNull(routes.get("after"));assertNull(routes.get("another"));
 }
 @Test public void invalidReloadKeepsLastValidRoutes() throws Exception {
  Path file=folder.newFolder().toPath().resolve("routes.yml");Routes routes=new Routes(file.toFile());routes.put("valid",route());
  String invalid="bad:\n  world: world\n  points: ['x,64,0', '1,64,0']\n";Files.writeString(file,invalid);
  try{routes.load();fail("Invalid coordinates");}catch(NumberFormatException expected){}
  assertNotNull(routes.get("valid"));assertNull(routes.get("bad"));assertEquals(invalid,Files.readString(file));
 }
}