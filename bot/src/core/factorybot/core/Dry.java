package factorybot.core;

import java.util.*;

/** Where to begin a mine: not over ground that was full of water every time I dug there. */
final class Dry {
    private Dry() {}
    /** Water under the ground I have seen, by columns of sixteen. */
    private static Map<Long, Integer> wet(Brain b) {
        Map<Long, Integer> m = new HashMap<>();
        b.scanNear(i -> i.is(Cells.WATER), 260, (p, d) -> { if (P.y(p) < 57) m.merge(P.pack(P.x(p) >> 4, 0, P.z(p) >> 4), 1, Integer::sum); });
        for (long p : b.leaks) m.merge(P.pack(P.x(p) >> 4, 0, P.z(p) >> 4), 40, Integer::sum);
        return m;
    }
    private static double at(Map<Long, Integer> m, int x, int z) {
        double n = 0;
        for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) n += Math.min(400, m.getOrDefault(P.pack((x >> 4) + i, 0, (z >> 4) + k), 0)) * (i == 0 && k == 0 ? 1 : 0.4);
        return Math.min(60, n / 8);
    }
    /** A place on the land with less water below than here, worth the walk; or null to stay. */
    static int[] spot(Brain b) {
        Map<Long, Integer> m = wet(b);
        int hx = P.floor(b.me.x()), hz = P.floor(b.me.z());
        double here = at(m, hx, hz) - Math.min(16, b.me.y() - 63) * 0.6;
        if (here < 14) return null;
        int[] best = null; double bs = here - 10;
        for (int dx = -128; dx <= 128; dx += 8) for (int dz = -128; dz <= 128; dz += 8) {
            int x = hx + dx, z = hz + dz;
            double d = Math.hypot(dx, dz);
            if (d < 20 || d * 0.22 >= bs + 10 || b.foreign(x, z)) continue;
            for (int y = 110; y > 62; y--) {
                if (!b.mem.known(x, y, z) || b.mem.info(x, y, z).height <= 0 && !b.mem.info(x, y, z).is(Cells.WATER)) continue;
                Cells.Info f = b.mem.info(x, y, z);
                if (f.is(Cells.LEAVES | Cells.LOG)) continue;
                if (!f.is(Cells.FULL) || b.stations.inside(b.me.dimension(), x, y + 1, z) || b.zoned(x, y, z)) break;
                double s = at(m, x, z) + d * 0.22 - Math.min(16, y + 1 - 63) * 0.6;
                if (s < bs) { bs = s; best = new int[] {x, y + 1, z}; }
                break;
            }
        }
        return best;
    }
}
