package factorybot.core;

import java.util.*;

/** Where a path should end. h must never be larger than the real cost in ticks. */
public interface Goal {
    boolean done(int x, int y, int z);
    double h(int x, int y, int z);
    /** Extra cost of finishing here, for goals where some spots are nicer than others. Goals with this are only reached at the end of a path. */
    default double extra(int x, int y, int z) { return 0; }
    default boolean soft() { return false; }
    /** Where it is, roughly: null when that says nothing, y not a number when any height will do. */
    default double[] mid() {
        if (this instanceof At a) return new double[] {a.gx, a.gy, a.gz};
        if (this instanceof Near a) return new double[] {a.gx, a.gy, a.gz};
        if (this instanceof Column a) return new double[] {a.gx, Double.NaN, a.gz};
        if (this instanceof Reach a) return new double[] {a.bx, a.by, a.bz};
        if (this instanceof Face a) return new double[] {a.bx, a.by, a.bz};
        if (this instanceof Under a) return a.g.mid();
        if (this instanceof Except a) return a.g.mid();
        if (this instanceof Open a) return a.g.mid();
        if (this instanceof Any a) { double[] low = null; for (Goal g : a.gs) { double[] c = g.mid(); if (c == null) return null; if (low == null || c[1] < low[1]) low = c; } return low; }
        return null;
    }
    double TICKS = 3.6; // sprinting one block

    static double flat(double dx, double dz) {
        dx = Math.abs(dx); dz = Math.abs(dz);
        return (Math.max(dx, dz) + 0.414 * Math.min(dx, dz)) * TICKS;
    }
    static double height(double dy) { return dy > 0 ? dy * 2.2 : -dy * 1.2; }

    record At(int gx, int gy, int gz) implements Goal {
        public boolean done(int x, int y, int z) { return x == gx && y == gy && z == gz; }
        public double h(int x, int y, int z) { return flat(gx - x, gz - z) + height(gy - y); }
    }
    record Near(int gx, int gy, int gz, double r) implements Goal {
        public boolean done(int x, int y, int z) {
            double a = gx - x, b = gy - y, c = gz - z;
            return a * a + b * b + c * c <= r * r;
        }
        public double h(int x, int y, int z) { return Math.max(0, flat(gx - x, gz - z) + height(gy - y) - (r + 1) * TICKS * 1.5); }
    }
    record Column(int gx, int gz, double r) implements Goal {
        public boolean done(int x, int y, int z) { return Math.hypot(gx - x, gz - z) <= r; }
        public double h(int x, int y, int z) { return Math.max(0, flat(gx - x, gz - z) - r * 1.1 * TICKS); }
    }
    /** @param per ticks each level is expected to cost, higher when it has to be dug. */
    record Depth(int gy, double per) implements Goal {
        public boolean done(int x, int y, int z) { return y <= gy; }
        public double h(int x, int y, int z) { return Math.max(0, y - gy) * per; }
    }
    /** Stand somewhere that a block can be reached from by hand, with nothing known to be in the way. */
    record Reach(int bx, int by, int bz, double reach, Remembered w, boolean leafy) implements Goal {
        public Reach(int bx, int by, int bz, double reach, Remembered w) { this(bx, by, bz, reach, w, false); }
        public boolean done(int x, int y, int z) {
            if (x == bx && z == bz && (y == by || y == by - 1 || y == by + 1) || carries(w, x, y, z)) return false;
            return aim(w, x + 0.5, y + 1.62, z + 0.5, bx, by, bz, reach, leafy, Long.MIN_VALUE) != null;
        }
        public boolean soft() { return true; }
        /** People work about two steps away from a thing, not at the end of their reach. The liking varies a little per block. */
        public double extra(int x, int y, int z) {
            double dx = Math.max(0, Math.abs(bx - x) - 0.5), dz = Math.max(0, Math.abs(bz - z) - 0.5), d = Math.hypot(dx, dz);
            boolean log = w.info(bx, by, bz).is(Cells.LOG);
            double like = (log ? 1.05 : 1.5) + Math.floorMod(bx * 7 + bz * 13 + by * 3, 8) * (log ? 0.06 : 0.12);
            Cells.Info at = w.info(x, y, z);
            double stream = PathSearch.wet(at) ? at.prop("level").isEmpty() || at.prop("level").equals("0") ? 12 : 35 : 0; // a current carries me off while I work
            if (PathSearch.wet(w.info(x, y + 1, z))) return 60 + stream; // working with the head under water is slow and short of breath
            if (stream > 0) return stream + d;
            if (log && d < 1) return by > y + 2 ? 0 : 1; // right at the trunk, or in its place looking up
            return d > like ? (d - like) * 9 : d < 1 ? 3 : 0;
        }
        public double h(int x, int y, int z) { return Math.max(0, flat(bx - x, bz - z) + height(by - y) - 7 * TICKS * 1.5); }
    }
    /** Stand where one side of a block can be seen from in front, as when pouring a bucket against it. */
    record Face(int bx, int by, int bz, int face, double reach, Remembered w, double over, java.util.Set<Long> not) implements Goal {
        public Face(int bx, int by, int bz, int face, double reach, Remembered w, double over) { this(bx, by, bz, face, reach, w, over, java.util.Set.of()); }
        public boolean done(int x, int y, int z) {
            int[] d = Avatar.FACE[face];
            // never from inside the very cell that is to be filled
            if (x == bx + d[0] && z == bz + d[2] && (y == by + d[1] || y + 1 == by + d[1]) || carries(w, x, y, z)) return false;
            float g = w.info(x, y - 1, z).height; double eye = y + 1.62 - (g > 0.8f && g < 1 ? 1 - g : 0); // on a field I stand a little lower, and that is just what hides the ground
            return y + 1.62 > over && !not.contains(P.pack(x, y, z)) && spot(x + 0.5, eye, z + 0.5) != null; }
        public boolean soft() { return true; }
        public double extra(int x, int y, int z) { return Math.abs(Math.hypot(bx - x, bz - z) - 1.5) * 2; }
        public double h(int x, int y, int z) { return Math.max(0, flat(bx - x, bz - z) + height(by - y) - 7 * TICKS * 1.5); }
        /** A point on that side which the eye can hit, or null. */
        double[] spot(double ex, double ey, double ez) { return spot(ex, ey, ez, 0); }
        /** @param skip how many of the points to pass over, for when the first ones turned out to be hidden after all */
        double[] spot(double ex, double ey, double ez, int skip) {
            int[] d = Avatar.FACE[face];
            for (double u : new double[] {0.8, 0.5, 0.93}) for (double v : new double[] {0.5, 0.2, 0.8}) {
                double px = d[0] != 0 ? bx + 0.5 + d[0] * 0.499 : bx + v, py = d[1] != 0 ? by + 0.5 + d[1] * 0.499 : by + u, pz = d[2] != 0 ? bz + 0.5 + d[2] * 0.499 : bz + (d[0] != 0 ? v : u == 0.8 ? 0.5 : u == 0.5 ? 0.15 : 0.85);
                double off = (ex - px) * d[0] + (ey - py) * d[1] + (ez - pz) * d[2];
                double l = Math.sqrt((px - ex) * (px - ex) + (py - ey) * (py - ey) + (pz - ez) * (pz - ez));
                // along the wall is no way to hit one tile of it
                if (off < Math.max(0.05, l * 0.12)) continue;
                if (l < reach && open(w, ex, ey, ez, px, py, pz, bx, by, bz) && skip-- <= 0) return new double[] {px, py, pz};
            }
            return null;
        }
    }
    /** The same, but not from up on the furniture. */
    record Under(Goal g, int top) implements Goal {
        public boolean done(int x, int y, int z) { return y <= top && g.done(x, y, z); }
        public double h(int x, int y, int z) { return g.h(x, y, z); }
        public double extra(int x, int y, int z) { return g.extra(x, y, z); }
        public boolean soft() { return g.soft(); }
    }
    /** Any of several goals. */
    record Any(List<? extends Goal> gs) implements Goal {
        public boolean done(int x, int y, int z) { for (Goal g : gs) if (g.done(x, y, z)) return true; return false; }
        public boolean soft() { for (Goal g : gs) if (g.soft()) return true; return false; }
        public double extra(int x, int y, int z) { double b = 1e9; for (Goal g : gs) if (g.done(x, y, z)) b = Math.min(b, g.extra(x, y, z)); return b; }
        public double h(int x, int y, int z) { double b = 1e9; for (Goal g : gs) b = Math.min(b, g.h(x, y, z)); return b; }
    }
    /** Get away from dangerous spots. */
    record Away(double[][] from, double r) implements Goal {
        // the same place asked for twice is the same goal, or the search would start over every tick
        @Override public boolean equals(Object o) { return o instanceof Away a && a.r == r && java.util.Arrays.deepEquals(a.from, from); }
        @Override public int hashCode() { return java.util.Arrays.deepHashCode(from); }
        public boolean done(int x, int y, int z) { return h(x, y, z) <= 0; }
        public double h(int x, int y, int z) {
            double w = 0;
            for (double[] f : from) w = Math.max(w, r - Math.hypot(f[0] - x - 0.5, f[1] - z - 0.5));
            return w * TICKS;
        }
    }

    /** Remembered line of hand: eye to the nearest visible face of a block. */
    static boolean canReach(Remembered w, double ex, double ey, double ez, int bx, int by, int bz, double reach) {
        return aim(w, ex, ey, ez, bx, by, bz, reach) != null;
    }
    /** A point on a face of the block that the eye can see and reach, or null. */
    static double[] aim(Remembered w, double ex, double ey, double ez, int bx, int by, int bz, double reach) { return aim(w, ex, ey, ez, bx, by, bz, reach, false, Long.MIN_VALUE); }
    /** @param ghost a block that will be gone by then, or MIN_VALUE. */
    static double[] aim(Remembered w, double ex, double ey, double ez, int bx, int by, int bz, double reach, boolean leafy, long ghost) {
        Cells.Info in = w.info(bx, by, bz);
        double top = in.height > 0 && in.height < 1 ? in.height : 1;
        double[] best = null;
        double bd = reach;
        for (int f = 0; f < 6; f++) {
            double px = bx + 0.5, py = by + top * 0.5, pz = bz + 0.5;
            switch (f) {
                case 0 -> { px = bx + 0.02; if (ex >= bx) continue; }
                case 1 -> { px = bx + 0.98; if (ex <= bx + 1) continue; }
                case 2 -> { py = by + 0.02; if (ey >= by) continue; }
                case 3 -> { py = by + top - 0.02; if (ey <= by + top) continue; }
                case 4 -> { pz = bz + 0.02; if (ez >= bz) continue; }
                default -> { pz = bz + 0.98; if (ez <= bz + 1) continue; }
            }
            double d = Math.sqrt((px - ex) * (px - ex) + (py - ey) * (py - ey) + (pz - ez) * (pz - ez));
            if (d < bd && open(w, ex, ey, ez, px, py, pz, bx, by, bz, leafy, ghost)) { bd = d; best = new double[] {px, py, pz}; }
        }
        return best;
    }
    static boolean open(Remembered w, double ex, double ey, double ez, double px, double py, double pz, int bx, int by, int bz) { return open(w, ex, ey, ez, px, py, pz, bx, by, bz, false, Long.MIN_VALUE); }
    static boolean open(Remembered w, double ex, double ey, double ez, double px, double py, double pz, int bx, int by, int bz, boolean leafy, long ghost) {
        double dx = px - ex, dy = py - ey, dz = pz - ez, l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < 1e-6) return true;
        boolean[] ok = {true};
        VoxelRay.cast(ex, ey, ez, dx / l, dy / l, dz / l, l, (x, y, z, t) -> {
            if (x == bx && y == by && z == bz) return false;
            if (P.pack(x, y, z) == ghost) return true;
            Cells.Info i = w.info(x, y, z);
            if (i.is(Cells.PORTAL) && i.id.endsWith("nether_portal") && veil(w, x, y, z, ex, ey, ez, dx / l, dy / l, dz / l, l)) { ok[0] = false; return false; }
            if (i.height > 0 && i.height < 0.99f && !i.is(Cells.CROP) && ey + dy / l * t >= y + i.height) {
                // a slab, farmland or a little snow: over the top of it is fine
                double out = l;
                if (dx != 0) out = Math.min(out, ((dx > 0 ? x + 1 : x) - ex) / dx * l);
                if (dz != 0) out = Math.min(out, ((dz > 0 ? z + 1 : z) - ez) / dz * l);
                if (ey + dy / l * out >= y + i.height) return true;
            }
            if ((i.height > 0 || i.is(Cells.CROP)) && !(leafy && i.is(Cells.LEAVES))) { ok[0] = false; return false; }
            return true;
        });
        return ok[0];
    }
    /** Does the thin sheet of a portal hang along x? */
    static boolean alongX(Remembered w, int x, int y, int z) {
        String a = w.info(x, y, z).prop("axis"); if (!a.isEmpty()) return a.equals("x");
        return w.info(x + 1, y, z).is(Cells.PORTAL) || w.info(x - 1, y, z).is(Cells.PORTAL);
    }
    /** A portal is nothing to bump into, but the crosshair stays on it: a sheet a quarter of a block thick in the middle of its cell. Does this ray go through it? */
    static boolean veil(Remembered w, int x, int y, int z, double ex, double ey, double ez, double dx, double dy, double dz, double l) {
        boolean ax = alongX(w, x, y, z); double[] lo = {ax ? x : x + 0.375, y, ax ? z + 0.375 : z}, hi = {ax ? x + 1 : x + 0.625, y + 1, ax ? z + 0.625 : z + 1}, e = {ex, ey, ez}, d = {dx, dy, dz};
        double a = 0, b = l;
        for (int k = 0; k < 3; k++) {
            if (Math.abs(d[k]) < 1e-9) { if (e[k] < lo[k] || e[k] > hi[k]) return false; continue; }
            double p = (lo[k] - e[k]) / d[k], q = (hi[k] - e[k]) / d[k];
            a = Math.max(a, Math.min(p, q)); b = Math.min(b, Math.max(p, q));
        }
        return a <= b;
    }
    /** The same, but not from these cells again. */
    record But(Goal g, Set<Long> not) implements Goal {
        public boolean done(int x, int y, int z) { return !not.contains(P.pack(x, y, z)) && g.done(x, y, z); }
        public double h(int x, int y, int z) { return g.h(x, y, z); }
        public double extra(int x, int y, int z) { return g.extra(x, y, z); }
        public boolean soft() { return g.soft(); }
    }
    /** A belt carries off whoever stands on it. */
    static boolean carries(Remembered w, int x, int y, int z) { return w.info(x, y, z).id.equals("create:belt") || w.info(x, y - 1, z).id.equals("create:belt"); }
    /** The same, but not from the sides where something hid it. */
    record Except(Goal g, double cx, double cz, List<double[]> shy) implements Goal {
        private boolean other(int x, int y, int z) {
            double ax = x + 0.5 - cx, az = z + 0.5 - cz, l = Math.hypot(ax, az);
            for (double[] q : shy) { double bx = q[0] - cx, bz = q[2] - cz, k = Math.hypot(bx, bz); if (Math.abs(y - q[1]) < 0.9 && (l < 0.3 || k < 0.3 || (ax * bx + az * bz) / (l * k) > 0.75)) return false; }
            return true;
        }
        public boolean done(int x, int y, int z) { return other(x, y, z) && g.done(x, y, z); }
        public double h(int x, int y, int z) { return g.h(x, y, z); }
        public double extra(int x, int y, int z) { return g.extra(x, y, z); }
        public boolean soft() { return g.soft(); }
    }
    /** The same, but nowhere that is walled in: between the parts of a machine one drops in and does not get out. */
    record Open(Goal g, Remembered mem) implements Goal {
        static final int ROOM = 40;
        private static boolean free(Remembered m, int x, int y, int z) { Cells.Info i = m.info(x, y, z); return !m.known(x, y, z) || i.height <= 0 && !i.is(Cells.LAVA) || i.is(Cells.DOOR) || i.height <= 0.2f; }
        private static boolean stand(Remembered m, int x, int y, int z) { Cells.Info f = m.info(x, y - 1, z); return free(m, x, y, z) && free(m, x, y + 1, z) && (!m.known(x, y - 1, z) || f.height > 0 && !f.is(Cells.LAVA) || f.is(Cells.CLIMB) || m.info(x, y, z).is(Cells.CLIMB | Cells.WATER)); }
        /** From there one walks on, without digging and without a block to stand on. */
        static boolean out(Remembered m, int x, int y, int z) {
            Set<Long> seen = new HashSet<>(); ArrayDeque<long[]> q = new ArrayDeque<>(); q.add(new long[] {x, y, z}); seen.add(P.pack(x, y, z));
            while (!q.isEmpty()) {
                if (seen.size() >= ROOM) return true;
                long[] c = q.poll(); int a = (int) c[0], b = (int) c[1], d = (int) c[2];
                if (!m.known(a, b, d)) return true;
                if (m.info(a, b, d).is(Cells.CLIMB) && free(m, a, b + 2, d) && seen.add(P.pack(a, b + 1, d))) q.add(new long[] {a, b + 1, d});
                for (int k = 2; k < 6; k++) {
                    int nx = a + Avatar.FACE[k][0], nz = d + Avatar.FACE[k][2];
                    for (int ny = b + 1; ny >= b - 3; ny--) {
                        if (ny == b + 1 && !free(m, a, b + 2, d) || ny < b && !free(m, nx, b + 1, nz)) continue;
                        if (stand(m, nx, ny, nz)) { if (seen.add(P.pack(nx, ny, nz))) q.add(new long[] {nx, ny, nz}); break; }
                        if (!free(m, nx, ny, nz) && ny <= b) break;
                    }
                }
            }
            return false;
        }
        public boolean done(int x, int y, int z) { return g.done(x, y, z) && out(mem, x, y, z); }
        public double h(int x, int y, int z) { return g.h(x, y, z); }
        public double extra(int x, int y, int z) { return g.extra(x, y, z); }
        public boolean soft() { return g.soft(); }
    }
}
