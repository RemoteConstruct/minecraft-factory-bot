package factorybot.core;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.*;

/** A* over remembered space. Costs are in ticks. Runs on any thread because it only touches a snapshot. */
public final class PathSearch {
    public enum Kind { WALK, UP, DROP, SWIM, CLIMB, GAP, PILLAR, BRIDGE }

    public static final class Step {
        public final int x, y, z;
        public final Kind kind;
        /** Blocks to break before this move, in order. */
        public final long[] dig;
        public final boolean place, guess;
        Step(int x, int y, int z, Kind k, long[] dig, boolean guess) {
            this.x = x; this.y = y; this.z = z; this.kind = k; this.dig = dig;
            this.place = k == Kind.PILLAR || k == Kind.BRIDGE;
            this.guess = guess;
        }
        public String toString() { return kind + "@" + x + "," + y + "," + z + (dig.length > 0 ? " dig" + dig.length : ""); }
    }
    public static final class Result {
        public final List<Step> steps = new ArrayList<>();
        public boolean reached;
        public double cost;
        public int visited;
    }
    /** Circle of danger: x, y, z, radius, weight. */
    public record Danger(double x, double y, double z, double r, double weight) {}
    public interface DigCost { /** Ticks to break this block, or a negative number for never. */ double ticks(Cells.Info i); }

    public static final class Opts {
        public boolean dig, place, avoidDark = true;
        /** Longest stretch with the head under water, in blocks. */
        public int dive = 11, deep;
        /** Extra for every step in water. */
        public double wetCost;
        /** Extra for every step beside a drop that kills. */
        public double ledge;
        public int blocks;             // building blocks in the bag
        /** What a block up on my own stones costs on top: under a roof there is nothing to see from up there. */
        public double lift;
        public int maxFall = 3, maxY = 320;
        public int maxNodes = 60000;
        /** How much the way still to go counts: more finds a way sooner, though not the best one. */
        public double greed = 1.05;
        public long maxMillis = 400;
        public double unknownCost = 7; // extra per step into space never seen
        /** Gravel or sand to climb on, though not to bridge with. */
        public boolean loose;
        public boolean unknownIsRock;  // underground: assume unseen space has to be dug
        public double rockTicks = 20;
        public DigCost digCost = i -> -1;
        public List<Danger> dangers = List.of();
        /** Ends of half ways I walked already and got no further from: x, y, z, what each costs when choosing where the next half way ends. */
        public List<double[]> ends = List.of();
        /** Places that went wrong lately. */
        public Long2DoubleOpenHashMap badSpots = new Long2DoubleOpenHashMap();
        /** Never break these (chests, machines, home). */
        public LongOpenHashSet keep = new LongOpenHashSet();
        /** Holes I shut, and whether they may be opened again because there is no other way. */
        public LongOpenHashSet shut = new LongOpenHashSet();
        public boolean bold;
        /** The Nether: its lava sea reaches from about 18 up to 31, and every block dug under it may let it in. */
        public boolean lavaSea;
        /** Machines, as boxes: people walk round them, they do not climb about on them. */
        public List<int[]> off = new ArrayList<>();
        /** Land of others, by chunk: nothing is dug or placed there and the way round is better. */
        public LongOpenHashSet foreign = new LongOpenHashSet();
        /** The wheat: nothing is dug up or put down there on the way to somewhere. */
        /** Where I drowned or was killed before. */
        public List<Brain.Zone> zones = List.of();
        /** How much each block matters where it is. */
        public Care care;
    }

    static final double NO = Double.POSITIVE_INFINITY;
    private final Remembered w;
    private final Opts o;
    private boolean guessed;
    private final LongArrayList digs = new LongArrayList();

    public PathSearch(Remembered w, Opts o) { this.w = w; this.o = o; }

    // --- what a spot is like, going by memory only -------------------------------------------------

    /** Room for part of a body: nothing solid, not deadly. Unknown counts as open here. */
    public static boolean open(Cells.Info i) {
        if (i.is(Cells.LAVA | Cells.HURT)) return false;
        if (i.is(Cells.DOOR)) return !i.is(Cells.LOCKED) || "true".equals(i.prop("open"));
        return i.height <= 0;
    }
    /** Low things such as slabs and carpet that feet can be on while in this cell. */
    static boolean low(Cells.Info i) { return i.height > 0 && i.height <= 0.5626f && !i.is(Cells.HURT | Cells.LAVA | Cells.DOOR); }

    /** Height the feet rest at when standing in this cell, or NaN when it is not a place to stand. */
    public static double floorY(Remembered w, int x, int y, int z) {
        Cells.Info at = w.info(x, y, z);
        if (low(at)) return open(w.info(x, y + 1, z)) && open(w.info(x, y + 2, z)) ? y + at.height : Double.NaN;
        if (!open(at) || !open(w.info(x, y + 1, z))) return Double.NaN;
        Cells.Info b = w.info(x, y - 1, z);
        if (b.is(Cells.HURT | Cells.LAVA) || b.is(Cells.DOOR)) return Double.NaN;
        if (b.height > 0.5626f && b.height <= 1.001f) return y - 1 + b.height;
        return Double.NaN;
    }
    static boolean wet(Cells.Info i) { return i.is(Cells.WATER) && i.height <= 0; }

    // --- costs ------------------------------------------------------------------------------------

    private double clear(int x, int y, int z) {
        int c = w.cell(x, y, z);
        if (c == 0) {
            guessed = true;
            return o.unknownIsRock ? (o.dig ? o.rockTicks : NO) : 0;
        }
        Cells.Info i = w.cells().info(c);
        if (open(i)) return i.is(Cells.SLOW) ? 25 : i.is(Cells.DOOR) && !"true".equals(i.prop("open")) ? 6 : 0;
        return digCost(x, y, z, i);
    }
    /** Same, but a slab on the floor of this cell is fine. */
    private double clearFeet(int x, int y, int z) {
        Cells.Info i = w.info(x, y, z);
        return low(i) ? 0 : clear(x, y, z);
    }
    /** May this remembered block be dug under the current rules? */
    boolean diggable(int x, int y, int z) {
        Cells.Info i = w.info(x, y, z);
        boolean ok = i.height > 0 && !open(i) && digCost(x, y, z, i) < NO;
        digs.clear();
        return ok;
    }
    private double digCost(int x, int y, int z, Cells.Info i) {
        if (!o.dig || !i.breakable() || i.is(Cells.LAVA | Cells.WATER | Cells.CONTAINER | Cells.MACHINE | Cells.BED | Cells.WORKBENCH | Cells.FURNACE | Cells.SPAWNER | Cells.DOOR)) return NO;
        long p = P.pack(x, y, z);
        if (o.keep.contains(p) || theirs(x, z)) return NO;
        // what matters where it is costs what it is worth to me, what should go anyway is dug on the way
        double care = o.care == null ? 0 : o.care.at(x, y, z, i);
        if (care >= Care.NEVER) return NO;
        double risk = o.shut.contains(p) ? 150 : 0;
        for (int d = 0; d < 5; d++) {
            int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0), ny = y + (d == 4 ? 1 : 0);
            Cells.Info n = w.info(nx, ny, nz);
            if (o.bold && n.is(Cells.LAVA) && !n.prop("level").isEmpty() && !n.prop("level").equals("0")) { risk += 200; continue; } // what ran down there, not where it comes from
            if (n.is(Cells.LAVA | Cells.WATER)) return NO; // never let a flood in
        }
        double t = o.digCost.ticks(i);
        if (t < 0) return NO;
        t = care < 0 ? Math.max(t * 0.4, t + care) : t + care;
        t += risk;
        if (o.lavaSea && y >= 15 && y <= 33) t += 70;
        // over there lava stands behind every other wall: any open way I know, however long, before a hole into the unknown
        if (o.lavaSea && !o.bold && y <= 34) for (int d = 0; d < 5; d++) if (!w.known(x + (d == 0 ? 1 : d == 1 ? -1 : 0), y + (d == 4 ? 1 : 0), z + (d == 2 ? 1 : d == 3 ? -1 : 0))) t += 30;
        if (Names.ice(i.id)) t += 160; // a floor to walk on: there is water under it, and more comes out of it
        if (w.info(x, y + 1, z).is(Cells.GRAVITY)) t += 25;
        digs.add(p);
        return t + 12; // aiming and settling
    }

    private boolean theirs(int x, int z) { return !o.foreign.isEmpty() && o.foreign.contains(P.pack(x >> 4, 0, z >> 4)); }
    private double extras(int x, int y, int z) {
        double c = w.info(x, y, z).is(Cells.PORTAL) ? 150 : 0; // whoever goes through there by chance is somewhere else
        for (Danger d : o.dangers) {
            double dy = (d.y - y) * 0.6, r = Math.sqrt((d.x - x - 0.5) * (d.x - x - 0.5) + dy * dy + (d.z - z - 0.5) * (d.z - z - 0.5));
            if (r < d.r) c += d.weight * (1 - r / d.r);
        }
        for (int i = 0; i < 4; i++) {
            int nx = x + (i == 0 ? 1 : i == 1 ? -1 : 0), nz = z + (i == 2 ? 1 : i == 3 ? -1 : 0);
            Cells.Info a = w.info(nx, y, nz), b = w.info(nx, y - 1, nz);
            if (a.is(Cells.LAVA) || b.is(Cells.LAVA)) c += 40;
            if (a.is(Cells.HURT) || b.is(Cells.HURT)) c += 8;
        }
        if (theirs(x, z)) c += 3;
        for (Brain.Zone q : o.zones) if (q.has(x, y, z)) c += q.water() ? 40 : 15;
        if (o.wetCost > 0 && wet(w.info(x, y, z))) c += o.wetCost;
        if (w.info(x, y, z).id.endsWith("bubble_column")) c += 120; // it pulls down
        if (w.info(x, y, z).is(Cells.CROP)) c += 6; // do not trample fields
        if (Goal.carries(w, x, y, z)) c += 10; // it carries me off
        if (o.avoidDark) { int l = w.light(x, y, z); if (l >= 0 && l < 4) c += 2; }
        if (!o.badSpots.isEmpty()) c += o.badSpots.get(P.pack(x, y, z));
        return c;
    }

    // --- search -----------------------------------------------------------------------------------

    private int n;
    private long[] pos = new long[1024];
    /** How many steps in a row the head has been under water. */
    private byte[] deep = new byte[1024];
    private double[] g = new double[1024], f = new double[1024];
    private int[] par = new int[1024], heapAt = new int[1024];
    private Step[] how = new Step[1024];
    private int[] heap = new int[1024];
    private int hn;
    private final Long2IntOpenHashMap at = new Long2IntOpenHashMap();
    private int cur;
    private Goal goal;

    private void grow() {
        int m = pos.length * 2;
        deep = Arrays.copyOf(deep, m); pos = Arrays.copyOf(pos, m); g = Arrays.copyOf(g, m); f = Arrays.copyOf(f, m); par = Arrays.copyOf(par, m);
        heapAt = Arrays.copyOf(heapAt, m); how = Arrays.copyOf(how, m); heap = Arrays.copyOf(heap, m);
    }
    private void up(int i) {
        int v = heap[i];
        while (i > 0) { int p = (i - 1) >> 1; if (f[heap[p]] <= f[v]) break; heap[i] = heap[p]; heapAt[heap[i]] = i; i = p; }
        heap[i] = v; heapAt[v] = i;
    }
    private void down(int i) {
        int v = heap[i];
        while (true) {
            int c = 2 * i + 1;
            if (c >= hn) break;
            if (c + 1 < hn && f[heap[c + 1]] < f[heap[c]]) c++;
            if (f[heap[c]] >= f[v]) break;
            heap[i] = heap[c]; heapAt[heap[i]] = i; i = c;
        }
        heap[i] = v; heapAt[v] = i;
    }

    private boolean inside;
    private boolean on(int x, int y, int z) { for (int[] q : o.off) if (x >= q[0] && x <= q[3] && z >= q[2] && z <= q[5] && y >= q[1] && y <= q[4] + 1) return !w.info(x, y - 1, z).id.equals("minecraft:stone_bricks"); return false; } // a platform of stone bricks is there to be walked on
    private void start() { digs.clear(); guessed = false; }
    private double rim;
    /** On how many sides it goes down eight blocks or more. */
    private int drops(int x, int y, int z) {
        int n = 0;
        for (int k = 0; k < 4; k++) {
            int a = x + (k == 0 ? 1 : k == 1 ? -1 : 0), c = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
            boolean open = true;
            for (int d = -1; d <= 8 && open; d++) { int q = w.cell(a, y - d, c); if (q == 0) { open = d > 3; break; } Cells.Info i = w.cells().info(q); if (i.height > 0 || i.is(Cells.WATER)) open = false; }
            if (open) n++;
        }
        return n;
    }
    /** I stand in the middle of a machine. Out of there comes first, on a stone if there is no other way: it is cleared out again before the machine is started. */
    private boolean fell;
    private void relax(int x, int y, int z, Kind k, double cost) {
        if (!(cost < 1e6)) return;
        if (y < -64 || y > o.maxY) return;
        if (guessed) cost += o.unknownCost;
        cost += extras(x, y, z) + rim;
        // diving is a last resort, and never for longer than a few seconds
        int down = wet(w.info(x, y + 1, z)) ? deep[cur] + 1 : 0;
        if (down > o.dive) return;
        if (down > 0) cost += o.dive > 11 ? 7 : 25; // who can swim gets through it twice as fast as he digs
        if (!o.off.isEmpty() && !inside && on(x, y, z)) return;
        // not one stone of mine goes into a machine: it stands in the way of what has to run or flow there
        if ((k == Kind.PILLAR || k == Kind.BRIDGE) && o.care != null && o.care.inTheWay(x, y - 1, z) > 0) { if (!fell || k != Kind.PILLAR) return; cost += 400; }
        double ng = g[cur] + cost;
        long p = P.pack(x, y, z);
        int i = at.get(p);
        if (i < 0) {
            if (n == pos.length) grow();
            i = n++;
            pos[i] = p;
            at.put(p, i);
            g[i] = NO;
            heapAt[i] = -1;
        }
        if (ng >= g[i] - 1e-6) return;
        g[i] = ng;
        f[i] = ng + goal.h(x, y, z) * o.greed;
        par[i] = cur;
        deep[i] = (byte) down;
        how[i] = new Step(x, y, z, k, digs.toLongArray(), guessed);
        if (heapAt[i] < 0) { heap[hn] = i; heapAt[i] = hn++; }
        up(heapAt[i]);
    }

    public Result find(int sx, int sy, int sz, Goal goal) {
        this.goal = goal;
        at.defaultReturnValue(-1);
        Result res = new Result();
        fell = o.care != null && o.care.inTheWay(sx, sy, sz) >= Care.MACHINE;
        inside = on(sx, sy, sz); // already up there: any way down will do
        pos[0] = P.pack(sx, sy, sz);
        at.put(pos[0], 0);
        par[0] = -1;
        deep[0] = (byte) Math.min(o.dive, o.deep);
        n = 1;
        f[0] = goal.h(sx, sy, sz);
        heap[0] = 0; hn = 1;
        // best partial path at three levels of impatience
        double here = f[0];
        for (double[] q : o.ends) { double q2 = Math.abs(q[0] - sx) + Math.abs(q[1] - sy) + Math.abs(q[2] - sz); if (q2 < 9) here += q[3] * (1 - q2 / 9); }
        double[] pat = {0.15, 0.05, 0.01}, bs = {here, here, here};
        int[] best = new int[3];
        int end = -1, count = 0;
        double endCost = NO;
        long stop = System.currentTimeMillis() + o.maxMillis;
        while (hn > 0) {
            cur = heap[0];
            heapAt[cur] = -1;
            int l = heap[--hn];
            if (hn > 0) { heap[0] = l; heapAt[l] = 0; down(0); }
            int x = P.x(pos[cur]), y = P.y(pos[cur]), z = P.z(pos[cur]);
            if (end >= 0 && f[cur] >= endCost) break;
            if (goal.done(x, y, z)) {
                double c = g[cur] + goal.extra(x, y, z);
                if (c < endCost) { endCost = c; end = cur; }
                if (!goal.soft()) break;
            }
            double hh = goal.h(x, y, z);
            if (!o.ends.isEmpty()) for (double[] q : o.ends) { double q2 = Math.abs(q[0] - x) + Math.abs(q[1] - y) + Math.abs(q[2] - z); if (q2 < 9) hh += q[3] * (1 - q2 / 9); }
            for (int i = 0; i < 3; i++) { double score = hh + g[cur] * pat[i]; if (score < bs[i] - 1e-9 && deep[cur] == 0) { /* half a way must not end under water */ bs[i] = score; best[i] = cur; } }
            if (++count > o.maxNodes || (count & 255) == 0 && System.currentTimeMillis() > stop) break;
            rim = o.ledge > 0 && count > 1 ? o.ledge * drops(x, y, z) : 0;
            expand(x, y, z);
        }
        res.visited = count;
        res.reached = end >= 0;
        int e = end;
        for (int i = 0; i < 3 && e < 0; i++) { double d = P.dist(pos[best[i]], sx + 0.5, sy + 0.5, sz + 0.5); if (d > 2.5 || i == 2) e = best[i]; }
        res.cost = g[e];
        for (; e > 0; e = par[e]) res.steps.add(how[e]);
        Collections.reverse(res.steps);
        return res;
    }

    /** Can feet rest here? 1 yes, 0 unknown (assume so), -1 no. */
    private int floor(int x, int y, int z) {
        Cells.Info at = w.info(x, y, z);
        if (low(at)) return 1;
        int c = w.cell(x, y - 1, z);
        if (c == 0) return 0;
        Cells.Info b = w.cells().info(c);
        if (b.is(Cells.HURT | Cells.LAVA | Cells.DOOR)) return -1;
        return b.height > 0.5626f && b.height <= 1.001f ? 1 : -1;
    }

    /** How high a jump from standing gets the feet, with a little to spare. */
    static final double JUMP = 1.2;
    /** Height of the feet in this cell. The search counts in whole cells, a body does not: slabs, paths, soul sand and modded shapes are all in between. */
    private double feetY(int x, int y, int z) {
        Cells.Info at = w.info(x, y, z);
        if (low(at)) return y + at.height;
        double h = w.info(x, y - 1, z).height;
        return h > 0.5626f && h < 1 ? y - 1 + h : y;
    }
    /** The block under this cell sticks up into it: fences, walls, and whatever else is taller than one block. */
    private boolean poked(int x, int y, int z) { return w.info(x, y - 1, z).height > 1.001f && !w.info(x, y - 1, z).is(Cells.DOOR); }

    private void expand(int x, int y, int z) {
        double feet = feetY(x, y, z);
        Cells.Info here = w.info(x, y, z), under = w.info(x, y - 1, z);
        boolean swim = wet(here) || wet(under) && under.height <= 0 && floor(x, y, z) < 0, climb = here.is(Cells.CLIMB);
        boolean grounded = floor(x, y, z) >= 0 || swim || climb || (cur != 0 && how[cur] != null && how[cur].place) || cur == 0;
        boolean headRoom = false;
        start();
        double up2 = clear(x, y + 2, z);
        LongArrayList upDig = new LongArrayList(digs);
        boolean upGuess = guessed;
        if (up2 < NO) headRoom = true;
        for (int i = 0; i < 4; i++) {
            int dx = i == 0 ? 1 : i == 1 ? -1 : 0, dz = i == 2 ? 1 : i == 3 ? -1 : 0, nx = x + dx, nz = z + dz;
            // level
            start();
            double c = poked(nx, y, nz) ? NO : clear(nx, y + 1, nz);
            // feet on a slab need more room over the head than feet on the floor
            if (c < NO && Math.max(feet, low(w.info(nx, y, nz)) ? feetY(nx, y, nz) : y) > y + 0.2) { c += clear(nx, y + 2, nz) + up2; digs.addAll(upDig); }
            if (c < NO) {
                double c2 = clearFeet(nx, y, nz);
                if (c2 < NO) {
                    Cells.Info d = w.info(nx, y, nz);
                    int fl = floor(nx, y, nz);
                    if (wet(d)) relax(nx, y, nz, Kind.SWIM, 9 + c + c2);
                    else if (fl >= 0) { if (fl == 0) guessed = true; relax(nx, y, nz, Kind.WALK, 4 + c + c2 + (w.info(nx, y - 1, nz).is(Cells.SLOW) ? 5 : 0)); }
                    else if (d.is(Cells.CLIMB)) relax(nx, y, nz, Kind.CLIMB, 6 + c + c2);
                    else {
                        // drop, one or more
                        fall(x, y, z, nx, nz, c + c2);
                        if (grounded && !swim) {
                            if (headRoom && upDig.isEmpty() && c + c2 == 0) gap(x, y, z, dx, dz);
                            if (o.place && !theirs(nx, nz) && o.blocks > 0 && digs.isEmpty() && (w.info(x, y - 1, z).is(Cells.FULL) || w.info(x, y - 1, z).height <= 0)) relax(nx, y, nz, Kind.BRIDGE, 32 + c + c2);
                        }
                    }
                }
            }
            // cut a stair down
            if (o.dig && grounded && !swim) {
                start();
                Cells.Info t = w.info(nx, y - 1, nz);
                boolean rock = w.known(nx, y - 1, nz) ? t.height > 0.5626f : o.unknownIsRock;
                if (rock) {
                    double a1 = clear(nx, y + 1, nz), a2 = a1 < NO ? clear(nx, y, nz) : NO, a3 = a2 < NO ? clear(nx, y - 1, nz) : NO;
                    int fl = a3 < NO ? floor(nx, y - 1, nz) : -1;
                    if (fl >= 0) { if (fl == 0) guessed = true; relax(nx, y - 1, nz, Kind.DROP, 7 + a1 + a2 + a3); }
                }
            }
            // up one
            if (headRoom && grounded) {
                start();
                digs.addAll(upDig);
                guessed = upGuess;
                double a = clear(nx, y + 2, nz);
                double b = a < NO ? clearFeet(nx, y + 1, nz) : NO;
                int fl = b < NO ? floor(nx, y + 1, nz) : -1;
                Cells.Info base = w.info(nx, y, nz);
                if (fl >= 0 && !swim && !climb && low(w.info(nx, y + 1, nz))) {
                    if (feetY(nx, y + 1, nz) - feet > JUMP) b += base.height > 0.5626f ? digCost(nx, y + 1, nz, w.info(nx, y + 1, nz)) : NO; // too high with that on top
                    else if (w.info(nx, y + 1, nz).height > 0.2f) b += clear(nx, y + 3, nz);
                }
                if (fl >= 0 && !swim && !climb && (b == NO || (digs.contains(P.pack(nx, y + 1, nz)) ? y + base.height : feetY(nx, y + 1, nz)) - feet > JUMP)) fl = -1;
                if (fl >= 0 && base.height <= 1.001f && (fl > 0 || !base.is(Cells.GRAVITY))) {
                    if (fl == 0) guessed = true;
                    boolean easy = base.is(Cells.STAIR) || low(here);
                    relax(nx, y + 1, nz, Kind.UP, (easy ? 5 : 8.5) + up2 + a + b);
                } else if (b < NO && wet(w.info(nx, y + 1, nz))) relax(nx, y + 1, nz, Kind.SWIM, 10 + up2 + a + b);
            }
        }
        // diagonals: only through fully open corners
        if (!swim) for (int i = 0; i < 4; i++) {
            int dx = (i & 1) == 0 ? 1 : -1, dz = (i & 2) == 0 ? 1 : -1;
            if (!free2(x + dx, y, z) || !free2(x, y, z + dz) || !free2(x + dx, y, z + dz)) continue;
            // a step up under a low ceiling, at either end or on the corner between: the head does not fit
            if (Math.max(feet, low(w.info(x + dx, y, z + dz)) ? feetY(x + dx, y, z + dz) : y) > y + 0.2 && !(open(w.info(x, y + 2, z)) && open(w.info(x + dx, y + 2, z)) && open(w.info(x, y + 2, z + dz)) && open(w.info(x + dx, y + 2, z + dz)))) continue;
            if (o.unknownIsRock && !(w.known(x + dx, y, z) && w.known(x, y, z + dz) && w.known(x + dx, y, z + dz) && w.known(x + dx, y + 1, z + dz))) continue;
            start();
            clear(x + dx, y, z + dz);
            int fl = floor(x + dx, y, z + dz);
            if (fl >= 0 && !wet(w.info(x + dx, y, z + dz))) { if (fl == 0) guessed = true; relax(x + dx, y, z + dz, Kind.WALK, 5.7); }
            else if (fl < 0 && w.known(x + dx, y - 1, z + dz) && open(w.info(x + dx, y - 1, z + dz)) && floor(x + dx, y - 1, z + dz) == 1
                    && !wet(w.info(x + dx, y - 1, z + dz))) relax(x + dx, y - 1, z + dz, Kind.DROP, 7);
        }
        // straight up and down
        if (swim || climb) {
            if (up2 < NO && open(w.info(x, y + 1, z)) && (wet(w.info(x, y + 1, z)) || climb)) {
                start(); digs.addAll(upDig); guessed = upGuess;
                relax(x, y + 1, z, climb ? Kind.CLIMB : Kind.SWIM, (climb ? 9 : 8) + up2);
            }
        }
        if (under.is(Cells.CLIMB) || wet(under)) {
            start();
            relax(x, y - 1, z, under.is(Cells.CLIMB) ? Kind.CLIMB : Kind.SWIM, 8);
        }
        if (o.place && (o.blocks > 0 || o.loose) && grounded && !swim && headRoom && here.height <= 0 && floor(x, y, z) >= 0 || cur != 0 && how[cur] != null && how[cur].kind == Kind.PILLAR && up2 < NO && o.place) {
            start(); digs.addAll(upDig); guessed = upGuess;
            // the Nether: whatever is over my head may be holding up lava. Up through rock on stairs, never straight
            if (!theirs(x, z) && !(o.lavaSea && up2 > 0)) relax(x, y + 1, z, Kind.PILLAR, 28 + o.lift + up2);
        }
        // straight down only onto something known to be solid: people do not dig blind under their feet
        if (o.dig && under.height > 0 && w.info(x, y - 2, z).height >= 1 && w.info(x, y - 2, z).height <= 1.001f) {
            start();
            double c = digCost(x, y - 1, z, under);
            if (c < NO) relax(x, y - 1, z, Kind.DROP, 14 + c);
        }
    }
    private boolean free2(int x, int y, int z) {
        Cells.Info a = w.info(x, y, z), b = w.info(x, y + 1, z);
        return (open(a) || low(a)) && open(b) && !poked(x, y, z) && (!low(a) || a.height <= 0.2f || open(w.info(x, y + 2, z))) && !a.is(Cells.DOOR | Cells.SLOW) && !b.is(Cells.DOOR | Cells.SLOW);
    }

    /** Deep water, or wide water whose bottom does not show: a jump into it does not hurt. */
    static boolean lake(Remembered w, int x, int y, int z) {
        if (w.known(x, y - 1, z)) return wet(w.info(x, y - 1, z));
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) if (Math.abs(dx) + Math.abs(dz) == 1 && !wet(w.info(x + dx, y, z + dz))) return false;
        int n = 0;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) if (wet(w.info(x + dx, y, z + dz))) n++;
        return n >= 25;
    }
    private void fall(int x, int y, int z, int nx, int nz, double base) {
        double c = base;
        for (int d = 1; d <= 24; d++) {
            int ny = y - d;
            Cells.Info i = w.info(nx, ny, nz);
            if (wet(i)) {
                // a jump into the water only where it is known to be deep; a puddle at the bottom of a shaft catches nobody
                String l = i.prop("level");
                boolean still = l.isEmpty() || l.equals("0");
                if (d <= 3 || d <= 14 && still && lake(w, nx, ny, nz)) relax(nx, ny, nz, Kind.DROP, 5 + c + d * 1.5 + (d > 3 ? 40 : 0));
                return;
            }
            if (!open(i) && !low(i)) return;
            if (!w.known(nx, ny, nz)) { guessed = true; if (d > 1) return; }
            int fl = floor(nx, ny, nz);
            if (fl >= 0) {
                if (d > 3 && fl == 0) return;
                if (fl == 0) { guessed = true; c += 25; } // a hole with no visible bottom
                if (d <= o.maxFall) relax(nx, ny, nz, Kind.DROP, 4 + c + d * 2.0 + (d > 3 ? (d - 3) * 30 : 0));
                return;
            }
            if (i.is(Cells.CLIMB)) { relax(nx, ny, nz, Kind.CLIMB, 6 + c + d * 2); return; }
        }
    }

    private void gap(int x, int y, int z, int dx, int dz) {
        int nx = x + 2 * dx, nz = z + 2 * dz;
        if (!w.known(x + dx, y + 2, z + dz) || !open(w.info(x + dx, y + 2, z + dz))) return;
        if (poked(x + dx, y, z + dz) || feetY(nx, y, nz) - feetY(x, y, z) > 0.6) return; // a running jump over a gap has little height left at the far side
        if (!free2(nx, y, nz) || !open(w.info(nx, y + 2, nz)) || floor(nx, y, nz) != 1 || wet(w.info(nx, y, nz))) return;
        start();
        // over a chasm only when there is no other way at all
        int d = 1; while (d <= 7 && w.known(x + dx, y - d, z + dz) && floor(x + dx, y - d, z + dz) < 0 && !w.info(x + dx, y - d, z + dz).is(Cells.LAVA)) d++;
        relax(nx, y, nz, Kind.GAP, d > 6 || !w.known(x + dx, y - d, z + dz) || w.info(x + dx, y - d, z + dz).is(Cells.LAVA) ? 160 : 16);
    }

    // --- smoothing --------------------------------------------------------------------------------

    /** Can a body walk in a straight line between two points on the same level? */
    public static boolean straight(Remembered w, double ax, double az, double bx, double bz, int y) {
        double dx = bx - ax, dz = bz - az, l = Math.hypot(dx, dz);
        int n = Math.max(1, (int) Math.ceil(l / 0.2));
        double base = Double.NaN;
        for (int i = 0; i <= n; i++) {
            double px = ax + dx * i / n, pz = az + dz * i / n;
            for (int c = 0; c < 4; c++) {
                int x = P.floor(px + ((c & 1) == 0 ? 0.34 : -0.34)), z = P.floor(pz + ((c & 2) == 0 ? 0.34 : -0.34));
                Cells.Info f = w.info(x, y, z);
                if (!w.known(x, y, z) || f.is(Cells.DOOR | Cells.SLOW | Cells.WATER) || w.info(x, y + 1, z).is(Cells.DOOR)) return false;
                double fy = floorY(w, x, y, z);
                if (Double.isNaN(fy)) return false;
                if (!Double.isNaN(base) && Math.abs(fy - base) > 0.56) return false;
                base = fy;
            }
        }
        return true;
    }
}
