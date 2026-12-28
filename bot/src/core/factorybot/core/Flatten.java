package factorybot.core;

import java.util.*;

/** Level a small piece of ground: bumps off, holes filled, so that something can stand there. Never touches what somebody built. */
public final class Flatten extends Task {
    private final int x0, z0, x1, z1, y;
    private final Map<Long, Integer> did = new HashMap<>();
    private int bad, asked, work, high = 2;
    private boolean wide;
    /** A whole building site: free up to that height, holes and shallow water filled. */
    public Flatten wide(int h) { wide = true; high = h - 1; return this; }
    public Flatten(Brain b, int[] r) { super(b, "flatten"); x0 = r[0]; z0 = r[1]; x1 = r[2]; z1 = r[3]; y = r[4]; note = "making level ground, " + (x1 - x0 + 1) + " by " + (z1 - z0 + 1); at(P.pack((x0 + x1) / 2, y, (z0 + z1) / 2)); }
    private static boolean floor(Cells.Info i) { return Site.ground(i) && !i.is(Cells.LEAVES | Cells.LOG); }
    /** My own lamps stand in the way of a new building like any bump. */
    static boolean lamp(Cells.Info i) { return i.height <= 0 && Names.path(i.id).endsWith("torch"); }
    static boolean mayGo(Cells.Info i) { return lamp(i) || i.breakable() && !i.is(Cells.CONTAINER | Cells.MACHINE | Cells.BED | Cells.FURNACE | Cells.WORKBENCH | Cells.DOOR | Cells.CROP | Cells.SPAWNER) && (Names.natural(i.id) || i.is(Cells.LEAVES | Cells.LOG) || i.id.contains("carpet") || i.id.contains("roots")); }
    /** Blocks to move for level ground at that height, or a very large number when it cannot or must not be done. */
    static int cost(Brain b, int x0, int z0, int x1, int z1, int y) { return cost(b, x0, z0, x1, z1, y, 0, 9999); }
    /** With a height: a whole site, where water may be filled; stops counting when it is more than a limit. */
    static int cost(Brain b, int x0, int z0, int x1, int z1, int y, int high, int most) {
        int n = 0;
        if (high > 0) {
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
                if (n >= most || b.foreign(x, z)) return 9999;
                Cells.Info f = b.mem.info(x, y - 1, z);
                if (f.is(Cells.LAVA)) return 9999;
                if (!b.mem.known(x, y - 1, z)) n += 2;
                else if (!floor(f)) { if (f.height > 0) { if (!mayGo(f)) return 9999; n += 2; } n += f.is(Cells.WATER) || b.mem.info(x, y - 2, z).height > 0 ? 2 : 4; }
                for (int h = 0; h < high; h++) {
                    if (!b.mem.known(x, y + h, z)) { if (h < 2) n++; continue; }
                    Cells.Info i = b.mem.info(x, y + h, z);
                    if (i.is(Cells.LAVA | Cells.WATER | Cells.CROP)) return 9999;
                    if (i.height > 0 || i.is(Cells.LOG | Cells.LEAVES) || lamp(i)) { if (!mayGo(i)) return 9999; n += (i.is(Cells.LOG) ? 3 : 1) + (h > 2 ? 1 : 0); }
                }
            }
            return n;
        }
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            if (b.foreign(x, z)) return 9999;
            for (int h = 0; h <= 2; h++) {
                if (!b.mem.known(x, y + h, z)) { n += 3; continue; }
                Cells.Info i = b.mem.info(x, y + h, z);
                if (i.is(Cells.LAVA)) return 9999;
                if (i.is(Cells.WATER)) return 9999;
                if (i.height > 0) { if (!mayGo(i)) return 9999; n += i.is(Cells.LOG) ? 4 : 1; }
            }
            Cells.Info f = b.mem.info(x, y - 1, z);
            if (f.is(Cells.LAVA)) return 9999;
            if (!floor(f)) { n += 3; if (f.height > 0 && !mayGo(f)) return 9999; if (b.mem.info(x, y - 2, z).height <= 0) n += 4; }
        }
        return n;
    }
    /** The cheapest place for cannon, chest and table beside a building site: x0, z0, x1, z1, y. */
    static int[] beside(Brain b, int[] box, int[] anchor, int y) {
        int[] best = null; double bs = 60;
        for (int x = box[0] - 12; x <= box[3] + 12; x++) for (int z = box[2] - 12; z <= box[5] + 12; z++) {
            int gx = Math.max(Math.max(box[0] - x, x - box[3]), 0), gz = Math.max(Math.max(box[2] - z, z - box[5]), 0), gap = Math.max(gx, gz);
            if (gap < 4) continue;
            int ax = gx >= gz ? Integer.signum(x - (box[0] + box[3]) / 2) : 0, az = gx >= gz ? 0 : Integer.signum(z - (box[2] + box[5]) / 2);
            int bx = az, bz = ax;
            if (Math.sqrt(Math.pow(x - anchor[0], 2) + Math.pow(y - anchor[1], 2) + Math.pow(z - anchor[2], 2)) >= Site.RANGE - 2) continue;
            int xa = Math.min(x + bx, x - 2 * bx), xb = Math.max(x + bx, x - 2 * bx), za = Math.min(z + bz, z - 2 * bz), zb = Math.max(z + bz, z - 2 * bz);
            xa = Math.min(xa, xa + 2 * ax); xb = Math.max(xb, xb + 2 * ax); za = Math.min(za, za + 2 * az); zb = Math.max(zb, zb + 2 * az);
            for (int dy = 0; dy <= 2; dy++) {
                int yy = y + (dy == 0 ? 0 : dy == 1 ? 1 : -1);
                double s = cost(b, xa, za, xb, zb, yy) + Math.abs(gap - 6) + dy * 2 + Math.hypot(x - b.me.x(), z - b.me.z()) * 0.2;
                if (s < bs) { bs = s; best = new int[] {xa, za, xb, zb, yy}; }
            }
        }
        return best;
    }
    public void childDone(Task c, boolean good) { if (!good) bad++; }
    private boolean once(int x, int yy, int z) { return did.merge(P.pack(x, yy, z), 1, Integer::sum) <= 3; }
    public R tick(Out out) {
        if (bad > (wide ? 60 : 14) || work > (wide ? 1200 : 400)) return fail("I could not level the ground here");
        if (wide) return broad();
        for (int h = 2; h >= 0; h--) for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            Cells.Info i = b.mem.info(x, y + h, z);
            if (i.height <= 0 && !lamp(i) && (h > 0 || i.is(Cells.AIR | Cells.REPLACEABLE)) || !mayGo(i) || !once(x, y + h, z)) continue;
            work++;
            b.push(new Tasks.Mine(b, x, y + h, z).within(25), "a bump");
            return R.RUN;
        }
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            Cells.Info f = b.mem.info(x, y - 1, z);
            if (floor(f)) continue;
            if (f.height > 0) { if (mayGo(f) && once(x, y - 1, z)) { work++; b.push(new Tasks.Mine(b, x, y - 1, z).within(25), "no good floor"); return R.RUN; } continue; }
            String brick = "";
            for (String w : new String[] {"minecraft:cobblestone", "minecraft:dirt"}) if (brick.isEmpty() && b.bag.count(w) > 0) brick = w;
            if (brick.isEmpty()) for (int s = 0; s < 36; s++) { ItemView v = b.me.bag().get(s); if (!v.empty() && v.building && Names.natural(v.id)) brick = v.id; }
            if (brick.isEmpty()) { if (asked++ > 2) return fail("I have nothing to fill the holes with"); b.push(new Tasks.Gather(b, "cobblestone", 20).within(120), "to fill the holes"); return R.RUN; }
            if (!once(x, y - 1, z)) continue;
            work++;
            b.push(new Tasks.Place(b, brick, x, y - 1, z, false).within(25), "a hole");
            return R.RUN;
        }
        int left = cost(b, x0, z0, x1, z1, y);
        return left < 4 ? done("level ground") : fail("the ground is still uneven");
    }
    /** The same for a big site: always the nearest piece of work, high things first where I stand, and holes from the edge inwards. */
    private R broad() {
        int[] c = {(x0 + x1) / 2, (z0 + z1) / 2};
        if (Math.hypot(c[0] - b.me.x(), c[1] - b.me.z()) > 28 && asked < 100) { asked += 100; b.push(new Tasks.Goto(b, c[0], null, c[1], 6).within(200), "to the site"); return R.RUN; }
        int[] best = null; double bs = 1e9; int holes = 0;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            for (int h = high; h >= 0; h--) {
                Cells.Info i = b.mem.info(x, y + h, z);
                if (i.is(Cells.AIR | Cells.WATER) || i.height <= 0 && !lamp(i) && !i.is(Cells.LEAVES | Cells.LOG) && (h > 0 || i.is(Cells.REPLACEABLE)) || !mayGo(i) || did.getOrDefault(P.pack(x, y + h, z), 0) > 2) continue;
                double d = P.dist(P.pack(x, y + h, z), b.me.x(), b.me.y(), b.me.z()) - h * 0.5;
                if (d < bs) { bs = d; best = new int[] {x, y + h, z, 0}; }
                break;
            }
            Cells.Info f = b.mem.info(x, y - 1, z);
            if (floor(f) || did.getOrDefault(P.pack(x, y - 1, z), 0) > 2) continue;
            holes++;
            if (f.height > 0 && !mayGo(f)) continue;
            boolean held = b.mem.info(x, y - 2, z).height > 0 || b.mem.info(x + 1, y - 1, z).is(Cells.FULL) || b.mem.info(x - 1, y - 1, z).is(Cells.FULL) || b.mem.info(x, y - 1, z + 1).is(Cells.FULL) || b.mem.info(x, y - 1, z - 1).is(Cells.FULL);
            double d = P.dist(P.pack(x, y - 1, z), b.me.x(), b.me.y(), b.me.z()) + 3 + (held ? 0 : 40);
            if (d < bs) { bs = d; best = new int[] {x, y - 1, z, f.height > 0 ? 0 : 1}; }
        }
        if (best == null) { int left = cost(b, x0, z0, x1, z1, y, high + 1, 9999); return left < 12 ? done("level ground") : fail("the ground is still uneven, " + left); }
        if (best[3] == 1) {
            String brick = "";
            for (String w : new String[] {"minecraft:cobblestone", "minecraft:dirt", "minecraft:cobbled_deepslate"}) if (brick.isEmpty() && b.bag.count(w) > 0) brick = w;
            if (brick.isEmpty()) for (int s = 0; s < 36; s++) { ItemView v = b.me.bag().get(s); if (!v.empty() && v.building && Names.natural(v.id)) brick = v.id; }
            if (brick.isEmpty()) {
                if (++asked % 100 > 6) return fail("I have nothing to fill the holes with");
                int n = Math.min(holes + 6, 192), there = b.chests.total("minecraft:cobblestone", b.me.dimension());
                b.push(there >= Math.min(n, 40) ? new Tasks.Withdraw(b, "minecraft:cobblestone", Math.min(n, there), null) : new Tasks.Gather(b, "cobblestone", Math.min(n, 64)).within(240), "to fill the holes");
                return R.RUN;
            }
            once(best[0], best[1], best[2]); work++;
            b.push(new Tasks.Place(b, brick, best[0], best[1], best[2], false).within(25), "a hole");
            return R.RUN;
        }
        once(best[0], best[1], best[2]); work++;
        b.push(new Tasks.Mine(b, best[0], best[1], best[2]).within(25), "a bump");
        return R.RUN;
    }
}
