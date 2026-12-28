package factorybot.core;

/** My stairs came out over a cave: from the edge down into it, that saves all the digging below. A look over the edge first, then down along the wall. */
final class IntoCave extends Task {
    private final int dx, dz, bottom;
    private int phase, sx, sy, sz, tx, ty, tz;
    private long since;
    IntoCave(Brain b, int dx, int dz, int bottom) { super(b, "into_cave"); this.dx = dx; this.dz = dz; this.bottom = bottom; note = "down into the cave"; }
    /** The deepest floor I can see from here that is dry, a good step lower and not far to the side. */
    private boolean pick() {
        int bx = 0, by = 0, bz = 0; double bs = 3;
        for (int x = sx - 12; x <= sx + 12; x++) for (int z = sz - 12; z <= sz + 12; z++) {
            double flat = Math.hypot(x - sx, z - sz);
            if (flat > 12) continue;
            for (int y = sy - 4; y >= Math.max(bottom, sy - 32); y--) {
                double s = sy - y - flat * 0.6;
                if (s <= bs || !b.mem.known(x, y, z) || !b.mem.known(x, y - 1, z) || Double.isNaN(PathSearch.floorY(b.mem, x, y, z)) || PathSearch.wet(b.mem.info(x, y, z)) || b.zoned(x, y, z) || b.avoid.getOrDefault(P.pack(x, y, z), 0L) > b.tick) continue;
                boolean hot = false;
                for (int[] d : Avatar.FACE) hot |= b.mem.info(x + d[0], y + d[1], z + d[2]).is(Cells.LAVA | Cells.HURT);
                if (hot || Math.hypot(x - sx, z - sz) < 1.5 && b.bag.countBuilding() < 3) continue;
                bs = s; bx = x; by = y; bz = z;
            }
        }
        if (bs <= 3) return false;
        tx = bx; ty = by; tz = bz;
        return true;
    }
    public R tick(Out out) {
        Avatar a = b.me;
        if (phase == 0) {
            int[] f = Nav.feet(a, b.mem); sx = f[0]; sy = f[1]; sz = f[2];
            if (since == 0) since = b.tick;
            // over the edge, from left to right
            double k = (b.tick - since) / 36.0, yaw = Math.toDegrees(Math.atan2(-dx, dz));
            out.look = true; out.yaw = yaw + (k - 0.5) * 100; out.pitch = 50 + 25 * Math.sin(k * 9); out.sneak = true;
            if (k < 1) return R.RUN;
            if (!pick()) return fail("nothing to stand on down there");
            phase = 1; since = b.tick;
            b.log("a cave below my stairs: down into it, to " + tx + " " + ty + " " + tz);
        }
        Nav.State s = Tasks.walk(b, out, new Goal.Near(tx, ty, tz, 1.6), Tasks.travel(b).dig(true).place(true));
        if (s == Nav.State.ARRIVED || a.onGround() && a.y() < ty + 1.2) { b.nav.stop(); return done("down in the cave"); }
        if (s == Nav.State.FAILED || b.tick - since > 500) {
            b.nav.stop();
            b.avoid.put(P.pack(tx, ty, tz), b.tick + 6000);
            if (a.y() < sy - 4) return done("some way down in the cave");
            b.noCave = b.tick + 1500;
            return fail("no way down into that cave");
        }
        return R.RUN;
    }
    public void pause() { b.nav.stop(); }
}
