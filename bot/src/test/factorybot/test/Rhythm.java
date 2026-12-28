package factorybot.test;
import factorybot.core.*;
import java.util.*;
/** Ticks from one block breaking to damage starting on the next, vanilla's own 5 tick rest included. Also counts leaves broken. */
public class Rhythm {
    static final Map<String, double[]> OUT = new LinkedHashMap<>();
    static void oak(Sim s, int x, int z, int h, int seed) {
        Random r = new Random(seed);
        for (int k = 0; k < h; k++) s.set(x, 64 + k, z, s.LOG);
        // vanilla oak blob: two wide layers around the top logs, two narrow ones above
        for (int k = h - 3; k <= h; k++) { int rad = k <= h - 2 ? 2 : 1; for (int i = -rad; i <= rad; i++) for (int j = -rad; j <= rad; j++) if (s.get(x + i, 64 + k, z + j) == s.AIR && !(Math.abs(i) == rad && Math.abs(j) == rad && (r.nextInt(2) == 0 || k == h))) s.set(x + i, 64 + k, z + j, s.LEAVES); }
    }
    static double[] stats(List<Integer> g) { List<Integer> l = new ArrayList<>(g); Collections.sort(l); if (l.isEmpty()) return new double[4]; double sum = 0; int fast = 0; for (int i : l) { sum += Math.min(i, 60); if (i <= 8) fast++; } return new double[] {l.size(), l.get(l.size() / 2), sum / l.size(), 100.0 * fast / l.size()}; }
    static Sim run(String k, int seed) throws Exception {
        Sim s = AllTests.sim(); String o; Config c = AllTests.cfg(); Sim.seed = seed;
        Random r = new Random(seed);
        switch (k) {
            case "logs" -> { for (int i = 0; i < 4; i++) oak(s, 6 + i * 7, r.nextInt(9) - 4, 4 + r.nextInt(3), seed * 9 + i); s.give("minecraft:iron_axe", 1); o = "gather logs 16"; }
            case "stone" -> { s.box(6, 64, -4, 14, 68, 4, s.STONE); s.give("minecraft:iron_pickaxe", 1); o = "gather cobblestone 24"; }
            case "vein" -> { s.box(6, 64, -4, 14, 68, 4, s.STONE); s.box(6, 64, -1, 7, 66, 1, s.IRON); s.give("minecraft:iron_pickaxe", 1); o = "gather iron 16"; }
            default -> { s.dark = true; s.groundTop = 40; s.y = 41; s.give("minecraft:iron_pickaxe", 3); s.give("minecraft:torch", 32); s.give("minecraft:cobblestone", 16); o = "gather iron 6"; }
        }
        AllTests.go(s, c, o);
        if (k.equals("tunnel")) s.run(3000); else s.finish(4000);
        return s;
    }
    public static void main(String[] a) throws Exception {
        for (String k : new String[] {"logs", "stone", "vein", "tunnel"}) {
            List<Integer> g = new ArrayList<>(); int leaves = 0, ticks = 0, dug = 0;
            for (int seed = 1; seed <= (k.equals("tunnel") ? 3 : 8); seed++) { Sim s = run(k, seed); g.addAll(s.gaps); leaves += s.leavesDug; ticks += s.ticks; dug += s.dug; if (a.length > 0 && a[0].equals(k) && seed == 1) for (String l : s.gapLog) System.out.println("   " + l); if (s.brain.hasWork() && !k.equals("tunnel")) System.out.println("unfinished " + k + seed + AllTests.where(s)); }
            double[] t = stats(g);
            System.out.printf("%-7s breaks %4.0f  median %4.0f  mean %5.1f  within 8 ticks %3.0f%%  leaves %d  ticks %d dug %d%n", k, t[0], t[1], t[2], t[3], leaves, ticks, dug);
        }
    }
}
