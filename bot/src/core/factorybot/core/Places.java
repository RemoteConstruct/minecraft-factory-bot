package factorybot.core;

import java.util.*;

/** Places the player has chosen: where to live, where to dig, where the castle goes, what to stay clear of. Never where ore lies: that is found by looking. */
final class Places {
    private Places() {}
    /** Whole numbers out of a setting, or null when it is empty. */
    static int[] nums(String v, int want) {
        if (v.isBlank()) return null;
        String[] s = v.trim().split("[ ,]+");
        if (s.length != want) throw new IllegalArgumentException(want + " whole numbers, or nothing");
        int[] r = new int[want];
        for (int i = 0; i < want; i++) r[i] = Integer.parseInt(s[i]);
        return r;
    }
    static List<int[]> circles(String v) {
        List<int[]> l = new ArrayList<>();
        for (String s : v.split(";")) if (!s.isBlank()) { int[] c = nums(s, 3); c[2] = Math.max(4, Math.min(200, c[2])); l.add(c); }
        return l;
    }
    /** The places belong to one world: too far to walk means that this is another one. */
    static boolean about(Brain b, int x, int z) { return Math.hypot(x - b.me.x(), z - b.me.z()) < 1500; }
    /** x0, z0, x1, z1 with the smaller first, or null. */
    static int[] area(String v) { int[] a = nums(v, 4); return a == null ? null : new int[] {Math.min(a[0], a[2]), Math.min(a[1], a[3]), Math.max(a[0], a[2]), Math.max(a[1], a[3])}; }
    static double off(int[] a, double x, double z) { return Math.hypot(Math.max(0, Math.max(a[0] - x, x - a[2] - 1)), Math.max(0, Math.max(a[1] - z, z - a[3] - 1))); }

    /** Where to start the stairs from here, or null: no area set, too far from home to be the mine of this base, or I am in it already. */
    static int[] mine(Brain b, boolean again) {
        int[] a = b.cfg.mineArea;
        if (a == null || !b.me.dimension().equals("minecraft:overworld")) return null;
        double from = b.home != null && b.home.dim().equals(b.me.dimension()) ? off(a, P.x(b.home.pos()), P.z(b.home.pos())) : off(a, b.me.x(), b.me.z());
        if (from > 300 || !again && off(a, b.me.x(), b.me.z()) == 0) return null;
        int[] d = b.cfg.mineDoor;
        if (!again && d != null && off(a, d[0], d[1]) == 0) return d;
        int mx = Math.min(10, (a[2] - a[0]) / 3), mz = Math.min(10, (a[3] - a[1]) / 3);
        return new int[] {a[0] + mx + b.rnd.nextInt(Math.max(1, a[2] - a[0] - 2 * mx)), a[1] + mz + b.rnd.nextInt(Math.max(1, a[3] - a[1] - 2 * mz))};
    }
    /** Would eight blocks that way take me out of the area I dig in? Outside of it there is no such rule. */
    static boolean leaves(Brain b, int[] f, int dx, int dz) {
        int[] a = b.cfg.mineArea;
        return a != null && b.me.dimension().equals("minecraft:overworld") && off(a, f[0], f[2]) == 0 && off(a, f[0] + dx * 8, f[2] + dz * 8) > 0;
    }
    /** The way, other than straight back, with the most room left in the area. */
    static int[] along(Brain b, int[] f, int dx, int dz) {
        int[] a = b.cfg.mineArea, best = {dz, dx}; int room = -1;
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (d[0] == dx && d[1] == dz || d[0] == -dx && d[1] == -dz && dx * dx + dz * dz > 0) continue;
            int r = d[0] > 0 ? a[2] - f[0] : d[0] < 0 ? f[0] - a[0] : d[1] > 0 ? a[3] - f[2] : f[2] - a[1];
            if (r > room) { room = r; best = d; }
        }
        return best;
    }
    /** Ground to walk round. Whoever is inside already gets out as he likes. */
    static void add(Brain b, List<PathSearch.Danger> l) {
        if (!b.me.dimension().equals("minecraft:overworld")) return;
        for (int[] c : b.cfg.keepAway) { double d = Math.hypot(c[0] - b.me.x(), c[1] - b.me.z()); if (d > c[2] && d < c[2] + 200) l.add(new PathSearch.Danger(c[0], b.me.y(), c[1], c[2], 60)); }
    }

    /** A long walk over land in pieces, with the nights spent inside. */
    static final class Trip extends Task {
        private final int x, z; private final double near; private int stuck, nights, side; private double best = 1e9;
        Trip(Brain b, int x, int z, double near) { super(b, "trip"); this.x = x; this.z = z; this.near = near; at(x, b.me.y(), z); note = "to " + x + " " + z; }
        private double left() { return Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()); }
        public R tick(Out out) {
            double d = left();
            if (d <= near) return done("there");
            note = "to " + x + " " + z + ", " + (int) d + " blocks to go";
            if (Tasks.Surface.deep(b)) { if (nights++ > 5) return fail("I do not get up into the open"); b.push(new Tasks.Surface(b), "up first"); return R.RUN; }
            long t = b.me.dayTime();
            if (d > 60 && t > 11800 && t < 23000) { if (nights++ > 5) return fail("too many nights on the way"); b.grant(14000); b.push(new Tasks.Shelter(b).early(), "the night first"); return R.RUN; }
            if (d < best - 15) { best = d; stuck = 0; side = 0; } else if (++stuck > 8) return fail("I do not get any nearer to " + x + " " + z);
            b.grant(1600);
            if (d <= 90 && stuck < 4) { b.push(new Tasks.Goto(b, x, null, z, Math.max(1, near - 1.5)).within(70), "the last bit"); return R.RUN; }
            // straight on, and when that does not work, round to one side and then the other
            double turn = stuck < 2 ? 0 : Math.toRadians(40 + 12 * (stuck / 2)) * (stuck % 2 == 0 ? 1 : -1), c = Math.cos(turn), s = Math.sin(turn), dx = (x - b.me.x()) / d, dz = (z - b.me.z()) / d, leg = Math.min(75, d);
            b.push(new Tasks.Goto(b, P.floor(b.me.x() + (dx * c - dz * s) * leg), null, P.floor(b.me.z() + (dx * s + dz * c) * leg), 10).within(60), "on");
            return R.RUN;
        }
    }
}
