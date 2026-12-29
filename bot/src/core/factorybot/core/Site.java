package factorybot.core;

import java.util.*;

/** Looks over a building site, going by memory only, and finds room for the cannon beside it. */
public final class Site {
    private Site() {}
    /** Create measures this from the cannon to the schematic's anchor corner. */
    public static final int RANGE = 256;

    public record Report(int containers, int built, int columns, int seen, int low, int high) {
        public double seenPart() { return columns == 0 ? 0 : (double) seen / columns; }
        public boolean flat() { return seen == 0 || high - low <= 2; }
        /** Somebody's things are in the way: never go on without a clear yes. */
        public boolean occupied() { return containers > 0 || built > 0; }
        public String text() {
            List<String> l = new ArrayList<>();
            if (containers > 0) l.add(containers + " container" + (containers == 1 ? "" : "s"));
            if (built > 0) l.add(built + " block" + (built == 1 ? "" : "s") + " that look built");
            if (!flat()) l.add("uneven ground, " + (high - low) + " blocks between lowest and highest");
            if (seenPart() < 0.6) l.add("only " + Math.round(seenPart() * 100) + "% of the area seen");
            return l.isEmpty() ? "clear and flat" : String.join(", ", l);
        }
    }
    private static boolean manMade(Cells.Info i) {
        if (i.is(Cells.AIR | Cells.REPLACEABLE | Cells.CROP) && !i.is(Cells.CROP) || i.is(Cells.LEAVES)) return false;
        if (i.is(Cells.CONTAINER | Cells.MACHINE | Cells.BED | Cells.WORKBENCH | Cells.FURNACE | Cells.DOOR | Cells.CROP)) return true;
        return i.height > 0 && !Names.natural(i.id) || i.id.endsWith("torch") || i.id.endsWith("farmland");
    }
    /** @param box from {@link Schem#box}. The layer just under it counts too: a floor somebody laid is a sign of a base. */
    public static Report check(Remembered w, int[] box) {
        int cont = 0, built = 0, cols = 0, seen = 0, low = 9999, high = -9999;
        for (int x = box[0]; x <= box[3]; x++) for (int z = box[2]; z <= box[5]; z++) {
            cols++;
            int top = -9999;
            boolean any = false;
            for (int y = box[4] + 1; y >= box[1] - 4; y--) {
                if (!w.known(x, y, z)) continue;
                any = true;
                Cells.Info i = w.info(x, y, z);
                if (y >= box[1] - 1) { if (i.is(Cells.CONTAINER)) cont++; else if (manMade(i)) built++; }
                if (top == -9999 && i.height > 0 && !i.is(Cells.LEAVES | Cells.LOG)) top = y;
            }
            if (any) seen++;
            if (top != -9999) { low = Math.min(low, top); high = Math.max(high, top); }
        }
        return new Report(cont, built, cols, seen, low == 9999 ? 0 : low, high == -9999 ? 0 : high);
    }

    /** Cells for the gear, all outside the box, and a place to stand that is not between cannon and building. */
    public record Gear(int[] cannon, int[] chest, int[] table, int[] stand) {}
    private static boolean room(Remembered w, int x, int y, int z) {
        Cells.Info i = w.info(x, y, z), up = w.info(x, y + 1, z);
        return w.known(x, y, z) && i.is(Cells.AIR | Cells.REPLACEABLE) && !i.is(Cells.WATER | Cells.LAVA) && up.height <= 0 && !up.is(Cells.LAVA) && w.info(x, y - 1, z).is(Cells.FULL) && !w.info(x, y - 1, z).is(Cells.HURT | Cells.INTERACT)
                && (!w.info(x, y - 1, z).is(Cells.GRAVITY) || !w.known(x, y - 2, z) || w.info(x, y - 2, z).is(Cells.FULL)); // sand is fine as long as it lies on something
    }
    public static Gear gear(Remembered w, int[] box, int[] anchor, double px, double py, double pz) {
        Gear best = null;
        double bs = 1e9;
        for (int x = box[0] - 14; x <= box[3] + 14; x++) for (int z = box[2] - 14; z <= box[5] + 14; z++) {
            int gx = Math.max(Math.max(box[0] - x, x - box[3]), 0), gz = Math.max(Math.max(box[2] - z, z - box[5]), 0), gap = Math.max(gx, gz);
            if (gap < 4) continue;
            // straight away from the building
            int ax = gx >= gz ? Integer.signum(x - (box[0] + box[3]) / 2) : 0, az = gx >= gz ? 0 : Integer.signum(z - (box[2] + box[5]) / 2);
            for (int y = P.floor(py) + 5; y >= P.floor(py) - 6; y--) {
                if (!room(w, x, y, z)) continue;
                int bx = az, bz = ax; // sideways
                int[] chest = {x + bx, y, z + bz}, table = {x - 2 * bx, y, z - 2 * bz}, stand = {x + 2 * ax, y, z + 2 * az};
                if (!room(w, chest[0], y, chest[2]) || !room(w, table[0], y, table[2]) || !room(w, stand[0], y, stand[2]) || !room(w, x + ax, y, z + az) || !room(w, chest[0] + ax, y, chest[2] + az)) break;
                double far = Math.sqrt(Math.pow(x - anchor[0], 2) + Math.pow(y - anchor[1], 2) + Math.pow(z - anchor[2], 2));
                if (far >= RANGE - 1) break;
                double s = Math.hypot(x + 0.5 - px, z + 0.5 - pz) + Math.abs(gap - 6) * 1.5 + Math.abs(y - py) * 2;
                if (s < bs) { bs = s; best = new Gear(new int[] {x, y, z}, chest, table, stand); }
                break;
            }
        }
        return best;
    }

    /** Free blocks between two machines: enough to walk through and to stand in with a bucket. */
    static final int WALK = 2;
    static final int YARD_X = 13, YARD_Z = 11;
    /** A clear, flat place for a module close to a point: lowest corner, or null. Keeps a walkway round other modules. */
    public static int[] find(Remembered w, int sx, int sy, int sz, int[] near, Stations st) {
        // wall to wall with what stands already, in line with it: short ways, one yard, little ground to level
        int[] row = null; double rs = 1e9;
        for (Stations.Built o : st.built) {
            if (!st.modules.containsKey(o.id)) continue;
            int[] q = st.box(o);
            if (Math.abs(q[1] - near[1]) > 4 || Math.hypot(q[0] - near[0], q[2] - near[2]) > 60) continue;
            int xe = q[3] + WALK + 1, xw = q[0] - WALK - sx, zs = q[5] + WALK + 1, zn = q[2] - WALK - sz;
            for (int[] c : new int[][] {{xe, q[2]}, {xe, q[5] - sz + 1}, {xw, q[2]}, {xw, q[5] - sz + 1}, {q[0], zs}, {q[3] - sx + 1, zs}, {q[0], zn}, {q[3] - sx + 1, zn}}) {
                double d = Math.hypot(c[0] + sx / 2.0 - near[0], c[1] + sz / 2.0 - near[2]);
                if (d >= rs || d > 45 || !ground(w.info(c[0], q[1] - 1, c[1])) || !level(w, c[0], q[1], c[1], sx, sy, sz) || taken(c[0], c[1], sx, sz, st, near)) continue;
                rs = d; row = new int[] {c[0], q[1], c[1]};
            }
        }
        if (row != null) return row;
        // the yard first: cells of 13 by 11 round the middle, the nearest free one, so that machines stand in rows with room to walk
        if (sx <= YARD_X - 2 && sz <= YARD_Z - 2) {
            List<int[]> cells = new ArrayList<>();
            for (int i = -3; i <= 3; i++) for (int k = -3; k <= 3; k++) if (i != 0 || k != 0) cells.add(new int[] {i * YARD_X, k * YARD_Z});
            cells.sort(Comparator.comparingDouble(c -> Math.hypot(c[0], c[1])));
            for (int[] c : cells) {
                int x = near[0] + c[0] - sx / 2, z = near[2] + c[1] - sz / 2;
                for (int y = near[1] + 3; y >= near[1] - 3; y--) {
                    if (!ground(w.info(x, y - 1, z)) || w.info(x, y, z).height > 0) continue;
                    if (level(w, x, y, z, sx, sy, sz) && !taken(x, z, sx, sz, st, near)) return new int[] {x, y, z};
                    break;
                }
            }
        }
        for (int r = 7; r <= 60; r += 2) for (int a = 0; a < 8 * r; a += 3) {
            int side = a / (2 * r), k = a % (2 * r) - r, dx = side == 0 ? k : side == 1 ? r : side == 2 ? -k : -r, dz = side == 0 ? -r : side == 1 ? k : side == 2 ? r : -k;
            int x = near[0] + dx - sx / 2, z = near[2] + dz - sz / 2;
            for (int y = near[1] + 3; y >= near[1] - 3; y--) {
                if (!ground(w.info(x, y - 1, z)) || w.info(x, y, z).height > 0) continue;
                if (level(w, x, y, z, sx, sy, sz) && !taken(x, z, sx, sz, st, near)) return new int[] {x, y, z};
                break;
            }
        }
        return null;
    }
    /** Mud is a hair lower than a block, everything stands on it all the same. */
    static boolean ground(Cells.Info i) { return i.is(Cells.FULL) || i.id.equals("minecraft:mud"); }
    public static boolean fits(Remembered w, int[] p, int sx, int sy, int sz) { return level(w, p[0], p[1], p[2], sx, sy, sz); }
    private static boolean level(Remembered w, int x, int y, int z, int sx, int sy, int sz) {
        for (int i = -1; i <= sx; i++) for (int k = -1; k <= sz; k++) {
            Cells.Info g = w.info(x + i, y - 1, z + k);
            if (!ground(g) || g.is(Cells.LEAVES | Cells.LOG)) return false;
            for (int h = 0; h < Math.min(sy, 6); h++) { Cells.Info c = w.info(x + i, y + h, z + k); if (c.height > 0 || Flatten.lamp(c) || c.is(Cells.WATER | Cells.LAVA | Cells.CROP) || h < 2 && !w.known(x + i, y + h, z + k)) return false; }
        }
        return !check(w, new int[] {x, y, z, x + sx - 1, y + sy - 1, z + sz - 1}).occupied();
    }
    /** No level place of that size: the one that takes the least digging and filling. Lowest corner and the work, or null. */
    public static int[] leastWork(Brain b, int sx, int sy, int sz, int[] near, int most, java.util.Set<Long> not) {
        int[] best = null; double bs = most;
        int hi = Math.min(Math.max(sy, 2), 6);
        for (int dx = -46; dx <= 46; dx += 2) for (int dz = -46; dz <= 46; dz += 2) {
            double far = Math.hypot(dx, dz);
            if (far > 46 || far * 0.8 >= bs) continue;
            int x = near[0] + dx - sx / 2, z = near[2] + dz - sz / 2;
            if (!b.mem.known(x + sx / 2, near[1] - 1, z + sz / 2) && !b.mem.known(x + sx / 2, near[1], z + sz / 2)) continue;
            if (taken(x, z, sx, sz, b.stations, near)) continue;
            for (int y = near[1] - 2; y <= near[1] + 4; y++) {
                if (not.contains(P.pack(x, y, z))) continue;
                int c = Flatten.cost(b, x - 1, z - 1, x + sx, z + sz, y, hi, (int) Math.ceil(bs - far * 0.8));
                if (c + far * 0.8 < bs) { bs = c + far * 0.8; best = new int[] {x, y, z, c}; }
            }
        }
        return best;
    }
    static boolean taken(int x, int z, int sx, int sz, Stations st, int[] near) {
        if (near[0] >= x - 4 && near[0] <= x + sx + 3 && near[2] >= z - 4 && near[2] <= z + sz + 3) return true; // not on our own doorstep
        for (int i = x - 1; i <= x + sx; i += Math.max(1, Math.min(8, sx))) for (int k = z - 1; k <= z + sz; k += Math.max(1, Math.min(8, sz))) if (st.barred.test(i, k) || st.barred.test(x + sx, z + sz)) return true;
        if (st.care != null && !st.care.get().taken(x, z, x + sx - 1, z + sz - 1, WALK).isEmpty()) return true;
        for (Stations.Built b : st.built) { if (!st.modules.containsKey(b.id)) continue; int[] q = st.box(b); if (x - WALK <= q[3] && x + sx - 1 + WALK >= q[0] && z - WALK <= q[5] && z + sz - 1 + WALK >= q[2]) return true; }
        return false;
    }

    /** What to carry on the next trip to the supply chest: a little of everything that is short, then the bulk. */
    public static Map<String, Integer> trip(Map<String, Integer> left, Map<String, Integer> have, String urgent, int slots) {
        Map<String, Integer> out = new LinkedHashMap<>();
        List<String> ids = new ArrayList<>(left.keySet());
        ids.removeIf(k -> left.get(k) <= 0 || have.getOrDefault(k, 0) <= 0);
        ids.sort(Comparator.comparing((String k) -> !k.equals(urgent)).thenComparing(k -> !k.equals("minecraft:gunpowder")).thenComparing(k -> -left.get(k)));
        boolean more = true;
        while (slots > 0 && more) {
            more = false;
            for (String k : ids) {
                int can = Math.min(left.get(k), have.get(k)) - out.getOrDefault(k, 0);
                if (can <= 0 || slots <= 0) continue;
                out.merge(k, Math.min(64, can), Integer::sum);
                slots--;
                more = true;
            }
        }
        return out;
    }
    public static Map<String, Integer> minus(Map<String, Integer> need, Map<String, Integer> have) {
        Map<String, Integer> m = new TreeMap<>();
        need.forEach((k, v) -> { int d = v - have.getOrDefault(k, 0); if (d > 0) m.put(k, d); });
        return m;
    }
}
