package factorybot.core;

import java.util.*;
import java.util.function.Predicate;

/** Hand skills shared by tasks: mining, placing, eating, clicking on blocks. */
public final class Hands {
    private final Brain b;
    private long cool;
    Hands(Brain b) { this.b = b; }

    // --- mining rhythm: know when the block will go, and have the next one lined up
    private long on = Long.MIN_VALUE, lastMine;
    private int held, lastCracks, inTheWay;
    private double total, lead = 4, standX, standZ;
    private double standY;
    private boolean sink;
    /** The point on the block we settled on. Kept until the block is gone or the point stops working. */
    private double[] spot;
    private boolean leaning;
    private int off;
    private double done;
    private long doneAt, grown;
    /** Ticks since the block we are at last got any further. Only this says that digging does not work, never a guess at how long it should take. */
    long idle() { return b.tick - lastMine > 10 ? 0 : b.tick - grown; }
    /** Digging right now. */
    boolean busy() { return b.tick - lastMine <= 3; }
    boolean gaining() { return busy() && b.tick - grown < 45; }
    /** Set while the last logs of a tree can only be had through its leaves. */
    boolean throughLeaves;

    private static final java.util.regex.Pattern POST = java.util.regex.Pattern.compile("(bamboo|pointed_dripstone|.*_fence|.*chain|.*_rod|.*_bars|.*_pane|.*_wall|torch|soul_torch|scaffolding)");
    private static final java.util.regex.Pattern FLOWER = java.util.regex.Pattern.compile("(dandelion|poppy|blue_orchid|allium|azure_bluet|.*_tulip|oxeye_daisy|cornflower|lily_of_the_valley|wither_rose|torchflower)");
    /** Thin things do not fill their block, and bamboo and flowers stand a little off the middle: where the stem really is. Null for a whole block. */
    private long pointAt = Long.MIN_VALUE, pointT; private int pointF; private double[] point; private double pex, pey, pez;
    /** For how many ticks running nothing of the wanted block could be hit from here, whatever its shape. */
    int hidden;
    /**
     * A point of this very block, whatever its size and shape, that the crosshair lands on from where I stand.
     * @param face the side that has to be hit, or -1 for any
     * @return null when nothing of it can be hit from here, or when the shape is not known (then hidden stays 0)
     */
    double[] point(int x, int y, int z, int face) {
        Avatar a = b.me;
        long p = P.pack(x, y, z);
        boolean same = p == pointAt && face == pointF && b.tick - pointT <= 3;
        if (same && pointT == b.tick) return point;
        double ex = a.x(), ey = a.eyeY(), ez = a.z();
        boolean stood = Math.abs(ex - pex) + Math.abs(ey - pey) + Math.abs(ez - pez) < 0.02;
        if (!same) hidden = 0;
        pointT = b.tick;
        // the hand does not wander while the old point is still good
        if (same && point != null && hits(a.trace(point[0], point[1], point[2]), x, y, z, face)) { hidden = 0; return point; }
        if (same && point == null && stood && hidden > 0 && b.tick % 5 != 0) { hidden++; return null; }
        pointAt = p; pointF = face; pex = ex; pey = ey; pez = ez; point = null;
        double[][] bs = a.boxes(x, y, z);
        if (bs == null || bs.length == 0) { hidden = 0; return null; }
        java.util.List<double[]> l = new java.util.ArrayList<>();
        double reach = a.reach() - 0.05;
        int n = 0;
        for (double[] q : bs) {
            if (n++ > 23) break;
            for (int f = 0; f < 6; f++) {
                if (face >= 0 && f != face) continue;
                int[] d = Avatar.FACE[f];
                int ax = d[0] != 0 ? 0 : d[1] != 0 ? 1 : 2, u = ax == 0 ? 2 : 0, v = ax == 1 ? 2 : 1;
                double at = d[ax] > 0 ? q[ax + 3] : q[ax], eye = ax == 0 ? ex : ax == 1 ? ey : ez;
                if ((eye - at) * d[ax] <= 0.01) continue; // that side looks away from me
                double su = q[u + 3] - q[u], sv = q[v + 3] - q[v];
                if (su < 0.01 || sv < 0.01) continue;
                for (double i : SPREAD) for (double k : SPREAD) {
                    double[] c = new double[4];
                    c[ax] = at; c[u] = q[u] + su * i; c[v] = q[v] + sv * k;
                    double far = Math.sqrt((c[0] - ex) * (c[0] - ex) + (c[1] - ey) * (c[1] - ey) + (c[2] - ez) * (c[2] - ez));
                    if (far > reach) continue;
                    // well inside a big side rather than on the rim of a small one
                    c[3] = far - Math.min(0.5, Math.min(su, sv)) + (Math.abs(i - 0.5) + Math.abs(k - 0.5)) * 0.8;
                    l.add(c);
                }
            }
        }
        l.sort(java.util.Comparator.comparingDouble(c -> c[3]));
        n = 0;
        for (double[] c : l) { if (n++ > 90) break; if (hits(a.trace(c[0], c[1], c[2]), x, y, z, face)) { hidden = 0; return point = c; } }
        hidden++;
        return null;
    }
    private static final double[] SPREAD = {0.5, 0.25, 0.75, 0.08, 0.92};
    private static boolean hits(Avatar.Cross c, int x, int y, int z, int face) { return c != null && c.block() && c.x() == x && c.y() == y && c.z() == z && (face < 0 || c.face() == face); }
    static double[] stem(Cells.Info i, int x, int y, int z) {
        String p = Names.path(i.id);
        boolean flower = FLOWER.matcher(p).matches();
        if (!flower && !POST.matcher(p).matches()) return null;
        double ox = 0, oz = 0, most = p.equals("pointed_dripstone") ? 0.125 : 0.25;
        if (flower || p.equals("bamboo") || p.equals("pointed_dripstone")) {
            // the game shifts them by a number made from the place
            long s = (long) (x * 3129871) ^ (long) z * 116129781L;
            s = s * s * 42317861L + s * 11L >> 16;
            ox = Math.max(-most, Math.min(most, ((s & 15L) / 15.0 - 0.5) * 0.5));
            oz = Math.max(-most, Math.min(most, ((s >> 8 & 15L) / 15.0 - 0.5) * 0.5));
        }
        return new double[] {x + 0.5 + ox, y + (flower ? 0.3 : 0.5), z + 0.5 + oz};
    }
    private long told = -1000;
    public void mine(Out out, int x, int y, int z) { mine(out, x, y, z, Long.MIN_VALUE); }

    /** Ticks until the current block breaks: tool and hardness first, then corrected by how fast the cracks grow. */
    /** For this tick this very tool and no other, a hammer for one. */
    void with(int slot) { with = slot; withT = b.tick; }
    private int with; private long withT = -1;
    double remaining() { return total - held; }

    private long sandAt = Long.MIN_VALUE, sandOff; private double sandGone;
    private final java.util.Map<Long, Long> sandy = new java.util.HashMap<>();
    /** Columns where the trick with the torch came to nothing, and until when I leave it. */
    private final java.util.Map<Long, Long> sandOffs = new java.util.HashMap<>();
    void sandNot(int x, int z) { if (sandOffs.size() > 200) sandOffs.clear(); sandOffs.put(P.pack(x, 0, z), b.tick + 6000); }
    /** Is more of it coming down than I want to dig? Then the trick with the torch. */
    private boolean sand(long me, int x, int y, int z) {
        boolean loose = Sand.loose(b, x, y, z);
        double q = b.me.progress(x, y, z);
        long ago = b.tick - sandy.getOrDefault(me, -9999L);
        boolean again = loose && (ago > 3 && ago < 100 || me == sandAt && q >= 0 && q < sandGone - 0.4);
        if (loose) { if (sandy.size() > 60) sandy.clear(); sandy.put(me, b.tick); sandAt = me; sandGone = q; }
        if (b.tick < sandOff || sandOffs.getOrDefault(P.pack(x, 0, z), 0L) > b.tick || b.minding() || b.hasTask("torch_trick") || !again && !Sand.loose(b, x, y + 1, z)) return false;
        while (y > b.me.footY() && Sand.loose(b, x, y - 1, z)) y--; // from the lowest one
        if (!Sand.worth(b, x, y, z, again)) return false;
        sandOff = b.tick + 40;
        b.push(new Sand(b, x, y, z).within(30), "it comes down from above");
        return true;
    }

    /**
     * Look at a block and hold attack once it is really under the crosshair.
     * @param next the block we mean to take after this one, already seen, or MIN_VALUE
     */
    public void mine(Out out, int x, int y, int z, long next) {
        if (b.sited(x, y, z)) { if (b.tick - told > 400) b.log("that is part of his building, I leave it: " + b.mem.info(x, y, z).id + " at " + x + " " + y + " " + z); told = b.tick; return; }
        Avatar a = b.me;
        int cell = b.mem.cell(x, y, z);
        long me = P.pack(x, y, z);
        if (sand(me, x, y, z)) return;
        if (me != on && held > 0 && b.me.dimension().equals("minecraft:the_nether") && b.mem.known(P.x(on), P.y(on), P.z(on)) && b.mem.info(P.x(on), P.y(on), P.z(on)).height <= 0) b.burrow.dug(on);
        if (me != on || b.tick - lastMine > 10) { on = me; held = 0; lastCracks = 0; lead = 3 + b.rnd.nextInt(4); total = Double.NaN; spot = null; leaning = false; off = 0; grown = b.tick; done = 0; doneAt = 0; }
        lastMine = b.tick;
        if (held == 0) { standX = a.x(); standZ = a.z(); standY = a.y(); sink = false; }
        if (a.inWater() && !a.onGround() && !a.climbing()) {
            // tread water: stay at this height until the block is through
            if (sink) { out.sneak = true; out.jump = false; }
            else if (held > 0) { if (a.y() < standY - 0.05) out.jump = true; else if (a.y() > standY + 0.25 && !a.eyesInWater()) out.sneak = false; }
            else if (y >= P.floor(a.y())) out.jump = true;
        }
        else if (a.inWater() && Math.hypot(standX - a.x(), standZ - a.z()) > 0.12) out.move(a, standX - a.x(), standZ - a.z()); // the water pushes: lean against it
        int tool = withT == b.tick ? with : b.bag.toolFor(cell);
        if (Double.isNaN(total)) total = a.digTicks(cell, tool);
        if (spot == null || off > 5) {
            double[] q = Goal.aim(b.mem, a.x(), a.eyeY(), a.z(), x, y, z, a.reach(), throughLeaves, Long.MIN_VALUE);
            leaning &= q != null;
            double[] thin = stem(b.mem.info(x, y, z), x, y, z);
            spot = thin != null ? thin : q == null ? new double[] {x + 0.5, y + 0.5, z + 0.5} : q;
            double[] real = point(x, y, z, -1);
            if (real != null && (off > 5 || thin != null || q == null || !hits(a.trace(q[0], q[1], q[2]), x, y, z, -1))) spot = real;
            off = 0;
        }
        if (!leaning && stem(b.mem.info(x, y, z), x, y, z) == null && next != Long.MIN_VALUE && held > 0 && remaining() <= lead) { leaning = true; spot = lean(spot, x, y, z, next); }
        double[] p = spot;
        out.lookAt(a, p[0], p[1], p[2]);
        out.precise = true;
        out.planned = true;
        b.attend(x + 0.5, y + 0.5, z + 0.5);
        if (tool >= 0) { if (!b.bag.holdSlot(tool)) return; }
        else if (b.bag.held().spent()) {
            for (int s = 0; s < 9; s++) if (a.bag().get(s).maxDamage == 0) { b.bag.holdSlot(s); return; }
            return; // do not break the last bit of a good tool
        }
        if (held == 0 && perch(out, x, y, z)) return;
        Avatar.Cross c = a.cross();
        if (c == null || !c.block()) { off++; return; }
        if (c.x() == x && c.y() == y && c.z() == z) {
            out.attackHold = true;
            off = 0;
            inTheWay = 0;
            held++;
            if (held == 1) {
                expect = a.digTicks(b.mem.cell(x, y, z), a.selected()); began = b.tick;
                b.opened.put(me, b.tick);
                // sand slides down and stone grows back beside lava and water all by themselves
                Cells.Info w = b.mem.info(x, y, z);
                boolean grows = w.is(Cells.GRAVITY | Cells.CROP) || w.id.endsWith("obsidian");
                for (int[] d : Avatar.FACE) grows |= b.mem.info(x + d[0], y + d[1], z + d[2]).is(Cells.LAVA | Cells.WATER | Cells.GRAVITY);
                if (!grows) mark(x, y, z, false);
            }
            // go by the block itself: how much of it is gone, whatever slows the hand down
            double q = a.progress(x, y, z);
            int k = a.cracks();
            if (q >= 0) {
                if (q > done + 1e-6) { grown = b.tick; if (q > 0.12) { double rate = (q - done) / Math.max(1, b.tick - doneAt); if (doneAt > 0 && b.tick - doneAt <= 2 && rate > 0) total = held + (1 - q) / rate; } }
                if (q != done) doneAt = b.tick;
                done = q;
            } else if (k > lastCracks) { grown = b.tick; lastCracks = k; if (k >= 2) total = held * 10.0 / k; }
            // hanging in the water every blow is five times weaker: down to the ground first, if there is any close by
            if (a.inWater() && !a.onGround() && !a.climbing() && total - held > 25 && y <= a.eyeY() + 1.2) {
                int fx = P.floor(a.x()), fy = P.floor(a.y()), fz = P.floor(a.z());
                // only when it can still be reached from down there, or it sinks away from its own work
                if (a.air() > a.maxAir() / 2 && y < a.eyeY()) for (int d = 1; d <= 3; d++) if (b.mem.info(fx, fy - d, fz).height > 0) { double drop = a.y() - (fy - d + 1); if (Math.sqrt((x + 0.5 - a.x()) * (x + 0.5 - a.x()) + (y + 0.5 - a.eyeY() + drop) * (y + 0.5 - a.eyeY() + drop) + (z + 0.5 - a.z()) * (z + 0.5 - a.z())) < a.reach() - 0.7 && y + 0.9 > fy - d + 1) { sink = true; } break; }
            }
            return;
        }
        off++;
        Cells.Info i = b.mem.info(c.x(), c.y(), c.z());
        // a torch or a flower between us and the block: give it a moment, then knock it out
        boolean trifle = i.hardness == 0 && i.height <= 0 && !i.is(Cells.CROP);
        if (trifle && i.is(Cells.LIGHT) && !Frost.keeps(b, c.x(), c.y(), c.z()) && ++inTheWay > 12) { out.attackHold = true; return; }
        if (snow(i)) { out.attackHold = true; return; } // it lies on top of everything here and is gone in a moment
        if (throughLeaves && i.is(Cells.LEAVES) || i.hardness == 0 && i.height <= 0 && !i.is(Cells.CROP | Cells.LIGHT)) out.attackHold = true;
    }

    private long perchFor = Long.MIN_VALUE;
    private int perchTicks;
    private long perchOff;
    /** Swimming at the top: a block under the feet to stand on, head in the air, and the work goes five times as fast. True while busy with it. */
    boolean perch(Out out, int x, int y, int z) {
        Avatar a = b.me;
        if (!a.inWater() || a.onGround() || a.climbing()) return false;
        long t = P.pack(x, y, z);
        if (t != perchFor) { perchFor = t; perchTicks = 0; }
        if (b.tick < perchOff || b.bag.countBuilding() == 0) return false;
        if (perchTicks > 200) { perchOff = b.tick + 600; perchTicks = 0; return false; } // it does not work in a tight place like this
        int fx = P.floor(a.x()), fy = a.footY(), fz = P.floor(a.z());
        // where the water ends above me; under a ceiling there is no such place and the way out matters more
        int top = fy;
        while (top < fy + 9 && PathSearch.wet(b.mem.info(fx, top + 1, fz))) top++;
        if (!PathSearch.wet(b.mem.info(fx, top, fz)) || !b.mem.known(fx, top + 1, fz) || !b.mem.info(fx, top + 1, fz).is(Cells.AIR)) return false;
        double flat = Math.hypot(x + 0.5 - a.x(), z + 0.5 - a.z());
        // as high as the arm allows: with the head out when it can be, a little under when the work lies deeper
        int l = top;
        while (l > top - 4 && Math.hypot(Math.min(flat, 1.2), l + 1.62 - y - 0.5) > a.reach() - 0.7) l--;
        if (Math.hypot(Math.min(flat, 1.2), l + 1.62 - y - 0.5) > a.reach() - 0.5) return false;
        int by = l - 1;
        if (fx == x && by == y && fz == z || b.foreign(fx, fz)) return false;
        if (!PathSearch.wet(b.mem.info(fx, by, fz))) { // there is something to stand on already: down onto it
            if (b.mem.info(fx, by, fz).height <= 0) return false;
            perchTicks++;
            out.jump = false;
            out.sneak = a.y() > l + 0.1;
            return true;
        }
        perchTicks++;
        if (a.y() < l + 0.08) out.jump = true; else { out.jump = false; if (a.y() > l + 0.45) out.sneak = true; }
        if (support(fx, by, fz, false) == null) {
            // nothing to put it against out here: over to the thing I am after, there is always a wall beside it
            if (Math.abs(a.y() - l) < 1.2 && (flat > 6 || flat < 0.9)) return false;
            if (flat > 0.9) out.move(a, x + 0.5 - a.x(), z + 0.5 - a.z());
            return true;
        }
        if (a.y() > l - 0.1) place(out, fx, by, fz, i -> i.building, false);
        return true;
    }

    /** Slide the aim over the face of this block towards the next one, but never off it: that would lose the progress. */
    private double[] lean(double[] p, int x, int y, int z, long next) {
        Avatar a = b.me;
        double[] n = Goal.aim(b.mem, a.x(), a.eyeY(), a.z(), P.x(next), P.y(next), P.z(next), a.reach() + 0.5, throughLeaves, P.pack(x, y, z));
        if (n == null) return p;
        double ex = a.x(), ey = a.eyeY(), ez = a.z();
        // where the line to the next target crosses the plane of the face we are working on, kept inside the outline
        int axis = Math.abs(p[0] - x - 0.02) < 1e-6 || Math.abs(p[0] - x - 0.98) < 1e-6 ? 0 : Math.abs(p[2] - z - 0.02) < 1e-6 || Math.abs(p[2] - z - 0.98) < 1e-6 ? 2 : 1;
        double[] eye = {ex, ey, ez}, lo = {x, y, z}, r = new double[3];
        double d = n[axis] - eye[axis];
        double t = Math.abs(d) < 1e-6 ? 1 : Math.max(0, Math.min(1, (p[axis] - eye[axis]) / d));
        for (int i = 0; i < 3; i++) r[i] = i == axis ? p[i] : Math.max(lo[i] + 0.2, Math.min(lo[i] + 0.8, eye[i] + (n[i] - eye[i]) * t));
        return r;
    }

    static boolean vine(Cells.Info i) { return i.id.contains("vine") && i.height <= 0; }
    /** Cut a vine: it is a thin thing on one side of its cell, so that is where to look. */
    void cut(Out out, int x, int y, int z) {
        Avatar a = b.me;
        Cells.Info i = b.mem.info(x, y, z);
        double[][] at = {{0, 0, -0.46}, {0, 0, 0.46}, {0.46, 0, 0}, {-0.46, 0, 0}, {0, 0.46, 0}};
        String[] side = {"north", "south", "east", "west", "up"};
        double[] p = {0, 0, 0};
        for (int k = 0; k < 5; k++) if (i.prop(side[k]).equals("true")) p = at[k];
        out.lookAt(a, x + 0.5 + p[0], y + 0.5 + p[1], z + 0.5 + p[2]);
        out.precise = true; out.urgent = true;
        Avatar.Cross c = a.cross();
        if (c != null && c.block() && vine(b.mem.info(c.x(), c.y(), c.z()))) out.attackHold = true;
    }
    /** Flowers, grass, webs, snow and the like: gone with one hit, and nobody's work. */
    static boolean snow(Cells.Info i) { return i.id.endsWith(":snow") && i.height < 0.95f || i.height <= 0.1f && !i.is(Cells.CROP) && VEIL.matcher(i.id).find(); }
    /** Thin things that hang or lie in front of the block I mean. */
    private static final java.util.regex.Pattern VEIL = java.util.regex.Pattern.compile("(vine|vines|vines_plant|glow_lichen|hanging_roots|moss_carpet|lily_pad|sculk_vein|roots|_moss|cobweb)$");
    static boolean soft(Cells.Info i) { return snow(i) || i.breakable() && i.hardness <= 0.01f && i.height <= 0 && !i.is(Cells.CROP | Cells.LIGHT | Cells.AIR | Cells.WATER | Cells.LAVA | Cells.INTERACT | Cells.MACHINE | Cells.CONTAINER) || i.is(Cells.LEAVES) || i.id.equals("minecraft:cobweb") || i.id.equals("minecraft:snow") || i.id.endsWith("vine") || i.id.endsWith("vines"); }
    private long veil = Long.MIN_VALUE;
    private int veilTicks;
    /** A plant hides what we mean to click: knock it out of the way. Call when the crosshair is not where it should be. */
    boolean unveil(Out out, int x, int y, int z) {
        Avatar.Cross c = b.me.cross();
        if (c == null || !c.block() || c.x() == x && c.y() == y && c.z() == z) { veil = Long.MIN_VALUE; return false; }
        Cells.Info i = b.mem.info(c.x(), c.y(), c.z());
        if (!soft(i)) { veil = Long.MIN_VALUE; return false; }
        long p = P.pack(c.x(), c.y(), c.z());
        if (p != veil) { veil = p; veilTicks = 0; }
        // the head may only be passing over it
        if (++veilTicks > 5) out.attackHold = true;
        return true;
    }
    /** Right click a block. True on the tick it is clicked. */
    private static final double[][] PAST = {{0.5, 0.92, 0.5}, {0.5, 0.5, 0.5}, {0.5, 0.75, 0.5}, {0.5, 0.2, 0.5}, {0.25, 0.9, 0.5}, {0.75, 0.9, 0.5}, {0.5, 0.9, 0.25}, {0.5, 0.9, 0.75}, {0.5, 0.05, 0.5}};
    private long pastAt = Long.MIN_VALUE, pastT; private int past;
    boolean lavaWanted() { if (b.bag.count("minecraft:lava_bucket") > 0) return false; for (Task t : b.tasks()) if (t.name.equals("fill") && t.note.contains("lava") || t.name.equals("get") && t.note.contains("lava_bucket")) return true; return false; }
    private static final double[] NEAR = {0.08, 0.5, 0.92};
    private long scoopCool; private final Map<Long, Integer> scooped = new HashMap<>();
    /** Lava in the wall or before my feet and an empty bucket in the bag: into it with that. True while busy with it. */
    boolean scoopLava(Out out) {
        Avatar a = b.me;
        if (b.bag.count("minecraft:bucket") == 0 || a.menu() != null || a.inWater()) return false;
        double ex = a.x(), ey = a.eyeY(), ez = a.z(), bd = Math.min(4.3, a.reach() - 0.1); long best = Long.MIN_VALUE; double[] at = null;
        for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) for (int k = -4; k <= 4; k++) {
            int x = P.floor(ex) + i, y = P.floor(ey) + j, z = P.floor(ez) + k; Cells.Info q = b.mem.info(x, y, z);
            if (!q.is(Cells.LAVA) || q.height > 0 || !b.mem.known(x, y, z) || !q.id.equals("minecraft:lava") || !(q.prop("level").isEmpty() || q.prop("level").equals("0"))) continue;
            long p = P.pack(x, y, z); if (b.kept(p) || scooped.getOrDefault(p, 0) > 3) continue;
            for (int s = 0; s < 27; s++) { // its middle first, then what of it looks round the corner
                int n = (s + 13) % 27; double px = x + NEAR[n % 3], py = y + NEAR[n / 3 % 3], pz = z + NEAR[n / 9], d = Math.sqrt((px - ex) * (px - ex) + (py - ey) * (py - ey) + (pz - ez) * (pz - ez));
                if (d < bd && Goal.open(b.mem, ex, ey, ez, px, py, pz, x, y, z)) { bd = d; best = p; at = new double[] {px, py, pz}; break; }
            }
        }
        if (best == Long.MIN_VALUE) return false;
        b.nav.stop();
        out.lookAt(a, at[0], at[1], at[2]); out.precise = true; out.urgent = true;
        if (!b.bag.hold(i -> i.id.equals("minecraft:bucket"), i -> 0)) return true;
        if (b.tick > scoopCool && Math.abs(Head.wrap(out.yaw - a.yaw())) + Math.abs(out.pitch - a.pitch()) < 5) { out.useTap = true; scoopCool = b.tick + 12; scooped.merge(best, 1, Integer::sum); if (scooped.size() > 200) scooped.clear(); }
        return true;
    }
    public boolean click(Out out, int x, int y, int z) {
        Avatar a = b.me;
        double[] p = Goal.aim(b.mem, a.x(), a.eyeY(), a.z(), x, y, z, a.reach());
        if (p == null) p = new double[] {x + 0.5, y + 0.45, z + 0.5};
        if (b.mem.info(x, y, z).id.equals("create:basin")) { double[] q = side(x, y, z); if (q != null) p = q; }
        // a thing with a thin leg is not a block: where the crosshair goes past it, other points of it, one after the other
        long me = P.pack(x, y, z);
        if (me != pastAt || b.tick - pastT > 20) { pastAt = me; past = 0; }
        pastT = b.tick;
        double[] real = b.mem.info(x, y, z).id.equals("create:basin") ? null : point(x, y, z, -1);
        if (real != null) p = real;
        else if (past > 30) { double[] q = PAST[(past - 30) / 22 % PAST.length]; p = new double[] {x + q[0], y + q[1], z + q[2]}; }
        out.lookAt(a, p[0], p[1], p[2]);
        out.precise = true;
        b.attend(x + 0.5, y + 0.5, z + 0.5);
        Avatar.Cross c = a.cross();
        if (c == null || !c.block() || c.x() != x || c.y() != y || c.z() != z) past++;
        // a click lands a moment later: with the hand still moving it would hit the block next to it
        if (b.tick > cool && c != null && c.block() && c.x() == x && c.y() == y && c.z() == z && steady(out)) {
            cool = b.tick + 15;
            return out.useTap = true;
        }
        unveil(out, x, y, z);
        return false;
    }

    /** A point on a side of a basin that is well away from the filter square in the upper middle of that side. */
    double[] side(int x, int y, int z) {
        Avatar a = b.me;
        double[] best = null;
        double bd = a.reach() - 0.15;
        for (int f = 2; f < 6; f++) {
            int[] d = Avatar.FACE[f];
            for (double h : new double[] {0.3, 0.2, 0.42}) for (double w : new double[] {0.5, 0.3, 0.7, 0.14, 0.86}) {
                double px = x + 0.5 + d[0] * 0.5 + (d[0] == 0 ? w - 0.5 : 0), py = y + h, pz = z + 0.5 + d[2] * 0.5 + (d[2] == 0 ? w - 0.5 : 0);
                double ex = a.x() - px, ey = a.eyeY() - py, ez = a.z() - pz;
                if (ex * d[0] + ez * d[2] <= 0.05) continue;
                double l = Math.sqrt(ex * ex + ey * ey + ez * ez) + Math.abs(w - 0.5) * 0.2;
                if (l < bd && Goal.open(b.mem, a.x(), a.eyeY(), a.z(), px + d[0] * 0.01, py, pz + d[2] * 0.01, x, y, z)) { bd = l; best = new double[] {px, py, pz}; }
            }
        }
        return best;
    }
    private boolean steady(Out out) { return Math.abs(Head.wrap(out.yaw - b.me.yaw())) < 5 && Math.abs(out.pitch - b.me.pitch()) < 5; }

    /** Neighbour block and face that something at x y z could be placed against, or null. */
    /** Something a block can be clicked onto though it does not fill its cell: a cable, a chest, a funnel. */
    /** Crouching or not while it is laid, whatever it is laid against; and what has to be so before the click. */
    Boolean crouch; java.util.function.BooleanSupplier gate;
    static final int LOOSE = -2;
    boolean grips(Cells.Info n) { return n.height > 0.3f && !n.is(Cells.AIR | Cells.REPLACEABLE | Cells.WATER | Cells.LAVA | Cells.DOOR); }
    /** No whole block beside that spot, only such things. */
    boolean loose(int x, int y, int z) { boolean any = false; for (int f = 0; f < 6; f++) { int[] d = Avatar.FACE[f]; Cells.Info n = b.mem.info(x - d[0], y - d[1], z - d[2]); if (!b.mem.known(x - d[0], y - d[1], z - d[2])) continue; if (n.is(Cells.FULL) && !n.is(Cells.DOOR) || f == 1 && n.height > 0.8f && n.height < 1.01f && !n.is(Cells.DOOR)) return false; any |= grips(n); } return any; }
    public int[] support(int x, int y, int z, boolean floorOnly) { return support(x, y, z, floorOnly, -1); }
    /** @param only the one side of a neighbour it may be laid against, -1 for any */
    int[] support(int x, int y, int z, boolean floorOnly, int only) {
        Avatar a = b.me;
        int[] best = null;
        double bd = a.reach() - 0.1;
        for (int f = 0; f < 6; f++) {
            if (floorOnly && f != 1 || only >= 0 && f != only) continue;
            int[] d = Avatar.FACE[f];
            int nx = x - d[0], ny = y - d[1], nz = z - d[2];
            Cells.Info n = b.mem.info(nx, ny, nz);
            if (!(only >= 0 && f != 1 && n.height > 0.5f) && !(only == LOOSE && grips(n)) && !n.is(Cells.FULL) && !(f == 1 && n.height > 0.8f && n.height < 1.01f) || n.is(Cells.DOOR)) continue;
            double top = f == 1 && n.height > 0 ? n.height - 1 : 0;
            double px = nx + 0.5 + d[0] * 0.5, py = ny + 0.5 + d[1] * 0.5 + top, pz = nz + 0.5 + d[2] * 0.5;
            double ex = a.x() - px, ey = a.eyeY() - py, ez = a.z() - pz;
            if (ex * d[0] + ey * d[1] + ez * d[2] <= 0.02) continue; // face points away
            double l = Math.sqrt(ex * ex + ey * ey + ez * ez);
            boolean mid = l < bd && Goal.open(b.mem, a.x(), a.eyeY(), a.z(), px + d[0] * 0.01, py + d[1] * 0.01, pz + d[2] * 0.01, nx, ny, nz);
            // the middle may be hidden while a corner of the face is not
            if (!mid && l < bd + 0.4 && top <= 0 && top > -0.2 && new Goal.Face(nx, ny, nz, f, a.reach() - 0.1, b.mem, -999).spot(a.x(), a.eyeY(), a.z()) != null) mid = true;
            if (mid) {
                bd = l;
                best = new int[] {nx, ny, nz, f};
            }
        }
        return best;
    }

    /** Place whatever matches at a spot. True once memory shows something there. False while trying or when impossible. */
    public boolean place(Out out, int x, int y, int z, Predicate<ItemView> what, boolean floorOnly) { return place(out, x, y, z, what, floorOnly, -1); }
    boolean place(Out out, int x, int y, int z, Predicate<ItemView> what, boolean floorOnly, int only) {
        Cells.Info now = b.mem.info(x, y, z);
        if (b.mem.known(x, y, z) && !now.is(Cells.AIR | Cells.REPLACEABLE | Cells.WATER)) return true;
        boolean thin = now.is(Cells.REPLACEABLE) && !now.is(Cells.AIR | Cells.WATER | Cells.LAVA);
        if (thin && now.height > 0) { mine(out, x, y, z); return false; } // more than one layer of snow does not make way by itself
        int[] s = support(x, y, z, floorOnly, only);
        if (s == null) return false;
        // no block goes in where something with a body is, dead or alive. What has no body itself, like a torch, does
        if (b.occupied(x, y, z) != null && !b.bag.held().kind.equals("torch") && b.me.bag().stream().noneMatch(i -> !i.empty() && i.kind.equals("torch") && what.test(i))) { b.attend(x + 0.5, y + 0.3, z + 0.5); return false; }
        Avatar a = b.me;
        int[] d = Avatar.FACE[s[3]];
        double mx = s[0] + 0.5 + d[0] * 0.5, my = s[1] + 0.5 + d[1] * 0.5 + (s[3] == 1 ? b.mem.info(s[0], s[1], s[2]).height - 1 : 0), mz = s[2] + 0.5 + d[2] * 0.5;
        if (Math.sqrt((mx - a.x()) * (mx - a.x()) + (my - a.eyeY()) * (my - a.eyeY()) + (mz - a.z()) * (mz - a.z())) > a.reach() - 0.1 || !Goal.open(b.mem, a.x(), a.eyeY(), a.z(), mx + d[0] * 0.01, my + d[1] * 0.01, mz + d[2] * 0.01, s[0], s[1], s[2])) { double[] q = new Goal.Face(s[0], s[1], s[2], s[3], a.reach(), b.mem, -999).spot(a.x(), a.eyeY(), a.z()); if (q != null) { mx = q[0]; my = q[1]; mz = q[2]; } }
        double[] real = point(s[0], s[1], s[2], s[3]); // the middle, as long as that can be hit
        if (real != null) { mx = real[0]; my = real[1]; mz = real[2]; }
        out.lookAt(a, mx, my, mz);
        out.precise = true;
        b.attend(x + 0.5, y + 0.3, z + 0.5);
        if (!b.bag.hold(what, i -> 0)) return false;
        if (b.mem.info(s[0], s[1], s[2]).is(Cells.INTERACT) || only == LOOSE) out.sneak = true;
        if (crouch != null) out.sneak = crouch;
        if (gate != null && !gate.getAsBoolean()) return false;
        Avatar.Cross c = a.cross();
        if (b.tick > cool && steady(out) && c != null && c.block() && (c.x() == s[0] && c.y() == s[1] && c.z() == s[2] && c.face() == s[3] || thin && c.x() == x && c.y() == y && c.z() == z)) {
            out.useTap = true;
            placed(x, y, z);
            cool = b.tick + 8;
        } else unveil(out, s[0], s[1], s[2]);
        return false;
    }

    // --- does what we do stay done? On protected land the server puts it back a moment later
    /** What was there before, and since when it has been different. */
    private static final class Mark { int cell; boolean put, gone; long at; }
    private final java.util.LinkedHashMap<Long, Mark> marks = new java.util.LinkedHashMap<>();
    private final java.util.Map<Long, java.util.ArrayDeque<Long>> undone = new java.util.HashMap<>();
    private void mark(int x, int y, int z, boolean put) { Mark m = new Mark(); m.cell = b.mem.cell(x, y, z); m.put = put; m.at = b.tick; marks.put(P.pack(x, y, z), m); if (marks.size() > 12) marks.remove(marks.keySet().iterator().next()); }
    void placed(int x, int y, int z) { mark(x, y, z, true); }
    private void undo(long p) {
        var l = undone.computeIfAbsent(Brain.chunk(P.x(p), P.z(p)), k -> new java.util.ArrayDeque<>());
        while (!l.isEmpty() && b.tick - l.peek() > 2400) l.poll();
        l.add(b.tick);
        boolean next = false;
        for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) next |= b.foreign(P.x(p) + i * 16, P.z(p) + k * 16);
        if (l.size() >= (next ? 1 : 2)) { l.clear(); b.refused(P.x(p), P.z(p)); }
    }
    private double expect;
    private long began;
    private int digN;
    private double digTook, digHoped;
    /** How long the digging really takes, against what the tool should need: once in a while in the log. */
    private void dug(long p) {
        if (began == 0 || p != on || b.tick - began > 400) return;
        digTook += b.tick - began; digHoped += expect; began = 0;
        if (++digN < 60) return;
        b.log(String.format(java.util.Locale.ROOT, "digging: %d blocks, %.1f ticks each, %.1f by the book", digN, digTook / digN, digHoped / digN));
        digN = 0; digTook = digHoped = 0;
    }
    void watch() {
        if (marks.isEmpty()) return;
        java.util.List<Long> back = new java.util.ArrayList<>();
        for (var it = marks.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            long p = e.getKey();
            Mark m = e.getValue();
            int c = b.mem.cell(P.x(p), P.y(p), P.z(p));
            if (!m.gone) { if (c != m.cell) { m.gone = true; m.at = b.tick; if (!m.put) { dug(p); b.churned(p); } if (!m.put && b.mem.cells().info(m.cell).is(Cells.ORE)) b.oreGone = p; if (!m.put) b.opened.put(p, b.tick); } else if (b.tick - m.at > 30 && p != on) it.remove(); continue; }
            // something we put there and took away again ourselves is no sign of anything
            if (c == m.cell) { it.remove(); if (!(m.put && p == on)) back.add(p); }
            else if (b.tick - m.at > 60) it.remove();
        }
        for (long p : back) undo(p);
    }

    /** Raw meat that can be cooked is not a meal yet, unless it is urgent. */
    private boolean fit(ItemView i, boolean risky) { return i.nutrition > 0 && (risky || !i.riskyFood) && (!Work.RAW.containsKey(i.id) || b.me.food() <= 6 || !Work.Cook.can(b)); }
    /** Health only comes back from 18 of 20 food on: is there enough in me and in the bag for that? */
    public boolean canHeal() {
        int f = b.me.food();
        if (f >= 18) return true;
        for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && fit(i, false)) f += i.nutrition * i.count; }
        return f >= 18;
    }
    public boolean hasFood(boolean risky) { return b.bag.count(i -> fit(i, risky)) > 0; }

    /** Hold the use key on the best food. */
    public void eat(Out out, boolean risky) {
        int need = 20 - b.me.food();
        if (!b.bag.hold(i -> fit(i, risky),
                i -> (i.riskyFood ? -50 : 0) - Math.max(0, i.nutrition - need) * 1.5 + Math.min(i.nutrition, need) + i.saturation * 0.3
                        - (i.id.contains("golden") ? 30 : 0))) return;
        Avatar.Cross c = b.me.cross();
        // a right click on a chest, a corpse, a cow or a villager does not eat, it opens or uses that
        if (c != null && (!c.block() || b.mem.info(c.x(), c.y(), c.z()).is(Cells.INTERACT | Cells.CONTAINER | Cells.MACHINE)) && !b.me.usingItem()) {
            out.look = true; out.yaw = b.me.yaw() + 60; out.pitch = -10;
            return;
        }
        out.useHold = true;
    }
}
