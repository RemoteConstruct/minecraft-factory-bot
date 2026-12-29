package factorybot.core;

import java.util.*;

/**
 * Fill empty blaze burners. Create lets a player tap a blaze spawner with one, which is quicker and safer than
 * chasing a blaze; a blaze that comes within reach on the way is taken as well.
 */
public final class Catch extends Task {
    private static final String EMPTY = "create:empty_blaze_burner", FULL = "create:blaze_burner";
    private final int n, had;
    private int tries, legs, taps, lairs, ups; private boolean looked;
    private long spawner = Long.MIN_VALUE, next, brave;
    private boolean there;
    private final List<double[]> seen = b.fortSeen;
    public Catch(Brain b, int n) { super(b, "catch_blaze"); this.n = n; had = b.bag.count(FULL); note = n + " blaze burners"; }
    private java.util.function.Predicate<Sighting> meet;
    /** Not to catch any, only to find where they are: the same way through the fortress, whatever I am after there. */
    static Catch search(Brain b, java.util.function.Predicate<Sighting> meet) { Catch c = new Catch(b, 1); c.meet = meet; c.note = "looking for blazes"; return c; }
    /** An empty burner within reach of the hand before any blaze is. True while it is being moved there. */
    static boolean handy(Brain b) {
        if (b.bag.count(EMPTY) == 0 || b.threats.nearest() <= 9 || b.me.menu() != null) return false;
        for (int k = 0; k < 9; k++) if (b.me.bag().get(k).id.equals(EMPTY)) return false;
        b.bag.hold(i -> i.id.equals(EMPTY), i -> 0); return true;
    }
    public void childDone(Task c, boolean good) { if (!good && spawner != Long.MIN_VALUE) tries++; }
    public void pause() { there = false; fresh = null; }
    private int ready() { for (int k = 0; k < 9; k++) if (b.me.bag().get(k).id.equals(EMPTY)) return k; return -1; }
    private Nav.Style eyes() { Nav.Style s = Tasks.travel(b).dig(false).place(false); s.curious = true; return s; }
    private boolean blind; private Fresh fresh; private Goal.Column prey; private final Map<Integer, Integer> chased = new HashMap<>();
    /** Any floor of the fortress away from where I have been, the closest on foot. */
    private record Fresh(Remembered w, List<double[]> seen) implements Goal {
        public double h(int x, int y, int z) { return 0; }
        private double off(int x, int y, int z) { double m = 13; for (double[] q : seen) if (Math.abs(q[1] - y) < 7) m = Math.min(m, Math.hypot(q[0] - x, q[2] - z)); return m; }
        public boolean done(int x, int y, int z) { return fort(w.info(x, y - 1, z)) && w.known(x, y, z) && off(x, y, z) >= 6; }
        /** A few steps on is worth it at a corner, a whole new stretch is worth a longer walk. */
        public double extra(int x, int y, int z) { return (13 - off(x, y, z)) * 12; }
        public boolean soft() { return true; }
        public boolean equals(Object o) { return o == this; }
        public int hashCode() { return System.identityHashCode(this); }
    }
    private static boolean fort(Cells.Info i) { return i.is(Cells.SPAWNER) || i.id.startsWith("minecraft:") && i.id.contains("nether_brick"); }
    public R tick(Out out) {
        if (meet != null) { for (Sighting s : b.vision.sightings.values()) if (meet.test(s)) { b.nav.stop(); return done("there is one"); } if (!b.me.dimension().equals("minecraft:the_nether")) return fail("there are no blazes here"); if (tries > 6) return fail("I cannot get to a blaze spawner"); }
        int got = b.bag.count(FULL) - had;
        if (meet == null) note = got + "/" + n + " blaze burners";
        if (meet == null && got >= n) return done("caught " + got + " blazes");
        if (!b.me.dimension().equals("minecraft:the_nether")) return fail("there are no blazes here");
        if (meet == null && b.bag.count(EMPTY) == 0) return got > 0 ? done("caught " + got + " blazes") : fail("I have no empty blaze burner");
        if (tries > 6) return fail("I cannot get to a blaze spawner");
        Avatar a = b.me;
        // the burner within reach before any blaze is
        if (b.threats.nearest() > 9 && b.me.menu() == null && ready() < 0 && b.bag.count(EMPTY) > 0) { if (b.tick % 3 == 0) b.nav.stop(); b.bag.hold(i -> i.id.equals(EMPTY), i -> 0); return R.RUN; }
        // every spot I walk over counts as seen, not only where I stopped
        if (b.tick % 5 == 0 && a.onGround()) { boolean n = true; for (int i = seen.size() - 1; i >= 0 && n; i--) { double[] q = seen.get(i); if (Math.hypot(q[0] - a.x(), q[2] - a.z()) < 3 && Math.abs(q[1] - a.y()) < 3) n = false; } if (n) { seen.add(new double[] {a.x(), a.y(), a.z()}); if (seen.size() > 900) seen.remove(0); } }
        // one floating right in front of us
        for (Sighting s : b.vision.sightings.values()) {
            if (s.item || !Names.path(s.type).equals("blaze") || s.dist(a.x(), a.eyeY(), a.z()) > 3.4 || b.tick - s.seenTick > 10) continue;
            if (ready() < 0) continue;
            if (!b.bag.holdSlot(ready())) return R.RUN;
            out.lookAt(a, s.x, s.y + 0.9, s.z); out.urgent = true;
            Avatar.Cross c = a.cross();
            if (c != null && !c.block() && c.entity() == s.id && b.tick > next) { out.useTap = true; next = b.tick + 8; }
            return R.RUN;
        }
        // one further off: that is what I came for, so after it, with the burner in the hand
        if (meet == null && (b.threats.nearest() > 2 || b.me.health() > 8)) {
            Sighting q = null; double qd = 22;
            for (Sighting s : b.vision.sightings.values()) if (!s.item && !s.heard && Names.path(s.type).equals("blaze") && b.tick - s.seenTick < 40 && chased.getOrDefault(s.id, 0) < 300 && Math.abs(s.y - a.y()) < 6 && s.dist(a.x(), a.y(), a.z()) < qd) { qd = s.dist(a.x(), a.y(), a.z()); q = s; }
            if (q != null) {
                chased.merge(q.id, 1, Integer::sum); b.threats.ignore("blaze", 40, 9);
                if (ready() >= 0) b.bag.holdSlot(ready());
                if (prey == null || Math.hypot(prey.gx() - q.x, prey.gz() - q.z) > 2.5) prey = new Goal.Column(P.floor(q.x), P.floor(q.z), 2);
                Nav.State s = Tasks.walk(b, out, prey, Tasks.travel(b).dig(false));
                if (s == Nav.State.FAILED) { chased.put(q.id, 999); b.nav.stop(); }
                else { if (s == Nav.State.ARRIVED || qd < 5) { out.lookAt(a, q.x, q.y + 0.9, q.z); out.urgent = true; } fresh = null; return R.RUN; }
            }
        }
        if (spawner == Long.MIN_VALUE || !b.mem.info(P.x(spawner), P.y(spawner), P.z(spawner)).is(Cells.SPAWNER)) {
            spawner = Long.MIN_VALUE;
            double[] bd = {1e9};
            b.scanNear(i -> i.is(Cells.SPAWNER), 300, (p, d) -> { if (d < bd[0] && b.avoid.getOrDefault(p, 0L) <= b.tick) { bd[0] = d; spawner = p; } });
            there = false; taps = 0;
            if (spawner == Long.MIN_VALUE) {
                long l = b.lair("blaze");
                if (l != Long.MIN_VALUE && lairs < 1 && b.tick > b.lairNext && P.dist(l, a.x(), a.y(), a.z()) > 8) { lairs++; b.lairNext = b.tick + 9600; b.push(new Tasks.Survey(b, i -> i.is(Cells.SPAWNER), 2), "they were about here"); b.push(new Tasks.Goto(b, P.x(l), P.y(l), P.z(l), 3).within(150), "where I saw blazes"); return R.RUN; }
                // first whatever can simply be walked to, round the next corner and along the next bridge; a way through the rock only when that is used up
                if (!blind) {
                    if (fresh == null) { seen.add(new double[] {a.x(), a.y(), a.z()}); fresh = new Fresh(b.mem.snapshot(), new ArrayList<>(seen)); b.nav.stop(); }
                    Nav.State s = Tasks.walk(b, out, fresh, eyes());
                    if (s == Nav.State.MOVING) return R.RUN;
                    b.nav.stop(); fresh = null;
                    if (s == Nav.State.ARRIVED) { if (++legs > 90) { seen.clear(); return fail("I found no blaze spawner"); }; return R.RUN; }
                    if (!looked) { looked = true; b.push(new Tasks.Survey(b, i -> i.is(Cells.SPAWNER), 4), "a look round the fortress"); return R.RUN; }
                    looked = false; blind = true;
                }
                blind = false;
                // all of this level walked: a fortress has more than one, and what hangs over my head does not show from down here
                if (ups < 4) {
                    ups++;
                    double[] ud = {1e9}; long[] u = {Long.MIN_VALUE};
                    b.scanNear(Catch::fort, 300, (p, d) -> {
                        int px = P.x(p), py = P.y(p), pz = P.z(p);
                        if (py + 1 < a.y() + 4 || d >= ud[0] || b.avoid.getOrDefault(p, 0L) > b.tick || !b.mem.info(px, py, pz).is(Cells.FULL) || !b.mem.known(px, py + 1, pz) || b.mem.info(px, py + 1, pz).height > 0 || b.mem.info(px, py + 2, pz).height > 0) return;
                        for (double[] q : seen) if (Math.hypot(q[0] - px, q[2] - pz) < 13 && Math.abs(q[1] - py) < 7) return;
                        ud[0] = d; u[0] = p;
                    });
                    // nothing seen up there: building up into the dark under the roof shows nothing either
                    if (u[0] == Long.MIN_VALUE) { ups = 4; return R.RUN; }
                    int ux = P.x(u[0]), uy = P.y(u[0]) + 1, uz = P.z(u[0]);
                    b.avoid.put(u[0], b.tick + 6000);
                    b.log("fortress: this level is used up, on up to " + ux + " " + uy + " " + uz);
                    b.push(new Tasks.Survey(b, i -> i.is(Cells.SPAWNER), 4), "what is up here"); b.push(new Tasks.Goto(b, ux, uy, uz, 3).within(150), "the level above"); return R.RUN;
                }
                if (++legs > 90) { seen.clear(); return fail("I found no blaze spawner"); };
                // the dark brick of a fortress is a good reason to go that way
                double[] fd = {1e9}; long[] f = {Long.MIN_VALUE};
                // corridor by corridor: the nearest floor of it that lies away from every spot I have stood on, so that it goes on and not round and round
                seen.add(new double[] {a.x(), a.y(), a.z()});
                b.scanNear(Catch::fort, 300, (p, d) -> {
                    d += Math.abs(P.y(p) + 1 - a.y()) * 6; // roofs and floors above or below are far to walk
                    if (d >= fd[0] || d < 6 || b.avoid.getOrDefault(p, 0L) > b.tick || b.zoned(p)) return;
                    int px = P.x(p), py = P.y(p), pz = P.z(p);
                    if (!b.mem.info(px, py, pz).is(Cells.FULL) || !b.mem.known(px, py + 1, pz) || !b.mem.known(px, py + 2, pz) || b.mem.info(px, py + 1, pz).height > 0 || b.mem.info(px, py + 2, pz).height > 0) return;
                    for (double[] q : seen) if (Math.hypot(q[0] - px, q[2] - pz) < 13 && Math.abs(q[1] - py) < 7) return;
                    fd[0] = d; f[0] = p;
                });
                if (f[0] != Long.MIN_VALUE) { seen.add(new double[] {P.x(f[0]), P.y(f[0]) + 1, P.z(f[0])}); b.push(new Tasks.Survey(b, i -> i.is(Cells.SPAWNER), 1), "a look round the fortress"); b.push(new Tasks.Goto(b, P.x(f[0]), P.y(f[0]) + 1, P.z(f[0]), 3).within(60), "along the fortress"); return R.RUN; }
                b.push(new Tasks.Explore(b, 120, 2, null, Catch::fort), "looking for a fortress");
                return R.RUN;
            }
            at(spawner); b.nav.stop();
        }
        int x = P.x(spawner), y = P.y(spawner), z = P.z(spawner);
        // close by, blazes are what we came for: do not run from them unless it gets serious
        if (brave == 0) brave = b.tick;
        if (P.dist(spawner, a.x(), a.y(), a.z()) < 40 && b.tick - brave < 2400) b.threats.ignore("blaze", 40, 11);
        if (!there) {
            Nav.State s = Tasks.walk(b, out, new Goal.Reach(x, y, z, 3.9, b.mem), Tasks.travel(b));
            if (s == Nav.State.ARRIVED) { there = true; b.nav.stop(); }
            if (s == Nav.State.FAILED) { b.nav.stop(); tries++; b.avoid.put(spawner, b.tick + 6000); spawner = Long.MIN_VALUE; }
            return R.RUN;
        }
        if (meet != null) { return done("at their spawner"); }
        if (P.dist(spawner, a.x(), a.eyeY(), a.z()) > 5) { there = false; return R.RUN; }
        if (!b.bag.hold(i -> i.id.equals(EMPTY), i -> 0)) return R.RUN;
        if (b.tick > next && b.hands.click(out, x, y, z)) {
            next = b.tick + 14;
            // not a blaze spawner, or not in the mood
            if (++taps > 4 + 2 * n) { taps = 0; b.avoid.put(spawner, b.tick + 72000); spawner = Long.MIN_VALUE; tries++; }
        }
        return R.RUN;
    }
}
