package dev.toka.train;
import cn.nukkit.command.CommandSender;
import dev.toka.i18n.Messages;
import org.junit.Test;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;
public class HelpPagingTest {
 @Test public void helpAcceptsPageAndLimitsOutput() throws Exception {
  Main plugin=new Main();var field=Main.class.getDeclaredField("messages");field.setAccessible(true);
  field.set(plugin,new Messages(getClass().getClassLoader(),Files.createTempDirectory("command-help"),"zh-TW",ignored->{}));
  List<String> lines=new ArrayList<>();
  CommandSender sender=(CommandSender)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{CommandSender.class},(object,method,args)->{
   if(method.getName().equals("hasPermission"))return true;
   if(method.getName().equals("sendMessage")){lines.add(String.valueOf(args[0]));return null;}
   if(method.getReturnType()==boolean.class)return false;
   return null;
  });
  assertTrue(plugin.onCommand(sender,null,"train",new String[]{"help","2"}));
  assertTrue(lines.size()<=8);assertTrue(lines.size()>=3);
  assertTrue(lines.getLast().contains("2/"));assertTrue(lines.getLast().contains("/train help"));
 }
}