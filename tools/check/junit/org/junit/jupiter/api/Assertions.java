package org.junit.jupiter.api;
public final class Assertions { public static void assertEquals(Object a, Object b){ if(!java.util.Objects.equals(a,b)) throw new AssertionError("expected "+a+" got "+b);}
 public static void assertEquals(int a,int b){ if(a!=b) throw new AssertionError("expected "+a+" got "+b);}
 public static void assertEquals(long a,long b){ if(a!=b) throw new AssertionError("expected "+a+" got "+b);}
 public static void assertTrue(boolean c, String m) { assertTrue(c); }
 public static void assertTrue(boolean c){ if(!c) throw new AssertionError("expected true");}
 public static void assertFalse(boolean c){ if(c) throw new AssertionError("expected false");}  public static void assertEquals(double e, double a, double d){ if(Math.abs(e-a)>d) throw new AssertionError("expected "+e+" got "+a);}
 public static void assertArrayEquals(double[] e, double[] a, double d){ if(e.length!=a.length) throw new AssertionError("length "+e.length+" vs "+a.length); for(int i=0;i<e.length;i++) if(Math.abs(e[i]-a[i])>d) throw new AssertionError("at "+i+": expected "+java.util.Arrays.toString(e)+" got "+java.util.Arrays.toString(a));}
}
