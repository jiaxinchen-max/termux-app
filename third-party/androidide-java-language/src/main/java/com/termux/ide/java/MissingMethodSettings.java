package com.termux.ide.java;
public final class MissingMethodSettings {
 private static final ThreadLocal<int[]> VALUE=new ThreadLocal<>();
 public static int width(){int[] value=VALUE.get();return value==null?4:value[0];}
 public static boolean softTabs(){int[] value=VALUE.get();return value==null||value[1]!=0;}
 public static AutoCloseable with(int width,boolean soft){int[] old=VALUE.get();VALUE.set(new int[]{width,soft?1:0});return ()->{if(old==null)VALUE.remove();else VALUE.set(old);};}
}
