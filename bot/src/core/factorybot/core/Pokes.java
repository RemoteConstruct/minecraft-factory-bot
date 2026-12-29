package factorybot.core;

import java.util.function.Predicate;

/** Strip mining without walking: from the main tunnel holes one block wide to the left, to the right and up, as far as the arm reaches, to see what is in the rock. */
final class Pokes extends Task {
    static final double REACH = 4.35;
    private final int x, y, z;
    private final int[][] ways;
    private final Predicate<Cells.Info> want;
    private int way, far = 1, looked, holes;
    private long cell = Long.MIN_VALUE, since;
    Pokes(Brain b, int dirX, int dirZ, Predicate<Cells.Info> want) {
        super(b, "pokes");
        int[] f = Nav.feet(b.me, b.mem);
        x = f[0]; y = f[1]; z = f[2];
        ways = new int[][] {{dirZ, 0, -dirX}, {-dirZ, 0, dirX}, {0, 1, 0}};
        this.want = want;
        note = "holes to the sides and up";
    }
    private R next() { way++; far = 1; looked = 0; cell = Long.MIN_VALUE; return R.RUN; }
    public R tick(Out out) {
        Avatar a = b.me;
        if (way >= ways.length) return done(holes + " blocks out of the walls");
        for (long p : b.freshSeen) if (want.test(b.mem.info(P.x(p), P.y(p), P.z(p))) && P.dist(p, a.x(), a.eyeY(), a.z()) < 7) return done("there is some");
        if (a.inWater() || Math.hypot(x + 0.5 - a.x(), z + 0.5 - a.z()) > 1.2 || Math.abs(a.y() - y) > 0.6) return done("moved off");
        if (Math.hypot(x + 0.5 - a.x(), z + 0.5 - a.z()) > 0.22) { out.move(a, x + 0.5 - a.x(), z + 0.5 - a.z()); out.sneak = true; }
        int[] w = ways[way];
        int up = w[1] == 1 ? 2 : 1, cx = x + w[0] * far, cy = y + (w[1] == 1 ? 1 + far : up), cz = z + w[2] * far;
        if (Math.sqrt(Math.pow(cx + 0.5 - w[0] * 0.5 - a.x(), 2) + Math.pow(cy + (w[1] == 1 ? 0 : 0.5) - a.eyeY(), 2) + Math.pow(cz + 0.5 - w[2] * 0.5 - a.z(), 2)) > REACH) return next();
        // neither water nor lava, nor anything loose, may come to me through the hole
        for (int[] d : Avatar.FACE) if (b.mem.info(cx + d[0], cy + d[1], cz + d[2]).is(Cells.WATER | Cells.LAVA)) return next();
        if (b.steps().contains(P.pack(cx, cy, cz))) return next();
        Cells.Info c = b.mem.info(cx, cy, cz);
        if (b.mem.known(cx, cy, cz) && c.height <= 0) {
            if (cell != P.pack(cx, cy, cz)) { if (looked++ > 0 || far > 1) return next(); } // a cave or an old hole: enough seen
            far++; holes++; looked = 0; cell = Long.MIN_VALUE;
            return R.RUN;
        }
        if (!b.mem.known(cx, cy, cz)) { if (looked++ > 14) return next(); out.lookAt(a, cx + 0.5, cy + 0.5, cz + 0.5); out.precise = true; return R.RUN; }
        if (!c.breakable() || !c.is(Cells.FULL) || c.is(Cells.GRAVITY | Cells.CONTAINER | Cells.MACHINE | Cells.SPAWNER) || !Names.natural(c.id) || w[1] == 1 && b.mem.info(cx, cy + 1, cz).is(Cells.GRAVITY)) return next();
        long p = P.pack(cx, cy, cz);
        if (p != cell) { cell = p; since = b.tick; }
        if (b.tick - since > 120) return next();
        b.hands.mine(out, cx, cy, cz);
        return R.RUN;
    }
}
