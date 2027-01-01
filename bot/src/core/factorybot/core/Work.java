package factorybot.core;

import java.util.*;
import java.util.regex.Pattern;
import java.util.function.*;

/** Getting things: runs the resolver's plans, uses and builds stations, keeps the storage. */
public final class Work {
    private Work() {}

    /** Opens one block's screen and does something in it. */
    static final class Visit extends Tasks.AtBox {
        private final BiFunction<MenuView, Out, R> act;
        private final int limit;
        private long since;
        String err = "";
        Visit(Brain b, String what, long pos, int limit, BiFunction<MenuView, Out, R> act) { super(b, "visit"); this.act = act; this.limit = limit; note = what; begin(pos); }
        R inside(MenuView m, Out out) { if (since == 0) since = b.tick; if (b.tick - since > limit) { err = "it took too long"; return R.DONE; } return act.apply(m, out); }
        void unreachable(String why) { err = why; }
        private boolean slow;
        /** Something that takes its time while I stand at it: that nothing moves meanwhile is no trouble. The limit still holds. */
        Visit slow() { slow = true; return this; }
        public boolean patient() { return slow && since > 0 && b.me.menu() != null; }
        public R tick(Out out) {
            if (b.me.menu() == null && b.bag.held().id.equals("create:schematic")) { b.me.select((b.me.selected() + 1) % 9); return R.RUN; }
            if (!run(out)) return R.RUN;
            return err.isEmpty() ? done(note) : fail(note + ": " + err);
        }
    }
    /** Push withdrawals for whatever is short in the bag. True when something was pushed. */
    static boolean bring(Brain b, Map<String, Integer> need, String why) {
        Map<String, Integer> l = new LinkedHashMap<>();
        for (var e : need.entrySet()) {
            int d = e.getValue() - b.bag.count(e.getKey());
            if (d > 0) d = Math.min(d, b.chests.total(e.getKey(), b.me.dimension()));
            if (d > 0) l.put(e.getKey(), d);
        }
        if (l.isEmpty()) return false;
        Set<String> keep = new HashSet<>(need.keySet());
        for (Task t : b.tasks()) if (t instanceof Get g) { keep.addAll(g.want.keySet()); if (g.now != null) keep.addAll(g.now.pick); }
        b.push(l.size() == 1 && b.bag.free() > 5 ? new Tasks.Withdraw(b, l.keySet().iterator().next(), l.values().iterator().next(), null) : new Tasks.Fetch(b, l).keep(keep), why);
        return true;
    }
    /** Wood, stone or earth close by when the chest is far off: getting it fresh is quicker. Null when the chest is the better way. */
    static Task closer(Brain b, String id, int n, double chest) {
        if (b.asked() || chest < 24 || chest > 1e6 || n > 64 || b.recipes == null || b.tick < b.noShort || b.hasTask("make_near") || !b.me.openSky() || !b.me.dimension().equals("minecraft:overworld")) return null;
        String p = Names.path(id);
        boolean sticks = p.equals("stick"), planks = p.endsWith("_planks"), table = p.equals("crafting_table"), log = Names.isLog(id);
        String word = log ? id : sticks || table ? "logs" : planks ? "minecraft:" + p.replace("_planks", "_log") : Set.of("cobblestone", "dirt", "sand", "gravel").contains(p) ? p : "";
        if (word.isEmpty() || p.equals("cobblestone") && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > n) == 0) return null;
        double d = b.nearestKnown(word);
        if (d > 40 || d + 8 > chest * 0.6) return null;
        int logs = log ? n : sticks ? (n + 7) / 8 : planks ? (n + 3) / 4 : n;
        if (logs > 12 && !Set.of("cobblestone", "dirt", "sand", "gravel").contains(p)) return null;
        return new MakeNear(b, word, log || word.equals(p) ? n : logs, log || word.equals(p) ? "" : id, n);
    }
    static final class MakeNear extends Task {
        private final String word, make;
        private final int raw, n;
        private int step;
        MakeNear(Brain b, String word, int raw, String make, int n) { super(b, "make_near"); this.word = word; this.raw = raw; this.make = make; this.n = n; note = make.isEmpty() ? raw + " " + word : n + " " + make; }
        public void childDone(Task c, boolean good) { if (!good) { b.noShort = b.tick + 2400; step = 9; } }
        public R tick(Out out) {
            if (step == 0) { step = 1; b.push(new Tasks.Gather(b, word, raw).reach(48).within(120), "right here"); return R.RUN; }
            if (step == 1 && !make.isEmpty()) { step = 2; b.push(new Tasks.Craft(b, make, n, 0).within(90), "from fresh wood"); return R.RUN; }
            return step == 9 ? fail("that did not save any time") : done(note);
        }
    }
    /** One small thing we need for the job at hand, by any means. */
    static Task obtain(Brain b, String id, int n) {
        // deep down, or a long way off: what the bag is good for is made on the spot
        if (b.recipes != null && Tasks.Surface.deep(b) && (id.equals("minecraft:furnace") || id.equals("minecraft:crafting_table") || id.equals("minecraft:chest") || id.equals("minecraft:stick") || id.equals("minecraft:torch") || id.endsWith("_pickaxe") || id.endsWith("_sword"))) {
            Recipes.Plan p = b.recipes.solve(id, n, b.owned(false));
            if (p.complete() && p.steps.stream().allMatch(m -> m.station.equals("CRAFT"))) return new Tasks.Craft(b, id, n, 0);
        }
        if (b.chests.total(id, b.me.dimension()) >= n) return new Tasks.Withdraw(b, id, n, null); // we have it, go and fetch it
        return b.recipes == null ? new Tasks.Craft(b, id, n, 1) : new Get(b, Map.of(id, b.owned(true).getOrDefault(id, 0) + n), true).just(id, n); }
    static String text(Map<String, Integer> m) { StringJoiner j = new StringJoiner(", "); int i = 0; for (var e : m.entrySet()) { if (++i > 6) { j.add("and more"); break; } j.add(e.getValue() + " " + e.getKey()); } return j.toString(); }

    // ---------------------------------------------------------------- get

    /** Gets items by any means there is. */
    public static final class Get extends Task {
        private int packLooks;
        private boolean baked;
        private final Map<String, Integer> want;
        private final boolean deliver;
        private Resolver.Plan plan;
        private boolean planning; private long planAt;
        boolean thinks() { return planning; }
        private volatile Object[] ready;
        private Resolver.Act now;
        private int fails, idle, brought;
        private boolean ok = true, delivered;
        private String childNote = "", lastSay = "";
        private final Map<String, Integer> bad = new HashMap<>();
        private final Set<String> banned = new HashSet<>();
        private int wrong;
        /** @param deliver end with the things in the bag, not just in a chest */
        public Get(Brain b, Map<String, Integer> want, boolean deliver) { super(b, "get"); this.want = new TreeMap<>(want); this.deliver = deliver; note = text(want); }
        private int smeltFails;
        private String noHunt = "";
        Set<String> all() { return want.keySet(); }
        private boolean indoors; private Boolean home;
        /** Only what can be made of the stores: no going out for anything. */
        public Get indoors() { indoors = true; return this; }
        /** When all of it cannot be had: this many, and if not even those, as many as there is stuff for. The goal is a sum with what I own, and somebody may use that up meanwhile. */
        public Get least(int n) { least = n; return this; }
        /** So many are really wanted, the rest is a round number for next time: not when that eats what there is little of. */
        public Get really(int n) { really = n; return this; }
        private int really;
        private static final Pattern DEAR = Pattern.compile("ender_(pearl|eye)|diamond|emerald|netherite|nether_star|electron_tube|precision|blaze|shulker|amethyst|quartz");
        static boolean dear(String id) { return DEAR.matcher(Names.path(id)).find(); }
        private static boolean eats(Resolver.Plan q, Map<String, Integer> ow, String id) {
            Map<String, Integer> use = new HashMap<>(); Set<String> made = new HashSet<>();
            for (Resolver.Act a : q.acts) { a.needs().forEach((k, v) -> use.merge(k, v, Integer::sum)); made.add(a.way.out); }
            for (var e : use.entrySet()) if (!e.getKey().equals(id) && !made.contains(e.getKey()) && (ow.getOrDefault(e.getKey(), 0) < 64 || DEAR.matcher(Names.path(e.getKey())).find())) return true;
            return false;
        }
        private int least;
        /** What was wanting for the rest, in parts. */ String lacks = "";
        private boolean fits(Resolver.Plan q) { return q.ok() && !q.acts.isEmpty() && !(indoors && q.acts.stream().anyMatch(Resolver.Act::raw)); }
        /** As many as go, with the plan for them. Null when it is none at all. */
        private Object[] fewer(Resolver z, Recipes r, Resolver.World w, String id, Map<String, Integer> ow) {
            int base = ow.getOrDefault(id, 0), top = Math.min(least, want.get(id) - base), lo = 0, hi = top; Resolver.Plan good = null;
            if (top <= 0) return null;
            for (int n = top; lo < hi; n = (lo + hi + 1) / 2) { Resolver.Plan q = z.plan(new TreeMap<>(Map.of(id, base + n)), new HashMap<>(ow)); if (fits(q)) { good = q; lo = n; } else hi = n - 1; }
            if (lo < top) lacks = lacking(r, w, id, base + top, ow);
            return good == null ? null : new Object[] {good, base + lo, lo};
        }
        /** Given plenty of what stops it, how much of that would go in? */
        private String lacking(Recipes r, Resolver.World w, String id, int n, Map<String, Integer> ow) {
            Map<String, Integer> gift = new LinkedHashMap<>(), all = new HashMap<>(ow);
            for (int i = 0; i < 5; i++) {
                Resolver.Plan q = new Resolver(r, w, all).plan(new TreeMap<>(Map.of(id, n)), new HashMap<>(all));
                Set<String> more = new LinkedHashSet<>(q.impossible.keySet()); if (indoors) for (Resolver.Act a : q.acts) if (a.raw()) more.add(a.way.out);
                more.remove(id);
                if (more.isEmpty()) {
                    if (!q.ok()) return "";
                    Map<String, Integer> use = new HashMap<>(); for (Resolver.Act a : q.acts) need(a, a.runs).forEach((k, v) -> use.merge(k, v, Integer::sum));
                    StringJoiner j = new StringJoiner(", "); for (String k : gift.keySet()) { int m = use.getOrDefault(k, 0) - ow.getOrDefault(k, 0); if (m > 0) j.add(m + " " + Names.path(k).replace('_', ' ')); }
                    return j.toString();
                }
                for (String k : more) { if (gift.containsKey(k)) return ""; gift.put(k, 1); all.merge(k, 100000, Integer::sum); }
            }
            return "";
        }
        /** Not worth going out for this one. */
        Get stayFor(String id) { noHunt = id; return this; }
        /** All that goes into this job: not to be left in some chest on the way. */
        final Set<String> using = new HashSet<>();
        private int fumbles, suits;
        /** Trouble that says nothing about whether the thing can be made that way. */
        static boolean clumsy(String n) { return n.matches("(?s).*(will not go there|crosshair|stuck|no way there|no clear way|cannot get (to|at|off|a clear)|I cannot get|not getting anywhere|nothing to place it against|too far to work out|took too long|standing in the way|already there|no room|did not end up).*") && !n.startsWith("searched"); }
        private Map<String, Integer> hand;
        /** Hand over only this much, though the goal counts what was owned before. */
        Get just(Map<String, Integer> l) { hand = new LinkedHashMap<>(l); return this; }
        Get just(String id, int n) { hand = Map.of(id, n); note = n + " " + id; return this; }
        public void childDone(Task c, boolean good) { if (!good && !c.name.equals("stow") && !c.name.equals("deposit") && !c.note.startsWith("bag is full")) { ok = false; childNote = c.note; } if (c.name.equals("stow") && !good) noStow = b.tick + (b.bag.free() < 2 ? 200 : 2400); }
        private long noStow, noToss, toolAt;
        private Map<String, Integer> own() {
            Map<String, Integer> m = b.owned(true);
            if (reserve != null) {
                if (held == null) { held = new HashMap<>(); reserve.forEach((k, v) -> { int n = Math.min(v, m.getOrDefault(k, 0)); if (n > 0 && !want.containsKey(k)) held.put(k, n); }); }
                held.forEach((k, v) -> m.merge(k, -v, Integer::sum));
            }
            m.values().removeIf(v -> v <= 0);
            return m;
        }
        private Map<String, Integer> reserve, held;
        /** Things somebody else waits for: what lies there of them now is not mine to use up. What I make of them on the way is. */
        public Get leave(Map<String, Integer> l) { reserve = l; return this; }
        private Map<String, Integer> missing(Map<String, Integer> own) { return Site.minus(want, own); }
        public R tick(Out out) {
            if (b.recipes == null) { if (!b.recipesLoading || ++idle > 600) return fail("recipe file is not loaded: " + b.recipeProblem); return R.RUN; }
            Map<String, Integer> own = own();
            if (missing(own).isEmpty()) {
                if (deliver && !delivered) {
                    delivered = true;
                    if (b.bag.free() < 2) b.push(new Tasks.Deposit(b, "junk", 0, null), "making room");
                    if (bring(b, hand != null ? hand : want, "to hand over")) return R.RUN;
                }
                return done("got " + text(want));
            }
            delivered = false;
            // some of the meals are eaten while I bake: what is there is enough, no journey for one more ear of wheat
            if (now != null && ok && want.keySet().stream().allMatch(Work::meal) && (now.way.kind == Resolver.Kind.CRAFT || now.way.kind == Resolver.Kind.SMELT) && meal(now.way.out)) baked = true;
            if (now == null) ok = true;
            if (now != null) {
                // back from doing one thing
                if (!ok) {
                    ok = true;
                    String k = now.way.key();
                    if (clumsy(childNote) && ++fumbles < 7) {
                        // the hands or the feet failed, not the recipe: the same again from another spot
                        b.log("get: " + now + " did not work out here: " + childNote);
                        now = null; plan = null;
                        b.push(Tasks.stepAside(b), "another spot");
                        return R.RUN;
                    }
                    // a furnace that was emptied, or ran out of fuel, says nothing against smelting: a second chance before another recipe
                    if (now.way.kind == Resolver.Kind.SMELT && smeltFails++ % 2 == 0) { b.log("get: " + now + " went wrong, once more: " + childNote); now = null; plan = null; return R.RUN; }
                    int n = bad.merge(k, 1, Integer::sum);
                    if (now.way.kind == Resolver.Kind.BENCH) b.benchFails++;
                    // a backpack that picks things up by itself has swallowed what was lying there: a look into it before I call it lost
                    if (b.me.hasPack() && packLooks < 8 && b.tick - b.packSeen > 60 && childNote.matches("(?s).*(ran out of|gave nothing|I have no ).*")) { packLooks++; bad.merge(k, -1, Integer::sum); b.log("get: " + now + ": " + childNote + ". Perhaps it went into my backpack"); now = null; plan = null; b.push(new Tasks.LookInPack(b).within(30), "did it go into my backpack?"); return R.RUN; }
                    b.log("get: " + now + " went wrong: " + childNote);
                    if (now.way.kind == Resolver.Kind.GATHER || now.way.kind == Resolver.Kind.HUNT) { b.wishes.remove(now.way.out); b.wishes.put(now.way.out, (int) Math.max(1, Math.ceil(now.runs * now.way.makes))); }
                    if (childNote.startsWith("searched within")) {
                        // a whole search turned up none of these, and it would have shown the other kinds of tree as well
                        banned.add(k);
                        if (Names.isLog(now.way.block) && b.recipes.pack != null) { Set<String> seen = b.world(banned).seen; for (Resolver.Way w : b.recipes.pack.ways) if (w.kind == Resolver.Kind.GATHER && Names.isLog(w.block) && !seen.contains(w.block)) banned.add(w.key()); }
                    }
                    // the machine turns and nothing comes of it: no use in trying that again for the next loaf
                    if (childNote.contains("nothing more came out") && (n >= 2 || b.badWays.containsKey(k))) { banned.add(k); b.badWays.put(k, b.tick + 72000); } else if (childNote.contains("nothing more came out")) b.badWays.put(k, 0L);
                    // made with the wrong one of several stones: the plan picks another by itself now, the recipe is all right
                    if (childNote.startsWith("that made ")) { bad.remove(k); if (wrong++ < 5) { now = null; plan = null; return R.RUN; } }
                    // the knife cut nothing: this recipe is not known here, and the next one who wants it need not find out again
                    if (childNote.contains("gave nothing")) { banned.add(k); b.badWays.put(k, b.tick + 72000); }
                    if (n >= 2 && !now.way.out.equals("minecraft:cobblestone")) banned.add(k); // try to do it some other way from now on
                    if (++fails > 12) return fail("gave up on " + text(want) + ": " + childNote);
                }
                now = null;
                plan = null;
            }
            if (b.bag.free() < 5 && !b.outdoors() && Tasks.Toss.rubble(b).size() >= 3 && b.tick > noToss) { noToss = b.tick + 1200; b.push(new Tasks.Toss(b), "bag is filling up"); return R.RUN; }
            if (plan == null) {
                if (!planning) {
                    planning = true; planAt = b.tick;
                    ready = null;
                    b.badWays.forEach((k, v) -> { if (v > b.tick) banned.add(k); });
                    Resolver.World w = b.world(banned);
                    Map<String, Integer> ow = new HashMap<>(own), wa = new TreeMap<>(want);
                    // counts on the shelf are taken into account by the plan itself
                    Recipes r = b.recipes;
                    Map<String, Integer> here = below(own);
                    b.pool.execute(() -> {
                        try {
                            Resolver.Plan q = here == null ? null : new Resolver(r, w, here).plan(wa, new HashMap<>(here));
                            // down in the mine: what can be smelted and made from the bag is made there, whatever lies in the chests at home
                            if (q == null || !q.ok() || q.acts.isEmpty() || q.acts.stream().anyMatch(x -> x.way.kind != Resolver.Kind.CRAFT && x.way.kind != Resolver.Kind.SMELT)) q = new Resolver(r, w, ow).plan(wa, ow);
                            Object[] f = least > 0 && wa.size() == 1 && !fits(q) ? fewer(new Resolver(r, w, ow), r, w, wa.keySet().iterator().next(), ow) : null;
                            if (f == null && really > 0 && really < least && wa.size() == 1) {
                                String id = wa.keySet().iterator().next(); int base = ow.getOrDefault(id, 0); if (base + really < wa.get(id) && eats(q, ow, id)) { Resolver.Plan z = new Resolver(r, w, ow).plan(new TreeMap<>(Map.of(id, base + really)), new HashMap<>(ow)); if (fits(z)) f = new Object[] {z, base + really, really, "no more than needed, it takes what there is little of"}; }
                            } else if (f != null && really > 0 && (Integer) f[2] > really) {
                                String id = wa.keySet().iterator().next(); int base = ow.getOrDefault(id, 0); Resolver.Plan z = new Resolver(r, w, ow).plan(new TreeMap<>(Map.of(id, base + really)), new HashMap<>(ow)); if (fits(z)) { f = new Object[] {z, base + really, really, "no more than needed, there is not much to make it from"}; lacks = ""; }
                            }
                            ready = f != null ? f : new Object[] {q};
                        }
                        catch (Throwable t) { b.log("resolver failed: " + t); Resolver.Plan p = new Resolver.Plan(); p.impossible.put("plan", "" + t); ready = new Object[] {p}; }
                    });
                }
                if (ready == null || b.tick - planAt < b.planDelay) { b.rest(out); return R.RUN; }
                planning = false;
                plan = (Resolver.Plan) ready[0];
                if (ready.length > 1) {
                    String id = want.keySet().iterator().next(); int n = (Integer) ready[1];
                    if (n < want.get(id)) { b.log(ready.length > 3 ? "get: " + ready[2] + " " + id + ", " + ready[3] : "get: " + want.get(id) + " " + id + " is more than there is stuff for" + (lacks.isEmpty() ? "" : " (" + lacks + " short)") + ", so " + ready[2] + " of them"); want.put(id, n); hand = Map.of(id, (Integer) ready[2]); least = (Integer) ready[2]; }
                }
                using.clear(); using.addAll(want.keySet());
                for (Resolver.Act q : plan.acts) { using.add(q.way.out); using.addAll(q.pick); }
                if (!plan.ok()) {
                    StringJoiner j = new StringJoiner("; ");
                    plan.impossible.forEach((k, v) -> j.add(k + " " + v));
                    return fail((lacks.isEmpty() ? "" : "I lack " + lacks + "; ") + "cannot get " + text(want) + ": " + j + (childNote.isEmpty() ? "" : ". Last trouble: " + childNote));
                }
                if (!noHunt.isEmpty() && plan.acts.stream().anyMatch(q -> q.raw() && q.way.out.equals(noHunt))) return fail("no " + noHunt + " at home, and no journey for it");
                if (indoors) { StringJoiner o = new StringJoiner(", "); for (Resolver.Act q : plan.acts) if (q.raw()) o.add((int) Math.ceil(q.amount - 1e-9) + " " + Names.path(q.way.out).replace('_', ' ')); if (o.length() > 0) return fail((lacks.isEmpty() ? "" : "I lack " + lacks + "; ") + "I would have to go out for " + o); }
                // at his building nobody wanders off for a cane or an ore by himself. What he asked for by its own name he wants fetched
                if (!indoors && (home == null ? home = b.athis() : home)) {
                    StringJoiner o = new StringJoiner(", "); for (Resolver.Act q : plan.acts) if (q.raw() && !want.containsKey(q.way.out)) o.add((int) Math.ceil(q.amount - 1e-9) + " " + Names.path(q.way.out).replace('_', ' '));
                    if (o.length() > 0) { String t = "for " + text(want) + " I lack " + o + ". I would have to leave the castle for that, so I wait. Put some into the store, or say get " + o.toString().replaceAll("^(\\d+) ([^,]+).*", "$2").replace(' ', '_') + " and I go"; b.say.accept(t); return fail(t); }
                }
                if (baked && plan.acts.stream().anyMatch(q -> q.raw())) return done("enough for now: " + meals(b) + " meals");
                if (plan.acts.isEmpty()) { if (++idle > 20) return fail("the plan is empty but things are missing"); plan = null; return R.RUN; }
            }
            // tools before armour and anything else: without a pickaxe nothing more comes in
            if (b.tick > toolAt && !want.containsKey("minecraft:iron_pickaxe") && b.stackDepth() < 24) {
                toolAt = b.tick + 100;
                boolean metal = want.keySet().stream().anyMatch(i -> i.startsWith("minecraft:iron_") && !i.endsWith("_ingot")) || now == null && plan.acts.stream().anyMatch(q -> q.way.kind == Resolver.Kind.CRAFT && q.way.out.startsWith("minecraft:iron_"));
                if (metal && b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap() && i.left() > 20) == 0 && b.bag.count("minecraft:raw_iron") + b.bag.count("minecraft:iron_ingot") >= 3 && !b.hasOther(this, "get")) {
                    toolAt = b.tick + 3000;
                    plan = null;
                    b.push(new Get(b, Map.of("minecraft:iron_pickaxe", own.getOrDefault("minecraft:iron_pickaxe", 0) + 1), true).within(300), "tools before armour");
                    return R.RUN;
                }
            }
            if (b.bag.free() < 5 && b.tick > noStow && !b.hasTask("stow") && (b.bag.free() < 1 || ready(plan) == null)) { plan = null; b.push(new Stow(b), "bag is filling up"); return R.RUN; }
            Resolver.Act a = oneBlock(plan, pick(plan));
            note = text(want) + ": " + a + (plan.acts.size() > 1 ? ", then " + (plan.acts.size() - 1) + " more steps" : "");
            String say = a.way.kind + a.way.out;
            if (!say.equals(lastSay)) { lastSay = say; b.event("get_step", note); }
            if (Radiation.worn(b) < 4 && (Radiation.hot(a.way.out) || a.pick.stream().anyMatch(Radiation::hot))) {
                if (++suits > 3) return fail("I will not touch " + a.way.out + " without a radiation suit: " + (childNote.isEmpty() ? "I could not get one" : childNote));
                Map<String, Integer> miss = new TreeMap<>();
                List<ItemView> bag = b.me.bag();
                for (int k = 0; k < 4; k++) if (!bag.get(39 - k).id.equals(Radiation.SUIT.get(k)) && b.bag.count(Radiation.SUIT.get(k)) == 0) miss.put(Radiation.SUIT.get(k), 1);
                b.push(miss.isEmpty() ? new Radiation.SuitUp(b) : new Get(b, miss, true), "protection first, " + a.way.out + " is radioactive");
                plan = null;
                return R.RUN;
            }
            if (TOUR && !a.raw() && b.tick > tourAt && !Tasks.Surface.deep(b)) {
                Map<String, Integer> l = tour(plan);
                if (l.size() > 1) { tourAt = b.tick + 1200; plan = null; b.push(new Tasks.Fetch(b, l).keep(using).within(600), "all of it in one round"); return R.RUN; }
            }
            now = a;
            start(a);
            return R.RUN;
        }
        static final boolean TOUR = !Boolean.getBoolean("NOTOUR");
        private long tourAt;
        /** What the next steps take out of chests, all together: one round past the chests instead of one for each step. */
        private Map<String, Integer> tour(Resolver.Plan p) {
            Map<String, Integer> bag = b.owned(false), made = new HashMap<>(), all = b.owned(true), l = new LinkedHashMap<>();
            int room = b.bag.free() - 5, steps = 0;
            for (Resolver.Act a : p.acts) {
                if (a.raw() || a.pick.isEmpty()) break;
                // what is laid out in the terminal itself need not be carried round
                Map<String, Integer> q = need(a, a.runs); if (a.way.kind == Resolver.Kind.CRAFT && a.way.grid != null) q = Terminal.rest(b, q, a.way.grid.small());
                for (var e : q.entrySet()) {
                    int n = e.getValue();
                    for (Map<String, Integer> from : List.of(bag, made)) { int k = Math.min(n, from.getOrDefault(e.getKey(), 0)); if (k > 0) { from.merge(e.getKey(), -k, Integer::sum); n -= k; } }
                    if (n > 0) l.merge(e.getKey(), n, Integer::sum);
                }
                made.merge(a.way.out, (int) Math.floor(a.amount), Integer::sum);
                if (++steps > 24) break;
            }
            Map<String, Integer> own = b.owned(false);
            l.replaceAll((k, v) -> Math.min(v, all.getOrDefault(k, 0) - own.getOrDefault(k, 0)));
            l.values().removeIf(v -> v <= 0);
            for (var i = l.entrySet().iterator(); i.hasNext();) { int s = (i.next().getValue() + 63) / 64; if (s > room) i.remove(); else room -= s; }
            return l;
        }
        /** What I have with me deep down, when it is enough to set up shop there; else null. */
        private Map<String, Integer> below(Map<String, Integer> own) {
            if (!Tasks.Surface.deep(b)) return null;
            Map<String, Integer> m = b.owned(false);
            int wood = 0; boolean fuel = false;
            for (var e : m.entrySet()) { if (Names.isLog(e.getKey())) wood += 4 * e.getValue(); else if (e.getKey().endsWith("_planks")) wood += e.getValue(); fuel |= e.getKey().equals("minecraft:coal") || e.getKey().equals("minecraft:charcoal"); }
            if (m.getOrDefault("minecraft:crafting_table", 0) == 0 && wood < 4) return null;
            if (!fuel || m.getOrDefault("minecraft:furnace", 0) == 0 && m.getOrDefault("minecraft:cobblestone", 0) < 8) for (String k : List.of("minecraft:raw_iron", "minecraft:raw_copper", "minecraft:raw_gold")) m.remove(k);
            for (String k : want.keySet()) if (own.getOrDefault(k, 0) > 0) m.put(k, own.get(k)); // the goal counts what is at home too
            return m;
        }
        /** Something that was asked for and only has to be put together from what is in the bag: at once, it is of use on me and not as metal. */
        private Resolver.Act ready(Resolver.Plan p) {
            Map<String, Integer> own = b.owned(false);
            if (held != null) { Map<String, Integer> all = own(); own.replaceAll((k, v) -> held.containsKey(k) ? Math.min(v, all.getOrDefault(k, 0)) : v); }
            for (Resolver.Act a : p.acts) {
                if (a.way.kind != Resolver.Kind.CRAFT || a.runs < 1 || !want.containsKey(a.way.out)) continue;
                boolean all = true;
                for (var e : need(a, a.runs).entrySet()) all &= own.getOrDefault(e.getKey(), 0) >= e.getValue();
                if (all) return a;
            }
            return null;
        }
        /** Raw things that are known to be close go first, the rest in order. */
        private Resolver.Act pick(Resolver.Plan p) {
            Resolver.Act done = ready(p);
            if (done != null) return done;
            Resolver.Act best = null;
            double bd = 1e9;
            for (Resolver.Act a : p.acts) {
                if (!a.raw()) break;
                double d = a.way.kind == Resolver.Kind.GATHER ? b.nearestKnown(a.way.block.isEmpty() ? a.way.word : a.way.block + ">" + a.way.out) : 400;
                if (Names.isLog(a.way.out)) d *= 0.5; // wood first: everything else needs tools
                if (d < bd) { bd = d; best = a; }
            }
            if (best != null && Names.isLog(best.way.out)) {
                // wood in the bag is used up before I go for more, of another tree perhaps: make what it is good for already
                Map<String, Integer> own = b.owned(false);
                for (Resolver.Act a : p.acts) if (a.way.kind == Resolver.Kind.CRAFT && a.runs > 0) {
                    boolean wood = false;
                    int k = a.runs;
                    for (var e : need(a, 1).entrySet()) { k = Math.min(k, own.getOrDefault(e.getKey(), 0) / Math.max(1, e.getValue())); wood |= Names.isLog(e.getKey()) || e.getKey().endsWith("_planks"); }
                    if (!wood || k < 1) continue;
                    if (k == a.runs) return a;
                    Resolver.Act part = new Resolver.Act();
                    part.way = a.way; part.runs = k; part.amount = k * a.way.makes; part.pick.addAll(a.pick);
                    return part;
                }
                Resolver.Act a = held(p, own);
                if (a != null) return a;
            }
            return best != null ? best : p.acts.get(0);
        }
        /** Part of the list made from the kind of wood I carry, though the plan would take another for all of it. */
        private Resolver.Act held(Resolver.Plan p, Map<String, Integer> own) {
            for (Resolver.Act a : p.acts) {
                if (a.way.kind != Resolver.Kind.CRAFT || a.way.grid == null || a.way.out.endsWith("_planks")) continue;
                for (int i = 0; i < a.pick.size() && i < a.way.in.size(); i++) {
                    if (!a.pick.get(i).endsWith("_planks")) continue;
                    double n = a.way.in.get(i).n();
                    for (String id : a.way.in.get(i).any()) {
                        if (!id.endsWith("_planks")) continue;
                        String kind = id.substring(0, id.length() - 7), log = kind + "_log";
                        int have = own.getOrDefault(id, 0), logs = own.getOrDefault(log, 0), k = (int) Math.min(a.runs, (have + 4 * logs) / n);
                        if (k < 1) continue;
                        boolean rest = true;
                        for (int j = 0; j < a.pick.size(); j++) if (j != i) rest &= own.getOrDefault(a.pick.get(j), 0) >= Math.ceil(a.way.in.get(j).n() * k);
                        if (!rest) continue;
                        Resolver.Act t = new Resolver.Act();
                        if (have >= Math.ceil(n * k)) { t.way = a.way; t.runs = k; t.pick.addAll(a.pick); t.pick.set(i, id); }
                        else {
                            if (b.recipes.pack == null) continue;
                            for (Resolver.Way y : b.recipes.pack.ways) if (y.kind == Resolver.Kind.CRAFT && y.out.equals(id) && y.grid != null && y.in.size() == 1 && y.in.get(0).any().contains(log)) { t.way = y; break; }
                            if (t.way == null) continue;
                            t.runs = (int) Math.ceil((n * k - have) / t.way.makes); t.pick.add(log);
                        }
                        t.amount = t.runs * t.way.makes;
                        return t;
                    }
                }
            }
            return null;
        }
        /** Steps that are done to one and the same block, one after the other: a log is stripped and then gets its alloy, and is broken once at the end. */
        private List<Resolver.Act> chain = List.of();
        private static boolean onBlock(Resolver.Act a) { return a.way.kind == Resolver.Kind.STRIP || a.way.kind == Resolver.Kind.APPLY; }
        private Resolver.Act oneBlock(Resolver.Plan p, Resolver.Act a) {
            chain = List.of();
            for (int guard = 0; guard < 20 && onBlock(a); guard++) {
                List<Resolver.Act> l = new ArrayList<>(List.of(a));
                int first = p.acts.indexOf(a), end = first;
                if (first < 0) return a;
                while (true) {
                    String out = l.get(l.size() - 1).way.out;
                    Resolver.Act next = null;
                    boolean only = !want.containsKey(out);
                    // two kinds of casing out of one kind of log: the first of them now, the other after it
                    for (Resolver.Act q : p.acts) if (q.pick.contains(out)) { only &= q.way.kind == Resolver.Kind.APPLY && q.pick.get(0).equals(out); if (next == null) next = q; }
                    if (!only || next == null || l.contains(next)) break;
                    l.add(next); end = Math.max(end, p.acts.indexOf(next));
                }
                if (l.size() == 1) return a;
                // what goes onto it is made before the log goes down
                Resolver.Act other = null;
                for (int i = first + 1; i < end && other == null; i++) if (!l.contains(p.acts.get(i))) other = p.acts.get(i);
                if (other == null) { chain = l; return a; }
                a = other;
            }
            return a;
        }
        private void startChain(String why) {
            Resolver.Act f = chain.get(chain.size() - 1);
            int k = Math.min(f.runs, 16), left = k;
            Map<String, Integer> own = b.owned(true), m = new LinkedHashMap<>();
            Map<String, String> before = new LinkedHashMap<>();
            for (int i = chain.size() - 1; i >= 0; i--) {
                Resolver.Act c = chain.get(i);
                if (c.pick.size() > 1) m.merge(c.pick.get(1), left, Integer::sum);
                int t = i == 0 ? left : Math.min(left, own.getOrDefault(c.pick.get(0), 0));
                if (t > 0) m.merge(c.pick.get(0), t, Integer::sum);
                left -= t;
            }
            for (int i = 0; i < chain.size() - 1; i++) before.put(chain.get(i).pick.get(0), chain.get(i).way.kind == Resolver.Kind.STRIP ? "axe" : chain.get(i).pick.get(1));
            if (!bring(b, m, why)) b.push(new Apply(b, f.pick.get(0), f.pick.get(1), f.way.out, k).before(before), why);
        }
        private void start(Resolver.Act a) {
            if (chain.size() > 1 && chain.get(0) == a) { startChain("for " + text(want)); return; }
            Resolver.Way y = a.way;
            int n = (int) Math.min(Integer.MAX_VALUE, a.amount);
            String why = "for " + text(want);
            // the generator can turn out as many as we like, once there is one to show it
            if (n > 16 && !y.recipe.equals("generator") && b.stations.maker(y.out) != null && b.owned(true).getOrDefault(y.out, 0) == 0 && want.size() + n > 17) { b.push(new Get(b, Map.of(y.out, 1), true), "one to set the generator with"); return; }
            switch (y.kind) {
                case GATHER -> {
                    Stations.Built farm = b.stations.ripe(y.out, b.me.x(), b.me.z(), b.tick);
                    if (farm != null && Math.hypot(farm.x - b.me.x(), farm.z - b.me.z()) < 200) { farm.reaped = b.tick; b.push(new Reap(b, farm).within(500), "the farm may have it already " + why); return; }
                    if (!a.pick.isEmpty() && b.bag.count(i -> y.in.get(0).any().contains(i.id) && i.left() > 5) == 0 && bring(b, Map.of(a.pick.get(0), 1), "a tool " + why)) return;
                    if (y.out.equals("minecraft:obsidian") && b.nearestKnown("minecraft:obsidian") > 60) { if (Cast.rim(b, 90) != null || Cast.rim(b, 340) != null) { b.push(new Cast(b, Math.min(a.runs, 14)), why); return; } }
                    if (b.plan.on && y.out.equals("minecraft:raw_iron")) n = Math.max(n, BATCH ? !b.plan.finished.contains("iron") ? 26 : !b.plan.finished.contains("cannon") ? 72 : 48 : n >= 24 ? n : b.plan.finished.contains("iron") ? 24 : 12); // what the next steps need as well: every way down costs food, wood and five minutes, one more vein costs one
                    if (b.plan.on && n < 24 && b.plan.finished.contains("cannon") && y.out.equals("create:raw_zinc")) n = 24; // the next machines need it too, and the way down is long
                    if (b.plan.on && y.out.equals("minecraft:raw_gold") && n < 9) n = 9;
                    if (Names.isLog(y.out) && n < 8) { int k = 0; for (var e : b.owned(false).entrySet()) if (Names.isLog(e.getKey())) k += e.getValue(); if (k < 4) n = 8; } // a whole tree while I am at it: table, tools and sticks all need it
                    Task t = y.block.isEmpty() ? new Tasks.Gather(b, y.word, Math.min(n, 128)) : Tasks.gather(b, y.block, y.out, Math.min(n, 128));
                    if (t instanceof Tasks.Gather g) {
                        g.reach(120);
                        g.needs((int) Math.min(n, a.amount));
                        if (y.out.equals("minecraft:obsidian")) { long[] seenAt = {-99}; g.halt(i -> { if (!Cast.lava(i) || b.tick - seenAt[0] < 40) return false; seenAt[0] = b.tick; return Cast.rim(b, 48) != null; }); }
                        // any wood will do unless this kind was asked for by name
                        String kind = Names.isLog(y.out) ? Names.path(y.out).replaceAll("_(log|stem|wood|hyphae)$", "") : "";
                        if (!kind.isEmpty() && want.keySet().stream().noneMatch(k -> Names.path(k).startsWith(kind + "_") || Names.path(k).startsWith("stripped_" + kind))) g.or(i -> i.is(Cells.LOG) && !i.id.equals(y.block));
                    }
                    b.push(t, why);
                }
                case SLICE -> { int k = Math.min(a.runs, 16); if (!bring(b, need(a, k), why)) b.push(new Slice(b, a.pick.get(0), a.pick.get(1), y.out, k), why); }
                case HANDMILL -> { int k = Math.min(a.runs, 8); if (!bring(b, need(a, k), why)) b.push(new HandMill(b, a.pick.get(0), y.out, k), why); }
                case COMPOST -> { int k = Math.min(a.runs, 2); if (!bring(b, need(a, k), why)) b.push(new Compost(b, a.pick.get(0), k), why); }
                case SAND -> { int k = Math.min(a.runs, 8); if (!bring(b, need(a, k), why)) b.push(new Sand(b, a.pick.get(0), y.out, k), why); }
                case BENCH -> {
                    int k = Math.min(a.runs, 256), real = y.station.equals(Bench.SMITH) ? 3 : 1;
                    Map<String, Integer> m = new LinkedHashMap<>();
                    for (int i = 0; i < real; i++) m.merge(a.pick.get(i), (int) Math.ceil(y.in.get(i).n() * k - 1e-9), Integer::sum);
                    // the bench itself comes along when none stands near
                    if (a.pick.size() > real && b.nearestKnown(a.pick.get(real)) > 48) m.merge(a.pick.get(real), 1, Integer::sum);
                    if (y.station.equals(Bench.CUTTER)) { Chests.Rec pk = b.me.hasPack() ? b.chests.pack() : null; if (pk != null && pk.cutter && b.cutFails < 3 && pk.items.getOrDefault(a.pick.get(0), 0) >= a.runs) { b.cutFails++; b.push(new PackCut(b, a.pick.get(0), y.out, n).within(60 + n / 40), why); return; } }
                    if (!bring(b, m, why)) b.push(new Bench(b, y.station, a.pick.subList(0, real), y.out, k), why);
                }
                case CATCH -> { int k = Math.min(a.runs, 8); if (!bring(b, need(a, k), why)) b.push(new Catch(b, k), why); }
                case HUNT -> b.push(new Tasks.Hunt(b, 64).only(Set.of(y.word.split(",")), y.out, Math.min(n, 48)), why);
                case FILL -> { int k = Math.max(1, Math.min(a.runs, 16)); if (!bring(b, Map.of("minecraft:bucket", k), why)) b.push(new Fill(b, y.word).many(k), why); }
                case STRIP -> { int k = Math.min(a.runs, 16); Map<String, Integer> m = Map.of(a.pick.get(0), k); if (!bring(b, m, why)) b.push(new Strip(b, a.pick.get(0), y.out, k), why); }
                case APPLY -> { int k = Math.min(a.runs, 16); Map<String, Integer> m = need(a, k); if (!bring(b, m, why)) b.push(new Apply(b, a.pick.get(0), a.pick.get(1), y.out, k), why); }
                case CRAFT -> {
                    int k = a.runs;
                    for (int i = 0; i < a.pick.size(); i++) k = Math.min(k, Math.max(1, (int) (256 / y.in.get(i).n())));
                    k = Math.max(1, Math.min(k, (int) (512 / y.makes)));
                    if (bring(b, Terminal.rest(b, need(a, k), y.grid.small()), why)) return;
                    Recipes.Make m = new Recipes.Make();
                    m.item = y.out; m.station = "CRAFT"; m.recipe = y.recipe; m.runs = k; m.makes = y.makes; m.grid = y.grid;
                    List<String> pick = new ArrayList<>();
                    for (List<String> s : y.grid.slots()) { String p = ""; if (!s.isEmpty()) for (int i = 0; i < y.in.size(); i++) if (y.in.get(i).any().equals(s)) p = a.pick.get(i); pick.add(p); }
                    m.pick = pick;
                    m.inputs.putAll(need(a, k));
                    b.push(new Tasks.CraftStep(b, m, 0), why);
                }
                case SMELT -> b.push(new SmeltMany(b, a.pick.get(0), y.out, Math.min(a.runs, 1024)), why);
                case STATION -> {
                    if (y.recipe.equals("generator")) { b.push(new Generate(b, b.stations.maker(y.out), y.out, Math.min(n, Math.max(64, (b.bag.free() - 4) * 48))), why); return; }
                    if (!y.chain.isEmpty()) {
                        int k = Math.min(a.runs, 16);
                        double all = 0; for (int[] q : y.steps) all += q[2] / 1000.0 * y.loops;
                        if (all > 0) k = Math.max(1, Math.min(k, (int) (1 / all + 1e-6)));
                        Stations.Built belt = y.line > 0 ? b.stations.find("LINE", "", Set.of()) : null;
                        if (!bring(b, need(a, k), why)) b.push(belt != null ? UseStation.line(b, belt, y, a.pick, k) : new Chain(b, a, k), why);
                        return;
                    }
                    Stations.Built s = b.stations.find(y.station, y.heat, y.fluids);
                    if (s == null) { ok = false; childNote = "the " + y.station + " station is gone"; return; }
                    int k = a.runs;
                    for (Resolver.In in : y.in) k = Math.min(k, Math.max(1, (int) (256 / Math.max(0.01, in.n()))));
                    if (y.grid != null) k = 1;
                    if (y.station.equals("PACK") && y.in.size() > 1 && b.recipes.pack != null) for (int i = 0; i < y.in.size(); i++) k = Math.max(1, Math.min(k, (int) (b.recipes.pack.square(a.pick.get(i)) / Math.max(0.01, y.in.get(i).n()))));
                    if (y.station.equals("SEQ")) k = Math.min(k, 4);
                    if (y.station.equals("TFMG_SILICON")) k = Math.min(k, 16); // the furnace holds 64
                    if (y.station.startsWith("SCOOP ")) { if (!bring(b, need(a, 1), why)) b.push(new Scoop(b, s, y.out, a.pick.get(1)), why); return; }
                    if (y.pour > 0) { Stations.Module t = b.stations.modules.get(s.id); k = Math.max(1, Math.min(k, (int) (Math.min(4, (t == null ? 8000 : t.tankMax) / 1000.0) / y.pour + 1e-6))); }
                    Map<String, Integer> m = need(a, k);
                    if (bring(b, m, why)) return;
                    Stations.Module mod = b.stations.modules.get(s.id);
                    String pickOne = null;
                    if (mod != null && mod.filter != null) {
                        // several recipes start from the same thing: a sample of the wanted one in the filter decides. Without a sample one round of everything gives one
                        String from = a.pick.get(0);
                        Set<String> all = new HashSet<>();
                        for (Resolver.Way q : b.recipes.pack == null ? List.<Resolver.Way>of() : b.recipes.pack.ways) if (q.kind == Resolver.Kind.STATION && q.station.equals("SAW") && q.in.size() == 1 && q.in.get(0).any().contains(from)) all.add(q.out);
                        if (all.size() < 2) pickOne = "";
                        else if (b.bag.count(y.out) > 0) pickOne = y.out;
                        else if (b.owned(true).getOrDefault(y.out, 0) > 0 && bring(b, Map.of(y.out, 1), why)) return;
                        else { pickOne = ""; int have = b.owned(true).getOrDefault(from, 0); k = Math.max(k, Math.min(have, all.size())); m = need(a, k); if (bring(b, m, why)) return; b.log("saw: no sample of " + y.out + ", " + all.size() + " recipes take " + from); }
                    }
                    UseStation u = new UseStation(b, s, m, pickOne != null && pickOne.isEmpty() && k > a.runs ? Map.of(y.out, 1) : Map.of(y.out, Math.max(1, (int) Math.floor(k * y.makes * (y.makes == Math.rint(y.makes) ? 1 : 0.75)))), k, !y.heat.isEmpty() && !y.heat.equals("none"));
                    u.filter = pickOne;
                    if (mod.held(1) != null) for (int i = 1; i < a.pick.size(); i++) if (mod.held(i) != null) u.places.put(a.pick.get(i), mod.held(i));
                    if (y.station.equals("SEQ")) u.half = y.word;
                    if (y.pour > 0) { String f = y.fluids.iterator().next().substring(6); boolean plain = f.startsWith("minecraft:"); u.fluid = plain ? Names.path(f) : f; u.pour = y.pour * k; String keep = plain ? "minecraft:bucket" : f + "_bucket"; m.remove(keep); u.leave(keep); }
                    if (y.grid != null) for (List<String> q : y.grid.slots()) { String p = ""; if (!q.isEmpty()) for (int i = 0; i < y.in.size(); i++) if (y.in.get(i).any().equals(q)) p = a.pick.get(i); u.cells.add(p); u.width = y.grid.w(); }
                    b.push(u, why);
                }
            }
        }
        private static Map<String, Integer> need(Resolver.Act a, int runs) { Map<String, Integer> m = new LinkedHashMap<>(); for (int i = 0; i < a.pick.size(); i++) m.merge(a.pick.get(i), (int) Math.ceil(a.way.in.get(i).n() * runs - 1e-9), Integer::sum); return m; }
    }

    static final boolean BATCH = Boolean.getBoolean("BATCH"); // tried over 16 worlds: 9.2 steps with it and 9.2 without, and more time spent on iron
    // ---------------------------------------------------------------- storage

    /** Empty the bag into chests with room, adding a chest to the storage area when there is none. */
    public static final class Stow extends Task {
        private int tries, looks; private boolean packed;
        private long placed = Long.MIN_VALUE;
        public Stow(Brain b) { super(b, "stow"); }
        /** Down in the mine: a chest in the wall, no walk home for it. */
        Stow here() { here = true; return this; }
        private boolean here;
        public void childDone(Task c, boolean good) { if (!good) { note = c.note; tries++; } }
        public R tick(Out out) {
            int f = b.bag.free();
            if (f >= 14 || tries == 0 && f >= 12) return done("put things away");
            // the backpack is right here, home is not
            if (!packed && b.me.hasPack()) {
                Chests.Rec pk = b.chests.pack(); if (pk == null && looks++ == 0) { b.push(new Tasks.LookInPack(b).within(20), "room in the backpack?"); return R.RUN; }
                packed = true; if (pk != null && pk.free >= 4) { b.push(new Tasks.Deposit(b, "junk", 0, Chests.PACK).within(60), "into the backpack"); return R.RUN; }
            }
            // in the middle of a building I do not carry its walls home: what is made goes to the cannon next
            if (b.hasTask("cannon") && f >= 1) return done("the rest is for the cannon");
            if (!tossed && Tasks.Toss.rubble(b).size() >= 2) { tossed = true; b.push(new Tasks.Toss(b), "rubble first"); return R.RUN; }
            // in another world than home there is no chest and often no wood for one: what is cheap goes, and if that is not enough the lot goes home through the portal
            if (b.home != null && !b.home.dim().equals(b.me.dimension())) {
                if (!light) { light = true; if (b.worths.known()) { b.push(new Tasks.Toss(b).cheap(32), "only the good things come along"); return R.RUN; } }
                if (f >= 4) return done("left the cheap things behind");
                if (!through && b.portals.containsKey(b.me.dimension())) { through = true; b.grant(12000); b.push(new Gate.Go(b, b.home.dim()).within(600), "home with a full bag"); return R.RUN; }
            }
            if (tries > 5) return fail("could not put things away: " + note);
            double[] at = b.home != null && b.home.dim().equals(b.me.dimension()) ? new double[] {P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())} : new double[] {b.me.x(), b.me.y(), b.me.z()};
            // everything lies at home, in one place. No chests left about in the land and in the mines: the cheap things go, and when that is not enough I walk home with the lot
            boolean base = b.home != null && b.home.dim().equals(b.me.dimension());
            if (base) {
                here = false;
                if (Math.hypot(at[0] - b.me.x(), at[2] - b.me.z()) > 24 || at[1] - b.me.y() > 12) {
                    if (!light && b.worths.known()) { light = true; b.push(new Tasks.Toss(b).cheap(24), "only the good things come along"); return R.RUN; }
                    if (light && f >= 5) return done("left the cheap things behind");
                    if (homed && tries > 2) return fail("I do not get home with it: " + note);
                    homed = true; b.grant(12000); b.push(new Tasks.GoHome(b).within(900), "home with a full bag"); return R.RUN;
                }
            }
            if (!here && !base && Tasks.Surface.deep(b) && at[1] - b.me.y() > 25) here = true; // the way home is longer than it looks
            double far = here ? 999 : Math.hypot(at[0] - b.me.x(), at[2] - b.me.z());
            // out here for food or a look round: a chest in the wild means walking this way twice more
            if (!here && b.home != null && far > 120 && far < 900 && !Tasks.Surface.deep(b) && !light && b.worths.known()) { light = true; b.push(new Tasks.Toss(b).cheap(32), "only the good things come along"); return R.RUN; }
            if (light && !base && f >= 5 && stage == 0) return done("left the cheap things behind");
            Set<String> ids = new HashSet<>();
            for (int s = 0; s < 36; s++) if (!b.me.bag().get(s).empty()) ids.add(b.me.bag().get(s).id);
            if (b.chests.room(ids, b.me.dimension(), b.me.x(), b.me.y(), b.me.z(), here ? 24 : far > 90 ? 70 : 200, Set.of()) != null && stage == 0) { stage = 1; before = f; b.push(new Tasks.Deposit(b, "junk", 0, null), "storage"); return R.RUN; }
            if (stage == 1) { stage = 0; if (f > before) return f >= (far > 60 ? 5 : 9) ? done("put things away") : R.RUN; if (far > 60 && f >= 5) return done("the rest is for the job"); tries++; }
            // more room needed
            if (placed != Long.MIN_VALUE && b.chests.get(b.me.dimension(), placed) != null) placed = Long.MIN_VALUE;
            if (placed != Long.MIN_VALUE) { long p = placed; placed = Long.MIN_VALUE; b.push(new Visit(b, "looking in the new chest", p, 200, (m, o) -> { b.chests.record(b.me.dimension(), p, "minecraft:chest", m); return R.DONE; }), "storage"); return R.RUN; }
            if (b.bag.count("minecraft:chest") == 0) {
                // planks need a place to lie in: with no room at all the cheapest stack goes first
                if (f < 2 && !squeezed) {
                    squeezed = true; String low = null; double lp = 1e9;
                    for (int s = 0; s < 36; s++) { ItemView v = b.me.bag().get(s); if (v.empty() || v.maxDamage > 0 || v.nutrition > 0 || Names.isLog(v.id) || v.id.endsWith("_planks") || b.wanted(v.id)) continue; double p = b.worths.price(v); if (p < lp) { lp = p; low = v.id; } }
                    if (low != null) { b.push(new Tasks.Toss(b).only(Set.of(low)), "room to make a chest"); return R.RUN; }
                }
                // wood for one in the bag: made right here, no walk for it
                boolean own = b.bag.count(i -> i.id.endsWith("_planks")) >= 8 || b.bag.count(i -> Names.isLog(i.id)) >= 2;
                // no wood down here: the cheap things go, and if that is not enough the bag goes home. Nobody climbs out for a tree to make a chest for the mine
                if (!own && Tasks.Surface.deep(b) && b.home != null) {
                    if (!light && b.worths.known()) { light = true; b.push(new Tasks.Toss(b).cheap(24), "no wood for a chest down here"); return R.RUN; }
                    if (!homed) { homed = true; here = false; b.grant(4000); b.push(new Tasks.GoHome(b), "home with a full bag"); return R.RUN; }
                }
                b.push(own && tries < 2 ? new Tasks.Craft(b, "minecraft:chest", 1, 0).within(60) : obtain(b, "minecraft:chest", 1), "storage"); return R.RUN;
            }
            if (far > 10 && far < 70) { b.push(new Tasks.GoHome(b), "storage"); return R.RUN; } // further out: a chest on the spot
            int[] s = far < 70 ? Storage.row(b) : null; // at home in the row with the others, not wherever I stand
            if (s == null) s = Tasks.spot(b);
            if (s == null) { tries++; b.push(Tasks.stepAside(b), "looking for room"); return R.RUN; }
            placed = P.pack(s[0], s[1], s[2]);
            b.push(new Tasks.Place(b, "minecraft:chest", s[0], s[1], s[2], true), "storage");
            // a chest with a stone on its lid does not open
            if (b.mem.info(s[0], s[1] + 1, s[2]).height > 0 && !b.me.openSky()) b.push(new Tasks.Mine(b, s[0], s[1] + 1, s[2]).within(30), "room for the lid");
            return R.RUN;
        }
        private int stage, before;
        private boolean tossed, light, through, homed, squeezed;
    }

    /** The chests at home fill up with things nobody will ever want: out with them, a bag at a time. */
    public static final class Purge extends Task {
        static final java.util.regex.Pattern JUNK = java.util.regex.Pattern.compile("minecraft:(rotten_flesh|mangrove_roots|muddy_mangrove_roots|mangrove_propagule|lily_pad|moss_carpet|mud|spider_eye|poisonous_potato|pufferfish|tropical_fish|dripstone_block|pointed_dripstone|fern|vine|.*_leaves|(?!oak).*_sapling|coarse_dirt|calcite|egg|feather|tripwire_hook|.*_sign|smooth_basalt|beetroot_seeds|stone_(?:axe|shovel|hoe|sword)|wooden_.*|tipped_arrow|potion|bowl)|[a-z_]+:(limestone|scoria|ochrum|barnacle_tooth|cigarette|tree_bark|.*_seeds)");
        private int rounds;
        private boolean full;
        private final Set<String> now = new HashSet<>();
        public Purge(Brain b) { super(b, "purge"); note = "clearing out the chests"; }
        static Map<String, Integer> junk(Brain b) {
            Map<String, Integer> m = new LinkedHashMap<>();
            for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && b.home != null && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 30 && !b.chests.machine.test(r) && !r.block.startsWith("lootr:"))
                for (var e : r.items.entrySet()) if ((JUNK.matcher(e.getKey()).matches() || !b.thrifty() && e.getKey().matches("minecraft:(stone|wooden)_(pickaxe|axe|shovel|sword|hoe)")) && b.worths.need(e.getKey()) <= 0 && !b.wanted(e.getKey())) m.merge(e.getKey(), e.getValue(), Integer::sum);
            return m;
        }
        /** Hardly a free place left at home, and a good part of it is rubbish. */
        static boolean due(Brain b) {
            if (b.home == null || !b.worths.known()) return false;
            int free = 0, n = 0;
            for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 30 && !b.chests.machine.test(r)) { free += r.free; n++; }
            return n > 2 && free < 12 && junk(b).size() >= 5;
        }
        public R tick(Out out) {
            if (full) { full = false; b.push(new Tasks.Toss(b).only(Set.copyOf(now)), "nobody needs that"); return R.RUN; }
            if (++rounds > 4 || b.bag.free() < 5) return done("cleared out the chests");
            Map<String, Integer> j = junk(b), l = new LinkedHashMap<>();
            int room = b.bag.free() - 2;
            for (var e : j.entrySet()) { int s = (e.getValue() + 63) / 64 + 1; if (room < s) break; room -= s; l.put(e.getKey(), e.getValue()); }
            if (l.isEmpty()) return done("cleared out the chests");
            now.clear(); now.addAll(l.keySet()); full = true;
            b.push(new Tasks.Fetch(b, l).within(200), "rubbish out of the chests");
            return R.RUN;
        }
    }

    /**
     * What lies at home by the chest load goes into blocks, nine to one: flint, coal, redstone. Only what can be taken apart again without losing any,
     * so nothing is gone by it, and two stacks stay as they are for the hand.
     */
    public static final class Compact extends Task {
        private static final int LOOSE = 128, FROM = 320;
        private final String id, block; private final int n; private int step, tries;
        Compact(Brain b, String id, String block, int n) { super(b, "compact"); this.id = id; this.block = block; this.n = n; note = n * 9 + " " + Names.path(id) + " into " + n + " blocks"; }
        public void childDone(Task c, boolean good) { if (!good) tries++; }
        public static Compact due(Brain b) {
            if (b.home == null || b.recipes == null || b.recipes.pack == null) return null;
            Map<String, Integer> at = new HashMap<>();
            for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && !b.chests.machine.test(r) && !b.chests.closed.test(r) && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 48) r.items.forEach((k, v) -> at.merge(k, v, Integer::sum));
            String best = null, into = null; int most = FROM;
            for (var e : at.entrySet()) {
                if (e.getValue() < most) continue;
                for (Resolver.Way u : Resolver.packed(b.recipes).getOrDefault(e.getKey(), List.of())) {
                    String q = u.in.get(0).any().get(0);
                    if (u.makes != 9 || q.equals(e.getKey())) continue;
                    // nine in and nine out, by hand on a table, and both ways the same thing
                    boolean nine = false; for (Resolver.Way y : b.recipes.pack.ways) if (y.kind == Resolver.Kind.CRAFT && y.out.equals(q) && y.makes == 1 && y.in.size() == 1 && y.in.get(0).n() == 9 && y.in.get(0).any().contains(e.getKey())) nine = true;
                    if (nine) { most = e.getValue(); best = e.getKey(); into = q; break; }
                }
            }
            if (best == null) return null;
            int slots = Math.min(8, b.bag.free() - 4);
            int k = Math.min((most - LOOSE) / 9, slots * 64 / 9);
            return k < 8 ? null : new Compact(b, best, into, k);
        }
        public R tick(Out out) {
            if (tries > 2) return fail("it does not work out");
            if (step == 0) { step = 1; if (b.bag.count(id) < n * 9) { b.push(new Tasks.Withdraw(b, id, n * 9 - b.bag.count(id), null).within(200), "out of the chests"); return R.RUN; } }
            if (step == 1) { step = 2; int k = Math.min(n, b.bag.count(id) / 9); if (k == 0) return fail("I did not get any " + id); b.push(new Get(b, Map.of(block, b.owned(true).getOrDefault(block, 0) + k), true).just(block, b.bag.count(block) + k).within(200), "nine to one"); return R.RUN; }
            if (step == 2) { step = 3; b.push(new Tasks.Deposit(b, "junk", 0, null).within(120), "back into the chests"); return R.RUN; }
            b.event("packed", note);
            return done(note);
        }
    }

    /** A row of chests at home. */
    public static final class Storage extends Task {
        /** The next free place in the rows of chests west of home, or null. */
        static int[] row(Brain b) {
            if (b.home == null || !b.home.dim().equals(b.me.dimension())) return null;
            int hx = P.x(b.home.pos()), hy = P.y(b.home.pos()), hz = P.z(b.home.pos());
            for (int row = 0; row < 4; row++) for (int k = 0; k < 6; k++) for (int dy = 1; dy >= -1; dy--) {
                int x = hx - 3 - row * 3, z = hz - 5 + k * 2, y = hy + dy;
                if (b.avoid.getOrDefault(P.pack(x, y, z), 0L) > b.tick || !b.mem.known(x, y, z) || !b.mem.info(x, y, z).is(Cells.AIR | Cells.REPLACEABLE) || b.mem.info(x, y, z).is(Cells.WATER) || b.mem.info(x, y + 1, z).height > 0 || b.mem.info(x, y - 1, z).height < 0.8) continue;
                b.avoid.put(P.pack(x, y, z), b.tick + 2400);
                return new int[] {x, y, z};
            }
            return null;
        }
        private final int n;
        private int tries;
        private long placed = Long.MIN_VALUE;
        private String last = "";
        public Storage(Brain b, int n) { super(b, "storage"); this.n = n; note = n + " chests at home"; }
        public void childDone(Task c, boolean good) { if (!good) { tries++; last = c.note; if (c instanceof Tasks.Place) placed = Long.MIN_VALUE; } }
        public R tick(Out out) {
            if (b.home == null) return fail("no home set");
            if (tries > 6) return fail(last);
            if (placed != Long.MIN_VALUE && b.chests.get(b.me.dimension(), placed) != null) placed = Long.MIN_VALUE;
            if (placed != Long.MIN_VALUE) { long p = placed; placed = Long.MIN_VALUE; b.push(new Visit(b, "looking in the new chest", p, 200, (m, o) -> { b.chests.record(b.me.dimension(), p, "minecraft:chest", m); return R.DONE; }), "storage"); return R.RUN; }
            long near = b.chests.all.values().stream().filter(r -> r.dim.equals(b.me.dimension()) && !b.chests.machine.test(r) && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 20).count();
            if (near >= n) return done(near + " chests at home");
            if (b.bag.count("minecraft:chest") == 0) { if (!bring(b, Map.of("minecraft:chest", 1), "storage")) b.push(obtain(b, "minecraft:chest", 1), "storage"); return R.RUN; }
            if (Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) > 10) { b.push(new Tasks.GoHome(b), "storage"); return R.RUN; }
            // along a line west of home, with a gap so that lids open and doubles do not form
            int hx = P.x(b.home.pos()), hy = P.y(b.home.pos()), hz = P.z(b.home.pos());
            for (int row = 0; row < 4; row++) for (int k = 0; k < 6; k++) for (int dy = 1; dy >= -1; dy--) {
                int x = hx - 3 - row * 3, z = hz - 5 + k * 2, y = hy + dy;
                if (b.avoid.getOrDefault(P.pack(x, y, z), 0L) > b.tick || !b.mem.known(x, y, z) || !b.mem.info(x, y, z).is(Cells.AIR | Cells.REPLACEABLE) || b.mem.info(x, y, z).is(Cells.WATER) || b.mem.info(x, y + 1, z).height > 0 || !b.mem.info(x, y - 1, z).is(Cells.FULL)) continue;
                b.avoid.put(P.pack(x, y, z), b.tick + 2400);
                placed = P.pack(x, y, z);
                b.push(new Tasks.Place(b, "minecraft:chest", x, y, z, true), "storage");
                return R.RUN;
            }
            int[] s = Tasks.spot(b);
            if (s == null) { tries++; last = "no room for chests at home"; b.push(Tasks.stepAside(b), "looking for room"); return R.RUN; }
            placed = P.pack(s[0], s[1], s[2]);
            b.push(new Tasks.Place(b, "minecraft:chest", s[0], s[1], s[2], true), "storage");
            return R.RUN;
        }
    }
    /** Bring things of one kind together: whatever lies in several chests goes to the one that has most of it. */
    public static final class Sort extends Task {
        private int moves, tries;
        private String id = "";
        private long to;
        public Sort(Brain b) { super(b, "sort"); }
        public void childDone(Task c, boolean good) { if (!good) tries++; }
        public R tick(Out out) {
            if (tries > 6) return fail("sorting does not get on");
            if (moves >= 200) return done("sorted for a while, enough for now");
            if (!id.isEmpty()) { String k = id; id = ""; if (b.bag.count(k) > 0) b.push(new Tasks.Deposit(b, k, 0, to), "sorting"); return R.RUN; }
            Map<String, Chests.Rec> best = new HashMap<>();
            List<Chests.Rec> l = new ArrayList<>();
            for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && !b.chests.machine.test(r) && b.home != null && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 40) l.add(r);
            for (Chests.Rec r : l) for (var e : r.items.entrySet()) if (!best.containsKey(e.getKey()) || best.get(e.getKey()).items.get(e.getKey()) < e.getValue()) best.put(e.getKey(), r);
            for (Chests.Rec r : l) for (var e : r.items.entrySet()) {
                Chests.Rec t = best.get(e.getKey());
                if (t == r || t.free < 2 || b.avoid.getOrDefault(r.pos ^ e.getKey().hashCode(), 0L) > b.tick) continue;
                b.avoid.put(r.pos ^ e.getKey().hashCode(), b.tick + 6000);
                id = e.getKey(); to = t.pos; moves++;
                note = id + " to " + P.str(to);
                b.push(new Tasks.Withdraw(b, id, Math.min(e.getValue(), 640), r.pos), "sorting");
                return R.RUN;
            }
            return done("every kind has its chest, " + moves + " moves");
        }
    }

    // ---------------------------------------------------------------- food

    static final Map<String, String> RAW = Map.of("minecraft:beef", "minecraft:cooked_beef", "minecraft:porkchop", "minecraft:cooked_porkchop", "minecraft:mutton", "minecraft:cooked_mutton", "minecraft:chicken", "minecraft:cooked_chicken", "minecraft:rabbit", "minecraft:cooked_rabbit", "minecraft:cod", "minecraft:cooked_cod", "minecraft:salmon", "minecraft:cooked_salmon", "minecraft:potato", "minecraft:baked_potato");
    static boolean meal(String id) { return RAW.containsValue(id) || id.equals("minecraft:bread"); }
    /** Good meals we own, of whatever kind. */
    static int meals(Brain b) { int n = 0; for (var e : b.owned(true).entrySet()) if (meal(e.getKey())) n += e.getValue(); return n; }
    /** Cook the raw meat in the bag, all of it, in a furnace near by or one we put down and take along again. */
    public static final class Cook extends Task {
        private final Set<Long> old = new HashSet<>();
        private int kinds, fails;
        private boolean packed;
        private long mine = Long.MIN_VALUE;
        Cook(Brain b) { super(b, "cook"); for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(e.getIntValue()).is(Cells.FURNACE)) old.add(e.getLongKey()); }
        static int raw(Brain b) { return b.bag.count(i -> RAW.containsKey(i.id)); }
        static boolean can(Brain b) {
            if (b.tick < b.noCook || raw(b) == 0 || b.bag.count(i -> !RAW.containsKey(i.id) && Resolver.burn(i.id) > 0) == 0) return false;
            if (b.bag.count("minecraft:furnace") > 0 || b.bag.count("minecraft:cobblestone") >= 8 && b.recipes != null) return true;
            return Tasks.station(b, Cells.FURNACE, 40) != Long.MIN_VALUE;
        }
        public void childDone(Task c, boolean good) { if (!good && c.name.equals("smelt_many")) { fails++; b.noCook = b.tick + 3600; } }
        public R tick(Out out) {
            if (fails == 0 && kinds < 8) for (var e : RAW.entrySet()) {
                int k = b.bag.count(e.getKey());
                if (k == 0) continue;
                kinds++;
                note = k + " " + Names.path(e.getKey());
                b.grant(400 + k * 210);
                b.push(new SmeltMany(b, e.getKey(), e.getValue(), k), "before I eat it raw");
                return R.RUN;
            }
            if (!packed) {
                packed = true;
                for (var e : b.mem.notable.long2IntEntrySet()) {
                    long p = e.getLongKey();
                    if (!b.mem.cells().info(e.getIntValue()).is(Cells.FURNACE) || old.contains(p) || P.dist(p, b.me.x(), b.me.y(), b.me.z()) > 12 || b.nearHome(P.x(p), P.z(p))) continue;
                    b.push(new Tasks.Collect(b, i -> i.endsWith("furnace"), 6, 6).at_(p), "my furnace");
                    b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)), "taking my furnace along");
                    return R.RUN;
                }
            }
            return fails > 0 ? fail("could not cook here") : done("cooked");
        }
    }

    /** Hungry with nothing to eat: berries, animals, ripe wheat, whatever comes first. Nothing else matters until then. */
    public static final class Forage extends Task {
        private int legs, tries, ups, cooked, nights, loaf, fished;
        private int walks;
        private boolean chest, wheat, mown, gold, raws;
        private long bush = Long.MIN_VALUE, wait;
        private final double[] from;
        Forage(Brain b) { super(b, "forage"); from = new double[] {b.me.x(), b.me.z()}; }
        static boolean berries(Cells.Info i) { return i.is(Cells.RIPE) && i.id.endsWith(":sweet_berry_bush"); }
        private boolean prey(Sighting s) { return !b.foreign(P.floor(s.x), P.floor(s.z)) && s.animal && !s.baby && !s.named && !s.tame && !b.kept(s) && !s.heard && Tasks.Hunt.GAME.contains(Names.path(s.type)) && !(b.nearHome(P.floor(s.x), P.floor(s.z)) && b.cfg.spareHomeAnimals && b.me.food() > 6); }
        private int food() { int n = 0; for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && !i.riskyFood) n += i.nutrition * i.count; } return n; }
        public R tick(Out out) {
            Avatar a = b.me;
            note = "food " + a.food() + "/20, in the bag " + food();
            if (food() + a.food() >= 26) return done("enough to eat for now");
            // meat in the bag is a meal as soon as it is cooked: a furnace is eight stones away
            if (cooked < 2 && b.recipes != null) for (var e : RAW.entrySet()) {
                int k = b.bag.count(e.getKey());
                if (k < 2) continue;
                cooked++;
                b.push(new Get(b, Map.of(e.getValue(), b.owned(true).getOrDefault(e.getValue(), 0) + Math.min(k, 8)), true).within(150), "cooking what I have");
                return R.RUN;
            }
            // out in the dark with little health or no armour a walk for food costs more than it brings: under the ground until it is light
            boolean dark = a.hasSky() && a.dimension().equals("minecraft:overworld") && a.dayTime() > 12700 && a.dayTime() < 22800, frail = a.health() < 14 || a.armor() < 8;
            if (dark && frail && a.food() > 2 && Tasks.Surface.deep(b)) return fail("I look for food when it is light");
            // nothing grows down here: up my own stairs first, and the chest at home comes before any hunt
            if (Tasks.Surface.deep(b) && ups < 2) { ups++; b.push(new Tasks.Surface(b), "up for something to eat"); return R.RUN; }
            long t = a.dayTime();
            if (!b.nightWork() && a.hasSky() && t > 12300 && t < 23000 && b.outdoors()) return fail("it is too dark to look for food");
            if (!chest) {
                chest = true;
                for (String f : PlanRun.FOOD) if (b.chests.total(f, a.dimension()) > 0) { b.push(new Tasks.Withdraw(b, f, 12, null).within(200), "food"); return R.RUN; }
            }
            // hardly alive: the golden apple is for exactly that, and so is raw fish or meat that lies in a chest at home
            if (a.health() <= 7 && !gold) {
                gold = true;
                if (b.chests.total("minecraft:golden_apple", a.dimension()) > 0) { b.push(new Tasks.Withdraw(b, "minecraft:golden_apple", 1, null).within(200), "that heals"); return R.RUN; }
            }
            if (!raws) {
                raws = true;
                Map<String, Integer> l = new HashMap<>();
                for (var r : b.chests.all.values()) if (r.dim.equals(a.dimension()) && P.dist(r.pos, a.x(), a.y(), a.z()) < 110) for (var e : RAW.entrySet()) { int k = r.items.getOrDefault(e.getKey(), 0); if (k > 0) l.merge(e.getKey(), k, Integer::sum); }
                if (!l.isEmpty()) { l.replaceAll((k, v) -> Math.min(v, 8)); b.push(new Tasks.Fetch(b, l).within(200), "raw food from the chest"); return R.RUN; }
            }
            // the field that reaps itself may have some by now
            if (!mown) for (Stations.Built q : b.stations.built) if (q.id.startsWith("CROP") && q.tested && q.trouble.isEmpty() && q.dim.equals(a.dimension()) && b.tick - q.reaped > 2500 && Math.hypot(q.x - a.x(), q.z - a.z()) < 110) { mown = true; loaf = 0; b.push(new Reap(b, q).within(200), "wheat for bread"); return R.RUN; }
            // hay or wheat of my own is bread, and so is raw meat in a chest once it is cooked
            if (loaf < 2 && b.recipes != null) {
                loaf++;
                Map<String, Integer> my = new HashMap<>(b.owned(false));
                for (var r : b.chests.all.values()) if (r.dim.equals(a.dimension()) && P.dist(r.pos, a.x(), a.y(), a.z()) < 110) r.items.forEach((k, v) -> my.merge(k, v, Integer::sum)); // a bale at the other end of the country is no meal
                int n = my.getOrDefault("minecraft:hay_block", 0) * 3 + my.getOrDefault("minecraft:wheat", 0) / 3;
                if (n > 0) { b.push(new Get(b, Map.of("minecraft:bread", my.getOrDefault("minecraft:bread", 0) + Math.min(n, 16)), false).within(260), "bread from my hay"); return R.RUN; }
            }
            if (dark && frail && nights < 2) {
                nights++;
                b.grant(13000);
                b.push(new Tasks.Shelter(b).early(), "too dangerous out there to look for food now");
                return R.RUN;
            }
            // the water at the door before any walk through the country
            if (fished < 2 && !dark && (a.health() > 3 || b.threats.nearest() > 12) && Fish.can(b)) { fished++; b.grant(8000); b.push(new Fish(b, 12).within(560), "fish for now and for the way"); return R.RUN; }
            if (bush == Long.MIN_VALUE) {
                double[] bd = {60};
                b.scanNear(Forage::berries, 60, (p, d) -> { if (d < bd[0] && b.avoid.getOrDefault(p, 0L) <= b.tick) { bd[0] = d; bush = p; } });
                tries = 0;
            }
            Sighting s = null;
            for (Sighting q : b.vision.sightings.values()) if (prey(q) && (s == null || q.dist(a.x(), a.y(), a.z()) < s.dist(a.x(), a.y(), a.z()))) s = q;
            if (s != null && s.dist(a.x(), a.y(), a.z()) >= 74 && bush == Long.MIN_VALUE && walks++ < 8) {
                // far off, but there they are: over to them before anything else
                Tasks.Goto to = new Tasks.Goto(b, P.floor(s.x), null, P.floor(s.z), 24);
                b.push(to.within(110), "to the animals over there");
                return R.RUN;
            }
            if (s != null && s.dist(a.x(), a.y(), a.z()) < 80 && (bush == Long.MIN_VALUE || s.dist(a.x(), a.y(), a.z()) < P.dist(bush, a.x(), a.y(), a.z()) + 12)) { bush = Long.MIN_VALUE; b.push(new Tasks.Hunt(b, 2).within(90), "food"); return R.RUN; }
            if (bush != Long.MIN_VALUE) {
                int x = P.x(bush), y = P.y(bush), z = P.z(bush);
                if (!berries(b.mem.info(x, y, z)) || tries > 5) {
                    b.avoid.put(bush, b.tick + 6000);
                    long q = bush; bush = Long.MIN_VALUE;
                    b.nav.stop();
                    b.push(new Tasks.Collect(b, i -> i.endsWith("berries"), 6, 8).at_(q), "berries");
                    return R.RUN;
                }
                at(bush);
                note += ", picking berries";
                if (P.dist(bush, a.x(), a.eyeY(), a.z()) > 3.4) {
                    Nav.State q = Tasks.walk(b, out, new Goal.Near(x, y, z, 2.2), Tasks.travel(b).dig(false));
                    if (q == Nav.State.FAILED) { b.nav.stop(); b.avoid.put(bush, b.tick + 6000); bush = Long.MIN_VALUE; }
                    if (q != Nav.State.MOVING) b.nav.stop();
                    if (q != Nav.State.ARRIVED) return R.RUN;
                }
                b.nav.stop();
                out.lookAt(a, x + 0.5, y + 0.4, z + 0.5);
                out.precise = true;
                Avatar.Cross c = a.cross();
                if (c != null && c.block() && c.x() == x && c.y() == y && c.z() == z && b.tick > wait && !b.bag.held().id.endsWith("bone_meal")) { out.useTap = true; wait = b.tick + 14; tries++; }
                else if (b.tick > wait + 80) { wait = b.tick; tries++; }
                return R.RUN;
            }
            if (!wheat && b.recipes != null) {
                wheat = true;
                int[] n = {0};
                b.scanNear(i -> i.is(Cells.RIPE) && Names.path(i.id).equals("wheat"), 60, (p, d) -> n[0]++);
                if (n[0] >= 3) { b.push(new Get(b, Map.of("minecraft:bread", b.bag.count("minecraft:bread") + Math.min(4, n[0] / 3)), false).within(200), "bread"); return R.RUN; }
            }
            if (++legs > 12) return fail("I found nothing to eat");
            b.push(new Tasks.Explore(b, 90, 1, null, Forage::berries).until(this::prey).outside().within(new double[] {from[0], from[1], 130}), "looking for food");
            return R.RUN;
        }
    }
    /** So many good meals, from whatever animals there are, or bread. */
    public static final class Food extends Task {
        private final int n;
        private int hunts, tries, bread, nights, hayTry, fished;
        private String last = "";
        public Food(Brain b, int n) { super(b, "food"); this.n = n; }
        public void childDone(Task c, boolean good) { if (!good) { tries++; last = c.note; } }
        public R tick(Out out) {
            int have = meals(b);
            note = have + "/" + n + " meals";
            if (have >= n) return done(have + " meals in store");
            Map<String, Integer> own = b.owned(true);
            int raw = 0;
            for (String r : RAW.keySet()) raw += own.getOrDefault(r, 0);
            if (tries > 5) return fail(last);
            long t = b.me.dayTime();
            if (raw == 0 && b.me.hasSky() && b.me.dimension().equals("minecraft:overworld") && t > (b.nightWork() ? 12700 : 11000) && t < 23000 && (!b.nightWork() || b.me.health() < 14 || b.me.armor() < 8) && nights++ < 2) {
                // animals are looked for in the morning
                b.grant(13000);
                b.push(new Tasks.Shelter(b).early(), "too late in the day to go hunting");
                return R.RUN;
            }
            if (raw > 0 && (raw + have >= n || hunts >= 4 || raw >= 24)) {
                for (var e : RAW.entrySet()) { int k = own.getOrDefault(e.getKey(), 0); if (k > 0) { b.push(new Get(b, Map.of(e.getValue(), own.getOrDefault(e.getValue(), 0) + Math.min(k, n - have)), false).within(150), "cooking"); return R.RUN; } }
            }
            if (b.me.hasSky() && t > 11800 && t < 23000 && b.me.food() > 9 && b.me.dimension().equals("minecraft:overworld")) return done(have + " meals, more in the morning");
            // hay in a chest far away is no meal: an animal is always nearer
            Map<String, Integer> my = new HashMap<>(b.owned(false));
            for (var r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) < 110) r.items.forEach((k, v) -> my.merge(k, v, Integer::sum));
            int loaves = my.getOrDefault("minecraft:hay_block", 0) * 3 + my.getOrDefault("minecraft:wheat", 0) / 3;
            if (loaves > 0 && hayTry++ < 3) { b.push(new Get(b, Map.of("minecraft:bread", own.getOrDefault("minecraft:bread", 0) + Math.min(loaves, Math.max(4, n - have))), false).within(120), "bread"); return R.RUN; }
            // wheat that stands ripe near by is quicker than looking for animals
            boolean[] ripe = {false};
            b.scanNear(i -> i.is(Cells.RIPE) && Names.path(i.id).equals("wheat"), 60, (p, d) -> ripe[0] = true);
            if (ripe[0] && bread++ < 2) { b.push(new Get(b, Map.of("minecraft:bread", own.getOrDefault("minecraft:bread", 0) + Math.min(8, n - have)), false).within(300), "bread"); return R.RUN; }
            if (have >= n * 3 / 5 && have >= 4 && fished > 0) return done(have + " meals will do");
            if (fished < 4 && Fish.can(b)) { fished++; b.grant(9000); b.push(new Fish(b, Math.max(10, n - have - raw)).within(560), "fish, there is water near by"); return R.RUN; }
            // twice round and not one: they do not live here
            if (hunts >= 4 && have == 0 && raw == 0 && b.plan.on && b.me.dimension().equals("minecraft:overworld") && Trek.none(b) && ++b.barrenLand >= 2 && b.tick > b.trekAt) { b.barrenLand = 0; b.trekAt = b.tick + 24000; hunts = 1; tries = 0; fished = 0; b.grant(60000); b.push(new Trek(b).within(2400), "no animals live here"); return R.RUN; }
            if (hunts >= 4) return fail(have > 0 ? "only " + have + " meals, there are no animals about" : "there are no animals about");
            hunts++;
            b.push(new Tasks.Hunt(b, Math.max(2, (n - have - raw + 1) / 2)).within(420), "meat");
            return R.RUN;
        }
    }

    // ---------------------------------------------------------------- clothes

    private static final List<String> PIECES = List.of("boots", "leggings", "chestplate", "helmet"), METAL = List.of("leather", "golden", "chainmail", "iron", "diamond", "netherite");
    private static int worth(ItemView i, boolean nether) {
        if (i.empty()) return -1;
        String p = Names.path(i.id);
        int u = p.lastIndexOf('_');
        if (p.contains("anti_radiation_")) return 1; // better than nothing, worse than any metal
        if (u < 0 || i.maxDamage > 0 && i.left() < 12) return 0;
        // one piece of gold keeps piglins calm
        if (nether && p.equals("golden_helmet")) return 20;
        return 1 + METAL.indexOf(p.substring(0, u));
    }
    /** A job that puts on better armour or a shield from the bag, or null when nothing is better. */
    static Task wear(Brain b, boolean nether) {
        List<ItemView> bag = b.me.bag();
        if (bag.size() < 41 || Radiation.worn(b) > 0 && Radiation.carried(b) > 0) return null;
        for (int k = 0; k < 4; k++) for (int s = 0; s < 36; s++) if (!bag.get(s).empty() && bag.get(s).id.endsWith("_" + PIECES.get(k)) && worth(bag.get(s), nether) > Math.max(0, worth(bag.get(36 + k), nether))) return new Wear(b, nether);
        if (bag.get(40).empty()) for (int s = 0; s < 36; s++) if (bag.get(s).kind.equals("shield")) return new Wear(b, nether);
        return null;
    }
    /** The hotbar in the same order all the time, like people keep it: sword, pickaxe, axe, shovel, blocks, torches, food, bucket, and one for the rest. */
    static int[] untidy(Brain b) {
        List<ItemView> bag = b.me.bag();
        String[] kinds = {"sword", "pickaxe", "axe", "shovel"};
        // over there an empty burner is a tool like the sword: whatever I am there for, a blaze may stand round the next corner
        if (b.me.dimension().equals("minecraft:the_nether")) {
            int at = -1; for (int s = 35; s >= 0; s--) if (bag.get(s).id.equals("create:empty_blaze_burner") && !bag.get(s).empty()) at = s;
            if (at > 8) return new int[] {at, 8};
        }
        for (int h = 0; h < 8; h++) {
            int best = -1;
            double bv = fits(bag.get(h), h, kinds);
            // tools: the best one. The rest: anything that fits may stay
            if (h > 3 && bv > 0) continue;
            for (int s = 0; s < 36; s++) if (s != h && !bag.get(s).empty()) { double v = fits(bag.get(s), h, kinds); if (v > bv) { bv = v; best = s; } }
            if (best >= 0) return new int[] {best, h};
        }
        return null;
    }
    private static double fits(ItemView i, int h, String[] kinds) {
        if (i.empty()) return 0;
        if (h < 4) return i.kind.equals(kinds[h]) && !i.spent() ? 1 + i.maxDamage : 0;
        return switch (h) {
            case 4 -> i.building ? i.count : 0;
            case 5 -> i.kind.equals("torch") ? i.count : 0;
            case 6 -> i.nutrition > 0 && !i.riskyFood ? i.nutrition : 0;
            default -> i.id.endsWith("water_bucket") ? 2 : i.id.equals("minecraft:bucket") ? 1 : 0;
        };
    }
    public static final class Tidy extends Task {
        private long wait;
        private int swaps;
        Tidy(Brain b) { super(b, "tidy"); note = "my hotbar"; }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); }
        public R tick(Out out) {
            if (b.tick < wait) return R.RUN;
            wait = b.tick + 4 + b.rnd.nextInt(4);
            MenuView m = b.me.menu();
            if (m != null && !m.kind.equals("inventory")) { b.me.closeMenu(); return R.RUN; }
            int[] u = untidy(b);
            if (u == null || swaps > 9) { if (m != null) { b.me.closeMenu(); return R.RUN; } return done("in order"); }
            if (m == null) { if (swaps > 0 || ++opened > 3) return done("as good as it gets"); b.me.openInventory(); return R.RUN; }
            if (m.mine[u[0]] < 0) { swaps = 99; return R.RUN; }
            swaps++;
            b.me.swap(m.mine[u[0]], u[1]);
            return R.RUN;
        }
        private int opened;
    }
    public static final class Wear extends Task {
        private final boolean nether;
        private long wait;
        private int clicks;
        Wear(Brain b, boolean nether) { super(b, "wear"); this.nether = nether; }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); }
        public R tick(Out out) {
            if (b.tick < wait) return R.RUN;
            wait = b.tick + 5 + b.rnd.nextInt(5);
            MenuView m = b.me.menu();
            if (m != null && !m.kind.equals("inventory")) { b.me.closeMenu(); return R.RUN; }
            if (m == null) { if (wear(b, nether) == null) return done("dressed"); if (++clicks > 16) return fail("it will not go on"); b.me.openInventory(); return R.RUN; }
            List<ItemView> bag = b.me.bag();
            if (++clicks > 16) { b.me.closeMenu(); return fail("it will not go on"); }
            for (int k = 0; k < 4; k++) {
                int best = -1;
                for (int s = 0; s < 36; s++) if (!bag.get(s).empty() && bag.get(s).id.endsWith("_" + PIECES.get(k)) && worth(bag.get(s), nether) > Math.max(0, worth(bag.get(36 + k), nether)) && (best < 0 || worth(bag.get(s), nether) > worth(bag.get(best), nether))) best = s;
                if (best < 0) continue;
                // in the inventory screen the head is slot 5 and the feet are slot 8
                b.me.click(bag.get(36 + k).empty() ? m.mine[best] : 8 - k, 0, Avatar.Click.QUICK);
                return R.RUN;
            }
            if (bag.get(40).empty()) for (int s = 0; s < 36; s++) if (bag.get(s).kind.equals("shield")) { b.me.swap(m.mine[s], 40); return R.RUN; }
            b.me.closeMenu();
            return R.RUN;
        }
    }

    // ---------------------------------------------------------------- furnaces

    /** Any amount, spread over several furnaces, coming back for the results. */
    public static final class SmeltMany extends Task {
        public boolean patient() { return true; }
        private final String in, outId;
        private final int n;
        private final List<Long> ovens = new ArrayList<>();
        private final Map<Long, Integer> loaded = new HashMap<>();
        private int given, got, turn, tries, setup;
        private long next, moved;
        private String err = "";
        public SmeltMany(Brain b, String in, String outId, int n) { super(b, "smelt_many"); this.in = in; this.outId = outId; this.n = n; note = n + " " + outId; moved = b.tick; had = b.bag.count(outId); slow = ticks("furnace"); for (String o : new String[] {"blast_furnace", "smoker"}) { int t = ticks(o); if (t > 0 && t < slow) { quick = "minecraft:" + o; fast = t; } } }
        /** A whole block of ore takes nine times as long as one lump: fuel and patience go by what the recipe says. */
        private final int slow; private int fast; private String quick = "";
        private int ticks(String oven) { return b.recipes == null || b.recipes.book == null ? oven.equals("furnace") ? 200 : 0 : b.recipes.book.cookTicks(in, outId, oven); }
        private int per(long p) { return !quick.isEmpty() && b.mem.info(P.x(p), P.y(p), P.z(p)).id.equals(quick) ? fast : slow; }
        /** So many of them burn on one piece of this. A quick oven eats its fuel as much faster as it cooks. */
        private double burn(String id) { return Resolver.burn(id) * 200 / Math.max(200, slow); }
        private long patience() { return Math.max(2600, slow * 2L); }
        private final int had;
        private boolean dry;
        private long trip;
        public void childDone(Task c, boolean good) { if (trip > 0) { moved += Math.max(0, b.tick - trip); if (moved > b.tick) moved = b.tick; trip = 0; } if (aside) { aside = false; return; } if (!good) { err = c.note; tries++; if (c instanceof Visit && c.target != null) { long p = P.pack(P.floor(c.target[0]), P.floor(c.target[1]), P.floor(c.target[2])); if (loaded.getOrDefault(p, 0) == 0) { b.avoid.put(p, b.tick + 6000); setup = 0; turn = 0; } } } }
        private boolean aside;
        private long asideAt;
        /** While the furnaces burn: wood, stone or ore that I can see from here. Never a search, only what is close. */
        private Task chore() {
            if (!b.plan.on) return null; // on an errand for him nothing is dug up that he did not ask for
            long left = next - b.tick;
            if (left < 240 || b.tick < asideAt || b.threats.near() || b.bag.free() < 4 || b.me.health() < 10) return null;
            asideAt = b.tick + 200;
            Map<String, Integer> own = b.owned(true);
            int secs = (int) Math.min(70, left / 20);
            String best = null; double bd = 30;
            for (var e : b.mem.notable.long2IntEntrySet()) {
                long p = e.getLongKey();
                Cells.Info i = b.mem.cells().info(e.getIntValue());
                if (!i.is(Cells.ORE) || b.shut(p) || !b.bag.canHarvest(e.getIntValue())) continue;
                double d = P.dist(p, b.me.x(), b.me.y(), b.me.z()) + Math.abs(P.y(p) - b.me.y()) * 2;
                if (d < bd) { bd = d; best = i.id; }
            }
            if (best != null) return new Tasks.Gather(b, best, 4).within(secs);
            int logs = 0; for (var e : own.entrySet()) if (Names.isLog(e.getKey())) logs += e.getValue();
            boolean[] tree = {false}, rock = {false};
            b.scanNear(i -> i.is(Cells.LOG), 22, (p, d) -> tree[0] = true);
            if (logs < 48 && tree[0]) return new Tasks.Gather(b, "logs", 8).within(secs);
            b.scanNear(i -> i.id.equals("minecraft:stone"), 12, (p, d) -> rock[0] = true);
            if (own.getOrDefault("minecraft:cobblestone", 0) < 128 && rock[0] && b.bag.count(i -> i.kind.equals("pickaxe")) > 0) return new Tasks.Gather(b, "minecraft:cobblestone", 24).within(secs);
            return null;
        }
        private String fuel() { String best = null; double bv = 0; for (ItemView i : b.me.bag()) if (!i.empty() && !i.id.equals(in) && Resolver.burn(i.id) > bv) { bv = Resolver.burn(i.id); best = i.id; } return best; }
        public R tick(Out out) {
            note = got + "/" + n + " " + outId;
            if (got >= n) return done("smelted " + got + " " + outId);
            // fuel in the hand before the ore goes in, or the ore stays behind in a furnace far down
            if (given == 0 && !askedFuel && fuel() == null && b.bag.count(in) > 0) { askedFuel = true; trip = b.tick; if (fetchFuel()) return R.RUN; trip = 0; }
            if (tries > 6) return fail(err.isEmpty() ? "the furnaces are not working" : err);
            if (b.tick - moved > patience() && inside() > 0 && rescue < 2) { rescue++; moved = b.tick; next = 0; trip = 0; b.log("smelt: back to what I left in the furnace"); }
            if (b.tick - moved > patience()) return fail("the furnaces are not cooking " + in);
            int wantOvens = Math.min(b.cfg.maxFurnaces, (n + 15) / 16);
            if (setup == 0 && !dug && n > 40 && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 80) > 0) {
                // stone for enough furnaces is a minute of work and saves many of waiting
                dug = true;
                int near = b.owned(true).getOrDefault("minecraft:furnace", 0);
                for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(e.getIntValue()).is(Cells.FURNACE) && !b.shut(e.getLongKey()) && P.dist(e.getLongKey(), b.me.x(), b.me.y(), b.me.z()) < 48) near++;
                int k = (Math.min(4, wantOvens) - near) * 8 - b.owned(true).getOrDefault("minecraft:cobblestone", 0) + (in.equals("minecraft:cobblestone") ? n : 0);
                if (k > 0) { b.push(new Tasks.Gather(b, "minecraft:cobblestone", k), "for furnaces"); return R.RUN; }
            }
            if (setup == 0) {
                List<long[]> l = new ArrayList<>();
                for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(e.getIntValue()).is(Cells.FURNACE) && !b.shut(e.getLongKey())) { double d = P.dist(e.getLongKey(), b.me.x(), b.me.y(), b.me.z()); if (d < 48) l.add(new long[] {e.getLongKey(), (long) (d * 10)}); }
                // a blast furnace or a smoker that cooks this does it in half the time: before any plain one
                if (!quick.isEmpty()) b.scanNear(i -> i.id.equals(quick), 40, (p, d) -> { if (!b.shut(p) && !b.foreign(p) && b.avoid.getOrDefault(p, 0L) <= b.tick) l.add(new long[] {p, (long) (d * 10) - 100000}); });
                l.sort(Comparator.comparingLong(a -> a[1]));
                ovens.clear();
                for (long[] a : l) if (ovens.size() < wantOvens && (ovens.isEmpty() || P.dist(ovens.get(0), P.x(a[0]), P.y(a[0]), P.z(a[0])) < 18)) ovens.add(a[0]);
                if (ovens.size() < wantOvens && more < wantOvens * 3) {
                    more++;
                    if (b.bag.count("minecraft:furnace") == 0) { if (!(Tasks.Surface.deep(b) && b.bag.count("minecraft:cobblestone") >= 8) && bring(b, Map.of("minecraft:furnace", 1), "smelting")) return R.RUN; int can = b.owned(true).getOrDefault("minecraft:cobblestone", 0) - (in.equals("minecraft:cobblestone") ? n : 0); if (ovens.isEmpty() || can >= 8) { b.push(obtain(b, "minecraft:furnace", Math.max(1, Math.min(wantOvens - ovens.size(), can / 8))), "smelting"); return R.RUN; } }
                    else { int[] s = Tasks.spot(b); if (s == null) { b.push(Tasks.stepAside(b), "room for a furnace"); return R.RUN; } b.push(new Tasks.Place(b, "minecraft:furnace", s[0], s[1], s[2], true), "smelting"); return R.RUN; }
                }
                if (ovens.isEmpty()) return fail("I have no furnace" + (err.isEmpty() ? "" : ": " + err));
                setup = 1;
            }
            boolean close = b.chests.all.values().stream().anyMatch(r -> r.dim.equals(b.me.dimension()) && r.items.getOrDefault(in, 0) > 0 && P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) < 30);
            // the rest lies far away: first take out what is in here, or it is left behind
            if (b.bag.count(in) == 0 && given < n && !close && inside() == 0 && got > 0) return done("smelted " + got + " " + outId + ", the rest is elsewhere");
            if (b.bag.count(in) == 0 && given < n && given <= got + inside() && (close || inside() == 0)) {
                if (bring(b, Map.of(in, Math.min(n - given, 512)), "smelting")) { if (++fetched > 12) return fail("ran out of " + in); return R.RUN; }
                if (inside() == 0) return got > 0 ? done("smelted " + got + " " + outId + ", then ran out of " + in) : fail("ran out of " + in);
            }
            if (dry && fuel() == null && b.tick >= next && !askedFuel) {
                askedFuel = true; trip = b.tick;
                if (fetchFuel()) return R.RUN;
                trip = 0;
            }
            if (b.tick < next) {
                Task t = chore();
                if (t != null) { aside = true; b.push(t, "while the furnaces burn"); return R.RUN; }
                b.rest(out); return R.RUN;
            }
            long p = ovens.get(turn);
            int was = got;
            b.push(new Visit(b, "tending a furnace", p, 900, (m, o) -> tend(p, m)), "smelting");
            if (++turn >= ovens.size()) { turn = 0; next = b.tick + (given >= n || b.bag.count(in) == 0 ? Math.min(1400, (long) pace() * Math.max(1, most() - (most() > 8 ? most() / 2 : 0)) + 10) : pace() < 200 ? pace() : 200); }
            return R.RUN;
        }
        private int pace() { int t = 1; for (long p : ovens) t = Math.max(t, per(p)); return t; }
        private int rescue;
        private boolean fetchFuel() {
            int n = (int) Math.ceil(this.n * Math.max(200, slow) / 200.0);
            for (String f : List.of("minecraft:coal", "minecraft:charcoal")) if (bring(b, Map.of(f, Math.min(64, n / 8 + 1)), "fuel")) return true;
            for (var e : b.owned(true).entrySet()) if (Resolver.burn(e.getKey()) > 0 && !e.getKey().equals(in) && bring(b, Map.of(e.getKey(), Math.min(64, n)), "fuel")) return true;
            if (n <= 12 && !Names.isLog(in)) { aside = true; b.push(new Tasks.Gather(b, "logs", Math.max(2, n / 2)).within(90), "something to burn"); return true; }
            return false;
        }
        private boolean askedFuel, dug;
        private int more, fetched, emptied;
        private final Map<Long, Integer> left = new HashMap<>();
        private int inside() { int s = 0; for (int v : loaded.values()) s += v; return s; }
        private int most() { int s = 0; for (int v : loaded.values()) s = Math.max(s, v); return s; }
        private long step;
        private int hold = -1;
        private Tasks.Split split;
        private R tend(long p, MenuView m) {
            if (split != null) { if (split.step(b)) { split = null; step = b.tick + 3; } return R.RUN; }
            if (b.tick < step) return R.RUN;
            step = b.tick + 4 + b.rnd.nextInt(3);
            if (!m.kind.equals("furnace")) { err = "that is not a furnace"; tries++; return R.DONE; }
            ItemView o = m.slots.get(2), i = m.slots.get(0), f = m.slots.get(1);
            if (left.getOrDefault(p, 99) > i.count) moved = b.tick; // it has eaten some since I last looked
            left.put(p, i.count);
            if (o.empty() && i.empty() && loaded.getOrDefault(p, 0) > 0) {
                // somebody, most likely myself on another job, has taken it out: that counts when I hold it, or it goes in again
                int gone = loaded.get(p), mine = Math.max(0, Math.min(gone, b.bag.count(outId) - had - got));
                got += mine; given -= gone - mine; loaded.put(p, 0); moved = b.tick;
                if (++emptied > 4) { err = "somebody keeps emptying the furnaces"; tries = 9; }
                return R.RUN;
            }
            if (!o.empty()) {
                if (b.bag.free() == 0) return R.DONE;
                if (o.id.equals(outId)) { got += o.count; loaded.merge(p, -o.count, Integer::sum); if (loaded.get(p) < 0) loaded.put(p, 0); }
                moved = b.tick;
                b.me.click(2, 0, Avatar.Click.QUICK);
                return R.RUN;
            }
            if (!i.empty() && !i.id.equals(in)) { b.me.click(0, 0, Avatar.Click.QUICK); return R.RUN; }
            // an even share for each, so that all of them are done together
            int room = Math.min(64, Math.max(8, (n + ovens.size() - 1) / ovens.size())) - i.count, left = n - given;
            if (left > 0 && room > 0) for (int s = 0; s < 36; s++) {
                ItemView v = b.me.bag().get(s);
                if (v.empty() || !v.id.equals(in)) continue;
                int k = Math.min(Math.min(v.count, room), left);
                given += k; loaded.merge(p, k, Integer::sum); moved = b.tick;
                if (i.empty() && k == v.count) { b.me.click(m.mine[s], 0, Avatar.Click.PICKUP); b.me.click(0, 0, Avatar.Click.PICKUP); } else split = new Tasks.Split(m.mine[s], 0, k);
                return R.RUN;
            }
            int cook = i.count;
            if (cook > 0 && f.count * Math.max(0.05, burn(f.id)) < cook) {
                String id = f.empty() ? fuel() : f.id;
                if (id != null) for (int s = 0; s < 36; s++) {
                    ItemView v = b.me.bag().get(s);
                    if (v.empty() || !v.id.equals(id)) continue;
                    int k = (int) Math.min(Math.min(v.count, 64 - f.count), Math.ceil(cook / burn(id)) - f.count);
                    if (k > 0) { split = new Tasks.Split(m.mine[s], 1, k); return R.RUN; }
                }
                if (id == null) dry = true;
                if (f.empty() && fuel() == null && askedFuel && b.tick - moved > 400) { err = "no fuel for the furnaces"; tries = 9; }
            }
            return R.DONE;
        }
    }

    // ---------------------------------------------------------------- small hand work

    /** Fill a bucket from a source block we have seen. */
    public static final class Fill extends Task {
        private final String what;
        private int tries, taps, deep, trips, abroad, back;
        private long spot = Long.MIN_VALUE, cool;
        private boolean there;
        private int had;
        private final String full;
        private int more;
        /** So many, as long as there are empty ones: no second way for the next bucket. */
        Fill many(int n) { more = n - 1; return this; }
        /** Not out of the tank in my backpack: that is where it is meant to go. */
        Fill outside() { packed = 9; return this; }
        private int packed; private boolean lookedIn;
        public Fill(Brain b, String what) { super(b, "fill"); this.what = what; full = "minecraft:" + what + "_bucket"; had = b.bag.count(full); note = what; }
        /** Can it be got at? Water from above; a bucket takes lava out of a wall as well. */
        private boolean bare(long p, int flag) {
            for (int[] d : Avatar.FACE) if ((d[1] > 0 || flag == Cells.LAVA && d[1] == 0) && b.mem.known(P.x(p) + d[0], P.y(p) + d[1], P.z(p) + d[2]) && b.mem.info(P.x(p) + d[0], P.y(p) + d[1], P.z(p) + d[2]).is(Cells.AIR)) return true;
            return false;
        }
        /** Two full ones beside it: what I take out comes back. */
        private boolean springs(long p, Predicate<Cells.Info> src) { int n = 0; for (int[] d : Avatar.FACE) if (d[1] == 0 && b.mem.known(P.x(p) + d[0], P.y(p), P.z(p) + d[2]) && src.test(b.mem.info(P.x(p) + d[0], P.y(p), P.z(p) + d[2]))) n++; return n >= 2; }
        /** From this very cell first. */
        Fill(Brain b, String what, long where) { this(b, what); spot = where; at(where); }
        public R tick(Out out) {
            boolean below = b.me.dimension().equals("minecraft:the_nether");
            boolean near = b.hasTask("cannon") || b.hasTask("build");
            if (b.bag.count(full) > had && more - (b.bag.count(full) - had) >= 0 && b.bag.count("minecraft:bucket") > 0) { more -= b.bag.count(full) - had; had = b.bag.count(full); taps = 0; cool = b.tick + 6; return R.RUN; }
            if (b.bag.count(full) > had) {
                if (abroad > 0 && below && back++ < 2) { b.grant(4000); b.push(new Gate.Go(b, "minecraft:overworld").within(400), "home with the lava"); return R.RUN; }
                return done("filled a bucket with " + what);
            }
            // the tank in my backpack comes before any way to a spring
            if (packed < 2 && abroad == 0 && b.me.hasPack()) {
                if (b.chests.pack() == null && !lookedIn) { lookedIn = true; b.push(new Tasks.LookInPack(b), "is there " + what + " in it"); return R.RUN; }
                int in = b.chests.tank(what);
                if (in > 0) { packed++; b.nav.stop(); spot = Long.MIN_VALUE; there = false; b.push(new PackTank(b, what, Math.min(in, more + 1), false), what + " out of the backpack"); return R.RUN; }
            }
            if (b.bag.count("minecraft:bucket") == 0) return fail("I have no bucket");
            if (abroad > 0 && below && (abroad > 4 || b.me.health() < 9)) { if (back++ < 2) { b.grant(4000); b.push(new Gate.Go(b, "minecraft:overworld").within(400), "out of here"); return R.RUN; } return fail("no lava I could get at in the Nether"); }
            int flag = what.equals("lava") ? Cells.LAVA : Cells.WATER;
            // it need not be the pool I had in mind: whatever comes in reach will do
            if (flag == Cells.LAVA && b.hands.scoopLava(out)) { note = "lava, right here"; return R.RUN; }
            Predicate<Cells.Info> src = i -> i.is(flag) && i.height <= 0 && Names.path(i.id).equals(what) && (i.prop("level").equals("0") || i.prop("level").isEmpty());
            if (spot == Long.MIN_VALUE) {
                double[] bd = {1e9};
                // not the nearest as the crow flies: one on my own floor before one in a cave under it. A spring that fills itself up again may be used wherever it is, a lone one on his land belongs to a machine
                b.scanNear(src, b.cfg.searchRadius, (p, d) -> { double q = d + 5 * Math.max(0, Math.abs(P.y(p) - b.me.y()) - 2) + (flag == Cells.WATER && b.mem.info(P.x(p), P.y(p) - 1, P.z(p)).is(Cells.WATER) && !src.test(b.mem.info(P.x(p), P.y(p) - 1, P.z(p))) ? 15 : 0); if (q >= bd[0] || b.avoid.getOrDefault(p, 0L) > b.tick || !bare(p, flag)) return; if (near && (Math.abs(P.y(p) - b.me.y()) > 6 || d > 64)) return; if (!(flag == Cells.WATER && springs(p, src)) && (b.kept(p) || b.site(p))) return; bd[0] = q; spot = p; });
                // for a crafting step while I build nobody climbs down a cave or through a portal
                if (spot == Long.MIN_VALUE && near) return fail("there is no " + what + " on this floor that I may take. Put a bucket of " + what + " into the store");
                watch = null;
                // the portal is next door and the other side is full of it: no digging down to the bottom of the world for a bucket
                if (spot == Long.MIN_VALUE && flag == Cells.LAVA && !below && abroad == 0 && b.recipes != null && b.portals.containsKey("minecraft:the_nether") && b.me.armor() >= 8 && b.me.health() > 13) {
                    long g = Gate.find(b);
                    if (g != Long.MIN_VALUE && P.dist(g, b.me.x(), b.me.y(), b.me.z()) < 300) { abroad = 1; tries = 0; b.grant(9000); b.push(new Gate.Go(b, "minecraft:the_nether").within(500), "lava is everywhere on the other side"); return R.RUN; }
                }
                if (spot == Long.MIN_VALUE && abroad > 0 && below) {
                    abroad++;
                    watch = p -> src.test(b.mem.info(P.x(p), P.y(p), P.z(p))) && bare(p, flag);
                    b.grant(4000);
                    b.push(new Tasks.Gather(b, "minecraft:nether_quartz_ore", "minecraft:quartz", 8).within(200), "quartz, until I see lava");
                    return R.RUN;
                }
                if (spot == Long.MIN_VALUE) {
                    if (++tries > (deep > 0 ? 4 : 8)) return fail("I have not found any " + what);
                    // hardly any lava lies about up here; below y -54 every cave is full of it, and there is other work down there
                    if (flag == Cells.LAVA && b.me.dimension().equals("minecraft:overworld") && tries > 1 && deep < 3 && b.recipes != null) {
                        deep++;
                        watch = p -> src.test(b.mem.info(P.x(p), P.y(p), P.z(p))) && bare(p, flag);
                        b.grant(9000);
                        b.push(new Tasks.Gather(b, "minecraft:diamond_ore", "minecraft:diamond", 4).within(600), "lava lies deep down");
                        return R.RUN;
                    }
                    b.push(new Tasks.Explore(b, 60, 1, null, src), "looking for " + what);
                    return R.RUN;
                }
                at(spot); there = false; b.nav.stop();
            }
            int x = P.x(spot), y = P.y(spot), z = P.z(spot);
            if (b.mem.known(x, y, z) && !src.test(b.mem.info(x, y, z))) { b.log("fill: there is no " + what + " at " + P.str(spot) + " any more"); spot = Long.MIN_VALUE; there = false; b.nav.stop(); return R.RUN; }
            if (!there) {
                double under = b.me.y() - y, flat = Math.hypot(x - b.me.x(), z - b.me.z());
                if (under > 14 && trips < 3 && b.me.onGround()) {
                    trips++;
                    if (Tasks.stairsFit(b, x, y + 1, z)) { b.grant(8000); b.push(new Descend(b, x, y + 1, z).within(420), what + " down there"); return R.RUN; }
                    if (flat > 12 && b.me.openSky()) { b.grant((int) (flat * 7)); b.push(new Tasks.Goto(b, x, null, z, Math.max(4, under * 0.4)).within(200), "over the place"); return R.RUN; }
                }
                Nav.State s = Tasks.walk(b, out, new Goal.Near(x, y + 1, z, what.equals("lava") ? 3.2 : 2.6), what.equals("lava") && y < 40 ? Tasks.through(b, tries) : new Nav.Style());
                if (s == Nav.State.ARRIVED) { there = true; b.nav.stop(); }
                if (s == Nav.State.FAILED) { b.avoid.put(spot, b.tick + 6000); spot = Long.MIN_VALUE; b.nav.stop(); if (++tries > 8) return fail("cannot get to " + what); }
                return R.RUN;
            }
            out.lookAt(b.me, x + 0.5, y + 0.85, z + 0.5);
            out.precise = true;
            if (!b.bag.hold(i -> i.id.equals("minecraft:bucket"), i -> 0)) return R.RUN;
            double off = Math.abs(Head.wrap(out.yaw - b.me.yaw())) + Math.abs(out.pitch - b.me.pitch());
            if (off < 4 && b.tick > cool) { out.useTap = true; cool = b.tick + 16; if (++taps > 2) { taps = 0; b.avoid.put(spot, b.tick + 6000); spot = Long.MIN_VALUE; if (++tries > 8) return fail("the bucket stays empty"); } }
            return R.RUN;
        }
    }
    /**
     * Obsidian the way everybody makes it: a bucket of water on the edge of a lava pool, then the black crust is mined
     * from beside it while the water still runs, so that what lies under it hardens too.
     */
    public static final class Cast extends Task {
        private static final String OBS = "minecraft:obsidian", WET = "minecraft:water_bucket";
        private final int n, had;
        private int phase, tries, idle, moved, downs;
        private int[] pour;
        private boolean closer;
        private int cut;
        private long wait, digging = Long.MIN_VALUE;
        private String err = "";
        public Cast(Brain b, int n) { super(b, "obsidian"); this.n = n; had = b.bag.count(OBS); }
        static boolean lava(Cells.Info i) { return i.is(Cells.LAVA) && i.id.equals("minecraft:lava") && (i.prop("level").isEmpty() || i.prop("level").equals("0")); }
        public void childDone(Task c, boolean good) { if (!good) { tries++; err = c.note; if (c instanceof Pour) { b.avoid.put(P.pack(pour[0], pour[1], pour[2]), b.tick + 12000); pour = null; phase = 0; } } }
        public void pause() { b.nav.stop(); }
        /** A cell on the rim, over solid ground, with lava beside and below it and a dry place to stand. */
        private int[] rim() { int[] q = rim(b, 90); return q != null ? q : rim(b, 340); }
        static int[] rim(Brain b, int far) {
            double[] bd = {1e9};
            int[][] r = {null};
            b.scanNear(Cast::lava, far, (p, dist) -> {
                if (dist > bd[0] + 6) return;
                int x = P.x(p), y = P.y(p), z = P.z(p);
                if (b.mem.info(x, y + 1, z).height > 0 || b.mem.info(x, y + 1, z).is(Cells.LAVA)) return;
                for (int f = 2; f < 6; f++) {
                    int[] d = Avatar.FACE[f];
                    int wx = x + d[0], wz = z + d[2];
                    if (!b.mem.info(wx, y, wz).is(Cells.FULL) || !b.mem.known(wx, y + 1, wz) || !b.mem.info(wx, y + 1, wz).is(Cells.AIR) || b.mem.info(wx, y + 2, wz).height > 0) continue;
                    if (b.avoid.getOrDefault(P.pack(wx, y + 1, wz), 0L) > b.tick || Double.isNaN(PathSearch.floorY(b.mem, wx + d[0], y + 1, wz + d[2]))) continue;
                    int pool = 0;
                    for (int a = -3; a <= 3; a++) for (int c = -3; c <= 3; c++) if (lava(b.mem.info(x + a, y, z + c))) pool++;
                    double score = dist - Math.min(pool, 12) * 1.5;
                    if (score < bd[0]) { bd[0] = score; r[0] = new int[] {wx, y + 1, wz}; }
                }
            });
            return r[0];
        }
        /** Black blocks at arm's length, not the one we stand on. */
        private long crust() {
            long best = Long.MIN_VALUE;
            double bd = 1e9;
            int px = P.floor(b.me.x()), py = b.me.footY(), pz = P.floor(b.me.z());
            for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = -3; dy <= 2; dy++) {
                long p = P.pack(px + dx, py + dy, pz + dz);
                if (dx == 0 && dz == 0 || !b.mem.info(px + dx, py + dy, pz + dz).id.equals(OBS) || b.avoid.getOrDefault(p, 0L) > b.tick) continue;
                if (Goal.aim(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), px + dx, py + dy, pz + dz, b.me.reach() - 0.2) == null) continue;
                double d = P.dist(p, b.me.x(), b.me.eyeY(), b.me.z());
                if (d < bd) { bd = d; best = p; }
            }
            return best;
        }
        public R tick(Out out) {
            int got = b.bag.count(OBS) - had;
            note = got + "/" + n;
            if (got >= n && phase != 2) return done("made " + got + " obsidian");
            if (tries > 6) return got > 0 ? done("made " + got + " obsidian") : fail(err.isEmpty() ? "no luck with the lava" : err);
            if (b.bag.count(i -> i.id.equals("minecraft:diamond_pickaxe") || i.id.equals("minecraft:netherite_pickaxe")) == 0) return fail("obsidian needs a diamond pickaxe");
            switch (phase) {
                case 0 -> {
                    if (pour == null) pour = rim();
                    if (pour == null) return got > 0 ? done("made " + got + " obsidian") : fail("I know of no lava pool with a safe edge");
                    if (b.bag.count(WET) == 0) { tries++; b.push(obtain(b, WET, 1), "water for the lava"); return R.RUN; }
                    at(P.pack(pour[0], pour[1], pour[2]));
                    // far below: over it first, then stairs down to it
                    if (b.me.y() - pour[1] > 14 && downs < 3) {
                        downs++;
                        b.push(Descend.fits(b, pour[0], pour[1], pour[2]) ? new Descend(b, pour[0], pour[1], pour[2]).within(700) : new Tasks.Goto(b, pour[0], null, pour[2], 14).within(300), "down to the lava");
                        return R.RUN;
                    }
                    phase = 1;
                    b.push(new Pour(b, WET, pour[0], pour[1], pour[2]), "water on the lava");
                }
                case 1 -> { wait = b.tick + 70; phase = 2; idle = 0; }
                default -> {
                    if (b.tick < wait) { out.lookAt(b.me, pour[0] + 0.5, pour[1], pour[2] + 0.5); return R.RUN; }
                    if (digging != Long.MIN_VALUE) {
                        int x = P.x(digging), y = P.y(digging), z = P.z(digging);
                        if (!b.mem.info(x, y, z).id.equals(OBS)) { cut++; digging = Long.MIN_VALUE; idle = 0; wait = b.tick + 8; return R.RUN; }
                        if (Goal.aim(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), x, y, z, b.me.reach() - 0.05) != null) { b.hands.mine(out, x, y, z); if (++idle > 60 && b.hands.idle() > 45) { b.avoid.put(digging, b.tick + 6000); digging = Long.MIN_VALUE; idle = 0; } return R.RUN; }
                        digging = Long.MIN_VALUE;
                    }
                    if (got + cut < n + 1) digging = crust();
                    if (digging != Long.MIN_VALUE) { idle = 0; return R.RUN; }
                    if (!closer && got + cut < n) {
                        Nav.State s = Tasks.walk(b, out, new Goal.Near(pour[0], pour[1], pour[2], 1.9), new Nav.Style());
                        if (s != Nav.State.MOVING) { b.nav.stop(); closer = true; wait = b.tick + 10; }
                        return R.RUN;
                    }
                    closer = false;
                    // nothing more from here: pick up what swims about, the water too, and on along the edge
                    phase = 3; cut = 0;
                    b.push(new Fill(b, "water", P.pack(pour[0], pour[1], pour[2])), "taking the water back");
                    b.push(new Tasks.Collect(b, i -> i.equals(OBS), 9, 14), "the obsidian");
                }
                case 3 -> { b.avoid.put(P.pack(pour[0], pour[1], pour[2]), b.tick + 12000); pour = null; phase = 0; if (++moved > 12) tries = 9; }
            }
            return R.RUN;
        }
    }
    /** Put a block down, do something to it, take the result. */
    abstract static class OnBlock extends Task {
        protected final String block, result;
        protected final int n;
        private final int had;
        private long at = Long.MIN_VALUE, cool;
        private int phase, taps, bad, taken;
        /** What goes before on the same block: what stands there, and what is used on it ("axe" to strip it). It is broken once, at the very end. */
        private final Map<String, String> before = new LinkedHashMap<>();
        private String last = "";
        private boolean axed, homed;
        OnBlock before(Map<String, String> m) { before.putAll(m); return this; }
        private static boolean axe(ItemView i) { return i.kind.equals("axe") && i.left() > 1; }
        /** The furthest on of what I have goes down first. */
        private String lay() { if (b.bag.count(block) > 0) return block; String r = null; for (String k : before.keySet()) if (b.bag.count(k) > 0) r = k; return r; }
        OnBlock(Brain b, String name, String block, String result, int n) { super(b, name); this.block = block; this.result = result; this.n = n; had = b.bag.count(result); note = n + " " + result; }
        abstract boolean hold();
        abstract String lacking();
        public void childDone(Task c, boolean good) { if (!good && !c.name.equals("goto")) { bad++; note = c.note; phase = 0; } }
        public R tick(Out out) {
            if (b.bag.count(result) - had >= n) return done("made " + n + " " + result);
            if (bad > 5) return fail(note);
            if (taken >= n && phase == 0 && b.me.hasPack()) return fail("my bag gave nothing for it: " + result + " may lie in my backpack");
            if (before.containsValue("axe") && b.bag.count(OnBlock::axe) == 0) { if (axed) return fail("I have no axe"); axed = true; b.push(obtain(b, "minecraft:" + (b.owned(true).getOrDefault("minecraft:cobblestone", 0) >= 3 ? "stone_axe" : "wooden_axe"), 1), "to strip logs"); return R.RUN; }
            String no = lacking();
            // the last one may just have been used up: look at the block first
            if (no != null && (phase == 0 || b.tick > cool + 30)) return fail(no);
            if (phase == 0) {
                // not beside his machines, and not at the far end of the castle: in front of the store
                if (!homed && b.athis()) {
                    homed = true;
                    long t = b.chests.terminalBy(b.me.dimension(), b.me.x(), b.me.y(), b.me.z(), 64);
                    if (t != Long.MIN_VALUE && (P.dist(t, b.me.x(), b.me.y(), b.me.z()) > 7 || b.machineBy(P.floor(b.me.x()), P.floor(b.me.y()), P.floor(b.me.z()), 2))) { b.push(new Tasks.Goto(b, P.x(t), P.y(t), P.z(t), 3), "to work in front of the store"); return R.RUN; }
                }
                String down = lay();
                if (down == null) return fail("ran out of " + block);
                int[] s = Tasks.bench(b, at);
                if (s == null) { bad++; b.push(Tasks.stepAside(b), "room to work"); return R.RUN; }
                at = P.pack(s[0], s[1], s[2]);
                phase = 1; taps = 0;
                b.push(new Tasks.Place(b, down, s[0], s[1], s[2], true), "to work on it");
                return R.RUN;
            }
            String is = b.mem.info(P.x(at), P.y(at), P.z(at)).id;
            if (is.equals(result)) {
                phase = 0; taken++;
                b.push(new Tasks.Collect(b, i -> i.equals(result), 6, 5).at_(at), "taking it");
                b.push(new Tasks.Mine(b, P.x(at), P.y(at), P.z(at)), "taking it");
                return R.RUN;
            }
            String with = before.get(is);
            if (!is.equals(block) && with == null) { phase = 0; bad++; return R.RUN; }
            if (!is.equals(last)) { last = is; taps = 0; }
            if (with != null) {
                if (!with.equals("axe") && b.bag.count(with) == 0) return fail("ran out of " + with);
                if (b.me.bag().size() > 40 && b.me.bag().get(40).kind.equals("shield") && with.equals("axe")) out.sneak = true;
                if (!b.bag.hold(i -> with.equals("axe") ? axe(i) : i.id.equals(with), i -> 0)) return R.RUN;
                if (b.tick > cool && b.hands.click(out, P.x(at), P.y(at), P.z(at))) { cool = b.tick + 12; if (++taps > 5) return fail(is + " did not change under " + with); }
                return R.RUN;
            }
            if (no != null) { out.lookAt(b.me, P.x(at) + 0.5, P.y(at) + 0.5, P.z(at) + 0.5); return R.RUN; }
            if (!hold()) return R.RUN;
            if (b.tick > cool && b.hands.click(out, P.x(at), P.y(at), P.z(at))) { cool = b.tick + 12; if (++taps > 5) return fail(block + " did not turn into " + result); }
            return R.RUN;
        }
    }
    /** Strip logs with an axe. */
    public static final class Strip extends OnBlock {
        private boolean asked;
        public Strip(Brain b, String log, String result, int n) { super(b, "strip", log, result, n); }
        boolean hold() { return b.bag.hold(i -> i.kind.equals("axe") && i.left() > 1, i -> 0); }
        String lacking() { return null; }
        public R tick(Out out) {
            if (b.bag.count(i -> i.kind.equals("axe") && i.left() > 1) == 0) { if (asked) return fail("I have no axe"); asked = true; b.push(obtain(b, "minecraft:" + (b.owned(true).getOrDefault("minecraft:cobblestone", 0) >= 3 ? "stone_axe" : "wooden_axe"), 1), "to strip logs"); return R.RUN; }
            R r = super.tick(out);
            // with a shield on the arm an axe strips nothing unless I crouch
            if (b.me.bag().size() > 40 && b.me.bag().get(40).kind.equals("shield")) out.sneak = true;
            return r;
        }
    }
    /** Click an item onto a placed block, such as andesite alloy onto a stripped log. */
    public static final class Apply extends OnBlock {
        private final String use;
        public Apply(Brain b, String block, String use, String result, int n) { super(b, "apply", block, result, n); this.use = use; }
        boolean hold() { return b.bag.hold(i -> i.id.equals(use), i -> 0); }
        String lacking() { return b.bag.count(use) == 0 ? "ran out of " + use : null; }
    }
    /** Cut things on a cutting board with the right tool. */
    public static final class Slice extends Task {
        private final String in, tool, result;
        private final int n;
        private int cuts, tries, phase, laid;
        private long since;
        private long board = Long.MIN_VALUE, wait;
        private final int had;
        public Slice(Brain b, String in, String tool, String result, int n) { super(b, "slice"); this.in = in; this.tool = tool; this.result = result; this.n = n; had = b.bag.count(result); note = result; }
        public void childDone(Task c, boolean good) { if (!good) { tries++; note = c.note; board = Long.MIN_VALUE; } }
        public R tick(Out out) {
            if (tries > 5) return fail(note);
            if (b.bag.count(tool) == 0) return fail("I have no " + tool);
            if (cuts >= n || cuts > 0 && b.bag.count(in) == 0 && phase == 0) {
                if (phase != 9) { phase = 9; b.push(new Tasks.Collect(b, i -> true, 6, 6).at_(board), "what was cut"); return R.RUN; }
                return b.bag.count(result) > had ? done("cut " + result) : fail("cutting " + in + " gave nothing");
            }
            if (board == Long.MIN_VALUE) {
                // the one in my bag goes down right here; only without one is an old one worth the walk
                double[] bd = {b.bag.count("farmersdelight:cutting_board") > 0 ? 3.5 : 24};
                b.scanNear(i -> i.id.equals("farmersdelight:cutting_board"), 24, (p, d) -> { if (d < bd[0] && b.avoid.getOrDefault(p, 0L) <= b.tick) { bd[0] = d; board = p; since = b.tick; } });
                if (board != Long.MIN_VALUE) return R.RUN;
                if (b.bag.count("farmersdelight:cutting_board") == 0) return fail("I have no cutting board");
                int[] s = Tasks.spot(b);
                if (s == null) { tries++; b.push(Tasks.stepAside(b), "room to work"); return R.RUN; }
                b.push(new Tasks.Place(b, "farmersdelight:cutting_board", s[0], s[1], s[2], true), "to cut on");
                return R.RUN;
            }
            if (b.tick - since > 260) { b.avoid.put(board, b.tick + 12000); board = Long.MIN_VALUE; phase = 0; since = b.tick; b.nav.stop(); if (++tries > 3) return fail("I cannot work on that board"); return R.RUN; }
            int x = P.x(board), y = P.y(board), z = P.z(board);
            if (P.dist(board, b.me.x(), b.me.eyeY(), b.me.z()) > 3.6) { Nav.State s = Tasks.walk(b, out, new Goal.Reach(x, y, z, 3.4, b.mem), new Nav.Style()); if (s == Nav.State.FAILED) { tries++; b.nav.stop(); board = Long.MIN_VALUE; } return R.RUN; }
            if (b.tick < wait) return R.RUN;
            // never tap the knife on an empty board: it would be laid down there
            if (phase == 1 && b.bag.count(in) >= laid) { phase = 0; tries++; }
            if (!b.bag.hold(i -> i.id.equals(phase == 0 ? in : tool), i -> 0)) return R.RUN;
            if (b.hands.click(out, x, y, z)) { wait = b.tick + 12; since = b.tick; if (phase == 1) cuts++; else laid = b.bag.count(in); phase = 1 - phase; }
            return R.RUN;
        }
    }
    /**
     * A millstone, a cogwheel beside it and a crank on top of that: milling before there is any machine.
     * Things are dropped onto the stone, the crank is clicked round, an empty hand takes out what is done.
     */
    public static final class HandMill extends Task {
        static final String STONE = "create:millstone", COG = "create:cogwheel", CRANK = "create:hand_crank";
        private final String in, result;
        private final int n, had;
        private int phase, tries, laid, dropped, before, turned, empties;
        private long mill = Long.MIN_VALUE, cog, wait, tap;
        private String err = "";
        public HandMill(Brain b, String in, String result, int n) { super(b, "hand_mill"); this.in = in; this.result = result; this.n = n; had = b.bag.count(result); note = in; }
        public void childDone(Task c, boolean good) { if (!good) { tries++; err = c.note; mill = Long.MIN_VALUE; } }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); b.nav.stop(); }
        private boolean is(long p, String id) { return b.mem.info(P.x(p), P.y(p), P.z(p)).id.equals(id); }
        private long cogBy(long m) { for (int f = 2; f < 6; f++) { int[] d = Avatar.FACE[f]; if (is(P.add(m, d[0], 0, d[2]), COG)) return P.add(m, d[0], 0, d[2]); } return Long.MIN_VALUE; }
        private boolean room(int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.AIR | Cells.REPLACEABLE) && !b.mem.info(x, y, z).is(Cells.WATER) && b.mem.info(x, y + 1, z).height <= 0 && b.mem.info(x, y - 1, z).is(Cells.FULL); }
        public R tick(Out out) {
            if (b.bag.count(result) - had >= n || turned > 0 && phase == 0 && b.bag.count(in) == 0) return b.bag.count(result) > had ? done("milled " + (b.bag.count(result) - had) + " " + result) : fail("the millstone gave no " + result);
            if (tries > 6) return fail(err.isEmpty() ? "the hand mill does not work" : err);
            if (mill == Long.MIN_VALUE) {
                double[] bd = {24};
                b.scanNear(i -> i.id.equals(STONE), 24, (p, d) -> { if (d < bd[0] && !b.stations.inside(b.me.dimension(), P.x(p), P.y(p), P.z(p))) { bd[0] = d; mill = p; } });
                if (mill == Long.MIN_VALUE) {
                    int[] s = Tasks.spot(b);
                    if (s != null) for (int f = 2; f < 6; f++) {
                        int[] d = Avatar.FACE[f];
                        int cx = s[0] + d[0], cz = s[2] + d[2];
                        int stand = 0;
                        for (int g = 2; g < 6; g++) if (g != f && room(s[0] + Avatar.FACE[g][0], s[1], s[2] + Avatar.FACE[g][2])) stand++;
                        if (stand == 0 || !room(s[0], s[1], s[2]) || !room(cx, s[1], cz) || cx == P.floor(b.me.x()) && cz == P.floor(b.me.z())) continue;
                        if (++laid > 4) return fail("no place for a millstone");
                        b.push(new Tasks.Place(b, STONE, s[0], s[1], s[2], true), "to mill by hand");
                        return R.RUN;
                    }
                    if (++laid > 8) return fail("no place for a millstone");
                    b.push(Tasks.stepAside(b), "room for a millstone");
                    return R.RUN;
                }
            }
            int x = P.x(mill), y = P.y(mill), z = P.z(mill);
            at(mill);
            cog = cogBy(mill);
            if (cog == Long.MIN_VALUE) {
                for (int f = 2; f < 6; f++) { int[] d = Avatar.FACE[f]; if (room(x + d[0], y, z + d[2]) && b.avoid.getOrDefault(P.pack(x + d[0], y, z + d[2]), 0L) <= b.tick) { b.avoid.put(P.pack(x + d[0], y, z + d[2]), b.tick + 1200); b.push(new Tasks.Place(b, COG, x + d[0], y, z + d[2], true), "to turn it"); return R.RUN; } }
                return fail("no room for the cogwheel");
            }
            int gx = P.x(cog), gz = P.z(cog);
            if (!is(P.pack(gx, y + 1, gz), CRANK)) { b.push(new Tasks.Place(b, CRANK, gx, y + 1, gz, true), "to turn it"); return R.RUN; }
            if (b.tick < wait) return R.RUN;
            switch (phase) {
                case 0 -> { // stand right beside the stone, not on the side of the crank
                    if (b.bag.count(in) == 0) return fail("ran out of " + in);
                    List<Goal.At> l = new ArrayList<>();
                    for (int f = 2; f < 6; f++) { int[] d = Avatar.FACE[f]; if (x + d[0] != gx || z + d[2] != gz) if (!Double.isNaN(PathSearch.floorY(b.mem, x + d[0], y, z + d[2]))) l.add(new Goal.At(x + d[0], y, z + d[2])); }
                    if (l.isEmpty()) {
                        // hemmed in where it stands: take it up and set it somewhere better
                        err = "cannot get at the millstone, it is hemmed in"; tries++;
                        long m0 = mill, g0 = cog;
                        mill = Long.MIN_VALUE;
                        b.push(Tasks.stepAside(b), "a better place for the millstone");
                        b.push(new Tasks.Collect(b, i -> i.equals(STONE) || i.equals(COG) || i.equals(CRANK), 7, 8).at_(m0), "taking it along");
                        b.push(new Tasks.Mine(b, P.x(m0), P.y(m0), P.z(m0)), "taking it along");
                        b.push(new Tasks.Mine(b, P.x(g0), P.y(g0), P.z(g0)), "taking it along");
                        b.push(new Tasks.Mine(b, P.x(g0), P.y(g0) + 1, P.z(g0)), "taking it along");
                        return R.RUN;
                    }
                    Nav.State s = Tasks.walk(b, out, new Goal.Any(l), new Nav.Style());
                    if (s == Nav.State.FAILED) { tries++; err = b.nav.why; b.nav.stop(); }
                    if (s == Nav.State.ARRIVED) { b.nav.stop(); phase = 1; dropped = 0; before = b.bag.count(in); wait = b.tick + 4; }
                }
                case 1 -> { // look down on it and drop them one by one
                    MenuView m = b.me.menu();
                    int todo = Math.min(n - (b.bag.count(result) - had), before);
                    if (m == null && dropped >= todo) { phase = 2; wait = b.tick + 45; return R.RUN; }
                    if (m == null) {
                        out.lookAt(b.me, x + 0.5, y + 1.0, z + 0.5); out.precise = true;
                        Avatar.Cross c = b.me.cross();
                        if (c != null && c.block() && c.x() == x && c.y() == y && c.z() == z) { b.me.openInventory(); wait = b.tick + 7; }
                        else if (++empties > 200) { tries++; empties = 0; phase = 0; err = "cannot look at the millstone"; }
                        return R.RUN;
                    }
                    if (dropped >= todo) { b.me.closeMenu(); wait = b.tick + 4; return R.RUN; }
                    for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(in) && !b.me.bag().get(s).empty()) { b.me.click(m.mine[s], 0, Avatar.Click.THROW); dropped++; wait = b.tick + 5; return R.RUN; }
                    b.me.closeMenu(); phase = 2; wait = b.tick + 45;
                }
                case 2 -> { // what missed the stone has come back into the bag by now
                    int on = before - b.bag.count(in);
                    if (on <= 0) { tries++; err = "the things do not land on the millstone"; phase = 0; return R.RUN; }
                    phase = 3; turned = 0; dropped = on; empties = 0;
                }
                case 3 -> { // round and round
                    if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
                    note = "turning the crank, " + dropped + " " + in;
                    if (turned > dropped * 150 + 60) { phase = 4; empties = 0; return R.RUN; }
                    if (P.dist(P.pack(gx, y + 1, gz), b.me.x(), b.me.eyeY(), b.me.z()) > 3.6) { Nav.State s = Tasks.walk(b, out, new Goal.Reach(gx, y + 1, gz, 3.2, b.mem), new Nav.Style()); if (s != Nav.State.MOVING) b.nav.stop(); if (s == Nav.State.FAILED) { tries++; err = b.nav.why; } return R.RUN; }
                    out.lookAt(b.me, gx + 0.5, y + 1.3, gz + 0.5); out.precise = true;
                    Avatar.Cross c = b.me.cross();
                    boolean on = c != null && c.block() && c.x() == gx && c.y() == y + 1 && c.z() == gz;
                    if (on && b.tick >= tap) { out.useTap = true; tap = b.tick + 6; }
                    if (on) { turned++; empties = 0; } else if (++empties > 200) { tries++; empties = 0; err = "cannot look at the crank"; }
                }
                default -> { // an empty hand takes it out
                    if (!free()) {
                        // one thing from the hotbar goes up into the bag
                        if (b.bag.free() == 0 && !emptied && !b.chests.all.isEmpty()) { emptied = true; if (b.me.menu() != null) b.me.closeMenu(); b.push(new Tasks.Deposit(b, "junk", 0, null).within(120), "room in the bag"); return R.RUN; }
                        if (b.bag.free() == 0 || ++freeing > 300) return fail("no empty slot for my hand, free " + b.bag.free());
                        MenuView m = b.me.menu();
                        if (m == null) { b.me.openInventory(); wait = b.tick + 7; return R.RUN; }
                        int s = 8;
                        for (int k = 0; k < 9; k++) if (b.me.bag().get(k).kind.isEmpty() && b.me.bag().get(k).maxDamage == 0) s = k;
                        b.me.click(m.mine[s], 0, Avatar.Click.QUICK);
                        wait = b.tick + 5;
                        return R.RUN;
                    }
                    if (b.me.menu() != null) { b.me.closeMenu(); wait = b.tick + 4; return R.RUN; }
                    if (!b.bag.held().empty()) return R.RUN;
                    if (P.dist(mill, b.me.x(), b.me.eyeY(), b.me.z()) > 3.8) { phase = 0; return R.RUN; }
                    if (b.hands.click(out, x, y, z)) { wait = b.tick + 14; phase = 0; turned = 1; if (++rounds > 5) return fail("the millstone gives nothing"); }
                    else if (++empties > 200) { tries++; empties = 0; }
                }
            }
            return R.RUN;
        }
        private int rounds, freeing;
        private boolean emptied;
        /** Something empty in the hotbar, in the hand. False when there is no such slot. */
        private boolean free() {
            if (b.bag.held().empty()) return true;
            for (int s = 0; s < 9; s++) if (b.me.bag().get(s).empty()) { b.me.select(s); return true; }
            return false;
        }
    }
    /** Fill a composter with one kind of plant until bone meal comes out. */
    public static final class Compost extends Task {
        private final String plant;
        private final int n, had;
        private long at = Long.MIN_VALUE, wait;
        private int tries, taps;
        public Compost(Brain b, String plant, int n) { super(b, "compost"); this.plant = plant; this.n = n; had = b.bag.count("minecraft:bone_meal"); note = "bone meal"; }
        public void childDone(Task c, boolean good) { if (!good) { tries++; note = c.note; if (c instanceof Tasks.Place) at = Long.MIN_VALUE; } }
        public R tick(Out out) {
            if (b.bag.count("minecraft:bone_meal") - had >= n) return done("made bone meal");
            if (tries > 6 || taps > 90 * n) return fail("the composter gave nothing: " + note + ", " + tries + " tries, " + taps + " clicks" + (at == Long.MIN_VALUE ? "" : ", now " + b.mem.info(P.x(at), P.y(at), P.z(at)).state));
            if (at == Long.MIN_VALUE) {
                double[] bd = {24};
                b.scanNear(i -> i.id.equals("minecraft:composter"), 24, (p, d) -> { if (d < bd[0] && b.avoid.getOrDefault(p, 0L) <= b.tick) { bd[0] = d; at = p; } });
                if (at != Long.MIN_VALUE) return R.RUN;
                if (b.bag.count("minecraft:composter") == 0) return fail("I have no composter");
                int[] s = Tasks.spot(b);
                if (s == null) { tries++; b.push(Tasks.stepAside(b), "room for a composter"); return R.RUN; }
                b.push(new Tasks.Place(b, "minecraft:composter", s[0], s[1], s[2], true), "for bone meal");
                return R.RUN;
            }
            int x = P.x(at), y = P.y(at), z = P.z(at);
            if (P.dist(at, b.me.x(), b.me.eyeY(), b.me.z()) > 3.2) { Nav.State s = Tasks.walk(b, out, new Goal.Reach(x, y, z, 2.8, b.mem), new Nav.Style()); if (s != Nav.State.MOVING) b.nav.stop(); if (s == Nav.State.FAILED) { tries++; b.avoid.put(at, b.tick + 6000); at = Long.MIN_VALUE; } return R.RUN; }
            if (b.tick < wait) return R.RUN;
            Cells.Info i = b.mem.info(x, y, z);
            if (!i.id.equals("minecraft:composter")) { at = Long.MIN_VALUE; tries++; return R.RUN; }
            boolean full = i.state.contains("level=8");
            if (!full && b.bag.count(plant) == 0) { if (i.state.contains("level=7")) { b.rest(out); if (++taps % 60 == 0) tries++; return R.RUN; } return fail("ran out of " + plant); }
            if (!full && !b.bag.hold(q -> q.id.equals(plant), q -> 0)) return R.RUN;
            if (b.hands.click(out, x, y, z)) {
                taps++;
                wait = b.tick + 8;
                if (full) { wait = b.tick + 14; b.push(new Tasks.Collect(b, q -> q.equals("minecraft:bone_meal"), 5, 4).at_(P.add(at, 0, 1, 0)), "bone meal"); }
            }
            return R.RUN;
        }
    }
    /** Polish by hand: the item in the off hand, sandpaper in the main hand, use held down. */
    public static final class Sand extends Task {
        private final String in, result;
        private final int n, had;
        private int tries;
        private long wait, since, rubbing = -99; private int turned;
        public Sand(Brain b, String in, String result, int n) { super(b, "polish"); this.in = in; this.result = result; this.n = n; had = b.bag.count(result); note = result; since = b.tick; }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); }
        public R tick(Out out) {
            int made = b.bag.count(result) - had;
            if (made >= n) return done("polished " + made + " " + result);
            if (b.tick - since > 400) { since = b.tick; if (++tries > 3) return made > 0 ? done("polished " + made) : fail("polishing " + in + " does not work"); }
            // the paper takes the piece out of the other hand while it is at it: an empty hand is not the end of it
            if (b.me.usingItem()) rubbing = b.tick;
            if (b.me.menu() == null && b.tick - rubbing < 8) {
                if (b.me.usingItem()) { out.look = true; out.yaw = b.me.yaw(); out.pitch = -20; out.useHold = true; }
                return R.RUN;
            }
            ItemView off = b.me.bag().get(40);
            if (!off.id.equals(in)) {
                MenuView m = b.me.menu();
                if (m == null) { if (b.tick < wait) return R.RUN; wait = b.tick + 8; b.me.openInventory(); return R.RUN; }
                if (b.tick < wait) return R.RUN;
                for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(in) && !b.me.bag().get(s).empty()) { b.me.swap(m.mine[s], 40); wait = b.tick + 6; return R.RUN; }
                b.me.closeMenu();
                return made > 0 ? done("polished " + made) : fail("ran out of " + in);
            }
            if (b.me.menu() != null) { if (b.tick >= wait) b.me.closeMenu(); return R.RUN; }
            if (b.bag.count(i -> i.id.endsWith("sand_paper")) == 0) return made > 0 ? done("polished " + made + ", then the sand paper was used up") : fail("I have no sand paper");
            if (!b.bag.hold(i -> i.id.endsWith("sand_paper"), i -> 0)) return R.RUN;
            // with a chest, a door or a machine before me the click would go to that: turn until nothing of the kind is there
            Avatar.Cross c = b.me.cross();
            if (c != null && c.block() && turned < 40 && b.mem.info(c.x(), c.y(), c.z()).is(Cells.INTERACT | Cells.CONTAINER | Cells.WORKBENCH)) { turned++; out.look = true; out.yaw = b.me.yaw() + 35; out.pitch = -35; return R.RUN; }
            out.look = true; out.yaw = b.me.yaw(); out.pitch = turned > 0 ? -35 : -20;
            out.useHold = true;
            return R.RUN;
        }
    }
    /** Something in the bag, a chest, or makeable, that lets this block drop. Null when we hold it already or none is needed; a failing job when hopeless. */
    static Task toolToKeep(Brain b, int cell) {
        if (b.bag.canHarvest(cell)) return null;
        for (String id : b.owned(true).keySet()) if (b.bag.count(id) == 0 && b.me.harvestsWith(cell, id) && b.chests.total(id, b.me.dimension()) > 0 && Names.path(id).matches(".*(pickaxe|axe|shovel).*")) return new Tasks.Withdraw(b, id, 1, null);
        String kind = b.mem.cells().info(cell).tool.isEmpty() ? "pickaxe" : b.mem.cells().info(cell).tool;
        for (String t : new String[] {"stone", "iron", "wooden", "diamond"}) if (b.me.harvestsWith(cell, "minecraft:" + t + "_" + kind)) return obtain(b, "minecraft:" + t + "_" + kind, 1);
        return new Tasks.Withdraw(b, "minecraft:iron_pickaxe", 1, null);
    }
    /** Click a block, with an item or with an empty hand. */
    public static final class UseOn extends Task {
        private final int x, y, z, times;
        private final String item, face;
        private int done, tries;
        private boolean there;
        private long work;
        public UseOn(Brain b, String item, int x, int y, int z, String face, int times) { super(b, "use"); this.item = item; this.x = x; this.y = y; this.z = z; this.face = face; this.times = times; note = (item.isEmpty() ? "clicking " : item + " on ") + x + " " + y + " " + z; at(P.pack(x, y, z)); }
        public R tick(Out out) {
            if (done >= times) return b.tick > work ? done(note) : R.RUN;
            if (!item.isEmpty() && b.bag.count(item) == 0) return fail("I have no " + item);
            if (!there) {
                work = b.tick;
                boolean till = item.endsWith("_hoe") && face.equals("up");
                int front = tries + again < 3 ? front() : -1;
                Nav.State s = Tasks.walk(b, out, front >= 0 ? new Goal.Face(x, y, z, front, 4.1, b.mem, -999, Set.copyOf(no)) : till ? new Goal.Any(List.of(new Goal.Face(x, y, z, 1, 3.9, b.mem, -999, Set.copyOf(no)), new Goal.At(x, y + 1, z))) : faceIndex() < 0 || y < b.me.y() - 1 ? new Goal.Any(List.of(new Goal.But(new Goal.Reach(x, y, z, 3.8, b.mem), Set.copyOf(no)), new Goal.But(new Goal.Reach(x, y, z, 4.2, b.mem), Set.copyOf(no)))) : new Goal.Face(x, y, z, faceIndex(), 4.35, b.mem, -999, Set.copyOf(no)), new Nav.Style().place(tries > 0));
                if (s == Nav.State.ARRIVED) { there = true; b.nav.stop(); work = b.tick; }
                if (s == Nav.State.FAILED) { b.nav.stop(); if (++tries > 3) return fail("cannot get to " + x + " " + y + " " + z + ": " + b.nav.why); }
                return R.RUN;
            }
            if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
            // a bare hand means an empty one: what I hold would go into the basin, the crafter or the filter. A button does not mind
            if (item.isEmpty() && !b.bag.held().empty() && !switchy()) {
                for (int s = 0; s < 9; s++) if (b.me.bag().get(s).empty()) { b.me.select(s); return R.RUN; }
                for (int s = 9; s < 36; s++) if (b.me.bag().get(s).empty() && moved++ < 200) { b.bag.holdSlot(s); work = b.tick; return R.RUN; } // the empty place comes to the hotbar, what was there goes up into the bag
                if (++full < 3) { b.push(new Stow(b), "a free hand"); return R.RUN; }
                return fail("no empty hand for " + x + " " + y + " " + z);
            }
            if (item.isEmpty() && !b.bag.held().empty() && b.bag.held().isBlock) { for (int s = 0; s < 9; s++) if (b.me.bag().get(s).empty() || !b.me.bag().get(s).isBlock) { b.me.select(s); break; } }
            if (!item.isEmpty() && !b.bag.hold(i -> i.id.equals(item), i -> 0)) return R.RUN;
            // a wanted face: aim at its middle, else any face in view
            boolean tapped;
            int f = faceIndex();
            if (f < 0) tapped = b.hands.click(out, x, y, z);
            else {
                int[] d = Avatar.FACE[f];
                Cells.Info i = b.mem.info(x, y, z);
                double top = i.height > 0 && i.height < 1 ? i.height : 1;
                Goal.Face side = new Goal.Face(x, y, z, f, 4.45, b.mem, -999);
                double[] q = top == 1 ? side.spot(b.me.x(), b.me.eyeY(), b.me.z(), (int) ((b.tick - work) / 30)) : null;
                if (q == null && top == 1) q = side.spot(b.me.x(), b.me.eyeY(), b.me.z());
                double[] real = b.hands.point(x, y, z, f);
                if (real != null) q = real;
                if (q != null) out.lookAt(b.me, q[0], q[1], q[2]); else out.lookAt(b.me, x + 0.5 + d[0] * 0.5, y + (f == 1 ? top : 0.5), z + 0.5 + d[2] * 0.5);
                out.precise = true;
                Avatar.Cross c = b.me.cross();
                tapped = b.tick > cool && c != null && c.block() && c.x() == x && c.y() == y && c.z() == z;
                if (tapped) { out.useTap = true; cool = b.tick + 15; }
            }
            if (b.bag.held().building || b.bag.held().isBlock) out.sneak = false;
            if (bow) {
                out.sneak = true; Avatar.Cross c = b.me.cross(); double[] v = Vision.dir(b.me.yaw(), b.me.pitch());
                // the very side, crouching for a moment already, and with my face the way the shaft asks for
                if (++bowed < 4 || tapped && (c == null || c.face() != f || toward >= 2 && v[0] * Avatar.FACE[toward][0] + v[2] * Avatar.FACE[toward][2] < 0.75 * Math.hypot(v[0], v[2]))) { if (tapped) { cool = 0; if (bowed > 60) { bowed = 0; again++; int[] q = Nav.feet(b.me, b.mem); no.add(P.pack(q[0], q[1], q[2])); there = false; if (again > 5) return fail("I do not get to stand on the right side of it"); } } out.useTap = false; tapped = false; }
            }
            if (tapped) { done++; work = b.tick + 12; }
            else if ((b.tick - work > 120 || b.hands.hidden > 15) && again < 4) { again++; int[] q = Nav.feet(b.me, b.mem); no.add(P.pack(q[0], q[1], q[2])); there = false; tries = Math.max(tries, again); b.nav.stop(); work = b.tick; }
            else if (b.tick - work > 200) return fail("cannot get the crosshair on " + x + " " + y + " " + z);
            return R.RUN;
        }
        private long cool;
        private final Set<Long> no = new HashSet<>();
        private int again, full, moved, bowed, toward = -1;
        private boolean switchy() { String id = b.mem.info(x, y, z).id; return id.endsWith("_button") || id.endsWith("lever"); }
        /** A button or a lever on a wall is a thin thing: from the side there is hardly anything to hit, so I stand before it. */
        private int front() { if (!face.isEmpty() || !switchy()) return -1; Cells.Info i = b.mem.info(x, y, z); return i.prop("face").equals("wall") ? List.of("down", "up", "north", "south", "west", "east").indexOf(i.prop("facing")) : i.prop("face").equals("floor") ? 1 : -1; }
        private boolean bow;
        /** With a crouch, so that the block does not take what I hold; looking that way, -1 for any. */
        UseOn crouching(int way) { bow = true; toward = way; return this; }
        private int faceIndex() { return List.of("down", "up", "north", "south", "west", "east").indexOf(face); }
    }

    // ---------------------------------------------------------------- stations

    /** Empty a bucket so that the water ends up in one cell, whatever has to be climbed for it. */
    public static final class Pour extends Task {
        private final int x, y, z;
        private final String bucket;
        private int tries;
        private long cool, since;
        private Goal.Face at;
        private int bricks;
        private boolean poured, only;
        private int gets;
        /** Set by a look: whether the cell was seen, and had water in it. */
        boolean saw, wet;
        /** Only go and see. */
        Pour look() { only = true; return this; }
        public Pour(Brain b, String bucket, int x, int y, int z) { super(b, "pour"); this.bucket = bucket; this.x = x; this.y = y; this.z = z; note = bucket + " into " + x + " " + y + " " + z; at(P.pack(x, y, z)); }
        /** Water that runs through the cell of a machine turns the wheel as well as a source does. */
        private boolean full() { Cells.Info i = b.mem.info(x, y, z); if (bucket.equals("minecraft:water_bucket") && i.is(Cells.WATER) && (poured || b.stations.inside(b.me.dimension(), x, y, z))) return true; return (i.is(Cells.WATER) || i.is(Cells.LAVA)) && (i.prop("level").isEmpty() || i.prop("level").equals("0")); }
        /** My own height when I stand about as high as the cell; from down in the mine its own, not the rock below it. */
        private int level() { return Math.abs(b.me.y() - y) < 7 ? P.floor(b.me.y()) : y; }
        private boolean risen;
        public R tick(Out out) {
            if (!begun) { begun = true; if (b.perch != null) { if (b.me.y() > b.perch[1] + 0.9 && Math.hypot(b.me.x() - x, b.me.z() - z) < 9) { from = b.perch; looked = true; risen = true; if (b.me.onGround()) at = view(b.me.x(), b.me.eyeY(), b.me.z()); } b.perch = null; } }
            if (!risen) { risen = true; if (y - b.me.y() > 8 && Tasks.Surface.deep(b)) { b.push(new Tasks.Surface(b).within(500), "up to the machine first"); return R.RUN; } }
            // the bucket is empty and the crosshair was right: it is in, even if I cannot see it from here
            if (only && b.seenNow(P.pack(x, y, z))) { saw = true; wet = full(); return clear(out); }
            if (full() || poured && b.bag.count(bucket) < before) return clear(out);
            if (poured && b.tick < cool) return R.RUN;
            if (!only && !poured && b.bag.count(bucket) == 0 && b.recipes != null && gets++ < 2) { b.push(new Get(b, Map.of(bucket, 1), true), "to pour it in"); return R.RUN; }
            if (!only && b.bag.count(bucket) == 0) return poured && b.tick < cool + 60 ? R.RUN : fail(poured ? "the water did not end up in " + x + " " + y + " " + z : "I have no " + bucket);
            if (b.tick - startTick > 4000) return fail("it takes too long to get at " + x + " " + y + " " + z);
            if (b.tick % 100 == 0) b.log("pour: " + (tower != null ? "pillar at " + tower[0] + " " + tower[2] + " up to y " + tower[3] + ", " + climb : at != null ? "aiming" : looked ? "looking for a place" : "going there") + ", walking " + b.nav.state + " " + (b.nav.at < b.nav.path.size() ? b.nav.path.get(b.nav.at) : "-") + ", I am at " + String.format(Locale.ROOT, "%.1f %.1f %.1f", b.me.x(), b.me.y(), b.me.z()) + ", tries " + tries + ", blocks " + b.bag.countBuilding());
            // the search does not bring me there: the way a player does it, a pillar right beside the machine, and down into it from there
            if (tower == null && at == null && looked && !noTower && !only && (pillarOnly || tries >= 2 || walkSince > 0 && b.tick - walkSince > 400)) { b.nav.stop(); tower = column(); if (tower == null) {
                // not enough seen of the ground there, or I stand shut in: over there on my usual way, and another look
                if (++rounds > 2) noTower = true; else { looked = false; near = null; walkSince = 0; faces = null; tries = Math.min(tries, 2); b.log("pour: no place for a pillar known yet, going closer"); b.push(new Tasks.Goto(b, x, null, z, 2 + rounds).within(60), "closer to the machine"); return R.RUN; }
            } else { climb = "to its foot"; b.log("pour: a pillar at " + tower[0] + " " + tower[2] + " from y " + tower[1] + " to " + tower[3]); } }
            if (tower != null && at == null) { R r = climb(out); if (r != null) return r; }
            if (tries > 4 && tower == null) survey();
            if (tries > 4 && tower == null) return fail("cannot see into " + x + " " + y + " " + z + " to pour: " + b.nav.why + (b.bag.countBuilding() < 8 ? ", no blocks to stand on" : ""));
            if (bricks < 1 && b.tick - startTick < 60 && b.bag.countBuilding() < 10 && y > b.me.y() + 0.5) {
                // steps are needed to look in from above
                bricks++;
                for (String i : List.of("minecraft:cobblestone", "minecraft:dirt", "minecraft:andesite", "minecraft:cobbled_deepslate")) if (b.chests.total(i, b.me.dimension()) >= 12) { b.push(new Tasks.Withdraw(b, i, 24, null).within(200), "blocks to stand on"); return R.RUN; }
                b.push(new Tasks.Gather(b, "minecraft:cobblestone", 16).within(400), "blocks to stand on");
                return R.RUN;
            }
            if (at != null && since == 0 && !b.me.onGround()) { b.rest(out); return R.RUN; }
            if (at != null) {
                double[] p = at.spot(b.me.x(), b.me.eyeY(), b.me.z(), missed);
                if (p == null && missed > 0) { missed = 0; p = at.spot(b.me.x(), b.me.eyeY(), b.me.z()); }
                if (p != null) {
                    if (since == 0) { since = b.tick; b.nav.stop(); }
                    // the crosshair stays on something else: another point of that wall, and after that another place to stand
                    if (b.tick - since > 25 && (b.tick - since) % 30 == 0) missed++;
                    if (b.tick - since > 130) { int[] q = Nav.feet(b.me, b.mem); no.add(P.pack(q[0], q[1], q[2])); Avatar.Cross c = b.me.cross(); b.log("pour: from " + q[0] + " " + q[1] + " " + q[2] + " the crosshair is on " + (c == null || !c.block() ? "nothing" : b.mem.info(c.x(), c.y(), c.z()).id + " " + c.x() + " " + c.y() + " " + c.z() + " side " + c.face()) + ", not in the cell"); tries++; since = 0; missed = 0; at = null; return R.RUN; }
                    if (!only && !b.bag.hold(i -> i.id.equals(bucket), i -> 0)) return R.RUN;
                    out.lookAt(b.me, p[0], p[1], p[2]);
                    out.precise = true;
                    b.attend(x + 0.5, y + 0.5, z + 0.5);
                    if (only) return R.RUN;
                    Avatar.Cross c = b.me.cross();
                    // only when the water would go exactly there
                    if (b.tick > cool && c != null && c.block()) {
                        int[] d = Avatar.FACE[c.face()];
                        if (c.x() + d[0] == x && c.y() + d[1] == y && c.z() + d[2] == z && !b.mem.info(c.x(), c.y(), c.z()).is(Cells.INTERACT)) { out.useTap = true; poured = true; before = b.bag.count(bucket); cool = b.tick + 20; }
                    }
                    return R.RUN;
                }
                since = 0;
                at = null;
                if (tower != null) { leave(); return R.RUN; }
                // seen a moment ago and gone again: not for ever from the same spot
                if (++lost > 8) { lost = 0; tries++; int[] q = Nav.feet(b.me, b.mem); no.add(P.pack(q[0], q[1], q[2])); }
            }
            if (!looked) {
                // one goal, not a new one for every step up or down: the search would start over each time
                if (near == null) { near = new Goal.Near(x, level(), z, 6); nearSince = b.tick; }
                Nav.State s = Tasks.walk(b, out, near, new Nav.Style());
                if (b.tick - nearSince > 500) s = Nav.State.FAILED;
                if (s == Nav.State.ARRIVED || s == Nav.State.FAILED) { looked = true; from = Nav.feet(b.me, b.mem); b.nav.stop(); List<Long> pts = new ArrayList<>(); pts.add(P.pack(x, y, z)); for (int[] d : Avatar.FACE) pts.add(P.pack(x + d[0], y + d[1], z + d[2]));
                    b.push(new Tasks.Study(b, pts, null, null, 60), "looking it over"); }
                return R.RUN;
            }
            if (walkSince == 0) walkSince = b.tick;
            if (faces != null && b.nav.state != Nav.State.MOVING) faces = null;
            List<Goal.Face> gs = faces != null ? faces : new ArrayList<>();
            if (faces == null) for (int f = 0; f < 6; f++) {
                int[] d = Avatar.FACE[f];
                int bx = x - d[0], by = y - d[1], bz = z - d[2];
                Cells.Info i = b.mem.info(bx, by, bz);
                // a side I have not seen may well be a wall too; I will know once I look in
                if (!b.mem.known(bx, by, bz) || i.is(Cells.FULL) && !i.is(Cells.INTERACT)) gs.add(new Goal.Face(bx, by, bz, f, 4.2, b.mem, tries < 3 && !b.mem.info(x, y + 1, z).is(Cells.FULL) ? y + 1.3 : -999, Set.copyOf(no))); // from above first, the cell is open there
            }
            if (gs.isEmpty() && relook < 2) { relook++; near = new Goal.Near(x, level(), z, relook == 1 ? 3 : 2); nearSince = b.tick; looked = false; faces = null; return R.RUN; }
            if (gs.isEmpty()) return fail("there is no wall to pour against at " + x + " " + y + " " + z);
            if (b.bag.countBuilding() < 6 && !asked) { asked = true; if (b.recipes != null) b.push(obtain(b, "minecraft:cobblestone", 8), "steps to climb up"); return R.RUN; }
            faces = gs;
            Nav.State s = Tasks.walk(b, out, new Goal.Any(gs), new Nav.Style().place(true));
            if (s == Nav.State.ARRIVED && b.me.onGround()) { for (Goal.Face g : gs) if (g.spot(b.me.x(), b.me.eyeY(), b.me.z()) != null) at = g; if (at == null) {
                double cx = P.floor(b.me.x()) + 0.5 - b.me.x(), cz = P.floor(b.me.z()) + 0.5 - b.me.z();
                if (Math.hypot(cx, cz) > 0.08 && ++nudge < 25) { out.move(b.me, cx, cz); out.sneak = true; return R.RUN; }
                b.log("pour: standing at " + b.me.x() + " " + b.me.y() + " " + b.me.z() + " but no view into the cell");
                int[] q = Nav.feet(b.me, b.mem); no.add(P.pack(q[0], q[1], q[2])); // from here it looked as if it could be seen, but it cannot
                nudge = 0; tries++;
            }
            b.nav.stop(); }
            if (s == Nav.State.FAILED) { b.nav.stop(); tries++; }
            return R.RUN;
        }
        /** For the tests: straight to the pillar. */
        public static boolean pillarOnly;
        private Goal near;
        private long nearSince, walkSince, climbSince, tap;
        private List<Goal.Face> faces;
        private int lost, foot, rounds, relook;
        private boolean noTower, begged;
        /** x, y of the first block of the pillar, z, y I want to stand at. */
        private int[] tower;
        private String climb = "";
        private double base;
        private final Set<Long> badColumns = new HashSet<>();
        /** The side of the cell that can be hit from there, or null. */
        private Goal.Face view(double ex, double ey, double ez) {
            for (int f = 0; f < 6; f++) {
                int[] d = Avatar.FACE[f];
                Cells.Info i = b.mem.info(x - d[0], y - d[1], z - d[2]);
                if (!i.is(Cells.FULL) || i.is(Cells.INTERACT)) continue;
                Goal.Face g = new Goal.Face(x - d[0], y - d[1], z - d[2], f, 4.2, b.mem, -999);
                if (g.spot(ex, ey, ez) != null) return g;
            }
            return null;
        }
        /** A free column of air next to the machine from whose top I look into the cell: few blocks, not far, and not on the machine itself. */
        /** For the log: what I know of the ground round the cell, when nothing worked. */
        private void survey() {
            for (int dz = -5; dz <= 5; dz++) {
                StringBuilder q = new StringBuilder("pour: z " + (z + dz) + ":");
                for (int dx = -5; dx <= 5; dx++) {
                    int g = y + 3;
                    while (g > y - 6 && b.mem.known(x + dx, g, z + dz) && b.mem.info(x + dx, g, z + dz).height <= 0 && !b.mem.info(x + dx, g, z + dz).is(Cells.WATER)) g--;
                    String n = b.mem.known(x + dx, g, z + dz) ? Names.path(b.mem.info(x + dx, g, z + dz).id) : "?";
                    q.append(' ').append(g - y).append(n, 0, Math.min(5, n.length())).append(b.mem.info(x + dx, g + 1, z + dz).is(Cells.CROP) ? "*" : "").append(b.avoid.getOrDefault(P.pack(x + dx, g + 1, z + dz), 0L) > b.tick ? "!" : "");
                }
                b.log(q.toString());
            }
        }
        private int[] column() {
            int[] best = null; double bs = 1e9;
            for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
                int cx = x + dx, cz = z + dz;
                if (dx == 0 && dz == 0 || badColumns.contains(P.pack(cx, 0, cz)) || b.foreign(cx, cz)) continue;
                int g = y + 2;
                while (g > y - 8 && b.mem.known(cx, g, cz) && b.mem.info(cx, g, cz).height <= 0 && !b.mem.info(cx, g, cz).is(Cells.WATER | Cells.LAVA)) g--;
                Cells.Info floor = b.mem.info(cx, g, cz);
                if (!b.mem.known(cx, g, cz) || !floor.is(Cells.FULL) || floor.is(Cells.CONTAINER | Cells.MACHINE | Cells.INTERACT | Cells.LEAVES)) continue;
                boolean on = b.stations.inside(b.me.dimension(), cx, g + 1, cz);
                for (int h = Math.max(g + 1, y - 1); h <= y + 2; h++) {
                    if (!b.mem.known(cx, h + 1, cz) || b.mem.info(cx, h + 1, cz).height > 0 || b.mem.info(cx, h, cz).height > 0) continue;
                    if (view(cx + 0.5, h + 1.62, cz + 0.5) == null) continue;
                    int need = h - g - 1;
                    double s = need * 3 + Math.hypot(cx + 0.5 - b.me.x(), cz + 0.5 - b.me.z()) * 0.4 + (on ? 60 : 0);
                    if (s < bs) { bs = s; best = new int[] {cx, g + 1, cz, h}; }
                }
            }
            return best;
        }
        private void leave() { if (tower != null) badColumns.add(P.pack(tower[0], 0, tower[2])); tower = null; at = null; foot = 0; climbSince = 0; b.nav.stop(); if (badColumns.size() > 5) noTower = true; tries = Math.max(tries, 2); }
        public void childDone(Task c, boolean good) { if (!good && tower != null && c.name.equals("goto") && foot > 2) leave(); }
        /** Null when I stand on top and there is something to aim at. */
        private R climb(Out out) {
            Avatar a = b.me;
            int need = tower[3] - Math.max(tower[1], P.floor(a.x()) == tower[0] && P.floor(a.z()) == tower[2] ? a.footY() : tower[1]);
            if (need > b.bag.countBuilding() && !begged) { begged = true; b.push(obtain(b, "minecraft:cobblestone", need + 2), "blocks for a pillar"); return R.RUN; }
            if (need > b.bag.countBuilding()) { noTower = true; tower = null; return R.RUN; }
            if (P.floor(a.x()) != tower[0] || P.floor(a.z()) != tower[2]) {
                climb = "to its foot"; climbSince = 0;
                if (!a.onGround() && !a.inWater()) return R.RUN;
                if (++foot > 4) { leave(); return R.RUN; }
                b.push(new Tasks.Goto(b, tower[0], tower[1], tower[2], 0.4).within(40), "to the foot of my pillar");
                return R.RUN;
            }
            if (climbSince == 0) climbSince = b.tick;
            if (b.tick - climbSince > 500) { leave(); return R.RUN; }
            double cx = tower[0] + 0.5 - a.x(), cz = tower[2] + 0.5 - a.z();
            if (Math.hypot(cx, cz) > 0.12) { out.move(a, cx, cz); out.sneak = true; }
            if (a.onGround() && a.y() > tower[3] - 0.3) {
                climb = "on top";
                if (Math.hypot(cx, cz) > 0.2) return R.RUN;
                at = view(a.x(), a.eyeY() + (a.eyeY() - a.y() < 1.5 ? 0.35 : 0), a.z());
                if (at == null) { leave(); return R.RUN; }
                since = 0; out.still(); out.sneak = false;
                return null;
            }
            climb = "going up";
            out.look = true; out.yaw = a.yaw(); out.pitch = 88; out.precise = true;
            if (!b.bag.holdBuilding() || a.pitch() < 78) return R.RUN;
            if (a.onGround()) { base = a.y(); if (Math.hypot(cx, cz) < 0.25) { out.jump = true; out.sneak = false; } return R.RUN; }
            Avatar.Cross c = a.cross();
            int by = P.floor(base + 0.2);
            if (a.y() > by + 1.0 && b.tick > tap && c != null && c.block() && c.face() == 1 && c.x() == tower[0] && c.z() == tower[2] && c.y() == by - 1) { out.useTap = true; tap = b.tick + 5; b.scaffold.add(P.pack(tower[0], by, tower[2])); }
            return R.RUN;
        }
        private boolean asked, looked;
        private int missed;
        private final Set<Long> no = new HashSet<>();
        private int[] from;
        private int nudge, before;
        private boolean cleared;
        /** More to pour close by: I stay up here for that. */
        Pour then(List<int[]> l) { then = l; return this; }
        private List<int[]> then = List.of(); private boolean begun;
        private R clear(Out out) {
            if (!cleared && from != null && b.me.y() > from[1] + 0.9 && b.bag.count(bucket) > 0) for (int[] q : then) if (Math.hypot(q[0] - x, q[2] - z) < 5 && Math.abs(q[1] - y) <= 2) { b.perch = from; b.nav.stop(); return done(note); }
            if (!cleared) { cleared = true; b.push(new StepsDown(b, x, y, z, from), "taking my steps down"); return R.RUN; }
            return done(note);
        }
    }

    /** Climb down from a job and take my own scaffolding away. */
    public static final class StepsDown extends Task {
        private final int x, y, z;
        private final int[] from;
        private boolean below;
        private int down, onto;
        /** @param from where I stood before climbing, or null */
        public StepsDown(Brain b, int x, int y, int z, int[] from) { super(b, "steps_down"); this.x = x; this.y = y; this.z = z; this.from = from; }
        private boolean again;
        // not from here: down to where I came from, over the edge if need be, and once more
        public void childDone(Task c, boolean good) { if (good) down = 0; else if (!again && from != null && c.name.equals("mine")) { again = true; down = 0; onto = 999; b.push(new Tasks.Goto(b, from[0], from[1], from[2], 2.5).within(20), "down again"); } }
        public R tick(Out out) {
            if (!below && from != null) {
                // climb down while the steps are still there
                if (b.me.footY() <= from[1]) { below = true; b.nav.stop(); return R.RUN; }
                Nav.State s = Tasks.walk(b, out, new Goal.Near(from[0], from[1], from[2], 2.5), new Nav.Style());
                if (s == Nav.State.ARRIVED || s == Nav.State.FAILED) { below = true; b.nav.stop(); }
                return R.RUN;
            }
            for (var it = b.scaffold.iterator(); it.hasNext(); ) { long p = it.next(); if (P.dist(p, x, y, z) > 10 || b.mem.info(P.x(p), P.y(p), P.z(p)).height <= 0) it.remove(); }
            long top = Long.MIN_VALUE;
            for (long p : b.scaffold) if (top == Long.MIN_VALUE || P.y(p) > P.y(top)) top = p;
            if (top == Long.MIN_VALUE || ++down > 900) { b.scaffold.clear(); return done(note); }
            int sx = P.x(top), sy = P.y(top), sz = P.z(top);
            if (P.floor(b.me.x()) == sx && P.floor(b.me.z()) == sz && b.me.footY() == sy + 1) { b.nav.stop(); if (b.me.onGround() || b.me.inWater()) b.hands.mine(out, sx, sy, sz); return R.RUN; }
            if (from != null && b.me.y() > from[1] + 2.5 && onto < 200) {
                // still up here: get on top of my own pillar and take it down under my feet
                onto++;
                Nav.State s = Tasks.walk(b, out, new Goal.At(sx, sy + 1, sz), new Nav.Style());
                if (s == Nav.State.ARRIVED) b.nav.stop();
                if (s == Nav.State.FAILED) { b.nav.stop(); onto = 999; }
                return R.RUN;
            }
            down += 300;
            b.push(new Tasks.Mine(b, sx, sy, sz), "taking my steps down");
            return R.RUN;
        }
    }

    /** Blocks that take a bucket from a player's hand. Everything else would let the water run out over the floor. */
    static boolean takesBucket(String id) { return Set.of("create:item_drain", "create:basin", "minecraft:cauldron", "minecraft:water_cauldron", "minecraft:lava_cauldron").contains(id); }
    /** One full bucket into a drain. Checks that it went in, and takes the liquid back when it ended up beside it. */
    public static final class Refill extends Task {
        private final String what, full;
        private final int x, y, z, room;
        private int tries, clicks, had;
        private long wait, since;
        private boolean clicked, there;
        private Set<Long> before = Set.of();
        /** @param max how much fits in, in thousandths */
        Refill(Brain b, String what, int x, int y, int z, int max) { super(b, "refill"); this.what = what; full = what.contains(":") ? what + "_bucket" : "minecraft:" + what + "_bucket"; this.x = x; this.y = y; this.z = z; room = Math.max(0, max - 1000); note = what + " into " + x + " " + y + " " + z; at(P.pack(x, y, z)); }
        public void pause() { b.nav.stop(); }
        /** Liquid that stands about near the drain. */
        private Set<Long> puddles() { Set<Long> s = new HashSet<>(); for (int dx = -3; dx <= 3; dx++) for (int dy = -4; dy <= 2; dy++) for (int dz = -3; dz <= 3; dz++) { Cells.Info i = b.mem.info(x + dx, y + dy, z + dz); if (i.is(what.equals("lava") ? Cells.LAVA : Cells.WATER) && (i.prop("level").isEmpty() || i.prop("level").equals("0"))) s.add(P.pack(x + dx, y + dy, z + dz)); } return s; }
        public R tick(Out out) {
            String id = b.mem.info(x, y, z).id;
            if (b.mem.known(x, y, z) && !takesBucket(id)) return fail("a " + id + " takes no bucket by hand");
            if (clicked) {
                out.lookAt(b.me, x + 0.5, y + 0.5, z + 0.5);
                if (b.tick < wait) return R.RUN;
                clicked = false;
                for (long p : puddles()) if (!before.contains(p)) {
                    b.log("refill: the " + what + " ran out at " + P.str(p) + ", taking it back");
                    if (++tries > 2) { b.push(new Fill(b, what, p), "it went beside the drain"); return R.RUN; }
                    wait = b.tick + 60;
                    b.push(new Fill(b, what, p), "it went beside the drain");
                    return R.RUN;
                }
                if (b.bag.count(full) < had) return done(note);
                if (++clicks > 4) return fail("the drain at " + x + " " + y + " " + z + " does not take the " + what);
            }
            if (tries > 2) return fail("the " + what + " runs out beside the drain");
            if (b.bag.count(full) == 0) return fail("I have no " + full);
            if (!there) {
                Nav.State s = Tasks.walk(b, out, new Goal.Reach(x, y, z, 3.8, b.mem), new Nav.Style().place(clicks > 0));
                if (s == Nav.State.ARRIVED) { there = true; b.nav.stop(); since = b.tick; }
                if (s == Nav.State.FAILED) { b.nav.stop(); if (++clicks > 3) return fail("cannot get to the drain: " + b.nav.why); }
                return R.RUN;
            }
            if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
            // it only takes a whole bucket: wait until the last one has run off
            int lv = b.seenNow(P.pack(x, y, z)) ? b.eye.level(x, y, z) : -1;
            if (lv > room) {
                out.lookAt(b.me, x + 0.5, y + 0.8, z + 0.5); b.attend(x + 0.5, y + 0.8, z + 0.5);
                if (b.tick - since > 900) return fail("the drain is still full, nothing runs off");
                return R.RUN;
            }
            if (b.tick < wait) { out.lookAt(b.me, x + 0.5, y + 0.8, z + 0.5); return R.RUN; }
            if (b.tick - since > 1200) return fail("cannot get the crosshair on the drain");
            if (!b.bag.hold(i -> i.id.equals(full), i -> 0)) return R.RUN;
            had = b.bag.count(full);
            Set<Long> now = puddles();
            if (b.hands.click(out, x, y, z)) { before = now; clicked = true; wait = b.tick + 25; }
            return R.RUN;
        }
    }
    /** A bucket of what a machine makes on the side. Nothing there: it makes some first. */
    static final class Scoop extends Task {
        private final Stations.Built s;
        private final String full, feed;
        private final int had;
        private int tries, runs;
        private String err = "";
        private boolean ran;
        Scoop(Brain b, Stations.Built s, String full, String feed) { super(b, "scoop"); this.s = s; this.feed = feed; this.full = full; had = b.bag.count(full); note = full + " from " + s.id; }
        public void childDone(Task c, boolean good) { if (!good) err = c.note; }
        public R tick(Out out) {
            Stations.Module m = b.stations.modules.get(s.id);
            if (m == null || m.scoop == null) return fail("nothing to take " + full + " from");
            if (b.bag.count(full) > had) return done("took " + full + " from " + s.id);
            if (!err.isEmpty() && (ran || tries > 3)) return fail("no " + full + ": " + err);
            err = "";
            if (tries <= runs) {
                if (b.bag.count("minecraft:bucket") == 0) return fail("I have no bucket");
                tries++; ran = false;
                int[] w = b.stations.at(s, m.scoop[0], m.scoop[1], m.scoop[2]);
                b.push(new UseOn(b, "minecraft:bucket", w[0], w[1], w[2], "up", 1), "taking a bucket"); // from above: the middle of a side is the filter
                return R.RUN;
            }
            if (runs++ >= 2) return fail(s.id + " gives no " + full);
            if (b.bag.count(feed) < 4) return fail("I have no " + feed + " to make " + full + " from");
            ran = true;
            UseStation u = new UseStation(b, s, new LinkedHashMap<>(Map.of(feed, 4)), Map.of(), 4, false);
            u.total = 4; // coke or charcoal, whatever it makes of it
            b.push(u, "making some first");
            return R.RUN;
        }
    }
    /** Everything that goes into one chest in one visit, the wrong things out of it first. */
    static final class Feed extends Tasks.AtBox {
        private final Map<String, Integer> left;
        private final Map<String, Integer> out;
        private Tasks.Split split;
        private long next;
        private int stall;
        private String err = "";
        /** @param out where to note what was taken out, or null to leave alone what is in there */
        Feed(Brain b, long pos, Map<String, Integer> put, Map<String, Integer> out) { super(b, "deposit"); left = new LinkedHashMap<>(put); this.out = out; note = text(put); begin(pos); }
        private R over(MenuView m) { MenuView n = b.me.menu(); b.chests.record(b.me.dimension(), box, b.mem.info(P.x(box), P.y(box), P.z(box)).id, n != null ? n : m); return R.DONE; }
        R inside(MenuView m, Out o) {
            if (split != null) { if (split.step(b)) { split = null; next = b.tick + 3; } return R.RUN; }
            if (b.tick < next) return R.RUN;
            next = b.tick + 3 + b.rnd.nextInt(3);
            if (++stall > 120) { err = "it does not go in"; return over(m); }
            if (out != null && !cleared) for (int i = 0; i < m.own; i++) {
                ItemView k = m.slots.get(i);
                if (k.empty() || b.bag.free() == 0) continue;
                // what belongs in there anyway may as well stay and count
                int w = left.getOrDefault(k.id, 0);
                if (w >= k.count) { if (stay.add(i)) left.put(k.id, w - k.count); continue; }
                if (stay.contains(i)) continue;
                out.merge(k.id, k.count, Integer::sum);
                b.me.click(i, 0, Avatar.Click.QUICK);
                return R.RUN;
            }
            cleared = true;
            for (var e : left.entrySet()) {
                int n = e.getValue();
                if (n <= 0) continue;
                ItemView v = null;
                for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && i.id.equals(e.getKey()) && (v == null || i.count <= n && i.count > v.count)) v = i; }
                if (v == null) { err = "I do not have " + n + " " + e.getKey() + " in my bag"; return over(m); }
                int spot = -1;
                for (int k = 0; k < m.own; k++) if (m.slots.get(k).empty() || m.slots.get(k).id.equals(e.getKey()) && m.slots.get(k).count + Math.min(n, v.count) <= m.slots.get(k).max) { spot = k; break; }
                if (spot < 0 && some) { if (makeRoom(m)) return R.RUN; continue; }
                if (spot < 0) { err = "there is no room in it"; return over(m); }
                if (v.count <= n) { e.setValue(n - v.count); b.me.click(m.mine[v.slot], 0, Avatar.Click.QUICK); }
                else { split = new Tasks.Split(m.mine[v.slot], spot, n); e.setValue(0); }
                return R.RUN;
            }
            return over(m);
        }
        private Map<String, Integer> extra = Map.of(); private Set<String> keep = Set.of(); private java.util.function.BiConsumer<String, Integer> gone; private int moved;
        /** No room: what is not wanted in there comes out, the useless first. The number of each that may go is used up on the way. */
        Feed out(Map<String, Integer> extra, Set<String> keep, java.util.function.BiConsumer<String, Integer> gone) { this.extra = extra; this.keep = keep; this.gone = gone; return this; }
        private boolean makeRoom(MenuView m) {
            if (moved >= 12 || b.bag.free() < 4) return false;
            int at = -1; for (int k = 0; k < m.own; k++) { ItemView i = m.slots.get(k); int e = i.empty() || keep.contains(i.id) ? 0 : extra.getOrDefault(i.id, 0); if (e >= i.count && (at < 0 || e > extra.get(m.slots.get(at).id))) at = k; }
            if (at < 0) return false;
            ItemView i = m.slots.get(at); extra.merge(i.id, -i.count, Integer::sum); gone.accept(i.id, i.count); moved++; b.me.click(at, 0, Avatar.Click.QUICK); return true;
        }
        private boolean cleared, some;
        /** As much as fits in, the rest is for the next chest. */
        Feed some() { some = true; return this; }
        private final Set<Integer> stay = new HashSet<>();
        void unreachable(String why) { err = why; }
        public void pause() { super.pause(); split = null; }
        public R tick(Out o) { if (!run(o)) return R.RUN; return err.isEmpty() ? done("put in " + note) : fail(err); }
    }

    /** The parts of a machine whose movement shows, as far as they have been seen. */
    private static List<Long> wheels(Brain b, Stations.Built s) {
        List<Long> l = new ArrayList<>();
        int[] q = b.stations.box(s);
        for (int x = q[0]; x <= q[3]; x++) for (int y = q[1]; y <= q[4]; y++) for (int z = q[2]; z <= q[5]; z++) if (b.mem.info(x, y, z).is(Cells.MACHINE)) l.add(P.pack(x, y, z));
        return l;
    }
    /** Is it turning? 1 yes, 0 no, -1 when I cannot tell from here. Only what I looked at in the last seconds counts. */
    static int turning(Brain b, Stations.Built s) {
        int seen = 0;
        boolean wheel = false, dead = false, any = false;
        for (long p : wheels(b, s)) {
            double v = b.speedOf(p);
            if (Double.isNaN(v)) continue;
            seen++;
            boolean on = Math.abs(v) > 0.01;
            any |= on;
            if (b.mem.info(P.x(p), P.y(p), P.z(p)).id.contains("water_wheel")) { wheel = true; dead |= !on; }
        }
        return seen == 0 ? -1 : any && !(wheel && dead) ? 1 : 0;
    }
    /** Is anything being worked on: a press going down, things on a belt. -1 when nothing of the kind is in view. */
    static int working(Brain b, Stations.Built s) { int r = -1; for (long p : wheels(b, s)) if (b.seenNow(p)) r = Math.max(r, b.busyAt(p)); return r; }

    /** Walk up to a machine, look it over, and put right what stops it: water that is missing, a fire that is out. */
    public static final class Repair extends Task {
        private final Stations.Built s;
        private final Stations.Module m;
        private int phase, step, tries, fixed;
        private long since;
        private boolean ok = true;
        private String last = "";
        private Pour peek;
        private final Set<Integer> poured = new HashSet<>();
        Repair(Brain b, Stations.Built s) { super(b, "check_machine"); this.s = s; m = b.stations.modules.get(s.id); note = s.id; int[] q = b.stations.box(s); at((q[0] + q[3]) / 2.0, q[1], (q[2] + q[5]) / 2.0); }
        public void childDone(Task c, boolean good) { ok = good; if (!good) last = c.note; }
        private static boolean source(Cells.Info i) { return (i.is(Cells.WATER) || i.is(Cells.LAVA)) && (i.prop("level").isEmpty() || i.prop("level").equals("0")); }
        public R tick(Out out) {
            if (m == null) return fail("I do not know this machine");
            int[] q = b.stations.box(s);
            switch (phase) {
                case 0 -> {
                    phase = 1; since = b.me.gameTime();
                    List<Long> pts = wheels(b, s);
                    for (Stations.Step t : m.after) { int[] w = b.stations.at(s, t.x, t.y, t.z); pts.add(P.pack(w[0], w[1], w[2])); if (t.cell) b.mem.doubt(w[0], w[1], w[2]); } // what I remember may be from before the trouble
                    if (pts.isEmpty()) return R.RUN;
                    int mx = (q[0] + q[3]) / 2, mz = (q[2] + q[5]) / 2;
                    b.push(new Tasks.Study(b, pts, b::seenNow, new Goal.Column(mx, mz, Math.max(q[3] - q[0], q[5] - q[2]) / 2.0 + 4), 60), "is everything as it should be?");
                }
                case 1 -> { // the water
                    if (!mended && turning(b, s) != 1) { mended = true; if (mend()) { phase = 0; step = 0; return R.RUN; } }
                    boolean runs = turning(b, s) == 1;
                    while (step < m.after.size()) {
                        Stations.Step t = m.after.get(step);
                        int[] w = b.stations.at(s, t.x, t.y, t.z);
                        if (!t.cell || !t.use.contains("water")) { step++; continue; }
                        long p = P.pack(w[0], w[1], w[2]);
                        Task warm = Frost.care(b, w[0], w[1], w[2]);
                        if (warm != null) { b.push(warm, "against the frost in " + s.id); return R.RUN; }
                        if (b.seenNow(p) && b.mem.info(w[0], w[1], w[2]).is(Cells.WATER)) { step++; peek = null; tries = 0; continue; }
                        if (peek != null) {
                            // back from looking into it
                            boolean wet = peek.wet, saw = peek.saw;
                            peek = null;
                            if (wet || !saw) { step++; continue; }
                        } else if (!b.seenNow(p)) {
                            if (runs) { step++; continue; }
                            peek = new Pour(b, t.use, w[0], w[1], w[2]).look();
                            b.push(peek, "is there water in it?");
                            return R.RUN;
                        }
                        if (tries++ > 2) return fail("the water at " + w[0] + " " + w[1] + " " + w[2] + " does not stay: " + last);
                        if (b.bag.count(t.use) == 0) { b.push(new Get(b, Map.of(t.use, 1), true), "water for " + s.id); return R.RUN; }
                        poured.add(step); fixed++;
                        b.push(new Pour(b, t.use, w[0], w[1], w[2]), "water was missing in " + s.id);
                        return R.RUN;
                    }
                    phase = 2;
                }
                case 2 -> { // the fires
                    for (int x = q[0]; x <= q[3]; x++) for (int y = q[1]; y <= q[4]; y++) for (int z = q[2]; z <= q[5]; z++) {
                        Cells.Info i = b.mem.info(x, y, z);
                        if (!i.id.endsWith("campfire") || !i.prop("lit").equals("false") || !b.seenNow(P.pack(x, y, z))) continue;
                        if (++fires > 4) return fail("the fire in " + s.id + " does not stay lit");
                        if (b.bag.count("minecraft:flint_and_steel") == 0) { if (fires > 2) return fail("nothing to light the fire with: " + last); b.push(obtain(b, "minecraft:flint_and_steel", 1), "the fire is out"); return R.RUN; }
                        fixed++;
                        b.push(new UseOn(b, "minecraft:flint_and_steel", x, y, z, "", 1), "the fire is out");
                        return R.RUN;
                    }
                    phase = 3; since = b.tick;
                }
                default -> { // and does it turn?
                    int t = turning(b, s);
                    if (t == 1 || t < 0 && b.tick - since > 60) return done(s.id + (t == 1 ? " is running" : " looks as it should") + (fixed > 0 ? ", put " + fixed + (fixed == 1 ? " thing" : " things") + " right" : ""));
                    if (b.tick - since > 160) {
                        String why = b.stressed(wheels(b, s)) ? "it has more to turn than its wheel can" : "everything I can see is in place but nothing turns" + gaps();
                        return fail(why);
                    }
                    watch(b, s, out);
                }
            }
            return R.RUN;
        }
        private int fires;
        private boolean mended;
        /** Blown up or dug away by mistake: the cannon puts in what is missing and leaves the rest alone. */
        private int hands;
        private boolean mend() {
            if (b.cannon == null || b.job != null && b.job.started && b.job.stage != Build.Stage.DONE) return false;
            try {
                Schem h = Schem.read(b.cannon.read(m.schematic));
                java.util.function.Predicate<int[]> gone = p -> {
                    String id = Schem.id(h.palette.get(p[3]));
                    int[] w = h.world(p, s.x, s.y, s.z, s.turns);
                    Cells.Info i = b.mem.info(w[0], w[1], w[2]);
                    return !id.endsWith(":air") && Names.seedFor(id).isEmpty() && b.mem.known(w[0], w[1], w[2]) && !i.id.equals(id) && (i.is(Cells.AIR | Cells.REPLACEABLE) || i.is(Cells.WATER) && i.height <= 0);
                };
                Map<String, Integer> all = h.materials(b.cannon::cost), miss = h.materials(b.cannon::cost, gone);
                if (miss.isEmpty()) return false;
                // a few plain stones: by hand, the cannon and its powder are for more than that
                if (hands < 3 && miss.keySet().stream().allMatch(k -> k.matches("minecraft:(polished_)?andesite|minecraft:cobblestone")) && miss.values().stream().mapToInt(Integer::intValue).sum() <= 10) {
                    hands++; fixed++; int n = 0;
                    List<int[]> l = new ArrayList<>(); for (int[] p : h.blocks) if (gone.test(p)) l.add(p);
                    l.sort(Comparator.comparingInt((int[] p) -> -h.world(p, s.x, s.y, s.z, s.turns)[1])); // the last pushed is done first: from the ground up
                    for (int[] p : l) { int[] w = h.world(p, s.x, s.y, s.z, s.turns); b.push(new Tasks.Place(b, Schem.id(h.palette.get(p[3])), w[0], w[1], w[2], false).within(60), "a stone that is missing in " + s.id); n++; }
                    for (var e : miss.entrySet()) if (b.bag.count(e.getKey()) < e.getValue()) b.push(new Get(b, Map.of(e.getKey(), e.getValue()), true), "stones for " + s.id);
                    return n > 0;
                }
                Orders.Order o = new Orders.Order();
                o.task = "build"; o.args.put("what", m.schematic.toLowerCase(Locale.ROOT)); o.args.put("x", s.x); o.args.put("y", s.y); o.args.put("z", s.z); o.args.put("rotation", s.turns * 90);
                String no = Build.say(b, o);
                if (no != null) { b.log("mend: " + no); return false; }
                Task t = Build.make(b, o);
                b.job.siteOk = true;
                b.job.fed.putAll(Site.minus(all, miss));
                b.event("note", s.id + " is damaged, putting back " + text(miss));
                fixed++;
                b.grant(12000);
                b.push(t.within(6000), "mending " + s.id);
                return true;
            } catch (java.io.IOException | RuntimeException e) { b.log("mend: " + e); return false; }
        }
        /** Blocks of the plan that are not there. */
        /** Stones of mine that lie inside a machine where nothing belongs, the highest first. */
        static List<int[]> litter(Brain b, Stations.Built s) {
            List<int[]> l = new ArrayList<>(); Stations.Module m = b.stations.modules.get(s.id);
            if (b.cannon == null || m == null) return l;
            try {
                Schem h = Schem.read(b.cannon.read(m.schematic)); Set<Long> own = new HashSet<>();
                for (int[] p : h.blocks) if (!Schem.id(h.palette.get(p[3])).endsWith(":air")) { int[] w = h.world(p, s.x, s.y, s.z, s.turns); own.add(P.pack(w[0], w[1], w[2])); }
                int[] q = b.stations.box(s);
                for (int y = q[4] + 3; y >= q[1]; y--) for (int x = q[0]; x <= q[3]; x++) for (int z = q[2]; z <= q[5]; z++) if (!own.contains(P.pack(x, y, z)) && b.mem.known(x, y, z) && Set.of("minecraft:cobblestone", "minecraft:dirt", "minecraft:cobbled_deepslate", "minecraft:netherrack", "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:tuff").contains(b.mem.info(x, y, z).id)) l.add(new int[] {x, y, z});
            } catch (java.io.IOException | RuntimeException e) { }
            // a generator makes its own cobblestone in there
            if (m.harvest && s.after >= m.after.size()) l.clear();
            return l;
        }
        private String gaps() {
            if (b.cannon == null) return "";
            try {
                Schem h = Schem.read(b.cannon.read(m.schematic));
                Schem.Seen c = h.compare(b.mem, s.x, s.y, s.z, s.turns, (x, y, z) -> b.mem.known(x, y, z));
                return c.gaps().isEmpty() ? "" : ". Missing or different: " + String.join("; ", c.gaps());
            } catch (java.io.IOException | RuntimeException e) { return ""; }
        }
    }
    /** Eyes on the machine while it works: the wheel first, now and then something else that moves. */
    static void watch(Brain b, Stations.Built s, Out out) {
        long p = b.watching;
        if (b.tick > b.watchUntil || p == Long.MIN_VALUE) {
            List<Long> l = new ArrayList<>();
            for (long k : wheels(b, s)) if (!Double.isNaN(b.eye.spin(P.x(k), P.y(k), P.z(k))) && Goal.aim(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), P.x(k), P.y(k), P.z(k), 16) != null) l.add(k);
            p = b.watching = l.isEmpty() ? Long.MIN_VALUE : l.get(b.rnd.nextInt(l.size()));
            b.watchUntil = b.tick + 60 + b.rnd.nextInt(100);
        }
        if (p == Long.MIN_VALUE) { b.rest(out); return; }
        out.lookAt(b.me, P.x(p) + 0.5, P.y(p) + 0.5, P.z(p) + 0.5);
        out.follow = true;
        b.attend(P.x(p) + 0.5, P.y(p) + 0.5, P.z(p) + 0.5);
    }

    /** What a machine that gives nothing looks like, for the log. */
    static String look(Brain b, Stations.Built s, Stations.Module m) {
        StringBuilder t = new StringBuilder();
        try {
            if (b.cannon != null) {
                Schem h = Schem.read(b.cannon.read(m.schematic));
                for (int[] p : h.blocks) {
                    int[] w = h.world(p, s.x, s.y, s.z, s.turns);
                    String id = Schem.id(h.palette.get(p[3]));
                    Cells.Info i = b.mem.info(w[0], w[1], w[2]);
                    if (!id.endsWith(":air") && b.mem.known(w[0], w[1], w[2]) && !i.id.equals(id)) t.append(id).append(" is ").append(i.id).append(" at ").append(p[0] + "," + p[1] + "," + p[2]).append("; ");
                    if (id.equals("create:belt") || id.contains("fan")) t.append(p[0] + "," + p[1] + "," + p[2]).append(" turns ").append(b.eye.spin(w[0], w[1], w[2])).append(" busy ").append(b.eye.busy(w[0], w[1], w[2])).append("; ");
                }
            }
            for (Stations.Step k : m.after) if (k.cell) { int[] w = b.stations.at(s, k.x, k.y, k.z); Cells.Info i = b.mem.info(w[0], w[1], w[2]); t.append("poured cell ").append(k.x + "," + k.y + "," + k.z).append(b.mem.known(w[0], w[1], w[2]) ? " " + i.id + " " + i.prop("level") : " not seen").append("; "); }
            for (Sighting e : b.vision.sightings.values()) if (e.item) t.append(e.detail).append(" lies at ").append(P.floor(e.x) + " " + P.floor(e.y) + " " + P.floor(e.z)).append("; ");
        } catch (java.io.IOException | RuntimeException e) { t.append(e); }
        return t.toString();
    }

    /** One batch through a built module. */
    public static final class UseStation extends Task {
        public boolean patient() { return true; }
        private final Stations.Built s;
        private final Stations.Module m;
        private final Map<String, Integer> in, all, expect;
        private final int runs;
        private final boolean hot;
        private final Map<String, Integer> got = new TreeMap<>(), left = new TreeMap<>();
        private int phase, port;
        private long since, next, lit = Long.MIN_VALUE, step;
        private String err = "";
        public UseStation(Brain b, Stations.Built s, Map<String, Integer> in, Map<String, Integer> expect, int runs, boolean hot) { super(b, "station"); this.s = s; this.m = b.stations.modules.get(s.id); this.in = new LinkedHashMap<>(in); all = new LinkedHashMap<>(in); this.expect = expect; this.runs = runs; this.hot = hot && !m.fuel.isEmpty(); note = s.id + ": " + text(expect); }
        public void childDone(Task c, boolean good) {
            // a slot that was missed gets another go before the whole thing is called off
            if (!good && phase == 2 && !cells.isEmpty() && !pressed && cellTry >= 0 && c instanceof UseOn && ++cellTries < 4) { cellAt = cellTry; return; }
            if (!good) err = c.note;
        }
        private int cellTry = -1, cellTries;
        private long workedAt;
        private long pos(Stations.Port p) { int[] w = b.stations.at(s, p.x, p.y, p.z); return P.pack(w[0], w[1], w[2]); }
        List<String> any = List.of();
        /** When set, this many things of any kind are enough. */
        int total;
        private boolean enough() { if (ends > 0) { int n = 0; for (var e : got.entrySet()) if (!e.getKey().equals(half)) n += e.getValue(); return n >= ends; } if (total > 0) { int n = 0; for (int v : got.values()) n += v; return n >= total; } if (!any.isEmpty()) { for (String s : any) if (got.containsKey(s)) return true; return false; } for (var e : expect.entrySet()) if (got.getOrDefault(e.getKey(), 0) < e.getValue()) return false; return true; }
        /** Which input takes this item: one that names it, else the first that names nothing. */
        private Stations.Port portFor(String id) { for (Stations.Port p : m.input) if (p.items.contains(id) || p.item.equals(id)) return p; for (Stations.Port p : m.input) if (p.items.isEmpty() && p.item.isEmpty()) return p; return m.input.get(0); }
        /** Items that belong in a certain chest, such as what a deployer holds. */
        final Map<String, Stations.Port> places = new HashMap<>();
        /** On a line: what goes into which chest, for all rounds, the parts themselves last. Two deployers may well use the same thing. */
        private final Map<Stations.Port, Map<String, Integer>> loads = new LinkedHashMap<>();
        private Stations.Port entry;
        /** How the lever has to be, null when there is none to set. */
        private Boolean rest;
        private int flips;
        /** On a line every part ends as something, if only as scrap: this many things that are not half made. */
        private int ends;
        /** A whole sequence on one belt. pick is one item for each input of the recipe. */
        static UseStation line(Brain b, Stations.Built s, Resolver.Way y, List<String> pick, int k) {
            UseStation u = new UseStation(b, s, Map.of(), Map.of(y.out, Math.max(1, (int) Math.floor(k * y.makes * (y.makes == Math.rint(y.makes) ? 1 : 0.75)))), k, false);
            int n = 0;
            for (int[] q : y.steps) if (q[1] > 0) { Stations.Port p = u.m.held(++n); if (p == null) { u.err = "there is no chest for deployer " + n; return u; } u.loads.put(p, Map.of(pick.get(q[1]), k * y.loops)); }
            u.entry = u.m.entry(y.chain.get(0).equals("SAW"));
            if (u.entry == null) { u.err = "there is no chest for the parts"; return u; }
            u.loads.put(u.entry, Map.of(pick.get(0), k));
            u.half = y.word; u.ends = Math.max(k, (int) (k * y.makes + 1e-6));
            if (u.m.lever != null) u.rest = y.line < 2;
            return u;
        }
        /** The half made part of a sequence; it goes round until it is something else. */
        String half = "";
        String fluid = "";
        private long settle;
        double pour;
        /** The item for the filter of a saw, "" to clear it, null to leave it alone. */
        String filter;
        private boolean filtered;
        private int flushed;
        private boolean basin() { return m.tankBlock.equals("create:basin"); }
        /** Mechanical crafters: the item for each slot, row by row. */
        final List<String> cells = new ArrayList<>();
        int width;
        private int poured, cellAt, pours;
        private boolean pressed, down;
        void leave(String id) { in.remove(id); all.remove(id); }
        private double span() { return runs * m.seconds + 12; }
        private static boolean clicked(Stations.Port f) { return f.how.equals("use") || !f.kind.equals("container"); }
        /** How much fuel the whole batch burns. */
        private int fuel(Stations.Port f) { return clicked(f) ? (int) Math.ceil(span() / (f.seconds * 0.8)) + 1 : f.keep; }
        private boolean emptied, mended;
        private final Set<Stations.Port> emptiedPorts = new HashSet<>();
        private long busyAt, still;
        private int visits;
        private int seen;
        private boolean upFirst;
        private int hand;
        private int base = -1, checks, laid = -1, purges; private long fired; private boolean asked;
        /** How much I hold of all that goes into the grid. */
        private int held() { int n = 0; for (String k : new HashSet<>(cells)) if (!k.isEmpty()) n += b.bag.count(k); return n; }
        /** A found wall has no chest of its own: its work turns up in the store or in a chest beside it, and there I count it. */
        private R wallOut(Out out) {
            String id = expect.keySet().iterator().next();
            if (!asked) { if (b.tick < next) { watch(b, s, out); return R.RUN; } asked = true; Set<Long> l = Wall.ends(b, s); b.push(new Tasks.ScanChests(b, 64).only(l::contains).about(b.me.dimension().equals(s.dim) ? l.iterator().next() : 0L).within(90), "is it in the store"); return R.RUN; }
            asked = false; int n = total(id) - base;
            if (n > 0) { got.put(id, n); s.stalls = 0; b.event("station_done", s.id + " made " + text(got)); return done(s.id + " made " + text(got)); }
            if (++checks >= 6) { err = "the crafters gave nothing that I can find in the store or a chest beside them"; return R.RUN; }
            next = b.tick + 200; return R.RUN;
        }
        private int total(String id) { int n = 0; for (long p : Wall.ends(b, s)) { Chests.Rec r = b.chests.get(s.dim, p); if (r != null) n += r.items.getOrDefault(id, 0); } return n; }
        public R tick(Out out) {
            if (Own.hand(m)) { if (hand++ == 0) { b.push(new Own.Run(b, s, all, expect, runs), "by hand"); return R.RUN; } return err.isEmpty() ? done("made it with what stands here") : fail(err); }
            // from the bottom of a mine the machines are up the stairs, not through the rock
            if (!upFirst) { upFirst = true; if (Tasks.Surface.deep(b) && s.y - b.me.y() > 14) { b.push(new Tasks.Surface(b).within(700), "up to " + s.id); return R.RUN; } }
            if (m.wall && base < 0 && err.isEmpty()) {
                if (width > m.cols || (cells.size() + width - 1) / Math.max(1, width) > m.rows) return fail("the wall of crafters is too small for that");
                if (Wall.ends(b, s).isEmpty()) return fail("I know neither a store nor a chest where the crafters put their work");
                base = total(expect.keySet().iterator().next());
            }
            if (!err.isEmpty() && phase < 4) { left.clear(); phase = 4; port = 0; }
            switch (phase) {
                case 0 -> { // nothing from an earlier batch may be in the way
                    if (flushed < m.flush.size() && (flushed > 0 || !s.fluid.isEmpty() && (basin() || !s.fluid.equals(fluid) && pour > 0))) {
                        // out with it and back in: that empties it for good. Marked as empty first, or making a spare part here would start this all over
                        String was = s.fluid; s.fluid = "";
                        Stations.Step t = m.flush.get(flushed++); int[] w = b.stations.at(s, t.x, t.y, t.z);
                        b.push(new Renew(b, t.use, w[0], w[1], w[2]), "getting rid of what is left" + (was.isEmpty() ? "" : " of the " + was));
                        return R.RUN;
                    }
                    List<Stations.Port> ps = new ArrayList<>();
                    if (!s.clean) {
                        ps.addAll(m.output);
                        // inputs that get something now are emptied in the same visit
                        if (!m.gridded()) { Set<Stations.Port> soon = new HashSet<>(); for (String k : in.keySet()) soon.add(places.containsKey(k) ? places.get(k) : portFor(k)); soon.addAll(loads.keySet()); for (Stations.Port p : m.input) if (!soon.contains(p)) ps.add(p); }
                    }
                    if (port < ps.size()) { long p = pos(ps.get(port++)); b.push(new Visit(b, "emptying " + s.id, p, 900, (v, q) -> take(v, left)), "emptying it first"); return R.RUN; }
                    if (!left.isEmpty()) b.log(s.id + " still held " + text(left));
                    // what I came for was lying there finished since the last time
                    if (!left.isEmpty() && !expect.isEmpty() && any.isEmpty() && total == 0 && expect.entrySet().stream().allMatch(e -> left.getOrDefault(e.getKey(), 0) >= e.getValue())) { got.putAll(left); s.stalls = 0; s.clean = true; return done(s.id + " still had " + text(left)); }
                    left.clear();
                    s.clean = false;
                    phase = 1; port = 0;
                }
                case 1 -> { // fuel in the bag, then in the machine
                    if (rest != null) {
                        int[] w = b.stations.at(s, m.lever[0], m.lever[1], m.lever[2]);
                        String now = b.mem.info(w[0], w[1], w[2]).prop("powered");
                        if (!now.isEmpty()) s.lever = now.equals("true");
                        if (s.lever != rest) {
                            if (++flips > 3) { err = "the lever does not move"; return R.RUN; }
                            if (now.isEmpty()) s.lever = rest;
                            b.push(new UseOn(b, "", w[0], w[1], w[2], "", 1), rest ? "the second deployer has a rest" : "both deployers work"); return R.RUN;
                        }
                    }
                    if (filter != null && !filtered && m.filter != null) { filtered = true; int[] w = b.stations.at(s, m.filter[0], m.filter[1], m.filter[2]); b.push(new UseOn(b, filter, w[0], w[1], w[2], "up", 1), filter.isEmpty() ? "clearing the filter" : "setting the filter to " + filter); return R.RUN; }
                    if (hot && port < m.fuel.size() * 2) {
                        Stations.Port f = m.fuel.get(port / 2);
                        int n = fuel(f);
                        if (port % 2 == 0) {
                            port++;
                            if (b.bag.count(f.item) < n && !bring(b, Map.of(f.item, n), "fuel for " + s.id) && b.recipes != null) b.push(obtain(b, f.item, n - b.bag.count(f.item)), "fuel for " + s.id);
                            return R.RUN;
                        }
                        port++;
                        if (b.bag.count(f.item) == 0) return R.RUN; // it may still have some; a stall will tell
                        if (!clicked(f)) b.push(new Visit(b, "fuel for " + s.id, pos(f), 400, (v, o) -> feed(v, f.item, f.keep)), "fuel");
                        return R.RUN;
                    }
                    if (pour > 0) {
                        // the tank takes full buckets; one stays in the spout for good
                        String full = fluid.contains(":") ? fluid + "_bucket" : "minecraft:" + fluid + "_bucket";
                        if (!s.fluid.isEmpty() && !s.fluid.equals(fluid)) { err = "the tank still has " + s.fluid + " in it, it has to be emptied by hand first"; return R.RUN; }
                        int[] w = b.stations.at(s, m.tank[0], m.tank[1], m.tank[2]);
                        String at = b.mem.known(w[0], w[1], w[2]) ? b.mem.info(w[0], w[1], w[2]).id : m.tankBlock;
                        if (!at.isEmpty() && !takesBucket(at)) { err = "a " + at + " takes no bucket by hand"; return R.RUN; }
                        int want = (int) Math.ceil(pour - 1e-6);
                        if (poured < want) {
                            if (++pours > want * 4 + 6) { err = "could not fill the tank"; return R.RUN; }
                            if (b.bag.count(full) > 0) { poured++; b.push(new Refill(b, fluid, w[0], w[1], w[2], m.tankMax), "filling the tank"); }
                            else if (fluid.contains(":")) err = "I have no " + full;
                            else if (b.bag.count("minecraft:bucket") > 0) b.push(new Fill(b, fluid), "for the tank");
                            else if (!bring(b, Map.of("minecraft:bucket", 1), "for the tank")) b.push(obtain(b, "minecraft:bucket", 1), "for the tank");
                            return R.RUN;
                        }
                        s.fluid = basin() && Math.abs(want - pour) < 1e-3 ? "" : fluid; // of a basin nothing is left when the numbers fit
                        if (poured > 0 && !basin()) { if (settle == 0) { settle = b.tick + 200; b.nav.stop(); } if (b.tick < settle) return R.RUN; } // until the pump has lifted it into the spout: an empty one tells CreateLazyTick for good that this thing is never filled
                    }
                    phase = 2;
                }
                case 2 -> { // inputs, one container at a time
                    if (!cells.isEmpty()) { // one item into each mechanical crafter, then the button
                        if (fired > 0) { // fired with the wrong things in it: they lie before the wall or went on into the store
                            if (b.tick < fired) { watch(b, s, out); return R.RUN; }
                            fired = 0; cellAt = 0; cellTry = -1; laid = -1; int[] q = b.stations.box(s);
                            b.push(new Tasks.Collect(b, i -> true, 7, 8).at_(P.pack((q[0] + q[3]) / 2, q[1], (q[2] + q[5]) / 2)).within(20), "what came out of it"); return R.RUN;
                        }
                        if (laid < 0) { Map<String, Integer> n = new HashMap<>(); for (String k : cells) if (!k.isEmpty()) n.merge(k, 1, Integer::sum); if (bring(b, n, "for " + s.id)) return R.RUN; laid = held(); }
                        while (cellAt < cells.size() && cells.get(cellAt).isEmpty()) cellAt++;
                        if (cellAt < cells.size()) {
                            Stations.Port q = null;
                            for (Stations.Port p : m.input) if (p.row == cellAt / width && p.col == cellAt % width) q = p;
                            if (q == null) { err = "the grid is too small"; return R.RUN; }
                            long p = pos(q);
                            if (cellTry != cellAt) { cellTry = cellAt; cellTries = 0; }
                            b.push(new UseOn(b, cells.get(cellAt++), P.x(p), P.y(p), P.z(p), (m.face.isEmpty() ? Stations.turn("north", s.turns) : m.face), 1), "filling the grid");
                            return R.RUN;
                        }
                        if (!b.scaffold.isEmpty() && !down) { down = true; int[] q = b.stations.box(s); b.push(new StepsDown(b, (q[0] + q[3]) / 2, q[1], (q[2] + q[5]) / 2, null), "taking my steps down"); return R.RUN; }
                        // a crafter that took nothing had something else in it: out with all of it, and once more
                        if (!pressed && m.wall && m.start != null && laid - held() < cells.stream().filter(k -> !k.isEmpty()).count() && ++purges < 3) {
                            b.log(s.id + " still holds other things, " + (laid - held()) + " places took what I had for them: emptying it"); fired = b.tick + (long) (m.seconds * 20) + 200; int[] w = b.stations.at(s, m.start[0], m.start[1], m.start[2]); b.push(new UseOn(b, "", w[0], w[1], w[2], "", 1), "emptying it"); return R.RUN;
                        }
                        if (!pressed && m.start != null) { pressed = true; int[] w = b.stations.at(s, m.start[0], m.start[1], m.start[2]); b.push(new UseOn(b, "", w[0], w[1], w[2], "", 1), "starting it"); return R.RUN; }
                        in.clear();
                    }
                    if (!loads.isEmpty()) {
                        Stations.Port to = loads.keySet().iterator().next();
                        Map<String, Integer> put = loads.remove(to);
                        for (var e : put.entrySet()) if (b.bag.count(e.getKey()) < e.getValue()) { err = "I do not have " + e.getValue() + " " + e.getKey() + " in my bag"; return R.RUN; }
                        b.push(new Feed(b, pos(to), put, emptiedPorts.add(to) ? left : null), "into " + s.id);
                        return R.RUN;
                    }
                    if (!in.isEmpty()) {
                        Stations.Port to = null;
                        Map<String, Integer> put = new LinkedHashMap<>();
                        for (var it = in.entrySet().iterator(); it.hasNext(); ) {
                            var e = it.next();
                            Stations.Port p = places.containsKey(e.getKey()) ? places.get(e.getKey()) : portFor(e.getKey());
                            if (to != null && to != p) continue;
                            to = p;
                            if (b.bag.count(e.getKey()) < e.getValue()) { err = "I do not have " + e.getValue() + " " + e.getKey() + " in my bag"; return R.RUN; }
                            put.put(e.getKey(), e.getValue());
                            it.remove();
                        }
                        b.push(new Feed(b, pos(to), put, emptiedPorts.add(to) ? left : null), "into " + s.id);
                        return R.RUN;
                    }
                    phase = 3; since = b.tick;
                    next = b.tick + (long) Math.min(600, Math.max(60, span() * 20 * 0.7));
                }
                case 3 -> {
                    if (m.wall) return wallOut(out);
                    // away for a meal or a fight in the meantime: the clock stood still, and there is a look into the chest first
                    if (workedAt > 0 && b.tick - workedAt > 200) { since += b.tick - workedAt; next = b.tick; }
                    workedAt = b.tick;
                    if (enough()) { s.stalls = 0; s.clean = total == 0 && any.isEmpty() && (half.isEmpty() || entry != null); b.event("station_done", s.id + " made " + text(got)); return done(s.id + " made " + text(got)); }
                    if (hot && (b.tick >= lit || m.heat.equals("superheated") && b.tick - fed > 60 && cooled())) for (Stations.Port f : m.fuel) if (clicked(f) && b.bag.count(f.item) > 0) {
                        fed = b.tick;
                        lit = b.tick + (long) (f.seconds * 20 * 0.8);
                        long p = pos(f);
                        b.push(new UseOn(b, f.item, P.x(p), P.y(p), P.z(p), "", 1), "keeping it lit");
                        return R.RUN;
                    }
                    // a sequence goes round several times: unfinished parts go back in
                    if (!half.isEmpty()) for (String k : new ArrayList<>(got.keySet())) if (k.equals(half)) {
                        int c = Math.min(got.remove(k), b.bag.count(k));
                        if (c <= 0) continue;
                        since = b.tick; next = b.tick + (long) (m.seconds * 20 * 0.7);
                        b.push(new Tasks.Deposit(b, k, c, pos(entry != null ? entry : m.input.get(0))), "next round in " + s.id);
                        return R.RUN;
                    }
                    int now = 0;
                    for (int v : got.values()) now += v;
                    if (now != seen) { seen = now; since = Math.max(since, b.tick - (long) (span() * 10)); }
                    // chance: something came out, only less than hoped
                    if (now > 0 && b.tick - since > span() * 20 * 1.6 + 300) { s.stalls = 0; b.event("station_done", s.id + " made " + text(got)); return done(s.id + " made " + text(got)); }
                    if (b.tick - since > span() * 20 * 3 + 600) { b.log(s.id + " as I see it: " + look(b, s, m)); err = "nothing more came out after three times the usual time, got " + (got.isEmpty() ? "nothing" : text(got)) + " of " + text(expect); return R.RUN; }
                    // the wheel and the belt tell how it goes, there is no need to open the chest for that
                    int turn = b.tick % 5 == 0 ? turning(b, s) : -2, busy = b.tick % 5 == 0 ? working(b, s) : -2;
                    if (turn == 0) { if (still == 0) still = b.tick; } else if (turn != -2) still = 0;
                    if (busy == 1) { busyAt = b.tick; next = Math.max(next, b.tick + 60); }
                    if (still > 0 && b.tick - still > 60) {
                        if (mended) { err = "it stands still"; return R.RUN; }
                        mended = true; still = 0;
                        long lost = b.tick - since;
                        b.log(s.id + " has stopped turning, having a look");
                        since += lost; next += lost;
                        b.push(new Repair(b, s), "it does not turn");
                        return R.RUN;
                    }
                    if (busyAt > 0 && next - b.tick > 60 && b.tick - busyAt > 100 && b.tick - since > m.seconds * 20) next = b.tick; // it has gone quiet: done before I thought
                    if (b.tick < next) { watch(b, s, out); return R.RUN; }
                    next = b.tick + (busyAt > 0 || turn >= 0 || still == 0 && turning(b, s) == 1 ? Math.max(200, (long) (span() * 10)) : 200);
                    for (Stations.Port o : m.output) b.push(new Visit(b, "collecting from " + s.id, pos(o), 600, (v, q) -> take(v, got)), "collecting");
                    return R.RUN;
                }
                case 4 -> { // see what is stuck and leave the machine clean for the next go
                    List<Stations.Port> ps = m.gridded() ? List.of() : m.input;
                    if (port < ps.size()) { long p = pos(ps.get(port++)); b.push(new Visit(b, "looking what is stuck in " + s.id, p, 600, (v, q) -> take(v, left)), "looking what is stuck"); return R.RUN; }
                    if (!emptied) {
                        emptied = true;
                        int[] q = b.stations.box(s);
                        // what lies in the crafters comes back with an empty hand
                        if (!cells.isEmpty() && !pressed) for (int k = 0; k < cellAt && k < cells.size(); k++) if (!cells.get(k).isEmpty()) for (Stations.Port p : m.input) if (p.row == k / width && p.col == k % width) b.push(new UseOn(b, "", P.x(pos(p)), P.y(pos(p)), P.z(pos(p)), (m.face.isEmpty() ? Stations.turn("north", s.turns) : m.face), 1), "taking it out again");
                        for (int x = q[0]; x <= q[3]; x++) for (int y = q[1]; y <= q[4]; y++) for (int z = q[2]; z <= q[5]; z++) if (b.mem.info(x, y, z).id.equals("create:basin")) { b.push(new UseOn(b, "", x, y, z, "", 1), "emptying the basin"); return R.RUN; }
                    }
                    String why = err + (left.isEmpty() ? ", the input was empty" : ", still in the input: " + text(left));
                    if (s.tested && ++s.stalls >= 2) { s.trouble = why; s.since = b.tick; b.event("station_trouble", s.id + ": " + why); b.save(); }
                    return fail(s.id + ": " + why);
                }
            }
            return R.RUN;
        }
        private long fed;
        /** A burner in view that no longer burns blue. */
        private boolean cooled() { for (Stations.Port f : m.fuel) { long p = pos(f); Cells.Info i = b.mem.info(P.x(p), P.y(p), P.z(p)); if (b.seenNow(p) && !i.prop("blaze").isEmpty() && !i.prop("blaze").equals("seething")) return true; } return false; }
        private R feed(MenuView v, String id, int keep) {
            if (b.tick < step) return R.RUN;
            step = b.tick + 5;
            int n = 0;
            for (int i = 0; i < v.own; i++) if (v.slots.get(i).id.equals(id)) n += v.slots.get(i).count;
            if (n < keep) for (int k = 0; k < 36; k++) if (b.me.bag().get(k).id.equals(id) && !b.me.bag().get(k).empty()) { if (tried++ > 3) return R.DONE; b.me.click(v.mine[k], 0, Avatar.Click.QUICK); return R.RUN; }
            return R.DONE;
        }
        private int tried;
        private R take(MenuView v, Map<String, Integer> into) {
            if (b.tick < step) return R.RUN;
            step = b.tick + 3 + b.rnd.nextInt(3);
            for (int i = 0; i < v.own; i++) {
                ItemView k = v.slots.get(i);
                if (k.empty() || b.bag.free() == 0) continue;
                into.merge(k.id, k.count, Integer::sum);
                b.me.click(i, 0, Avatar.Click.QUICK);
                return R.RUN;
            }
            return R.DONE;
        }
    }

    /** Take a block of a machine out and put it back: whatever was in it is gone. */
    static final class Renew extends Task {
        private final String item;
        private final int x, y, z;
        private int phase;
        private boolean ok = true;
        private String why = "";
        Renew(Brain b, String item, int x, int y, int z) { super(b, "renew"); this.item = item; this.x = x; this.y = y; this.z = z; note = item + " at " + x + " " + y + " " + z; at(P.pack(x, y, z)); }
        public void childDone(Task c, boolean good) { ok = good; if (!good) why = c.note; }
        public R tick(Out out) {
            switch (phase++) {
                case 0 -> { if (b.bag.count(item) == 0) b.push(new Get(b, Map.of(item, 1), true), "a spare one, before I take it apart"); return R.RUN; }
                case 1 -> { if (b.bag.count(item) == 0) return fail("I have no spare " + item + ": " + why); ok = true; if (b.mem.known(x, y, z) && b.mem.info(x, y, z).id.equals(item)) b.push(new Tasks.Mine(b, x, y, z), "emptying it"); return R.RUN; }
                case 2 -> { if (!ok) return fail("cannot take the " + item + " out: " + why); b.push(new Tasks.Place(b, item, x, y, z, false), "back in its place"); return R.RUN; }
                case 3 -> { if (!ok) return fail("the " + item + " is not back: " + why); b.push(new Tasks.Collect(b, i -> true, 5, 4).at_(P.pack(x, y, z)), "what was in it"); return R.RUN; }
                default -> { return done("renewed " + note); }
            }
        }
    }
    /** A sequenced recipe on ordinary machines: the half made part is carried from one to the next. */
    public static final class Chain extends Task {
        private final Resolver.Act a;
        private final Resolver.Way y;
        private final int k, had;
        private int at;
        private String err = "", now;
        public Chain(Brain b, Resolver.Act a, int k) { super(b, "sequence"); this.a = a; y = a.way; this.k = k; had = b.bag.count(y.out); now = a.pick.get(0); }
        public void childDone(Task c, boolean good) { if (!good) err = c.note; }
        public R tick(Out out) {
            int all = y.loops * y.steps.size(), made = b.bag.count(y.out) - had;
            note = y.out + ", step " + Math.min(at + 1, all) + " of " + all;
            if (!err.isEmpty()) return made > 0 ? done("made " + made + " " + y.out) : fail(note + ": " + err);
            if (at > 0) now = y.word;
            int n = Math.min(k, b.bag.count(now));
            if (at >= all || at > 0 && n == 0) return made > 0 ? done("made " + made + " " + y.out) : at >= all ? fail("the sequence for " + y.out + " ended without one, that is chance") : fail("the half made part is gone at step " + at);
            int[] s = y.steps.get(at % y.steps.size());
            String st = y.chain.get(at % y.steps.size()), liquid = st.startsWith("SPOUT") ? st.substring(6) : "";
            Stations.Built m = b.stations.find(st.split(" ")[0], "", liquid.isEmpty() ? Set.of() : Set.of("fluid:minecraft:" + liquid));
            if (m == null) return fail("the " + st + " station is gone");
            Map<String, Integer> in = new LinkedHashMap<>();
            in.put(now, n);
            UseStation u;
            if (s[1] > 0) {
                String held = a.pick.get(s[1]);
                if (b.bag.count(held) < n) return fail("I ran out of " + held);
                in.put(held, n);
                u = new UseStation(b, m, in, Map.of(), n, false);
                u.places.put(held, b.stations.modules.get(m.id).held(1));
            } else u = new UseStation(b, m, in, Map.of(), n, false);
            if (!liquid.isEmpty()) { u.fluid = liquid; u.pour = s[2] / 1000.0 * n; }
            at++;
            // the last step may give several different things
            u.total = n;
            if (b.stations.modules.get(m.id).filter != null) u.filter = ""; // a half made part passes only without a filter
            b.push(u, "step " + at + " for " + y.out);
            return R.RUN;
        }
    }

    /** Set a stone generator to one kind and carry off what it makes. */
    public static final class Generate extends Task {
        public boolean patient() { return true; }
        private final Stations.Built s;
        private final String item;
        private final int n, had;
        private int phase, tries;
        private long next, step;
        private String err = "";
        public Generate(Brain b, Stations.Built s, String item, int n) { super(b, "generate"); this.s = s; this.item = item; this.n = n; had = b.bag.count(item); note = n + " " + item + " from the generator"; }
        public void childDone(Task c, boolean good) { if (!good) err = c.note; }
        public R tick(Out out) {
            if (s == null) return fail("the generator is gone");
            Stations.Module m = b.stations.modules.get(s.id);
            int got = b.bag.count(item) - had;
            if (phase == 0 && m.slow) phase = 1;
            if (phase == 0) {
                if (b.bag.count(item) == 0) { if (++tries > 2 || !bring(b, Map.of(item, 1), "to set the generator")) return fail("I need one " + item + " to set the generator with"); return R.RUN; }
                phase = 1;
                int[] w = b.stations.at(s, m.select[0], m.select[1], m.select[2]);
                b.push(new UseOn(b, item, w[0], w[1], w[2], "", 1), "setting the generator");
                return R.RUN;
            }
            if (!err.isEmpty()) return fail(s.id + ": " + err);
            if (got >= n || got > 0 && b.bag.free() < 2) return done("took " + got + " " + item);
            if (b.tick < next) { b.rest(out); return R.RUN; }
            if (++tries > (m.slow ? 6 : 14) + n / 64) { if (got > 0) return done("took " + got + " " + item); s.trouble = "it makes nothing"; b.save(); return fail(s.id + " makes no " + item); }
            next = b.tick + (m.slow ? 1200 : 160);
            for (Stations.Port o : m.output) {
                int[] w = b.stations.at(s, o.x, o.y, o.z);
                b.push(new Visit(b, "collecting from " + s.id, P.pack(w[0], w[1], w[2]), 900, (v, q) -> {
                    if (b.tick < step) return R.RUN;
                    step = b.tick + 3 + b.rnd.nextInt(3);
                    // the wanted kind first, but leftovers of another kind have to go or they block the chest
                    for (int pass = 0; pass < 2; pass++) for (int i = 0; i < v.own; i++) {
                        ItemView k = v.slots.get(i);
                        if (k.empty() || b.bag.free() < 2 || (pass == 0) != k.id.equals(item) || pass == 0 && b.bag.count(item) - had >= n) continue;
                        b.me.click(i, 0, Avatar.Click.QUICK);
                        return R.RUN;
                    }
                    return R.DONE;
                }), "collecting");
            }
            return R.RUN;
        }
    }

    /** Empty the chest of a farm and put it all away. */
    public static final class Reap extends Task {
        private final Stations.Built s;
        private final Map<String, Integer> got = new TreeMap<>();
        private int phase;
        private long step;
        public Reap(Brain b, Stations.Built s) { super(b, "reap"); this.s = s; note = s.id; }
        public R tick(Out out) {
            Stations.Module m = b.stations.modules.get(s.id);
            if (m == null) return fail("that farm is gone");
            if (phase == 0 && b.bag.free() < 12) { phase = 1; b.push(new Stow(b), "room for the harvest"); return R.RUN; }
            if (phase <= 1) {
                phase = 2; s.reaped = b.tick;
                for (Stations.Port o : m.output) { int[] w = b.stations.at(s, o.x, o.y, o.z); b.push(new Visit(b, "harvest from " + s.id, P.pack(w[0], w[1], w[2]), 700, (v, q) -> {
                    if (b.tick < step) return R.RUN;
                    step = b.tick + 3 + b.rnd.nextInt(3);
                    for (int i = 0; i < v.own; i++) { ItemView k = v.slots.get(i); if (k.empty() || b.bag.free() < 3) continue; got.merge(k.id, k.count, Integer::sum); b.me.click(i, 0, Avatar.Click.QUICK); return R.RUN; }
                    return R.DONE;
                }), "harvest"); }
                return R.RUN;
            }
            if (phase == 2) { phase = 3; if (!got.isEmpty()) b.event("harvest", s.id + " gave " + text(got));
                Set<String> rid = new HashSet<>(); for (String w : m.waste) if (got.containsKey(w) && b.chests.total(w, b.me.dimension()) >= 128 && !b.wanted(w)) rid.add(w);
                if (!rid.isEmpty()) { b.push(new Tasks.Toss(b).only(rid).within(120), "more than anybody needs"); return R.RUN; } }
            if (phase == 3) { phase = 4; if (b.bag.free() < 14) { b.push(new Stow(b), "the harvest"); return R.RUN; } }
            return done(s.id + (got.isEmpty() ? " had nothing yet" : " gave " + text(got)));
        }
    }
    /** Build a module, set it going, and prove that it works before relying on it. */
    public static final class MakeModule extends Task {
        private final Stations.Module m;
        private final Integer fx, fy, fz;
        private final int turns;
        private Stations.Built s;
        private int phase, tries, frosts;
        private boolean ok = true, moved;
        private String childNote = "";
        /** Before a second one is built: does what stands here already do the work? */
        private boolean looked;
        private int there; private volatile Schem plan; private volatile boolean noPlan;
        public MakeModule(Brain b, Stations.Module m, Integer x, Integer y, Integer z, int turns) { super(b, "build_module"); this.m = m; fx = x; fy = y; fz = z; this.turns = turns; note = m.id; }
        private int swept; private boolean sweeping;
        private Pour wetLook;
        public void childDone(Task c, boolean good) { if (c instanceof Own.Take || c == wetLook) return; if (sweeping) { sweeping = false; return; } ok = good; childNote = c.note; if (c.name.equals("flatten")) flatOk = good; }
        private int dug;
        private int[] made; private boolean flatOk;
        private final Set<Long> notHere = new HashSet<>();
        private boolean checked;
        private int again;
        private Map<String, Integer> tin = Map.of(), tout = Map.of();
        /** The test things are not at hand: anything we do have that this kind of machine turns into something else proves it as well. */
        private void instead(Stations.Module m) {
            if (b.recipes == null || b.recipes.pack == null) return;
            Map<String, Integer> own = b.owned(true);
            int most = 0;
            for (Resolver.Way y : b.recipes.pack.ways) {
                if (y.kind != Resolver.Kind.STATION || !m.station.contains(y.station) || !y.fluids.isEmpty() || !m.heats(y.heat) || y.in.size() != 1 || y.makes < 1) continue;
                int n = (int) Math.ceil(y.in.get(0).n()) * 2;
                for (String i : y.in.get(0).any()) {
                    int have = own.getOrDefault(i, 0);
                    if (n > 32 || have < n * 2 || have <= most || i.equals(y.out)) continue;
                    most = have; tin = Map.of(i, n); tout = Map.of(y.out, Math.max(1, (int) Math.floor(2 * y.makes)));
                }
            }
            if (tin != m.testIn) b.log("module: testing " + m.id + " with " + tin + " for " + tout + " instead");
        }
        public R tick(Out out) {
            if (phase >= 3 && s != null && !b.stations.built.contains(s)) {
                if (++again > 2) return fail(m.id + " keeps disappearing");
                b.event("module_gone", m.id + " is not there any more, building it again");
                phase = 0; tries = 0; ok = true; s = null; b.save();
            }
            if (phase == 0) {
                for (Stations.Built q : List.copyOf(b.stations.built)) if (q.id.equals(m.id) && q.dim.equals(b.me.dimension())) { int[] w = b.stations.at(q, m.output.get(0).x, m.output.get(0).y, m.output.get(0).z); if (b.mem.known(w[0], w[1], w[2]) && b.mem.info(w[0], w[1], w[2]).is(Cells.AIR | Cells.REPLACEABLE)) b.stations.lost(q.dim, w[0], w[1], w[2]); }
                for (Stations.Built q : b.stations.built) if (q.id.equals(m.id) && q.dim.equals(b.me.dimension())) { if (q.tested && q.trouble.isEmpty()) return done(m.id + " already stands"); s = q; q.trouble = ""; phase = 3; return R.RUN; }
                // the place is given and it stands there already (the big cannon printed it, or somebody laid it): it is mine from now on, nothing to build
                if (fx != null && there >= 0 && b.cannon != null) {
                    if (there == 0) { there = 1; b.pool.execute(() -> { try { plan = Schem.read(b.cannon.read(m.schematic)); } catch (Exception e) { noPlan = true; } }); return R.RUN; }
                    if (plan == null && !noPlan) return R.RUN;
                    Schem.Seen v = noPlan ? null : plan.compare(b.mem, fx, fy, fz, turns, (x, y, z) -> true);
                    int solid = noPlan ? 1 : plan.solid();
                    if (v != null && v.wrong() * 10 <= v.right() && v.unseen() * 5 > solid * 2 && there <= 4) {
                        int k = there++; int[] c = plan.box(fx, fy, fz, turns);
                        b.push(new Tasks.Goto(b, k == 2 || k == 3 ? c[3] + 2 : c[0] - 2, null, k >= 3 ? c[5] + 2 : c[2] - 2, 3), "to see what stands there");
                        return R.RUN;
                    }
                    there = -1;
                    if (v != null && v.wrong() * 10 <= v.right() && v.unseen() * 5 <= solid * 3 && v.right() > 0) {
                        s = new Stations.Built(); s.id = m.id; s.dim = b.me.dimension(); s.turns = turns; s.x = fx; s.y = fy; s.z = fz;
                        b.log("module: " + m.id + " stands there already, " + v.text()); ok = true; phase = 1;
                        return R.RUN;
                    }
                }
                // the place is given: that very machine is meant, not whatever else would do
                String like = fx != null ? null : Own.like(m);
                if (like != null) {
                    for (Stations.Built q : b.stations.built) if (q.id.equals(like) && q.tested && q.trouble.isEmpty() && q.dim.equals(b.me.dimension())) return done("no need for " + m.id + ", one stands here already");
                    if (!looked && !m.testIn.isEmpty() && !m.testOut.isEmpty()) { looked = true; if (Own.find(b, like, Set.of()) != Long.MIN_VALUE) { b.push(new Own.Take(b, like, m.testIn, m.testOut, testRuns()), "there is one here already"); return R.RUN; } }
                }
                if (b.cannon == null) return fail("Create is not installed");
                // half built from an earlier try: go on with that one
                if (b.job != null && b.job.started && b.job.stage != Build.Stage.DONE && b.job.file.equalsIgnoreCase(m.schematic) && b.job.dim.equals(b.me.dimension())) {
                    s = new Stations.Built();
                    s.id = m.id; s.dim = b.job.dim; s.turns = b.job.turns; s.x = b.job.x; s.y = b.job.y; s.z = b.job.z;
                    Orders.Order o = new Orders.Order();
                    o.task = "build"; o.args.put("what", "resume");
                    phase = 1;
                    b.push(Build.make(b, o), "finishing " + m.id);
                    return R.RUN;
                }
                s = new Stations.Built();
                s.id = m.id; s.dim = b.me.dimension(); s.turns = turns;
                if (fx != null) { s.x = fx; s.y = fy; s.z = fz; }
                else {
                    int[] near = b.home != null && b.home.dim().equals(s.dim) ? new int[] {P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())} : Nav.feet(b.me, b.mem);
                    // no home: all of them round the first one, wherever I happen to stand
                    if (b.home == null || !b.home.dim().equals(s.dim)) for (Stations.Built q : b.stations.built) if (q.dim.equals(s.dim) && b.stations.modules.containsKey(q.id)) { int[] w = b.stations.box(q); near = new int[] {(w[0] + w[3]) / 2, q.y, (w[2] + w[5]) / 2}; break; }
                    int[] p = made != null && (flatOk /* levelled by my own hands: that will do */ || Site.fits(b.mem, made, m.sx, m.sy, m.sz)) ? made : Site.find(b.mem, m.sx, m.sy, m.sz, near, b.stations);
                    if (p == null) {
                        if (tries == 1 && !moved && b.stations.built.stream().noneMatch(q -> q.dim.equals(b.me.dimension()) && b.stations.modules.containsKey(q.id))) {
                            // not one machine stands yet: better to move the base than to look at the same slope again
                            moved = true;
                            b.event("note", "no level ground at home, moving the base");
                            b.grant(26000); b.push(new Tasks.Settle(b, 450).within(1200), "a base with room for machines");
                            return R.RUN;
                        }
                        // I have looked round and there is none: make one, where it is the least work
                        if (tries >= 2 && dug < 3) {
                            int[] q = Site.leastWork(b, m.sx, m.sy, m.sz, near, Math.max(420, m.sx * m.sz * 6), notHere);
                            if (q != null) {
                                dug++; made = q; flatOk = false;
                                notHere.add(P.pack(q[0], q[1], q[2]));
                                b.event("note", "no level place for " + m.id + ", making one at " + q[0] + " " + q[1] + " " + q[2] + ", about " + q[3] + " blocks of work");
                                b.grant(24000);
                                b.push(new Flatten(b, new int[] {q[0] - 1, q[2] - 1, q[0] + m.sx, q[2] + m.sz, q[1]}).wide(Math.min(Math.max(m.sy, 2), 6)).within(900), "level ground for " + m.id);
                                return R.RUN;
                            }
                        }
                        if (++tries > 4) return fail("I see no flat clear space for " + m.id + " (" + m.sx + " by " + m.sz + ") near home");
                        b.push(new Tasks.Survey(b, null, 6), "looking for a building spot");
                        double a = tries * Math.PI / 2;
                        b.push(new Tasks.Goto(b, near[0] + (int) (Math.cos(a) * 22), null, near[2] + (int) (Math.sin(a) * 22), 3), "looking for a building spot");
                        return R.RUN;
                    }
                    s.x = p[0]; s.y = p[1]; s.z = p[2];
                }
                Orders.Order o = new Orders.Order();
                o.task = "build"; o.args.put("what", m.schematic.toLowerCase(Locale.ROOT)); o.args.put("x", s.x); o.args.put("y", s.y); o.args.put("z", s.z); o.args.put("rotation", turns * 90);
                String no = Build.say(b, o);
                if (no != null) return fail(no);
                phase = 1;
                b.push(Build.make(b, o), "building " + m.id);
                return R.RUN;
            }
            if (phase == 1) {
                if (!ok) { if (++tries > 2 || b.job == null) return fail("building " + m.id + ": " + childNote); ok = true; Orders.Order o = new Orders.Order(); o.task = "build"; o.args.put("what", "resume"); b.push(Build.make(b, o), "building " + m.id); return R.RUN; }
                int[] w = b.stations.at(s, m.output.get(0).x, m.output.get(0).y, m.output.get(0).z);
                if (b.mem.known(w[0], w[1], w[2]) && b.mem.info(w[0], w[1], w[2]).is(Cells.AIR | Cells.REPLACEABLE)) { ok = false; childNote = "there is nothing at " + w[0] + " " + w[1] + " " + w[2] + " (" + childNote + ")"; if (b.job == null || tries > 2) return fail("building " + m.id + ": " + childNote); return R.RUN; }
                b.stations.built.add(s);
                b.save();
                b.event("module_built", m.id + " at " + s.x + " " + s.y + " " + s.z);
                phase = 3; tries = 0;
                return R.RUN;
            }
            if (phase == 3) {
                if (!ok && checked) return bad(childNote);
                if (!ok) { ok = true; if (s.after > 0) s.after--; if (++tries > 3) return bad("starting it: " + childNote); }
                if (s.after < m.after.size()) {
                    if (swept < 24) { List<int[]> l = Repair.litter(b, s); if (!l.isEmpty()) { if (swept++ == 0) b.log("clearing " + l.size() + " stones out of " + m.id); int[] c = l.get(0); sweeping = true; b.push(new Tasks.Mine(b, c[0], c[1], c[2]).within(70), "that does not belong in the machine"); return R.RUN; } }
                    Stations.Step t = m.after.get(s.after);
                    if (t.cell && t.use.equals("minecraft:water_bucket") && b.bag.count(t.use) == 0) {
                        int[] c = b.stations.at(s, t.x, t.y, t.z); boolean known = b.mem.known(c[0], c[1], c[2]);
                        if (known && b.mem.info(c[0], c[1], c[2]).is(Cells.WATER)) { b.log("the water is in " + m.id + " already"); s.after++; b.save(); return R.RUN; }
                        if (!known && wetLook == null) { wetLook = new Pour(b, t.use, c[0], c[1], c[2]).look(); b.push(wetLook.within(60), "whether there is water in " + m.id); return R.RUN; }
                    }
                    if (!t.use.isEmpty() && b.bag.count(t.use) == 0) { if (++tries > 4) return bad("no " + t.use + ": " + childNote); b.push(new Get(b, Map.of(t.use, 1), true), "to start " + m.id); return R.RUN; }
                    int[] w = b.stations.at(s, t.x, t.y, t.z);
                    if (t.cell && t.use.contains("water") && frosts++ < 4) { Task warm = Frost.care(b, w[0], w[1], w[2]); if (warm != null) { b.push(warm, "against the frost in " + m.id); return R.RUN; } }
                    s.after++;
                    b.save();
                    b.push(t.cell ? new Pour(b, t.use, w[0], w[1], w[2]) : new UseOn(b, t.use, w[0], w[1], w[2], Stations.turn(t.face, s.turns), t.times), "starting " + m.id);
                    return R.RUN;
                }
                if (!checked) { checked = true; ok = true; b.push(new Repair(b, s), "before the test"); return R.RUN; }
                phase = 4; tries = 0; ok = true;
                if (m.slow) { s.tested = true; s.trouble = ""; s.reaped = b.tick; b.save(); b.event("module_ready", m.id + " runs, the first things take a while"); return done(m.id + " runs"); }
                if (!m.makes.isEmpty()) { phase = 6; b.push(new Get(b, Map.of(m.makes.get(0), 1), true), "to test " + m.id); return R.RUN; }
                if (!m.testGrid.isEmpty()) {
                    // proving it means making the real thing: trust it for that one job
                    s.tested = true; phase = 5;
                    for (var e : m.testOut.entrySet()) b.push(new Get(b, Map.of(e.getKey(), b.owned(true).getOrDefault(e.getKey(), 0) + 1), true), "to test " + m.id);
                    return R.RUN;
                }
                if (m.testIn.isEmpty()) { s.tested = true; b.save(); return done(m.id + " stands (no test given)"); }
                tin = m.testIn; tout = m.testOut;
                if (m.testHeld.isEmpty() && m.testFluid.isEmpty() && !Site.minus(m.testIn, b.owned(true)).isEmpty()) instead(m);
                // only for a test nobody goes hunting for a certain animal: it runs, and the first meat I bring shows whether it cooks
                if (tin == m.testIn && m.testIn.keySet().stream().anyMatch(q -> q.matches("minecraft:(beef|porkchop|mutton|chicken|rabbit|cod|salmon)")) && !Site.minus(m.testIn, b.owned(true)).isEmpty()) { s.tested = true; b.save(); b.event("module_stands", m.id + " stands and runs, nothing here to cook for a test yet"); return done(m.id + " stands, to be tried with the next meat"); }
                Map<String, Integer> need = new TreeMap<>(tin);
                m.testHeld.forEach((k, v) -> need.merge(k, v, Integer::sum));
                b.push(new Get(b, need, true), "to test " + m.id);
                return R.RUN;
            }
            if (phase == 4) { if (!ok) return bad("cannot get the test items: " + childNote); phase = 5; Map<String, Integer> all = new LinkedHashMap<>(tin); all.putAll(m.testHeld);
                if (m.lever != null && b.recipes != null && b.recipes.pack != null) for (Resolver.Way y : b.recipes.pack.ways) if (y.line > 0 && m.testOut.containsKey(y.out)) {
                    List<String> pick = new ArrayList<>(m.testIn.keySet()), held = new ArrayList<>(m.testHeld.keySet());
                    for (int i = 1; i < y.in.size(); i++) { String g = held.isEmpty() ? "" : held.get(Math.min(i, held.size()) - 1); for (String h : held) if (y.in.get(i).any().contains(h) && !pick.contains(h)) { g = h; break; } pick.add(g); }
                    b.push(UseStation.line(b, s, y, pick, testRuns()), "testing " + m.id); return R.RUN;
                }
                UseStation u = new UseStation(b, s, all, tout, testRuns(), !m.heat.equals("none")); u.any = tin == m.testIn ? m.testAny : List.of();
                if (m.station.contains("SEQ")) for (String o : m.testOut.keySet()) if (b.recipes != null && b.recipes.pack != null) for (Resolver.Way y : b.recipes.pack.ways) if (y.out.equals(o) && !y.word.isEmpty() && y.station.equals("SEQ")) u.half = y.word;
                int k = 0;
                for (String h : m.testHeld.keySet()) if (m.held(++k) != null) u.places.put(h, m.held(k));
                for (var e : m.testFluid.entrySet()) { u.fluid = Names.path(e.getKey()); u.pour = e.getValue() / 1000.0; } b.push(u, "testing " + m.id); return R.RUN; }
            if (phase == 6) { if (!ok) return bad("nothing to set it with: " + childNote); phase = 7; b.push(new Generate(b, s, m.makes.get(0), 64), "testing " + m.id); return R.RUN; }
            if (!ok) { s.tested = false; return bad(childNote); }
            s.tested = true; s.trouble = "";
            b.save();
            b.event("module_ready", m.id + " passed its test");
            return done(m.id + " works");
        }
        private int testRuns() { int n = 1; for (int v : m.testIn.values()) n = Math.max(n, v); return n; }
        private R bad(String why) { s.trouble = why; s.since = b.tick; if (phase >= 4 && Stations.mine(why)) s.tested = true; b.save(); b.event("module_trouble", m.id + ": " + why); return fail(m.id + " stands but does not work yet: " + why); }
    }
}
