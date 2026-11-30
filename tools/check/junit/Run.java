import java.lang.reflect.*;
public class Run { public static void main(String[] a) throws Exception { Class<?> c=Class.forName(a[0]); int pass=0,fail=0;
 for(Method m:c.getDeclaredMethods()) if(m.isAnnotationPresent(org.junit.jupiter.api.Test.class)){ m.setAccessible(true); var ctor=c.getDeclaredConstructor(); ctor.setAccessible(true);
  try{ m.invoke(ctor.newInstance()); pass++; System.out.println("PASS "+m.getName()); }catch(InvocationTargetException e){ fail++; System.out.println("FAIL "+m.getName()+": "+e.getCause()); } }
 System.out.println(pass+" passed, "+fail+" failed"); if(fail>0) System.exit(1);} }
