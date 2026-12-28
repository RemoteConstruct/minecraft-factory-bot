package factorybot.core;

/** Out of a flooded shaft: fresh stairs up through the dry rock beside it. Water does not run uphill, so nothing follows. */
public final class Rise extends Task {
    private int dx, dz, turns, steps, x0, y0, z0;
    private long since = -1, walk = -1, cell = Long.MIN_VALUE, goal;
    public Rise(Brain b) { super(b, "rise"); int[] f = Nav.feet(b.me, b.mem); x0 = f[0]; y0 = f[1]; z0 = f[2]; note = "dry stairs up beside the water"; aim(); }
    /** The side with the most rock and the least water. */
    private void aim() {
        int[] f = Nav.feet(b.me, b.mem);
        double best = -1e9; int bx = 1, bz = 0;
        for (int[] d : Avatar.FACE) {
            if (d[1] != 0 || turns > 0 && d[0] == dx && d[2] == dz) continue;
            double s = b.rnd.nextDouble();
            for (int k = 1; k <= 7; k++) for (int h = 0; h <= 3; h++) for (int w = -1; w <= 1; w++) {
                int x = f[0] + d[0] * k + d[2] * w, y = f[1] + k - 1 + h, z = f[2] + d[2] * k + d[0] * w;
                if (!b.mem.known(x, y, z)) continue;
                Cells.Info i = b.mem.info(x, y, z);
                if (i.is(Cells.LAVA)) s -= 60; else if (i.is(Cells.WATER)) s -= k < 2 ? 2 : 9; else if (i.height <= 0) s -= 1;
            }
            if (s > best) { best = s; bx = d[0]; bz = d[2]; }
        }
        dx = bx; dz = bz;
    }
    /** Shut in under water: only the block over my head is between me and a breath. */
    boolean opening() { int[] f = Nav.feet(b.me, b.mem); return b.mem.info(f[0], f[1] + 2, f[2]).height > 0 && b.me.eyesInWater(); }
    public void pause() { lastStep = Math.max(lastStep, b.tick - 200); walk = -1; cell = Long.MIN_VALUE; }
    /** Level steps first: standing in water nothing holds a step up, so into the rock beside it and up from there. */
    private int level, swims;
    private boolean gasp;
    private long lastStep = b.tick;
    private R turn(String why) { b.log("rise: " + why + " at " + P.floor(b.me.x()) + " " + String.format(java.util.Locale.ROOT, "%.1f", b.me.y()) + " " + P.floor(b.me.z()) + " towards " + dx + " " + dz + (level > 0 ? " level " + P.str(goal) : "")); if (++turns > 7) return fail(why); aim(); lastStep = b.tick; walk = -1; cell = Long.MIN_VALUE; return R.RUN; }
    public R tick(Out out) {
        Avatar a = b.me;
        if (a.openSky() && !a.inWater()) return done("up in the open");
        if (steps > 90) return done(steps + " steps up");
        int[] f = Nav.feet(a, b.mem);
        int x = f[0], y = f[1], z = f[2], nx = x + dx, nz = z + dz;
        // floating up and down in front of the same rock is no progress, whatever it looks like from one moment to the next
        if (b.hands.gaining()) lastStep = Math.max(lastStep, b.tick - 100);
        if (b.tick - lastStep > (b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent()) > 0 ? 300 : 1300)) return turn("I get no further up here");
        if (level > 0) {
            // down to the floor, the two blocks in front away, and in
            int ly = y;
            for (int k = 0; k < 6 && b.mem.known(x, ly - 1, z) && b.mem.info(x, ly - 1, z).height < 0.9; k++) ly--;
            if (walk >= 0) {
                double mx = P.x(goal) + 0.5 - a.x(), mz = P.z(goal) + 0.5 - a.z();
                if (Math.hypot(mx, mz) < 0.35) { walk = -1; cell = Long.MIN_VALUE; lastStep = b.tick; if (--level == 0) aim(); return R.RUN; }
                if (b.tick - walk > 70) return turn("I cannot get in there");
                out.move(a, mx, mz);
                if (a.y() < P.y(goal) - 0.1 || a.onGround() && a.bumped()) out.jump = true; else if (a.inWater() && a.y() > P.y(goal) + 0.4) out.sneak = true;
                return R.RUN;
            }
            if (a.inWater()) { if (a.air() < 110) gasp = true; else if (a.air() > 260) gasp = false; if (gasp && a.eyesInWater()) { out.jump = true; return R.RUN; } if (!a.onGround()) out.sneak = true; }
            for (int h = 1; h >= 0; h--) {
                Cells.Info i = b.mem.info(nx, ly + h, nz);
                for (int[] d : Avatar.FACE) if (b.mem.info(nx + d[0], ly + h + d[1], nz + d[2]).is(Cells.LAVA)) return turn("lava there");
                if (i.height <= 0) continue;
                if (!i.breakable() || i.is(Cells.CONTAINER | Cells.MACHINE | Cells.SPAWNER | Cells.BED)) return turn("something in the way");
                b.hands.mine(out, nx, ly + h, nz);
                return R.RUN;
            }
            if (a.inWater() && a.y() > ly + 0.6) { out.sneak = true; lastStep = Math.max(lastStep, b.tick - 200); return R.RUN; }
            goal = P.pack(nx, ly, nz); walk = b.tick;
            return R.RUN;
        }
        if (walk >= 0) {
            double mx = P.x(goal) + 0.5 - a.x(), mz = P.z(goal) + 0.5 - a.z();
            if (a.y() > P.y(goal) - 0.2 && Math.hypot(mx, mz) < 0.35) { walk = -1; cell = Long.MIN_VALUE; steps++; lastStep = b.tick; return R.RUN; }
            if (b.tick - walk > 70) return turn("I cannot climb out here");
            out.move(a, mx, mz);
            if (a.y() < P.y(goal) - 0.05) out.jump = true;
            return R.RUN;
        }
        // with both feet on the floor the rock goes five times as fast as bobbing up and down in front of it; up only to breathe
        if (a.inWater()) { if (a.air() < 110) gasp = true; else if (a.air() > 260) gasp = false; if (gasp && a.eyesInWater()) { out.jump = true; return R.RUN; } if (!a.onGround()) out.sneak = true; }
        // in the middle of a flooded room: over to the wall first
        if (a.inWater() && b.mem.info(nx, y, nz).height <= 0 && swims < 160) {
            swims++; out.move(a, nx + 0.5 - a.x(), nz + 0.5 - a.z());
            lastStep = Math.max(lastStep, b.tick - 200);
            return R.RUN;
        }
        int[][] cells = {{x, y + 2, z}, {nx, y + 2, nz}, {nx, y + 1, nz}};
        for (int[] c : cells) {
            if (a.inWater() && c[0] == x && c[2] == z) continue; // I am in it already
            for (int[] d : Avatar.FACE) {
                int qx = c[0] + d[0], qy = c[1] + d[1], qz = c[2] + d[2];
                Cells.Info q = b.mem.info(qx, qy, qz);
                if (q.is(Cells.LAVA)) return turn("lava beside the stairs");
                if (q.is(Cells.WATER) && (steps > 1 || qy > y + 2) && !(qx == x && qz == z)) return turn("water on every side, " + qx + " " + qy + " " + qz);
            }
        }
        for (int[] c : cells) {
            Cells.Info i = b.mem.info(c[0], c[1], c[2]);
            if (i.height <= 0 && (b.mem.known(c[0], c[1], c[2]) || since > 0 && b.tick - since > 40 && cell == P.pack(c[0], c[1], c[2]))) continue;
            long p = P.pack(c[0], c[1], c[2]);
            if (p != cell) { cell = p; since = b.tick; }
            if (b.tick - since > 900) return turn("this rock will not go");
            if (i.height <= 0) { out.lookAt(a, c[0] + 0.5, c[1] + 0.5, c[2] + 0.5); out.precise = true; return R.RUN; }
            if (!i.breakable() || i.is(Cells.CONTAINER | Cells.MACHINE | Cells.SPAWNER | Cells.BED)) return turn("something in the way");
            b.hands.mine(out, c[0], c[1], c[2]);
            return R.RUN;
        }
        Cells.Info step = b.mem.info(nx, y, nz);
        if (step.height < 0.95) {
            // no step to stand on: one of my own blocks
            if (b.bag.countBuilding() == 0) return turn("no step to stand on");
            long p = P.pack(nx, y, nz);
            if (p != cell) { cell = p; since = b.tick; }
            if (b.tick - since > 80) return turn("no step to stand on");
            b.hands.place(out, nx, y, nz, q -> q.building, false);
            return R.RUN;
        }
        goal = P.pack(nx, y + 1, nz);
        walk = b.tick;
        return R.RUN;
    }
}
