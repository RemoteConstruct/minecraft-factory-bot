package factorybot.core;

import java.util.function.Predicate;

/** Clean stairs down, one block wide: three blocks out in front, a step down, and again. The way back up is a walk. */
public final class Stairs extends Task {
    private final int dx, dz, bottom, most;
    private final Predicate<Cells.Info> stop;
    private int steps, looked;
    private long cellAt = Long.MIN_VALUE, since, walk = -1;
    public Stairs(Brain b, int dx, int dz, int bottom, int most, Predicate<Cells.Info> stop) {
        super(b, "stairs");
        this.dx = dx; this.dz = dz; this.bottom = bottom; this.most = most; this.stop = stop;
        note = "down to y " + bottom;
    }
    private long was = Long.MIN_VALUE;
    private boolean cave, inCave;
    public void childDone(Task c, boolean good) { if (c instanceof IntoCave && good) inCave = true; }
    public void pause() { walk = -1; cellAt = Long.MIN_VALUE; }
    public R tick(Out out) {
        Avatar a = b.me;
        if (inCave) return done("into a cave");
        // slept at home or ran from somebody in between: stairs are cut where they were begun and nowhere else
        long now = P.pack(P.floor(a.x()), P.floor(a.y()), P.floor(a.z()));
        if (was != Long.MIN_VALUE && P.dist(was, a.x(), a.y(), a.z()) > 7) return fail("I am somewhere else now");
        was = now;
        if (stop != null && steps > 0) for (long p : b.freshSeen) if (stop.test(b.mem.info(P.x(p), P.y(p), P.z(p))) && P.dist(p, a.x(), a.y(), a.z()) < 10 && b.avoid.getOrDefault(p, 0L) <= b.tick && !b.shut(p)) return done("something to dig here");
        int[] f = Nav.feet(a, b.mem);
        int x = f[0], y = f[1], z = f[2];
        if (!a.onGround() && walk < 0) return R.RUN;
        if (a.inWater()) return fail("water in the stairs");
        if (y <= bottom || steps >= most) return done(steps + " steps down");
        int nx = x + dx, nz = z + dz;
        if (walk >= 0) {
            // on the way to the middle of the next step
            double mx = P.x(cellAt) + 0.5 - a.x(), mz = P.z(cellAt) + 0.5 - a.z();
            if (a.onGround() && y <= P.y(cellAt) && Math.hypot(mx, mz) < 0.28) { walk = -1; cellAt = Long.MIN_VALUE; steps++; looked = 0; return R.RUN; }
            if (b.tick - walk > 50) return fail("I cannot step down here");
            // the eyes are on the next block already while the feet go down
            if (steps + 1 < most && y - 1 > bottom - 1) for (int h = 1; h >= -1; h--) {
                int ax = P.x(cellAt) + dx, ay = P.y(cellAt) + h, az = P.z(cellAt) + dz;
                if (b.mem.known(ax, ay, az) && b.mem.info(ax, ay, az).height <= 0) continue;
                // as it will look from down there, not from up here: on landing the first blow falls at once
                double ex = P.x(cellAt) + 0.5, ey = P.y(cellAt) + 1.62, ez = P.z(cellAt) + 0.5, tx = ax + 0.5 - dx * 0.48 - ex, ty = ay + 0.5 - ey, tz = az + 0.5 - dz * 0.48 - ez;
                out.look = true; out.planned = true; out.yaw = (float) Math.toDegrees(Math.atan2(-tx, tz)); out.pitch = (float) -Math.toDegrees(Math.atan2(ty, Math.hypot(tx, tz)));
                Avatar.Cross c = a.cross();
                Cells.Info n = b.mem.info(ax, ay, az);
                if (c != null && c.block() && c.x() == ax && c.y() == ay && c.z() == az && a.y() < P.y(cellAt) + 0.95 && dry(ax, P.y(cellAt), az) && n.breakable() && !n.is(Cells.CONTAINER | Cells.MACHINE | Cells.SPAWNER | Cells.BED) && !b.shut(P.pack(ax, ay, az)) && b.bag.canHarvest(b.mem.cell(ax, ay, az)) && !b.steps().contains(P.pack(ax, ay, az))) b.hands.mine(out, ax, ay, az, h > -1 ? P.pack(ax, ay - 1, az) : Long.MIN_VALUE);
                break;
            }
            out.move(a, mx, mz);
            if (Math.hypot(mx, mz) < 0.45 && y <= P.y(cellAt)) out.sneak = true; // not before I am down: crouching holds me at the edge
            return R.RUN;
        }
        // nothing that runs may be behind any of it
        for (int h = 1; h >= -2; h--) {
            for (int[] d : Avatar.FACE) {
                Cells.Info q = b.mem.info(nx + d[0], y + h + d[1], nz + d[2]);
                if (q.is(Cells.WATER | Cells.LAVA)) return fail(q.is(Cells.LAVA) ? "lava ahead" : "water ahead");
            }
        }
        for (int h = 1; h >= -1; h--) if (b.steps().contains(P.pack(nx, y + h, nz)) && b.mem.info(nx, y + h, nz).height > 0) return fail("other stairs of mine");
        for (int h = 1; h >= -1; h--) {
            Cells.Info c = b.mem.info(nx, y + h, nz);
            if (b.mem.known(nx, y + h, nz) && c.height <= 0 && PathSearch.open(c)) continue;
            if (!b.mem.known(nx, y + h, nz) && looked < 12) { looked++; look(out, nx, y + h, nz); return R.RUN; }
            if (!c.breakable() || c.is(Cells.CONTAINER | Cells.MACHINE | Cells.SPAWNER | Cells.BED) || !b.bag.canHarvest(b.mem.cell(nx, y + h, nz)) && c.needsTool) return fail(b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent()) == 0 ? "nothing to dig with" : "something in the way of the stairs");
            long p = P.pack(nx, y + h, nz);
            if (p != cellAt) { cellAt = p; since = b.tick; }
            if (b.tick - since > 240) return fail("this block will not go");
            // stay in the middle of my own step
            double mx = x + 0.5 - a.x(), mz = z + 0.5 - a.z();
            if (Math.hypot(mx, mz) > 0.3) { out.move(a, mx, mz); out.sneak = true; }
            b.hands.mine(out, nx, y + h, nz, h > -1 ? P.pack(nx, y + h - 1, nz) : Long.MIN_VALUE);
            return R.RUN;
        }
        // the step itself: seen, whole and dry, or not at all
        Cells.Info floor = b.mem.info(nx, y - 2, nz);
        if (!b.mem.known(nx, y - 2, nz)) {
            if (looked++ < 40) { look(out, nx, y - 2, nz); out.sneak = true; return R.RUN; }
            return fail("I cannot see the next step");
        }
        if (floor.height < 0.95 || floor.is(Cells.HURT)) {
            // an open cave down there is a gift: from the edge down into it, and on from the bottom
            if (!cave && !b.bare() && b.tick > b.noCave && !floor.is(Cells.HURT | Cells.WATER) && y - bottom > 3 && !b.hasTask("into_cave")) { cave = true; b.push(new IntoCave(b, dx, dz, bottom), "a cave under my stairs"); return R.RUN; }
            return fail("a hole under the next step");
        }
        cellAt = P.pack(nx, y - 1, nz);
        walk = b.tick;
        return R.RUN;
    }
    /** Nothing that runs behind any block of that step. */
    private boolean dry(int nx, int y, int nz) {
        for (int h = 1; h >= -2; h--) for (int[] d : Avatar.FACE) if (b.mem.info(nx + d[0], y + h + d[1], nz + d[2]).is(Cells.WATER | Cells.LAVA)) return false;
        return true;
    }
    private void look(Out out, int x, int y, int z) { out.lookAt(b.me, x + 0.5, y + 0.9, z + 0.5); out.precise = true; }
}
