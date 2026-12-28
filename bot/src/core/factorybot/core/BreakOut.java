package factorybot.core;

/** Shut in and no way anywhere: straight up, a block under my feet for each one over my head, through water when it comes. */
public final class BreakOut extends Task {
    private long since, tap, gain;
    private double base, top;
    private int flips, looks, x, z;
    public BreakOut(Brain b) { super(b, "break_out"); int[] f = Nav.feet(b.me, b.mem); x = f[0]; z = f[2]; top = b.me.y(); gain = since = b.tick; note = "straight up and out of here"; }
    public void pause() { b.nav.stop(); }
    /** Water over my head lets light through and is no way out yet. */
    private boolean under() { int y = b.me.footY(); for (int h = 2; h < 12; h++) if (b.mem.info(x, y + h, z).is(Cells.WATER)) return true; return false; }
    private boolean lava(int y) { for (int[] d : Avatar.FACE) if (b.mem.info(x + d[0], y + d[1], z + d[2]).is(Cells.LAVA)) return true; return false; }
    public R tick(Out out) {
        Avatar a = b.me;
        if (a.openSky() && !under() && (a.onGround() || !a.inWater() || a.air() > 280)) return done("out in the open");
        if (a.menu() != null) { a.closeMenu(); return R.RUN; }
        if (a.y() > top + 0.8) { top = a.y(); gain = b.tick; }
        int y = a.footY();
        if (P.floor(a.x()) != x || P.floor(a.z()) != z) { x = P.floor(a.x()); z = P.floor(a.z()); }
        if (b.tick - gain > 900) { // no progress in this shaft: the one beside it
            if (++flips > 3) return fail("I cannot dig myself out either");
            gain = b.tick; b.push(new Rise(b).within(600), "stairs then"); return R.RUN;
        }
        double cx = x + 0.5 - a.x(), cz = z + 0.5 - a.z();
        if (Math.hypot(cx, cz) > 0.12) { out.move(a, cx, cz); if (a.onGround()) out.sneak = true; }
        if (!a.onGround() && !a.inWater()) return hop(out, cx, cz); // in the air on my own pillar: only the block below counts
        Cells.Info up = b.mem.info(x, y + 2, z), head = b.mem.info(x, y + 1, z);
        int h = head.height > 0 ? y + 1 : y + 2;
        Cells.Info i = b.mem.info(x, h, z);
        if (i.height > 0) {
            if (lava(h)) return fail("lava above me");
            if (!i.breakable() || i.is(Cells.CONTAINER | Cells.MACHINE | Cells.SPAWNER | Cells.BED)) return fail(i.id + " above me");
            if (a.inWater() && a.eyesInWater() && a.air() < 60) out.jump = true;
            b.hands.mine(out, x, h, z);
            return R.RUN;
        }
        // never dig or jump into what I have not seen: a look up first
        if (a.onGround() && !b.mem.known(x, y + 2, z) && looks < 40) { looks++; out.lookAt(a, x + 0.5, y + 2.2, z + 0.5); out.precise = true; return R.RUN; }
        if (b.mem.known(x, y + 2, z)) looks = 0;
        if (a.inWater()) { out.jump = true; out.sneak = false; return R.RUN; }
        return hop(out, cx, cz);
    }
    private R hop(Out out, double cx, double cz) {
        Avatar a = b.me;
        out.look = true; out.yaw = a.yaw(); out.pitch = 88; out.precise = true;
        if (!b.bag.holdBuilding()) { if (b.bag.countBuilding() > 0) return R.RUN; if (++flips > 2) return fail("nothing to stand on"); b.push(new Rise(b).within(600), "nothing to stand on, so stairs"); return R.RUN; }
        if (a.pitch() < 78) return R.RUN;
        if (a.onGround()) { base = a.y(); if (Math.hypot(cx, cz) < 0.25) { out.jump = true; out.sneak = false; } return R.RUN; }
        Avatar.Cross c = a.cross();
        int by = P.floor(base + 0.2);
        if (a.y() > by + 1.0 && b.tick > tap && c != null && c.block() && c.face() == 1 && c.y() == by - 1) { out.useTap = true; tap = b.tick + 5; }
        return R.RUN;
    }
}
