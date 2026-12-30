package factorybot.core;

import java.util.*;

/**
 * No animals anywhere near: high mountains, ice, desert. Circling round home does not make any come. A player picks a direction, down hill if
 * there is one, and walks until the land is another one. With nothing but chests at home, home moves along.
 */
final class Trek extends Task {
    static final int LEG = 70, FAR = 1100;
    private final double x0, z0; private double course = Double.NaN, best; private int legs, stuck, nights; private long looked; private boolean turned;
    Trek(Brain b) { super(b, "trek"); x0 = b.me.x(); z0 = b.me.z(); note = "on to other country, no animals live here"; }
    public void childDone(Task c, boolean good) { if (c.name.equals("goto")) { double d = gone(); if (d < best + 18) stuck++; else { stuck = 0; best = d; } } }
    private double gone() { return Math.hypot(b.me.x() - x0, b.me.z() - z0); }
    static boolean game(Brain b) {
        int n = 0;
        for (Sighting s : b.vision.sightings.values()) if (s.animal && !s.tame && !s.named && !b.kept(s) && b.tick - s.seenTick < 400 && Tasks.Hunt.GAME.contains(Names.path(s.type)) && s.dist(b.me.x(), b.me.y(), b.me.z()) < 110 && !b.foreign(P.floor(s.x), P.floor(s.z))) n++;
        return n >= 2;
    }
    /** Nothing that grazes within an ordinary day's hunt of here. */
    static boolean none(Brain b) { for (long h : b.herds.keySet()) if (Math.hypot(P.x(h) - b.me.x(), P.z(h) - b.me.z()) < 220) return false; return true; }
    private static Double herd(Brain b) {
        Double r = null; double bd = 1500;
        for (long h : b.herds.keySet()) { double d = Math.hypot(P.x(h) - b.me.x(), P.z(h) - b.me.z()); if (d < bd) { bd = d; r = Math.toDegrees(Math.atan2(-(P.x(h) - b.me.x()), P.z(h) - b.me.z())); } }
        return r;
    }
    /** The way that leaves what I know soonest, and down hill rather than up. */
    static double way(Brain b, Double not) {
        double bc = b.heading, bv = 1e9;
        for (int k = 0; k < 16; k++) {
            double c = k * 22.5, r = Math.toRadians(c), sum = 0; int n = 0, edge = 420;
            if (not != null && Math.abs(Head.wrap(c - not)) < 60) continue;
            Deque<Integer> last = new ArrayDeque<>();
            for (int d = 24; d <= 420; d += 12) { int h = b.chart.height(P.floor(b.me.x() - Math.sin(r) * d), P.floor(b.me.z() + Math.cos(r) * d)); if (h == Integer.MIN_VALUE) { edge = d; break; } last.add(h); if (last.size() > 6) last.poll(); }
            for (int h : last) { sum += h; n++; }
            double v = (n == 0 ? b.me.y() : sum / n) + edge * 0.12 + Math.abs(Head.wrap(c - b.heading)) * 0.02;
            if (v < bv) { bv = v; bc = c; }
        }
        return bc;
    }
    public R tick(Out out) {
        if (!b.me.dimension().equals("minecraft:overworld")) return fail("not here");
        if (game(b)) return arrive("animals at last, " + (int) gone() + " blocks from where I began");
        if (gone() > FAR) return arrive("far enough, this is other country");
        if (Tasks.Surface.deep(b)) { if (nights++ > 4) return fail("I do not get up into the open"); b.push(new Tasks.Surface(b), "up first"); return R.RUN; }
        long t = b.me.dayTime();
        if (t > 11800 && t < 23000) { if (nights++ > 4) return fail("too many nights on the way"); b.grant(14000); b.push(new Tasks.Shelter(b).early(), "the night first"); return R.RUN; }
        if (Double.isNaN(course)) { Double h = herd(b); course = h != null ? h : way(b, null); b.event("note", "no animals live round here: straight on to other country, heading " + (int) course); }
        if (stuck >= 3) { if (turned && stuck > 6) return fail("I do not get away from here"); turned = true; stuck = 0; course = way(b, course); }
        if (++legs > 34) return arrive("walked a long way");
        // a look round from each stop: what grazes behind me counts as well
        if (b.tick > looked + 200 && legs % 2 == 0) { looked = b.tick; b.push(new Tasks.Survey(b, i -> false, 1), "what lives here"); return R.RUN; }
        double r = Math.toRadians(course);
        note = "on to other country, " + (int) gone() + " blocks so far";
        b.grant(1400);
        b.push(new Tasks.Goto(b, P.floor(b.me.x() - Math.sin(r) * LEG), null, P.floor(b.me.z() + Math.cos(r) * LEG), 12).within(55), "on");
        return R.RUN;
    }
    private R arrive(String why) {
        // nothing built yet: the few things in the old chests are not worth walking back for every evening
        if (gone() > 220 && b.plan.on && b.home != null && b.stations.built.isEmpty() && !b.plan.finished.contains("armor")) {
            b.setHome(); b.mine = null; b.plan.finished.remove("home"); b.plan.finished.remove("bed"); b.plan.finished.remove("farm1");
            b.event("note", "moving house: " + why);
        }
        return done(why);
    }
}
