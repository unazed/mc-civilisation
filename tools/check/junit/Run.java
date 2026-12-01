import java.lang.reflect.*; import java.io.*; import java.nio.file.*;
public class Run { public static void main(String[] a) throws Exception { int ok=0,bad=0;
  for (String cn : a) { Class<?> c=Class.forName(cn); for (Method m : c.getDeclaredMethods()) { if(!m.isAnnotationPresent(org.junit.jupiter.api.Test.class)) continue;
    Constructor<?> k=c.getDeclaredConstructor(); k.setAccessible(true); Object o=k.newInstance(); m.setAccessible(true);
    try { m.invoke(o); ok++; } catch (InvocationTargetException e) { bad++; System.out.println("FAIL "+cn+"."+m.getName()+": "+e.getCause()); } } }
  System.out.println(ok+" passed, "+bad+" failed"); } }
