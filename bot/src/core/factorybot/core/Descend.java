package factorybot.core;

import java.util.*;

/** Down through rock to a place far below: stairs that wind round it, so that the way back up is a walk. */
public final class Descend extends Task {
    private final int tx, ty, tz;
    private int dir = -1, bad, shifts, legs;
    private boolean ok = true;
    public Descend(Brain b, int x, int y, int z) { super(b, "descend"); tx = x; ty = y; tz = z; note = "stairs down to y " + y; at(P.pack(x, y, z)); }
    /** Far below me and hardly to the side: no path search gets there. */
    static boolean fits(Brain b, int x, int y, int z) {
        if (!b.plan.on && (b.hasTask("cannon") || b.hasTask("build")) || b.onSite(x, z) || b.onSite(P.floor(b.me.x()), P.floor(b.me.z()))) return false; // no shaft into or under his building
        double dy = b.me.y() - y;
        return dy > 14 && Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < Math.max(12, dy * 0.8) && !b.hasTask("descend") && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 40) > 0;
    }
    private double[] begun;
    private int look, hop;
    private long asked;
    private volatile List<int[]> found;
    private List<int[]> way;
    /** Stairs or a cave that lead there already, dug by me some other day or built by somebody: down those, before I cut new ones. False while that goes on. */
    private boolean known(Out out) {
        Avatar a = b.me;
        if (look == 0) {
            if (!a.onGround()) return false;
            look = 1; asked = b.tick; found = null;
            Remembered snap = b.mem.snapshot();
            PathSearch.Opts o = b.nav.opts(new Nav.Style());
            o.maxNodes = 60000; o.maxMillis = 700; o.unknownCost = 100000;
            int[] f = Nav.feet(a, b.mem);
            // from down there up to me: below the ground there are few ways to go, on top there are thousands
            b.pool.execute(() -> {
                List<int[]> w = new ArrayList<>();
                try {
                    int sx = 0, sy = 0, sz = 0; double bd = 99;
                    for (int x = tx - 5; x <= tx + 5; x++) for (int z = tz - 5; z <= tz + 5; z++) for (int y = ty - 4; y <= ty + 5; y++) {
                        double d = Math.hypot(x - tx, z - tz) + Math.abs(y - ty);
                        if (d < bd && snap.known(x, y, z) && snap.known(x, y - 1, z) && !Double.isNaN(PathSearch.floorY(snap, x, y, z)) && !PathSearch.wet(snap.info(x, y, z))) { bd = d; sx = x; sy = y; sz = z; }
                    }
                    if (bd < 99) {
                        PathSearch.Result r = new PathSearch(snap, o).find(sx, sy, sz, new Goal.Near(f[0], f[1], f[2], 3));
                        if (r.reached) { w.add(new int[] {sx, sy, sz}); for (PathSearch.Step e : r.steps) { w.add(new int[] {e.x, e.y, e.z}); } Collections.reverse(w); }
                        b.log("descend: way from below: " + r.reached + ", " + r.steps.size() + " steps, " + r.visited + " looked at");
                    }
                } catch (Throwable e) { b.log("descend: " + e); }
                if (w.size() > 220) w.clear();
                found = w;
            });
            return false;
        }
        if (look == 1) {
            if (found == null) { if (b.tick - asked > 400) look = 3; b.lookAround(out); return look == 3; }
            way = found; look = 3;
            if (way.size() < 5) return true;
            look = 2; hop = 0; asked = b.tick;
            b.log("descend: there is a way down already, " + way.size() + " steps");
        }
        // along it, a dozen steps at a time
        for (int k = Math.min(way.size() - 1, hop + 14); k > hop; k--) { int[] w = way.get(k); if (P.dist(P.pack(w[0], w[1], w[2]), a.x(), a.y(), a.z()) < 1.8) { hop = k; break; } }
        if (hop >= way.size() - 1) { b.nav.stop(); look = 3; return true; }
        int[] w = way.get(Math.min(way.size() - 1, hop + 12));
        Nav.State s = Tasks.walk(b, out, new Goal.Near(w[0], w[1], w[2], 1.2), new Nav.Style());
        if (s == Nav.State.ARRIVED) { hop = Math.min(way.size() - 1, hop + 12); b.nav.stop(); return false; }
        if (s == Nav.State.MOVING && b.tick - asked < 3000) return false;
        b.nav.stop(); look = 3;
        return true;
    }
    public void childDone(Task c, boolean good) { if (c instanceof Stairs) { ok = good; if (good) bad = 0; else bad++; } }
    public R tick(Out out) {
        Avatar a = b.me;
        if (look < 3 && !known(out)) return R.RUN;
        double dy = a.y() - ty, ex = tx + 0.5 - a.x(), ez = tz + 0.5 - a.z(), flat = Math.hypot(ex, ez);
        if (dy < 9) return done("far enough down");
        if (begun == null) begun = new double[] {a.x(), a.z()};
        if (flat > Math.hypot(tx + 0.5 - begun[0], tz + 0.5 - begun[1]) + 24) return fail("I am somewhere else now, not from here");
        if (legs++ > 60) return fail("I do not get down there");
        if (a.inWater() || bad >= 4) {
            if (++shifts > 7) return fail("I find no dry way down there");
            bad = 0; ok = true;
            double an = shifts * 2.4, r = 6 + shifts * 1.5;
            b.push(new Tasks.Goto(b, tx + (int) (Math.cos(an) * r), null, tz + (int) (Math.sin(an) * r), 2).within(30), "a better place to go down");
            return R.RUN;
        }
        int[] vx = {1, 0, -1, 0}, vz = {0, 1, 0, -1};
        int toward = Math.abs(ex) > Math.abs(ez) ? ex > 0 ? 0 : 2 : ez > 0 ? 1 : 3;
        int len;
        if (ok && flat > 9) { dir = toward; len = (int) Math.min(dy - 6, Math.max(4, Math.max(Math.abs(ex), Math.abs(ez)))); }
        else { dir = dir < 0 ? toward : (dir + 1) % 4; len = 5; }
        b.push(new Stairs(b, vx[dir], vz[dir], ty + 3, Math.max(3, len), null).within(90), "down to " + ty);
        return R.RUN;
    }
}
