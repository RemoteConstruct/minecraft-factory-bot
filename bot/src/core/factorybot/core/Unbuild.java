package factorybot.core;

import java.util.*;

/** The player has said that the old base is not needed any more: its machines, furnaces and empty chests come along to the new home, by day. */
final class Unbuild extends Task {
    static final String DONE = "old_base/down", SEEN = "old_base/seen";
    private final Map<Long, Integer> bad = new HashMap<>();
    private long at = Long.MIN_VALUE, last = Long.MIN_VALUE; private int got, loose, trips, walks, looks; private boolean home, count;
    Unbuild(Brain b) { super(b, "unbuild"); note = "the old base comes along"; }
    private static int[] base(Brain b) { return b.cfg.oldBase; }
    static boolean inside(Brain b, double x, double z) { int[] c = base(b); return c != null && Math.hypot(c[0] - x, c[1] - z) <= c[2]; }
    static boolean by(Brain b) { return b.me.hasSky() && b.me.dayTime() < 10000 && b.me.food() >= 14 && b.me.health() > 12 && b.threats.nearest() > 12; }
    /** Worth taking down: what somebody made, does something, and is not full of things still. */
    private boolean wanted(long p) {
        int x = P.x(p), y = P.y(p), z = P.z(p);
        if (!inside(b, x, z) || bad.getOrDefault(p, 0) > 1 || b.foreign(x, z) || b.stations.inside(b.me.dimension(), x, y, z)) return false;
        if (b.home != null && Math.hypot(P.x(b.home.pos()) - x, P.z(b.home.pos()) - z) < b.cfg.homeRadius) return false;
        Cells.Info i = b.mem.info(x, y, z);
        if (!i.is(Cells.CONTAINER)) return true;
        Chests.Rec r = b.chests.get(b.me.dimension(), p);
        return r != null && r.items.isEmpty();
    }
    private long next() {
        long[] r = {Long.MIN_VALUE}; double[] d = {1e9};
        // from the top down, so that nothing that hangs on something else falls away from me
        b.scanNear(i -> i.is(Cells.MACHINE | Cells.CONTAINER | Cells.FURNACE | Cells.WORKBENCH) && !i.is(Cells.SPAWNER | Cells.TREASURE) && !i.id.startsWith("lootr:"), base(b)[2] * 2 + 8, (p, q) -> { double v = q - P.y(p) * 1.5; if (v < d[0] && wanted(p)) { d[0] = v; r[0] = p; } });
        return r[0];
    }
    public void childDone(Task c, boolean ok) {
        if (!c.name.equals("mine") || at == Long.MIN_VALUE) return;
        if (ok) { got++; loose++; last = at; b.chests.forget(b.me.dimension(), at); } else bad.merge(at, 1, Integer::sum);
        at = Long.MIN_VALUE;
    }
    public R tick(Out out) {
        int[] c = base(b);
        if (c == null || b.home == null) return fail("nothing to take down");
        if (home) {
            if (!b.nearHome(P.floor(b.me.x()), P.floor(b.me.z()), 14)) { if (++walks > 4) return fail("I do not get home with it"); b.push(new Places.Trip(b, P.x(b.home.pos()), P.z(b.home.pos()), 10), "home with it"); return R.RUN; }
            home = false; walks = 0; count = true;
            b.push(new Tasks.Deposit(b, "junk", 0, null).within(200), "into my chests");
            return R.RUN;
        }
        if (count) { count = false; if (++trips >= 4 || b.bag.free() < 8 || !by(b)) return done("took down " + got + " blocks of the old base"); }
        if (!inside(b, b.me.x(), b.me.z())) {
            if (++walks > 4) return fail("I do not get to the old base");
            b.push(new Places.Trip(b, c[0], c[1], Math.max(4, c[2] * 0.6)), "to the old base"); return R.RUN;
        }
        walks = 0;
        long t = b.me.dayTime();
        boolean late = t > 11000 && t < 23500;
        long p = b.bag.free() < 3 || late ? Long.MIN_VALUE : next();
        if (loose > 0 && (loose >= 4 || p == Long.MIN_VALUE || P.dist(p, P.x(last), P.y(last), P.z(last)) > 5)) { loose = 0; b.push(new Tasks.Collect(b, s -> true, 8, 8).at_(last), "what came off"); return R.RUN; }
        if (p == Long.MIN_VALUE) {
            if (b.bag.free() >= 3 && !late) {
                if (looks++ < 2) { b.push(looks == 1 ? new Tasks.ScanChests(b, c[2]) : new Tasks.Survey(b, i -> false, 1), "is anything left"); return R.RUN; }
                b.plan.parts.add(DONE); b.save();
                b.event("note", "the old base is packed up, " + got + " blocks");
            }
            home = true; return R.RUN;
        }
        at = p; note = "taking down " + b.mem.info(P.x(p), P.y(p), P.z(p)).id;
        b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)).within(40), "comes along");
        return R.RUN;
    }
}
