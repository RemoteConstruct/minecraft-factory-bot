package factorybot.core;

import java.util.*;

/** The way of a boat: over open water with room on both sides, round trees, rocks and banks. Only over what I have seen; the unseen may be water and costs more. */
final class Water {
    private static final int MOST = 7000;
    private final Brain b; private final int y; private final Set<Long> bad;
    private final Map<Long, Integer> known = new HashMap<>();
    /** y: the block the water lies in. bad: where I got stuck before. */
    Water(Brain b, int y, Set<Long> bad) { this.b = b; this.y = y; this.bad = bad; }
    private static long k(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }
    /** 2 open water, 1 not seen, 0 something else. */
    private int cell(int x, int z) {
        return known.computeIfAbsent(k(x, z), q -> {
            if (!b.mem.known(x, y, z) || !b.mem.known(x, y + 1, z)) return b.mem.known(x, y + 1, z) && b.mem.info(x, y + 1, z).height > 0.2 ? 0 : 1;
            return b.mem.info(x, y, z).is(Cells.WATER) && b.mem.info(x, y + 1, z).height <= 0.2 && !b.mem.info(x, y + 1, z).is(Cells.LAVA) ? 2 : 0;
        });
    }
    /** What a step into this column costs, or 0 when the boat does not fit there: it is wider than a block. */
    double cost(int x, int z) {
        if (bad.contains(k(x, z))) return 0;
        double c = 1;
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) { int q = cell(x + i, z + j); if (q == 0) return 0; if (q == 1 && i == 0 && j == 0) c += 1.5; }
        for (int i = -2; i <= 2; i += 2) for (int j = -2; j <= 2; j += 2) if (cell(x + i, z + j) == 0) { c += 0.6; break; }
        return c;
    }
    void block(double x, double z) { bad.add(k(P.floor(x), P.floor(z))); }
    /** From here as near to there as the water goes. The first is where I am. */
    List<int[]> way(double fx, double fz, double tx, double tz) {
        int sx = P.floor(fx), sz = P.floor(fz);
        Map<Long, Double> g = new HashMap<>(); Map<Long, Long> from = new HashMap<>(); Set<Long> shut = new HashSet<>();
        PriorityQueue<double[]> open = new PriorityQueue<>(Comparator.comparingDouble(q -> q[0]));
        long start = k(sx, sz), best = start; double bh = Math.hypot(tx - fx, tz - fz); int n = 0;
        g.put(start, 0.0); open.add(new double[] {bh, sx, sz});
        while (!open.isEmpty() && n++ < MOST) {
            double[] q = open.poll(); int x = (int) q[1], z = (int) q[2]; long p = k(x, z);
            if (!shut.add(p)) continue;
            double h = Math.hypot(tx - x - 0.5, tz - z - 0.5), gp = g.get(p);
            if (h < bh - 0.5) { bh = h; best = p; }
            if (h < 3) break;
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
                if (i == 0 && j == 0) continue;
                long r = k(x + i, z + j); if (shut.contains(r)) continue;
                double c = cost(x + i, z + j);
                // close to where I lie at the bank there may be no room yet: out of there anyhow
                if (c == 0) { if (Math.abs(x + i - sx) > 2 || Math.abs(z + j - sz) > 2 || cell(x + i, z + j) == 0 || bad.contains(r)) continue; c = 6; }
                double ng = gp + c * (i != 0 && j != 0 ? 1.415 : 1);
                if (ng < g.getOrDefault(r, 1e18)) { g.put(r, ng); from.put(r, p); open.add(new double[] {ng + Math.hypot(tx - x - i - 0.5, tz - z - j - 0.5), x + i, z + j}); }
            }
        }
        LinkedList<int[]> l = new LinkedList<>();
        for (Long p = best; p != null; p = from.get(p)) l.addFirst(new int[] {(int) (p >> 32), (int) (long) p});
        return l;
    }
    /** Can the boat go straight from here to there? */
    boolean straight(double x0, double z0, double x1, double z1) {
        double l = Math.hypot(x1 - x0, z1 - z0); int n = (int) Math.ceil(l / 0.5);
        for (int i = 1; i <= n; i++) { double x = x0 + (x1 - x0) * i / n, z = z0 + (z1 - z0) * i / n; if (Math.hypot(x - x0, z - z0) > 1.5 && cost(P.floor(x), P.floor(z)) == 0) return false; }
        return true;
    }
    /** How much nearer to the goal the water takes me from here. */
    static double gain(Brain b, int x, int y, int z, double tx, double tz) { List<int[]> l = new Water(b, y, Set.of()).way(x + 0.5, z + 0.5, tx, tz); int[] e = l.get(l.size() - 1); return Math.hypot(tx - x, tz - z) - Math.hypot(tx - e[0], tz - e[1]); }
}
