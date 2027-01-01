package factorybot.core;

import java.util.*;

/**
 * Machines somebody else built at this base: a press or mixer over a basin or depot, driven by whatever drives it. There is no chest in front,
 * so it is fed by hand: things thrown into the basin or laid on the depot, and taken out with an empty hand. One that passes its test counts like
 * a module of my own, and the module is not built a second time.
 */
public final class Own {
    static final int REACH = 40;
    static final String PRESS = "create:mechanical_press", MIXER = "create:mechanical_mixer", BASIN = "create:basin", DEPOT = "create:depot", BURNER = "create:blaze_burner";
    private Own() {}
    static boolean hand(Stations.Module m) { return m != null && !m.input.isEmpty() && m.input.get(0).kind.equals("hand"); }
    /** One of mine that is fed by hand: it has a plan to build from. */
    static boolean planned(Stations.Module m) { return hand(m) && !m.schematic.isEmpty(); }
    /** What they are called in the list of machines. They have no plan to build from. */
    static void add(Map<String, Stations.Module> l) {
        l.put("OWN_PRESS", one("OWN_PRESS", "PRESS", "none")); l.put("OWN_PACK", one("OWN_PACK", "PACK", "none"));
        l.put("OWN_MIX", one("OWN_MIX", "MIX", "none")); l.put("OWN_MIX_HOT", one("OWN_MIX_HOT", "MIX", "heated"));
    }
    private static Stations.Module one(String id, String station, String heat) {
        Stations.Module m = new Stations.Module(); m.id = id; m.station = List.of(station); m.heat = heat; m.sx = m.sz = 1; m.sy = 3; m.seconds = 5;
        Stations.Port p = new Stations.Port(); p.kind = "hand"; m.input.add(p); m.output.add(p);
        return m;
    }
    /** Which of these could do the work of that module, or null: only the simple ones that one hand can feed. */
    static String like(Stations.Module m) {
        if (m.station.size() != 1 || m.schematic.isEmpty() || !m.fluids.isEmpty() || !m.testHeld.isEmpty()) return null;
        return switch (m.station.get(0)) { case "PRESS" -> "OWN_PRESS"; case "PACK" -> m.heat.equals("none") ? "OWN_PACK" : null; case "MIX" -> m.heat.equals("none") ? "OWN_MIX" : m.heat.equals("heated") ? "OWN_MIX_HOT" : null; default -> null; };
    }
    private static String at(Brain b, long p, int dy) { return b.mem.info(P.x(p), P.y(p) + dy, P.z(p)).id; }
    /** Is what I need of it still there? p is the basin or depot. */
    static boolean stands(Brain b, String kind, long p) {
        return switch (kind) {
            case "OWN_PRESS" -> at(b, p, 0).equals(DEPOT) && at(b, p, 2).equals(PRESS);
            case "OWN_PACK" -> at(b, p, 0).equals(BASIN) && at(b, p, 2).equals(PRESS);
            case "OWN_MIX" -> at(b, p, 0).equals(BASIN) && at(b, p, 2).equals(MIXER);
            default -> at(b, p, 0).equals(BASIN) && at(b, p, 2).equals(MIXER) && at(b, p, -1).equals(BURNER) && !b.mem.info(P.x(p), P.y(p) - 1, P.z(p)).prop("blaze").equals("none");
        };
    }
    /** The nearest one of that kind which is no part of a module. */
    static long find(Brain b, String kind, Set<Long> not) {
        long[] r = {Long.MIN_VALUE}, hand = {Long.MIN_VALUE}; double[] d = {REACH}, dh = {REACH};
        b.scanNear(i -> i.id.equals(PRESS) || i.id.equals(MIXER), REACH, (p, q) -> {
            long bowl = P.add(p, 0, -2, 0);
            if (q < d[0] && !not.contains(bowl) && stands(b, kind, bowl) && !module(b, p) && !b.foreign(P.x(p), P.z(p))) { if (cranked(b, bowl)) { if (q < dh[0]) { dh[0] = q; hand[0] = bowl; } } else { d[0] = q; r[0] = bowl; } }
        });
        return r[0] != Long.MIN_VALUE ? r[0] : hand[0]; // one he has to crank only when nothing else stands
    }
    /** Nothing but a hand crank drives it. */
    static boolean cranked(Brain b, long bowl) {
        boolean crank = false; for (int f = 0; f < 6; f++) { int[] v = Avatar.FACE[f]; String id = b.mem.info(P.x(bowl) + v[0], P.y(bowl) + 2 + v[1], P.z(bowl) + v[2]).id; if (id.equals("create:hand_crank")) crank = true; else if (id.matches("create:.*(shaft|cogwheel|gearbox|chain_drive|water_wheel|clutch|gearshift|motor|belt|engine|windmill).*")) return false; }
        return crank;
    }
    private static boolean module(Brain b, long p) {
        for (Stations.Built q : b.stations.built) if (q.dim.equals(b.me.dimension()) && b.stations.modules.containsKey(q.id) && (!hand(b.stations.modules.get(q.id)) || planned(b.stations.modules.get(q.id)))) { int[] w = b.stations.box(q); if (P.x(p) >= w[0] && P.x(p) <= w[3] && P.y(p) >= w[1] && P.y(p) <= w[4] && P.z(p) >= w[2] && P.z(p) <= w[5]) return true; }
        return false;
    }

    /** Tries out those that stand here with a small job. The first that does it counts from then on. */
    public static final class Take extends Task {
        private final String kind; private final Map<String, Integer> in, res; private final int runs;
        private final Set<Long> not = new HashSet<>();
        private long p = Long.MIN_VALUE; private int phase; private boolean ok; private String why = ""; private Stations.Built s;
        Take(Brain b, String kind, Map<String, Integer> in, Map<String, Integer> res, int runs) { super(b, "own_machine"); this.kind = kind; this.in = in; this.res = res; this.runs = runs; note = kind; }
        public void childDone(Task c, boolean good) { ok = good; if (!good) why = c.note; }
        public R tick(Out out) {
            switch (phase) {
                case 0 -> {
                    p = find(b, kind, not);
                    if (p == Long.MIN_VALUE || not.size() >= 3) return fail(why.isEmpty() ? "there is none here" : why);
                    phase = 1; ok = true; b.push(new Work.Get(b, in, true), "to try the one that stands here");
                }
                case 1 -> {
                    if (!ok) return fail("nothing to try it with: " + why);
                    s = new Stations.Built(); s.id = kind; s.dim = b.me.dimension(); s.x = P.x(p); s.y = P.y(p); s.z = P.z(p); s.cranked = cranked(b, p);
                    phase = 2; ok = false; b.push(new Run(b, s, in, res, runs), "trying the one that stands here");
                }
                default -> {
                    if (!ok) { not.add(p); phase = 0; b.log("own machine: " + kind + " at " + P.str(p) + " does not do it: " + why); return R.RUN; }
                    s.tested = true; b.stations.built.add(s); b.save();
                    b.event("module_ready", "using the " + (kind.equals("OWN_PRESS") || kind.equals("OWN_PACK") ? "press" : "mixer") + " that stands here already, at " + P.str(p));
                    return done(kind + " at " + P.str(p));
                }
            }
            return R.RUN;
        }
    }

    /** One job: in with it by hand, wait, out with it by hand, as often as it takes. */
    public static final class Run extends Task {
        private final Stations.Built s; private final Map<String, Integer> in, res; private final int runs;
        private final int bx, by, bz; private final String kind; private final boolean mine; private final long bowl, head; private final boolean basin, hot;
        private final Map<String, Integer> had = new HashMap<>(), todo = new LinkedHashMap<>();
        private int phase, left, now, tries, lost, fires, steps; private long wait, began, quiet, since; private boolean ran; private String err = "";
        private long stone = Long.MIN_VALUE; private Tasks.Split split;
        Run(Brain b, Stations.Built s, Map<String, Integer> in, Map<String, Integer> res, int runs) {
            super(b, "by_hand"); this.s = s; this.in = new LinkedHashMap<>(in); this.res = res; this.runs = left = Math.max(1, runs); Stations.Module m = b.stations.modules.get(s.id); mine = planned(m); kind = mine ? like(m) : s.id;
            Stations.Port q = mine ? m.input.get(0) : null; int[] w = mine ? b.stations.at(s, q.x, q.y, q.z) : new int[] {s.x, s.y, s.z}; bx = w[0]; by = w[1]; bz = w[2]; bowl = P.pack(bx, by, bz); head = P.add(bowl, 0, 2, 0);
            basin = !"OWN_PRESS".equals(kind); hot = "OWN_MIX_HOT".equals(kind); for (String k : res.keySet()) had.put(k, b.bag.count(k)); note = s.id + " at " + P.str(bowl); at(bowl);
        }
        public void childDone(Task c, boolean good) { if (!good) { err = c.note; tries++; } }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); b.nav.stop(); split = null; if (phase == 2) phase = 1; }
        /** A press on one water wheel takes six seconds for each piece: watching it work is not being stuck. */
        public boolean patient() { return phase == 3 && ran && b.tick - quiet < 60; }
        private int gained() { int n = 0; for (String k : res.keySet()) n += Math.max(0, b.bag.count(k) - had.get(k)); return n; }
        private int per(String k) { return Math.max(1, (int) Math.ceil(in.get(k) / (double) runs - 1e-9)); }
        /** A place right beside it, my feet as high as its floor. */
        private List<Goal.At> beside() {
            List<Goal.At> l = new ArrayList<>(); int x = bx, y = by, z = bz;
            for (int f = 2; f < 6; f++) { int[] d = Avatar.FACE[f]; if (!Double.isNaN(PathSearch.floorY(b.mem, x + d[0], y, z + d[2]))) l.add(new Goal.At(x + d[0], y, z + d[2])); }
            return l;
        }
        private R end() {
            if (gained() > 0) return done("made " + gained() + " " + String.join(", ", res.keySet()) + " by hand");
            return fail(err.isEmpty() ? "it gave nothing" : err);
        }
        private boolean asked;
        public R tick(Out out) {
            if (!asked && !mine) { asked = true; if (s.cranked = cranked(b, bowl)) b.say.accept("There is only a press with a hand crank. Turn the crank at " + P.str(head) + " while I lay the things under it, please"); }
            if (tries > 6) return end();
            if (P.dist(bowl, b.me.x(), b.me.y(), b.me.z()) < 24 && b.mem.known(bx, by, bz) && b.mem.known(bx, by + 2, bz) && !stands(b, kind, bowl)) { if (!mine || Own.at(b, bowl, 0).equals("minecraft:air")) b.stations.built.remove(s); b.save(); err = "it does not stand there any more"; return end(); }
            if ((phase == 0 || phase == 1 && !basin && split == null) && b.tick >= wait && !belt()) return R.RUN;
            if (b.tick < wait) { if (phase == 4) look(out); return R.RUN; }
            if (phase == 0 && b.me.menu() != null) { b.me.closeMenu(); wait = b.tick + 4; return R.RUN; }
            switch (phase) {
                case 0 -> { // beside it, on a stone of my own when it stands on a fire
                    List<Goal.At> l = beside();
                    if (l.isEmpty()) {
                        if (P.dist(bowl, b.me.x(), b.me.y(), b.me.z()) > 12) { Nav.State w = Tasks.walk(b, out, new Goal.Reach(bx, by, bz, 4, b.mem), new Nav.Style()); if (w == Nav.State.FAILED) { tries++; err = b.nav.why; b.nav.stop(); } else if (w != Nav.State.ARRIVED) return R.RUN; b.nav.stop(); }
                        if (steps++ > 3) { err = "there is no place to stand beside it"; tries = 99; return R.RUN; }
                        for (int f = 2; f < 6; f++) {
                            int[] d = Avatar.FACE[f]; int x = bx + d[0], z = bz + d[2];
                            if (b.mem.info(x, by, z).height > 0 || b.mem.info(x, by + 1, z).height > 0 || !b.mem.info(x, by - 1, z).is(Cells.AIR | Cells.REPLACEABLE) || !b.mem.info(x, by - 2, z).is(Cells.FULL) || b.avoid.getOrDefault(P.pack(x, by - 1, z), 0L) > b.tick) continue;
                            b.avoid.put(P.pack(x, by - 1, z), b.tick + 2400);
                            if (b.bag.count("minecraft:cobblestone") == 0) b.push(new Work.Get(b, Map.of("minecraft:cobblestone", 4), true), "a step");
                            else b.push(new Tasks.Place(b, "minecraft:cobblestone", x, by - 1, z, false), "a step beside it");
                            return R.RUN;
                        }
                        err = "there is no place to stand beside it"; tries = 99; return R.RUN;
                    }
                    if (hot && !lit()) {
                        if (fires++ > 8) { err = "the fire does not burn"; tries = 99; return R.RUN; }
                        String f = b.bag.count("minecraft:charcoal") > 0 ? "minecraft:charcoal" : "minecraft:coal";
                        if (b.bag.count(f) == 0) { b.push(new Work.Get(b, Map.of("minecraft:charcoal", 4), true), "for the fire"); return R.RUN; }
                        b.push(new Work.UseOn(b, f, bx, by - 1, bz, "", 1), "the fire"); wait = b.tick + 20; return R.RUN;
                    }
                    Nav.State w = Tasks.walk(b, out, new Goal.Any(new ArrayList<>(l)), new Nav.Style().into(s));
                    if (w == Nav.State.FAILED) { tries++; err = b.nav.why; b.nav.stop(); }
                    if (w == Nav.State.ARRIVED) { b.nav.stop(); phase = 1; load(); wait = b.tick + 4; }
                }
                case 1 -> { // in with it
                    if (now <= 0) return end();
                    if (basin) { if (thrown(out)) go(); } else if (laid(out)) go();
                }
                case 3 -> { // a lone thing beside the bowl comes back into the bag by itself; then I watch
                    look(out);
                    double v = b.speedOf(head);
                    int busy = b.seenNow(head) ? b.busyAt(head) : -1;
                    if (busy == 1) { ran = true; quiet = b.tick; }
                    if (!Double.isNaN(v) && Math.abs(v) < 0.01 && b.tick - began > 60) { err = "it does not turn"; tries = 99; phase = 4; return R.RUN; }
                    if (ran ? b.tick - quiet > 50 : b.tick - began > 260) { phase = 4; since = b.tick; b.push(new Work.UseOn(b, "", bx, by, bz, "up", 1), "taking it out"); wait = b.tick + 6; }
                    else if (b.tick - began > 1200 + now * 400L) { err = "it takes far too long"; tries = 99; phase = 4; b.push(new Work.UseOn(b, "", bx, by, bz, "up", 1), "taking it out"); }
                }
                default -> { // out with it: what did it do?
                    int before = left; left -= now; now = 0;
                    if (gained() == 0 || !ran) { if (++lost >= 2) { if (err.isEmpty()) err = ran ? "something else came out of it" : "it does nothing with that"; return end(); } left = before; }
                    if (left <= 0) return end();
                    phase = 0;
                }
            }
            return R.RUN;
        }
        /** An empty slot in the belt: for the hand that takes things out, and to part a stack. */
        private boolean belt() {
            int just = -1;
            for (int i = 0; i < 9; i++) { ItemView v = b.me.bag().get(i); if (v.empty()) return true; if (v.maxDamage == 0 && v.kind.isEmpty() && (just < 0 || !in.containsKey(v.id))) just = i; }
            if (phase == 1 && !todo.isEmpty()) { var e = todo.entrySet().iterator().next(); for (int i = 0; i < 9; i++) { ItemView v = b.me.bag().get(i); if (v.id.equals(e.getKey()) && v.count == e.getValue()) return true; } }
            if (b.bag.free() == 0 || just < 0 || ++freeing > 12) { if (err.isEmpty()) err = "no empty slot in my belt"; tries = 99; return true; }
            MenuView m = b.me.menu();
            if (m == null) { b.nav.stop(); b.me.openInventory(); wait = b.tick + 7; return false; }
            b.me.click(m.mine[just], 0, Avatar.Click.QUICK); wait = b.tick + 5;
            return false;
        }
        private int freeing;
        private boolean lit() { Cells.Info i = b.mem.info(bx, by - 1, bz); String q = i.prop("blaze"); return q.equals("kindled") || q.equals("fading") || q.equals("seething"); }
        private void look(Out out) { out.lookAt(b.me, bx + 0.5, by + 1.6, bz + 0.5); b.attend(bx + 0.5, by + 2.5, bz + 0.5); }
        private void go() { phase = 3; began = quiet = b.tick; ran = false; wait = b.tick + 10; }
        /** How much of it goes in at once: the bowl takes little of each, and only whole rounds. */
        private void load() {
            now = left; todo.clear(); since = b.tick;
            for (String k : in.keySet()) { now = Math.min(now, Math.max(1, (basin ? 16 : 64) / per(k))); now = Math.min(now, b.bag.count(k) / per(k)); }
            if (now <= 0) { if (err.isEmpty()) err = "I ran out of what goes in"; return; }
            for (String k : in.keySet()) todo.put(k, now * per(k));
        }
        /** Looking down into the bowl, one thing after the other. */
        private boolean thrown(Out out) {
            String k = null; for (var e : todo.entrySet()) if (e.getValue() > 0) { k = e.getKey(); break; }
            MenuView m = b.me.menu();
            if (k == null) { if (m != null) { b.me.closeMenu(); wait = b.tick + 4; return false; } return true; }
            if (b.tick - since > 900) { tries++; err = "the things do not land in it"; phase = 0; if (m != null) b.me.closeMenu(); return false; }
            if (m == null) {
                out.lookAt(b.me, bx + 0.5, by + 0.9, bz + 0.5); out.precise = true;
                Avatar.Cross c = b.me.cross();
                if (c != null && c.block() && c.x() == bx && c.y() == by && c.z() == bz && b.tick - since > 6) { b.me.openInventory(); wait = b.tick + 7; }
                return false;
            }
            for (int i = 0; i < 36; i++) { ItemView v = b.me.bag().get(i); if (!v.empty() && v.id.equals(k)) { b.me.click(m.mine[i], 0, Avatar.Click.THROW); todo.merge(k, -1, Integer::sum); wait = b.tick + 3; return false; } }
            todo.put(k, 0); return false;
        }
        /** A stack of just so many laid on the depot. */
        private boolean laid(Out out) {
            var e = todo.entrySet().iterator().next(); String k = e.getKey(); int n = e.getValue(); MenuView m = b.me.menu();
            if (b.tick - since > 900) { tries++; err = "it does not go onto it"; phase = 0; if (m != null) b.me.closeMenu(); return false; }
            int just = -1, more = -1, free = -1;
            for (int i = 0; i < 36; i++) { ItemView v = b.me.bag().get(i); if (v.empty()) { if (free < 0 && i < 9) free = i; } else if (v.id.equals(k)) { if (v.count == n && i < 9) just = i; else if (v.count >= n) more = i; } }
            if (split != null) { if (m == null) split = null; else if (split.step(b)) { split = null; wait = b.tick + 4; } return false; }
            if (just >= 0) {
                if (m != null) { b.me.closeMenu(); wait = b.tick + 4; return false; }
                if (b.me.selected() != just) { b.me.select(just); wait = b.tick + 3; return false; }
                return b.hands.click(out, bx, by, bz);
            }
            if (more < 0 || free < 0) {
                // no stack that big, or no room to part one: what is in one hand will do
                if (more < 0 && now > 1) { now = Math.max(1, now / 2); todo.put(k, now * per(k)); return false; }
                err = "no empty slot in my belt"; tries = 99; return false;
            }
            if (m == null) { b.me.openInventory(); wait = b.tick + 7; return false; }
            split = new Tasks.Split(m.mine[more], m.mine[free], n);
            return false;
        }
    }
}
