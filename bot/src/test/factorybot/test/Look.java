package factorybot.core;
import java.nio.file.*; import java.util.*;
public final class Look { public static void main(String[] a) { Cells c = new Cells(); Mem m = new Mem(c); MemStore s = new MemStore(Path.of(a[0]), m, Runnable::run); int x = Integer.parseInt(a[1]), y = Integer.parseInt(a[2]), z = Integer.parseInt(a[3]), r = Integer.parseInt(a[4]), h = Integer.parseInt(a[5]); s.around(x, z); s.around(x, z);
 Map<String, Character> k = new LinkedHashMap<>(); String n = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVW";
 for (int j = y + h; j >= y - h; j--) { System.out.println("y " + j + "  x " + (x - r) + ".. z down from " + (z - r)); for (int q = z - r; q <= z + r; q++) { StringBuilder b = new StringBuilder(); for (int p = x - r; p <= x + r; p++) { String i = m.known(p, j, q) ? m.info(p, j, q).id : "?"; b.append(i.equals("?") ? '?' : i.endsWith("air") ? '.' : k.computeIfAbsent(i, w -> n.charAt(Math.min(n.length() - 1, k.size())))); } System.out.println(b); } }
 System.out.println(k); } }
