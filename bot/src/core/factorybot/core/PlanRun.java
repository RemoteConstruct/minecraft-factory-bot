package factorybot.core;

import java.nio.file.*;
import java.util.*;

/** Works through the plan: picks a step, does its parts, looks after itself in between, and asks when it is stuck. */
public final class PlanRun extends Task {
    public boolean patient() { return true; }
    private final Plan plan;
    private Plan.Step step;
    private int part = -1, group;
    private boolean came; private long safeAt;
    private boolean ok = true, single;
    private String childNote = "";
    /** Steps that wait: for an answer, or for another try later. */
    private final Map<String, Long> later = new HashMap<>();
    private final Map<String, String> reason = new LinkedHashMap<>();
    private final Set<String> asked = new HashSet<>();
    private long careAt, foodAt, idleSince, gemAt, spareBed;
    private final Map<String, Integer> gemTries = new HashMap<>();
    private boolean care;
    private String lastSay = "";
    private long thinking;
    private Orders.Order advice;

    public PlanRun(Brain b) { super(b, "plan"); plan = b.plan; b.stocking = true; }
    public void childDone(Task c, boolean good) {
        if (care) { care = false; if (!good) b.log("plan: looking after myself: " + c.note); return; }
        ok = good; came = true; childNote = c.note;
    }
    private void diary(String s) { b.diary(s); }
    private int total(String id) { int n = b.bag.count(i -> i.id.equals(id) && !i.worn()); for (Chests.Rec r : b.chests.all.values()) if (r.items.containsKey(id) && !b.chests.twice(r)) n += r.items.get(id); for (int s = 36; s < b.me.bag().size(); s++) if (b.me.bag().get(s).id.equals(id) && !b.me.bag().get(s).empty()) n += b.me.bag().get(s).count; return n; }
    private boolean have(Plan.Act a) {
        // one kind of good food is as good as another
        if (Work.meal(a.what)) { int n = 0; for (String f : FOOD) n += total(f); return n >= a.count; }
        int n = total(a.what);
        // what is made of something better does the same work
        int cut = a.what.lastIndexOf(':'), k = n >= a.count ? -1 : tier(a.what);
        if (k >= 0) { String kind = a.what.substring(a.what.lastIndexOf('_')); for (int t = k + 1; t < TIERS.size() && n < a.count; t++) { int q = total(a.what.substring(0, cut + 1) + TIERS.get(t) + kind); n += q > 0 && t > k + 1 ? a.count : q; } /* two steps better outlasts any number of the cheap ones */ }
        return n >= a.count;
    }
    private static final List<String> TIERS = List.of("wooden", "stone", "iron", "diamond", "netherite");
    static int tier(String id) { String p = Names.path(id); return id.startsWith("minecraft:") && p.matches("(wooden|stone|iron|diamond|netherite)_(pickaxe|axe|shovel|hoe|sword|helmet|chestplate|leggings|boots)") ? TIERS.indexOf(p.substring(0, p.indexOf('_'))) : -1; }
    private boolean moduleReady(String id) { for (Stations.Built q : b.stations.built) if (q.id.equalsIgnoreCase(id) && q.tested && q.trouble.isEmpty()) return true; return false; }

    public R tick(Out out) {
        if (plan.steps.isEmpty()) return fail("I have no plan: " + plan.problem);
        if (thinking > 0) { if (b.tick - thinking < 1000) { note = "waiting for advice"; b.rest(out); return R.RUN; } thinking = 0; }
        if (advice != null) {
            Orders.Order o = advice;
            advice = null;
            boolean known = !o.task.equals("module") || b.stations.modules.keySet().stream().anyMatch(k -> k.equalsIgnoreCase(o.s("what")));
            Task t = known ? Orders.build(b, o) : null;
            if (t != null) { care = true; b.push(t.within(900), "Claude's advice"); return R.RUN; }
        }
        if (stock < 2 && !b.threats.busy()) { if (stockTake()) return R.RUN; stock = 2; }
        if (stock > 1) b.stocking = false;
        if (step == null) {
            step = pick();
            if (step == null) return waitOrEnd(out);
            idleSince = 0; part = -1; ok = true; single = plan.fails.getOrDefault(step.id, 0) % 3 > 0;
            if (!step.id.equals(lastSay)) b.wishes.clear();
            else if (!b.wishes.isEmpty() && b.tick > lookAt && b.home != null && b.nearHome(P.floor(b.me.x()), P.floor(b.me.z()), 40)) { lookAt = b.tick + 6000; care = true; b.push(new Tasks.ScanChests(b, 24), "did somebody leave me something?"); return R.RUN; }
            if (!step.id.equals(lastSay)) { lastSay = step.id; b.event("plan_step", step.title + ". " + step.why); diary("Started: " + step.title); }
        }
        note = step.title;
        if (part >= 0) {
            // a part has come back
            if (!came) part = -1; // called off from elsewhere, neither done nor gone wrong: from the start again
            else if (ok) { for (int i = part; i < part + group; i++) plan.parts.add(step.id + "/" + i); part = -1; b.save(); }
            else return failed();
        }
        if (b.tick % 40 == 0) {
            List<Plan.Step> l = new ArrayList<>();
            l.add(step);
            for (Plan.Step s : plan.steps) if (l.size() < Worth.AHEAD.length && s != step && !plan.finished.contains(s.id) && !plan.skipped.contains(s.id) && s.ready()) l.add(s);
            b.worths.look(l);
        }
        if (b.tick >= careAt && care()) return R.RUN;
        for (int i = 0; i < step.acts.size(); i++) {
            if (plan.parts.contains(step.id + "/" + i)) continue;
            Plan.Act a = step.acts.get(i);
            if (b.home == null && step.acts.stream().anyMatch(q -> q.kind.equals("order") && q.what.equals("home")) && settle(out)) return R.RUN;
            if (a.kind.equals("get") && have(a)) { plan.parts.add(step.id + "/" + i); continue; }
            if (a.kind.equals("note")) { diary("Note: " + a.text); plan.parts.add(step.id + "/" + i); continue; }
            note = step.title + ": " + a;
            part = i; group = 1; ok = true; came = false; care = false; childNote = "";
            Task t;
            try { t = make(a, i); } catch (RuntimeException e) { t = null; childNote = "" + e.getMessage(); }
            if (t == null) { came = true; ok = childNote.isEmpty(); if (!ok) return failed(); return R.RUN; }
            b.push(t, "plan: " + step.title);
            return R.RUN;
        }
        end(step, true);
        return R.RUN;
    }
    private int stock;
    /** A chest somebody put there, on my own land or close by, that I have not looked into for a while. Loot of the world is another matter. */
    private boolean unread(long p) {
        int x = P.x(p), z = P.z(p); Cells.Info i = b.mem.info(x, P.y(p), z);
        if (i.is(Cells.TREASURE | Cells.SPAWNER) || i.id.contains("lootr") || b.stations.inside(b.me.dimension(), x, P.y(p), z)) return false;
        double d = P.dist(p, b.me.x(), b.me.y(), b.me.z());
        if (d > 48 && (b.claims == null || b.claims.peek(x >> 4, z >> 4) != Claims.Owner.OURS)) return false;
        Chests.Rec r = b.chests.get(b.me.dimension(), p);
        if (r == null) return true;
        try { return java.time.Duration.between(java.time.Instant.parse(r.when), java.time.Instant.now()).toMinutes() > 20; } catch (RuntimeException e) { return true; }
    }
    /** Before anything is gathered or made: what is there already? Then as much of it as I can carry comes along when I live somewhere else. */
    private boolean stockTake() {
        if (stock++ == 0) {
            Set<Long> l = new HashSet<>();
            for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells.info(e.getIntValue()).is(Cells.CONTAINER)) { long p = Chests.canonical(b.mem, e.getLongKey()); if (P.dist(p, b.me.x(), b.me.y(), b.me.z()) < 260 && !b.foreign(p) && unread(p)) l.add(p); }
            if (l.isEmpty()) { stock = 1; return stockTake(); }
            care = true; b.event("note", "first a look into the chests here: " + l.size());
            b.push(new Tasks.ScanChests(b, 260).only(p -> l.contains(p) || unread(p)).within(Math.min(900, 60 + l.size() * 15)), "what is there already");
            return true;
        }
        int[] to = b.cfg.homeSpot != null && b.me.dimension().equals("minecraft:overworld") && Places.about(b, b.cfg.homeSpot[0], b.cfg.homeSpot[1]) ? b.cfg.homeSpot : null;
        if (to == null || Math.hypot(to[0] - b.me.x(), to[1] - b.me.z()) < 60 || b.bag.free() < 8) return false;
        List<Plan.Step> next = new ArrayList<>();
        for (Plan.Step q : plan.steps) if (next.size() < Worth.AHEAD.length && plan.open(q) && q.ready()) next.add(q);
        b.worths.look(next);
        Map<String, Integer> m = Haul.along(b, 80, b.bag.free() - 6);
        if (m.isEmpty()) return false;
        care = true; b.log("along to the new home: " + Work.text(m));
        b.push(new Tasks.Fetch(b, m).within(300), "for the new home");
        return true;
    }
    private int looks;
    /** When each kind of tool may be made again: one that failed must not hold up the others. */
    private final Map<String, Long> toolsAt = new HashMap<>();
    /** Choose a place to live before anything is carried about: flat, dry, close to where it all began, with trees and rock in reach. True while still looking. */
    private int climbs;
    private double low() { return Math.max(56, plan.start[1] - 16); }
    private int trips, olds, backs; private long unbuildAt, claimAt;
    private boolean settle(Out out) {
        if (plan.start == null || !plan.startDim.equals(b.me.dimension())) return false;
        // people live on top of the land, not at the bottom of a hole
        if (b.me.hasSky() && (!b.me.openSky() || b.me.y() < low()) && climbs < 3) { climbs++; care = true; b.push(new Tasks.Surface(b), "home belongs up in the open"); return true; }
        int[] spot = b.cfg.homeSpot != null && plan.startDim.equals("minecraft:overworld") && Places.about(b, b.cfg.homeSpot[0], b.cfg.homeSpot[1]) ? b.cfg.homeSpot : null;
        int[] old = plan.startDim.equals("minecraft:overworld") && b.cfg.oldBase != null && Places.about(b, b.cfg.oldBase[0], b.cfg.oldBase[1]) ? b.cfg.oldBase : null;
        if (old != null && !plan.parts.contains(Unbuild.SEEN) && olds < 4) {
            care = true; olds++;
            if (!Unbuild.inside(b, b.me.x(), b.me.z())) b.push(new Places.Trip(b, old[0], old[1], Math.max(4, old[2] * 0.6)), "a look at the old base first");
            else { plan.parts.add(Unbuild.SEEN); b.push(new Tasks.ScanChests(b, old[2]).within(600), "what is in the old chests"); }
            return true;
        }
        if (spot != null && Math.hypot(spot[0] - b.me.x(), spot[1] - b.me.z()) > 24 && trips < 3) { trips++; care = true; b.push(new Places.Trip(b, spot[0], spot[1], 8), "to where I am going to live"); return true; }
        int[] here = Nav.feet(b.me, b.mem);
        int[] best = null;
        double bs = 1e9;
        for (int[] c : spot != null ? new int[][] {here} : new int[][] {plan.start, here}) {
            int[] p = Site.find(b.mem, 9, 3, 9, c, b.stations);
            if (p == null && spot != null) p = Site.find(b.mem, 5, 3, 5, new int[] {spot[0], here[1], spot[1]}, b.stations);
            if (p == null || b.me.hasSky() && p[1] < low()) continue;
            p = new int[] {p[0] + 4, p[1], p[2] + 4};
            if (spot != null && Math.hypot(p[0] - spot[0], p[2] - spot[1]) > 40) continue; // that is not where he said
            double[] wood = {90}, rock = {90};
            int px = p[0], pz = p[2], py = p[1];
            for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(e.getIntValue()).is(Cells.LOG)) wood[0] = Math.min(wood[0], Math.hypot(P.x(e.getLongKey()) - px, P.z(e.getLongKey()) - pz));
            b.scanNear(i -> i.id.equals("minecraft:stone"), 96, (q, d) -> rock[0] = Math.min(rock[0], P.dist(q, px, py, pz)));
            double s = wood[0] + rock[0] + (spot != null ? Math.hypot(px - spot[0], pz - spot[1]) : Math.hypot(px - plan.start[0], pz - plan.start[2])) * 0.3;
            if (s < bs) { bs = s; best = p; }
        }
        if (best == null && spot != null && looks > 0) {
            // no level ground there: then right at the spot, he knows why
            if (Math.hypot(spot[0] - b.me.x(), spot[1] - b.me.z()) > 6 && backs++ < 2) { care = true; b.push(new Places.Trip(b, spot[0], spot[1], 4), "to where I am going to live"); return true; }
            b.setHome(); return false;
        }
        if (best == null) {
            if (++looks > (b.me.hasSky() && b.me.y() < low() ? 9 : 3)) { b.setHome(); return false; }
            care = true;
            b.push(looks == 1 ? new Tasks.Survey(b, null, 4) : new Tasks.Explore(b, 60, 1, null, null), "looking for a place to live");
            return true;
        }
        b.home = new Brain.Home(b.me.dimension(), P.pack(best[0], best[1], best[2]));
        b.save();
        b.event("home_set", "home is " + P.str(b.home.pos()));
        return false;
    }
    private void end(Plan.Step s, boolean done) {
        plan.finished.add(s.id);
        plan.fails.remove(s.id); reason.remove(s.id);
        b.event("plan_step_done", s.title);
        diary("Done: " + s.title);
        step = null; part = -1;
        b.save();
    }
    private R failed() {
        part = -1; ok = true;
        String id = step.id, why = childNote;
        int n = plan.fails.merge(id, 1, Integer::sum);
        reason.put(id, why);
        if (step.minutes > 0) {
            // what I have of it so far lies in a chest, and what I meet on the way I pick up
            b.event("note", step.title + " takes too long for what it is worth, on with the plan. " + why);
            later.put(id, b.tick + 30000L); step = null; b.save();
            // three goes are enough for something that is only nice to have
            if (n >= 3) skip(id);
            return R.RUN;
        }
        b.event("plan_trouble", step.title + ", try " + n + ": " + why);
        diary("Trouble with " + step.title + " (try " + n + "): " + why);
        String wish = b.wishList();
        if (!wish.isEmpty()) { why += ". What would help: any of these in a chest at home: " + wish; reason.put(id, why); if (n <= 3 || n % 3 == 0) diary("You can help: put any of these in a chest at home, I will look there before I try again: " + wish); b.event("plan_help", wish); }
        if (plan.aside(id)) diary("I go on with other steps and come back to " + step.title + " later.");
        b.save();
        if (n % 3 == 2 && b.oracle != null && b.oracle.problem() == null) {
            // twice the same trouble: a second opinion. It may name something to do first
            Plan.Step s = step;
            step = null; single = true;
            long since = b.tick;
            thinking = since;
            b.consult("The step \"" + s.title + "\" of the plan failed twice. " + (s.why.isEmpty() ? "" : "It matters because: " + s.why + ". ") + "What went wrong: " + why + ". Try it again now, or do other steps first?", List.of("retry", "later"), r -> {
                if (thinking != since) return;
                thinking = 0;
                if (!r.error.isEmpty()) return;
                if (r.choice.equals("later")) later.put(id, b.tick + 24000L);
                else if (r.order != null && !s.high) advice = r.order;
            });
            return R.RUN;
        }
        if (n % 3 != 0) {
            // another way: one thing at a time instead of all together, from another place
            single = true;
            Plan.Step s = step;
            step = null;
            if (!s.high && !why.contains("not built") && !why.contains("only found in")) { care = true; b.push(new Tasks.Explore(b, 90, 2, null, null), "a look round before trying again"); }
            else later.put(id, b.tick + 1200L);
            return R.RUN;
        }
        Plan.Step s = step;
        step = null;
        later.put(id, b.tick + 24000L); // other steps first, this one again in twenty minutes
        ask(s, "I am stuck at \"" + s.title + "\": " + why + (s.other.isEmpty() ? "" : ". Another way: " + s.other) + ". Later, retry now or skip it?", List.of("later", "retry", "skip"), "later", x -> {
            if (x.equals("retry")) later.remove(id);
            if (x.equals("skip")) skip(id);
        });
        return R.RUN;
    }
    void skip(String id) { plan.skipped.add(id); reason.remove(id); diary("Skipped: " + id); if (step != null && step.id.equals(id)) step = null; b.save(); }
    /** Leave the step at hand for now. */
    void next() { if (step != null) { later.put(step.id, b.tick + 24000L); step = null; part = -1; } }
    void now(String id) { later.clear(); asked.clear(); }
    Plan.Step current() { return step; }

    private void ask(Plan.Step s, String text, List<String> options, String def, java.util.function.Consumer<String> then) {
        diary("Asked: " + text);
        b.askPlayer(text, options, def, b.cfg.planAskSeconds, x -> { diary("Answer: " + x); then.accept(x); });
    }

    /** The first step that can be worked on. */
    private Plan.Step pick() {
        for (Plan.Step s : plan.steps) {
            if (!plan.open(s)) continue;
            if (!s.module.isEmpty() && moduleReady(s.module)) { plan.finished.add(s.id); continue; }
            if (!s.have.isEmpty() && s.have.entrySet().stream().allMatch(e -> total(e.getKey()) >= e.getValue())) { plan.finished.add(s.id); continue; }
            // things we already own need no permission and no trip
            if (!s.acts.isEmpty() && s.acts.stream().allMatch(a -> a.kind.equals("note") || a.kind.equals("get") && have(a)) && s.acts.stream().anyMatch(a -> a.kind.equals("get"))) { end(s, true); continue; }
            if (later.getOrDefault(s.id, 0L) > b.tick) continue;
            if (!s.ready()) {
                if (asked.add(s.id)) { later.put(s.id, b.tick + 72000L); ask(s, s.title + ": " + (s.ask.isEmpty() ? "this part is not proven yet. Leave it or skip it?" : s.ask), List.of("later", "skip"), "later", x -> { if (x.equals("skip")) skip(s.id); }); return pick(); }
                later.put(s.id, b.tick + 72000L);
                continue;
            }
            if (!s.ask.isEmpty() && !plan.allowed.contains(s.id)) {
                if (b.question != null) continue;
                later.put(s.id, b.tick + 36000L);
                String def = !s.high && b.cfg.planAsk.equals("go") ? "yes" : "later";
                ask(s, s.ask, List.of("yes", "later", "skip"), def, x -> {
                    if (x.equals("yes")) { plan.allowed.add(s.id); later.remove(s.id); b.save(); }
                    if (x.equals("skip")) skip(s.id);
                });
                continue;
            }
            return s;
        }
        return null;
    }
    private long stockAt;
    private R waitOrEnd(Out out) {
        boolean any = false;
        for (Plan.Step s : plan.steps) if (!plan.over(s.id)) any = true;
        if (!any) { plan.on = false; b.save(); diary("The whole plan is done."); return done("the whole plan is done"); }
        // nothing else to do in the meantime: no long pause before the next try
        if (idleSince == 0) for (Plan.Step s : plan.steps) if (plan.open(s) && s.ready() && (s.ask.isEmpty() || plan.allowed.contains(s.id)) && later.getOrDefault(s.id, 0L) > b.tick + 5000) later.put(s.id, b.tick + 5000);
        if (idleSince == 0) { idleSince = b.tick; b.event("plan_waiting", open()); diary("Waiting. " + open()); if (b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) > 6) { care = true; b.push(new Tasks.GoHome(b), "waiting at home"); return R.RUN; } }
        note = "waiting. " + open();
        if (b.tick >= careAt && care()) return R.RUN;
        // nothing else to do: fill up the stock
        if (b.tick > stockAt && b.room != null && b.room.walls > 0 && plan.folder != null && Files.isRegularFile(plan.folder.resolve("stock_plan.csv"))) { stockAt = b.tick + 4000; care = true; b.push(home(new Barrels.Restock(b, 12)).within(1800), "time to spare"); return R.RUN; }
        b.rest(out);
        return R.RUN;
    }
    /** What is holding things up, for people. */
    String open() {
        StringJoiner j = new StringJoiner("; ");
        for (Plan.Step s : plan.steps) if (plan.open(s)) j.add(s.title + (reason.containsKey(s.id) ? " (" + reason.get(s.id) + ")" : !s.ask.isEmpty() && !plan.allowed.contains(s.id) ? " (needs a yes)" : later.getOrDefault(s.id, 0L) > b.tick ? " (later)" : ""));
        return j.length() == 0 ? "nothing open" : "Open: " + j;
    }

    // ---------------------------------------------------------------- the parts

    private Task make(Plan.Act a, int i) {
        switch (a.kind) {
            case "get" -> {
                if (Work.meal(a.what)) return home(new Work.Food(b, a.count));
                Map<String, Integer> m = new TreeMap<>();
                int k = i;
                // shared shopping list, unless that has gone wrong before
                for (; k < step.acts.size(); k++) { Plan.Act q = step.acts.get(k); if (!q.kind.equals("get") || Work.meal(q.what)) break; if (!have(q)) m.merge(q.what, q.count, Math::max); if (single) { k++; break; } }
                group = k - i;
                String there = dimensionFor(m.keySet());
                // it lies with one of my bodies: that is a walk, and not another hour of making it again
                { Map<String, Integer> w = new TreeMap<>(m); int e = m.getOrDefault("create:blaze_burner", 0) - total("create:blaze_burner") - total("create:empty_blaze_burner"); if (e > 0) w.put("create:empty_blaze_burner", total("create:empty_blaze_burner") + e); Task t = fromBody(w); if (t != null) { group = 0; return t; } }
                // the empty burners come along from home: over there is no press to make them with
                int empty = m.getOrDefault("create:blaze_burner", 0) - total("create:blaze_burner") - b.bag.count("create:empty_blaze_burner");
                if (empty > 0 && there.equals("minecraft:the_nether")) {
                    group = 0;
                    if (!b.me.dimension().equals("minecraft:overworld")) return travel("minecraft:overworld");
                    return Work.obtain(b, "create:empty_blaze_burner", b.bag.count("create:empty_blaze_burner") + empty);
                }
                // what was hard to get does not come along on the next dangerous trip: home with it first
                if (there.equals("minecraft:the_nether")) for (int q = 0; q < step.acts.size(); q++) {
                    String id = step.acts.get(q).what; int n = step.acts.get(q).kind.equals("get") ? b.bag.count(id) : 0;
                    if (n < 1 || m.containsKey(id) || Work.meal(id) || !b.recipesOnly(id)) continue;
                    group = 0;
                    if (!b.me.dimension().equals("minecraft:overworld")) return travel("minecraft:overworld");
                    if (b.home != null && b.tick > safeAt) { safeAt = b.tick + 1200; return home(new Tasks.Deposit(b, id, n, null)); }
                }
                if (!there.equals(b.me.dimension())) { group = 0; return travel(there); }
                // what lies in another dimension's chests counts for the step, not for the shopping
                m.replaceAll((id, n) -> Math.max(1, n - (total(id) - b.owned(true).getOrDefault(id, 0))));
                { Work.Get g = new Work.Get(b, m, false); if (step.minutes > 0) g.within(step.minutes * 60); return g; }
            }
            case "order" -> { return order(a); }
            case "place_storage" -> { return home(new Work.Storage(b, a.count)); }
            case "build_module" -> {
                Stations.Module m = null;
                for (Stations.Module q : b.stations.modules.values()) if (q.id.equalsIgnoreCase(a.what)) m = q;
                if (m == null) { childNote = "I know no module " + a.what; return null; }
                if (a.room.isEmpty()) return home(new Work.MakeModule(b, m, null, null, null, 0));
                int[] r = room(a.room);
                if (r == null) return null;
                return home(new Work.MakeModule(b, m, r[0], r[1], r[2], 0));
            }
            case "build" -> {
                if (plan.castle == null) { childNote = "I do not know where the castle goes. Stand where its north west corner should be and type /bot plan castle"; return null; }
                Orders.Order o = new Orders.Order();
                o.task = "build"; o.args.put("what", a.what.toLowerCase(Locale.ROOT)); o.args.put("x", plan.castle[0]); o.args.put("y", plan.castle[1] + a.up); o.args.put("z", plan.castle[2]); o.args.put("rotation", 0);
                if (b.job != null) { o.args.clear(); o.args.put("what", "resume"); }
                String no = Build.say(b, o);
                if (no != null) { childNote = no; return null; }
                return Build.make(b, o);
            }
            case "sort_storage" -> { return home(b.room != null && b.room.walls > 0 ? new Barrels.MoveIn(b) : new Work.Sort(b)); }
            case "collect_all" -> { return new Collection1(b, list(a.what), a.count); }
            default -> { childNote = "I cannot do " + a.kind + " yet"; return null; }
        }
    }
    private Task home(Task t) {
        if (!b.me.dimension().equals("minecraft:overworld")) { group = 0; return travel("minecraft:overworld"); }
        return t;
    }
    private final Map<Long, Long> askedBody = new HashMap<>();
    private Task fromBody(Map<String, Integer> want) {
        if (!b.cfg.recoverAfterDeath) return null;
        for (var e : want.entrySet()) {
            int miss = e.getValue() - total(e.getKey());
            if (miss <= 0 || b.worths.value(e.getKey(), Math.min(miss, 64)) < 6 && !b.recipesOnly(e.getKey()) && !e.getKey().endsWith("blaze_burner") || b.onBodies(e.getKey()) <= 0) continue;
            for (Brain.Grave g : b.byWorth()) {
                if (g.moved || g.goes >= 3 || g.holds.getOrDefault(e.getKey(), 0) <= 0 || askedBody.getOrDefault(g.at, 0L) > b.tick || !b.match(g.at)) continue;
                boolean below = g.dim.equals("minecraft:the_nether");
                if (!g.dim.equals(b.me.dimension()) && !(below && b.portals.containsKey(g.dim))) continue;
                Long q = b.portals.get(g.dim);
                if (g.dim.equals(b.me.dimension()) ? P.dist(g.at, b.me.x(), b.me.y(), b.me.z()) > 300 : q == null || P.dist(g.at, P.x(q), P.y(q), P.z(q)) > 90) continue;
                askedBody.put(g.at, b.tick + 6000);
                b.event("note", "no need to make " + Names.path(e.getKey()) + ", " + g.holds.get(e.getKey()) + " of them lie with my body at " + P.str(g.at));
                return g.dim.equals(b.me.dimension()) ? new Tasks.Recover(b, g).within(500) : new Gate.Raid(b).ready(true).within(1500);
            }
        }
        return null;
    }
    private Task travel(String to) {
        if (to.equals("minecraft:the_nether") || to.equals("minecraft:overworld")) return new Gate.Go(b, to);
        childNote = "I cannot travel to " + to + " yet";
        return null;
    }
    /** Where these things are found: the Nether only when something on the list exists nowhere else and is not in reach otherwise. */
    private String dimensionFor(Set<String> ids) {
        Pack p = b.recipes == null ? null : b.recipes.pack;
        String now = b.me.dimension();
        if (p != null) for (String id : ids) { String d = p.only.get(id); if ("nether".equals(d) && step.high) return "minecraft:the_nether"; }
        return step.high && now.equals("minecraft:the_nether") ? now : "minecraft:overworld";
    }
    private Task order(Plan.Act a) {
        switch (a.what) {
            case "hunt" -> { return home(new Tasks.Hunt(b, a.count)); }
            case "home" -> { return b.home == null ? new Tasks.Settle(b, 140) : null; }
            case "stow" -> { return new Work.Stow(b); }
            case "farm" -> { return home(new Farm.Field(b)); }
            case "home_bed" -> { return home(new Farm.HomeBed(b)); }
            case "sleep" -> { return b.maySleep() ? new Tasks.Sleep(b) : new Tasks.Shelter(b); }
            case "go_home" -> { return new Tasks.GoHome(b); }
            case "scan_chests" -> { return new Tasks.ScanChests(b, 48); }
            case "portal" -> { return home(new Gate.Make(b)); }
            case "claim" -> {
                if (b.claims == null) { childNote = "I cannot claim land yet"; return null; }
                if (plan.castle == null) { childNote = "I do not know where the castle goes. Stand where its north west corner should be and type /bot plan castle"; return null; }
                return Claim.castle(b);
            }
            default -> { childNote = "I cannot do " + a.what; return null; }
        }
    }
    private int[] room(String name) {
        if (plan.castle == null) { childNote = "I do not know where the castle stands"; return null; }
        try {
            var o = com.google.gson.JsonParser.parseString(Files.readString(plan.folder.resolve("base_layout.json"))).getAsJsonObject();
            for (var e : o.getAsJsonArray("stations")) {
                var s = e.getAsJsonObject();
                if (!s.get("address").getAsString().equals(name)) continue;
                var c = s.getAsJsonObject("cell");
                return new int[] {plan.castle[0] + c.getAsJsonArray("x").get(0).getAsInt() + 1, plan.castle[1] + c.getAsJsonArray("y").get(0).getAsInt(), plan.castle[2] + c.getAsJsonArray("z").get(0).getAsInt() + 1};
            }
            childNote = "the castle has no room " + name;
        } catch (Exception e) { childNote = "base_layout.json: " + e.getMessage(); }
        return null;
    }
    private List<String> list(String file) {
        List<String> l = new ArrayList<>();
        try { for (String s : Files.readAllLines(plan.folder.resolve(Path.of(file).getFileName()))) { String[] p = s.split(","); if (p.length > 1 && p[1].contains(":")) l.add(p[1].trim()); } }
        catch (Exception e) { throw new IllegalStateException("cannot read " + file + ": " + e.getMessage()); }
        return l;
    }

    // ---------------------------------------------------------------- looking after myself

    static final List<String> FOOD = List.of("minecraft:cooked_beef", "minecraft:cooked_porkchop", "minecraft:cooked_mutton", "minecraft:cooked_chicken", "minecraft:bread", "minecraft:baked_potato", "minecraft:cooked_cod", "minecraft:cooked_salmon", "minecraft:cooked_rabbit");
    private int meals() { int n = 0; for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && i.nutrition > 3 && !i.riskyFood) n += i.count; } return n; }
    /** What of it lies in chests worth the walk: not two chops at the bottom of some mine a hundred blocks off. */
    private int handy(String id) {
        int n = 0;
        for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && Math.hypot(P.x(r.pos) - b.me.x(), P.z(r.pos) - b.me.z()) < 48 && Math.abs(P.y(r.pos) - b.me.y()) < 14) n += r.items.getOrDefault(id, 0);
        return Math.min(n, b.chests.total(id, b.me.dimension()));
    }
    /** One thing at a time; true when something was started. */
    private int raids;
    private long sayAt;
    private long raidAt;
    private long haulAt, haulDay = -1;
    private boolean care() {
        care = true;
        Task w = Work.wear(b, b.me.dimension().equals("minecraft:the_nether") || step != null && step.high);
        if (w != null) { b.push(w, "putting it on"); return true; }
        // woke up or was left deep down with bare hands: up into the open before anything else, and no turning back half way
        // the bed I woke up in stands down here: along with it, or I wake up here the next time too
        if (stranded(b) && b.home != null && b.tick > bedOut) {
            bedOut = b.tick + 6000;
            long q = Tasks.station(b, Cells.BED, 12);
            if (q != Long.MIN_VALUE && P.dist(q, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) > 24 && P.y(b.home.pos()) - P.y(q) > 14) { b.bedStale = true; b.push(new Tasks.Collect(b, i -> i.endsWith("_bed"), 6, 8).at_(q), "my bed"); b.push(new Tasks.Mine(b, P.x(q), P.y(q), P.z(q)).within(40), "the bed does not stay down here"); return true; }
        }
        // a chest down here with a pickaxe in it is nearer than the sky
        if (stranded(b) && b.tick > chestAt) {
            chestAt = b.tick + 5000;
            Chests.Rec best = null; double bd = 75; String id = "";
            for (Chests.Rec r : b.chests.all.values()) {
                if (!r.dim.equals(b.me.dimension())) continue;
                double up = P.y(r.pos) - b.me.y(), d = Math.hypot(P.x(r.pos) - b.me.x(), P.z(r.pos) - b.me.z()) + Math.max(0, up) * 2 + Math.max(0, -up);
                if (d > bd || d > (P.y(b.skyPos) - b.me.y()) * 1.6) continue;
                for (String q : r.items.keySet()) if (q.matches("minecraft:(stone|iron|diamond)_pickaxe")) { bd = d; best = r; id = q; break; }
            }
            if (best != null) { b.push(new Tasks.Withdraw(b, id, 2, best.pos).within(200), "a pickaxe from the chest down here"); return true; }
        }
        if (b.me.armor() < 8 && b.tick > sayAt) { sayAt = b.tick + 6000; StringBuilder q = new StringBuilder(); for (Brain.Grave g : b.graves) q.append(Names.path(g.dim)).append(' ').append(P.str(g.at)).append(" goes ").append(g.goes).append("; "); b.log("graves: " + q + "portals " + b.portals.keySet() + ", raids " + raids + ", hp " + b.me.health() + ", food " + b.me.food()); }
        // a body worth the walk lies a short way behind the portal: that first, dressed or not
        if (raids < 4 && b.cfg.recoverAfterDeath && b.tick > raidAt && b.me.dimension().equals("minecraft:overworld") && b.home != null && b.nearHome(P.floor(b.me.x()), P.floor(b.me.z())) && b.me.health() > 13 && b.me.food() > 6 && plan.finished.contains("portal") && b.me.dayTime() < 11000 && Gate.Raid.next(b) != null && Gate.Raid.next(b).worth && Gate.Raid.next(b).goes < 2) {
            raids++; raidAt = b.tick + 2400;
            b.event("note", "my things lie a short way behind the portal: fetching them");
            b.push(new Gate.Raid(b).ready(true).within(1500), "my things over there");
            return true;
        }
        if (b.me.armor() < 8 && raids < 4 && b.tick > raidAt && b.me.dimension().equals("minecraft:overworld") && b.home != null && b.nearHome(P.floor(b.me.x()), P.floor(b.me.z())) && b.me.health() > 13 && b.me.food() > 6 && plan.finished.contains("portal") && Gate.Raid.next(b) != null) {
            raids++; raidAt = b.tick + 2400;
            b.event("note", "I have nothing on and three steps through the portal lie my old outfits: fetching one");
            b.push(new Gate.Raid(b).within(900), "nothing to lose");
            return true;
        }
        if (stranded(b) && b.tick > outAt) { outAt = b.tick + 1500; b.grant(20000); b.push(new Tasks.Surface(b).within(900), "nothing to dig with: up first"); return true; }
        if (b.cfg.recoverAfterDeath && !(b.tick > kitAt && b.me.armor() < 6 && !(b.armed() && b.threats.shielded()) && plan.finished.contains("armor") && b.nearHome(P.floor(b.me.x()), P.floor(b.me.z()))) && b.me.dayTime() < 10800 && !b.bag.weapon().empty() && b.me.health() > 9 && b.bag.free() > 6) for (Brain.Grave g : b.byWorth()) {
            double d = P.dist(g.at, b.me.x(), b.me.y(), b.me.z());
            if (!g.dim.equals(b.me.dimension()) || d > 600 || !g.worth && d > 60 || b.tick < graveAt || !b.match(g.at) || !b.dares(g) && b.zoned(g.at)) continue;
            graveAt = b.tick + 2400;
            b.later = false;
            b.push(new Tasks.Recover(b, g).within(600), "it is day and I am armed");
            return true;
        }
        // whatever I need for myself out of the chests, all in one go
        if (b.tick > dressAt) {
            Map<String, Integer> l = new LinkedHashMap<>();
            for (int k = 0; k < 5; k++) {
                if (b.me.bag().size() < 41 || !b.me.bag().get(36 + k).empty()) continue;
                for (String m : k == 4 ? List.of("") : List.of("netherite_", "diamond_", "iron_", "chainmail_", "golden_", "leather_")) {
                    String id = "minecraft:" + m + List.of("boots", "leggings", "chestplate", "helmet", "shield").get(k);
                    if (b.bag.count(id) > 0) break;
                    if (handy(id) > 0) { l.put(id, 1); break; }
                }
            }
            for (String kind : List.of("pickaxe", "sword", "axe")) {
                boolean held = false;
                for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (i.kind.equals(kind) && i.left() > 20) held = true; }
                if (!held) for (String t : List.of("diamond", "iron", "stone")) if (handy("minecraft:" + t + "_" + kind) > 0) { l.put("minecraft:" + t + "_" + kind, 1); break; }
            }
            if (meals() < 6) for (String f : FOOD) { int n = handy(f); if (n > 0) { l.put(f, Math.min(16, n)); break; } }
            if (l.size() > 1) { dressAt = b.tick + 600; b.push(new Tasks.Fetch(b, l), "my things for the day"); return true; }
        }
        // everything gone: seven iron make a shield and a helmet, and those come before any tool or trip. The rest of the suit after that
        if (b.tick > bareAt && b.recipes != null && b.recentDeaths() > 0 && (plan.finished.contains("iron") || plan.finished.contains("armor")) && b.me.armor() < 8 && b.me.food() > 6 && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 20) > 0) {
            boolean shield = total("minecraft:shield") > 0 || b.threats.shielded() || b.me.bag().size() > 40 && b.me.bag().get(40).kind.equals("shield");
            Map<String, Integer> l = new LinkedHashMap<>(); String[] p = {"boots", "leggings", "chestplate", "helmet"};
            if (!shield) l.put("minecraft:shield", 1);
            for (int k = 3; k >= 0; k--) if (b.me.bag().size() > 40 && b.me.bag().get(36 + k).empty() && (l.isEmpty() || k == 3 || shield && b.me.armor() >= 2)) l.put("minecraft:iron_" + p[k], 1);
            bareAt = b.tick + 1200;
            if (!l.isEmpty() && dresses++ < 12) { b.event("note", "I died with nothing on: " + l.keySet() + " first"); b.push(new Work.Get(b, l, false).within(1500), "something to wear first"); return true; }
        }
        // everything gone and iron at home: one list for all of it, one trip to the chests and one load in the furnace
        if (b.tick > kitAt && b.recipes != null && plan.finished.contains("armor") && b.home != null && b.home.dim().equals(b.me.dimension()) && !Tasks.Surface.deep(b) && b.me.food() > 6) {
            Map<String, Integer> own = b.atHand(), l = new LinkedHashMap<>();
            int iron = own.getOrDefault("minecraft:raw_iron", 0) + own.getOrDefault("minecraft:iron_ingot", 0) + own.getOrDefault("minecraft:iron_nugget", 0) / 9;
            int gold = own.getOrDefault("minecraft:raw_gold", 0) + own.getOrDefault("minecraft:gold_ingot", 0) + own.getOrDefault("minecraft:gold_nugget", 0) / 9;
            String[] kit = {"pickaxe", "sword", "shield", "chestplate", "leggings", "helmet", "boots", "axe"}; int[] cost = {3, 2, 1, 8, 7, 5, 4, 3};
            for (int k = 0; k < 8; k++) {
                String q = kit[k];
                boolean held = q.equals("shield") ? total("minecraft:shield") > 0 || b.me.bag().size() > 40 && b.me.bag().get(40).kind.equals("shield") : k >= 3 && k <= 6 ? b.me.bag().size() > 40 && !b.me.bag().get(36 + (q.equals("boots") ? 0 : q.equals("leggings") ? 1 : q.equals("chestplate") ? 2 : 3)).empty() || total("minecraft:iron_" + q) > 0 : b.bag.count(i -> i.kind.equals(q) && i.left() > 20 && !i.cheap()) > 0;
                // gold in the chest is armour too, and piglins like it
                if (!held && iron < cost[k] && k >= 3 && k <= 6 && total("minecraft:golden_" + q) == 0 && gold >= cost[k]) { gold -= cost[k]; l.put("minecraft:golden_" + q, 1); continue; }
                if (held || iron < cost[k]) continue;
                iron -= cost[k]; l.put("minecraft:" + (q.equals("shield") ? q : "iron_" + q), 1);
            }
            kitAt = b.tick + 300;
            // all dressed and iron to spare: the same once more, for the chest
            if (l.isEmpty() && iron >= 44 && b.me.armor() >= 12) {
                for (int k = 0; k < 7; k++) { String q = "minecraft:" + (kit[k].equals("shield") ? kit[k] : "iron_" + kit[k]); int need = k < 2 ? 2 : 1; if (total(q) < need) l.put(q, need); }
                if (!l.isEmpty()) { kitAt = b.tick + 9000; b.push(new Work.Get(b, l, false).within(1200), "a spare outfit for the chest"); return true; }
            }
            if (l.size() > 2 || b.me.armor() < 8 && l.keySet().stream().anyMatch(q -> q.matches(".*_(chestplate|leggings|helmet|boots)"))) { kitAt = b.tick + 6000; b.push(new Work.Get(b, l, true).within(1200), "a whole new outfit"); return true; }
        }
        // armour in a chest protects nobody
        if (b.tick > dressAt) {
            dressAt = b.tick + 1200;
            for (int k = 0; k < 5; k++) {
                if (b.me.bag().size() < 41 || !b.me.bag().get(36 + k).empty()) continue;
                for (String m : k == 4 ? List.of("") : List.of("netherite_", "diamond_", "iron_", "chainmail_", "golden_", "leather_")) {
                    String id = "minecraft:" + m + List.of("boots", "leggings", "chestplate", "helmet", "shield").get(k);
                    if (b.bag.count(id) == 0 && b.chests.total(id, b.me.dimension()) > 0) { dressAt = 0; b.push(new Tasks.Withdraw(b, id, 1, null), "to put it on"); return true; }
                }
            }
        }
        // the tools and food that lie in a chest at home are of no use there
        boolean start = plan.finished.contains("tools") || !b.chests.all.isEmpty();
        if (start) for (String kind : List.of("pickaxe", "sword", "axe")) {
            boolean held = false;
            for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (i.kind.equals(kind) && i.left() > 20) held = true; }
            if (held) continue;
            // those in the chest may be worn out as well: one look, then a new one
            if (b.tick > oldTool.getOrDefault(kind, 0L)) for (String t : List.of("diamond", "iron", "stone")) if (b.chests.total("minecraft:" + t + "_" + kind, b.me.dimension()) > 0) { oldTool.put(kind, b.tick + 4000); b.push(new Tasks.Withdraw(b, "minecraft:" + t + "_" + kind, 1, null), "something to work with"); return true; }
            // worn out: a new one of stone at least, better when the plan already got that far
            if (plan.finished.contains("tools") && b.tick > toolsAt.getOrDefault(kind, 0L)) { toolsAt.put(kind, b.tick + 1500); // steel lasts 1000 blocks, iron 250; lead, the third metal with tools in this pack, only 32
                String id = "minecraft:" + (plan.finished.contains("iron") && !b.bare() ? "iron_" : "stone_") + kind;
                Map<String, Integer> my = b.owned(true);
                int need = kind.equals("sword") ? 2 : 3;
                if (my.getOrDefault("tfmg:steel_ingot", 0) >= need) id = "tfmg:steel_" + kind;
                else if (my.getOrDefault("minecraft:diamond", 0) >= need + 2 && !kind.equals("axe")) id = "minecraft:diamond_" + kind;
                b.push(Work.obtain(b, id, 1).within(900), "the old one is worn out"); return true; }
        }
        // iron in the chest or the bag and still a stone pickaxe: that comes first
        if (b.tick > ironAt && b.recipes != null) {
            ironAt = b.tick + 1200;
            Map<String, Integer> own = b.owned(true);
            // one iron and six planks keep the arrows off: that before anything else
            boolean shield = own.getOrDefault("minecraft:shield", 0) > 0 || b.me.bag().size() > 40 && b.me.bag().get(40).kind.equals("shield");
            if (!shield && own.getOrDefault("minecraft:raw_iron", 0) + own.getOrDefault("minecraft:iron_ingot", 0) >= 1) { ironAt = b.tick + 300; b.push(Work.obtain(b, "minecraft:shield", 1).within(300), "a shield first"); return true; }
            if (own.getOrDefault("minecraft:iron_pickaxe", 0) + own.getOrDefault("minecraft:diamond_pickaxe", 0) + own.getOrDefault("minecraft:netherite_pickaxe", 0) == 0 && own.getOrDefault("minecraft:raw_iron", 0) + own.getOrDefault("minecraft:iron_ingot", 0) >= 3) { b.push(Work.obtain(b, "minecraft:iron_pickaxe", 1).within(400), "a better pickaxe first"); return true; }
        }
        // what I wore lies somewhere with my old body: a new set as soon as there is iron for a piece of it
        if (b.tick > armAt && b.recipes != null && plan.finished.contains("armor") && b.me.armor() < 12 && b.me.food() > 6) {
            armAt = b.tick + 900;
            Map<String, Integer> own = b.atHand();
            int iron = own.getOrDefault("minecraft:raw_iron", 0) + own.getOrDefault("minecraft:iron_ingot", 0) + own.getOrDefault("minecraft:iron_nugget", 0) / 9;
            String[] p = {"chestplate", "leggings", "helmet", "boots"}; int[] cost = {8, 7, 5, 4};
            for (int k = 0; k < 4; k++) if (iron >= cost[k] && total("minecraft:iron_" + p[k]) + total("minecraft:diamond_" + p[k]) + total("minecraft:netherite_" + p[k]) == 0 && armTries.merge(p[k], 1, Integer::sum) < 9) { armAt = b.tick + 200; b.push(Work.obtain(b, "minecraft:iron_" + p[k], 1).within(400), "new armour"); return true; }
        }
        // diamonds in the chest cut nothing: a pickaxe first, then a sword, then something for the chest
        boolean hungry = meals() < 4 && b.me.food() < 16;
        if (!hungry && b.tick > gemAt && b.recipes != null) {
            gemAt = b.tick + 1200;
            int gems = Math.min(b.atHand().getOrDefault("minecraft:diamond", 0), b.bag.count("minecraft:diamond") + b.chests.total("minecraft:diamond", b.me.dimension()));
            String id = gems >= 5 && total("minecraft:diamond_pickaxe") + total("minecraft:netherite_pickaxe") == 0 ? "minecraft:diamond_pickaxe" : gems >= 8 && total("minecraft:diamond_sword") == 0 ? "minecraft:diamond_sword" : gems >= 16 && total("minecraft:diamond_chestplate") == 0 ? "minecraft:diamond_chestplate" : null;
            if (id != null && gemTries.merge(id, 1, Integer::sum) < 4) { b.push(Work.obtain(b, id, 1).within(300), "good use for the diamonds"); return true; }
        }
        boolean here = b.home != null && b.home.dim().equals(b.me.dimension());
        double off = here ? Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) : 1e9;
        // the home has moved and my things have not: once a day a few bags of them
        if (here && off < 90 && b.tick > haulAt && (b.me.gameTime() / 24000 != haulDay || Haul.load0 >= 14)) {
            haulAt = b.tick + 400;
            if (Haul.due(b)) { haulDay = b.me.gameTime() / 24000; b.push(new Haul(b).within(2400), "my things to where I live now"); return true; }
        }
        if (here && off < 90 && b.cfg.oldBase != null && b.tick > unbuildAt && !plan.parts.contains(Unbuild.DONE) && b.me.dayTime() < 6000 && Unbuild.by(b) && b.me.openSky() && Haul.load0 < 6 && Math.hypot(P.x(b.home.pos()) - b.cfg.oldBase[0], P.z(b.home.pos()) - b.cfg.oldBase[1]) < 600) {
            unbuildAt = b.tick + 6000;
            b.push(new Unbuild(b).within(2400), "the old base comes along"); return true;
        }
        if (here && !plan.parts.contains("castle/claimed") && b.tick > claimAt && b.me.openSky() && b.me.dayTime() < 9000 && Claim.due(b)) {
            claimAt = b.tick + 12000; b.push(Claim.castle(b).within(200), "the castle's land"); return true;
        }
        // light round the house, by day, a few torches at a time
        if (here && off < 40 && b.me.openSky() && b.tick > lampAt && b.me.dayTime() < 10000 && b.owned(true).getOrDefault("minecraft:torch", 0) + 4 * (b.owned(true).getOrDefault("minecraft:coal", 0) + b.owned(true).getOrDefault("minecraft:charcoal", 0)) >= 24) {
            boolean dark = Lamps.dark(b, Set.of()) != Long.MIN_VALUE;
            lampAt = b.tick + (dark ? 9000 : 48000);
            if (dark) { b.push(new Lamps(b).within(400), "monsters come up in the dark"); return true; }
        }
        // no room at home: the rubbish goes first
        if (here && off < 40 && b.tick > tablesAt && b.bag.free() > 2) { tablesAt = b.tick + 2400; if (Tables.due(b)) { tablesAt = b.tick + 12000; b.push(new Tables(b).within(400), "too many crafting tables"); return true; } }
        if (here && off < 40 && b.tick > purgeAt && b.bag.free() > 7) { purgeAt = b.tick + 3000; if (Work.Purge.due(b)) { purgeAt = b.tick + 24000; b.push(new Work.Purge(b).within(500), "room in the chests"); return true; } }
        // chest loads of one thing into blocks
        if (here && off < 40 && b.tick > packAt && b.bag.free() > 9) { packAt = b.tick + 4000; Task t = Work.Compact.due(b); if (t != null) { b.push(t.within(500), "it takes up less room"); return true; } }
        // the barrel room: a wall when there is wood, and what lies about in loose chests goes in
        if (here && off < 40 && b.me.openSky() && b.me.y() > P.y(b.home.pos()) - 8) { Task t = Barrels.due(b, plan.finished.contains("farm1")); if (t != null) { b.push(t, "everything in one place"); return true; } }
        // the field: twice a day or so, when I am about anyway
        if (b.farm != Long.MIN_VALUE && here && off < 90 && b.me.gameTime() - b.reapedAt > 12000 && b.tick > farmAt && b.me.dayTime() < 11500) { farmAt = b.tick + 6000; b.push(new Farm.Field(b).within(420), "the wheat may be ripe"); return true; }
        // farms that run by themselves: what lies in their chests, once in a while
        if (here && off < 90 && b.me.dayTime() < 12000) for (Stations.Built q : b.stations.built) {
            Stations.Module m = b.stations.modules.get(q.id);
            if (m == null || !m.slow || !q.tested || !q.trouble.isEmpty() || !q.dim.equals(b.me.dimension()) || b.tick - q.reaped < 12000 || Math.hypot(q.x - b.me.x(), q.z - b.me.z()) > 90) continue;
            q.reaped = b.tick;
            b.push(new Work.Reap(b, q).within(240), "the harvest of " + q.id);
            return true;
        }
        // a bed that is carried about or lies in a chest is no use after dying: put it up at home
        boolean carried = !Farm.HomeBed.item(b).isEmpty();
        // a second one to carry: wherever the night finds me, it is over in a moment
        if (!hungry && b.bedHere() && !carried && here && off < 60 && b.tick > spareBed && b.recipes != null) {
            spareBed = b.tick + 48000;
            // only from what lies here at home: nobody runs across the map for a second bed
            Map<String, Integer> own = new TreeMap<>(b.owned(false));
            for (var r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 40) r.items.forEach((k, v) -> own.merge(k, v, Integer::sum));
            for (String q : own.keySet()) if (q.endsWith("_bed")) { b.push(new Tasks.Withdraw(b, q, 1, null).within(150), "the bed I carry"); return true; }
            if (own.getOrDefault("minecraft:white_wool", 0) >= 3) { b.push(Work.obtain(b, "minecraft:white_bed", 1).within(200), "a bed to carry"); return true; }
            for (var e : own.entrySet()) if (e.getKey().endsWith("_wool") && e.getValue() >= 3) { b.push(Work.obtain(b, e.getKey().replace("_wool", "_bed"), 1).within(200), "a bed to carry"); return true; }
        }
        if (!hungry && (!b.bedHere() || b.bedStale) && here && (off < 60 || carried && !b.bedHere() && off < 500) && b.tick > bedTry && b.me.dayTime() < 11500 && !b.cfg.night.equals("sleep")) {
            bedTry = b.tick + 3000;
            boolean stands = b.mem.notable.long2IntEntrySet().stream().anyMatch(e -> b.mem.cells().info(e.getIntValue()).is(Cells.BED) && P.dist(e.getLongKey(), P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 14);
            if (stands || !Farm.HomeBed.item(b).isEmpty()) { b.push(new Farm.HomeBed(b).within(carried ? 400 : 180), "so that I wake up at home"); return true; }
            for (String q : b.chests.totals(b.me.dimension()).keySet()) if (q.endsWith("_bed")) { bedTry = 0; b.push(new Tasks.Withdraw(b, q, 1, null).within(120), "my bed"); return true; }
            // wool from the bag or a chest at home. Never a trip down the mine for a bed
            Map<String, Integer> own = new TreeMap<>(b.owned(false));
            for (var r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && Math.abs(P.y(r.pos) - P.y(b.home.pos())) < 10 && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 30) r.items.forEach((k, v) -> own.merge(k, v, Integer::sum));
            // one good try, then the plan goes on
            for (var e : own.entrySet()) if (e.getKey().endsWith("_wool") && e.getValue() >= 3 && b.recipes != null) { bedTry = b.tick + 30000; b.push(Work.obtain(b, e.getKey().replace("_wool", "_bed"), 1).within(200), "a bed for home"); return true; }
        }
        int m = meals();
        if (m < 8 && b.tick > foodAt) {
            foodAt = b.tick + (m < 3 ? 2400 : 6000);
            for (String f : FOOD) { int n = b.chests.total(f, b.me.dimension()); if (n > 0) { b.push(new Tasks.Withdraw(b, f, Math.min(16, n), null), "food for the way"); return true; } }
            if (plan.finished.contains("home") && !b.me.dimension().equals("minecraft:the_nether")) {
                // before the first iron a few meals do: the long hunts are what kills me. And none after dusk while I am not hungry
                int few = plan.finished.contains("iron") ? 12 : 8;
                long now = b.me.dayTime();
                boolean dusk = b.me.hasSky() && now > 11200 && now < 23200;
                // hay in the chests is food for weeks: bake while I am at home, hungry or not
                Map<String, Integer> my = b.atHand();
                int loaves = my.getOrDefault("minecraft:hay_block", 0) * 3 + my.getOrDefault("minecraft:wheat", 0) / 3;
                if (loaves >= 4) { b.push(new Work.Get(b, Map.of("minecraft:bread", my.getOrDefault("minecraft:bread", 0) + Math.min(loaves, 24)), false).within(260), "bread for the way"); return true; }
                if (m < few && (b.me.food() < 17 || m < 3) && !(dusk && b.me.food() > 9)) { boolean full = b.me.food() >= 17; b.push(new Work.Food(b, full ? 6 : few).within(full ? 260 : 600), "food for the way"); return true; }
            }
        }
        // no trip into danger half dressed
        if (step != null && step.high && b.tick > gearAt) {
            gearAt = b.tick + 6000;
            if (b.me.armor() < 13) for (String p : List.of("iron_chestplate", "iron_leggings", "iron_boots", "iron_helmet")) if (total("minecraft:" + p) == 0 && total("minecraft:diamond_" + p.substring(5)) == 0) { b.push(Work.obtain(b, "minecraft:" + p, 1).within(1800), "armour for a dangerous trip"); gearAt = 0; return true; }
            if (b.bag.free() < 20 && !b.chests.all.isEmpty() && b.me.dimension().equals("minecraft:overworld")) { b.push(new Tasks.Deposit(b, "junk", 0, null), "leaving valuables at home"); return true; }
        }
        care = false;
        careAt = b.tick + 200;
        return false;
    }
    private long outAt, bedOut, chestAt, purgeAt, packAt, lampAt, kitAt;
    static boolean stranded(Brain b) { return b.me.hasSky() && Tasks.Surface.deep(b) && P.y(b.skyPos) - b.me.y() > 9 && b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent() && i.left() > 4) == 0; }
    private final Map<String, Long> oldTool = new HashMap<>();
    private final Map<String, Integer> armTries = new HashMap<>();
    private int dresses; private long tablesAt, bareAt, armAt, farmAt, bedTry, ironAt, graveAt, toolAt, gearAt, dressAt, lookAt;

    /** One of everything: down the list from cheap to expensive, noting what cannot be had yet. */
    static final class Collection1 extends Task {
        private final List<String> ids;
        private final int n;
        private int at, misses, round;
        private String now = "";
        Collection1(Brain b, List<String> ids, int n) { super(b, "collect_all"); this.ids = ids; this.n = n; }
        public void childDone(Task c, boolean good) { if (!good && !now.isEmpty()) { b.plan.misses.merge(now, 1, Integer::sum); misses++; } now = ""; }
        public R tick(Out out) {
            Map<String, Integer> own = b.owned(true);
            for (int k = 0; at < ids.size() && k < 400; k++, at++) {
                String id = ids.get(at);
                if (own.getOrDefault(id, 0) >= n || b.plan.misses.getOrDefault(id, 0) > 1) continue;
                note = at + " of " + ids.size() + ": " + id;
                now = id;
                at++;
                if (at % 50 == 0) { b.save(); b.diary("Collection: " + at + " of " + ids.size() + " looked at"); }
                b.push(new Work.Get(b, Map.of(id, n), false), "one of everything");
                return R.RUN;
            }
            if (at < ids.size()) return R.RUN;
            int got = 0;
            for (String id : ids) if (own.getOrDefault(id, 0) >= n) got++;
            b.diary("Collection: " + got + " of " + ids.size() + " in the chests");
            if (misses > 0 && ++round < 2) { at = 0; misses = 0; return R.RUN; }
            return done(got + " of " + ids.size() + " collected");
        }
    }
}
