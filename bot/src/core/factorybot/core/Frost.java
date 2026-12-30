package factorybot.core;

import java.util.*;

/** Where snow lies, open water turns to ice, and a wheel with ice in it stands still. It stays water next to a torch: light of ten and more keeps it from freezing. */
final class Frost {
    private Frost() {}
    static final String TORCH = "minecraft:torch";
    private static boolean ice(Cells.Info i) { return i.id.equals("minecraft:ice") || i.id.equals("minecraft:frosted_ice"); }
    /** Snow or ice lies about here. */
    static boolean cold(Brain b, int x, int y, int z) {
        if (!b.me.dimension().equals("minecraft:overworld")) return false;
        int n = 0;
        for (int i = -12; i <= 12; i++) for (int j = -12; j <= 12; j++) for (int k = -6; k <= 6; k++) {
            Cells.Info q = b.mem.info(x + i, y + k, z + j);
            if (ice(q) || q.id.equals("minecraft:snow") || q.id.equals("minecraft:snow_block") || q.id.equals("minecraft:powder_snow")) if (++n >= 6) return true;
        }
        return false;
    }
    private static boolean glows(String id) { return id.endsWith("torch") && !id.contains("redstone") && !id.contains("soul") || id.endsWith(":lantern") || id.endsWith("glowstone") || id.endsWith("sea_lantern") || id.endsWith("shroomlight"); }
    static boolean lit(Brain b, int x, int y, int z) {
        for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) for (int k = -2; k <= 4; k++) if (Math.abs(i) + Math.abs(j) + Math.abs(k) <= 4 && glows(b.mem.info(x + i, y + k, z + j).id)) return true;
        return false;
    }
    /** This light is what keeps some water here from freezing: not to be knocked out only because it is in the way. */
    static boolean keeps(Brain b, int x, int y, int z) {
        if (!glows(b.mem.info(x, y, z).id)) return false;
        for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) for (int k = -4; k <= 2; k++) if (Math.abs(i) + Math.abs(j) + Math.abs(k) <= 4) { Cells.Info q = b.mem.info(x + i, y + k, z + j); if (q.is(Cells.WATER) || ice(q)) return cold(b, x, y, z); }
        return false;
    }
    /** A cell for the torch: on something solid, not lower than the water, as near as can be. */
    static int[] spot(Brain b, int x, int y, int z) {
        int[] best = null; double bs = 1e9;
        for (int k = 0; k <= 3; k++) for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) {
            int d = Math.abs(i) + Math.abs(j) + k; if (d > 4 || i == 0 && j == 0 || k == 0 && d < 2) continue;
            int a = x + i, c = y + k, e = z + j;
            Cells.Info here = b.mem.info(a, c, e), low = b.mem.info(a, c - 1, e);
            if (!b.mem.known(a, c, e) || !here.is(Cells.AIR) && !Hands.snow(here) || b.shut(P.pack(a, c, e)) || b.avoid.getOrDefault(P.pack(a, c, e) ^ 31, 0L) > b.tick) continue;
            if (!low.is(Cells.FULL) || low.is(Cells.INTERACT | Cells.CONTAINER | Cells.GRAVITY)) continue;
            double v = d + (k == 0 ? 2.5 : 0) + 0.02 * P.dist(P.pack(a, c, e), b.me.x(), b.me.y(), b.me.z());
            if (v < bs) { bs = v; best = new int[] {a, c, e}; }
        }
        return best;
    }
    /** What has to be done so that the water in this cell stays water, or null. */
    static Task care(Brain b, int x, int y, int z) {
        long p = P.pack(x, y, z);
        Cells.Info i = b.mem.info(x, y, z);
        boolean frozen = ice(i);
        if (b.frost.getOrDefault(p, 0) >= 4 || !frozen && !cold(b, x, y, z)) return null;
        if (!lit(b, x, y, z)) {
            int[] s = spot(b, x, y, z);
            if (s != null) {
                b.frost.merge(p, 1, Integer::sum);
                if (b.bag.count(TORCH) == 0) return new Work.Get(b, Map.of(TORCH, 4), true).within(400);
                b.avoid.put(P.pack(s[0], s[1], s[2]) ^ 31, b.tick + 2400);
                b.event("note", "water freezes here: a torch beside it");
                return new Tasks.Place(b, TORCH, s[0], s[1], s[2], true).within(60);
            }
        }
        // broken ice is water again
        if (frozen) { b.frost.merge(p, 1, Integer::sum); return new Tasks.Mine(b, x, y, z).within(40); }
        return null;
    }
}
