package factorybot.core;

import com.google.gson.*;
import java.util.*;

/**
 * The big rings of Oldworld Gateways: 28 blocks standing upright, with a glass tunnel behind them while they are open.
 * Whoever comes within three blocks of the front of an open one is pulled in and cannot get away. Everything here goes by what I have seen
 * (the ring, the glass) and by where I came out myself: a way through is only known once I, or whoever plays this body, went through it.
 */
public final class Rift {
    /** How far in front of the ring the pull begins, how deep the tunnel is, and how wide both are. */
    static final double PULL = 3;
    static final int DEEP = 9, WIDE = 5;
    /** The ring seen from in front: across, up. The first four are the lamps in the middle of each side. */
    static final int[][] FRAME = frame();
    private static int[][] frame() {
        List<int[]> l = new ArrayList<>(List.of(new int[] {0, -5}, new int[] {0, 5}, new int[] {-5, 0}, new int[] {5, 0}));
        for (int s = -1; s <= 1; s += 2) {
            for (int u : new int[] {-1, 1}) { l.add(new int[] {u, 5 * s}); l.add(new int[] {5 * s, u}); }
            for (int q = -1; q <= 1; q += 2) { l.add(new int[] {2 * q, 4 * s}); l.add(new int[] {3 * q, 4 * s}); l.add(new int[] {4 * q, 3 * s}); l.add(new int[] {4 * q, 2 * s}); }
        }
        return l.toArray(int[][]::new);
    }
    static boolean glass(Cells.Info i) { return i.id.startsWith("oldworld_gateways:") && (i.id.endsWith("rift_glass") || i.id.endsWith("rift_floor")); }
    static boolean lamp(Cells.Info i) { return i.id.equals("minecraft:redstone_lamp") || i.id.equals("minecraft:amethyst_block") || i.id.endsWith("copper_bulb"); }

    public static final class Ring {
        public final String dim; public final int x, y, z;
        /** The tunnel runs along x, else along z. */
        public final boolean alongX;
        /** Which way the tunnel goes from the ring: 1 or -1, 0 when it is shut. People stand on the other side. */
        public int tunnel;
        /** Where one comes out: the ring over there, or as long as I have not seen that one the place where I landed. */
        public long to = Long.MIN_VALUE, land = Long.MIN_VALUE;
        /** Went wrong lately: not before then. */
        long rest;
        Ring(String d, int x, int y, int z, boolean ax) { dim = d; this.x = x; this.y = y; this.z = z; alongX = ax; }
        long at() { return P.pack(x, y, z); }
        /** How deep in the tunnel, below zero in front of the ring. */
        double depth(double px, double pz) { return (alongX ? px - x - 0.5 : pz - z - 0.5) * tunnel; }
        double side(double px, double pz) { return alongX ? pz - z - 0.5 : px - x - 0.5; }
        /** A cell of the ring's own plane, moved so far into the tunnel. */
        int[] cell(int u, int v, int d) { return alongX ? new int[] {x + d * tunnel, y + v, z + u} : new int[] {x + u, y + v, z + d * tunnel}; }
        /** Is somebody with his feet here being pulled? */
        boolean pulls(double px, double py, double pz) { double d = depth(px, pz); return tunnel != 0 && d >= -PULL - 0.5 && d <= DEEP + 1 && Math.abs(side(px, pz)) <= WIDE && py >= y - 6.5 && py <= y + WIDE; }
    }
    private final Brain b;
    public final List<Ring> rings = new ArrayList<>();
    private double px, py, pz; private long stood = -99; private boolean wasDead;
    /** Just came out here: the ring I went into, and until when I look for the one I came out of. */
    private Ring from; private long seek;
    long crossed = -99999;
    Rift(Brain b) { this.b = b; }

    Ring ring(long at, String dim) { for (Ring r : rings) if (r.at() == at && r.dim.equals(dim)) return r; return null; }
    /** The world changed: where I was says nothing any more. */
    void anew() { stood = -99; from = null; loose = Map.of(); }

    void tick() {
        Avatar a = b.me; double x = a.x(), y = a.y(), z = a.z();
        if (a.dead()) wasDead = true;
        else {
            if (stood == b.tick - 1 && !wasDead && Math.hypot(x - px, z - pz) > 8) jumped();
            wasDead = false;
        }
        px = x; py = y; pz = z; stood = b.tick;
        if (b.tick % 10 == 0) { look(); bind(); }
    }
    /** From one tick to the next I am somewhere else. When there was a ring in front of me, that was it. */
    private void jumped() {
        b.nav.stop(); b.crumbs.clear();
        Ring in = null; double bd = 14;
        for (Ring r : rings) if (r.dim.equals(b.me.dimension())) { double d = P.dist(r.at(), px, py, pz); if (d < bd) { bd = d; in = r; } }
        String here = P.floor(b.me.x()) + " " + P.floor(b.me.y()) + " " + P.floor(b.me.z());
        if (in == null) { b.log("carried off to " + here); return; }
        crossed = b.tick;
        long land = P.pack(P.floor(b.me.x()), P.floor(b.me.y()), P.floor(b.me.z()));
        if (in.to != Long.MIN_VALUE && P.dist(in.to, b.me.x(), b.me.y(), b.me.z()) > 14) in.to = Long.MIN_VALUE; // it leads somewhere else now
        in.land = land; in.rest = 0;
        from = in; seek = b.tick + 2400;
        b.event("note", (b.hasTask("gateway") ? "through the gateway, now at " : "pulled into the gateway, now at ") + here + ": on from here");
        if (in.to == Long.MIN_VALUE && b.run == Brain.Run.RUNNING && !b.hasTask("look_back")) b.push(new Back(b, land).within(12), "to know the ring I came out of");
        bind(); b.save();
    }
    /** The ring next to where I came out belongs to the one I went into. */
    private void bind() {
        if (from == null) return;
        if (b.tick > seek) { from = null; return; }
        for (Ring r : rings) if (r != from && r.dim.equals(from.dim) && P.dist(r.at(), P.x(from.land), P.y(from.land), P.z(from.land)) < 9) {
            from.to = r.at(); if (r.to == Long.MIN_VALUE) r.to = from.at();
            b.log("the gateways at " + P.str(from.at()) + " and " + P.str(r.at()) + " belong together"); from = null; b.save(); return;
        }
    }
    /** What stands round me that looks like such a ring, and whether the known ones are still there and open. */
    private void look() {
        String dim = b.me.dimension();
        rings.removeIf(r -> r.dim.equals(dim) && P.dist(r.at(), b.me.x(), b.me.y(), b.me.z()) < 40 && gone(r));
        List<Long> lamps = new ArrayList<>();
        b.scanNear(Rift::lamp, 48, (p, d) -> { if (lamps.size() < 400) lamps.add(p); });
        for (long p : lamps) for (int k = 0; k < 4; k++) for (int ax = 0; ax < 2; ax++) {
            Ring r = new Ring(dim, P.x(p) - (ax == 1 ? 0 : FRAME[k][0]), P.y(p) - FRAME[k][1], P.z(p) - (ax == 1 ? FRAME[k][0] : 0), ax == 1);
            if (ring(r.at(), dim) == null && fits(r) && rings.size() < 60) { rings.add(r); open(r); if (r.tunnel != 0) afresh(); b.log("a gateway at " + P.str(r.at()) + ", seen from " + P.floor(b.me.x()) + " " + P.floor(b.me.y()) + " " + P.floor(b.me.z()) + (r.tunnel == 0 ? ", shut" : ", open")); }
        }
        for (Ring r : rings) if (r.dim.equals(dim) && P.dist(r.at(), b.me.x(), b.me.y(), b.me.z()) < 48) open(r);
        // seen from the side or through a gap it is only glass yet: no ring, but the pull is there all the same
        Map<Long, int[]> now = new HashMap<>();
        b.scanNear(Rift::glass, 48, (p, d) -> {
            int x = P.x(p), y = P.y(p), z = P.z(p);
            for (Ring r : rings) if (r.dim.equals(dim) && Math.abs(r.x - x) <= DEEP + 1 && Math.abs(r.y - y) <= WIDE + 1 && Math.abs(r.z - z) <= DEEP + 1) return;
            int[] h = now.computeIfAbsent(P.pack(x, 0, z), k -> new int[] {y, y}); h[0] = Math.min(h[0], y); h[1] = Math.max(h[1], y);
        });
        boolean more = loose.isEmpty() && !now.isEmpty(); loose = now;
        if (more) { b.log("rift glass there, and no ring to be seen: I keep away from it"); afresh(); }
    }
    /** Columns with glass of a tunnel whose ring I do not know, lowest and highest. */
    private Map<Long, int[]> loose = Map.of();
    /** The way I am on was thought out before I knew. */
    private void afresh() { if (!b.hasTask("gateway")) b.nav.stop(); }
    private boolean fits(Ring r) {
        int lit = 0, solid = 0;
        for (int k = 0; k < FRAME.length; k++) {
            int[] c = r.cell(FRAME[k][0], FRAME[k][1], 0);
            if (!b.mem.known(c[0], c[1], c[2])) continue;
            Cells.Info i = b.mem.info(c[0], c[1], c[2]);
            if (k < 4 ? !lamp(i) : i.is(Cells.AIR | Cells.WATER)) return false;
            if (k < 4) lit++; solid++;
        }
        if (lit < 2 || solid < 12) return false;
        int free = 0;
        for (int u = -3; u <= 3; u++) for (int v = -3; v <= 3; v++) { int[] c = r.cell(u, v, 0); if (!b.mem.known(c[0], c[1], c[2])) continue; if (b.mem.info(c[0], c[1], c[2]).height > 0) return false; free++; }
        return free >= 8;
    }
    private boolean gone(Ring r) {
        // a few blocks missing is somebody at work on it: shut for now, and it stays the same ring with the same way
        int n = 0;
        for (int k = 0; k < FRAME.length; k++) { int[] c = r.cell(FRAME[k][0], FRAME[k][1], 0); if (b.mem.known(c[0], c[1], c[2]) && b.mem.info(c[0], c[1], c[2]).is(Cells.AIR)) n++; }
        return n >= 14;
    }
    /** Glass behind it, on which side? What I have not seen changes nothing. */
    private void open(Ring r) {
        int was = r.tunnel, now = 0, seen = 0, most = 0;
        for (int t = -1; t <= 1; t += 2) {
            r.tunnel = t; int g = 0, k = 0;
            for (int d = 1; d <= 2; d++) for (int u = -5; u <= 5; u++) for (int v = -5; v <= 4; v++) {
                double q = Math.hypot(u, v); if (q < 3.6 || q > 5.1) continue;
                int[] c = r.cell(u, v, d); if (!b.mem.known(c[0], c[1], c[2])) continue;
                Cells.Info i = b.mem.info(c[0], c[1], c[2]); if (glass(i)) g++; else if (i.is(Cells.AIR)) k++;
            }
            if (g > most) { most = g; now = t; }
            if (t == was) seen = k + g;
        }
        // where the glass was there is air now, or there never was any
        if (most < 5) now = was != 0 && seen < 12 ? was : 0;
        r.tunnel = now;
        if (now != was) { if (rings.contains(r) && now != 0) afresh(); b.log("the gateway at " + P.str(r.at()) + " is " + (now == 0 ? "shut" : "open")); }
    }

    /** Ground nobody should walk over by chance: in front of an open ring, and the tunnel. */
    void keepOff(Map<Long, Double> to) {
        Avatar a = b.me;
        for (Ring r : rings) if (r.tunnel != 0 && r.dim.equals(a.dimension()) && P.dist(r.at(), a.x(), a.y(), a.z()) < 100)
            {
            // a run with jumps cuts corners by a block or two: a wide berth, unless I am on my way in
            int more = b.hasTask("gateway") ? 0 : 2;
            for (int d = -(int) PULL - more; d <= DEEP + 1; d++) for (int u = -WIDE - more; u <= WIDE + more; u++) for (int v = -6; v <= WIDE; v++) { int[] c = r.cell(u, v, d); to.put(P.pack(c[0], c[1], c[2]), d < -PULL || Math.abs(u) > WIDE ? 60.0 : 500.0); }
        }
        for (var e : loose.entrySet()) for (int i = -4; i <= 4; i++) for (int k = -4; k <= 4; k++) for (int y = e.getValue()[0] - 1; y <= e.getValue()[1] + 1; y++) to.put(P.pack(P.x(e.getKey()) + i, y, P.z(e.getKey()) + k), 500.0);
    }

    // ------------------------------------------------------------------ as a way

    private static double far(double x, double y, double z, double[] g) { return Math.hypot(x - g[0], z - g[2]) + (Double.isNaN(g[1]) ? 0 : Math.abs(y - g[1]) * 0.5); }
    /** The ring that makes the way there much shorter, or null. */
    Ring shortcut(Goal g) {
        if (rings.isEmpty() || b.hasTask("gateway") || b.me.riding() || b.me.menu() != null || b.threats.near()) return null;
        double[] t = g.mid(); if (t == null) return null;
        Avatar a = b.me; double all = far(a.x(), a.y(), a.z(), t); if (all < 48) return null;
        Ring best = null; double bd = all * 0.6;
        for (Ring r : rings) {
            if (r.tunnel == 0 || b.tick < r.rest || !r.dim.equals(a.dimension()) || r.to == Long.MIN_VALUE && r.land == Long.MIN_VALUE) continue;
            long q = r.to != Long.MIN_VALUE ? r.to : r.land;
            double d = far(a.x(), a.y(), a.z(), new double[] {r.x, r.y - 4, r.z}) + 25 + far(P.x(q), P.y(q) - (r.to != Long.MIN_VALUE ? 4 : 0), P.z(q), t);
            if (d < bd) { bd = d; best = r; }
        }
        return best;
    }
    /** Up to the ring, look whether it is open, a run up and a jump, and let it take me. */
    static final class Through extends Task {
        private final Ring r; private int phase, tries; private long since;
        Through(Brain b, Ring r) { super(b, "gateway"); this.r = r; note = "through the gateway at " + P.str(r.at()); at(r.at()); }
        /** Right in front of the middle, just out of reach of the pull: as high as the opening, or one below, never lower. */
        private Goal.Any before() {
            List<Goal> l = new ArrayList<>();
            for (int d = 4; d <= 5; d++) for (int v = -5; v <= -2; v++) { int[] c = r.cell(0, v, -d); l.add(new Goal.At(c[0], c[1], c[2])); }
            return new Goal.Any(l);
        }
        private R off(String w) { r.rest = b.tick + 6000; b.nav.stop(); return fail(w); }
        public R tick(Out out) {
            if (b.rift.crossed >= startTick) {
                if (since == 0 || phase != 9) { phase = 9; since = b.tick; }
                return b.tick - since > 60 || b.me.onGround() && b.tick - since > 8 ? done("through") : R.RUN;
            }
            if (r.tunnel == 0) return off("it is shut: on foot then");
            if (!b.rift.rings.contains(r)) return off("the ring is gone");
            int[] mid = r.cell(0, -3, 6);
            if (phase == 0) {
                Nav.State s = Tasks.walk(b, out, before(), Tasks.travel(b));
                if (s == Nav.State.MOVING) return R.RUN;
                b.nav.stop();
                if (s == Nav.State.FAILED) return ++tries > 2 ? off("I cannot get in front of it") : R.RUN;
                phase = 1; since = b.tick;
            }
            out.lookAt(b.me, mid[0] + 0.5, mid[1] + 0.5, mid[2] + 0.5);
            if (phase == 1) {
                // stand still and look at it: open() sees for itself when the glass is no longer there
                if (b.tick - since < 25) return R.RUN;
                double d = r.depth(b.me.x(), b.me.z());
                if (d > -PULL - 0.3 || d < -7 || Math.abs(r.side(b.me.x(), b.me.z())) > 0.9) { phase = 0; return ++tries > 3 ? off("I do not get to stand right") : R.RUN; }
                if (Math.abs(Head.wrap(out.yaw - b.me.yaw())) > 8) return R.RUN;
                phase = 2; since = b.tick;
            }
            if (b.tick - since > 200) return off("it does not take me");
            int[] c = r.cell(0, 0, 0);
            double s = r.side(b.me.x(), b.me.z());
            // straight in; whoever hangs at the edge of the frame gets free by jumping towards the middle
            double fx = r.alongX ? r.tunnel : -Math.signum(s) * (Math.abs(s) > 0.4 ? 1 : 0), fz = r.alongX ? -Math.signum(s) * (Math.abs(s) > 0.4 ? 1 : 0) : r.tunnel;
            out.move(b.me, fx, fz);
            out.sprint = out.fwd; out.jump = r.depth(b.me.x(), b.me.z()) > -PULL - 1;
            out.urgent = true;
            if (c[1] - b.me.y() > 7) return off("I fell down before it");
            return R.RUN;
        }
    }
    /** Turn round once after coming out: the ring behind me is the way back. */
    static final class Back extends Task {
        private final long at; private long down;
        Back(Brain b, long at) { super(b, "look_back"); this.at = at; note = "which ring was that"; }
        public R tick(Out out) {
            if (!b.me.onGround() && b.tick - startTick < 80) return R.RUN;
            if (down == 0) down = b.tick;
            if (b.rift.from == null || b.tick - down > 80) return done(b.rift.from == null ? "I know it now" : "nothing to see");
            long t = b.tick - down;
            // up and down it once, it is eleven blocks high
            out.lookAt(b.me, P.x(at) + 0.5, P.y(at) + (t % 40 < 14 ? 3 : t % 40 < 27 ? 6 : -0.5), P.z(at) + 0.5);
            return R.RUN;
        }
    }

    // ------------------------------------------------------------------ kept

    JsonArray json() {
        JsonArray l = new JsonArray();
        for (Ring r : rings) { JsonObject o = new JsonObject(); o.addProperty("dimension", r.dim); o.addProperty("at", r.at()); o.addProperty("along_x", r.alongX); o.addProperty("tunnel", r.tunnel); if (r.to != Long.MIN_VALUE) o.addProperty("to", r.to); if (r.land != Long.MIN_VALUE) o.addProperty("land", r.land); l.add(o); }
        return l;
    }
    void read(JsonArray l) {
        rings.clear();
        for (JsonElement e : l) { JsonObject o = e.getAsJsonObject(); long p = o.get("at").getAsLong(); Ring r = new Ring(o.get("dimension").getAsString(), P.x(p), P.y(p), P.z(p), o.get("along_x").getAsBoolean()); r.tunnel = o.get("tunnel").getAsInt(); if (o.has("to")) r.to = o.get("to").getAsLong(); if (o.has("land")) r.land = o.get("land").getAsLong(); rings.add(r); }
    }
}
