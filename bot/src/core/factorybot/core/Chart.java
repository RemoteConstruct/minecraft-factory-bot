package factorybot.core;

import it.unimi.dsi.fastutil.longs.*;
import java.util.*;
import java.util.function.Predicate;

/**
 * What a map mod shows of the loaded land: for every fourth block the height and kind of the topmost block, as seen from the sky.
 * Never anything below that. It only helps to choose where to walk; digging and building still go by what the eyes have seen.
 */
final class Chart {
    static final int STEP = 4, REACH = 30;
    private static final int[][] RING;
    static {
        List<int[]> l = new ArrayList<>();
        for (int x = -REACH; x <= REACH; x++) for (int z = -REACH; z <= REACH; z++) if (x * x + z * z <= REACH * REACH) l.add(new int[] {x, z});
        l.sort(Comparator.comparingInt(a -> a[0] * a[0] + a[1] * a[1]));
        RING = l.toArray(new int[0][]);
    }
    private final Brain b;
    private final Long2LongOpenHashMap cells = new Long2LongOpenHashMap();
    private String dim = "";
    private int i, cx, cz;
    private long rest;
    private boolean once;
    Chart(Brain b) { this.b = b; cells.defaultReturnValue(Long.MIN_VALUE); }

    void tick() {
        Avatar a = b.me;
        if (!a.hasSky()) return;
        if (!dim.equals(a.dimension())) { dim = a.dimension(); cells.clear(); i = 0; rest = 0; once = false; cx = P.floor(a.x()) >> 2; cz = P.floor(a.z()) >> 2; }
        int nx = P.floor(a.x()) >> 2, nz = P.floor(a.z()) >> 2;
        if (i >= RING.length) {
            if (b.tick < rest && Math.abs(nx - cx) + Math.abs(nz - cz) < 5) return;
            i = 0; cx = nx; cz = nz;
            if (cells.size() > 80000) cells.clear();
        }
        for (int n = 0; n < 32 && i < RING.length; n++, i++) {
            int x = cx + RING[i][0], z = cz + RING[i][1];
            int[] s = b.eye.surface(x * STEP + 2, z * STEP + 2);
            if (s != null && s[1] >= 0) cells.put(P.pack(x, 0, z), (long) s[0] << 32 | s[1]);
        }
        if (i >= RING.length) { rest = b.tick + 600; once = true; }
    }
    /** A whole round has been drawn since we came here. */
    boolean ready() { return once && !cells.isEmpty(); }
    /** Height of the surface near there, or the lowest number when not drawn. */
    int height(int x, int z) { long v = cells.get(P.pack(x >> 2, 0, z >> 2)); return v == Long.MIN_VALUE ? Integer.MIN_VALUE : (int) (v >> 32); }
    private Cells.Info top(long v) { return b.mem.cells().info((int) v); }

    private final Map<String, Cells.Info> logs = new HashMap<>();
    /** The block itself lies open there, or the crown of a tree that has it for a trunk. */
    private boolean shows(Predicate<Cells.Info> want, Cells.Info i) {
        if (want.test(i)) return true;
        if (!i.is(Cells.LEAVES) || !i.id.endsWith("_leaves")) return false;
        return want.test(logs.computeIfAbsent(i.id, k -> new Cells.Info(k.substring(0, k.length() - 7) + "_log[axis=y]", Cells.FULL | Cells.OPAQUE | Cells.LOG, 1, 2, "axe", false)));
    }
    /** The middle of a wide level piece of open ground, not far from a point: x, y, z, or null when the map shows none. Machines need room side by side. */
    int[] flat(double x0, double z0, double most) { return flat(x0, z0, most, List.of()); }
    /** The same, but not near those I have looked at already. */
    int[] flat(double x0, double z0, double most, List<int[]> not) {
        int[] best = null; double bs = 1e9;
        for (long k : cells.keySet().toLongArray()) {
            int cx = P.x(k), cz = P.z(k);
            double d = Math.hypot(cx * STEP + 2 - x0, cz * STEP + 2 - z0);
            if (d > most || d * 0.6 - 60 >= bs) continue;
            boolean had = false; for (int[] q : not) had |= Math.hypot(cx * STEP + 2 - q[0], cz * STEP + 2 - q[2]) < 40;
            if (had) continue;
            long v = cells.get(k);
            int y = (int) (v >> 32);
            if (y < 62 || !plain(v)) continue;
            boolean ok = true;
            for (int i = -2; i <= 2 && ok; i++) for (int j = -2; j <= 2 && ok; j++) { long q = cells.get(P.pack(cx + i, 0, cz + j)); ok = q != Long.MIN_VALUE && plain(q) && Math.abs((int) (q >> 32) - y) <= 1; }
            if (!ok) continue;
            int n = 0, good = 0;
            for (int i = -8; i <= 8; i++) for (int j = -8; j <= 8; j++) { n++; long q = cells.get(P.pack(cx + i, 0, cz + j)); if (q != Long.MIN_VALUE && plain(q) && Math.abs((int) (q >> 32) - y) <= 2) good++; }
            double s = d * 0.6 - 60.0 * good / n;
            if (s < bs) { bs = s; best = new int[] {cx * STEP + 2, y, cz * STEP + 2}; }
        }
        return best;
    }
    private boolean plain(long v) { Cells.Info i = top(v); return !i.is(Cells.WATER | Cells.LAVA | Cells.LEAVES | Cells.LOG | Cells.HURT) && !i.id.contains("_ice") && !i.id.equals("minecraft:ice"); }
    /** The best place to go for that: near, on land, more of it around, not over the sea. Null when the map does not show any. */
    int[] nearest(Predicate<Cells.Info> want, double most, double[] leash) {
        Avatar a = b.me;
        int[] best = null;
        double bs = 1e9;
        for (int[] r : RING) {
            int x = (P.floor(a.x()) >> 2) + r[0], z = (P.floor(a.z()) >> 2) + r[1];
            long v = cells.get(P.pack(x, 0, z));
            if (v == Long.MIN_VALUE || !shows(want, top(v))) continue;
            int px = x * STEP + 2, pz = z * STEP + 2;
            double d = Math.hypot(px - a.x(), pz - a.z());
            if (d > most || d < 6 || b.green() && b.hollow(px, (int) (v >> 32) + 1, pz) || leash != null && Math.hypot(px - leash[0], pz - leash[1]) > leash[2] || b.shut(P.pack(px, 0, pz)) || b.foreign(px, pz)) continue;
            int more = 0;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) { long q = cells.get(P.pack(x + dx, 0, z + dz)); if (q != Long.MIN_VALUE && shows(want, top(q))) more++; }
            double s = d - more * 2 + lake(a.x(), a.z(), px, pz) * d * 1.5 + Math.abs((int) (v >> 32) - a.y()) * 0.7;
            if (s < bs) { bs = s; best = new int[] {px, (int) (v >> 32) + 1, pz}; }
        }
        return best;
    }
    private double openWater(int x, int z) {
        int n = 0, wet = 0;
        for (int dx = -4; dx <= 4; dx += 2) for (int dz = -4; dz <= 4; dz += 2) { long q = cells.get(P.pack(x + dx, 0, z + dz)); if (q == Long.MIN_VALUE) continue; n++; if (top(q).is(Cells.WATER)) wet++; }
        return n < 8 ? 0 : (double) wet / n;
    }
    /** The way to the sea: x, z, 1 = wide water not looked at yet; else, 0, a place far out where the land is low, along rivers if there are any. */
    int[] sea(List<int[]> been) {
        Avatar a = b.me;
        int[] best = null; double bs = 1e9;
        for (int pass = 0; pass < 2 && best == null; pass++) for (int[] r : RING) {
            int x = (P.floor(a.x()) >> 2) + r[0], z = (P.floor(a.z()) >> 2) + r[1];
            long v = cells.get(P.pack(x, 0, z));
            if (v == Long.MIN_VALUE) continue;
            int px = x * STEP + 2, pz = z * STEP + 2, y = (int) (v >> 32);
            double d = Math.hypot(px - a.x(), pz - a.z()), old = 1e9, trail = 0;
            if (b.foreign(px, pz) || b.shut(P.pack(px, 0, pz))) continue;
            for (int[] q : been) { double k = Math.hypot(px - q[0], pz - q[1]); if (pass == 0 ? q[2] == 1 : true) old = Math.min(old, k); trail += 60 * Math.exp(-k / 90); }
            if (pass == 0) {
                if (!top(v).is(Cells.WATER) || y > 64 || old < 45 || openWater(x, z) < 0.8) continue;
                double s = d + trail * 0.2;
                if (s < bs) { bs = s; best = new int[] {px, pz, 1}; }
            } else {
                if (d < 56 || old < 40 || top(v).is(Cells.LAVA)) continue;
                double s = y * 1.4 - (top(v).is(Cells.WATER) && y <= 64 ? 18 : 0) + trail - d * 0.25;
                if (s < bs) { bs = s; best = new int[] {px, pz, 0}; }
            }
        }
        return best;
    }
    /** Share of the straight way there that lies under water. */
    double lake(double x0, double z0, double x1, double z1) {
        int n = (int) Math.ceil(Math.hypot(x1 - x0, z1 - z0) / STEP), wet = 0;
        for (int k = 1; k <= n; k++) if (water((int) Math.floor(x0 + (x1 - x0) * k / n), (int) Math.floor(z0 + (z1 - z0) * k / n))) wet++;
        return n == 0 ? 0 : (double) wet / n;
    }
    boolean water(int x, int z) { long v = cells.get(P.pack(x >> 2, 0, z >> 2)); return v != Long.MIN_VALUE && top(v).is(Cells.WATER); }
    /** How good the land beyond a place is for a walk: 1 all land, 0 all water; what is not drawn counts as land. */
    double land(double x, double z) {
        int n = 0, wet = 0;
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) { n++; if (water(P.floor(x) + dx * STEP, P.floor(z) + dz * STEP)) wet++; }
        return 1 - (double) wet / n;
    }
    /** Holes, ravines and steep bare rock, the nearest first: that is where caves open. Each one: x, y, z of the rim. */
    List<int[]> rough(double most) {
        Avatar a = b.me;
        List<int[]> l = new ArrayList<>();
        for (int[] r : RING) {
            int x = (P.floor(a.x()) >> 2) + r[0], z = (P.floor(a.z()) >> 2) + r[1];
            long v = cells.get(P.pack(x, 0, z));
            if (v == Long.MIN_VALUE) continue;
            Cells.Info i = top(v);
            if (i.is(Cells.LEAVES | Cells.LOG | Cells.WATER | Cells.LAVA)) continue;
            int y = (int) (v >> 32), higher = 0, rim = y;
            for (int k = 0; k < 4; k++) {
                int dx = k == 0 ? 1 : k == 1 ? -1 : 0, dz = k == 2 ? 1 : k == 3 ? -1 : 0;
                for (int s = 1; s <= 2; s++) { long q = cells.get(P.pack(x + dx * s, 0, z + dz * s)); if (q == Long.MIN_VALUE) continue; int qy = (int) (q >> 32); if (top(q).is(Cells.LEAVES | Cells.LOG)) qy -= 7; if (qy - y >= 6) { higher++; rim = Math.max(rim, qy); break; } }
            }
            boolean rock = i.id.endsWith("stone") || i.id.endsWith("andesite") || i.id.endsWith("granite") || i.id.endsWith("diorite") || i.id.endsWith("deepslate") || i.id.endsWith("tuff") || i.id.endsWith("calcite");
            if (higher < (rock ? 1 : 2)) continue;
            int px = x * STEP + 2, pz = z * STEP + 2;
            if (Math.hypot(px - a.x(), pz - a.z()) > most || b.shut(P.pack(px, 0, pz)) || b.foreign(px, pz)) continue;
            boolean near = false;
            for (int[] q : l) near |= Math.hypot(q[0] - px, q[2] - pz) < 20;
            if (!near) l.add(new int[] {px, y + 1, pz});
            if (l.size() >= 8) break;
        }
        l.sort(Comparator.comparingDouble(q -> Math.hypot(q[0] - a.x(), q[2] - a.z()) * (1 + lake(a.x(), a.z(), q[0], q[2]))));
        return l;
    }
}
