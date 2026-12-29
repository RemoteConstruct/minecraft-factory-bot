package factorybot.core;
import java.nio.file.*; import java.util.*;
/** Every ore of a kind in a remembered place, and what touches it: java factorybot.core.Ores dir x y z r word. */
public final class Ores { public static void main(String[] a) { Cells c = new Cells(); Mem m = new Mem(c); MemStore s = new MemStore(Path.of(a[0]), m, Runnable::run); int x = Integer.parseInt(a[1]), y = Integer.parseInt(a[2]), z = Integer.parseInt(a[3]), r = Integer.parseInt(a[4]); s.around(x, z); s.around(x, z);
 for (int j = y - r; j <= y + r; j++) for (int p = x - r; p <= x + r; p++) for (int q = z - r; q <= z + r; q++) if (m.known(p, j, q) && m.info(p, j, q).id.contains(a[5])) { StringBuilder b = new StringBuilder(); for (int[] d : Avatar.FACE) b.append(' ').append(m.known(p + d[0], j + d[1], q + d[2]) ? Names.path(m.info(p + d[0], j + d[1], q + d[2]).state) : "?"); System.out.println(p + " " + j + " " + q + " " + m.info(p, j, q).id + ":" + b); } } }
