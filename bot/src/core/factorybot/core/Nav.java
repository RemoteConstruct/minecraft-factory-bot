package factorybot.core;

import java.util.*;
import java.util.concurrent.Executor;

/** Follows paths with the keyboard. Plans off-thread, replans as new ground comes into view. */
public final class Nav {
    public enum State { IDLE, MOVING, ARRIVED, FAILED }
    public static final class Style {
        public boolean dig, place, sprint = true, careful, underground, flee, noLeaves, brief, curious, eyesOff, dry, now;
        public int maxY = 320;
        /** The machine I may walk about in, to feed it by hand. */
        public Stations.Built into;
        public Style into(Stations.Built q) { into = q; return this; }
        public Style dig(boolean d) { dig = d; return this; }
        public Style place(boolean p) { place = p; return this; }
        public Style under(boolean u) { underground = u; return this; }
    }

    private final Brain b;
    private final Executor pool;
    private final Random rnd;
    public State state = State.IDLE;
    public String why = "";
    private Goal goal;
    private Style style = new Style();
    private PathSearch judge;
    private volatile PathSearch.Result ready;
    private volatile boolean busy;
    private int ticket;
    public List<PathSearch.Step> path = List.of();
    public int at;
    private boolean reached;
    private long planned, stuckSince, glanceUntil, nextGlance;
    private double sx, sy, sz, glanceYaw, glancePitch;
    private Goal newGoal; private long emptyAt;
    private int stuckLevel, failures, digTicks, emptyPlans;
    private long recoverUntil, digWaitUntil;
    private int recoverDir;
    private final Map<Long, Long> bad = new HashMap<>();
    private final Set<Long> ways = new HashSet<>();
    /** Places on top of or between parts of a machine that turned out to be no way at all, and until when I go round them. */
    private final Map<Long, Long> odd = new HashMap<>();
    /** Up and down and no nearer: over the wheels and shafts here I do not get, whatever the plan says. Round them, or over a step of my own. False when there is nothing of the kind near. */
    boolean roundMachines() {
        int mx = P.floor(b.me.x()), my = P.floor(b.me.y()), mz = P.floor(b.me.z()); boolean any = false;
        for (int x = mx - 5; x <= mx + 5; x++) for (int z = mz - 5; z <= mz + 5; z++) for (int y = my - 2; y <= my + 4; y++) {
            Cells.Info in = b.mem.info(x, y, z), on = b.mem.info(x, y - 1, z);
            if (in.height >= 1 || !(in.height > 0 && part(in) || on.height > 0 && part(on))) continue;
            any |= odd.put(P.pack(x, y, z), b.tick + 2400) == null;
        }
        if (any) stop();
        return any;
    }
    private static boolean part(Cells.Info i) { return i.id.startsWith("create") && !i.id.endsWith("_casing") && !i.id.endsWith("item_vault") && (i.height < 1 || !i.is(Cells.FULL) || i.id.matches(".*(wheel|cog|shaft|belt|gear|crafter|saw|fan|mixer|press).*")); }
    private long newAt;
    private long useCooldown, placeSince, aliveAt;
    private double ax, ay, az;

    Nav(Brain b, Executor pool, Random rnd) { this.b = b; this.pool = pool; this.rnd = rnd; }

    public void go(Goal g, Style s) {
        if (g.equals(goal) && (state == State.MOVING || state == State.ARRIVED || state == State.FAILED)) { style = s; return; }
        stop();
        goal = g;
        style = s;
        state = State.MOVING;
        failures = 0;
        centring = 0;
        emptyPlans = 0;
        patient = false;
    }
    public void stop() {
        state = State.IDLE;
        goal = null;
        path = List.of();
        at = 0;
        ticket++;
        busy = false;
        ready = null;
        stuckSince = 0;
        aliveAt = 0;
        ways.clear(); newAt = 0;
        stuckLevel = 0;
        recoverUntil = 0;
        digTicks = 0;
        why = "";
        planned = 0;
    }
    public Goal goal() { return goal; }
    /** Where half ways ended, and how far it still was from there to what I was after: x, y, z, that distance, when, how often. Outlives the job, or the next one starts the same way again. */
    final List<double[]> ends = new ArrayList<>();
    private void ended() {
        int[] f = feet(b.me, b.mem); double h = goal.h(f[0], f[1], f[2]);
        for (double[] e : ends) if (Math.abs(e[0] - f[0]) + Math.abs(e[1] - f[1]) + Math.abs(e[2] - f[2]) < 5 && Math.abs(e[3] - h) < 25) { e[5]++; e[4] = b.tick; return; }
        ends.add(new double[] {f[0], f[1], f[2], h, b.tick, 1});
        if (ends.size() > 60) ends.remove(0);
    }
    /** Goals I found no way to from this very spot, one after the other. */
    int hopeless;
    private int think = 1;
    private boolean near;
    private double hx, hy, hz;
    private State fail(String w) {
        if (Math.abs(b.me.x() - hx) + Math.abs(b.me.y() - hy) + Math.abs(b.me.z() - hz) > 5) { hopeless = 0; hx = b.me.x(); hy = b.me.y(); hz = b.me.z(); }
        hopeless++;
        near = goal != null && b.me != null && goal.h(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z())) < 40;
        if (goal != null && style != null && !style.flee && !style.brief && !style.underground) { ended(); ended(); }
        why = w; path = List.of(); return state = State.FAILED; }

    /** Cell the feet are in, picking a neighbour with ground when hanging over an edge. */
    /** Shut in on all sides, in a hole of my own most likely: then the only way is to dig, at home too. */
    static boolean boxed(Brain b) {
        if (b.me.openSky() && !b.inPit()) return false;
        int[] f = feet(b.me, b.mem);
        var seen = new java.util.HashSet<Long>(); var q = new java.util.ArrayDeque<int[]>();
        q.add(f); seen.add(P.pack(f[0], f[1], f[2]));
        while (!q.isEmpty()) {
            int[] c = q.poll();
            if (seen.size() > 40) return false;
            for (int[] d : Avatar.FACE) {
                if (d[1] != 0) continue;
                for (int up = 1; up >= -2; up--) {
                    int x = c[0] + d[0], y = c[1] + up, z = c[2] + d[2];
                    if (b.mem.info(x, y, z).height > 0.6 || b.mem.info(x, y + 1, z).height > 0 || up == 1 && b.mem.info(c[0], c[1] + 2, c[2]).height > 0) continue;
                    if (!b.mem.known(x, y, z)) break;
                    if (b.mem.info(x, y - 1, z).height <= 0 && up > -2) continue;
                    if (seen.add(P.pack(x, y, z))) q.add(new int[] {x, y, z});
                    break;
                }
            }
        }
        return true;
    }
    public static int[] feet(Avatar a, Remembered m) {
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        double own = PathSearch.floorY(m, x, y, z);
        if (!a.onGround() || Math.abs(own - a.y()) < 0.1) return new int[] {x, y, z};
        double bd = 9;
        int[] r = {x, y, z};
        // standing on the edge of something next to me: what holds me up is where I am
        for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) {
            if (i > 0 && a.x() + 0.31 < x + 1 || i < 0 && a.x() - 0.31 > x || k > 0 && a.z() + 0.31 < z + 1 || k < 0 && a.z() - 0.31 > z) continue;
            double d = Math.hypot(x + i + 0.5 - a.x(), z + k + 0.5 - a.z());
            if (d < bd && Math.abs(PathSearch.floorY(m, x + i, y, z + k) - a.y()) < 0.1) { bd = d; r = new int[] {x + i, y, z + k}; }
        }
        if (bd < 9 || !Double.isNaN(own)) return r;
        for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) {
            double d = Math.hypot(x + i + 0.5 - a.x(), z + k + 0.5 - a.z());
            if (d < bd && d < 1.15 && !Double.isNaN(PathSearch.floorY(m, x + i, y, z + k))) { bd = d; r = new int[] {x + i, y, z + k}; }
        }
        return r;
    }

    public PathSearch.Opts opts(Style s) {
        PathSearch.Opts o = new PathSearch.Opts();
        Avatar a = b.me;
        o.dig = s.dig;
        if (s.brief) { o.maxNodes = 9000; o.maxMillis = 150; }
        o.blocks = b.bag.countBuilding();
        o.loose = s.place && b.bag.count(Bag::loose) > 4;
        o.place = s.place && (o.blocks > 0 || o.loose);
        o.unknownIsRock = s.underground;
        o.maxY = s.maxY;
        if (s.underground) { o.wetCost = 150; o.unknownCost = 0.5; o.rockTicks = 18; o.maxMillis = 120; o.maxNodes = 15000; } // short hops only
        o.maxFall = a.health() > 12 ? 3 : 2;
        o.dangers = b.threats.dangers();
        if (b.tick < b.burntTill && !s.flee) for (double[] q : b.burntWay) o.dangers.add(new PathSearch.Danger(q[0], q[1], q[2], 4.5, 90));
        o.care = b.care();
        o.maxNodes = b.cfg.pathNodes;
        for (Stations.Built q : b.stations.built) if (q != s.into && q.dim.equals(a.dimension()) && b.stations.modules.containsKey(q.id) && Math.hypot(q.x - a.x(), q.z - a.z()) < 60) o.off.add(b.stations.box(q));
        for (long k : b.foreign.keySet()) o.foreign.add(k);
        if (b.multiplayer) for (long k : b.barred.keySet()) o.foreign.add(k);
        // the same dead ends again and again: other ends first, and a longer think, for the whole way may be one that a short look does not find
        if (!s.flee && !s.brief && goal != null) {
            ends.removeIf(e -> b.tick - e[4] > 9000);
            List<double[]> l = new ArrayList<>(); double again = 0;
            for (double[] e : ends) if (Math.abs(goal.h((int) e[0], (int) e[1], (int) e[2]) - e[3]) < 25) { if (e[3] >= 20) l.add(new double[] {e[0], e[1], e[2], Math.min(400, 30 * e[5])}); again += e[5]; }
            o.ends = l; think = again >= 3 && !s.underground ? 4 : 1;
        }
        // shut in behind the holes I closed myself: the lava that ran in there may be long gone, only its source stays shut
        o.bold = hopeless >= 2 && s.dig;
        o.lavaSea = a.dimension().equals("minecraft:the_nether");
        for (long p : b.leaks) (o.bold ? o.shut : o.keep).add(p);
        o.dive = Math.max(1, Math.min(a.food() > 6 && SWIM ? 20 : 4, (a.air() - 90) / (a.food() > 6 && SWIM ? 9 : 11))); // through a flooded doorway at most, never a dive
        o.deep = b.me.eyesInWater() ? b.under / 11 : 0;
        o.zones = b.live();
        if (!a.hasSky()) o.ledge = 4; // one hit from a ghast or a skeleton there and it is all over
        // just out of the water with empty lungs: anything dry is better, even twice as long
        if (b.tick - b.gaspTick < 1500) { o.wetCost = Math.max(o.wetCost, 25); o.dive = Math.min(o.dive, 6); }
        if (s.dry) { o.wetCost = 200; o.dive = 0; o.maxNodes = Math.max(o.maxNodes, 30000); }
        for (var e : b.slips.entrySet()) if (e.getValue().equals(b.me.dimension()) && P.dist(e.getKey(), a.x(), a.y(), a.z()) < 90) for (int i = -2; i <= 2; i++) for (int k = -2; k <= 2; k++) for (int j = -1; j <= 2; j++) o.badSpots.put(P.pack(P.x(e.getKey()) + i, P.y(e.getKey()) + j, P.z(e.getKey()) + k), 45.0);
        for (var e : b.gasps.entrySet()) if (e.getValue() > 1) for (int i = 0; i < 64; i++) o.badSpots.put(P.pack((P.x(e.getKey()) << 2) + (i & 3), (P.y(e.getKey()) << 2) + (i >> 4), (P.z(e.getKey()) << 2) + (i >> 2 & 3)), 150.0);
        o.wetCost = Math.max(o.wetCost, 4); // round a lake rather than through it, unless that is far
        if (a.hasSky() && a.openSky() && a.dayTime() > 12700 && a.dayTime() < 23000 && a.armor() < 10) o.wetCost = Math.max(o.wetCost, 25); // drowned come out at night
        if (b.threats.waters()) o.wetCost = Math.max(o.wetCost, 20);
        if (s.flee) {
            // running for our life: new ground is fine, going past the thing we run from is not
            o.unknownCost = 1.5;
            o.wetCost = 35; // on land we are faster than nearly everything, in water slower
            o.avoidDark = false;
            List<PathSearch.Danger> l = new ArrayList<>();
            for (PathSearch.Danger d : o.dangers) l.add(new PathSearch.Danger(d.x(), d.y(), d.z(), d.r(), d.weight() * 4));
            o.dangers = l;
        }
        Map<Integer, Double> cache = new HashMap<>();
        List<ItemView> bag = a.bag();
        // dig times are worked out here, on the client thread, for blocks already known
        double[] t = new double[b.mem.cells.size()];
        boolean hills = a.openSky() && !s.underground && !s.flee && !a.inWater() && b.threats.nearest() > 8;
        boolean fists = b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent()) == 0;
        for (int i = 1; i < t.length; i++) {
            Cells.Info in = b.mem.cells.info(i);
            t[i] = !in.breakable() || !in.filled() || !Names.natural(in.id) || s.noLeaves && in.is(Cells.LEAVES) ? -1 : b.bag.bestDigTicks(i, bag);
            // with bare hands rock takes for ever: walk round, and only dig like that when there is no other way
            if (t[i] > (patient ? 260 : 60)) t[i] = -1;
            else if (hills && t[i] >= 0 && !in.is(Cells.LEAVES)) t[i] = t[i] * 1.5 + 22; // round the hill, not through it
            if (fists && t[i] > 8 && in.tool.equals("pickaxe")) t[i] = t[i] * 4 + 60;
            if (t[i] > 60) t[i] *= hills ? 2.2 : 4; // my own tunnel and stairs, even the long way, before digging a new one with my fists
        }
        Cells cs = b.mem.cells;
        IdentityHashMap<Cells.Info, Double> by = new IdentityHashMap<>();
        for (int i = 1; i < t.length; i++) by.put(cs.info(i), t[i]);
        o.digCost = i -> by.getOrDefault(i, -1.0);
        for (var e : bad.entrySet()) o.badSpots.put((long) e.getKey(), 60.0);
        odd.values().removeIf(v -> v < b.tick); for (long p : odd.keySet()) o.badSpots.put(p, 400.0);
        b.rift.keepOff(o.badSpots);
        // when the world runs fast every tenth of a second of thinking is a long stand still: half a way sooner is better than the whole one later
        // down here what I have not seen is rock, not air: else every way looks short and open, and falls through with the first block I take out
        if (s.dig && !s.underground && !s.flee && !a.openSky() && !a.inWater()) { o.unknownIsRock = true; o.unknownCost = 1; o.rockTicks = rock(a) + (a.hasSky() ? 14 : 34); }
        // over there every step beside a drop or lava costs so much that a careful search looks at everything near before it goes on
        o.greed = a.hasSky() ? 1.15 : 2.2;
        if (think > 1) { o.maxNodes = Math.max(o.maxNodes, near ? 300000 : 1500000); o.maxMillis = near ? 2000 : 8000; o.greed = 5; }
        else if (a.openSky()) o.maxMillis = Math.min(o.maxMillis, (long) Math.max(150, Math.min(400, 16 * b.pace())));
        return o;
    }

    /** How long the common rock here takes with what I have. */
    private double rock(Avatar a) {
        int id = b.mem.cells.find(a.hasSky() ? a.y() < 8 ? "minecraft:deepslate[axis=y]" : "minecraft:stone" : "minecraft:netherrack");
        double t = id == 0 ? a.hasSky() ? 12 : 4 : b.bag.bestDigTicks(id, a.bag());
        return t < 0 ? 60 : Math.min(120, t);
    }
    private static Goal freeze(Goal g, Remembered snap) {
        if (g instanceof Goal.Reach r) return new Goal.Reach(r.bx(), r.by(), r.bz(), r.reach(), snap);
        if (g instanceof Goal.Face f) return new Goal.Face(f.bx(), f.by(), f.bz(), f.face(), f.reach(), snap, f.over(), f.not());
        if (g instanceof Goal.Under u) return new Goal.Under(freeze(u.g(), snap), u.top());
        if (g instanceof Goal.Open o) return new Goal.Open(freeze(o.g(), snap), snap);
        if (g instanceof Goal.But u) return new Goal.But(freeze(u.g(), snap), u.not());
        if (g instanceof Goal.Except e) return new Goal.Except(freeze(e.g(), snap), e.cx(), e.cz(), java.util.List.copyOf(e.shy()));
        if (g instanceof Goal.Any a) return new Goal.Any(a.gs().stream().map(x -> freeze(x, snap)).toList());
        return g;
    }

    private void plan() {
        if (busy && !style.flee && !style.now) return;
        busy = true;
        planned = b.tick;
        int t = ++ticket;
        bad.values().removeIf(v -> v < b.tick);
        Remembered snap = b.mem.snapshot();
        PathSearch.Opts o = opts(style);
        judge = new PathSearch(b.mem, o);
        int[] f = feet(b.me, b.mem);
        Goal g = freeze(goal, snap);
        // under the roof of the Nether a tower of my own shows nothing and hides from nobody: only when the place I am after lies up there
        if (!style.flee && b.me.dimension().equals("minecraft:the_nether") && !(g.h(f[0], f[1] + 4, f[2]) < g.h(f[0], f[1], f[2]) - 1)) o.lift = 40;
        if (style.flee || style.now) {
            // no time to wait for the other thread, and at a fast world speed it would come many ticks late
            o.maxMillis = 10; o.maxNodes = 2500;
            PathSearch.Result r = null;
            try { r = new PathSearch(snap, o).find(f[0], f[1], f[2], g); } catch (RuntimeException e) { b.log("path search failed: " + e); }
            ready = r == null ? new PathSearch.Result() : r;
            busy = false;
            return;
        }
        pool.execute(() -> {
            PathSearch.Result r;
            try { r = new PathSearch(snap, o).find(f[0], f[1], f[2], g); }
            catch (Throwable e) { r = new PathSearch.Result(); b.log("path search failed: " + e); }
            if (t == ticket) { ready = r; busy = false; }
        });
    }

    private static final int[][] PADS = {{0, 1, 0}, {0, 2, 0}, {0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}};
    boolean thinking() { return busy && (path.isEmpty() || at >= path.size()); }
    private boolean forced;
    private int padTicks;
    public State tick(Out out) {
        if (state != State.MOVING) return state;
        Avatar a = b.me;
        // no way in hand, and none comes: whoever sent me has to think of something else, standing here does not help
        if (at < path.size() || centring > 0 || a.menu() != null || newGoal != goal) { newGoal = goal; emptyAt = b.tick; }
        else if (b.tick - emptyAt > 300) { emptyAt = b.tick; b.log("nav: nothing comes of it, " + goal); return fail("no way there that I can see"); }
        // a window that opened by accident keeps the feet still
        if (a.menu() == null) window = 0; else if (++window > 8) { window = 0; a.closeMenu(); }
        int[] f = feet(a, b.mem);
        if (!goal.soft() && (a.onGround() || a.inWater() || a.climbing()) && goal.done(f[0], f[1], f[2])) {
            // hanging over the edge of the block that holds me up is not yet standing on it: the view and the reach are counted from its middle
            if (centring == 0 && (f[0] != P.floor(a.x()) || f[2] != P.floor(a.z())) && a.onGround()) centring = 25;
            else if (centring == 0) {
            path = List.of();
            return state = State.ARRIVED; }
        }
        // to and fro over the same few blocks is no way to get anywhere
        if (ways.add(P.pack(f[0] >> 2, f[1] >> 2, f[2] >> 2)) || newAt == 0 || b.hands.gaining()) newAt = b.tick;
        else if (b.tick - newAt > 500) return fail("I keep walking to and fro");
        // whatever else happens, a minute without getting anywhere means this is not working
        if (aliveAt == 0 || Math.abs(a.x() - ax) + Math.abs(a.y() - ay) + Math.abs(a.z() - az) > 1.5) { aliveAt = b.tick; ax = a.x(); ay = a.y(); az = a.z(); }
        if (b.tick - aliveAt > 1200) return fail("I am not getting anywhere");
        // a lily pad is a lid on the water: gone with one hit, in the way of a swimmer otherwise
        if (a.inWater()) for (int[] d : PADS) {
            int lx = f[0] + d[0], ly = f[1] + d[1], lz = f[2] + d[2];
            if (!b.mem.info(lx, ly, lz).id.endsWith(":lily_pad") || (d[0] != 0 || d[2] != 0) && !(at < path.size() && path.get(at).x == lx && path.get(at).z == lz)) continue;
            if (padTicks++ > 160) break;
            if (a.eyesInWater()) out.jump = true;
            b.hands.mine(out, lx, ly, lz);
            return state;
        }
        padTicks = 0;
        if (centring > 0) {
            // the search thinks in whole blocks: from the edge of this one the thing cannot be seen, so step to the middle
            double cx = f[0] + 0.5 - a.x(), cz = f[2] + 0.5 - a.z();
            if (--centring == 0 || Math.hypot(cx, cz) < 0.07 || inSight(goal)) { centring = 0; path = List.of(); return state = State.ARRIVED; }
            out.move(a, cx, cz); out.sneak = true;
            return state;
        }
        PathSearch.Result r = ready;
        // in the middle of a jump the old way holds, a new one starts from the ground
        if (r != null && !a.onGround() && !a.inWater() && !a.climbing() && at < path.size() && ++held < 30) r = null; else held = 0;
        // half a way already begun is walked to its end, unless the new one gets me clearly nearer: else I turn round between two ideas for ever
        if (r != null && !forced && !r.reached && !r.steps.isEmpty() && at < path.size() && !reached) {
            PathSearch.Step was = path.get(path.size() - 1), now = r.steps.get(r.steps.size() - 1);
            if (goal.h(now.x, now.y, now.z) > goal.h(was.x, was.y, was.z) - 12) { ready = null; r = null; }
        }
        // the whole way in hand, and a shorter look that does not get there: no reason to leave it
        if (r != null && !forced && reached && !r.reached && at < path.size()) { ready = null; r = null; }
        if (r != null) {
            ready = null;
            if (style.brief && !r.reached) return fail("no clear way to it");
            if (r.steps.isEmpty() && r.reached) { path = List.of(); if (!inSight(goal)) { centring = 25; return state; } return state = State.ARRIVED; } // already in the best spot
            if (r.steps.isEmpty()) {
                // nothing better than here: look around, then give up
                if (emptyPlans >= 1) patient = true; // slow digging is better than none
                if (++emptyPlans > 4) return fail(r.visited > b.cfg.pathNodes ? "too far to work out" : "no way there that I can see");
                path = List.of();
                planned = b.tick;
                searching = b.tick + 12;
            } else {
                emptyPlans = 0;
                { PathSearch.Step z = r.steps.get(r.steps.size() - 1); int d = 0; for (PathSearch.Step q : r.steps) d += q.dig.length; tell(f[0] + " " + f[1] + " " + f[2] + ": " + r.steps.size() + " steps, " + d + " to dig, to " + z.x + " " + z.y + " " + z.z + (r.reached ? ", all the way" : "") + (forced ? ", the old one was no good any more: " + staleBy : "") + ", " + r.visited + " looked at"); }
                path = r.steps;
                at = 0;
                reached = r.reached;
                digTicks = 0;
                placeSince = 0;
            }
        }
        if (path.isEmpty() || at >= path.size()) {
            if (!busy && ready == null && b.tick - planned > (path.isEmpty() ? 12 : 1)) plan();
            if (planned == 0) plan();
            idleLook(out);
            return state;
        }
        advance(f);
        if (at >= path.size()) {
            if (reached && goal.done(f[0], f[1], f[2])) { path = List.of(); if (!inSight(goal)) { centring = 25; return state; } return state = State.ARRIVED; }
            if (!reached && !busy && goal.h(f[0], f[1], f[2]) >= 20) ended();
            plan();
            return state;
        }
        boolean inAir = !a.onGround() && !a.inWater() && !a.climbing();
        // the way ends before the goal: work out the next piece while still walking this one
        boolean off = !busy && !inAir && stale();
        if (!busy && !inAir) forced = off;
        if (!busy && !inAir && (!reached && path.size() - at <= 12 && b.tick - planned > 25 || off || b.tick - planned > (b.threats.nearest() < 10 ? 30 : think > 1 && reached ? 900 : 160))) plan();
        follow(out, f);
        if (state == State.MOVING) stuck(out, f);
        return state;
    }

    private int centring, window, held;
    private boolean patient;
    private boolean inSight(Goal g) {
        Avatar a = b.me;
        if (g instanceof Goal.Reach r) return Goal.aim(b.mem, a.x(), a.eyeY(), a.z(), r.bx(), r.by(), r.bz(), r.reach() + 0.2, r.leafy(), Long.MIN_VALUE) != null;
        if (g instanceof Goal.Face q) return q.spot(a.x(), a.eyeY(), a.z()) != null;
        if (g instanceof Goal.At q) return P.floor(a.x()) == q.gx() && P.floor(a.z()) == q.gz() && Math.hypot(q.gx() + 0.5 - a.x(), q.gz() + 0.5 - a.z()) < 0.25;
        if (g instanceof Goal.Under u) return inSight(u.g());
        if (g instanceof Goal.Except e) return inSight(e.g());
        if (g instanceof Goal.Open o) return inSight(o.g());
        if (g instanceof Goal.But u) { int[] f = feet(a, b.mem); return !u.not().contains(P.pack(f[0], f[1], f[2])) && inSight(u.g()); }
        if (g instanceof Goal.Any y) { for (Goal x : y.gs()) if (inSight(x)) return true; return false; }
        return true;
    }
    /** Skip steps already passed. */
    private void advance(int[] f) {
        Avatar a = b.me;
        if (a.onGround() || a.inWater()) hopY = -9999;
        if (hopY != -9999) {
            // in the middle of a running jump: what lies behind me on that level is done with
            for (int j = Math.min(path.size() - 1, at + 7); j >= at; j--) {
                PathSearch.Step s = path.get(j);
                if (s.y != hopY || Math.hypot(s.x + 0.5 - a.x(), s.z + 0.5 - a.z()) > 0.8) continue;
                boolean clean = j + 1 >= path.size() || !special(path.get(j + 1));
                for (int i = at; i <= j && clean; i++) { PathSearch.Step q = path.get(i); if (q.kind != PathSearch.Kind.WALK || q.y != hopY || blocked(q) >= 0) clean = false; }
                if (clean) { at = j + 1; digTicks = 0; placeSince = 0; progress(); }
                return;
            }
        }
        for (int j = Math.min(path.size() - 1, at + 6); j >= at; j--) {
            PathSearch.Step s = path.get(j);
            if (s.x == f[0] && s.y == f[1] && s.z == f[2]) {
                boolean clean = true;
                for (int i = at; i <= j; i++) if (blocked(path.get(i)) >= 0) clean = false;
                double d = Math.hypot(s.x + 0.5 - a.x(), s.z + 0.5 - a.z());
                boolean tight = j + 1 < path.size() && special(path.get(j + 1));
                boolean settled = a.onGround() || a.inWater() || a.climbing();
                if (clean && settled && d < (tight ? 0.28 : 0.62)) { at = j + 1; digTicks = 0; placeSince = 0; progress(); }
                return;
            }
        }
    }
    private void progress() { stuckSince = b.tick; sx = b.me.x(); sy = b.me.y(); sz = b.me.z(); if (stuckLevel > 0) stuckLevel--; }
    private static boolean special(PathSearch.Step s) { return s.place || s.dig.length > 0 || s.kind == PathSearch.Kind.GAP || s.kind == PathSearch.Kind.CLIMB; }

    /** The last check before feet move: something deadly ahead means plan again. */
    void danger() {
        if (state != State.MOVING || at >= path.size()) return;
        giveUp(path.get(at), "there is something deadly in the way");
        busy = false;
        ticket++;
    }

    /** First block of this step still standing in the way according to memory, or -1. */
    private int blocked(PathSearch.Step s) {
        for (int i = 0; i < s.dig.length; i++) {
            Cells.Info n = b.mem.info(P.x(s.dig[i]), P.y(s.dig[i]), P.z(s.dig[i]));
            if (n.filled() && !n.is(Cells.DOOR)) return i;
        }
        return -1;
    }

    private boolean shutAt(int x, int y, int z) { if (!b.mem.known(x, y, z)) return false; Cells.Info i = b.mem.info(x, y, z); return !PathSearch.open(i) && !PathSearch.low(i); }
    /** Has something we have now seen made the next steps wrong? */
    private boolean by(String w, PathSearch.Step s) { staleBy = w + " at " + s; return true; }
    private boolean stale() {
        Remembered m = b.mem;
        int px = P.floor(b.me.x()), py = b.me.footY(), pz = P.floor(b.me.z());
        for (int i = at; i < Math.min(path.size(), at + 10); i++) {
            PathSearch.Step s = path.get(i);
            boolean known = m.known(s.x, s.y, s.z) && m.known(s.x, s.y - 1, s.z);
            if (s.guess && known && i > at + 1) return by("0 ", s);
            PathSearch.Step v = i > at || at > 0 ? path.get(Math.max(0, i - 1)) : null;
            if (v != null && v.x != s.x && v.z != s.z && v.y == s.y && s.kind == PathSearch.Kind.WALK && s.dig.length == 0 && (i > at || Math.hypot(s.x + 0.5 - b.me.x(), s.z + 0.5 - b.me.z()) > 0.5)) for (int h = 0; h < 2; h++) if (shutAt(v.x, s.y + h, s.z) || shutAt(s.x, s.y + h, v.z)) return by("1 ", s);
            if (!covered(s, s.x, s.y, s.z) || !covered(s, s.x, s.y + 1, s.z)) return by("2 ", s);
            if (!known || s.place) continue;
            if (blocked(s) >= 0) { if (m.info(s.x, s.y - 1, s.z).is(Cells.LAVA | Cells.HURT)) return by("3 ", s); continue; }
            Cells.Info feet = m.info(s.x, s.y, s.z), head = m.info(s.x, s.y + 1, s.z);
            if (!PathSearch.open(feet) && !PathSearch.low(feet) || !PathSearch.open(head)) return by("4 ", s);
            if (s.kind != PathSearch.Kind.SWIM && s.kind != PathSearch.Kind.CLIMB
                    && Double.isNaN(PathSearch.floorY(m, s.x, s.y, s.z)) && !PathSearch.wet(feet)
                    && !(i > 0 && path.get(i - 1).place)) return by("5 ", s);
        }
        PathSearch.Step s = path.get(at);
        if (tooHigh(s)) return by("6 ", s);
        return (Math.abs(s.x - px) + Math.abs(s.z - pz) > 4 || s.y - py > 2) && by("far off", s);
    }

    /** I slipped off, or it was higher than it looked: no jump gets me up there from where my feet are now. */
    private boolean tooHigh(PathSearch.Step s) {
        Avatar a = b.me;
        if (!a.onGround() || a.inWater() || a.climbing() || s.kind == PathSearch.Kind.SWIM || s.kind == PathSearch.Kind.CLIMB || s.kind == PathSearch.Kind.PILLAR) return false;
        double fy = PathSearch.floorY(b.mem, s.x, s.y, s.z);
        return (Double.isNaN(fy) ? s.y : fy) - a.y() > 1.26;
    }
    private int peek;
    private boolean landingKnown(PathSearch.Step s, int fromY) {
        Remembered m = b.mem;
        if (s.kind == PathSearch.Kind.SWIM || s.kind == PathSearch.Kind.CLIMB) return m.known(s.x, s.y, s.z);
        for (int y = Math.max(fromY, s.y); y >= s.y; y--) if (!m.known(s.x, y, s.z)) return false;
        return m.known(s.x, s.y - 1, s.z) || PathSearch.low(m.info(s.x, s.y, s.z)) || PathSearch.wet(m.info(s.x, s.y, s.z));
    }
    private boolean covered(PathSearch.Step s, int x, int y, int z) {
        Cells.Info i = b.mem.info(x, y, z);
        if (PathSearch.open(i) || PathSearch.low(i)) return true;
        long p = P.pack(x, y, z);
        for (long d : s.dig) if (d == p) return true;
        return style.underground && style.dig && judge != null && judge.diggable(x, y, z);
    }
    /** Next block to break for a step: the planned ones, then anything that turned out to be there once it came into view. */
    private long inWay(PathSearch.Step s) {
        int k = blocked(s);
        if (k >= 0) return s.dig[k];
        if (!style.underground || !style.dig || judge == null || s.place) return Long.MIN_VALUE;
        for (int h = 1; h >= 0; h--) {
            Cells.Info i = b.mem.info(s.x, s.y + h, s.z);
            if (!PathSearch.open(i) && !PathSearch.low(i) && judge.diggable(s.x, s.y + h, s.z)) return P.pack(s.x, s.y + h, s.z);
        }
        return Long.MIN_VALUE;
    }
    /** What we will dig after this one, if it has been seen and can be reached from here. */
    private long after(int step, long now) {
        for (int i = step; i < Math.min(path.size(), step + 3); i++) {
            PathSearch.Step s = path.get(i);
            for (long d : s.dig) if (d != now && b.mem.info(P.x(d), P.y(d), P.z(d)).filled() && P.dist(d, b.me.x(), b.me.eyeY(), b.me.z()) < b.me.reach()) return d;
            for (int h = 1; h >= 0; h--) { long d = P.pack(s.x, s.y + h, s.z); if (d != now && b.mem.info(s.x, s.y + h, s.z).height >= 1 && P.dist(d, b.me.x(), b.me.eyeY(), b.me.z()) < b.me.reach()) return d; }
        }
        return Long.MIN_VALUE;
    }

    private void follow(Out out, int[] f) {
        Avatar a = b.me;
        PathSearch.Step s = path.get(at);
        double cx = s.x + 0.5, cz = s.z + 0.5, dist = Math.hypot(cx - a.x(), cz - a.z());

        // 1. something to dig first
        long k = inWay(s);
        if (k != Long.MIN_VALUE) { digStep(out, s, at, k, dist); return; }
        // walking into the space just opened: already work on what comes after it
        if (at + 1 < path.size() && dist < 1.4 && s.kind != PathSearch.Kind.GAP && !s.place && a.onGround()) {
            PathSearch.Step n = path.get(at + 1);
            long d = n.place ? Long.MIN_VALUE : inWay(n);
            if (d != Long.MIN_VALUE && landingKnown(s, f[1]) && Goal.aim(b.mem, a.x(), a.eyeY(), a.z(), P.x(d), P.y(d), P.z(d), a.reach() - 0.2) != null) {
                b.hands.mine(out, P.x(d), P.y(d), P.z(d), after(at + 1, d));
                if (dist > 0.2) { out.move(a, cx - a.x(), cz - a.z()); if (s.y - a.y() > 0.55 && dist < 1.3) out.jump = true; }
                stuckSince = b.tick;
                if (++digTicks > 60 && b.hands.idle() > 45) giveUp(n, "digging is not working");
                return;
            }
        }
        // a door I opened is shut again behind me: whoever follows stays outside
        if (ajar != Long.MIN_VALUE) {
            int x = P.x(ajar), y = P.y(ajar), z = P.z(ajar); double off = Math.hypot(x + 0.5 - a.x(), z + 0.5 - a.z());
            boolean ahead = false; for (int i = at; i < path.size() && i < at + 6; i++) ahead |= path.get(i).x == x && path.get(i).z == z;
            if (b.tick - ajarAt > 200 || off > 4 || !"true".equals(b.mem.info(x, y, z).prop("open")) && b.tick - ajarAt > 20) ajar = Long.MIN_VALUE;
            else if (!ahead && off > 0.95 && b.tick - ajarAt > 12 && !b.threats.busy() && !style.flee) {
                if (++shutting > 40) { ajar = Long.MIN_VALUE; shutting = 0; }
                else if (b.hands.click(out, x, y, z)) { ajar = Long.MIN_VALUE; shutting = 0; }
                out.urgent = true;
                return;
            }
        }
        // 2. a closed door
        for (int i = at; i < Math.min(path.size(), at + 2); i++) {
            PathSearch.Step t = path.get(i);
            for (int h = 0; h < 2; h++) {
                Cells.Info d = b.mem.info(t.x, t.y + h, t.z);
                if (d.is(Cells.DOOR) && "false".equals(d.prop("open")) && Math.hypot(t.x + 0.5 - a.x(), t.z + 0.5 - a.z()) < 2.6) {
                    out.lookAt(a, t.x + 0.5, t.y + h + 0.5, t.z + 0.5);
                    out.precise = true;
                    Avatar.Cross c = a.cross();
                    if (c != null && c.block() && b.mem.info(c.x(), c.y(), c.z()).is(Cells.DOOR) && b.tick > useCooldown) { out.useTap = true; useCooldown = b.tick + 12; ajar = P.pack(t.x, t.y, t.z); ajarAt = b.tick; }
                    b.attend(t.x + 0.5, t.y + h + 0.5, t.z + 0.5);
                    return;
                }
            }
        }
        // the floor I had guessed there is not there
        if (!s.place && dist < 2.6 && a.onGround() && s.kind != PathSearch.Kind.SWIM && s.kind != PathSearch.Kind.CLIMB && s.kind != PathSearch.Kind.PILLAR && landingKnown(s, f[1]) && Double.isNaN(PathSearch.floorY(b.mem, s.x, s.y, s.z)) && !PathSearch.wet(b.mem.info(s.x, s.y, s.z)) && !(at > 0 && path.get(at - 1).place)) {
            giveUp(s, "there is no floor there");
            out.still(); out.sneak = true;
            return;
        }
        // never step where the ground has not been seen: stop at the edge and look down first
        if (!s.place && dist < 1.9 && !landingKnown(s, f[1])) {
            out.lookAt(a, cx, s.y - 0.5, cz);
            out.precise = true;
            b.attend(cx, s.y - 0.5, cz); b.attend(cx, s.y + 0.5, cz);
            b.attend(cx + 0.45 * Math.signum(cx - a.x()), s.y - 0.4, cz + 0.45 * Math.signum(cz - a.z()));
            if (dist > 0.62) { out.move(a, cx - a.x(), cz - a.z()); }
            out.sneak = true;
            if (++peek > 45) { peek = 0; giveUp(s, "I cannot see where that goes"); }
            return;
        }
        peek = 0;
        // 3. placing
        if (s.kind == PathSearch.Kind.PILLAR) { pillar(out, s); return; }
        if (s.kind == PathSearch.Kind.BRIDGE && b.mem.info(s.x, s.y - 1, s.z).height <= 0) { bridge(out, s); return; }

        if (b.tick < recoverUntil) { recover(out); return; }

        if (stroke(out)) return;
        // 4. walking: aim as far ahead as a straight line allows
        double tx = cx, tz = cz;
        int flat = at;
        int level = hopY != -9999 ? hopY : f[1];
        if (!special(s) && s.kind == PathSearch.Kind.WALK && s.y == level) {
            int max = Math.min(path.size() - 1, at + 9);
            for (int j = at + 1; j <= max; j++) {
                PathSearch.Step t = path.get(j);
                if (t.kind != PathSearch.Kind.WALK || t.y != s.y || t.dig.length > 0) break;
                if (!PathSearch.straight(b.mem, a.x(), a.z(), t.x + 0.5, t.z + 0.5, s.y)) break;
                flat = j;
            }
            tx = path.get(flat).x + 0.5; tz = path.get(flat).z + 0.5;
        }
        double run = Math.hypot(tx - a.x(), tz - a.z());
        out.move(a, tx - a.x(), tz - a.z());
        // look first, then go. The feet wait for the head at the start of a walk and at a sharp corner
        double off = Math.abs(Head.wrap(Math.toDegrees(Math.atan2(-(tx - a.x()), tz - a.z())) - a.yaw()));
        if (style.eyesOff || style.flee || b.threats.busy()) facing = false;
        else if (b.tick - walked > 8) { facing = off > 35; faceSince = b.tick; }
        else if (!facing && off > 75 && run > 1 && glanceUntil < b.tick && sideStart + sideLen < b.tick) { facing = true; faceSince = b.tick; }
        walked = b.tick;
        if (facing && (off < 25 || run < 0.9 || style.flee || b.tick - faceSince > 14 || a.inWater() || !a.onGround() || s.kind == PathSearch.Kind.GAP || out.urgent)) facing = false;
        if (facing) {
            out.still();
            nextGlance = Math.max(nextGlance, b.tick + 40);
            stuckSince = b.tick;
            out.look = true; out.yaw = Math.toDegrees(Math.atan2(-(tx - a.x()), tz - a.z())); out.pitch = Math.max(0, Math.min(10, a.pitch()));
            out.planned = true;
            return;
        }
        PathSearch.Step next = at + 1 < path.size() ? path.get(at + 1) : null;
        // slow down before anything fiddly
        if (next != null && special(next) && dist < 0.35 && s.kind != PathSearch.Kind.GAP) out.still();
        if (style.curious && nextGlance > b.tick + 45 && sideStart + sideLen < b.tick) nextGlance = b.tick + 15 + rnd.nextInt(30);
        boolean want = style.sprint && a.food() > 6 && !a.usingItem() && !out.sneak && out.fwd;
        switch (s.kind) {
            case UP -> {
                double rise = s.y - a.y();
                Cells.Info low = b.mem.info(s.x, s.y - 1, s.z);
                boolean auto = low.is(Cells.STAIR) && !a.bumped();
                if ((a.onGround() || a.inWater() && !a.eyesInWater()) && rise > 0.55 && dist < (a.onGround() ? 1.45 : 1.6) && !auto) {
                    long goalCell = P.pack(s.x, s.y, s.z);
                    if (centredFor != goalCell || b.tick - centredAt > 40) { centredFor = goalCell; centred = 0; }
                    centredAt = b.tick; centred++;
                    boolean again = centred > 30 && centred % 70 > 30; // only when jumping has got me nowhere
                    // half under the ceiling next door the jump ends at once: to the middle of my own block first
                    int hx = P.floor(a.x()), hz = P.floor(a.z()), hy = a.footY() + 2;
                    if (again && b.mem.info(hx, hy, hz).height > 0 && at > 0 && path.get(at - 1).y == hy - 2 && b.mem.info(path.get(at - 1).x, hy, path.get(at - 1).z).height <= 0) {
                        PathSearch.Step q = path.get(at - 1); // the step up starts one block on
                        out.move(a, q.x + 0.5 - a.x(), q.z + 0.5 - a.z());
                        out.jump = false; out.sprint = false;
                        if (!out.look) walkLook(out, q.x + 0.5, q.z + 0.5, q);
                        return;
                    }
                    if (again && b.mem.info(hx, hy, hz).height <= 0) for (int i = 0; i < 4; i++) {
                        int qx = P.floor(a.x() + (i < 2 ? 0.29 : -0.29)), qz = P.floor(a.z() + (i % 2 == 0 ? 0.29 : -0.29));
                        if ((qx != hx || qz != hz) && !(qx == s.x && qz == s.z) && b.mem.info(qx, hy, qz).height > 0) {
                            out.move(a, hx + 0.5 - a.x(), hz + 0.5 - a.z());
                            out.jump = false; out.sprint = false;
                            if (!out.look) walkLook(out, tx, tz, s);
                            return;
                        }
                    }
                    out.jump = true;
                }
                if (a.inWater()) out.jump = true;
                want &= dist > 0.8 && next != null && next.kind != PathSearch.Kind.UP;
            }
            case GAP -> {
                PathSearch.Step from = at > 0 ? path.get(at - 1) : null;
                double left = Math.max(Math.abs(cx - a.x()), Math.abs(cz - a.z()));
                want = a.food() > 6 && out.fwd;
                out.lookAt(a, cx, s.y + 0.2, cz);
                out.urgent = true;
                if (a.onGround() && left < 1.9 && left > 1.0 && Math.abs(Head.wrap(Math.toDegrees(Math.atan2(a.x() - cx, cz - a.z())) - a.yaw())) > 14) {
                    // first look where the jump goes, then run
                    out.still(); out.sneak = true;
                    return;
                }
                if (a.onGround() && left < 1.65 && left > 1.0) out.jump = true;
            }
            case SWIM -> {
                if (s.y + 0.2 >= a.y() || a.air() < a.maxAir() / 2) out.jump = true;
                else if (s.y < a.y() - 0.8) out.sneak = true;
                want = false;
                if (next != null && next.kind != PathSearch.Kind.SWIM && next.y >= s.y) out.jump = true;
            }
            case CLIMB -> {
                want = false;
                if (s.y > a.y() + 0.1) out.jump = true;
                if (dist < 0.15) out.still();
                if (s.y > a.y() + 0.1) out.jump = true;
            }
            case DROP -> {
                want = false;
                double depth = a.y() - s.y;
                if (!a.onGround() && dist < 0.2) out.still();
                if (depth > 2 && a.onGround()) want = false;
                if (a.inWater()) out.jump = false;
            }
            default -> {
                want &= run > 2.2;
                // a long level stretch in the open: run and jump, that is a quarter faster
                if (HOP && want && !style.careful && run > 4.2 && s.y == f[1] && a.onGround() && !a.inWater() && a.openSky() && a.food() > 12 && a.health() > 8 && off < 14 && !out.look && b.tick >= glanceUntil && roomToHop(tx, tz, run)) { out.jump = true; hopY = s.y; }
                // auto step does not cover 0.6 to 1.0 rises such as soul sand to full block
                double fy = PathSearch.floorY(b.mem, s.x, s.y, s.z);
                if (!Double.isNaN(fy) && fy - a.y() > 0.6 && a.onGround() && dist < 1.4) out.jump = true;
                if (a.inWater()) out.jump = true;
            }
        }
        double mx = a.x() - lastX, mz = a.z() - lastZ;
        boolean known = movedAt == b.tick - 1;
        lastX = a.x(); lastZ = a.z(); movedAt = b.tick;
        if (s.kind != PathSearch.Kind.GAP && !a.inWater() && dist < 2.2 && brink(s)) {
            want = false;
            if (!a.onGround() && known && !a.climbing()) {
                // in the air next to a deep drop: come down in the middle of the block and not past it
                double ex = cx - a.x() - mx * 5, ez = cz - a.z() - mz * 5;
                boolean j = out.jump, p = out.sneak;
                out.fwd = out.back = out.left = out.right = false;
                if (Math.hypot(ex, ez) > 0.08) out.move(a, ex, ez);
                out.jump = j; out.sneak = p;
            }
        }
        out.sprint = want && !style.careful;
        if (!out.look) walkLook(out, tx, tz, s);
        for (int i = at; i < Math.min(path.size(), at + 12); i += 3) {
            PathSearch.Step t = path.get(i);
            b.attend(t.x + 0.5, t.y - 0.02, t.z + 0.5);
            b.attend(t.x + 0.5, t.y + 0.9, t.z + 0.5);
        }
    }

    private int hopY = -9999;
    private long ajar = Long.MIN_VALUE, ajarAt; private int shutting;
    private boolean breathe;
    /**
     * Swimming as a person does it: under with the head, run, and then flat through the water at twice the speed of bobbing up and down.
     * Where the eyes point is where it goes, up a flooded staircase as well. Every now and then up for air.
     */
    private boolean stroke(Out out) {
        Avatar a = b.me;
        if (!SWIM || !a.inWater() || a.food() <= 6 || a.onGround() && !a.eyesInWater() || b.threats.busy() || style.careful || a.usingItem()) return false;
        int last = at;
        while (last < path.size() && last < at + 7) { PathSearch.Step t = path.get(last); if (t.kind != PathSearch.Kind.SWIM && !((t.kind == PathSearch.Kind.WALK || t.kind == PathSearch.Kind.UP || t.kind == PathSearch.Kind.DROP) && a.eyesInWater() && PathSearch.wet(b.mem.info(t.x, t.y + 1, t.z))) || t.dig.length > 0 || t.place || !PathSearch.wet(b.mem.info(t.x, t.y, t.z))) break; last++; }
        int n = last - at; if (n < (a.swimming() ? 2 : 5)) return false;
        PathSearch.Step t = path.get(at + Math.min(n - 1, 4));
        for (int k = Math.min(n - 1, 4); k > 0; k--) { t = path.get(at + k); if (clearSwim(t.x, t.y, t.z)) break; }
        // deep enough to lie in
        if (!a.swimming() && !PathSearch.wet(b.mem.info(t.x, t.y - 1, t.z)) && !PathSearch.wet(b.mem.info(t.x, t.y + 1, t.z))) return false;
        double dx = t.x + 0.5 - a.x(), dz = t.z + 0.5 - a.z(), flat = Math.max(0.3, Math.hypot(dx, dz));
        if (flat < 0.8 && Math.abs(t.y - a.y()) < 1.2) return false;
        if (a.air() < 110) breathe = true; else if (a.air() > a.maxAir() - 40) breathe = false;
        boolean under = PathSearch.wet(b.mem.info(t.x, t.y + 1, t.z));
        double up = t.y + (under ? 0.5 : 0.42) - a.eyeY(); // the eyes just below the surface
        out.look = true; out.follow = true;
        out.yaw = Math.toDegrees(Math.atan2(-dx, dz));
        out.pitch = breathe && !under ? -30 : Math.max(-60, Math.min(50, -Math.toDegrees(Math.atan2(up, Math.min(flat, 3)))));
        double off = Math.abs(Head.wrap(out.yaw - a.yaw()));
        out.move(a, dx, dz);
        if (off < 50) { out.fwd = true; out.back = out.left = out.right = false; }
        if (!a.swimming()) { out.pitch = 10; if (!a.eyesInWater()) { out.jump = false; out.sneak = PathSearch.wet(b.mem.info(P.floor(a.x()), a.footY() - 1, P.floor(a.z()))) && a.eyeY() > t.y + 1.05; } }
        out.sprint = !out.sneak;
        nextGlance = Math.max(nextGlance, b.tick + 60);
        return true;
    }
    static boolean SWIM = !Boolean.getBoolean("NOSWIM");
    /** Nothing but water between me and there. */
    private boolean clearSwim(int x, int y, int z) {
        double dx = x + 0.5 - b.me.x(), dy = y + 0.4 - b.me.y(), dz = z + 0.5 - b.me.z(), l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        for (double q = 0.4; q < l; q += 0.4) for (double w = -0.28; w <= 0.28; w += 0.56) {
            Cells.Info i = b.mem.info(P.floor(b.me.x() + dx * q / l + w * dz / l), P.floor(b.me.y() + 0.2 + dy * q / l), P.floor(b.me.z() + dz * q / l - w * dx / l));
            if (i.height > 0) return false;
        }
        return true;
    }
    static boolean HOP = !Boolean.getBoolean("NOHOP");
    /** Nothing over my head and firm level ground as far as the jump goes. */
    private boolean roomToHop(double tx, double tz, double run) {
        Avatar a = b.me;
        int y = a.footY();
        double dx = (tx - a.x()) / run, dz = (tz - a.z()) / run;
        for (double r = 0; r <= 4.6; r += 0.5) {
            int x = P.floor(a.x() + dx * r), z = P.floor(a.z() + dz * r);
            Cells.Info g = b.mem.info(x, y - 1, z);
            if (b.mem.info(x, y + 2, z).height > 0 || b.mem.info(x, y + 1, z).height > 0 || !g.is(Cells.FULL) || g.is(Cells.CROP) || g.id.endsWith("farmland") || b.mem.info(x, y, z).is(Cells.CROP | Cells.WATER)) return false;
        }
        return true;
    }
    private double lastX, lastZ;
    private long movedAt = -9;
    private long centredFor, centredAt;
    private int centred;
    /** A drop of more than four next to that spot. */
    private boolean brink(PathSearch.Step s) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) continue;
            boolean deep = true;
            for (int d = -1; d <= 4 && deep; d++) { Cells.Info i = b.mem.info(s.x + dx, s.y - d, s.z + dz); if (i.height > 0 || i.is(Cells.WATER | Cells.CLIMB)) deep = false; }
            if (deep) return true;
        }
        return false;
    }
    private long walked = -99, faceSince;
    private boolean facing;
    private double gaze = 5, swing;
    private boolean lifting;
    private long swingAt = Long.MIN_VALUE / 2;
    private long edgeSeen = Long.MIN_VALUE, gazeAt;

    /** Eyes near the horizon on a point well ahead. Short glances to the side now and then, and down only at a real drop. */
    private void walkLook(Out out, double tx, double tz, PathSearch.Step s) {
        Avatar a = b.me;
        if (b.tick - gazeAt > 40) gaze = Math.max(0, Math.min(12, a.pitch()));
        gazeAt = b.tick;
        if (nextGlance == 0) nextGlance = b.tick + 60 + rnd.nextInt(120);
        for (int i = at; i < Math.min(path.size(), at + 3) && b.tick >= glanceUntil; i++) {
            PathSearch.Step t = path.get(i);
            long k = P.pack(t.x, t.y, t.z);
            boolean edge = t.kind == PathSearch.Kind.GAP || t.kind == PathSearch.Kind.DROP && a.y() - t.y > 1.7;
            if (edge && k != edgeSeen && Math.hypot(t.x + 0.5 - a.x(), t.z + 0.5 - a.z()) < 2.6) {
                edgeSeen = k;
                glanceYaw = Math.toDegrees(Math.atan2(-(t.x + 0.5 - a.x()), t.z + 0.5 - a.z()));
                glancePitch = 42;
                glanceUntil = b.tick + 5 + rnd.nextInt(3);
            }
        }
        if (b.tick > nextGlance && b.tick > glanceUntil && !b.threats.busy() && s.kind == PathSearch.Kind.WALK) {
            // out to one side and back in one easy move, now and then on over to the other side
            sideStart = b.tick; sideLen = 34 + rnd.nextInt(24);
            sideBy = (rnd.nextBoolean() ? 1 : -1) * (14 + rnd.nextInt(16));
            sideBoth = false;
            if (style.curious) sideBy = Math.signum(sideBy) * (26 + rnd.nextInt(18)); // looking for something: a bit further out
            if (sideBoth) sideLen += 30;
            nextGlance = b.tick + sideLen + (style.curious ? 160 : 320) + rnd.nextInt(320);
        }
        out.look = true;
        if (b.tick < glanceUntil) { out.yaw = glanceYaw; out.pitch = glancePitch; return; }
        // one smooth point well down the path: the average way to it, not the way to one grid cell after another
        double mx = tx - a.x(), mz = tz - a.z(), way = Math.hypot(mx, mz) < 0.3 ? a.yaw() : Math.toDegrees(Math.atan2(-mx, mz)), slope = 0, sum = 0, weight = 0;
        double lx = a.x(), lz = a.z(), gone = 0;
        for (int i = at; i < Math.min(path.size(), at + 20) && gone < 14; i++) {
            PathSearch.Step t = path.get(i);
            double nx = t.x + 0.5, nz = t.z + 0.5, len = Math.hypot(nx - lx, nz - lz);
            for (double q = 0.25; q < len && gone < 14; q += 0.5) {
                gone += 0.5;
                double dx = lx + (nx - lx) * q / len - a.x(), dz = lz + (nz - lz) * q / len - a.z(), d = Math.hypot(dx, dz);
                if (d < 2.5) continue;
                double off = Head.wrap(Math.toDegrees(Math.atan2(-dx, dz)) - way), w = Math.max(0, 1 - Math.abs(off) / 60);
                sum += off * w * d; weight += w * d;
                if (d > 5) slope = Math.toDegrees(Math.atan2(a.y() - t.y, d));
            }
            lx = nx; lz = nz;
        }
        double yaw = way + (weight > 0 ? sum / weight : 0);
        if (b.tick - swingAt > 5) swing = a.yaw();
        swingAt = b.tick;
        double turn = Head.wrap(yaw - swing);
        swing += turn * (Math.abs(turn) > 25 ? 0.35 : 0.12); // small bends of the path are smoothed away, corners are not
        double want = Math.max(-6, Math.min(15, 5 + slope * 0.6));
        if (Math.abs(want - gaze) > 3) lifting = true;
        if (lifting) { gaze += Math.max(-0.3, Math.min(0.3, want - gaze)); if (Math.abs(want - gaze) < 0.4) lifting = false; }
        double aside = 0;
        double k = (b.tick - sideStart) / (double) Math.max(1, sideLen);
        if (sideStart > 0 && k < 1 && !b.threats.busy()) aside = sideBy * (sideBoth ? Math.sin(2 * Math.PI * k) * (1 - 0.25 * k) : Math.pow(Math.sin(Math.PI * k), 2));
        out.yaw = swing + aside;
        out.pitch = gaze + Math.abs(aside) * 0.03;
        out.follow = true;
    }
    private long sideStart, searching;
    private int sideLen = 1;
    private double sideBy;
    private boolean sideBoth;
    private void idleLook(Out out) {
        if (b.tick < searching) { b.sweep(out, 80, 40, 6); return; }
        if (b.tick < glanceUntil) { out.look = true; out.yaw = glanceYaw; out.pitch = glancePitch; }
    }

    private void digStep(Out out, PathSearch.Step s, int step, long block, double dist) {
        Avatar a = b.me;
        // get close enough first
        PathSearch.Step prev = at > 0 ? path.get(at - 1) : null;
        int bx = P.x(block), by = P.y(block), bz = P.z(block);
        double[] aim = Goal.aim(b.mem, a.x(), a.eyeY(), a.z(), bx, by, bz, a.reach() - 0.3);
        if (aim == null) {
            // dig whatever remembered block is in front of it
            out.lookAt(a, bx + 0.5, by + 0.5, bz + 0.5);
            Avatar.Cross c = a.cross();
            boolean ours = false;
            if (c != null && c.block()) for (long d : s.dig) ours |= d == P.pack(c.x(), c.y(), c.z());
            if (prev != null && Math.hypot(prev.x + 0.5 - a.x(), prev.z + 0.5 - a.z()) > 0.3) out.move(a, prev.x + 0.5 - a.x(), prev.z + 0.5 - a.z());
            else if (dist > 1.2) out.move(a, s.x + 0.5 - a.x(), s.z + 0.5 - a.z());
            if (ours) b.hands.mine(out, c.x(), c.y(), c.z());
            if (++digTicks > 100) giveUp(s, "cannot reach a block I need to dig");
            return;
        }
        b.hands.mine(out, bx, by, bz, after(step, block));
        if (++digTicks > 60 && b.hands.idle() > 45) giveUp(s, "digging is not working");
    }

    private boolean judgeDig(int x, int y, int z) { Cells.Info i = b.mem.info(x, y, z); return i.breakable() && Names.natural(i.id) && !(style.noLeaves && i.is(Cells.LEAVES)) || b.scaffold.contains(P.pack(x, y, z)); }
    private int vineTicks;
    private long pillarSaid = -9999;
    private void pillar(Out out, PathSearch.Step s) {
        if (!b.me.hasSky() && b.tick - pillarSaid > 200) { pillarSaid = b.tick; b.log("building up under a roof, to " + goal); }
        Avatar a = b.me;
        if (placeSince == 0) placeSince = b.tick;
        if (b.tick - placeSince > 120) {
            Avatar.Cross q = a.cross();
            b.log("pillar to " + s.x + " " + s.y + " " + s.z + " failed, standing at " + a.x() + " " + a.y() + " " + a.z() + (a.onGround() ? " on ground" : "") + (a.inWater() ? " in water" : "") + ", pitch " + a.pitch() + ", holding " + b.bag.held().id + ", looking at " + (q == null || !q.block() ? "nothing" : q.x() + " " + q.y() + " " + q.z() + " face " + q.face()) + ", above " + b.mem.info(s.x, s.y + 1, s.z).id);
            giveUp(s, "could not pillar up"); return;
        }
        // a vine holds me like a ladder: no jump gets high enough in it. Off with it first
        for (int h = -1; h <= 1; h++) if (Hands.vine(b.mem.info(s.x, s.y + h, s.z)) && ++vineTicks < 160) { placeSince = b.tick; b.hands.cut(out, s.x, s.y + h, s.z); return; }
        if (vineTicks > 0 && b.tick % 40 == 0) vineTicks -= 10;
        double dx = s.x + 0.5 - a.x(), dz = s.z + 0.5 - a.z();
        if (Math.hypot(dx, dz) > 0.2) { out.move(a, dx, dz); out.sneak = true; }
        // is there room for the head? look before jumping
        if (a.onGround() && (!b.mem.known(s.x, s.y + 1, s.z) || !style.flee && b.threats.nearest() > 24 && b.mem.ageSeconds(s.x, s.y + 1, s.z, a.gameTime()) > 30) && b.tick - placeSince < 30) { // or long ago: things that fly come and go
            out.look = true; out.yaw = a.yaw(); out.pitch = -85; out.precise = true;
            b.attend(s.x + 0.5, s.y + 1.2, s.z + 0.5);
            return;
        }
        // grass is built over, a flower has to go first
        Cells.Info plant = b.mem.info(s.x, s.y - 1, s.z);
        boolean grass = plant.height < 0.2 && plant.is(Cells.REPLACEABLE) && !plant.is(Cells.AIR | Cells.WATER);
        if (a.onGround() && b.mem.known(s.x, s.y - 1, s.z) && !grass && (plant.height <= 0 || plant.height < 0.95 && plant.id.endsWith(":snow")) && !plant.is(Cells.AIR | Cells.WATER | Cells.LAVA | Cells.CLIMB) && ++digTicks < 60) { b.hands.mine(out, s.x, s.y - 1, s.z); return; }
        Cells.Info roof = b.mem.info(s.x, s.y + 1, s.z);
        if (a.onGround() && roof.height > 0 && b.mem.known(s.x, s.y + 1, s.z)) {
            if (!style.dig || !judgeDig(s.x, s.y + 1, s.z)) { giveUp(s, "there is a roof in the way"); return; }
            b.hands.mine(out, s.x, s.y + 1, s.z);
            if (++digTicks < 60 || b.hands.idle() < 45) placeSince = b.tick; else giveUp(s, "digging is not working");
            return;
        }
        out.look = true; out.yaw = a.yaw(); out.pitch = 88; out.precise = true;
        if (b.bag.countBuilding() > 0 ? !b.bag.holdBuilding() : !b.bag.holdLoose()) { if (b.bag.countBuilding() == 0 && b.bag.count(Bag::loose) == 0) giveUp(s, "nothing left to climb with"); return; }
        if (a.pitch() < 78) return;
        if (b.mem.info(s.x, s.y - 2, s.z).is(Cells.INTERACT)) out.sneak = true; // on a table or a chest: do not open it
        if (a.onGround() && a.y() < s.y - 0.3) out.jump = true;
        if (a.y() > s.y - 0.02 && !a.onGround() && b.tick > useCooldown) {
            Avatar.Cross c = a.cross();
            if (c != null && c.block() && c.x() == s.x && c.z() == s.z && (c.face() == 1 && c.y() == s.y - 2 || grass && c.y() == s.y - 1)) { out.useTap = true; useCooldown = b.tick + 5; b.scaffold.add(P.pack(s.x, s.y - 1, s.z)); }
        }
        b.attend(s.x + 0.5, s.y - 0.5, s.z + 0.5);
    }

    private void bridge(Out out, PathSearch.Step s) {
        Avatar a = b.me;
        PathSearch.Step prev = at > 0 ? path.get(at - 1) : null;
        int[] f = feet(a, b.mem);
        int px = prev != null ? prev.x : f[0], pz = prev != null ? prev.z : f[2];
        int dx = Integer.signum(s.x - px), dz = Integer.signum(s.z - pz);
        if (placeSince == 0) placeSince = b.tick;
        if (b.tick - placeSince > 160 || dx == 0 && dz == 0) { giveUp(s, "could not bridge"); return; }
        if (!b.bag.holdBuilding()) return;
        out.sneak = true;
        // lean over the edge backwards and click the side of the block we stand on
        double ex = px + 0.5 + dx * 0.72, ez = pz + 0.5 + dz * 0.72;
        out.lookAt(a, px + 0.5 + dx * 0.5, s.y - 0.55, pz + 0.5 + dz * 0.5);
        out.yaw = Math.toDegrees(Math.atan2(dx, -dz));
        out.precise = true;
        if (Math.hypot(ex - a.x(), ez - a.z()) > 0.08) out.move(a, ex - a.x(), ez - a.z());
        Avatar.Cross c = a.cross();
        if (c != null && c.block() && c.y() == s.y - 1 && c.x() == px && c.z() == pz && Avatar.FACE[c.face()][0] == dx && Avatar.FACE[c.face()][2] == dz
                && b.tick > useCooldown && b.occupied(s.x, s.y - 1, s.z) == null) { out.useTap = true; useCooldown = b.tick + 6; b.scaffold.add(P.pack(s.x, s.y - 1, s.z)); }
        b.attend(s.x + 0.5, s.y - 0.5, s.z + 0.5);
    }

    /** What I decided about ways lately, for whoever looks into a place where nothing worked. */
    final ArrayDeque<String> told = new ArrayDeque<>();
    String staleBy = "";
    private void tell(String w) { told.add(b.tick + " " + w); if (told.size() > 60) told.poll(); }
    private void giveUp(PathSearch.Step s, String w) {
        tell("gave up " + s + ": " + w);
        bad.put(P.pack(s.x, s.y, s.z), b.tick + 1200);
        digTicks = 0;
        placeSince = 0;
        path = List.of();
        if (++failures > 5) fail(w);
    }

    /** Notice when we are not getting anywhere and do what a person would: back up, look, go another way. */
    private void stuck(Out out, int[] f) {
        Avatar a = b.me;
        if (stuckSince == 0) { progress(); return; }
        PathSearch.Step s = at < path.size() ? path.get(at) : null;
        if (s == null || inWay(s) != Long.MIN_VALUE || s.place && b.mem.info(s.x, s.y - 1, s.z).height <= 0) { stuckSince = b.tick; return; }
        if (Math.sqrt((a.x() - sx) * (a.x() - sx) + (a.y() - sy) * (a.y() - sy) + (a.z() - sz) * (a.z() - sz)) > 0.9) {
            stuckSince = b.tick; sx = a.x(); sy = a.y(); sz = a.z();
            return;
        }
        if (b.tick - stuckSince < 30 || b.tick < recoverUntil) return;
        stuckLevel += 2;
        stuckSince = b.tick;
        recoverUntil = b.tick + 8 + rnd.nextInt(8);
        recoverDir = stuckLevel <= 2 ? 0 : rnd.nextBoolean() ? 1 : 2;
        glanceYaw = a.yaw() + (rnd.nextBoolean() ? 45 : -45);
        glancePitch = 15;
        glanceUntil = b.tick + 14;
        if (stuckLevel > 2) {
            bad.put(P.pack(s.x, s.y, s.z), b.tick + 600);
            if (++failures > 6) { b.log("stuck on " + s + ", standing at " + a.x() + " " + a.y() + " " + a.z() + ", ahead " + b.mem.info(s.x, s.y - 1, s.z).id + " " + b.mem.info(s.x, s.y, s.z).id + " " + b.mem.info(s.x, s.y + 1, s.z).id + ", over me " + b.mem.info(P.floor(a.x()), P.floor(a.y()) + 2, P.floor(a.z())).id); fail("I keep getting stuck at " + s.x + " " + s.y + " " + s.z); return; }
            plan();
        }
    }
    private void recover(Out out) {
        Avatar a = b.me;
        PathSearch.Step s = path.get(at);
        double dx = s.x + 0.5 - a.x(), dz = s.z + 0.5 - a.z();
        switch (recoverDir) {
            case 0 -> { out.move(a, dx, dz); out.jump = a.onGround() || a.inWater(); }
            case 1 -> out.move(a, -dx - dz * 0.6, -dz + dx * 0.6);
            default -> out.move(a, -dx + dz * 0.6, -dz - dx * 0.6);
        }
        // never back off a ledge
        if (recoverDir != 0) out.sneak = true;
        out.look = true; out.yaw = glanceYaw; out.pitch = glancePitch;
    }
}
