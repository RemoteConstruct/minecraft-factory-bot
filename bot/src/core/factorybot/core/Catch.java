package factorybot.core;

import java.util.*;

/**
 * Fill empty blaze burners. Create lets a player tap a blaze spawner with one, which is quicker and safer than
 * chasing a blaze; a blaze that comes within reach on the way is taken as well.
 */
public final class Catch extends Task {
    private static final String EMPTY = "create:empty_blaze_burner", FULL = "create:blaze_burner";
    private final int n, had;
    private int tries, legs, taps, lairs;
    private long spawner = Long.MIN_VALUE, next, brave;
    private boolean there;
    private final List<double[]> seen = new ArrayList<>();
    public Catch(Brain b, int n) { super(b, "catch_blaze"); this.n = n; had = b.bag.count(FULL); note = n + " blaze burners"; }
    public void childDone(Task c, boolean good) { if (!good && spawner != Long.MIN_VALUE) tries++; }
    public void pause() { there = false; }
    private static boolean fort(Cells.Info i) { return i.is(Cells.SPAWNER) || i.id.startsWith("minecraft:nether_brick") || i.id.equals("minecraft:nether_bricks"); }
    public R tick(Out out) {
        int got = b.bag.count(FULL) - had;
        note = got + "/" + n + " blaze burners";
        if (got >= n) return done("caught " + got + " blazes");
        if (!b.me.dimension().equals("minecraft:the_nether")) return fail("there are no blazes here");
        if (b.bag.count(EMPTY) == 0) return got > 0 ? done("caught " + got + " blazes") : fail("I have no empty blaze burner");
        if (tries > 6) return fail("I cannot get to a blaze spawner");
        Avatar a = b.me;
        // one floating right in front of us
        for (Sighting s : b.vision.sightings.values()) {
            if (s.item || !Names.path(s.type).equals("blaze") || s.dist(a.x(), a.eyeY(), a.z()) > 3.4 || b.tick - s.seenTick > 10) continue;
            if (!b.bag.hold(i -> i.id.equals(EMPTY), i -> 0)) return R.RUN;
            out.lookAt(a, s.x, s.y + 0.9, s.z); out.urgent = true;
            Avatar.Cross c = a.cross();
            if (c != null && !c.block() && c.entity() == s.id && b.tick > next) { out.useTap = true; next = b.tick + 8; }
            return R.RUN;
        }
        if (spawner == Long.MIN_VALUE || !b.mem.info(P.x(spawner), P.y(spawner), P.z(spawner)).is(Cells.SPAWNER)) {
            spawner = Long.MIN_VALUE;
            double[] bd = {1e9};
            b.scanNear(i -> i.is(Cells.SPAWNER), 300, (p, d) -> { if (d < bd[0] && b.avoid.getOrDefault(p, 0L) <= b.tick) { bd[0] = d; spawner = p; } });
            there = false; taps = 0;
            if (spawner == Long.MIN_VALUE) {
                long l = b.lair("blaze");
                if (l != Long.MIN_VALUE && lairs < 3 && P.dist(l, a.x(), a.y(), a.z()) > 8) { lairs++; b.push(new Tasks.Survey(b, i -> i.is(Cells.SPAWNER), 2), "they were about here"); b.push(new Tasks.Goto(b, P.x(l), P.y(l), P.z(l), 3).within(150), "where I saw blazes"); return R.RUN; }
                if (++legs > 45) return fail("I found no blaze spawner");
                // the dark brick of a fortress is a good reason to go that way
                double[] fd = {1e9}; long[] f = {Long.MIN_VALUE};
                // corridor by corridor: the nearest floor of it that lies away from every spot I have stood on, so that it goes on and not round and round
                seen.add(new double[] {a.x(), a.y(), a.z()});
                b.scanNear(Catch::fort, 300, (p, d) -> {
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
