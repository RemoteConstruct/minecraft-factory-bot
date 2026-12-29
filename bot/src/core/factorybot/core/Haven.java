package factorybot.core;

import java.util.*;

/**
 * A small room round the Nether side of the portal: the back of it walled up, two by two in front of it with a roof, a door at the end.
 * Whoever waits outside does not get at me while the world loads, I get well in there before I go out, and nobody follows me home through it.
 */
public final class Haven extends Task {
    private static final String BRICK = "minecraft:cobblestone";
    static final int NEED = 44;
    /** Lowest left portal block, along which axis it runs, and to which side of it the room lies. */
    private int x, y, z, wide, high, ax, az, side;
    private boolean laid, under;
    Haven under() { under = true; return this; } private int shuts, steps; private long shutAt;
    private int fails, looks, rounds; private String err = "";
    private final Map<Long, Integer> tried = new HashMap<>();
    public Haven(Brain b) { super(b, "haven"); note = "a safe room round the portal"; }
    public void childDone(Task c, boolean good) { if (!good) { fails++; err = c.note; } }

    static String key() { return "haven minecraft:the_nether"; }
    /** The spot in the room to stand on, when there is one, and only while it belongs to the portal I use. */
    static long spot(Brain b) { long p = b.portals.getOrDefault(key(), Long.MIN_VALUE); Long g = b.portals.get("minecraft:the_nether"); return p == Long.MIN_VALUE || g == null || P.dist(p, P.x(g), P.y(g), P.z(g)) > 8 ? Long.MIN_VALUE : p; }
    /** In there, or still in the portal that opens into it: no hole in the ground is any better. */
    static boolean in(Brain b) { if (!b.me.dimension().equals("minecraft:the_nether")) return false; long p = spot(b); return p != Long.MIN_VALUE && Math.hypot(P.x(p) + 0.5 - b.me.x(), P.z(p) + 0.5 - b.me.z()) < 2.6 && Math.abs(P.y(p) - b.me.y()) < 2; }
    /** In there with the door closed. */
    static boolean shut(Brain b) {
        if (!in(b)) return false;
        long p = spot(b); boolean door = false;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) { Cells.Info i = b.mem.info(P.x(p) + dx, P.y(p), P.z(p) + dz); if (i.is(Cells.DOOR)) { door = true; if ("true".equals(i.prop("open"))) return false; } }
        return door;
    }
    /** Well again behind the first stones, and they are still about: the room is what helps against them, unless one stands right here. */
    static boolean anyway(Brain b) { return b.me.dimension().equals("minecraft:the_nether") && spot(b) == Long.MIN_VALUE && b.tick > b.havenAt && b.bag.count(BRICK) >= NEED - 12 && hasDoor(b) && b.threats.nearest() > 4 && b.me.health() > 13; }
    static boolean wanted(Brain b) {
        return b.me.dimension().equals("minecraft:the_nether") && spot(b) == Long.MIN_VALUE && b.tick > b.havenAt && b.bag.count(BRICK) >= NEED && !b.threats.busy() && b.threats.nearest() > 12 && b.me.health() > 11 && !b.foreign(P.floor(b.me.x()), P.floor(b.me.z()));
    }
    private boolean portal(int a, int c, int d) { return b.mem.info(a, c, d).id.endsWith("nether_portal"); }
    /** u along the portal from its lowest left block, v up, w away from it to the side of the room. */
    private int[] at(int u, int v, int w) { return new int[] {x + ax * u + az * side * w, y + v, z + az * u + ax * side * w}; }
    private boolean find() {
        Long g = b.portals.get("minecraft:the_nether"); if (g == null) return false;
        long best = Long.MIN_VALUE; double bd = 9;
        for (int a = -6; a <= 6; a++) for (int c = -4; c <= 4; c++) for (int d = -6; d <= 6; d++) if (portal(P.x(g) + a, P.y(g) + c, P.z(g) + d)) { double q = Math.sqrt(a * a + c * c + d * d); if (q < bd) { bd = q; best = P.pack(P.x(g) + a, P.y(g) + c, P.z(g) + d); } }
        if (best == Long.MIN_VALUE) return false;
        x = P.x(best); y = P.y(best); z = P.z(best);
        while (portal(x, y - 1, z)) y--;
        boolean alongX = portal(x + 1, y, z) || portal(x - 1, y, z); ax = alongX ? 1 : 0; az = alongX ? 0 : 1;
        while (portal(x - ax, y, z - az)) { x -= ax; z -= az; }
        wide = 1; while (wide < 8 && portal(x + ax * wide, y, z + az * wide)) wide++;
        high = 1; while (high < 8 && portal(x, y + high, z)) high++;
        // the side that takes less work, and never one with lava in it
        double[] cost = new double[2];
        for (int s = 0; s < 2; s++) { side = s == 0 ? 1 : -1; for (int u = -1; u <= wide; u++) for (int v = -1; v <= high; v++) for (int w = 1; w <= 4; w++) { int[] c = at(u, v, w); Cells.Info i = b.mem.info(c[0], c[1], c[2]); if (i.is(Cells.LAVA)) cost[s] += 100; else if (!b.mem.known(c[0], c[1], c[2])) cost[s] += 0.5; else if (v >= 0 && v < high && u >= 0 && u < wide && i.height > 0) cost[s] += i.breakable() ? 2 : 100; else if (v == -1 && i.height <= 0) cost[s] += 1.5; } int[] f = at(0, -1, 4); if (b.mem.known(f[0], f[1], f[2]) && !firm(f)) cost[s] += 6; }
        side = cost[0] <= cost[1] ? 1 : -1;
        return high <= 4 && wide <= 4 && Math.min(cost[0], cost[1]) < 100;
    }
    private boolean firm(int[] c) { Cells.Info i = b.mem.info(c[0], c[1], c[2]); return b.mem.known(c[0], c[1], c[2]) && i.is(Cells.FULL) && !i.is(Cells.GRAVITY); }
    /** What has to stand, in the order in which it can be put there. */
    private List<int[]> walls() {
        List<int[]> l = new ArrayList<>();
        // the back of the portal first, from outside
        for (int v = -1; v < high; v++) for (int u = 0; u < wide; u++) l.add(at(u, v, -1));
        for (int w = 1; w <= 3; w++) for (int u = 0; u < wide; u++) l.add(at(u, -1, w));
        l.addAll(steps());
        for (int v = 0; v < high; v++) for (int w = 1; w <= 2; w++) { l.add(at(-1, v, w)); l.add(at(wide, v, w)); }
        for (int w = 1; w <= 2; w++) for (int u = 0; u < wide; u++) l.add(at(u, high, w));
        for (int v = 0; v < high; v++) for (int u = 0; u < wide; u++) if (u != 0 || v > 1) l.add(at(u, v, 3));
        return l;
    }
    /** What it takes to walk up to the door from outside: a doorstep, and stairs down from it where the ground lies lower. The old way in may be behind the new wall. */
    private List<int[]> steps() {
        List<int[]> l = new ArrayList<>();
        for (int k = 0; k < Math.max(1, stairs); k++) { if (k > 0) l.add(at(0, -1 - k, 3 + k)); l.add(at(0, -1 - k, 4 + k)); }
        return l;
    }
    /** From the doorstep I see how far down the ground lies. Once: later my own steps would count as ground. */
    private boolean measured(Out out) {
        if (stairs >= 0) return true;
        int[] o = at(0, 0, 3), f = at(0, -2, 6);
        if (looked == 0) { if (gos++ > 200) stairs = 1; if (!go(o, out)) return false; looked = b.tick; }
        out.lookAt(b.me, f[0] + 0.5, f[1], f[2] + 0.5);
        if (b.tick - looked < 24) return false;
        stairs = 1;
        for (int k = 0; k <= 4; k++) { int[] c = at(0, -1 - k, 4 + k); if (b.mem.info(c[0], c[1], c[2]).is(Cells.LAVA)) break; if (firm(c) && !b.mem.info(c[0], c[1], c[2]).id.equals(BRICK)) { stairs = k; break; } }
        if (stairs > b.bag.count(BRICK) / 2) stairs = 1;
        b.log("haven: " + stairs + " steps up to the door");
        return true;
    }
    private boolean measuredOnce; private long looked; private int gos;
    private int stairs = -1;
    private static String door(Brain b) { for (int k = 0; k < 36; k++) { ItemView i = b.me.bag().get(k); if (!i.empty() && i.id.endsWith("_door") && !i.id.contains("iron") && !i.id.contains("trap")) return i.id; } return ""; }
    static boolean hasDoor(Brain b) { return !door(b).isEmpty(); }
    /** Half a room is worse than none: what stands of it may be dug through again. */
    private R stop(String why) { b.walling.clear(); b.havenAt = b.tick + 6000; b.nav.stop(); return fail(why); }
    private boolean go(int[] c, Out out) {
        double dx = c[0] + 0.5 - b.me.x(), dz = c[2] + 0.5 - b.me.z();
        if (Math.hypot(dx, dz) < 0.36 && Math.abs(b.me.y() - c[1]) < 0.6) { b.nav.stop(); return true; }
        if (Math.hypot(dx, dz) < 0.9 && b.me.onGround() && b.me.footY() == c[1]) { b.nav.stop(); out.move(b.me, dx, dz); out.sneak = true; return false; }
        Nav.State s = Tasks.walk(b, out, new Goal.At(c[0], c[1], c[2]), new Nav.Style().place(true));
        if (s == Nav.State.FAILED) { b.nav.stop(); fails++; err = "no way to " + P.str(P.pack(c[0], c[1], c[2])) + ": " + b.nav.why; }
        return false;
    }
    public R tick(Out out) {
        if (!b.me.dimension().equals("minecraft:the_nether")) return fail("that was in the Nether");
        if (!laid) { if (!find()) { if (++looks > 60) return stop("no place for a room at this portal"); b.lookAround(out); return R.RUN; } laid = true; b.nav.stop(); }
        if (fails > 14) return stop("the safe room does not get on: " + err);
        if (b.threats.busy() && b.threats.nearest() < 8 && !under) return stop("not while they are here");
        at(P.pack(x, y, z));
        // four seconds in there and I am gone again: out of it before anything else
        if (b.mem.info(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z())).is(Cells.PORTAL)) {
            int[] o = at(0, 0, 1); double dx = o[0] + 0.5 + ax * 0 - b.me.x(), dz = o[2] + 0.5 - b.me.z();
            if (++steps > 200) return stop("I do not get out of the portal");
            if (b.mem.info(o[0], o[1], o[2]).height > 0 || b.mem.info(o[0], o[1] + 1, o[2]).height > 0) { side = -side; if (steps % 40 != 0) { for (int v = 1; v >= 0; v--) if (clear(at(0, v, 1))) return R.RUN; } }
            b.nav.stop(); out.move(b.me, dx, dz); return R.RUN;
        }
        // out of the way with what fills the room, never a chest or a machine
        for (int v = high - 1; v >= 0; v--) for (int w = 1; w <= 2; w++) for (int u = 0; u < wide; u++) { int[] c = at(u, v, w); if (clear(c)) return R.RUN; }
        for (int v = 1; v >= 0; v--) if (clear(at(0, v, 4))) return R.RUN;
        for (int v = 1; v >= 0; v--) { int[] c = at(0, v, 3); if (!b.mem.info(c[0], c[1], c[2]).is(Cells.DOOR) && clear(c)) return R.RUN; }
        // what stands stays: nobody digs through his own new wall to get round the corner
        b.walling.clear(); for (int[] c : walls()) if (b.mem.info(c[0], c[1], c[2]).id.equals(BRICK)) b.walling.add(P.pack(c[0], c[1], c[2]));
        int open = 0; int[] next = null;
        for (int[] c : walls()) if (!firm(c)) {
            if (tried.getOrDefault(P.pack(c[0], c[1], c[2]), 0) > 3) continue;
            open++;
            if (next == null && held(c)) next = c;
        }
        if (next != null) {
            note = "a safe room round the portal, " + open + " to go";
            // half a block or stairs stand there: no wall, and nothing can be put into them
            Cells.Info full = b.mem.info(next[0], next[1], next[2]);
            if (full.height > 0 && !full.is(Cells.AIR | Cells.REPLACEABLE | Cells.PORTAL) && clear(next)) return R.RUN;
            if (b.bag.count(BRICK) == 0) return stop("no more stone for the safe room");
            tried.merge(P.pack(next[0], next[1], next[2]), 1, Integer::sum);
            if (tried.get(P.pack(next[0], next[1], next[2])) > 1) { StringBuilder q = new StringBuilder(); for (int[] f : Avatar.FACE) { Cells.Info i = b.mem.info(next[0] + f[0], next[1] + f[1], next[2] + f[2]); q.append(' ').append(Names.path(i.id)).append(b.mem.known(next[0] + f[0], next[1] + f[1], next[2] + f[2]) ? "" : "?"); } b.log("haven: once more " + P.str(P.pack(next[0], next[1], next[2])) + ", round it" + q + ", " + err); }
            b.push(new Tasks.Place(b, BRICK, next[0], next[1], next[2], false).within(15), "a wall round the portal"); return R.RUN;
        }
        if (!b.mem.info(at(0, 0, 3)[0], y, at(0, 0, 3)[2]).is(Cells.DOOR) && firm(at(0, -1, 3)) && !measured(out)) return R.RUN;
        if (stairs > 1 && !measuredOnce) { measuredOnce = true; return R.RUN; }
        if (open > 0 && rounds++ < 3) { tried.clear(); return R.RUN; }
        if (open > 0 && rounds == 4) for (int[] c : walls()) if (!firm(c)) b.log("haven: nothing holds " + P.str(P.pack(c[0], c[1], c[2])));
        int[] d = at(0, 0, 3), in = at(0, 0, 2);
        if (!b.mem.info(d[0], d[1], d[2]).is(Cells.DOOR)) {
            String q = door(b);
            if (q.isEmpty()) return stop("no door for the safe room");
            if (!go(in, out)) return R.RUN;
            if (tried.merge(1L, 1, Integer::sum) > 4) return stop("the door will not stand: " + err);
            b.push(new Tasks.Place(b, q, d[0], d[1], d[2], true).within(15), "a door"); return R.RUN;
        }
        // a click too many opens it again right after it is put up
        if ("true".equals(b.mem.info(d[0], d[1], d[2]).prop("open")) && shuts < 6) { if (b.tick < shutAt) return R.RUN; if (!go(in, out)) return R.RUN; if (b.hands.click(out, d[0], d[1], d[2])) { shuts++; shutAt = b.tick + 15; } return R.RUN; }
        String leak = leak();
        if (!leak.isEmpty()) return stop("the safe room stays open at " + leak);
        int[] t = at(wide - 1, 0, 2);
        if (b.bag.count("minecraft:torch") > 0 && b.mem.info(t[0], t[1], t[2]).is(Cells.AIR) && tried.merge(2L, 1, Integer::sum) < 3) { b.push(new Tasks.Place(b, "minecraft:torch", t[0], t[1], t[2], true).within(10), "light in the safe room"); return R.RUN; }
        int[] s = at(0, 0, 2);
        b.portals.put(key(), P.pack(s[0], s[1], s[2])); b.save();
        b.event("haven", "a safe room stands round the portal in the Nether, at " + P.str(P.pack(s[0], s[1], s[2])));
        return done("a safe room round the portal");
    }
    private boolean held(int[] c) { for (int[] f : Avatar.FACE) if (firm(new int[] {c[0] + f[0], c[1] + f[1], c[2] + f[2]})) return true; return false; }
    private boolean clear(int[] c) {
        Cells.Info i = b.mem.info(c[0], c[1], c[2]);
        if (!b.mem.known(c[0], c[1], c[2]) || i.height <= 0 || i.is(Cells.CONTAINER | Cells.MACHINE) || !i.breakable() || tried.merge(-P.pack(c[0], c[1], c[2]) - 7, 1, Integer::sum) > 3) return false;
        b.push(new Tasks.Mine(b, c[0], c[1], c[2]).within(15), "room for the safe room"); return true;
    }
    /** From inside on foot to somewhere outside, or "" when there is no way but the door. */
    private String leak() {
        Deque<int[]> q = new ArrayDeque<>(); Set<Long> been = new HashSet<>(); q.add(new int[] {0, 0, 1});
        while (!q.isEmpty()) {
            int[] c = q.poll(); int[] p = at(c[0], c[1], c[2]);
            if (!been.add(P.pack(p[0], p[1], p[2]))) continue;
            if (c[0] < 0 || c[0] >= wide || c[1] < 0 || c[1] >= high || c[2] < 0 || c[2] > 2) return P.str(P.pack(p[0], p[1], p[2]));
            for (int[] f : Avatar.FACE) { int[] n = {c[0] + f[0], c[1] + f[1], c[2] + f[2]}, w = at(n[0], n[1], n[2]); Cells.Info i = b.mem.info(w[0], w[1], w[2]); if (i.height < 0.9 && !i.is(Cells.DOOR)) q.add(n); }
        }
        return "";
    }

    /** Somebody waits here already: is this the moment to wall the portal up? Only while I stand in it. */
    static boolean besieged(Brain b) {
        if (!b.me.dimension().equals("minecraft:the_nether") || b.bag.count(BRICK) < 8 || !b.mem.info(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z())).is(Cells.PORTAL)) return false;
        for (Sighting q : b.vision.sightings.values()) if (q.hostile && !q.heard && !Threats.kind(q).neutral() && b.tick - q.seenTick < 60 && q.dist(b.me.x(), b.me.y(), b.me.z()) < 28) return true;
        return b.threats.busy();
    }
    /**
     * Whoever has just come through a portal can stay in it for as long as he likes: it only takes him back once he has been out of it.
     * So two rows of stone before and behind it, from inside, one breath and a meal behind them, and then out by the quieter side.
     */
    static final class Front extends Task {
        private final Haven h; private boolean found; private long since, full; private int first = 1, out, digs, thrown; private final Map<Long, Integer> tried = new HashMap<>(); int put;
        Front(Brain b) { super(b, "front"); h = new Haven(b); h.side = 1; note = "walling up the portal from inside"; }
        private Cells.Info in(int[] c) { return b.mem.info(c[0], c[1], c[2]); }
        private boolean closed(int[] c) { return in(c).height >= 0.9f; }
        /** How many of them are on that side. */
        private int foes(int w) { int n = 0; for (Sighting q : b.vision.sightings.values()) if (q.hostile && b.tick - q.seenTick < 300 && q.dist(b.me.x(), b.me.y(), b.me.z()) < 30) { double d = h.az == 1 ? q.x - h.x - 0.5 : q.z - h.z - 0.5; if (d * w > 0) n++; } return n; }
        /** To this column of the portal, and as far to that side as my body may go without being in the way of the stone. */
        private void stand(Out o, int u, int w, double off) {
            double tx = h.x + 0.5 + h.ax * u + h.az * w * off, tz = h.z + 0.5 + h.az * u + h.ax * w * off, dx = tx - b.me.x(), dz = tz - b.me.z();
            if (Math.hypot(dx, dz) > 0.04) { o.move(b.me, dx, dz); o.sneak = true; }
        }
        public R tick(Out o) {
            if (!found) { if (!h.find() || h.wide < 1) return fail("I do not see the portal"); h.side = 1; found = true; b.nav.stop(); since = b.tick; first = foes(1) >= foes(-1) ? 1 : -1; }
            if (!b.me.dimension().equals("minecraft:the_nether")) return fail("back on the other side");
            if (!b.mem.info(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z())).is(Cells.PORTAL)) {
                // a blow threw me out: straight back in. Should it take me home now, that is no worse a place to be
                double px = Math.max(h.x + 0.5, Math.min(h.x + 0.5 + h.ax * (h.wide - 1), b.me.x())), pz = Math.max(h.z + 0.5, Math.min(h.z + 0.5 + h.az * (h.wide - 1), b.me.z()));
                if (Math.hypot(px - b.me.x(), pz - b.me.z()) > 3 || ++thrown > 160) return fail("I am not in the portal any more");
                o.move(b.me, px - b.me.x(), pz - b.me.z()); return R.RUN;
            }
            int me = h.ax == 1 ? P.floor(b.me.x()) - h.x : P.floor(b.me.z()) - h.z;
            if (full == 0) {
                for (int s = 0; s < 2; s++) {
                    int w = s == 0 ? first : -first;
                    // the column beside me first: my own is free when I have gone over behind that stone
                    for (int v = 0; v < 2; v++) for (int k = 0; k < h.wide; k++) {
                        int u = k == me ? h.wide - 1 : k > me ? k - 1 : k; if (h.wide == 1) u = 0;
                        int[] c = h.at(u, v, w); long p = P.pack(c[0], c[1], c[2]);
                        if (closed(c) || !in(c).is(Cells.AIR | Cells.REPLACEABLE) || !closed(h.at(u, v - 1, w)) || tried.getOrDefault(p, 0) > 60) continue;
                        if (b.bag.count(BRICK) == 0) { full = b.tick; return R.RUN; }
                        tried.merge(p, 1, Integer::sum);
                        int st = h.wide > 1 && u == me ? me > 0 ? me - 1 : me + 1 : me; // look at it from the next column
                        stand(o, st, w, 0.18);
                        if (st == me) { if (b.hands.place(o, c[0], c[1], c[2], i -> i.id.equals(BRICK), true)) put++; }
                        return R.RUN;
                    }
                }
                full = b.tick; b.log("front: the portal is walled up, " + tried.size() + " stones in " + (b.tick - since) + " ticks"); return R.RUN;
            }
            // behind it: get well, wait until they have lost interest
            stand(o, me, first, 0);
            boolean hungry = b.me.health() < 17 && (b.me.food() >= 18 || b.hands.hasFood(false));
            if (b.tick - full < 1200 && (hungry || b.tick - full < 100)) { note = "behind my wall in the portal, getting well"; if (b.me.food() < 20 && b.hands.hasFood(false)) b.hands.eat(o, false); else b.lookAround(o); return R.RUN; }
            if (out == 0) out = foes(1) <= foes(-1) ? 1 : -1;
            // from the middle of it the crosshair stays on the portal itself: up against the stone first
            double off = (h.az == 1 ? b.me.x() - h.x - 0.5 : b.me.z() - h.z - 0.5) * out;
            for (int v = 1; v >= 0; v--) {
                int[] c = h.at(me, v, out); if (!closed(c)) continue;
                if (++digs > 400) return fail("I do not get my own wall open again");
                // and stay leaning against it: a step back and the portal is in front of the crosshair again
                if (off > 0.13) b.hands.mine(o, c[0], c[1], c[2]);
                stand(o, me, out, 0.4); return R.RUN;
            }
            return done("came out of the portal well, " + (int) b.me.health() + " health");
        }
    }
}
