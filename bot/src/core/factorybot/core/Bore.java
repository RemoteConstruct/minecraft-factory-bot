package factorybot.core;

import java.util.function.Predicate;

/** A level tunnel three wide and three high with a hammer: one blow at the block in front of the face takes nine, never the floor. */
final class Bore extends Task {
    private int most = 8;
    Bore only(int n) { most = n; return this; }
    private final int dx, dz;
    private final Predicate<Cells.Info> want;
    private int steps, looked;
    private long cell = Long.MIN_VALUE, since, walk = -1;
    Bore(Brain b, int dx, int dz, Predicate<Cells.Info> want) { super(b, "bore"); this.dx = dx; this.dz = dz; this.want = want; note = "a wide tunnel with the hammer"; }
    /** Slot of a hammer that still has some life in it, or -1. */
    static int hammer(Brain b) {
        var l = b.me.bag();
        for (int s = 0; s < 36; s++) { ItemView i = l.get(s); if (!i.empty() && i.kind.equals("hammer") && i.left() > 12) return s; }
        return -1;
    }
    private boolean broke(int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).height <= 0 && PathSearch.open(b.mem.info(x, y, z)); }
    public R tick(Out out) {
        Avatar a = b.me;
        for (long p : b.freshSeen) if (want.test(b.mem.info(P.x(p), P.y(p), P.z(p))) && P.dist(p, a.x(), a.eyeY(), a.z()) < 8 && b.avoid.getOrDefault(p, 0L) <= b.tick && !b.shut(p)) return done("there is some");
        if (a.inWater()) return fail("water in the tunnel");
        if (!a.onGround()) return R.RUN;
        int[] f = Nav.feet(a, b.mem);
        int x = f[0], y = f[1], z = f[2], nx = x + dx, nz = z + dz;
        if (walk >= 0) {
            double mx = P.x(cell) + 0.5 - a.x(), mz = P.z(cell) + 0.5 - a.z();
            if (Math.hypot(mx, mz) < 0.28) { walk = -1; cell = Long.MIN_VALUE; steps++; looked = 0; return R.RUN; }
            if (b.tick - walk > 50) return fail("I cannot get on here");
            out.move(a, mx, mz);
            return R.RUN;
        }
        if (steps >= most || b.bag.free() < 1) return done(steps + " blocks on");
        int slot = hammer(b);
        if (slot < 0) return done("the hammer is worn out");
        // nothing that runs, nothing of anybody's and nothing the hammer would spoil in what one blow takes, nor right behind it
        for (int u = -1; u <= 1; u++) for (int h = 0; h <= 2; h++) {
            int cx = nx + u * dz, cy = y + h, cz = nz + u * dx;
            Cells.Info c = b.mem.info(cx, cy, cz);
            if (b.foreign(cx, cz)) return fail("claimed here");
            if (b.steps().contains(P.pack(cx, cy, cz)) && c.height > 0) return fail("other stairs of mine");
            if (b.mem.known(cx, cy, cz) && c.height > 0) {
                if (c.is(Cells.CONTAINER | Cells.MACHINE | Cells.SPAWNER | Cells.BED | Cells.WORKBENCH) || !Names.natural(c.id)) return fail("something stands in there");
                if (c.needsTool && !a.harvests(b.mem.cell(cx, cy, cz), slot)) return fail("something in there the hammer would spoil");
            }
            for (int[] d : Avatar.FACE) if (b.mem.info(cx + d[0], cy + d[1], cz + d[2]).is(Cells.WATER | Cells.LAVA)) return fail(b.mem.info(cx + d[0], cy + d[1], cz + d[2]).is(Cells.LAVA) ? "lava ahead" : "water ahead");
        }
        for (int h = 1; h >= 0; h--) {
            if (broke(nx, y + h, nz)) continue;
            if (!b.mem.known(nx, y + h, nz)) { if (looked++ > 14) return fail("I cannot see what is ahead"); look(out, nx, y + h, nz); return R.RUN; }
            Cells.Info c = b.mem.info(nx, y + h, nz);
            if (!c.breakable() || b.mem.info(nx, y + 3, nz).is(Cells.GRAVITY)) return fail("not through this");
            long p = P.pack(nx, y + h, nz);
            if (p != cell) { cell = p; since = b.tick; }
            if (b.tick - since > 200) return fail("this block will not go");
            double mx = x + 0.5 - a.x(), mz = z + 0.5 - a.z();
            if (Math.hypot(mx, mz) > 0.3) { out.move(a, mx, mz); out.sneak = true; }
            // the lower one alone would take the floor with it: that is work for the pickaxe
            if (h == 1 && c.is(Cells.FULL)) b.hands.with(slot);
            b.hands.mine(out, nx, y + h, nz);
            return R.RUN;
        }
        Cells.Info floor = b.mem.info(nx, y - 1, nz);
        if (!b.mem.known(nx, y - 1, nz)) { if (looked++ > 40) return fail("I cannot see the floor"); look(out, nx, y - 1, nz); out.sneak = true; return R.RUN; }
        if (floor.height < 0.95 || floor.is(Cells.HURT)) return fail("no floor ahead");
        cell = P.pack(nx, y, nz);
        walk = b.tick;
        return R.RUN;
    }
    private void look(Out out, int x, int y, int z) { out.lookAt(b.me, x + 0.5, y + 0.9, z + 0.5); out.precise = true; }
}
