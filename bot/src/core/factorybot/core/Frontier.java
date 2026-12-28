package factorybot.core;

import it.unimi.dsi.fastutil.longs.*;
import java.util.*;

/** Finds edges of the seen world a person would walk to next. */
public final class Frontier {
    private Frontier() {}
    public record Spot(int x, int y, int z, double score) {}

    /** A better place to look out from: higher ground a short walk away. Null when this is already the best. */
    public static Spot lookout(Remembered w, int sx, int sy, int sz, int radius) {
        Long2IntOpenHashMap dist = new Long2IntOpenHashMap();
        dist.defaultReturnValue(-1);
        LongArrayFIFOQueue q = new LongArrayFIFOQueue();
        q.enqueue(P.pack(sx, sy, sz));
        dist.put(P.pack(sx, sy, sz), 0);
        Spot best = null;
        while (!q.isEmpty()) {
            long p = q.dequeueLong();
            int x = P.x(p), y = P.y(p), z = P.z(p), d = dist.get(p);
            double sc = (y - sy) * 4 - d * 0.35;
            if (y - sy >= 2 && sc > (best == null ? 0 : best.score)) best = new Spot(x, y, z, sc);
            for (int i = 0; i < 4; i++) {
                int nx = x + (i == 0 ? 1 : i == 1 ? -1 : 0), nz = z + (i == 2 ? 1 : i == 3 ? -1 : 0);
                if (Math.abs(nx - sx) > radius || Math.abs(nz - sz) > radius) continue;
                for (int dy = 1; dy >= -2; dy--) {
                    if (!w.known(nx, y + dy, nz) || Double.isNaN(PathSearch.floorY(w, nx, y + dy, nz)) || w.info(nx, y + dy - 1, nz).is(Cells.LEAVES)) continue;
                    if (dy == 1 && !PathSearch.open(w.info(x, y + 2, z))) continue;
                    long k = P.pack(nx, y + dy, nz);
                    if (dist.get(k) < 0) { dist.put(k, d + 1); q.enqueue(k); }
                    break;
                }
            }
        }
        return best;
    }

    /** Something known to stand in between, at the height of the knees or the head. */
    private static boolean hidden(Remembered w, int sx, int sy, int sz, int dx, int dy, int dz) {
        int n = Math.max(Math.abs(dx), Math.abs(dz));
        for (int k = 1; k < n; k++) { int x = sx + Math.round((float) dx * k / n), z = sz + Math.round((float) dz * k / n), y = sy + Math.round((float) dy * k / n); if (w.known(x, y + 1, z) && w.info(x, y + 1, z).height > 0) return true; }
        return false;
    }
    /**
     * Flood over remembered walkable ground and score places that border space never seen.
     * @param heading way we were going, in degrees; keeping on is preferred to turning round
     * @param leash x, z, radius to stay inside, or null
     * @param been coarse 16 block cells already visited
     */
    public static List<Spot> find(Remembered w, int sx, int sy, int sz, double heading, LongSet been, int maxNodes, Random rnd, double[] leash, List<int[]> trail, List<int[]> picks, long now) { return find(w, sx, sy, sz, heading, been, maxNodes, rnd, leash, trail, picks, now, false); }
    /** Natural rock over the head, seen with my own eyes. */
    static boolean roofed(Remembered w, int x, int y, int z) {
        for (int h = 2; h <= 14; h++) { if (!w.known(x, y + h, z)) return false; Cells.Info i = w.info(x, y + h, z); if (i.is(Cells.FULL)) return !i.is(Cells.LEAVES | Cells.LOG) && Names.natural(i.id); }
        return false;
    }
    /**
     * Ways into the rock that were seen from outside: a dark opening in a hillside, or a hole with rock over part of its floor.
     * Each one: x, y, z of a place to stand just under the roof.
     */
    private static boolean lintel(Remembered w, int x, int y, int z) {
        for (int h = 2; h <= 8; h++) { Cells.Info i = w.info(x, y + h, z); if (w.known(x, y + h, z) && i.is(Cells.FULL)) return !i.is(Cells.LEAVES | Cells.LOG) && Names.natural(i.id) && !Names.ice(i.id); }
        return false;
    }
    static List<int[]> entrances(Remembered w, int cx, int cy, int cz, int r) {
        List<int[]> l = new ArrayList<>();
        for (int x = cx - r; x <= cx + r; x += 2) for (int z = cz - r; z <= cz + r; z += 2) for (int y = cy + 14; y >= cy - 20; y--) {
            if (!w.known(x, y, z) || Double.isNaN(PathSearch.floorY(w, x, y, z)) || PathSearch.wet(w.info(x, y, z)) || !lintel(w, x, y, z)) continue;
            int in = 0, out = 0, dark = 0;
            // more floor going in under the rock, and daylight on the other side
            for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) for (int dy = 1; dy >= -4; dy--) {
                int a = x + dx, b = y + dy, c = z + dz;
                if (!w.known(a, b, c) || !w.known(a, b - 1, c) || Double.isNaN(PathSearch.floorY(w, a, b, c))) continue;
                if (lintel(w, a, b, c)) { in++; int li = w.light(a, b, c); if (li >= 0 && li < 9) dark++; } else out++;
                break;
            }
            if (out < 3 || in < 4 || dark < 1 && in < 12) continue;
            boolean near = false;
            for (int[] q : l) near |= Math.hypot(q[0] - x, q[2] - z) < 14;
            if (!near) l.add(new int[] {x, y, z});
        }
        return l;
    }
    /** @param caves only places under rock, the deeper the better */
    public static List<Spot> find(Remembered w, int sx, int sy, int sz, double heading, LongSet been, int maxNodes, Random rnd, double[] leash, List<int[]> trail, List<int[]> picks, long now, boolean caves) {
        Long2IntOpenHashMap dist = new Long2IntOpenHashMap();
        dist.defaultReturnValue(-1);
        LongArrayFIFOQueue q = new LongArrayFIFOQueue();
        long s = P.pack(sx, sy, sz);
        q.enqueue(s);
        dist.put(s, 0);
        // the ground right at our feet is what we look at least: what can be seen a few steps off counts as reachable
        for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) for (int dy = 1; dy >= -2; dy--) {
            if (dx == 0 && dz == 0 || Math.abs(dx) + Math.abs(dz) > 6 || !w.known(sx + dx, sy + dy - 1, sz + dz) || !w.known(sx + dx, sy + dy, sz + dz) || Double.isNaN(PathSearch.floorY(w, sx + dx, sy + dy, sz + dz))) continue;
            long k = P.pack(sx + dx, sy + dy, sz + dz);
            if (hidden(w, sx, sy, sz, dx, dy, dz)) continue;
            dist.put(k, Math.abs(dx) + Math.abs(dz)); q.enqueue(k);
            break;
        }
        List<Spot> found = new ArrayList<>();
        int n = 0;
        while (!q.isEmpty() && n++ < maxNodes) {
            long p = q.dequeueLong();
            int x = P.x(p), y = P.y(p), z = P.z(p), d = dist.get(p), unknown = 0;
            for (int i = 0; i < 4; i++) {
                int nx = x + (i == 0 ? 1 : i == 1 ? -1 : 0), nz = z + (i == 2 ? 1 : i == 3 ? -1 : 0);
                if (!w.known(nx, y, nz) || !w.known(nx, y - 1, nz) && PathSearch.open(w.info(nx, y, nz))) unknown++;
                for (int dy = 1; dy >= -3; dy--) {
                    if (!w.known(nx, y + dy, nz)) continue;
                    boolean wet = PathSearch.wet(w.info(nx, y + dy, nz)) && !PathSearch.wet(w.info(nx, y + dy + 1, nz));
                    if (Double.isNaN(PathSearch.floorY(w, nx, y + dy, nz)) && !wet) continue;
                    if (dy == 1 && !PathSearch.open(w.info(x, y + 2, z))) continue;
                    long k = P.pack(nx, y + dy, nz);
                    if (dist.get(k) < 0) { dist.put(k, d + (wet ? 3 : 1)); q.enqueue(k); }
                    break;
                }
            }
            if (unknown == 0 || d < 4 || leash != null && Math.hypot(x - leash[0], z - leash[1]) > leash[2]) continue;
            if (caves) { int li = w.light(x, y, z); if (!lintel(w, x, y, z) && !(li >= 0 && li <= 6 && sy > y - 8 && w.light(sx, sy + 1, sz) < 12)) continue; }
            double yaw = Math.toDegrees(Math.atan2(-(x - sx), z - sz)), turn = Math.abs(Head.wrap(yaw - heading));
            double sc = 40 + unknown * 3 - turn * 0.3;
            sc -= d < 34 ? (34 - d) * 0.7 : (d - 34) * 0.15;                    // a decent walk, not a shuffle and not a trek
            sc += caves ? Math.max(-10, Math.min(20, (sy - y) * 1.0)) : Math.max(-8, Math.min(10, (y - sy) * 0.6)); // high ground shows more, ore lies low
            if (!caves && y < sy - 9) sc -= 30; // not down into a hole without a reason
            if (PathSearch.wet(w.info(x, y, z))) sc -= 25;
            int l = w.light(x, y, z);
            if (l >= 0 && l < 4 && !caves) sc -= 10;
            if (been.contains(P.pack(x >> 4, 0, z >> 4))) sc -= 22;
            // in the dark one sees five blocks at a time: the next step may well be close to the last
            double st = caves ? Brain.stale(trail, List.of(), x, z, now) * 0.4 : Brain.stale(trail, picks, x, z, now);
            if (caves) for (int[] t : picks) if (now - t[2] < 12000 && Math.hypot(t[0] - x, t[1] - z) < 2.5) st = 1000;
            if (st > 500) continue;                           // just chosen that: something else
            sc -= st;
            sc += rnd.nextDouble() * 4;
            found.add(new Spot(x, y, z, sc));
        }
        found.sort(Comparator.comparingDouble((Spot a) -> -a.score()));
        // keep a handful that are not all the same corner
        List<Spot> out = new ArrayList<>();
        for (Spot f : found) {
            boolean close = false;
            for (Spot o : out) close |= Math.hypot(o.x - f.x, o.z - f.z) < 10;
            if (!close) out.add(f);
            if (out.size() >= 6) break;
        }
        return out;
    }
}
