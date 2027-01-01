package factorybot.core;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.BiFunction;

/**
 * Builds a schematic with Create's schematicannon. Each stage is saved, so a stop, a death or a restart can be
 * followed by "/bot build resume".
 */
public final class Build extends Task {
    public boolean patient() { return true; }
    public enum Stage { SITE, MATERIALS, GEAR, HAND, PLACE, UPLOAD, POSITION, LOAD, FEED, RUN, VERIFY, PACK, DONE }
    static final String CANNON = "create:schematicannon", TABLE = "create:schematic_table", EMPTY = "create:empty_schematic", SCHEMATIC = "create:schematic", CHEST = "minecraft:chest", POWDER = "minecraft:gunpowder";

    /** Everything needed to carry on later. */
    public static final class Job {
        public String file = "", dim = "";
        public int x, y, z, turns, percent = -10, placed, total;
        public Stage stage = Stage.SITE;
        public boolean anyway, siteOk, started;
        public long cannon = Long.MIN_VALUE, chest = Long.MIN_VALUE, table = Long.MIN_VALUE, stand = Long.MIN_VALUE;
        /** What was already put into the supply chest. */
        public final Map<String, Integer> fed = new TreeMap<>();
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("file", file); o.addProperty("dimension", dim); o.addProperty("x", x); o.addProperty("y", y); o.addProperty("z", z); o.addProperty("turns", turns);
            o.addProperty("stage", stage.name()); o.addProperty("percent", percent); o.addProperty("placed", placed); o.addProperty("total", total);
            o.addProperty("anyway", anyway); o.addProperty("site_ok", siteOk); o.addProperty("started", started);
            o.addProperty("cannon", cannon); o.addProperty("chest", chest); o.addProperty("table", table); o.addProperty("stand", stand);
            JsonObject f = new JsonObject(); fed.forEach(f::addProperty); o.add("fed", f);
            return o;
        }
        public static Job fromJson(JsonObject o) {
            Job j = new Job();
            j.file = o.get("file").getAsString(); j.dim = o.get("dimension").getAsString(); j.x = o.get("x").getAsInt(); j.y = o.get("y").getAsInt(); j.z = o.get("z").getAsInt(); j.turns = o.get("turns").getAsInt();
            j.stage = Stage.valueOf(o.get("stage").getAsString()); j.percent = o.get("percent").getAsInt(); j.placed = o.get("placed").getAsInt(); j.total = o.get("total").getAsInt();
            j.anyway = o.get("anyway").getAsBoolean(); j.siteOk = o.get("site_ok").getAsBoolean(); j.started = o.get("started").getAsBoolean();
            j.cannon = o.get("cannon").getAsLong(); j.chest = o.get("chest").getAsLong(); j.table = o.get("table").getAsLong(); j.stand = o.get("stand").getAsLong();
            o.getAsJsonObject("fed").entrySet().forEach(e -> j.fed.put(e.getKey(), e.getValue().getAsInt()));
            return j;
        }
        public String text() { return file + " at " + x + " " + y + " " + z + (turns == 0 ? "" : " turned " + turns * 90) + ", stage " + stage.name().toLowerCase(Locale.ROOT) + (total > 0 ? ", " + placed + "/" + total + " blocks" : ""); }
    }

    /** Opens one block's screen and does something in it. */
    private final class Visit extends Tasks.AtBox {
        private final BiFunction<MenuView, Out, R> act;
        String err = "";
        Visit(String what, long pos, BiFunction<MenuView, Out, R> act) { super(Build.this.b, "visit"); this.act = act; note = what; begin(pos); }
        R inside(MenuView m, Out out) { if (since == 0) since = b.tick; if (b.tick - since > (box == job.table ? Math.max(1600, b.cannon.writing(job.file)) : 1600)) { err = note + " took too long"; return R.DONE; } return act.apply(m, out); }
        private long since;
        void unreachable(String why) { err = why; }
        public R tick(Out out) {
            // Create takes over right clicks while a schematic is in hand
            if (b.me.menu() == null && b.bag.held().id.equals(SCHEMATIC) && box != job.cannon) { b.me.select((b.me.selected() + 1) % 9); return R.RUN; }
            if (!run(out)) return R.RUN;
            return err.isEmpty() ? done(note) : fail(note + ": " + err);
        }
    }

    private final Job job;
    private final boolean halt;
    private Schem schem;
    private int[] box;
    private volatile String loadError;
    private volatile Schem loaded;
    private boolean loading;
    private Map<String, Integer> need = Map.of();
    private int looks, tries, moves, wait;
    private String answer = "", childNote = "", told = "";
    private boolean childOk = true, asked;
    private long next, since, chestAt;
    private Cannon.Status last;
    private final Deque<int[]> corners = new ArrayDeque<>();
    private boolean verifySet;

    /** @param halt stop the cannon and forget the job instead of building */
    Build(Brain b, Job job, boolean halt) { super(b, "build"); this.job = job; this.halt = halt; note = job.text(); at(job.x + 0.5, job.y, job.z + 0.5); }

    // ---------------------------------------------------------------- starting one

    /** Answers "/bot build ..." words. A null result means: start the task from {@link #make}. */
    static String say(Brain b, Orders.Order o) {
        String w = o.s("what");
        if (b.cannon == null) return "Create is not installed, so there is no schematicannon";
        if (w.equals("status")) return b.job == null ? "no build in progress" : b.job.text() + (b.hasTask("build") ? "" : ". Not working on it now: /bot build resume");
        if (Set.of("anyway", "resume", "stop").contains(w)) return b.job == null ? "no build in progress" : null;
        if (find(b, w) == null) { List<String> n = b.cannon.names(); return "I have no schematic called \"" + w + "\". " + (n.isEmpty() ? "The schematics folder is empty" : "There is: " + String.join(", ", n.subList(0, Math.min(12, n.size())))); }
        // one that never fired a shot may simply be replaced
        if (b.job != null && b.job.stage != Stage.DONE && b.job.started) return "still busy with " + b.job.text() + ". Use /bot build resume, or /bot build stop first";
        return null;
    }
    private static String find(Brain b, String w) { for (String n : b.cannon.names()) if (n.equalsIgnoreCase(w)) return n; return null; }
    static Task make(Brain b, Orders.Order o) {
        String w = o.s("what");
        if (w.equals("stop")) return new Build(b, b.job, true);
        if (w.equals("anyway")) b.job.anyway = true;
        if (w.equals("resume") || w.equals("anyway")) return new Build(b, b.job, false);
        Job j = new Job();
        j.file = find(b, w);
        j.dim = b.me.dimension();
        if (o.i("x") != null) { j.x = o.i("x"); j.y = o.i("y"); j.z = o.i("z"); }
        else {
            Avatar.Cross c = b.me.cross();
            int[] f = Nav.feet(b.me, b.mem);
            if (c != null && c.block()) { j.x = c.x(); j.y = c.y() + 1; j.z = c.z(); } else { j.x = f[0]; j.y = f[1]; j.z = f[2]; }
        }
        j.turns = Math.floorMod(o.i("rotation", 0) / 90, 4);
        if (b.job != null && b.job.stage != Stage.DONE && b.job.cannon != Long.MIN_VALUE && b.mem.info(P.x(b.job.cannon), P.y(b.job.cannon), P.z(b.job.cannon)).id.equals(CANNON)) b.oldGear = b.job.toJson(); // it may serve here too
        b.job = j;
        return new Build(b, j, false);
    }

    // ---------------------------------------------------------------- helpers

    public void childDone(Task c, boolean ok) { childOk = ok; childNote = c.note; }
    private void go(Stage s) { job.stage = s; tries = 0; looks = 0; moves = 0; childOk = true; next = 0; since = b.tick; b.save(); b.event("build_stage", job.text()); }
    private R halted(String why) { b.save(); b.event("build_waiting", why); return fail(why + ". Then: /bot build resume"); }
    /** Everything owned, without counting what is already in the cannon's own chest. */
    private Map<String, Integer> stock(boolean chests) {
        Map<String, Integer> m = b.owned(chests);
        Chests.Rec c = chests && job.chest != Long.MIN_VALUE ? b.chests.get(b.me.dimension(), job.chest) : null;
        if (c != null) c.items.forEach((k, v) -> m.merge(k, -v, Integer::sum));
        return m;
    }
    private static String list(Map<String, Integer> m, int max) {
        StringJoiner j = new StringJoiner(", ");
        m.entrySet().stream().sorted((a, c) -> c.getValue() - a.getValue()).limit(max).forEach(e -> j.add(e.getValue() + " " + e.getKey()));
        return j + (m.size() > max ? " and " + (m.size() - max) + " more kinds" : "");
    }
    private Map<String, Integer> left() { return Site.minus(need, job.fed); }
    private boolean gone(long p, String id) { return p == Long.MIN_VALUE || b.mem.known(P.x(p), P.y(p), P.z(p)) && !b.mem.info(P.x(p), P.y(p), P.z(p)).id.equals(id); }

    public R tick(Out out) {
        if (b.cannon == null) return fail("Create is not installed");
        if (job == null) return fail("no build in progress");
        if (!job.dim.equals(b.me.dimension())) return fail("the site is in " + job.dim);
        note = job.text();
        if (halt) return stopCannon();
        if (schem == null) {
            if (!loading) {
                loading = true;
                String f = job.file;
                b.pool.execute(() -> {
                    try { byte[] d = b.cannon.read(f); String big = b.cannon.tooBig(d.length); if (big != null) loadError = big; else loaded = Schem.read(d); }
                    catch (Exception e) { loadError = "cannot read " + f + ": " + e.getMessage(); }
                });
            }
            if (loadError != null) return fail(loadError);
            if (loaded == null) return R.RUN;
            schem = loaded;
            if (schem.solid() == 0) return fail(job.file + " has no blocks in it");
            box = schem.box(job.x, job.y, job.z, job.turns);
            need = new TreeMap<>(schem.materials(b.cannon::cost));
            // what is left in a cannon that already stands is still good: one gunpowder is 400 blocks
            boolean stands = job.cannon != Long.MIN_VALUE && !gone(job.cannon, CANNON) || b.oldGear != null && usable(Job.fromJson(b.oldGear));
            int powder = schem.gunpowder() - (stands ? 2 : 1);
            if (powder > 0) need.merge(POWDER, powder, Integer::sum);
            since = b.tick;
            b.log("build " + job.file + ": " + schem.sx + "x" + schem.sy + "x" + schem.sz + ", " + schem.solid() + " blocks, box " + Arrays.toString(box));
        }
        return switch (job.stage) {
            case SITE -> site(out);
            case MATERIALS -> materials();
            case GEAR -> gear();
            case HAND -> hand();
            case PLACE -> place(out);
            case UPLOAD -> upload();
            case POSITION -> position(out);
            case LOAD -> load();
            case FEED -> feed();
            case RUN -> watch(out);
            case VERIFY -> verify();
            case PACK -> pack();
            case DONE -> finish();
        };
    }

    // ---------------------------------------------------------------- stages

    private Goto walkTo(int x, int y, int z) { return new Goto(x, y, z); }
    /** Small record so the walking targets read well below. */
    private record Goto(int x, int y, int z) {}
    private void push(Goto g, double r, String why) { b.push(new Tasks.Goto(b, g.x, null, g.z, r), why); }

    private R site(Out out) {
        for (int x = box[0]; x <= box[3] + 15; x += 16) for (int z = box[2]; z <= box[5] + 15; z += 16) { String t = b.whose(Math.min(x, box[3]), Math.min(z, box[5])); if (t != null) { b.job = null; b.save(); return fail("this land is claimed by " + t); } }
        if (job.siteOk) { go(Stage.MATERIALS); return R.RUN; }
        Site.Report r = Site.check(b.mem, box);
        // walk the edge until most of it has been seen
        if (r.seenPart() < 0.85 && looks < 4) {
            int[][] c = {{box[0] - 3, box[2] - 3}, {box[3] + 3, box[2] - 3}, {box[3] + 3, box[5] + 3}, {box[0] - 3, box[5] + 3}};
            int k = looks++;
            if (k == 0) { // begin with the nearest corner
                double bd = 1e9;
                for (int i = 0; i < 4; i++) { double d = Math.hypot(c[i][0] - b.me.x(), c[i][1] - b.me.z()); if (d < bd) { bd = d; tries = i; } }
            }
            int[] t = c[(tries + k) & 3];
            b.push(new Tasks.Study(b, Tasks.Study.floor(box[0], box[2], box[3], box[5], job.y - 1), null, null, 80), "looking over the site");
            push(walkTo(t[0], job.y, t[1]), 3, "looking over the site");
            return R.RUN;
        }
        if (!asked) {
            asked = true;
            b.event("build_site", r.text());
            if (!r.occupied() && r.flat() && r.seenPart() >= 0.6) answer = "yes";
            else {
                String def = r.occupied() || r.seenPart() < 0.6 ? "no" : "yes";
                b.askPlayer("Site for " + job.file + " (" + box[0] + " " + box[1] + " " + box[2] + " to " + box[3] + " " + box[4] + " " + box[5] + "): " + r.text() + ". Build here anyway?", List.of("yes", "no"), def, 120, a -> answer = a);
            }
        }
        if (answer.isEmpty()) { b.rest(out); return R.RUN; }
        if (!answer.equals("yes")) { b.job = null; b.save(); return fail("not building there: " + r.text()); }
        job.siteOk = true;
        go(Stage.MATERIALS);
        return R.RUN;
    }

    private int gets;
    private final Map<String, Integer> fetched = new HashMap<>();
    /** What is owned for the walls, without the chest, table and cannon that are needed beside them. */
    private Map<String, Integer> spare() {
        Map<String, Integer> m = stock(true);
        if (gone(job.chest, CHEST)) m.merge(CHEST, -1, Integer::sum);
        if (gone(job.table, TABLE)) m.merge(TABLE, -1, Integer::sum);
        if (gone(job.cannon, CANNON)) m.merge(CANNON, -1, Integer::sum);
        m.values().removeIf(v -> v <= 0);
        return m;
    }
    private R materials() {
        Map<String, Integer> miss = Site.minus(left(), spare());
        if (!miss.isEmpty() && !job.anyway && b.cfg.autoGather && gets < 3 && b.recipes != null) {
            gets++;
            b.event("build_missing", list(miss, 60) + ". Getting them");
            Map<String, Integer> goal = new TreeMap<>();
            miss.forEach((k, v) -> goal.put(k, v + b.owned(true).getOrDefault(k, 0)));
            b.push(new Work.Get(b, goal, false), "materials for " + job.file);
            return R.RUN;
        }
        if (!miss.isEmpty() && !job.anyway) {
            b.event("build_missing", list(miss, 60));
            return fail((childOk || childNote.isEmpty() ? "" : childNote + ". ") + "I still need " + list(miss, 8) + ". Get them, then /bot build resume, or /bot build anyway to start without");
        }
        go(Stage.GEAR);
        return R.RUN;
    }

    /** A cannon left from the last build that reaches this site and is not in the way. It shoots 256 blocks far: one at home is enough for every machine. */
    private boolean usable(Job o) {
        int[] a = Schem.anchor(schem.sx, schem.sz, job.x, job.y, job.z, job.turns);
        int cx = P.x(o.cannon), cz = P.z(o.cannon);
        boolean inside = cx >= box[0] - 2 && cx <= box[3] + 2 && cz >= box[2] - 2 && cz <= box[5] + 2;
        return o.dim.equals(job.dim) && !inside && P.dist(o.cannon, a[0], a[1], a[2]) < Math.min(120, Site.RANGE - 2) && Math.hypot(cx - b.me.x(), cz - b.me.z()) < 250 && !gone(o.cannon, CANNON);
    }
    /** At home the cannon stays where it is, loaded: taking it down throws away what is left of the powder. */
    private boolean stays() { return b.plan.on && b.home != null && b.home.dim().equals(job.dim) && P.dist(job.cannon, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 110; }
    /** Cannon, table, chest and an empty schematic: from the bag, a chest, or made. */
    private R gear() {
        if (job.cannon == Long.MIN_VALUE && b.oldGear != null) {
            // a cannon left from the last build, if it is close enough and not in the way
            Job o = Job.fromJson(b.oldGear);
            if (usable(o)) {
                job.cannon = o.cannon; job.chest = o.chest; job.table = o.table; job.stand = o.stand; b.oldGear = null;
                // what still lies in its chest is handed in already
                Chests.Rec c = b.chests.get(b.me.dimension(), job.chest);
                if (c != null) c.items.forEach((k, v) -> { int n = Math.min(v, need.getOrDefault(k, 0)); if (n > 0) job.fed.merge(k, n, Math::max); });
                b.log("build: the cannon at " + P.str(job.cannon) + " does this one too");
            }
            else if (o.dim.equals(job.dim) && !gone(o.cannon, CANNON) && P.dist(o.cannon, b.me.x(), b.me.y(), b.me.z()) < 300 && b.bag.count(CANNON) == 0 && fetchedOld++ < 1) {
                // too far or in the way: it comes along
                Task tool = Work.toolToKeep(b, b.mem.cell(P.x(o.cannon), P.y(o.cannon), P.z(o.cannon)));
                if (tool == null) {
                    b.oldGear = null;
                    b.push(new Tasks.Collect(b, x -> x.startsWith("create:") || x.equals(POWDER), 7, 6).at_(o.cannon), "the old cannon");
                    b.push(new Tasks.Mine(b, P.x(o.cannon), P.y(o.cannon), P.z(o.cannon)).within(120), "the old cannon");
                    return R.RUN;
                }
            }
        }
        List<String> want = new ArrayList<>();
        if (gone(job.cannon, CANNON)) want.add(CANNON);
        if (gone(job.table, TABLE) && b.bag.count(SCHEMATIC) == 0) want.add(TABLE);
        if (gone(job.chest, CHEST)) want.add(CHEST);
        if (b.bag.count(SCHEMATIC) == 0) want.add(EMPTY);
        want.removeIf(id -> b.bag.count(id) > 0);
        if (!want.isEmpty()) {
            // everything for the gear on one list, so that what lies in one chest is fetched in one go
            if ((++tries > 3 || tries > 1 && !childOk && b.athis()) && handy()) { b.event("note", "no " + Names.path(want.get(0)) + " to be had, I lay the " + schem.solid() + " blocks by hand"); go(Stage.HAND); return R.RUN; }
            if (tries > 3) return halted("I could not get " + String.join(", ", want) + (childNote.isEmpty() ? "" : " (" + childNote + ")") + ". Put it in my bag or a chest I know");
            Map<String, Integer> l = new LinkedHashMap<>();
            for (String id : want) l.put(id, 1);
            boolean all = true;
            Map<String, Integer> own = stock(true);
            for (String id : want) all &= own.getOrDefault(id, 0) > 0;
            if (all) b.push(new Tasks.Fetch(b, l).not(job.chest), "for the build");
            else if (b.cfg.autoGather && b.recipes != null) { Map<String, Integer> goal = new TreeMap<>(); Map<String, Integer> have = b.owned(true); for (String id : want) goal.put(id, Math.max(1, own.getOrDefault(id, 0) > 0 ? have.get(id) : have.getOrDefault(id, 0) + 1)); b.push(new Work.Get(b, goal, true).just(l), "for the build"); }
            else for (String id : want) if (own.getOrDefault(id, 0) <= 0) { b.push(new Tasks.Craft(b, id, 1, 0), "for the build"); break; }
            return R.RUN;
        }
        // making the cannon may have eaten into the materials
        if (!job.started && !job.anyway && b.cfg.autoGather && gets < 3 && b.recipes != null && !Site.minus(left(), stock(true)).isEmpty()) { go(Stage.MATERIALS); return R.RUN; }
        go(Stage.PLACE);
        return R.RUN;
    }

    private static final Set<String> TURNED = Set.of("create:mechanical_press", "create:mechanical_mixer", "create:encased_chain_drive", "create:water_wheel", "create:cogwheel", "create:large_cogwheel", "create:shaft");
    /** Small, and nothing in it that minds which way round it stands, but for the axis of what turns. */
    private boolean handy() {
        if (schem.solid() > 48) return false;
        for (int[] q : schem.blocks) {
            String w = schem.palette.get(q[3]), id = Schem.id(w);
            if (Schem.air(w)) continue;
            if (TURNED.contains(id) ? axis(w).equals("y") || axis(w).isEmpty() && !id.endsWith("mixer") : w.contains("facing=") || w.contains("axis=") || w.contains("half=") || w.contains("type=") || w.contains("shape=")) return false;
        }
        return true;
    }
    /** The axis a block turns about, as it lies in the file. */
    private static String axis(String w) {
        int i = w.indexOf("axis="), f = w.indexOf("facing=");
        if (i > 0 && (w.charAt(i - 1) == '[' || w.charAt(i - 1) == ',')) return w.substring(i + 5, i + 6);
        return f < 0 ? "" : w.startsWith("north", f + 7) || w.startsWith("south", f + 7) ? "z" : w.startsWith("east", f + 7) || w.startsWith("west", f + 7) ? "x" : "y";
    }
    private static String axis(Cells.Info i) { String a = i.prop("axis"), f = i.prop("facing"); return !a.isEmpty() ? a : f.isEmpty() ? "" : f.equals("north") || f.equals("south") ? "z" : f.equals("east") || f.equals("west") ? "x" : "y"; }
    private boolean holds(int x, int y, int z) { Cells.Info i = b.mem.info(x, y, z); return b.mem.known(x, y, z) && i.is(Cells.FULL) && !i.is(Cells.DOOR); }
    private boolean held(int x, int y, int z) { return holds(x, y - 1, z) || holds(x - 1, y, z) || holds(x + 1, y, z) || holds(x, y, z - 1) || holds(x, y, z + 1) || holds(x, y + 1, z); }
    private final Map<Long, Integer> laidTries = new HashMap<>();
    private final Set<Long> props = new LinkedHashSet<>();
    private long stoodFor = Long.MIN_VALUE;
    private int fetches;
    private boolean stepped;
    /** Without a cannon: one block after the other from below, a prop under what would hang in the air. What turns is laid looking along its axis. */
    private R hand() {
        List<int[]> todo = new ArrayList<>();
        Map<String, Integer> lack = new TreeMap<>();
        Set<Long> plan = new HashSet<>();
        for (int[] q : schem.blocks) {
            String w = schem.palette.get(q[3]), id = Schem.id(w);
            if (Schem.air(w)) continue;
            int[] c = schem.world(q, job.x, job.y, job.z, job.turns);
            plan.add(P.pack(c[0], c[1], c[2]));
            Cells.Info i = b.mem.info(c[0], c[1], c[2]);
            String want = axis(w); if ((job.turns & 1) == 1 && !want.isEmpty()) want = want.equals("x") ? "z" : "x";
            if (i.id.equals(id) && (want.isEmpty() || axis(i).isEmpty() || axis(i).equals(want))) continue;
            todo.add(new int[] {c[0], c[1], c[2], q[3], want.equals("x") ? 1 : want.equals("z") ? 2 : 0});
            lack.merge(id, 1, Integer::sum);
        }
        if (todo.isEmpty()) {
            for (long p : List.copyOf(props)) { props.remove(p); if (!b.mem.info(P.x(p), P.y(p), P.z(p)).is(Cells.AIR | Cells.REPLACEABLE)) { b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)), "the prop goes again"); return R.RUN; } }
            if (!stepped && !b.scaffold.isEmpty()) { stepped = true; b.push(new Work.StepsDown(b, (box[0] + box[3]) / 2, job.y, (box[2] + box[5]) / 2, null), "my own steps go again"); return R.RUN; }
            String t = job.file + " is built by hand (" + schem.solid() + " blocks)";
            b.event("build_done", t); b.job = null; b.save();
            return done(t);
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        lack.forEach((k, v) -> { if (b.bag.count(k) < v) out.put(k, v); });
        if (!out.isEmpty() && fetches++ < 4) { b.push(new Tasks.Fetch(b, out), "for the build"); return R.RUN; }
        todo.sort(Comparator.comparingInt(c -> c[1]));
        int[] t = null;
        for (int[] c : todo) if (held(c[0], c[1], c[2])) { t = c; break; }
        if (t == null) {
            int[] c = todo.get(0);
            int y = c[1] - 1;
            while (y > job.y && !held(c[0], y, c[2])) y--;
            long p = P.pack(c[0], y, c[2]);
            String stone = b.bag.building();
            if (plan.contains(p) || stone.isEmpty() || laidTries.merge(p, 1, Integer::sum) > 3) return halted("I cannot lay " + Names.path(Schem.id(schem.palette.get(c[3]))) + " at " + c[0] + " " + c[1] + " " + c[2] + ": nothing holds it");
            props.add(p);
            b.push(new Tasks.Place(b, stone, c[0], y, c[2], false), "a prop");
            return R.RUN;
        }
        String id = Schem.id(schem.palette.get(t[3]));
        long p = P.pack(t[0], t[1], t[2]);
        int n = laidTries.getOrDefault(p, 0);
        if (n > 5) return halted("I could not lay " + Names.path(id) + " at " + P.str(p) + (childNote.isEmpty() ? "" : ": " + childNote));
        Cells.Info there = b.mem.info(t[0], t[1], t[2]);
        if (b.mem.known(t[0], t[1], t[2]) && !there.is(Cells.AIR | Cells.REPLACEABLE | Cells.WATER)) {
            // only my own, laid the wrong way round
            boolean step = b.scaffold.contains(p);
            if (!step && (!there.id.equals(id) || n == 0)) return halted("there is " + Names.path(there.id) + " at " + P.str(p) + " where " + Names.path(id) + " belongs");
            stoodFor = Long.MIN_VALUE;
            b.push(new Tasks.Collect(b, x -> x.equals(id), 6, 5).at_(p), "the wrong way round");
            b.push(new Tasks.Mine(b, t[0], t[1], t[2]), step ? "my own step" : "the wrong way round");
            return R.RUN;
        }
        if (t[4] > 0 && stoodFor != p) {
            stoodFor = p;
            // on the side from which what holds it can be seen
            int dx = t[4] == 1 ? 1 : 0, dz = 1 - dx, side = holds(t[0] + dx, t[1], t[2] + dz) ? -1 : 1;
            if ((n & 1) == 1) side = -side;
            push(walkTo(t[0] + dx * side * 3, job.y, t[2] + dz * side * 3), 1, "to lay it the right way round");
            return R.RUN;
        }
        laidTries.put(p, n + 1);
        stoodFor = Long.MIN_VALUE;
        b.push(new Tasks.Place(b, id, t[0], t[1], t[2], false), "by hand");
        return R.RUN;
    }

    private int levelled, fetchedOld;
    private R place(Out out) {
        if (job.stand == Long.MIN_VALUE || job.cannon == Long.MIN_VALUE) {
            int[] a = Schem.anchor(schem.sx, schem.sz, job.x, job.y, job.z, job.turns);
            Site.Gear g = Site.gear(b.mem, box, a, b.me.x(), b.me.y(), b.me.z());
            if (g == null) {
                if (tries >= 4 && levelled < 3) {
                    levelled++;
                    int[] r = Flatten.beside(b, box, a, job.y);
                    if (r != null) { tries = 1; b.event("note", "no flat spot for the cannon, levelling one"); b.push(new Flatten(b, r).within(300), "room for the cannon"); return R.RUN; }
                }
                if (++tries > 4) return halted("I see no flat free spot next to the site for the cannon, chest and table");
                int[][] side = {{box[0] - 7, (box[2] + box[5]) / 2}, {(box[0] + box[3]) / 2, box[5] + 7}, {box[3] + 7, (box[2] + box[5]) / 2}, {(box[0] + box[3]) / 2, box[2] - 7}};
                int[] t = side[(tries - 1) & 3];
                b.push(new Tasks.Study(b, Tasks.Study.floor(t[0] - 7, t[1] - 7, t[0] + 7, t[1] + 7, job.y - 1), null, null, 80), "looking for a spot for the cannon");
                push(walkTo(t[0], job.y, t[1]), 3, "looking for a spot for the cannon");
                return R.RUN;
            }
            job.cannon = P.pack(g.cannon()[0], g.cannon()[1], g.cannon()[2]); job.chest = P.pack(g.chest()[0], g.chest()[1], g.chest()[2]);
            job.table = P.pack(g.table()[0], g.table()[1], g.table()[2]); job.stand = P.pack(g.stand()[0], g.stand()[1], g.stand()[2]);
            b.save();
        }
        long[] at = {job.cannon, job.chest, job.table};
        String[] id = {CANNON, CHEST, TABLE};
        for (int i = 0; i < 3; i++) {
            if (!b.mem.info(P.x(at[i]), P.y(at[i]), P.z(at[i])).id.equals(id[i])) {
                if (i == 2 && b.bag.count(SCHEMATIC) > 0 && b.bag.count(TABLE) == 0) continue;
                if (b.bag.count(id[i]) == 0) { go(Stage.GEAR); return R.RUN; }
                if (!childOk) {
                    childOk = true;
                    if (++moves > 6) return halted("I could not place the " + Names.path(id[i]) + ": " + childNote);
                    if (i == 0 && moves % 2 == 0) { job.cannon = job.stand = Long.MIN_VALUE; return R.RUN; } // try a fresh spot
                }
                b.push(new Tasks.Place(b, id[i], P.x(at[i]), P.y(at[i]), P.z(at[i]), true), "for the build");
                return R.RUN;
            }
        }
        go(b.bag.count(SCHEMATIC) > 0 ? Stage.POSITION : Stage.UPLOAD);
        return R.RUN;
    }

    private boolean sent;
    private R upload() {
        if (b.bag.count(SCHEMATIC) > 0) { go(Stage.POSITION); return R.RUN; }
        if (++tries > 3) return halted("the schematic table did not work: " + childNote);
        if (b.bag.count(EMPTY) == 0 && tries == 1) { go(Stage.GEAR); return R.RUN; }
        sent = false;
        b.push(new Visit("writing the schematic", job.table, (m, o) -> {
            if (b.tick < next) return R.RUN;
            next = b.tick + 6 + b.rnd.nextInt(5);
            if (m.own != 2) return R.DONE;
            if (!m.slots.get(1).empty()) { b.me.click(1, 0, Avatar.Click.QUICK); return R.RUN; }
            if (b.bag.count(SCHEMATIC) > 0) return R.DONE;
            if (m.slots.get(0).empty() && !sent) {
                for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(EMPTY)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; }
                return R.DONE;
            }
            if (!sent) { sent = true; next = b.tick + 20; if (!b.cannon.upload(job.file)) return R.DONE; }
            return R.RUN;
        }), "for the build");
        return R.RUN;
    }

    private R position(Out out) {
        if (b.bag.count(SCHEMATIC) == 0) { go(job.started ? Stage.RUN : Stage.UPLOAD); return R.RUN; }
        if (b.tick - since > 400) return halted("I could not put the schematic in place");
        if (!b.bag.hold(i -> i.id.equals(SCHEMATIC), i -> 0)) return R.RUN;
        b.rest(out);
        if (next == 0) { next = b.tick + 15; return R.RUN; }
        if (b.tick < next) return R.RUN;
        int r = b.cannon.position(job.file, job.x, job.y, job.z, job.turns);
        if (r < 0) return halted("Create did not let me place the schematic");
        if (r > 0) go(Stage.LOAD);
        return R.RUN;
    }

    private boolean loadedOk;
    private R load() {
        if (loadedOk) { loadedOk = false; go(Stage.FEED); return R.RUN; }
        if (++tries > 4) return halted("I could not load the cannon: " + childNote);
        int[] step = {0};
        b.push(new Visit("loading the cannon", job.cannon, (m, o) -> {
            if (b.tick < next) return R.RUN;
            next = b.tick + 5 + b.rnd.nextInt(5);
            if (m.own != 5) return R.DONE;
            if (m.slots.get(0).empty()) {
                for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(SCHEMATIC)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; }
                return R.DONE;
            }
            if (step[0] < 3) { b.cannon.press(new String[] {"REPLACE_ANY", "SKIP_MISSING", "SKIP_BLOCK_ENTITIES"}[step[0]], step[0] == 0); step[0]++; return R.RUN; }
            loadedOk = true;
            return R.DONE;
        }), "for the build");
        return R.RUN;
    }

    /** One trip: collect a load from known chests and put it in the supply chest. */
    private Map<String, Integer> trip = new LinkedHashMap<>();
    private int phase;
    private String urgent = "";
    private R feed() {
        if (phase == 0) {
            Map<String, Integer> l = left();
            if (!urgent.isEmpty() && l.getOrDefault(urgent, 0) <= 0) l.merge(urgent, 16, Integer::sum); // the count was off: the cannon knows best
            Chests.Rec c = b.chests.get(b.me.dimension(), job.chest);
            if (c == null || c.free < 3 && b.tick - chestAt > 200) { chestAt = b.tick; b.push(new Visit("looking in the supply chest", job.chest, (m, o) -> { b.chests.record(b.me.dimension(), job.chest, CHEST, m); return R.DONE; }), "for the build"); if (++tries > 6) return halted("I cannot open the supply chest: " + childNote); return R.RUN; }
            l.keySet().removeIf(k -> !k.equals(urgent) && hopeless.contains(k)); // one failed walk is enough: only again when the cannon asks for it
            trip = Site.trip(l, stock(true), urgent, Math.min(Math.max(0, b.bag.free() - 2 + carried(l)), c.free));
            if (trip.isEmpty()) { urgent = ""; tries = 0; go(Stage.RUN); return R.RUN; }
            phase = 1;
            return R.RUN;
        }
        if (phase == 1) {
            Map<String, Integer> l = new LinkedHashMap<>();
            for (var e : trip.entrySet()) { int d = e.getValue() - b.bag.count(e.getKey()); if (d > 0) l.put(e.getKey(), d); }
            if (!l.isEmpty() && missed.isEmpty()) { missed.add(""); b.push(new Tasks.Fetch(b, l).not(job.chest).keep(trip.keySet()), "for the build"); return R.RUN; }
            if (!missed.isEmpty()) for (var e : trip.entrySet()) if (b.bag.count(e.getKey()) == 0) hopeless.add(e.getKey());
            missed.clear();
            phase = 2;
        }
        // hand it in
        settle();
        if (!trip.isEmpty()) {
            Map<String, Integer> put = new LinkedHashMap<>();
            for (var e : trip.entrySet()) { int n = Math.min(e.getValue(), b.bag.count(e.getKey())); if (n > 0) { put.put(e.getKey(), n); giving.put(e.getKey(), b.bag.count(e.getKey())); } }
            trip.clear();
            if (!put.isEmpty()) { b.push(new Work.Feed(b, job.chest, put, null), "for the build"); return R.RUN; }
        }
        phase = 0;
        chestAt = b.tick;
        b.save();
        if (!urgent.isEmpty() || !job.started) { urgent = ""; go(Stage.RUN); }
        return R.RUN;
    }
    private final Set<String> missed = new HashSet<>(), hopeless = new HashSet<>();
    private final Map<String, Integer> giving = new HashMap<>();
    private void settle() { giving.forEach((k, v) -> { int d = v - b.bag.count(k); if (d > 0) job.fed.merge(k, d, Integer::sum); }); giving.clear(); }
    private int carried(Map<String, Integer> l) { int n = 0; for (int s = 0; s < 36; s++) if (l.containsKey(b.me.bag().get(s).id)) n++; return n; }

    private R watch(Out out) {
        settle();
        if (last != null) {
            Cannon.Status s = last;
            last = null;
            R r = react(s);
            if (r != null) return r;
        }
        if (b.tick < next) {
            // out of the firing line, behind the cannon
            int sx = P.x(job.stand), sy = P.y(job.stand), sz = P.z(job.stand);
            if (Math.hypot(sx + 0.5 - b.me.x(), sz + 0.5 - b.me.z()) > 1.6 && moves < 5) { moves++; b.push(new Tasks.Goto(b, sx, sy, sz, 1), "standing clear of the cannon"); return R.RUN; }
            b.rest(out);
            return R.RUN;
        }
        if (!childOk && childNote.startsWith("checking") && ++tries > 5) return halted("I cannot get at the cannon: " + childNote);
        next = b.tick + 300;
        long[] opened = {0};
        b.push(new Visit("checking the cannon", job.cannon, (m, o) -> {
            if (opened[0] == 0) { opened[0] = b.tick; return R.RUN; }
            if (b.tick - opened[0] < 12) return R.RUN;
            Cannon.Status s = b.cannon.status();
            if (s == null) return R.DONE;
            if (Cannon.react(s, job.started) == Cannon.Do.PLAY && wait++ < 6 && !(job.started && s.message().equals("stopped") && s.placed() == 0 && m.slots.get(0).empty())) {
                b.cannon.press("PLAY", true);
                opened[0] = b.tick;
                pressed = true;
                return R.RUN;
            }
            last = s;
            return R.DONE;
        }), "for the build");
        return R.RUN;
    }
    private boolean pressed; private int fetchedAt;
    /** Null = carry on waiting. */
    private R react(Cannon.Status s) {
        childOk = true;
        if (pressed && !job.started) { job.started = true; b.event("build_started", job.file + ", " + schem.solid() + " blocks"); }
        wait = 0;
        job.placed = s.placed(); job.total = Math.max(s.total(), s.placed());
        if (s.percent() / 10 > job.percent / 10 || job.percent < 0) { job.percent = s.percent(); b.event("build_progress", job.percent + "% of " + job.file + ", " + s.placed() + "/" + s.total() + " blocks"); if (job.percent > 0) b.say.accept("Build " + job.percent + "% done"); b.save(); }
        switch (Cannon.react(s, true)) {
            case DONE -> { go(Stage.VERIFY); return R.RUN; }
            case BROKEN -> { return halted(Cannon.explain(s.message())); }
            case CLOSER -> { next = b.tick + 100; push(walkTo((box[0] + box[3]) / 2, job.y, (box[2] + box[5]) / 2), Math.max(8, Math.max(box[3] - box[0], box[5] - box[2]) / 2.0 + 4), "the cannon needs the area loaded"); return R.RUN; }
            case POWDER, FEED -> {
                boolean powder = Cannon.react(s, true) == Cannon.Do.POWDER;
                String id = powder ? POWDER : s.missing();
                if (stock(true).getOrDefault(id, 0) > 0) { urgent = id; phase = 0; chestAt = 0; go(Stage.FEED); return R.RUN; }
                // used up on the way, or never counted: go and get it as at the start
                if (s.placed() > fetchedAt) { fetchedAt = s.placed(); fetched.clear(); }
                if (b.cfg.autoGather && b.recipes != null && !job.anyway && fetched.merge(id, 1, Integer::sum) <= 3) {
                    // what I put in there is not what lies there now, so count what the rest of the building takes, not one piece at a time
                    int rest = powder ? 1 : (int) Math.ceil(need.getOrDefault(id, 1) * (1 - s.placed() / (double) Math.max(1, Math.max(s.total(), schem.solid()))));
                    int n = Math.max(Math.max(1, s.missingCount()), Math.max(rest, left().getOrDefault(id, 1)));
                    b.event("build_missing", n + " " + id + ", the cannon ran out. Getting it");
                    b.push(new Work.Get(b, new TreeMap<>(Map.of(id, n + b.owned(true).getOrDefault(id, 0))), false).within(3600), "the cannon ran out");
                    return R.RUN;
                }
                if (!told.equals(id)) { told = id; b.event("build_waiting", "the cannon needs " + Math.max(1, s.missingCount()) + " " + id + " and I have none"); b.say.accept("The cannon needs " + id + " and I have none. I will wait."); }
                next = b.tick + 400;
                if (since + 6000 < b.tick) return halted("waited five minutes for " + id);
                return null;
            }
            default -> {
                told = "";
                since = b.tick;
                // room for another load while it works
                Map<String, Integer> more = left();
                more.keySet().removeAll(hopeless);
                if (b.tick - chestAt > 600 && !Site.trip(more, stock(true), "", 1).isEmpty()) { phase = 0; chestAt = 0; go(Stage.FEED); return R.RUN; }
                return null;
            }
        }
    }

    private long doneAt;
    private boolean fresh(long p) { return b.mem.known(P.x(p), P.y(p), P.z(p)) && b.mem.ageSeconds(P.x(p), P.y(p), P.z(p), b.me.gameTime()) * 20 + 200 <= b.me.gameTime() - doneAt; }
    private R verify() {
        if (!verifySet) {
            verifySet = true;
            doneAt = b.me.gameTime();
            int mx = (box[0] + box[3]) / 2, mz = (box[2] + box[5]) / 2;
            corners.addAll(List.of(new int[] {box[0] - 6, mz}, new int[] {mx, box[5] + 6}, new int[] {box[3] + 6, mz}, new int[] {mx, box[2] - 6}));
        }
        int[] t = corners.poll();
        if (t != null) {
            // once round it with the eyes on it, from part to part
            List<Long> pts = new ArrayList<>();
            Set<Long> had = new HashSet<>();
            boolean big = schem.blocks.size() > 300;
            for (int[] q : schem.blocks) { int[] w = schem.world(q, job.x, job.y, job.z, job.turns); long k = P.pack(w[0], w[1], w[2]); if (!fresh(k) && (!big || had.add(P.pack(w[0] >> 1, w[1] >> 1, w[2] >> 1)))) pts.add(k); }
            childOk = true;
            b.push(new Tasks.Study(b, pts, this::fresh, new Goal.Near(t[0], job.y, t[1], 3), 60), "checking the build");
            return R.RUN;
        }
        Schem.Seen s = schem.compare(b.mem, job.x, job.y, job.z, job.turns, (x, y, z) -> b.mem.ageSeconds(x, y, z, b.me.gameTime()) * 20 + 200 <= b.me.gameTime() - doneAt);
        String text = s.right() + " blocks right, " + s.wrong() + " wrong or missing, " + s.unseen() + " not visible from outside";
        b.event("build_checked", text, "gaps", String.join("; ", s.gaps()));
        b.say.accept("Checked " + job.file + ": " + text);
        go(Stage.PACK);
        return R.RUN;
    }

    private int tools;
    private boolean cleared;
    private R pack() {
        long[] at = {job.cannon, job.table};
        String[] id = {CANNON, TABLE};
        for (int i = 0; i < 2; i++) if (at[i] != Long.MIN_VALUE && b.mem.info(P.x(at[i]), P.y(at[i]), P.z(at[i])).id.equals(id[i]) && tries < 4) {
            if (i == 0 && !cleared) {
                // the empty schematic and what is left of the powder come out first: they are good for the next build
                cleared = true;
                long[] t = {b.tick + 6}; int[] clicks = {0};
                b.push(new Visit("emptying the cannon", job.cannon, (m, o) -> {
                    if (b.tick < t[0]) return R.RUN;
                    t[0] = b.tick + 5;
                    if (++clicks[0] > 12 || b.bag.free() == 0) return R.DONE;
                    for (int s : stays() ? new int[] {1, 0} : new int[] {1, 0, 4}) if (s < m.own && !m.slots.get(s).empty()) { b.me.click(s, 0, Avatar.Click.QUICK); return R.RUN; }
                    return R.DONE;
                }), "packing up");
                return R.RUN;
            }
            if (stays()) break;
            tries++;
            int cell = b.mem.cell(P.x(at[i]), P.y(at[i]), P.z(at[i]));
            Task tool = Work.toolToKeep(b, cell);
            if (tool != null) {
                // breaking it with the wrong tool destroys it. Better to leave it standing
                if (tools++ < 2) { b.push(tool, "to take the " + Names.path(id[i]) + " back whole"); return R.RUN; }
                b.event("left_standing", "no tool to take back the " + id[i] + " at " + P.str(at[i]) + ", I will use it for the next build");
                tries = 4;
                continue;
            }
            b.push(new Tasks.Collect(b, x -> x.startsWith("create:") || x.equals(POWDER), 7, 6).at_(at[i]), "packing up");
            b.push(new Tasks.Mine(b, P.x(at[i]), P.y(at[i]), P.z(at[i])), "packing up");
            return R.RUN;
        }
        go(Stage.DONE);
        return R.RUN;
    }
    private R finish() {
        // whatever still stands is remembered for next time
        if (b.mem.info(P.x(job.cannon), P.y(job.cannon), P.z(job.cannon)).id.equals(CANNON)) b.oldGear = job.toJson(); else b.oldGear = null;
        String t = job.file + " is built (" + schem.solid() + " blocks). Leftovers are in the chest at " + P.str(job.chest);
        b.event("build_done", t);
        b.job = null;
        b.save();
        return done(t);
    }

    private R stopCannon() {
        if (!job.started || gone(job.cannon, CANNON) || tries > 0) {
            String t = tries > 0 && !childOk ? "gave up the build, but could not reach the cannon to stop it: " + childNote : "build stopped";
            b.job = null;
            b.save();
            return done(t);
        }
        tries++;
        int[] n = {0};
        b.push(new Visit("stopping the cannon", job.cannon, (m, o) -> { if (n[0]++ < 10) return R.RUN; if (n[0] == 11) { b.cannon.press("STOP", true); return R.RUN; } return n[0] > 20 ? R.DONE : R.RUN; }), "told to stop the build");
        return R.RUN;
    }
}
