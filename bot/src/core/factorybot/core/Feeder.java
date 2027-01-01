package factorybot.core;

import java.util.*;

/**
 * "/bot cannon": the player has set up a schematicannon and put his schematic in. I keep the chest beside it filled out of his stores,
 * press play, and tell him at once what is short. I gather nothing and take nothing down. "/bot cannon check" only does the sums.
 */
public final class Feeder extends Task {
    public boolean patient() { return true; }
    private static final int NEAR = 64;
    private boolean check;
    private long cannon = Long.MIN_VALUE, chest = Long.MIN_VALUE, next, chestAt, saidAt;
    private int phase, fails, looks, percent = -1;
    private Cannon.Print print; private Cannon.Status last;
    private volatile Schem loaded; private volatile String bad; private boolean loading;
    /** What the building takes from here on, and what of it I have put into the chest. */
    private Map<String, Integer> need; private final Map<String, Integer> fed = new TreeMap<>();
    private Map<String, Integer> trip = Map.of(); private final Map<String, Integer> before = new HashMap<>();
    private final Set<String> told = new HashSet<>();
    private String urgent = "", err = ""; private boolean ok = true, started, summed;

    public Feeder(Brain b, boolean check) { super(b, "cannon"); this.check = check; note = check ? "what the cannon needs" : "keeping the cannon filled"; }
    /** Where it ought to go: as told, or where the building job for the same file says. Fix: move it there myself. */
    private boolean looked; private boolean fix, placedRight; private int[] want; private int fixing, turns;
    Feeder at_(boolean fix, int[] spot) { this.fix = fix; want = spot; if (fix) note = "putting the schematic in the right place"; return this; }
    /** Empty when it lies right or nobody said where it should lie, else what is wrong with it. */
    private String misplaced() {
        if (want == null && b.job != null && b.job.dim.equals(b.me.dimension()) && b.job.file.equalsIgnoreCase(print.file())) { want = new int[] {b.job.x, b.job.y, b.job.z}; turns = b.job.turns; }
        if (!print.placed()) return "it was never put in a place, or it is mirrored";
        if (want == null) return "";
        int[] c = Schem.corner(loaded.sx, loaded.sz, print.anchor(), print.turns());
        StringJoiner j = new StringJoiner(", ");
        int dx = c[0] - want[0], dy = c[1] - want[1], dz = c[2] - want[2];
        if (dx != 0) j.add(Math.abs(dx) + (dx > 0 ? " too far east" : " too far west"));
        if (dy != 0) j.add(Math.abs(dy) + (dy > 0 ? " too high" : " too low"));
        if (dz != 0) j.add(Math.abs(dz) + (dz > 0 ? " too far south" : " too far north"));
        if (print.turns() != turns) j.add("turned by " + Math.floorMod(print.turns() - turns, 4) * 90 + " degrees");
        return j.length() == 0 ? "" : "its corner is at " + c[0] + " " + c[1] + " " + c[2] + " and should be at " + want[0] + " " + want[1] + " " + want[2] + ": " + j;
    }
    /** Out of the cannon, into my hand, moved with Create's own tool, and back in. Null when done. */
    private R move(Out out) {
        if (b.tick > moveBy) return fail("I could not move the schematic" + (err.isEmpty() ? "" : ": " + err) + (b.bag.count(Build.SCHEMATIC) > 0 ? ". It is in my bag" : ""));
        switch (fixing) {
            case 1 -> {
                if (b.bag.count(Build.SCHEMATIC) > 0) return fail("I carry a schematic already. Put it away first, or I mix the two up");
                if (b.bag.free() == 0) return fail("my bag is full, I need one free slot for the schematic");
                fixing = 2; boolean[] stop = {last != null && !last.state().equals("STOPPED")}; // the old place would stay in its head
                b.push(new Work.Visit(b, "taking the schematic out", cannon, 300, (m, o) -> {
                    if (b.tick < next) return R.RUN;
                    next = b.tick + 6 + b.rnd.nextInt(5);
                    if (m.own != 5) return R.DONE;
                    if (stop[0]) { stop[0] = false; b.cannon.press("STOP", true); return R.RUN; }
                    if (m.slots.get(0).empty()) return R.DONE;
                    b.me.click(0, 0, Avatar.Click.QUICK); return R.RUN;
                }), "for the cannon");
            }
            case 2 -> {
                if (b.bag.count(Build.SCHEMATIC) == 0) { fixing = 1; return ++fails > 3 ? fail("the schematic does not come out of the cannon") : R.RUN; }
                fails = 0;
                if (!b.bag.hold(i -> i.id.equals(Build.SCHEMATIC), i -> 0)) return R.RUN;
                b.rest(out);
                if (next < b.tick - 100) { next = b.tick + 15; return R.RUN; }
                if (b.tick < next) return R.RUN;
                int r = b.cannon.position(print.file(), want[0], want[1], want[2], turns);
                if (r < 0) return fail("Create did not let me move the schematic. It is in my bag");
                if (r > 0) fixing = 3;
            }
            case 3 -> {
                fixing = 4;
                b.push(new Work.Visit(b, "putting the schematic back", cannon, 300, (m, o) -> {
                    if (b.tick < next) return R.RUN;
                    next = b.tick + 6 + b.rnd.nextInt(5);
                    if (m.own != 5 || !m.slots.get(0).empty()) return R.DONE;
                    for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(Build.SCHEMATIC)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; }
                    return R.DONE;
                }), "for the cannon");
            }
            default -> {
                if (b.bag.count(Build.SCHEMATIC) > 0) { fixing = 3; return ++fails > 3 ? fail("the schematic does not go back in. It is in my bag") : R.RUN; }
                fails = 0; fixing = 0; moved = true; swapped = true; need = null; print = null; summed = false; phase = 1; // and look at it once more
            }
        }
        return R.RUN;
    }
    /** Another schematic into the cannon: written at a schematic table, put in its place and loaded. */
    private String load; private boolean loadedNew, cleared, right, sentOff; private int stows, tables, writes; private long table = Long.MIN_VALUE;
    /** Load it and go on to print it. */
    private boolean fire; private int firsts;
    /** Nobody is here and there is more on the list: what waits for parts makes room for the next one, and gets its turn again later. */
    Feeder relay() { relay = true; return this; }
    private boolean relay;
    Feeder fire(boolean on) { fire = on; if (on) note = "printing " + load; return this; }
    Feeder load(String file) { if (file != null) { load = file; fix = true; note = "loading " + file; } return this; }
    private R fresh() {
        String name = b.cannon.names().stream().filter(q -> q.equalsIgnoreCase(load)).findFirst().orElse(null);
        if (name == null) return fail("I have no schematic called " + load);
        if (want == null) want = b.cannon.spot(name);
        if (want == null) return fail("say where it goes: /bot cannon load x y z " + name);
        switch (phase) {
            case 20 -> {
                // the right one is in my bag already, written by him or left from last time: into the cannon with it
                if (b.bag.count(Build.SCHEMATIC) == 1 && !b.cannon.renewed(name)) for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(Build.SCHEMATIC) && name.equalsIgnoreCase(b.cannon.written(s))) right = true;
                // a schematic I carry is another one: away with it first
                if (!right && b.bag.count(Build.SCHEMATIC) > 0) { if (++stows > 3) return fail("I carry another schematic and find no room for it: " + err); b.push(new Tasks.Deposit(b, Build.SCHEMATIC, 0, null).within(200), "the old schematic"); return R.RUN; }
                if (!cleared) {
                    if (b.bag.free() < 2) return fail("my bag is full, I need two free slots");
                    cleared = true; boolean[] halt = {last != null && !last.state().equals("STOPPED")}; // standing still for want of something: he has another plan for it
                    b.push(new Work.Visit(b, "taking the old schematic out", cannon, 300, (m, o) -> {
                        if (b.tick < next) return R.RUN;
                        next = b.tick + 6 + b.rnd.nextInt(5);
                        if (m.own != 5) return R.DONE;
                        if (halt[0]) { halt[0] = false; b.cannon.press("STOP", true); return R.RUN; }
                        for (int i = 0; i < 2; i++) if (!m.slots.get(i).empty()) { b.me.click(i, 0, Avatar.Click.QUICK); return R.RUN; }
                        return R.DONE;
                    }), "for the cannon");
                    return R.RUN;
                }
                phase = right ? 24 : 21; if (right) return R.RUN;
            }
            case 21 -> {
                if (b.bag.count(Build.EMPTY) > 0) { phase = 22; return R.RUN; }
                if (writes == 0 && b.me.hasPack() && b.chests.pack() == null) { writes++; b.push(new Tasks.LookInPack(b).within(20), "an empty schematic in my backpack?"); return R.RUN; }
                if (++writes > 4) return fail("I need an empty schematic" + (err.isEmpty() ? "" : ": " + err));
                if (b.owned(true).getOrDefault(Build.EMPTY, 0) > 0) b.push(new Tasks.Fetch(b, Map.of(Build.EMPTY, 1)).within(400), "an empty schematic"); else b.push(new Tasks.Craft(b, Build.EMPTY, 1, 0).within(300), "an empty schematic");
            }
            case 22 -> {
                double[] d = {1e9}; table = Long.MIN_VALUE;
                b.scanNear(i -> i.id.equals(Build.TABLE), NEAR, (p, q) -> { if (q < d[0] && !b.foreign(p)) { d[0] = q; table = p; } });
                if (table != Long.MIN_VALUE) { phase = 23; writes = 0; return R.RUN; }
                if (++tables > 5) return fail("I need a schematic table near the cannon" + (err.isEmpty() ? "" : ": " + err));
                if (b.bag.count(Build.TABLE) == 0) { if (b.owned(true).getOrDefault(Build.TABLE, 0) > 0) b.push(new Tasks.Fetch(b, Map.of(Build.TABLE, 1)).within(400), "a schematic table"); else b.push(new Tasks.Craft(b, Build.TABLE, 1, 0).within(300), "a schematic table"); return R.RUN; }
                int cx = P.x(cannon), cy = P.y(cannon), cz = P.z(cannon);
                for (int r = 3; r < 9; r++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r || b.foreign(cx + dx, cz + dz)) continue;
                    for (int dy = 0; dy >= -2; dy--) { int x = cx + dx, y = cy + dy, z = cz + dz; if (b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.AIR | Cells.REPLACEABLE) && !b.mem.info(x, y, z).is(Cells.WATER | Cells.LAVA) && b.mem.info(x, y + 1, z).height <= 0 && b.mem.info(x, y - 1, z).is(Cells.FULL)) { b.push(new Tasks.Place(b, Build.TABLE, x, y, z, true).within(40), "for the schematic"); return R.RUN; } }
                }
                return fail("I see no flat spot for the schematic table");
            }
            case 23 -> {
                if (++writes > 3) return fail("the schematic table did not write it" + (err.isEmpty() ? "" : ": " + err));
                phase = 24; boolean[] sent = {false};
                b.push(new Work.Visit(b, "writing the schematic", table, b.cannon.writing(name), (m, o) -> {
                    if (b.tick < next) return R.RUN;
                    next = b.tick + 6 + b.rnd.nextInt(5);
                    if (m.own != 2) return R.DONE;
                    if (!m.slots.get(1).empty()) { b.me.click(1, 0, Avatar.Click.QUICK); return R.RUN; }
                    if (b.bag.count(Build.SCHEMATIC) > 0) return R.DONE;
                    if (m.slots.get(0).empty() && !sent[0]) { for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(Build.EMPTY)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; } return R.DONE; }
                    if (!sent[0]) { sent[0] = true; next = b.tick + 20; if (!b.cannon.upload(name)) return R.DONE; sentOff = true; int w = b.cannon.writing(name); if (w > 1200) b.say.accept("Writing " + name + " onto the schematic. It is a big one, that takes about " + (w / 1200 + 1) + " minutes. I stay at the table"); }
                    return R.RUN;
                }).slow(), "for the cannon");
            }
            default -> {
                if (b.bag.count(Build.SCHEMATIC) == 0) { // what was sent off lies in the table still, or is written there by now
                    phase = b.bag.count(Build.EMPTY) > 0 || sentOff && writes < 3 ? 23 : 21; return R.RUN; }
                // from here on it is the same as moving one that lies wrong
                print = new Cannon.Print(name, new int[3], 0, false); load = null; loadedNew = true; loaded = null; loading = false; bad = null; need = null; turns = 0; fails = 0; next = 0; fixing = 2; moveBy = b.tick + 2400; phase = 9;
            }
        }
        return R.RUN;
    }
    private Cannon.Print plan; private boolean moved, swapped, renew; private long moveBy;
    /** Seen on his server: the stop button leaves the cannon with the plan it had, whatever lies in it then. Only when it has finished, or is a new one, does it read again. */
    private boolean stale() {
        if (last.state().equals("STOPPED") && Cannon.react(last, false) == Cannon.Do.PLAY) return true;
        return loaded != null && last.total() > loaded.solid() + 8 && last.message().equals("ready");
    }
    /** A block of the plan that is not there. The item only when it can be laid by hand any way round. */
    private record Gap(int x, int y, int z, String state, String item) { }
    private final List<Gap> gaps = new ArrayList<>(); private final Deque<Gap> todo = new ArrayDeque<>(); private int laidBack;
    /** Earth grows over and copper turns: still the same block. */
    private static String kin(String id) { String p = id.replaceAll("(exposed|weathered|oxidized|waxed)_", ""); return switch (p) { case "minecraft:grass_block", "minecraft:podzol", "minecraft:mycelium", "minecraft:dirt_path", "minecraft:farmland" -> "minecraft:dirt"; default -> p; }; }
    private static final java.util.regex.Pattern MOVER = java.util.regex.Pattern.compile("bearing|piston|pulley|gantry|cart_assembler|elevator|swivel");
    /** What I have just looked at and is not as in the plan. A plan with a bearing may have parts under way: of that one only a wrong block counts, never an empty place. */
    private List<Gap> missing() {
        List<Gap> l = new ArrayList<>(); boolean moves = loaded.palette.stream().anyMatch(q -> MOVER.matcher(Schem.id(q)).find());
        int[] c = Schem.corner(loaded.sx, loaded.sz, plan.anchor(), plan.turns());
        for (int[] q : loaded.blocks) {
            String st = loaded.palette.get(q[3]); if (Schem.air(st)) continue;
            int[] w = loaded.world(q, c[0], c[1], c[2], plan.turns()); if (!b.mem.known(w[0], w[1], w[2]) || b.hidden.contains(P.pack(w[0], w[1], w[2]))) continue;
            Cells.Info i = b.mem.info(w[0], w[1], w[2]); if (kin(i.id).equals(kin(Schem.id(st)))) continue;
            boolean empty = i.is(Cells.AIR | Cells.REPLACEABLE); if (moves && empty) continue;
            Map<String, Integer> cost = b.cannon.cost(st); if (cost == null) cost = Schem.plainCost(st);
            if (cost.isEmpty()) continue; // water, the upper half of a door
            boolean plain = empty && cost.size() == 1 && cost.values().iterator().next() == 1 && !st.matches(".*[\\[,](facing|axis|face|half|type|part|shape|orientation|rotation|hinge|pointing|axis_along_first)=.*");
            l.add(new Gap(w[0], w[1], w[2], st, plain ? cost.keySet().iterator().next() : null));
        }
        l.sort(Comparator.comparingInt(g -> g.y)); return l;
    }
    /** How many blocks of the plan I have seen standing wrong or not at all. */
    private int wrong() {
        Cannon.Print print = this.print != null ? this.print : plan; if (loaded == null || print == null || !print.placed()) return 0;
        int[] c = Schem.corner(loaded.sx, loaded.sz, print.anchor(), print.turns()); int n = 0;
        for (int[] q : loaded.blocks) { String st = loaded.palette.get(q[3]); if (Schem.air(st)) continue; int[] w = loaded.world(q, c[0], c[1], c[2], print.turns()); if (b.mem.known(w[0], w[1], w[2]) && !b.hidden.contains(P.pack(w[0], w[1], w[2])) && !b.mem.info(w[0], w[1], w[2]).id.equals(Schem.id(st))) n++; }
        return n;
    }
    private String finished = "";
    /** What it cannot do comes after it: water, filters, what has to be mine. */
    private R close(String t) { String n = b.prints.after(); if (!n.isEmpty()) { b.event("print_next", n); b.say.accept(n); } return done(t); }
    private R byHand(String t) {
        String f = plan != null ? plan.file() : print != null ? print.file() : load;
        if (f != null && !f.isEmpty()) { b.printed = f; b.prints.finish(f); }
        if (!b.cfg.finishPrints || !Finish.has(b, f)) return close(t);
        finished = t; b.say.accept(t + ". Now what is left to do by hand");
        b.push(new Finish(b, f), "the cannon is done with it");
        return R.RUN;
    }
    public void childDone(Task c, boolean good) { ok = good; err = good ? "" : c.note; }

    private Cells.Info cell(long p) { return b.mem.info(P.x(p), P.y(p), P.z(p)); }
    private static boolean box(Cells.Info i) { return i.is(Cells.CONTAINER) && !i.id.endsWith("_terminal") && !i.id.contains("lootr"); }
    private long find() {
        Avatar.Cross c = b.me.cross();
        if (c != null && c.block() && b.mem.info(c.x(), c.y(), c.z()).id.equals(Build.CANNON)) return P.pack(c.x(), c.y(), c.z());
        long[] r = {Long.MIN_VALUE}; double[] d = {1e9};
        b.scanNear(i -> i.id.equals(Build.CANNON), NEAR, (p, q) -> { if (q < d[0]) { d[0] = q; r[0] = p; } });
        return r[0];
    }
    /** The chest or barrel that touches the cannon. */
    private long beside() {
        long best = Long.MIN_VALUE; int free = -1;
        for (long p : touching()) { Chests.Rec c = b.chests.get(b.me.dimension(), p); int f = c == null ? 0 : c.free; if (f > free) { free = f; best = p; } }
        return best;
    }
    /** The cannon takes out of every chest that touches it, not only out of the one I fill. */
    private Set<Long> touching() {
        Set<Long> l = new LinkedHashSet<>();
        // set against the connector of a whole store: it draws on all of that, and the terminal is where I see it and put things in
        boolean near = P.dist(cannon, b.me.x(), b.me.y(), b.me.z()) <= 24, tap = false;
        for (int[] f : Avatar.FACE) tap |= cell(P.add(cannon, f[0], f[1], f[2])).id.endsWith(":inventory_connector");
        if (near || tap) hub = Long.MIN_VALUE;
        if (tap) { double[] d = {16}; for (var e : b.mem.notable.long2IntEntrySet()) { long p = e.getLongKey(); if (!b.mem.cells.info(e.getIntValue()).id.endsWith("_terminal")) continue; double q = Math.hypot(Math.hypot(P.x(p) - P.x(cannon), P.y(p) - P.y(cannon)), P.z(p) - P.z(cannon)); if (q < d[0]) { d[0] = q; hub = p; } } }
        if (hub != Long.MIN_VALUE) return stood = Set.of(hub);
        for (int[] f : Avatar.FACE) { long p = P.add(cannon, f[0], f[1], f[2]); if (box(cell(p)) && !b.foreign(P.x(p), P.z(p))) l.add(Chests.canonical(b.mem, p)); }
        // from far off I do not see them any more, they still stand there
        if (P.dist(cannon, b.me.x(), b.me.y(), b.me.z()) > 24) { if (l.size() < stood.size()) return stood; } else stood = l;
        return l;
    }
    /** How many of a thing lie where the cannon itself gets at them. */
    private int lies(String id) { int n = 0; for (long p : touching()) { Chests.Rec c = b.chests.get(b.me.dimension(), p); if (c != null) n += c.items.getOrDefault(id, 0); } return n; }
    /** The terminal of the store the cannon draws on, when it stands against its connector. */
    private long hub = Long.MIN_VALUE; private int walks, hubs, after, again28;
    boolean draws(long p) { return hub != Long.MIN_VALUE && hub == p; }
    private Set<Long> stood = Set.of(); private boolean came;
    private final Deque<Long> reread = new ArrayDeque<>(); private int again, wasPlaced = -1;
    private void open(long p) { b.push(new Work.Visit(b, "looking into the chest beside the cannon", p, 200, (m, o) -> { b.chests.record(b.me.dimension(), p, cell(p).id, m); return R.DONE; }), "for the cannon"); }
    private int[] spot() {
        for (int[] f : Avatar.FACE) {
            if (f[1] != 0) continue;
            int x = P.x(cannon) + f[0], y = P.y(cannon), z = P.z(cannon) + f[2]; Cells.Info i = b.mem.info(x, y, z), up = b.mem.info(x, y + 1, z);
            if (i.is(Cells.AIR | Cells.REPLACEABLE) && !i.is(Cells.WATER | Cells.LAVA) && up.height <= 0 && b.mem.info(x, y - 1, z).is(Cells.FULL)) return new int[] {x, y, z};
        }
        return null;
    }
    /** All there is in the stores and on me, without what lies beside the cannon already. */
    private Map<String, Integer> stock() {
        Map<String, Integer> m = b.owned(true);
        for (long p : touching()) { Chests.Rec c = b.chests.get(b.me.dimension(), p); if (c != null && !b.chests.twice(c)) c.items.forEach((k, v) -> m.merge(k, -v, Integer::sum)); }
        return m;
    }
    private final Map<String, String> why = new LinkedHashMap<>(); private String makingId = "";
    private static final Map<String, String> MACHINE = Map.of("HAUNT", "a haunting fan", "CRUSH", "a crusher", "WASH", "a washing fan", "MILL", "a millstone", "PRESS", "metal sheets (press them)", "MIX", "a mixer", "SMELT", "a furnace fan", "SAW", "a saw", "SPOUT", "a spout", "FREEZE", "a freezing fan");
    /** Why something cannot be had, in a few words anybody understands. */
    public static String plain(String err) {
        java.util.regex.Matcher z = java.util.regex.Pattern.compile("I lack ([^;]+)").matcher(err); if (z.find()) return z.group(1) + " short";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\S+:)?(\\S+) needs ([A-Z]+).*").matcher(err);
        if (m.find()) return "needs " + MACHINE.getOrDefault(m.group(3), "a machine I have not built");
        m = java.util.regex.Pattern.compile("(\\S+:)?(\\S+) only have \\d+").matcher(err); if (m.find()) return "out of " + m.group(2).replace('_', ' ');
        m = java.util.regex.Pattern.compile("go out for (.+)").matcher(err); if (m.find()) return "needs " + Names.path(m.group(1)).replace('_', ' ');
        return err.contains("took too long") ? "took too long, I try again later" : "";
    }
    /** Nobody knows the odd plant at the far end of a long chain: then what the thing itself is made of is named. */
    public static String near(Brain b, String id, String w) {
        if (!w.startsWith("out of ") || b.recipes == null || b.recipes.book == null) return w;
        List<Recipes.Grid> l = b.recipes.book.making(id); if (l == null) return w;
        String best = "";
        for (Recipes.Grid g : l) { Set<String> all = new LinkedHashSet<>(); for (List<String> c : g.slots()) if (!c.isEmpty()) { if (c.stream().anyMatch(i -> Names.path(i).replace('_', ' ').equals(w.substring(7)))) return w; all.add(c.stream().filter(i -> i.startsWith("minecraft:")).findFirst().orElse(c.get(0))); } String one = all.size() == 1 ? all.iterator().next() : ""; if (!one.isEmpty() && (best.isEmpty() || !best.startsWith("minecraft:") && one.startsWith("minecraft:"))) best = one; }
        return best.isEmpty() ? w : "out of " + Names.path(best).replace('_', ' ');
    }
    /** One line for each thing, most of it first. */
    private void tellCant() {
        Map<String, Integer> lack = Site.minus(left(), stock()); List<String> l = new ArrayList<>(why.keySet()); l.removeIf(k -> lack.getOrDefault(k, 0) <= 0);
        l.sort(Comparator.comparingInt(k -> -lack.get(k)));
        if (!l.isEmpty()) b.say.accept("I need you to bring these, I can't make them:");
        for (String k : l) { String w = near(b, k, plain(why.get(k))); b.say.accept("  " + Names.path(k).replace('_', ' ') + ": " + Menu.stacks(lack.get(k)) + (w.isEmpty() ? "" : " (" + w + ")")); }
        why.clear();
    }
    private Work.Get maker; private int makeN;
    private boolean waited; private long packTry; private final Set<String> noCut = new HashSet<>();
    private boolean stow, detour; private int loads, heldBefore = -1, piled = -1; private long lookedAt;
    /** What of the things still wanted lies in the backpack. */
    private Map<String, Integer> packed(Map<String, Integer> l) {
        Map<String, Integer> m = new TreeMap<>(); Chests.Rec pk = b.me.hasPack() ? b.chests.pack() : null;
        if (pk != null) pk.items.forEach((k, v) -> { if (v > 0 && l.containsKey(k)) m.put(k, v); });
        return m;
    }
    /** In the stores, without what I have on me. */
    private Map<String, Integer> away() { Map<String, Integer> m = stock(); packed(m).forEach((k, v) -> m.merge(k, -v, Integer::sum)); m.replaceAll((k, v) -> v - b.bag.count(k)); return m; }
    /** Still wanted after what I have on me, and to be had. */
    private Map<String, Integer> rest() {
        Map<String, Integer> l = left(), in = packed(l), a = away(); l.replaceAll((k, v) -> v - in.getOrDefault(k, 0) - b.bag.count(k)); l.entrySet().removeIf(e -> e.getValue() <= 0 || a.getOrDefault(e.getKey(), 0) <= 0); return l;
    }
    private Map<String, Integer> left() { return need == null ? new TreeMap<>() : Site.minus(need, fed); }
    private static String list(Map<String, Integer> m, int max) {
        StringJoiner j = new StringJoiner(", ");
        m.entrySet().stream().sorted((a, c) -> c.getValue() - a.getValue()).limit(max).forEach(e -> j.add(e.getValue() + " " + Names.path(e.getKey()).replace('_', ' ')));
        return j + (m.size() > max ? " and " + (m.size() - max) + " more kinds" : "");
    }

    /** Opens the cannon, reads it, and presses play when it stands still and may go. */
    private void look(boolean play) {
        long[] t = {0}; int[] n = {0}; boolean was = started;
        b.push(new Work.Visit(b, "checking the cannon", cannon, 500, (m, o) -> {
            if (t[0] == 0) t[0] = b.tick + 12;
            if (b.tick < t[0]) return R.RUN;
            Cannon.Status s = b.cannon.status();
            if (s == null) return R.DONE;
            print = b.cannon.print(); if (print != null) plan = print; powder = m.own == 5 && m.slots.get(4).id.equals(Build.POWDER) ? m.slots.get(4).count : 0;
            // the buttons as they have to be, before the first shot: put solid blocks in place of solid ones, wait for what is missing, skip nothing
            if (play && buttons < 3) { b.cannon.press(new String[] {print == null ? "REPLACE_ANY" : b.cannon.mode(print.file()), "SKIP_MISSING", "SKIP_BLOCK_ENTITIES"}[buttons], buttons == 0); if (++buttons == 3) b.say.accept("Cannon settings are right: " + switch (print == null ? "" : b.cannon.mode(print.file())) { case "REPLACE_EMPTY" -> "it also takes away what stands in the way there"; case "DONT_REPLACE" -> "it only closes holes and replaces nothing"; default -> "it replaces the ground"; } + ", and waits when a block is missing"); t[0] = b.tick + 6 + b.rnd.nextInt(5); return R.RUN; }
            // the first press only makes it read the file: it stands still once more after that, with nothing wrong
            if (play && print != null && n[0] < 6 && Cannon.react(s, was) == Cannon.Do.PLAY && !(was && s.message().equals("stopped") && s.placed() == 0)) { n[0]++; b.cannon.press("PLAY", true); t[0] = b.tick + 14; return R.RUN; }
            started |= n[0] > 0 || s.placed() > 0;
            // it stopped for want of something that has come into its chests since: it does not go on by itself, somebody has to press play
            Cannon.Do d = Cannon.react(s, was);
            if (play && print != null && n[0] < 1 && (d == Cannon.Do.FEED && lies(s.missing()) > 0 || d == Cannon.Do.POWDER && powder + lies(Build.POWDER) > 0)) { n[0]++; b.cannon.press("PLAY", true); t[0] = b.tick + 24; return R.RUN; }
            last = s;
            b.log("the cannon at " + P.str(cannon) + ": " + s.state() + " " + s.message() + " " + s.placed() + "/" + s.total() + (s.missing().isEmpty() ? "" : ", wants " + s.missing() + ", " + lies(s.missing()) + " in the " + touching().size() + " chests that touch it") + (n[0] > 0 ? ", play pressed" : ""));
            return R.DONE;
        }), "for the cannon");
    }
    private List<int[]> queue; private long queued = -100000; private int queuedAt, total;
    /** What the next n blocks take. The cannon lays layer on layer from the bottom, so I know what it asks for first. Null when I do not. */
    private Map<String, Integer> soon(int n) {
        Schem s = loaded; if (s == null || print == null || !print.placed()) return null;
        if (queue == null || b.tick - queued > 400) {
            int[] c = Schem.corner(s.sx, s.sz, print.anchor(), print.turns()); queued = b.tick; queue = new ArrayList<>();
            for (int[] q : s.blocks) { String st = s.palette.get(q[3]); if (Schem.air(st)) continue; int[] w = s.world(q, c[0], c[1], c[2], print.turns()); if (!b.hidden.contains(P.pack(w[0], w[1], w[2])) && !b.mem.info(w[0], w[1], w[2]).id.equals(Schem.id(st))) queue.add(new int[] {w[0], w[1], w[2], q[3]}); }
            queue.sort(Comparator.<int[]>comparingInt(q -> q[1]).thenComparingInt(q -> q[2]).thenComparingInt(q -> q[0]));
            // laid since I last saw the place: the count of the cannon knows better
            if (wasPlaced > 0 && total > wasPlaced) { int over = queue.size() - (total - wasPlaced); if (over > 0) queue = new ArrayList<>(queue.subList(over, queue.size())); }
            queuedAt = total > 0 ? Math.max(wasPlaced, total - queue.size()) : wasPlaced;
        }
        return takes(Math.max(0, wasPlaced - queuedAt), n);
    }
    private Map<String, Integer> takes(int from, int n) {
        Schem s = loaded;
        int[] k = new int[s.palette.size()]; for (int i = from; i < Math.min(from + (long) n, queue.size()); i++) k[queue.get(i)[3]]++;
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < k.length; i++) if (k[i] > 0) { Map<String, Integer> c = b.cannon.cost(s.palette.get(i)); if (c == null) c = Schem.plainCost(s.palette.get(i)); int q = k[i]; c.forEach((id, v) -> m.merge(id, v * q, Integer::sum)); }
        return m;
    }
    private double pace; private long progressAt, paceAt;
    /** So many more have been laid: what they took is out of the chests by now. That saves looking into them all the time; whenever I do open one I see how it really is. */
    private void used(int before, int now) {
        int d = now - before; long t = b.tick - paceAt; paceAt = b.tick;
        if (before < 0 || d <= 0) return;
        if (t > 40 && t < 2400) pace = pace == 0 ? d / (double) t : pace * 0.5 + 0.5 * d / t;
        if (queue == null || loaded == null || before < queuedAt || d > 3000) return;
        Map<String, Integer> m = takes(before - queuedAt, d);
        for (long p : touching()) {
            Chests.Rec c = b.chests.get(b.me.dimension(), p); if (c == null) continue;
            int full = 0;
            for (var e : m.entrySet()) { int k = Math.min(e.getValue(), c.items.getOrDefault(e.getKey(), 0)); if (k <= 0) continue; e.setValue(e.getValue() - k); if (k == c.items.get(e.getKey())) c.items.remove(e.getKey()); else c.items.merge(e.getKey(), -k, Integer::sum); }
            for (int v : c.items.values()) full += (v + 63) / 64;
            c.free = Math.max(c.free, Math.min(c.slots, c.slots - full));
        }
    }
    /** For how many blocks what lies in the chests is enough. */
    private int runway() { int n = 0; for (int k = 150; k <= 4800; k *= 2) { Map<String, Integer> w = soon(k); if (w == null) return 0; if (w.entrySet().stream().anyMatch(e -> !e.getKey().equals(Build.POWDER) && e.getValue() > lies(e.getKey()))) break; n = k; } return n; }
    private int room() { int n = 0; if (hub != Long.MIN_VALUE) return b.chests.get(b.me.dimension(), hub) == null ? 0 : 54; for (long p : touching()) { Chests.Rec c = b.chests.get(b.me.dimension(), p); if (c != null) n += c.free; } return n; }
    /** What lies in the chests and is not wanted there: all the cannon never asks for again, and what is beyond the next few thousand blocks. */
    private Map<String, Integer> extra() {
        Map<String, Integer> w = soon(3000), all = soon(1000000), m = new HashMap<>(); if (w == null || running && pace == 0 || hub != Long.MIN_VALUE) return m;
        for (long p : touching()) { Chests.Rec c = b.chests.get(b.me.dimension(), p); if (c != null) c.items.forEach((k, v) -> m.merge(k, v, Integer::sum)); }
        m.remove(Build.POWDER); m.replaceAll((k, v) -> v - w.getOrDefault(k, 0)); m.values().removeIf(v -> v <= 0);
        m.replaceAll((k, v) -> all.containsKey(k) ? v : v + NEVER); return m;
    }
    private static final int NEVER = 1000000;
    private static int stacks(Map<String, Integer> m) { int n = 0; for (int v : m.values()) n += v >= NEVER ? (v - NEVER + 63) / 64 : v / 64; return n; }
    private Map<String, Integer> extra = Map.of(); private final Set<String> outs_ = new HashSet<>();
    private final Deque<Long> round = new ArrayDeque<>();
    /** One way round the chests, the emptiest first. */
    private void rounds() { round.clear(); touching().stream().sorted(Comparator.comparingInt(p -> { Chests.Rec c = b.chests.get(b.me.dimension(), p); return c == null ? 0 : -c.free; })).forEach(round::add); }
    /** A load by what comes next: enough for the next few hundred blocks of everything, then for more of them, until my hands are full. With an even share of each the walls ran dry while the chests filled up with cobblestone. */
    private Map<String, Integer> load(Map<String, Integer> l, Map<String, Integer> have, String urgent, int slots, java.util.function.ToIntFunction<String> there) {
        Map<String, Integer> best = Map.of();
        for (int n = 500; n <= 32000; n *= 2) {
            Map<String, Integer> w = soon(n); if (w == null) break;
            Map<String, Integer> cut = new HashMap<>(); l.forEach((k, v) -> { int d = Math.min(v, w.getOrDefault(k, 0) - there.applyAsInt(k)); if (k.equals(urgent) || k.equals(Build.POWDER)) d = v; if (d > 0) cut.put(k, Math.min(v, (d + 63) / 64 * 64)); });
            best = Site.trip(cut, have, urgent, slots);
            if (best.values().stream().mapToInt(v -> (v + 63) / 64).sum() >= slots) return best;
        }
        return Site.trip(l, have, urgent, slots);
    }
    /** How much is in the way: the kind of which the chest holds most beyond what the next blocks take. */
    private Map<String, Integer> ahead() { Map<String, Integer> w = soon(1500); return w == null ? Map.of() : w; }
    /** How much of it stands, in one short sentence. */
    private String standing() {
        if (loaded == null || !print.placed()) return "";
        int[] c = Schem.corner(loaded.sx, loaded.sz, print.anchor(), print.turns()); int ok = 0, all = 0, hid = 0;
        for (int[] q : loaded.blocks) { String id = Schem.id(loaded.palette.get(q[3])); if (Schem.air(loaded.palette.get(q[3]))) continue; all++; int[] w = loaded.world(q, c[0], c[1], c[2], print.turns()); if (b.mem.info(w[0], w[1], w[2]).id.equals(id)) ok++; else if (b.hidden.contains(P.pack(w[0], w[1], w[2]))) hid++; }
        return ok + " of " + all + " blocks stand" + (hid > 0 ? " and " + hid + " are hidden, I take those as laid" : "") + ". ";
    }
    /** The sums, once: what the file takes, less what stands already. Null when the file is not on this computer. */
    private boolean count() {
        if (need != null || bad != null) return true;
        if (!loading) {
            loading = true; String f = print.file(), n = b.cannon.names().stream().filter(q -> q.equalsIgnoreCase(f)).findFirst().orElse(null);
            if (n == null) { bad = "the file " + f + " is not on this computer"; return true; }
            b.pool.execute(() -> { try { loaded = Schem.read(b.cannon.read(n)); } catch (Exception e) { bad = "I cannot read " + n + ": " + e.getMessage(); } });
        }
        Schem s = loaded; if (s == null) return false;
        int[] c = print.placed() ? Schem.corner(s.sx, s.sz, print.anchor(), print.turns()) : null;
        need = new TreeMap<>(s.materials(b.cannon::cost, q -> { if (c == null) return true; int[] w = s.world(q, c[0], c[1], c[2], print.turns()); if (b.hidden.contains(P.pack(w[0], w[1], w[2]))) return false; return !b.mem.info(w[0], w[1], w[2]).id.equals(Schem.id(s.palette.get(q[3]))); }));
        int shots = s.solid() - (last == null ? 0 : last.shotsLeft()); if (last != null && last.placed() > 0) shots -= last.placed(); if (print.placed() && last != null && last.total() > 0) shots = Math.min(shots, last.total() - last.placed() - last.shotsLeft()); // the cannon has counted what is really missing
        int want = (int) Math.ceil(Math.max(0, shots) / 400.0) + (shots > 0 ? 1 : 0);
        want -= powder; // what lies in the cannon itself
        if (want > 0) need.merge(Build.POWDER, want, Integer::sum);
        return true;
    }

    public R tick(Out out) {
        if (!finished.isEmpty()) return close(finished);
        if (b.cannon == null) return fail("Create is not installed");
        if (cannon != Long.MIN_VALUE && b.mem.known(P.x(cannon), P.y(cannon), P.z(cannon)) && !cell(cannon).id.equals(Build.CANNON) && (phase < 17 || phase > 19)) { if (b.cannonAt != cannon || backs >= 3) return fail("the cannon is gone"); replace(); return R.RUN; }
        switch (phase) {
            case 0 -> {
                // his errand, not the big plan: that does not go on by itself afterwards
                if (b.plan.on) { b.plan.on = false; b.save(); b.say.accept("The big plan is stopped. /bot plan start goes on with it"); }
                cannon = find();
                if (cannon == Long.MIN_VALUE && b.cannonAt != Long.MIN_VALUE && b.me.dimension().equals("minecraft:overworld") && backs < 3) { phase = 60; back = 0; return R.RUN; }
                if (cannon == Long.MIN_VALUE) { if (looks++ < 90) { b.sweep(out, 270, 72, 12); return R.RUN; } return fail("I see no schematicannon within " + NEAR + " blocks. Stand beside it and try again"); }
                if (b.foreign(P.x(cannon), P.z(cannon))) return fail("that cannon is on land of " + b.whose(P.x(cannon), P.z(cannon)));
                if (b.cannonAt != cannon && b.me.dimension().equals("minecraft:overworld")) { b.cannonAt = cannon; b.save(); }
                // from far off I see neither its store nor its chests, and what I do not see I would call missing: first there, then the sums
                if (!fix && P.dist(cannon, b.me.x(), b.me.y(), b.me.z()) > 16 && walks++ < 2) { b.push(new Tasks.Goto(b, P.x(cannon), P.y(cannon), P.z(cannon), 4).within(240), "over to the cannon"); return R.RUN; }
                // moving the schematic takes nothing out of a chest, and what I have read once I remember: only new ones are opened
                phase = 1;
                // he works at these chests as well: what I wrote down about them earlier is worth nothing
                if (!fix) for (long p : touching()) if (p != hub) b.chests.forget(b.me.dimension(), p);
                // he may have filled my backpack by hand since I last looked in there
                if (!fix && b.me.hasPack()) { phase = 26; looks = 0; }
                // fed by a whole store: that store is all it needs, the chests of his farms and the rest stay shut
                if (!fix && !touching().isEmpty() && hub != Long.MIN_VALUE) { after = phase; phase = 41; hubs = 0; }
                else if (!fix && unread()) b.push(new Tasks.ScanChests(b, 48).only(p -> b.chests.get(b.me.dimension(), p) == null).within(600), "the chests here I have not seen yet");
            }
            // by itself: behind the chests its time ran out before it had even begun, and thousands of bricks in there were not seen
            case 26 -> { if (looks++ < 3 && b.packSeen < startTick) { b.push(new Tasks.LookInPack(b).within(30), "what is in my backpack"); return R.RUN; } phase = 1; looks = 0; }
            // it counts only what it has shot, and leaves a block out now and then without a word: a look at what stands
            case 43 -> {
                phase = 44; Cannon.Print q = plan;
                if (loaded == null || q == null || !q.placed() || loaded.sx > 50 || loaded.sz > 50) { phase = 46; return R.RUN; }
                int[] c = Schem.corner(loaded.sx, loaded.sz, q.anchor(), q.turns());
                if (Math.hypot(c[0] + loaded.sx / 2.0 - b.me.x(), c[2] + loaded.sz / 2.0 - b.me.z()) > 90) { phase = 46; return R.RUN; }
                b.push(new Inspect(b, q.file(), c[0], c[1], c[2], q.turns()).quiet().anew().within(200), "is it all there");
            }
            case 44 -> {
                if (!ok) { phase = 46; return R.RUN; } // no good look at it: no word about it either
                gaps.clear(); gaps.addAll(missing()); phase = 45;
                if (laidBack == 0 && other(gaps.size())) return oldPlan(gaps.size());
                if (laidBack > 0 || gaps.isEmpty() || gaps.size() > 6) { phase = 46; return R.RUN; }
                Map<String, Integer> w = new TreeMap<>(); for (Gap g : gaps) if (g.item != null) w.merge(g.item, 1, Integer::sum);
                Map<String, Integer> have = b.owned(true); w.entrySet().removeIf(e -> have.getOrDefault(e.getKey(), 0) < e.getValue());
                todo.clear(); for (Gap g : gaps) if (g.item != null && w.containsKey(g.item)) todo.add(g);
                w.entrySet().removeIf(e -> b.bag.count(e.getKey()) >= e.getValue());
                if (!w.isEmpty()) b.push(new Tasks.Fetch(b, w).within(120), "blocks the cannon left out");
            }
            case 45 -> {
                Gap g = todo.poll();
                if (g == null) { if (laidBack > 0) { phase = 43; return R.RUN; } phase = 46; return R.RUN; }
                if (b.bag.count(g.item) == 0) return R.RUN;
                laidBack++; b.push(new Tasks.Place(b, g.item, g.x, g.y, g.z, false).within(45), "the cannon left that one out");
            }
            case 46 -> {
                String t = "the cannon is finished" + (total > 0 ? ", " + total + " blocks" : "");
                if (laidBack > 0) t += ". It had left some out, I laid " + laidBack + " by hand";
                if (!gaps.isEmpty()) {
                    StringJoiner j = new StringJoiner(", "); for (Gap g : gaps.subList(0, Math.min(6, gaps.size()))) j.add(Names.path(Schem.id(g.state)).replace('_', ' ') + " at " + g.x + " " + g.y + " " + g.z);
                    t += ". " + (gaps.size() == 1 ? "One block is" : gaps.size() + " blocks are") + " not there: " + j + (gaps.size() > 6 ? " and more. Load it again to fill those" : "");
                    b.event("cannon_gaps", t);
                }
                t += ". What is left over is in the chest beside it"; b.event("cannon_done", t); return byHand(t);
            }
            case 42 -> { if (b.tick < next) { b.rest(out); return R.RUN; } phase = 1; looks = 0; }
            // nothing is counted, made or fetched before I have seen what is in the store
            case 41 -> {
                if (hubs > 0 && ok && b.chests.get(b.me.dimension(), hub) != null) { phase = after; looks = 0; return R.RUN; }
                if (hubs++ >= 3) return fail("I cannot look into the store at " + P.str(hub) + (err.isEmpty() ? "" : ": " + err) + ". Without that I do not know what is there, so I begin nothing. Open it once yourself, or clear the way to it, then try again");
                ok = false; err = ""; long h = hub; b.push(new Tasks.ScanChests(b, 48).only(p -> p == h).about(h).within(120), "what is in the store");
            }
            case 1 -> { if (looks++ > 200) return fail("I cannot open the cannon: " + err); last = null; phase = 2; look(false); }
            case 2 -> {
                if (last == null) { if (++fails > 3) return fail("I cannot open the cannon: " + err); phase = 1; return R.RUN; }
                if (load != null) {
                    // what is being printed comes to its end first, it is never thrown out half done without a word
                    if (fire && !(relay && !last.state().equals("RUNNING")) && print != null && !print.file().equalsIgnoreCase(load) && (last.state().equals("RUNNING") || last.state().equals("PAUSED") && last.placed() > 0 && last.placed() < last.total())) {
                        if (firsts++ > 0) return fail("the cannon is still on " + print.file() + ", " + last.placed() + " of " + last.total() + " blocks, and I cannot get it finished" + (err.isEmpty() ? "" : ": " + err) + ". " + load + " waits. To throw the rest of the old one away: /bot cannon load " + load);
                        b.say.accept("The cannon is still on " + print.file() + ", " + last.percent() + "%. I finish that one first, then " + load); b.event("cannon_first", print.file() + " before " + load);
                        phase = 1; looks = 0; b.push(relay ? new Feeder(b, false).relay() : new Feeder(b, false), "the old one first"); return R.RUN;
                    }
                    if (last.state().equals("RUNNING") && !(print != null && print.file().equalsIgnoreCase(load) && b.cannon.renewed(load))) return fail("the cannon is still at work, " + last.percent() + "% done. Load the next one when it is finished");
                    if (print == null || !print.file().equalsIgnoreCase(load) || b.cannon.renewed(load)) { if (print != null && print.file().equalsIgnoreCase(load)) b.say.accept("There is a newer " + load + " than the one in the cannon. I put that in, what stands already stays"); phase = 20; return R.RUN; }
                    load = null; // it is in there already
                }
                if (print == null) return fail(last.message().equals("finished") && b.job != null ? "the cannon has gone through the whole schematic and is empty now. What it did not have it may have left out: Inspect shows that, Load " + b.job.file + " again prints what is not there" : "there is no schematic in the cannon. Put it in, then try again");
                if (!count()) return R.RUN;
                fails = 0;
                // just put in, it reads the plan at once and says ready. One that still says stopped has kept the old plan, and that is what it would shoot
                if (!running && print.placed() && (swapped || !started && !fix && !check && (last.placed() == 0 || last.message().equals("idle"))) && stale()) {
                    if (again28++ % 2 == 0) { phase = 42; next = b.tick + 50; return R.RUN; } // a slow server: a moment, and look again
                    if (broke++ >= 2) return fail("the cannon does not take the new plan, it still holds an old one. I press nothing. Break it and set it up again yourself, then load " + print.file());
                    b.event("cannon_old_plan", last.state() + " " + last.message() + " " + last.placed() + "/" + last.total());
                    b.say.accept("The cannon still has the old plan in its head and would print that one. I break it and set it on the same spot again, then it reads " + print.file());
                    phase = 16; outs = 0; renew = true; return R.RUN;
                }
                if (swapped) { swapped = false; }
                if (need != null && !placedRight) {
                    String bad = misplaced();
                    if (!bad.isEmpty()) {
                        if (fix && !moved && want != null) { b.say.accept("The schematic is in the wrong place: " + bad + ". Moving it"); fixing = 1; next = 0; moveBy = b.tick + 2400; phase = 9; return R.RUN; }
                        String t = "the schematic " + print.file() + " in the cannon is in the wrong place: " + bad + (last.placed() > 0 ? ". It has shot " + last.placed() + " blocks already" : "") + (moved ? ". Moving it did not help: put a fresh one in" : want == null ? ". Say where: /bot cannon fix x y z" : ". I press nothing. /bot cannon fix moves it, your chests stay as they are");
                        b.event("cannon_misplaced", t); return fail(t);
                    }
                    placedRight = true;
                    int[] c = Schem.corner(loaded.sx, loaded.sz, print.anchor(), print.turns());
                    b.say.accept("The schematic " + print.file() + " lies at " + c[0] + " " + c[1] + " " + c[2] + " to " + (c[0] + (turns % 2 == 0 ? loaded.sx : loaded.sz) - 1) + " " + (c[1] + loaded.sy - 1) + " " + (c[2] + (turns % 2 == 0 ? loaded.sz : loaded.sx) - 1) + (want == null ? "" : ", that is right"));
                    // it never shoots at what is right beside it, and says finished all the same
                    List<String> by = new ArrayList<>(); for (int[] q : loaded.blocks) { String st = loaded.palette.get(q[3]); if (Schem.air(st)) continue; int[] w = loaded.world(q, c[0], c[1], c[2], print.turns()); if (Math.hypot(Math.hypot(w[0] - P.x(cannon), w[1] - P.y(cannon)), w[2] - P.z(cannon)) < 2 && !kin(b.mem.info(w[0], w[1], w[2]).id).equals(kin(Schem.id(st)))) by.add(Names.path(Schem.id(st)).replace('_', ' ') + " at " + w[0] + " " + w[1] + " " + w[2]); }
                    if (!by.isEmpty()) b.say.accept("The cannon does not shoot right beside itself: " + String.join(", ", by.subList(0, Math.min(6, by.size()))) + (by.size() > 6 ? " and " + (by.size() - 6) + " more" : "") + ". I lay what I can of that by hand when it is finished");
                    if (fix && loadedNew) { b.event("cannon_loaded", print.file()); if (fire) fix = false; else check = true; }
                    else if (fix && fire) fix = false;
                    else if (fix) { String t = moved ? "the schematic is where it belongs now. /bot cannon fills and starts it" : "it was in the right place already"; b.event("cannon_placed", t); return done(t); }
                }
                chest = beside();
                // just loaded and near enough to have the whole site in view of the server: what it counts itself is the truth, whatever I remember
                if (need != null && print.placed() && last.message().equals("ready") && last.total() == last.placed() && last.missing().isEmpty() && wrong() <= Math.max(8, loaded.solid() / 20)) {
                    int[] c = Schem.corner(loaded.sx, loaded.sz, print.anchor(), print.turns());
                    if (Math.hypot(c[0] + loaded.sx / 2.0 - b.me.x(), c[2] + loaded.sz / 2.0 - b.me.z()) < 100) { String t = print.file() + " is finished: the cannon itself finds nothing left to put there"; b.event("cannon_done", t); return byHand(t); }
                }
                // the cannon has counted the whole site itself: what I have never seen, or not for long, is taken as laid from the bottom up until the sums agree. No walk through the building for that
                if (!looked && need != null && print.placed() && last.total() > 0) {
                    looked = true; int[] c = Schem.corner(loaded.sx, loaded.sz, print.anchor(), print.turns()); List<int[]> gone = new ArrayList<>();
                    for (int[] q : loaded.blocks) {
                        if (Schem.air(loaded.palette.get(q[3]))) continue; int[] w = loaded.world(q, c[0], c[1], c[2], print.turns());
                        if (b.mem.info(w[0], w[1], w[2]).id.equals(Schem.id(loaded.palette.get(q[3])))) continue;
                        long age = b.mem.ageSeconds(w[0], w[1], w[2], b.me.gameTime()); gone.add(new int[] {age >= 0 && age <= 60 ? 1 : 0, w[1], w[0], w[2]});
                    }
                    int extra = gone.size() - (last.total() - last.placed());
                    if (extra > 0) {
                        gone.sort(Comparator.<int[]>comparingInt(q -> q[0]).thenComparingInt(q -> q[1]));
                        Set<Long> h = new HashSet<>(); for (int[] q : gone.subList(0, Math.min(extra, gone.size()))) h.add(P.pack(q[2], q[1], q[3]));
                        b.hidden = h; need = null; return R.RUN;
                    }
                    if (!b.hidden.isEmpty()) { b.hidden = Set.of(); need = null; return R.RUN; }
                }
                // what he asks for is what is left: first a look at what stands, or all I have not seen yet counts as missing
                if (check && !looked && need != null && print.placed()) {
                    looked = true; int[] c = Schem.corner(loaded.sx, loaded.sz, print.anchor(), print.turns()); int stand = 0, all = 0;
                    for (int[] q : loaded.blocks) { if (Schem.air(loaded.palette.get(q[3]))) continue; all++; int[] w = loaded.world(q, c[0], c[1], c[2], print.turns()); if (b.mem.known(w[0], w[1], w[2]) && b.mem.info(w[0], w[1], w[2]).id.equals(Schem.id(loaded.palette.get(q[3])))) stand++; }
                    if ((stand > 0 || last.placed() > 0) && Math.hypot(c[0] - b.me.x(), c[2] - b.me.z()) < 200) {
                        b.say.accept("I look the building over first, so that I count only what is left"); need = null;
                        b.push(new Inspect(b, print.file(), c[0], c[1], c[2], print.turns()).quiet(), "what stands already"); return R.RUN;
                    }
                }
                if (!summed) {
                    summed = true;
                    if (need == null) b.say.accept(bad + ", so I can only bring what the cannon asks for, one thing at a time");
                    else {
                        Map<String, Integer> all = b.owned(true), miss = Site.minus(need, all); b.gunMiss = new HashMap<>(miss);
                        String t = print.file() + ": " + (miss.isEmpty() ? "you have everything for it" : "you are short of " + list(miss, 12));
                        b.event("cannon_needs", t, "missing", miss.toString(), "needs", need.toString());
                        // one line for each thing, or it is a wall of words nobody reads
                        if (miss.isEmpty()) b.say.accept(t);
                        else {
                            b.say.accept(print.file() + ": " + standing() + "Still to get, not counting what you have:");
                            miss.entrySet().stream().sorted((a, c) -> c.getValue() - a.getValue()).limit(12).forEach(e -> b.say.accept("  " + Names.path(e.getKey()).replace('_', ' ') + ": " + Menu.stacks(e.getValue())));
                            if (miss.size() > 12) b.say.accept("  and " + (miss.size() - 12) + " more kinds. The whole list: menu, Build, What it needs");
                        }
                        if (b.me.hasPack() && !b.chests.tanks().isEmpty()) b.say.accept("  " + b.chests.tanks());
                        if (check) return done(miss.isEmpty() ? t : print.file() + " lies right, " + miss.size() + " things are short");
                        // what can be made of the stores I make, he need not order it piece by piece
                        if (b.recipes != null) miss.forEach((k, v) -> { if (!k.equals(Build.POWDER)) make.add(Map.entry(k, Math.min(v, 512))); }); // a start of each: the cannon begins, and the rest is made while it asks for it
                        if (!make.isEmpty()) { b.say.accept("I make what I can of it first"); phase = 13; return R.RUN; }
                    }
                    if (check) return done(bad);
                }
                phase = chest == Long.MIN_VALUE ? 3 : 4;
            }
            case 3 -> {
                chest = beside(); if (chest != Long.MIN_VALUE) { phase = 4; return R.RUN; }
                // back to it first: only there I see whether one stands beside it
                if (!came && P.dist(cannon, b.me.x(), b.me.y(), b.me.z()) > 16) { came = true; look(false); return R.RUN; }
                int[] p = spot();
                if (p == null || ++fails > 3) return fail("I need a chest that touches the cannon" + (err.isEmpty() ? "" : ": " + err));
                if (b.bag.count(Build.CHEST) == 0) { if (b.owned(true).getOrDefault(Build.CHEST, 0) <= 0) return fail("put a chest against the cannon, I have none"); b.push(new Tasks.Fetch(b, Map.of(Build.CHEST, 1)), "a chest for the cannon"); return R.RUN; }
                b.push(new Tasks.Place(b, Build.CHEST, p[0], p[1], p[2], true).within(30), "a chest for the cannon");
            }
            // what to bring
            case 4 -> {
                if (!counted) for (long p : touching()) if (b.chests.get(b.me.dimension(), p) == null && seen.add(p)) { open(p); return R.RUN; }
                long most = beside(); if (most != Long.MIN_VALUE && most != chest) { chest = most; chestAt = b.tick - 1000; }
                Chests.Rec c = b.chests.get(b.me.dimension(), chest);
                if (c == null || touching().size() == 1 && b.tick - chestAt > 200 && pace == 0) {
                    if (++fails > 6) return fail("I cannot open the chest beside the cannon: " + err);
                    chestAt = b.tick; open(chest); return R.RUN;
                }
                fails = 0;
                // what lay in there from the start counts as handed in
                if (!counted) { counted = true; if (need != null) need.forEach((k, v) -> { int n = Math.min(lies(k), v); if (n > 0) fed.merge(k, n, Integer::sum); }); }
                Map<String, Integer> l = left();
                // what I hold for it goes in before anything else: with a full bag I walked home for one lantern and put all I had made back into the store
                Map<String, Integer> mine = new LinkedHashMap<>(); int sum = 0; Map<String, Integer> close = room() < 12 ? soon(4000) : null; for (String k : l.keySet()) { int n = Math.min(b.bag.count(k), l.get(k)); if (close != null && !k.equals(urgent) && !k.equals(Build.POWDER)) n = Math.min(n, close.getOrDefault(k, 0) - lies(k)); if (n > 0) { mine.put(k, n); sum += n; } }
                int all = room(); boolean carry = !packed(l).isEmpty() && b.bag.free() >= 10;
                if (!mine.isEmpty() && !carry && all > 2 && sum != heldBefore && P.dist(chest, b.me.x(), b.me.y(), b.me.z()) < 24) { heldBefore = sum; int room = all; for (Iterator<Map.Entry<String, Integer>> it = mine.entrySet().iterator(); it.hasNext();) { room -= (it.next().getValue() + 63) / 64; if (room < 0) it.remove(); } if (!mine.isEmpty()) { trip = mine; stow = false; phase = 5; return R.RUN; } }
                heldBefore = -1;
                if (!urgent.isEmpty() && l.getOrDefault(urgent, 0) <= 0) l.merge(urgent, Math.max(16, last == null ? 0 : last.missingCount()), Integer::sum);
                if (b.bag.free() < 6 && !emptied) { emptied = true; b.push(new Tasks.Deposit(b, "junk", 0, null).within(120), "room in the bag"); return R.RUN; }
                // full of the other things while the cannon asks for this one: some stacks of what there is most of come out, they go back in later
                if (!urgent.isEmpty() && all < 4 && b.bag.free() > 8 && stacks(extra()) < 4) {
                    if (++jams > 60) return fail("the chest beside the cannon is full and I cannot make room in it");
                    before.clear(); for (ItemView i : b.me.bag()) if (!i.empty()) before.merge(i.id, i.count, Integer::sum);
                    int[] take = {Math.min(12, b.bag.free() - 6)}; String want = urgent; phase = 10; Map<String, Integer> soon = ahead();
                    b.push(new Work.Visit(b, "making room for " + Names.path(want).replace('_', ' '), chest, 400, (m, o) -> {
                        if (b.tick < next) return R.RUN;
                        next = b.tick + 3 + b.rnd.nextInt(4);
                        Map<String, Integer> n = new HashMap<>(); int at = -1; for (int i = 0; i < m.own; i++) { ItemView v = m.slots.get(i); if (!v.empty() && !v.id.equals(want) && !v.id.equals(Build.POWDER)) n.merge(v.id, v.count, Integer::sum); }
                        n.replaceAll((k, v) -> v > soon.getOrDefault(k, 0) ? 100000 + v - soon.getOrDefault(k, 0) : v);
                        for (int i = 0; i < m.own; i++) { ItemView v = m.slots.get(i); if (n.containsKey(v.id) && !v.empty() && (at < 0 || n.get(v.id) > n.get(m.slots.get(at).id))) at = i; }
                        if (at < 0 || take[0]-- <= 0) { b.chests.record(b.me.dimension(), chest, cell(chest).id, m); return R.DONE; }
                        b.me.click(at, 0, Avatar.Click.QUICK); return R.RUN;
                    }), "for the cannon");
                    return R.RUN;
                }
                // one or two more of each than it takes: for want of a single slab the whole print stood still
                Map<String, Integer> over = new HashMap<>(); { Map<String, Integer> have = stock(); for (var e : l.entrySet()) if (!e.getKey().equals(Build.POWDER) && !e.getKey().equals(urgent) && !Work.Get.dear(e.getKey())) { int n = e.getValue() >= 32 ? 2 : 1; if (have.getOrDefault(e.getKey(), 0) >= e.getValue() + 64) over.put(e.getKey(), n); } }
                over.forEach((k, v) -> l.merge(k, v, Integer::sum));
                int spare = all >= 10 || b.bag.free() < 8 ? 0 : Math.min(10, stacks(extra())), with = 0; for (int s = 0; s < 36; s++) if (l.containsKey(b.me.bag().get(s).id)) with++;
                // what I brought along in the backpack goes in first, before I walk again
                Map<String, Integer> st = stock(), in = packed(l); boolean near = !in.isEmpty() && (urgent.isEmpty() || in.containsKey(urgent)); stow = !near; loads = 0;
                trip = load(l, near ? in : st, urgent, Math.min(Math.max(0, b.bag.free() - 2 + with), all + spare == 0 ? 0 : all + Math.max(spare, all > 0 ? 6 : 0)), k -> lies(k));
                if (trip.isEmpty()) { phase = 7; next = !urgent.isEmpty() ? b.tick + 100 : running && started ? b.tick + 200 : 0; return R.RUN; }
                phase = 5;
                Map<String, Integer> get = new LinkedHashMap<>();
                trip.forEach((k, v) -> { int d = v - b.bag.count(k); if (d > 0) get.put(k, d); });
                if (!get.isEmpty()) b.push(new Tasks.Fetch(b, get).not(touching()).keep(trip.keySet()), "for the cannon");
            }
            case 5 -> {
                // over there with a full bag, a long way from the cannon: into the backpack with it, and the bag full once more
                if (stow) {
                    stow = false; Chests.Rec pk = b.me.hasPack() ? b.chests.pack() : null;
                    int n = 0; for (int s = 0; s < 36; s++) if (trip.containsKey(b.me.bag().get(s).id)) n++;
                    if (pk != null && (pk.free >= 4 || pk.deep > 1 && trip.keySet().stream().allMatch(pk.items::containsKey)) && n >= 8 && P.dist(chest, b.me.x(), b.me.y(), b.me.z()) > 48 && !rest().isEmpty()) { phase = 25; b.push(new Tasks.Deposit(b, "the load", 0, Chests.PACK).these(trip.keySet()).within(60), "into the backpack, for the cannon"); return R.RUN; }
                }
                Map<String, Integer> put = new LinkedHashMap<>(); before.clear();
                for (var e : trip.entrySet()) { int n = Math.min(e.getValue(), b.bag.count(e.getKey())); if (n > 0) { put.put(e.getKey(), n); before.put(e.getKey(), b.bag.count(e.getKey())); } }
                emptied = false; phase = 6;
                if (put.isEmpty()) { if (++empty > 3) return fail("I do not get at the things: " + err); phase = 7; next = 0; return R.RUN; }
                empty = 0; rounds(); extra = extra(); outs_.clear(); phase = 27;
            }
            // from chest to chest: a look into it and what fits goes in, all in one
            case 27 -> {
                Map<String, Integer> put = new LinkedHashMap<>(); before.forEach((k, v) -> { int n = Math.min(b.bag.count(k), trip.getOrDefault(k, 0) - (v - b.bag.count(k))); if (n > 0) put.put(k, n); });
                if (put.isEmpty() || round.isEmpty()) { phase = 6; return R.RUN; }
                if (hub != Long.MIN_VALUE) { round.clear(); b.push(new Tasks.Deposit(b, "the load", 0, hub).these(put.keySet()), "for the cannon"); return R.RUN; }
                b.push(new Work.Feed(b, round.poll(), put, null).some().out(extra, trip.keySet(), (k, v) -> { outs_.add(k); if (fed.containsKey(k)) fed.merge(k, -Math.min(v, fed.get(k)), Integer::sum); }), "for the cannon");
            }
            case 25 -> {
                phase = 5;
                // with a stack upgrade in it the backpack takes many bagfuls: as long as it has room and there is something to bring
                stow = ++loads < (b.chests.pack() != null && b.chests.pack().deep > 1 ? 16 : 8); Chests.Rec c = b.chests.get(b.me.dimension(), chest);
                Map<String, Integer> more = load(rest(), away(), "", Math.min(b.bag.free() - 2, Math.max(room(), c == null ? 0 : c.free)), k -> lies(k) + b.bag.count(k) + (b.chests.pack() == null ? 0 : b.chests.pack().items.getOrDefault(k, 0))), get = new LinkedHashMap<>(more);
                for (String k : trip.keySet()) { int n = b.bag.count(k); if (n > 0) more.merge(k, n, Integer::sum); }
                trip = more;
                if (!get.isEmpty()) b.push(new Tasks.Fetch(b, get).not(touching()).not(Chests.PACK).keep(trip.keySet()), "for the cannon, the second load");
            }
            case 6 -> { before.forEach((k, v) -> { int d = v - b.bag.count(k); if (d > 0) fed.merge(k, d, Integer::sum); }); before.clear(); if (!outs_.isEmpty()) { b.log("out of the chests, the cannon does not need it now: " + outs_); Chests.Rec pk = b.me.hasPack() ? b.chests.pack() : null; if (pk != null && (pk.free > 0 || pk.deep > 1)) b.push(new Tasks.Deposit(b, "what the cannon does not need", 0, Chests.PACK).these(outs_).within(60), "into the backpack"); outs_.clear(); } chestAt = b.tick; phase = 7; next = running && started ? Math.max(next, b.tick + 60) : 0; urgent = ""; if (detour) { detour = false; if (!make.isEmpty()) phase = 13; } }
            // beside it while it shoots
            case 7 -> {
                // anyone beside it hears every shot, and hears when they stop
                long q = started ? b.cannon.silence() : -1;
                if (b.tick < next && q > 60 && b.tick - q > lookedAt && P.dist(cannon, b.me.x(), b.me.y(), b.me.z()) < 20) { b.log("the cannon has gone quiet"); next = b.tick; }
                if (b.tick < next) { b.rest(out); return R.RUN; }
                last = null; phase = 8; lookedAt = b.tick; look(true);
            }
            case 9 -> { return move(out); }
            case 13 -> {
                if (!making.isEmpty()) {
                    // part of it is made: the same again for the rest, as long as that brings any
                    if (ok && maker != null && !maker.lacks.isEmpty()) { int rest = Site.minus(left(), stock()).getOrDefault(makingId, 0); if (rest > 0 && rest < makeN) make.addFirst(Map.entry(makingId, rest)); else if (rest > 0) { ok = false; err = "I lack " + maker.lacks; } }
                    maker = null;
                    if (!ok) { cant.add(making.replace('_', ' ') + " (" + err + ")"); why.put(makingId, err); } making = ""; }
                // what is made for it does not pile up in my bag: into the backpack, or over to the cannon with it
                if (b.bag.free() < 14 && !make.isEmpty() && need != null) {
                    Set<String> ids = new HashSet<>(left().keySet()); int n = 0; for (int s = 0; s < 36; s++) if (ids.contains(b.me.bag().get(s).id)) n++;
                    Chests.Rec pk = b.me.hasPack() ? b.chests.pack() : null;
                    if (n >= 6 && n != piled) {
                        piled = n;
                        if (pk != null && pk.free >= n && P.dist(cannon, b.me.x(), b.me.y(), b.me.z()) > 24) { b.push(new Tasks.Deposit(b, "the load", 0, Chests.PACK).these(ids).within(60), "for the cannon, into the backpack"); return R.RUN; }
                        if (chest != Long.MIN_VALUE || beside() != Long.MIN_VALUE) { if (chest == Long.MIN_VALUE) chest = beside(); detour = true; heldBefore = -1; if (P.dist(chest, b.me.x(), b.me.y(), b.me.z()) >= 24) chestAt = b.tick - 1000; phase = 4; return R.RUN; }
                    }
                }
                piled = -1;
                var e = make.poll();
                if (e == null) {
                    if (!cant.isEmpty()) { String t = "I could not make " + String.join(", ", cant); cant.clear(); b.event("cannon_cannot", t); tellCant(); }
                    phase = beside() == Long.MIN_VALUE ? 3 : 4; return R.RUN;
                }
                makingId = e.getKey(); making = Names.path(e.getKey()); ok = true; err = "";
                // the stonecutter in the backpack does the lot in one go, and right here
                Map<String, Integer> lack = Site.minus(left(), stock()); Object[] src = noCut.contains(e.getKey()) || !lack.containsKey(e.getKey()) ? null : PackCut.source(b, e.getKey(), left());
                if (src != null && (Integer) src[1] >= 8) { noCut.add(e.getKey()); int all = Math.min(lack.get(e.getKey()), (Integer) src[1]); b.push(new PackCut(b, (String) src[0], e.getKey(), all).within(60 + all / 40), "the building lacks it"); if (all < lack.get(e.getKey())) make.addLast(Map.entry(e.getKey(), Math.min(512, lack.get(e.getKey()) - all))); return R.RUN; }
                makeN = e.getValue(); maker = new Work.Get(b, Map.of(e.getKey(), b.owned(true).getOrDefault(e.getKey(), 0) + e.getValue()), true).indoors().leave(left()).just(e.getKey(), e.getValue()).least(e.getValue()).really(guess.getOrDefault(e.getKey(), 0)); guess.remove(e.getKey()); b.push(maker.within(600), "the building lacks it");
            }
            case 11 -> { if (reread.isEmpty()) { phase = 7; next = waited ? b.tick + 1200 : 0; waited = false; } else open(reread.poll()); }
            case 20, 21, 22, 23, 24 -> { return fresh(); }
            // it stood there and is gone, mostly by my own hand: one out of my bag or the store, or a new one, on the same spot
            case 60 -> {
                int x = P.x(b.cannonAt), y = P.y(b.cannonAt), z = P.z(b.cannonAt); backs++; phase = 61;
                if (!b.mem.known(x, y, z) || P.dist(b.cannonAt, b.me.x(), b.me.y(), b.me.z()) > 40) b.push(new Tasks.Goto(b, x, y, z, 4).within(400), "where the cannon stands");
            }
            case 61 -> {
                int x = P.x(b.cannonAt), y = P.y(b.cannonAt), z = P.z(b.cannonAt); Cells.Info i = b.mem.info(x, y, z);
                if (i.id.equals(Build.CANNON)) { cannon = b.cannonAt; backs = 0; phase = 0; return R.RUN; }
                if (!b.mem.known(x, y, z) || i.height > 0 || ++back > 5) { long was = b.cannonAt; b.cannonAt = Long.MIN_VALUE; if (i.height <= 0) b.cannonAt = was; backs = 3; phase = 0; return R.RUN; }
                if (b.bag.count(Build.CANNON) > 0) { b.push(new Tasks.Place(b, Build.CANNON, x, y, z, true).within(60), "the cannon back on its spot"); return R.RUN; }
                if (back > 2) return fail("the cannon at " + P.str(b.cannonAt) + " is gone and I get no other: " + err);
                b.say.accept("The cannon at " + P.str(b.cannonAt) + " is gone. I set another one there");
                b.push(new Work.Get(b, Map.of(Build.CANNON, 1), true).indoors().within(900), "another cannon");
            }
            // taken down and set up again: first what is in it, then the block, then all back in
            case 16 -> {
                if (outs++ > 3) return fail("I do not get the things out of the cannon. Break it and put it back yourself, then /bot cannon");
                if (b.bag.free() < 7) { b.push(outs < 2 ? new Tasks.Deposit(b, "junk", 0, null).within(120) : new Work.Stow(b).within(240), "room in the bag"); return R.RUN; }
                boolean[] all = {false};
                b.push(new Work.Visit(b, "emptying the cannon", cannon, 300, (m, o) -> {
                    if (b.tick < next) return R.RUN;
                    next = b.tick + 6 + b.rnd.nextInt(5);
                    if (m.own != 5) return R.DONE;
                    for (int i = 0; i < 5; i++) if (!m.slots.get(i).empty()) { b.me.click(i, 0, Avatar.Click.QUICK); return R.RUN; }
                    all[0] = true; phase = 17; back = 0; return R.DONE;
                }), "for the cannon");
            }
            case 17 -> {
                if (cell(cannon).id.equals(Build.CANNON)) {
                    if (++back > 4) return fail("I cannot break the cannon: " + err + (b.bag.count(Build.SCHEMATIC) > 0 ? ". The schematic is in my bag" : ""));
                    b.laid(P.x(cannon), P.y(cannon), P.z(cannon)); b.push(new Tasks.Mine(b, P.x(cannon), P.y(cannon), P.z(cannon)).within(60), "a fresh one goes there"); return R.RUN;
                }
                if (b.bag.count(Build.CANNON) == 0 && back < 10) { back += 3; b.push(new Tasks.Collect(b, i -> i.equals(Build.CANNON), 8, 12), "the cannon"); return R.RUN; }
                phase = 18; back = 0;
            }
            case 18 -> {
                if (cell(cannon).id.equals(Build.CANNON)) { phase = 19; back = 0; next = b.tick + 20; return R.RUN; }
                if (b.bag.count(Build.CANNON) == 0 && b.cannonAt == cannon) { replace(); return R.RUN; } // it is not in my bag: lost
                if (++back > 5) return fail("I cannot put the cannon back: " + err + ". It and the schematic are in my bag");
                b.push(new Tasks.Place(b, Build.CANNON, P.x(cannon), P.y(cannon), P.z(cannon), true).within(60), "on the same spot");
            }
            case 19 -> {
                if (b.tick < next) { b.rest(out); return R.RUN; }
                if (b.bag.count(Build.SCHEMATIC) == 0) { if (renew) { renew = false; phase = 1; looks = 0; return R.RUN; } afresh(); cured = false; return R.RUN; }
                if (++back > 4) return fail("the schematic does not go back into the cannon. It is in my bag" + (err.isEmpty() ? "" : ": " + err));
                boolean[] powdered = {false};
                b.push(new Work.Visit(b, "putting the schematic back", cannon, 300, (m, o) -> {
                    if (b.tick < next) return R.RUN;
                    next = b.tick + 6 + b.rnd.nextInt(5);
                    if (m.own != 5) return R.DONE;
                    if (!powdered[0] && m.slots.get(4).empty()) { powdered[0] = true; for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(Build.POWDER)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; } }
                    if (!m.slots.get(0).empty()) return R.DONE;
                    for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(Build.SCHEMATIC)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); next = b.tick + 24; return R.RUN; }
                    return R.DONE;
                }), "for the cannon");
            }
            // stuck: the schematic out, a second without it, and in again
            case 14 -> {
                if (b.bag.count(Build.SCHEMATIC) > 0 && outs > 0) { phase = 15; next = b.tick + 30 + b.rnd.nextInt(20); back = 0; return R.RUN; }
                // one more in my bag and I would mix them up, no room and it stays in: then the stop button has to do
                boolean only = b.bag.count(Build.SCHEMATIC) > 0 || b.bag.free() < 2 || outs++ >= 3; if (only) afresh();
                boolean[] stop = {true};
                b.push(new Work.Visit(b, "taking the schematic out for a moment", cannon, 300, (m, o) -> {
                    if (b.tick < next) return R.RUN;
                    next = b.tick + 6 + b.rnd.nextInt(5);
                    if (m.own != 5 || b.cannon.status() == null) return R.DONE;
                    if (stop[0]) { stop[0] = false; b.cannon.press("STOP", true); next = b.tick + 24; return R.RUN; }
                    // an empty one still lying in the way out keeps it from beginning afresh
                    if (!only) for (int i = 1; i >= 0; i--) if (!m.slots.get(i).empty()) { b.me.click(i, 0, Avatar.Click.QUICK); return R.RUN; }
                    return R.DONE;
                }), "for the cannon");
            }
            case 15 -> {
                if (b.tick < next) { b.rest(out); return R.RUN; }
                if (b.bag.count(Build.SCHEMATIC) == 0) { afresh(); return R.RUN; }
                if (++back > 4) return fail("the schematic does not go back into the cannon. It is in my bag" + (err.isEmpty() ? "" : ": " + err));
                b.push(new Work.Visit(b, "putting the schematic back", cannon, 300, (m, o) -> {
                    if (b.tick < next) return R.RUN;
                    next = b.tick + 6 + b.rnd.nextInt(5);
                    if (m.own != 5) return R.DONE;
                    if (!m.slots.get(0).empty()) return R.DONE;
                    for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals(Build.SCHEMATIC)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); next = b.tick + 24; return R.RUN; }
                    return R.DONE;
                }), "for the cannon");
            }
            case 10 -> {
                Map<String, Integer> now = new HashMap<>(); for (ItemView i : b.me.bag()) if (!i.empty()) now.merge(i.id, i.count, Integer::sum);
                now.forEach((k, v) -> { int d = v - before.getOrDefault(k, 0); if (d > 0 && fed.containsKey(k)) fed.merge(k, -Math.min(d, fed.get(k)), Integer::sum); });
                before.clear(); chestAt = b.tick; phase = 4; next = 0;
            }
            case 8 -> {
                phase = 7;
                if (last == null) { if (++fails > 5) return fail("I cannot open the cannon: " + err); next = b.tick + 100; return R.RUN; }
                fails = 0; return react(last);
            }
        }
        return R.RUN;
    }
    private boolean running; private final Map<String, Long> madeAt = new HashMap<>();
    private int outs, back, broke, stuckAt = -1; private boolean cured;
    /** It begins from the start: nothing shot yet, and somebody has to press play. */
    /** What the cannon lacked when I left it, or ""; and whether I came to an end at all or was only called away. */
    String waits = ""; boolean over;
    private int backs;
    /** Another one on the same spot, and then all from the beginning: a new one holds no schematic. */
    private void replace() { if (load == null && print != null) load = print.file(); cannon = Long.MIN_VALUE; print = null; last = null; renew = false; afresh(); b.nav.stop(); phase = 60; back = outs = 0; }
    private void afresh() { phase = 7; next = b.tick + 24; started = false; buttons = 3; wasPlaced = -1; again = 2; cured = true; }
    private boolean unread() {
        for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells.info(e.getIntValue()).is(Cells.CONTAINER)) { long p = Chests.canonical(b.mem, e.getLongKey()); if (P.dist(p, b.me.x(), b.me.y(), b.me.z()) <= 48 && !b.foreign(p) && b.chests.get(b.me.dimension(), p) == null) return true; }
        return false;
    }
    private final Map<String, Integer> madeFor = new HashMap<>();
    /** The cannon asks for it and my own count says it needs none more: so many are really wanted. */ private final Map<String, Integer> guess = new HashMap<>();
    private final Set<Long> seen = new HashSet<>(); private final Deque<Map.Entry<String, Integer>> make = new ArrayDeque<>(); private final List<String> cant = new ArrayList<>(); private String making = ""; private boolean counted, emptied; private int restarts; private int empty, jams, buttons, powder;
    private boolean other(int off) { return off > Math.max(8, loaded == null ? 8 : loaded.solid() / 20) && (total * 2 < off || off * 2 > loaded.solid()); }
    private R oldPlan(int off) {
        String f = plan == null ? "it" : plan.file(), t = "the cannon says it is finished, but it shot only " + total + " blocks, and of " + f + " I see " + off + " that are not there. I think it printed an older plan. Load " + f + " again, then it is read afresh";
        b.event("cannon_wrong_plan", t); return fail(t);
    }
    private R react(Cannon.Status s) {
        if (print == null && !started) return fail("there is no schematic in the cannon any more");
        if (s.percent() / 10 > percent / 10) { percent = s.percent(); if (percent > 0) b.say.accept("Cannon: " + percent + "% done"); }
        note = "keeping the cannon filled, " + s.placed() + "/" + Math.max(s.total(), s.placed()) + " blocks";
        if (s.total() > 0) total = s.total(); running = s.state().equals("RUNNING");
        if (s.placed() != wasPlaced) { int w = wasPlaced; wasPlaced = s.placed(); used(w, wasPlaced); progressAt = b.tick; again = 0; }
        next = 0;
        switch (Cannon.react(s, started)) {
            case DONE -> {
                int off = wrong(); // what it shot has to fit what I saw missing
                if (off > Math.max(8, loaded == null ? 8 : loaded.solid() / 20) && total * 2 < off) return oldPlan(off);
                phase = 43; return R.RUN; }
            case BROKEN -> { return fail(Cannon.explain(s.message())); }
            case CLOSER -> { if (saidAt == 0 || b.tick - saidAt > 6000) { saidAt = b.tick; b.say.accept("The cannon waits: the building site is too far away to be loaded. Somebody has to be near it"); } next = b.tick + 200; }
            case POWDER, FEED -> {
                String id = Cannon.react(s, started) == Cannon.Do.POWDER ? Build.POWDER : s.missing();
                // it lies in a chest of his and still it stands: am I wrong about the chests? A look into each, and play once more
                // it knows better than my reckoning what is left in there: none. With some at hand I just bring it, a look into each comes along with that
                if (lies(id) > 0 && !running && again == 0 && !id.equals(Build.POWDER) && chestAt < progressAt) for (long p : touching()) { Chests.Rec c = b.chests.get(b.me.dimension(), p); if (c != null) c.items.remove(id); }
                if (lies(id) > 0) {
                    // Create's own trap: it waited for a block, and the place was unloaded, the server started anew, or somebody set that block by hand. Now it
                    // searches for ever. The schematic out for a second and in again makes it begin afresh, and it passes by all that stands already
                    // even that changed nothing: the server does not turn this cannon any more, whatever is pressed. A fresh one on the same spot does
                    if (cured && s.placed() == stuckAt && broke++ < 2) {
                        cured = false; phase = 16; outs = 0;
                        b.say.accept("That did not help: the cannon does nothing at all any more. I break it and put it back on the same spot, what is built stays"); b.event("cannon_replaced", "stuck at " + s.placed()); return R.RUN;
                    }
                    if (again == 1 && restarts++ < 3) {
                        again++; phase = 14; outs = 0; stuckAt = s.placed();
                        b.say.accept("The cannon is stuck on " + Names.path(id).replace('_', ' ') + " though they are there. I take the schematic out and put it back, it skips what is built already"); return R.RUN;
                    }
                    if (++again % 4 != 0) { reread.clear(); reread.addAll(touching()); phase = 11; return R.RUN; }
                    if (told.add("stuck " + id)) b.say.accept("The cannon asks for " + Names.path(id).replace('_', ' ') + ", and they lie in the chest beside it, but it does not see them. What helps: take the schematic out, wait a moment, put it back, press play");
                    next = b.tick + 1200; return R.RUN;
                }
                if (stock().getOrDefault(id, 0) > 0) { urgent = id; phase = 4; told.remove(id); madeAt.remove(id); noCut.remove(id); return R.RUN; }
                // before I say there is none: the backpack is on my back, a look costs nothing
                if (b.me.hasPack() && b.tick - b.packSeen > 300 && packTry < b.tick) { packTry = b.tick + 300; next = 0; phase = 8; b.push(new Tasks.LookInPack(b).within(30), "is it in my backpack?"); return R.RUN; }
                // none of it lies about, but what it is made of may: a bagful, and of what else has run out a little
                if (s.placed() > madeFor.getOrDefault(id, Integer.MAX_VALUE)) madeAt.remove(id); // the last batch is built in: the next one
                if (b.recipes != null && !id.equals(Build.POWDER) && b.tick >= madeAt.getOrDefault(id, 0L)) {
                    Map<String, Integer> l = new HashMap<>(left()), st = stock(); make.clear(); cant.clear(); madeFor.put(id, s.placed());
                    // one kind of block and no other: the cannon itself says how many are to come
                    if (loaded != null && loaded.blocks.stream().map(q -> loaded.palette.get(q[3])).filter(q -> !Schem.air(q)).map(Schem::id).distinct().count() == 1 || l.size() == 1 && l.containsKey(id)) l.merge(id, s.total() - s.placed(), Math::max);
                    if (!l.containsKey(id)) guess.put(id, Math.max(1, s.missingCount())); else guess.remove(id);
                    make.add(Map.entry(id, Math.max(1, Math.min(l.getOrDefault(id, Math.max(16, s.missingCount())), 64 * Math.max(1, Math.min(27, b.bag.free() - 5))))));
                    l.entrySet().stream().filter(e -> !e.getKey().equals(id) && !e.getKey().equals(Build.POWDER) && st.getOrDefault(e.getKey(), 0) <= 0 && b.tick >= madeAt.getOrDefault(e.getKey(), 0L)).sorted((x, y) -> y.getValue() - x.getValue()).limit(3).forEach(e -> make.add(Map.entry(e.getKey(), Math.min(e.getValue(), 256))));
                    for (var e : make) madeAt.put(e.getKey(), b.tick + 6000);
                    urgent = id; phase = 13; return R.RUN;
                }
                if (told.add(id)) { String t = "the cannon needs " + Math.max(1, s.missingCount()) + " " + Names.path(id).replace('_', ' ') + " and there is none in your stores. Put some in, I look again every minute"; b.event("cannon_waiting", t); b.say.accept(t); }
                if (relay) waits = id; if (relay) return fail("it waits for " + Names.path(id).replace('_', ' '));
                // somebody may have put some there in the meantime
                next = b.tick + 1200; phase = 11; waited = true; reread.clear(); reread.addAll(touching());
                // and into the others I know near by. No search all round for new ones: that made me build a bridge and take his table down
                Set<Long> t = touching(); if (hub == Long.MIN_VALUE) for (Chests.Rec r : b.chests.all.values()) if (r.pos != Chests.PACK && r.dim.equals(b.me.dimension()) && !t.contains(r.pos) && !r.block.startsWith("lootr:") && P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) < 24 && Math.abs(P.y(r.pos) - b.me.y()) < 5 && !b.chests.closed.test(r)) reread.add(r.pos);
            }
            default -> {
                int way = runway(); boolean any = !Site.trip(left(), stock(), "", 1).isEmpty(); next = b.tick + 300;
                // a good load at a time, and before it runs dry
                if (any && b.tick - chestAt > 400 && (room() >= 8 || way < 600)) { next = 0; phase = 4; return R.RUN; }
                if (pace > 0 && way > 0 && b.cannon.silence() >= 0) next = b.tick + (int) Math.max(300, Math.min(1200, way * 0.6 / pace));
            }
        }
        return R.RUN;
    }
}
