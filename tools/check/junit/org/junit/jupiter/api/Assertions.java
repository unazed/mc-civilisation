package org.junit.jupiter.api;
public final class Assertions {
  static void fail(String m){ throw new AssertionError(m); }
  public static void assertEquals(double e,double a,double d){ if(!(Double.doubleToLongBits(e)==Double.doubleToLongBits(a)||Math.abs(e-a)<=d)) fail("expected "+e+" got "+a); }
  public static void assertEquals(double e,double a,double d,String m){ if(!(Double.doubleToLongBits(e)==Double.doubleToLongBits(a)||Math.abs(e-a)<=d)) fail(m+": expected "+e+" got "+a); }
  public static void assertEquals(Object e,Object a){ if(!java.util.Objects.equals(e,a)) fail("expected "+e+" got "+a); }
  public static void assertEquals(Object e,Object a,String m){ if(!java.util.Objects.equals(e,a)) fail(m+": expected "+e+" got "+a); }
  public static void assertEquals(long e,long a){ if(e!=a) fail("expected "+e+" got "+a); }
  public static void assertEquals(int e,int a){ if(e!=a) fail("expected "+e+" got "+a); }
  public static void assertTrue(boolean b){ if(!b) fail("expected true"); }
  public static void assertTrue(boolean b,String m){ if(!b) fail(m); }
  public static void assertFalse(boolean b){ if(b) fail("expected false"); }
  public static void assertFalse(boolean b,String m){ if(b) fail(m); }
  public static void assertNull(Object o){ if(o!=null) fail("expected null got "+o); }
  public static void assertNotNull(Object o){ if(o==null) fail("expected not null"); }
  public static void assertNotEquals(Object e,Object a){ if(java.util.Objects.equals(e,a)) fail("expected different from "+e); }
  public static <T extends Throwable> T assertThrows(Class<T> c, Executable ex){ try{ ex.execute(); }catch(Throwable t){ if(c.isInstance(t)) return c.cast(t); fail("wrong exception "+t);} fail("no exception"); return null; }
  public static void assertArrayEquals(double[] e,double[] a,double d){ if(e.length!=a.length) fail("length "+e.length+" vs "+a.length); for(int i=0;i<e.length;i++) assertEquals(e[i],a[i],d); }
  public static void assertArrayEquals(Object[] e,Object[] a){ if(!java.util.Arrays.equals(e,a)) fail("arrays differ"); }
  public interface Executable { void execute() throws Throwable; }
}
