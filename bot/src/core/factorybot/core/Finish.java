package factorybot.core;

import java.util.*;

/**
 * What a cannon leaves to do by hand once a building is printed: water into the wheels, a filter on a hopper, a machine that has to be set by a player.
 * The steps stand in steps.txt beside the schematics, one a line: "name pour water x y z", "name use item x y z face", "name place item x y z",
 * "name emitter item count more|less x y z" (a level emitter of Tom's storage), "name module id x y z rotation" (one of my machines that has been printed there), "name redo item x y z facing" (broken and placed again), "name break x y z", "name fill lava|water n x y z" (that many buckets into a basin, a drain or a cauldron), "name hang item x y z" (under the block above), "name throw item n x y z" (lets them fall there), "name wait block|lava|water x y z seconds" (until it is there), "name check product input x y z" (does it run? more of the product in the store after two minutes; if not, a stack of the input out of the store and in again, and then the cable at x y z set again), "name tell words for the player". Any of them may end in "from x y z": where to stand for it,
 * and before that in "if block x y z": only when that block is there.
 */
final class Finish extends Task {
    private record Step(String kind, String item, int x, int y, int z, String face, int[] from, String line) {}
    private final Map<Step, String[]> when = new IdentityHashMap<>();
    private final String file;
    private final List<Step> steps = new ArrayList<>();
    private final List<String> left = new ArrayList<>();
    private int at, did, fetched, stage;
    private boolean ok = true, read, began, stood;
    private String why = "";
    Finish(Brain b, String file) { super(b, "finish"); this.file = file; note = "finishing " + file; }
    public void childDone(Task c, boolean good) { ok = good; why = good ? "" : c.note; }

    static boolean has(Brain b, String file) { return b.cannon != null && file != null && !b.cannon.steps(file).isEmpty(); }
    static Task make(Brain b, Orders.Order o) { String w = o.s("what"); return new Finish(b, w == null || w.isEmpty() ? b.printed : w); }
    static String say(Brain b, Orders.Order o) {
        String w = o.s("what"); if (w == null || w.isEmpty()) w = b.printed;
        if (w.isEmpty()) return "I do not know of a print yet. Say which: /bot finish <name>";
        return has(b, w) ? null : "nothing is written down for " + w + " in steps.txt";
    }

    private Step parse(String whole) {
        String l = whole; String[] q = l.trim().split("\\s+");
        int[] from = null;
        if (q.length > 4 && q[q.length - 4].equals("from")) { from = new int[] {n(q, q.length - 3), n(q, q.length - 2), n(q, q.length - 1)}; q = Arrays.copyOf(q, q.length - 4); }
        String[] cond = null;
        if (q.length > 5 && q[q.length - 5].equals("if") && !q[0].equals("tell")) { cond = Arrays.copyOfRange(q, q.length - 4, q.length); n(cond, 1); n(cond, 2); n(cond, 3); q = Arrays.copyOf(q, q.length - 5); }
        Step s = parse(l, q, from); if (cond != null) when.put(s, cond); return s;
    }
    private static Step parse(String l, String[] q, int[] from) {
        String k = q[0].toLowerCase(Locale.ROOT);
        return switch (k) {
            case "tell" -> new Step(k, "", 0, 0, 0, "", null, l.trim().substring(4).trim());
            case "break" -> new Step(k, "", n(q, 1), n(q, 2), n(q, 3), "", from, l);
            case "pour" -> new Step(k, q[1].contains("lava") ? "minecraft:lava_bucket" : "minecraft:water_bucket", n(q, 2), n(q, 3), n(q, 4), "", from, l);
            case "fill" -> { if (n(q, 2) < 1) throw new IllegalArgumentException("how many"); yield new Step(k, q[1].contains("lava") ? "minecraft:lava_bucket" : "minecraft:water_bucket", n(q, 3), n(q, 4), n(q, 5), q[2], from, l); }
            case "emitter" -> { if (!q[3].equals("more") && !q[3].equals("less") || n(q, 2) < 0) throw new IllegalArgumentException("more or less"); yield new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], n(q, 4), n(q, 5), n(q, 6), q[2] + " " + q[3], from, l); }
            case "hang" -> new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], n(q, 2), n(q, 3), n(q, 4), "", from, l);
            case "throw" -> { if (n(q, 2) < 1) throw new IllegalArgumentException("how many"); yield new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], n(q, 3), n(q, 4), n(q, 5), q[2], from, l); }
            case "pause" -> new Step(k, "", 0, 0, 0, "" + n(q, 1), null, l);
            case "stock" -> new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], 0, 0, 0, "" + n(q, 2), null, l);
            case "sow" -> new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], n(q, 2), n(q, 3), n(q, 4), q.length > 6 ? n(q, 5) + " " + n(q, 6) : n(q, 2) + " " + n(q, 4), from, l);
            case "wait" -> new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], n(q, 2), n(q, 3), n(q, 4), q.length > 5 ? "" + n(q, 5) : "60", from, l);
            case "check" -> new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], q.length > 5 ? n(q, 3) : 0, q.length > 5 ? n(q, 4) : 0, q.length > 5 ? n(q, 5) : 0, q.length > 2 ? q[2].contains(":") ? q[2] : "minecraft:" + q[2] : "", null, l);
            case "module" -> new Step(k, q[1], n(q, 2), n(q, 3), n(q, 4), q.length > 5 ? "" + n(q, 5) : "0", from, l);
            case "use", "place", "redo" -> new Step(k, q[1].equals("hand") ? "" : q[1].contains(":") ? q[1] : "minecraft:" + q[1], n(q, 2), n(q, 3), n(q, 4), q.length > 5 ? q[5].toLowerCase(Locale.ROOT) : "", from, l);
            default -> throw new IllegalArgumentException("no such step");
        };
    }
    private static int n(String[] q, int i) { return Integer.parseInt(q[i]); }
    private boolean clear(int x, int y, int z) { return b.mem.info(x, y, z).is(Cells.AIR | Cells.REPLACEABLE) && !b.mem.info(x, y, z).is(Cells.WATER | Cells.LAVA); }
    private String key(Step s) { return file + "|" + s.line; }
    /** It is so already, as far as I have seen. */
    private boolean so(Step s) {
        if (s.kind.equals("module")) { for (Stations.Built q : b.stations.built) if (q.id.equalsIgnoreCase(s.item) && q.tested && q.trouble.isEmpty() && q.dim.equals(b.me.dimension()) && q.x == s.x && q.y == s.y && q.z == s.z) return true; return false; }
        if (s.kind.equals("pause")) return b.setByHand.contains(key(s));
        if (s.kind.equals("stock")) return stored(s.item) >= Integer.parseInt(s.face);
        if (s.kind.equals("break") && b.setByHand.contains(key(s))) return true;
        if (s.kind.equals("check") || !b.mem.known(s.x, s.y, s.z)) return false;
        Cells.Info i = b.mem.info(s.x, s.y, s.z);
        return switch (s.kind) {
            case "pour" -> i.is(s.item.contains("lava") ? Cells.LAVA : Cells.WATER) && (i.prop("level").isEmpty() || i.prop("level").equals("0"));
            case "place", "hang" -> i.id.equals(s.item);
            case "wait" -> there(s, i);
            case "sow" -> bare(s) == null;
            case "break" -> clear(s.x, s.y, s.z);
            // what is planted stands on it; a filter cannot be seen, so that is remembered
            case "use" -> b.setByHand.contains(key(s)) || s.face.equals("up") && i.id.endsWith("farmland") && b.mem.known(s.x, s.y + 1, s.z) && !clear(s.x, s.y + 1, s.z);
            case "fill" -> b.setByHand.contains(key(s)) || i.id.endsWith("_cauldron") && i.id.startsWith(s.item.contains("lava") ? "minecraft:lava" : "minecraft:water");
            default -> b.setByHand.contains(key(s));
        };
    }
    private static boolean there(Step s, Cells.Info i) { return s.item.equals("minecraft:lava") ? i.is(Cells.LAVA) : s.item.equals("minecraft:water") ? i.is(Cells.WATER) : i.id.equals(s.item); }
    /** The nearest tilled spot of the field with nothing on it yet; x y z is its one corner, one above the soil. */
    private int[] bare(Step s) {
        String[] e = s.face.split(" "); int x2 = Integer.parseInt(e[0]), z2 = Integer.parseInt(e[1]); int[] r = null; double d = 1e9;
        for (int x = Math.min(s.x, x2); x <= Math.max(s.x, x2); x++) for (int z = Math.min(s.z, z2); z <= Math.max(s.z, z2); z++) {
            if (skip.contains(P.pack(x, s.y, z)) || b.mem.known(x, s.y - 1, z) && !b.mem.info(x, s.y - 1, z).id.endsWith("farmland") || b.mem.known(x, s.y, z) && !b.mem.info(x, s.y, z).is(Cells.AIR)) continue;
            double q = P.dist(P.pack(x, s.y, z), b.me.x(), b.me.y(), b.me.z()); if (q < d) { d = q; r = new int[] {x, s.y, z}; }
        }
        return r;
    }
    private final Set<Long> skip = new HashSet<>(); private int[] sown; private final Set<Long> looked = new HashSet<>();
    private int had; private boolean counted;
    /** The terminal this castle keeps its store in. */
    private long terminal() { long r = Long.MIN_VALUE; double d = 1e9; for (Chests.Rec c : b.chests.all.values()) if (Terminal.is(c.block) && c.dim.equals(b.me.dimension())) { double q = P.dist(c.pos, b.me.x(), b.me.y(), b.me.z()); if (q < d) { d = q; r = c.pos; } } return r; }
    private int stored(String id) { Chests.Rec c = b.chests.get(b.me.dimension(), terminal()); return c == null ? 0 : c.items.getOrDefault(id, 0); }
    /** Does it run? Counted, waited, counted again, with two things tried in between. */
    private R check(Step s, Out out) {
        long t = terminal(); if (t == Long.MIN_VALUE) { left.add(s.line + " (no store terminal to count in)"); next(); return R.RUN; }
        if (b.tick < waitFor) { b.rest(out); return R.RUN; }
        if (!counted) { counted = true; seen = 0; b.push(new Work.Visit(b, "counting what the machine has made", t, 200, (m, o) -> { if (seen == 0) seen = b.tick + 30; if (b.tick < seen) return R.RUN; MenuView n = b.me.menu(); b.chests.record(b.me.dimension(), t, b.mem.info(P.x(t), P.y(t), P.z(t)).id, n != null ? n : m); return R.DONE; }), "does it run"); return R.RUN; }
        counted = false; String what = Names.path(s.item).replace('_', ' '); int now = stored(s.item);
        if (stage > 0 && now > had) { did++; b.log("check: " + what + " " + had + " -> " + now); ran = "It runs, " + what + " is coming in"; next(); return R.RUN; }
        if (stage == 0) { had = now; stage = 1; waitFor = b.tick + 2400; return R.RUN; }
        b.event("check", "no new " + what + " after try " + stage + ", " + now + " in the store");
        if (stage == 1) {
            stage = 2; int n = s.face.isEmpty() ? 0 : Math.min(64, stored(s.face));
            if (n > 0) { waitFor = b.tick + 1200; b.push(new Tasks.Deposit(b, s.face, n, t), "stirring the store"); b.push(new Tasks.Withdraw(b, s.face, n, t), "stirring the store"); return R.RUN; }
            if (!s.face.isEmpty()) return miss(s, "there is no " + Names.path(s.face).replace('_', ' ') + " in the store for it");
        }
        if (stage == 2 && !(s.x == 0 && s.y == 0 && s.z == 0) && b.mem.known(s.x, s.y, s.z) && !clear(s.x, s.y, s.z)) {
            stage = 3; waitFor = b.tick + 1800; String cable = b.mem.info(s.x, s.y, s.z).id; b.laid(s.x, s.y, s.z);
            b.push(new Tasks.Place(b, cable, s.x, s.y, s.z, false), "the joint again"); b.push(new Tasks.Collect(b, i -> i.equals(cable), 6, 6).at_(P.pack(s.x, s.y, s.z)), "the joint again"); b.push(new Tasks.Mine(b, s.x, s.y, s.z), "the joint again"); return R.RUN;
        }
        return miss(s, "no new " + what + " has come in. Look whether its wheel turns and where things lie still");
    }
    private long seen; private String ran = "";
    private boolean set; private int rounds;
    /** Opened, its filter, the number and the button set; opened once more to see whether it stays so. */
    private void emitter(Step s) {
        int want = Integer.parseInt(s.face.split(" ")[0]); boolean less = s.face.endsWith("less"); long pos = P.pack(s.x, s.y, s.z);
        set = false; stage = ++rounds < 4 ? 1 : 0; long[] t = {0}; int[] clicks = {0};
        b.push(new Work.Visit(b, "setting the level emitter", pos, 200, (m, o) -> {
            if (t[0] == 0) t[0] = b.tick + 12; // the server tells what it is set to
            if (b.tick < t[0]) return R.RUN;
            int[] is = b.me.emitter(); if (is == null) return R.DONE;
            boolean item = !m.slots.isEmpty() && m.slots.get(0).id.equals(s.item) && !m.slots.get(0).empty();
            if (item && is[0] == want && is[1] == (less ? 1 : 0) && m.carried.empty()) { if (clicks[0] == 0) { set = true; stage = 0; } return R.DONE; }
            t[0] = b.tick + 6;
            if (!m.carried.empty() && !m.carried.id.equals(s.item) || ++clicks[0] > 14) return R.DONE;
            // the item on the mouse, a click on the filter, and back where it came from: the filter takes nothing
            if (!item || !m.carried.empty()) {
                if (item) { for (int i = 0; i < 36; i++) if (m.mine[i] >= 0 && m.slots.get(m.mine[i]).empty()) { b.me.click(m.mine[i], 0, Avatar.Click.PICKUP); return R.RUN; } return R.DONE; }
                if (!m.carried.empty()) { b.me.click(0, 0, Avatar.Click.PICKUP); return R.RUN; }
                for (int i = 0; i < 36; i++) if (m.mine[i] >= 0 && m.slots.get(m.mine[i]).id.equals(s.item)) { b.me.click(m.mine[i], 0, Avatar.Click.PICKUP); return R.RUN; }
                return R.DONE;
            }
            if (!b.me.setEmitter(want, less)) return R.DONE;
            t[0] = b.tick + 20; clicks[0] = 15; return R.RUN;
        }), "to finish " + file);
    }
    private int sorted;
    /** Several of the same: first those that can hardly be got at, and of those the ones furthest in. What is in front would be in the way later. */
    private void arrange() {
        int e = at; while (e + 1 < steps.size() && steps.get(e + 1).kind.equals(steps.get(at).kind) && steps.get(e + 1).item.equals(steps.get(at).item) && steps.get(e + 1).face.equals(steps.get(at).face)) e++;
        sorted = e + 1; if (e == at || steps.get(at).item.endsWith("_cable")) return;
        List<Step> l = new ArrayList<>(steps.subList(at, e + 1)); Map<Step, Integer> room = new HashMap<>();
        for (Step s : l) { int n = 0; for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = -3; dy <= 1; dy++) if ((dx != 0 || dz != 0) && spot(s.x + dx, s.y + dy, s.z + dz) && Goal.open(b.mem, s.x + dx + 0.5, s.y + dy + 1.62, s.z + dz + 0.5, s.x + 0.5, s.y + 0.5, s.z + 0.5, s.x, s.y, s.z)) n++; room.put(s, n); }
        l.sort(Comparator.comparingInt((Step s) -> room.get(s) / 6).thenComparingDouble(s -> -P.dist(P.pack(s.x, s.y, s.z), b.me.x(), b.me.y(), b.me.z())));
        // a hanging or standing column grows from its root
        for (int i = 0; i < l.size(); i++) for (int k = i + 1; k < l.size(); k++) if (l.get(i).x == l.get(k).x && l.get(i).z == l.get(k).z && (s0(l.get(i)) ? l.get(k).y > l.get(i).y : l.get(k).y < l.get(i).y)) Collections.swap(l, i, k);
        for (int i = 0; i < l.size(); i++) steps.set(at + i, l.get(i));
    }
    private boolean s0(Step s) { return s.kind.equals("hang"); }
    private boolean spot(int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).height <= 0 && b.mem.info(x, y + 1, z).height <= 0 && b.mem.info(x, y - 1, z).height > 0 && Goal.Open.out(b.mem, x, y, z); }
    private int looks, given, before, full; private boolean filling; private long waitFor;
    /** Waiting until a basin has used up what is in it is no trouble. */
    public boolean patient() { return b.tick < waitFor; }
    private void next() { looks = given = full = 0; counted = false; seen = 0; filling = false; waitFor = 0; set = false; rounds = 0; at++; fetched = stage = 0; began = stood = false; ok = true; }
    private R miss(Step s, String t) { left.add(s.line + " (" + t + ")"); b.event("finish_left", s.line + ": " + t); next(); return R.RUN; }

    public R tick(Out out) {
        if (!read) {
            read = true;
            for (String l : b.cannon.steps(file)) try { steps.add(parse(l)); } catch (RuntimeException e) { left.add(l + " (I do not understand this line)"); }
            double[] me = {b.me.x(), b.me.y(), b.me.z()};
            for (int i = 0; i < steps.size(); i++) {
                Step a = steps.get(i); int e = i; while (e + 1 < steps.size() && steps.get(e + 1).kind.equals(a.kind) && steps.get(e + 1).item.equals(a.item)) e++;
                // the same thing again and again: from one to the one beside it
                if (a.kind.equals("pour")) for (int k = i; k < e; k++) {
                    int best = k; double bd = 1e18; for (int j = k; j <= e; j++) { Step q = steps.get(j); double d = Math.pow(q.x - me[0], 2) + 4 * Math.pow(q.y - me[1], 2) + Math.pow(q.z - me[2], 2); if (d < bd) { bd = d; best = j; } }
                    steps.add(k, steps.remove(best)); Step q = steps.get(k); me = new double[] {q.x, q.y, q.z};
                }
                i = e; Step l = steps.get(e); if (l.y != 0) me = new double[] {l.x, l.y, l.z};
            }
            b.log("finish " + file + ": " + steps.size() + " steps");
        }
        if (at >= steps.size()) {
            String t = file + " is finished off, " + did + " of " + steps.size() + " steps by hand" + (ran.isEmpty() ? "" : ". " + ran) + (left.isEmpty() ? "" : ". Left for you: " + String.join("; ", left));
            b.event("finish_done", t); b.say.accept(t);
            return done(t);
        }
        Step s = steps.get(at);
        note = "finishing " + file + ": " + s.line;
        if (at >= sorted && (s.kind.equals("hang") || s.kind.equals("place"))) { arrange(); return R.RUN; }
        if (s.kind.equals("tell")) { left.add(s.line); next(); return R.RUN; }
        if (s.kind.equals("check")) return check(s, out);
        if (s.kind.equals("pause")) {
            if (so(s)) { next(); return R.RUN; }
            if (!began) { began = true; waitFor = b.tick + Integer.parseInt(s.face) * 20L; }
            if (b.tick < waitFor) { b.rest(out); return R.RUN; }
            b.setByHand.add(key(s)); did++; next(); return R.RUN;
        }
        if (s.kind.equals("stock")) {
            int want = Integer.parseInt(s.face); if (so(s)) { if (began) did++; next(); return R.RUN; }
            if (!ok) return miss(s, why);
            long t = terminal(); if (t == Long.MIN_VALUE) return miss(s, "no store terminal to put it in");
            int lack = want - stored(s.item), have = b.bag.count(s.item); began = true;
            if (have >= lack || stage > 0 && have > 0) { if (++rounds > 4) return miss(s, "it does not get into the store"); stage = 0; b.push(new Tasks.Deposit(b, s.item, Math.min(have, lack), t), "the store is to hold it"); }
            else if (stage++ == 0) b.push(new Work.Get(b, Map.of(s.item, want), true), "the store is to hold it"); else return miss(s, "I do not get " + want + " of it");
            return R.RUN;
        }
        if (s.kind.equals("wait") && began) {
            if (b.mem.known(s.x, s.y, s.z) && there(s, b.mem.info(s.x, s.y, s.z))) { did++; next(); return R.RUN; }
            if (b.tick >= waitFor) return miss(s, "it did not come within " + s.face + " seconds");
            if ((b.tick - seen) % 200 == 199) b.push(new Tasks.Study(b, List.of(P.pack(s.x, s.y, s.z)), null, null, 40), "is it there"); else b.rest(out);
            return R.RUN;
        }
        if (filling) {
            filling = false; stage = 0; began = false;
            if (!ok) return miss(s, why + (given > 0 ? ", " + given + " are in" : ""));
            if (b.bag.count(s.item) < before) { given++; full = 0; fetched = 0; }
            else if (++full > 12) return miss(s, "it takes no more, " + given + " are in");
            else waitFor = b.tick + 200; // a basin takes the next one when the first is used up
        }
        if (s.kind.equals("sow") && began) {
            if (!ok && sown != null) skip.add(P.pack(sown[0], sown[1], sown[2]));
            ok = true; began = false; if (bare(s) == null) { if (skip.size() > given) return miss(s, why); did++; skip.clear(); next(); return R.RUN; }
        }
        if (!ok && began) return miss(s, why);
        if (stage == 0 && so(s)) { if (began) did++; next(); return R.RUN; }
        // done what can be done, and it is not to be seen whether it is so
        if (began && stage == 0) {
            String looks = b.mem.info(s.x, s.y, s.z).prop("facing");
            if ((s.kind.equals("redo") || s.kind.equals("place")) && !s.face.isEmpty() && !looks.isEmpty() && !looks.equals(s.face.split("/")[0])) return miss(s, "it looks " + looks);
            if (s.kind.equals("emitter") && !set) return miss(s, "it does not stay set");
            if (s.kind.equals("use") || s.kind.equals("redo") || s.kind.equals("emitter") || s.kind.equals("throw")) { b.setByHand.add(key(s)); did++; next(); return R.RUN; }
            return miss(s, "it did not turn out so");
        }
        if (!ok) return miss(s, why);
        String[] c = when.get(s);
        if (c != null && !began) {
            int cx = n(c, 1), cy = n(c, 2), cz = n(c, 3);
            if (!b.mem.known(cx, cy, cz) && looks++ < 1) { b.push(new Tasks.Study(b, List.of(P.pack(cx, cy, cz)), null, null, 60), "is it there"); return R.RUN; }
            looks = 0;
            if (!b.mem.info(cx, cy, cz).id.equals(c[0].contains(":") ? c[0] : "minecraft:" + c[0])) return miss(s, "no " + Names.path(c[0]).replace('_', ' ') + " at " + cx + " " + cy + " " + cz);
        }
        if (s.kind.equals("fill") && b.mem.known(s.x, s.y, s.z)) {
            String id = b.mem.info(s.x, s.y, s.z).id;
            // a tank of Create takes nothing from a player's hand: the bucket would be poured out beside it
            if (!id.matches("create:(basin|item_drain)|minecraft:cauldron")) { if (id.endsWith("_cauldron")) { did++; next(); return R.RUN; } return miss(s, Names.path(id).replace('_', ' ') + " takes nothing out of a bucket by hand" + (given > 0 ? ", " + given + " are in" : "")); }
            if (given >= Integer.parseInt(s.face)) { b.setByHand.add(key(s)); did++; next(); return R.RUN; }
            if (b.tick < waitFor) { b.rest(out); return R.RUN; }
        }
        // all the water on one way: as many buckets as I have
        if (!s.item.isEmpty() && b.bag.count(s.item) == 0 && !List.of("redo", "module", "wait").contains(s.kind)) {
            if (fetched++ > 1) return miss(s, "no " + Names.path(s.item).replace('_', ' '));
            int n = 0;
            for (Step q : steps.subList(at, steps.size())) if (q.item.equals(s.item) && !so(q)) n++;
            if (s.kind.equals("fill")) n += Integer.parseInt(s.face) - given - 1;
            if (s.kind.equals("pour") || s.kind.equals("fill")) n = Math.min(n, Math.max(1, b.owned(true).getOrDefault("minecraft:bucket", 0) + b.owned(true).getOrDefault(s.item, 0)));
            if (s.kind.equals("sow")) n = Math.max(1, Math.min(64, b.owned(true).getOrDefault(s.item, 0)));
            if (s.kind.equals("throw")) n = Math.max(1, Math.min(Integer.parseInt(s.face), b.owned(true).getOrDefault(s.item, 0)));
            b.push(new Work.Get(b, Map.of(s.item, Math.min(n, s.kind.equals("throw") || s.kind.equals("sow") ? 64 : 16)), true), "to finish " + file);
            return R.RUN;
        }
        if ((s.kind.equals("redo") || s.kind.equals("place")) && !s.face.isEmpty() && stage == 0) { String no = Tasks.Place.cannot(b, s.item, s.x, s.y, s.z, s.face); if (no != null) return miss(s, no + ". I left it as it is"); }
        if (s.from != null && !stood) { stood = true; b.push(new Tasks.Goto(b, s.from[0], s.from[1], s.from[2], 0.5), "where that is done from"); return R.RUN; }
        Stations.Module mod = null;
        if (s.kind.equals("module")) { for (Stations.Module k : b.stations.modules.values()) if (k.id.equalsIgnoreCase(s.item)) mod = k; if (mod == null) return miss(s, "I do not know that machine"); }
        began = true;
        switch (s.kind) {
            case "pour" -> {
                List<int[]> more = new ArrayList<>(); for (int k = at + 1; k < steps.size() && steps.get(k).kind.equals("pour") && steps.get(k).item.equals(s.item); k++) if (!so(steps.get(k)) && !when.containsKey(steps.get(k))) more.add(new int[] {steps.get(k).x, steps.get(k).y, steps.get(k).z});
                b.push(new Work.Pour(b, s.item, s.x, s.y, s.z).then(more), "to finish " + file);
            }
            case "use" -> b.push(new Work.UseOn(b, s.item, s.x, s.y, s.z, s.face, 1), "to finish " + file);
            case "place" -> b.push(new Tasks.Place(b, s.item, s.x, s.y, s.z, false).facing(s.face), "to finish " + file);
            case "module" -> b.push(new Work.MakeModule(b, mod, s.x, s.y, s.z, Math.floorMod(Integer.parseInt(s.face) / 90, 4)), "to finish " + file);
            case "fill" -> { stage = 1; filling = true; before = b.bag.count(s.item); b.push(new Work.UseOn(b, s.item, s.x, s.y, s.z, "", 1), "to finish " + file); }
            case "emitter" -> emitter(s);
            case "hang" -> b.push(new Tasks.Place(b, s.item, s.x, s.y, s.z, false).hanging(), "to finish " + file);
            case "sow" -> {
                sown = bare(s); if (sown == null) return R.RUN; boolean far = !b.mem.known(sown[0], sown[1] - 1, sown[2]); fetched = 0;
                if (far) { if (P.dist(P.pack(sown[0], sown[1], sown[2]), b.me.x(), b.me.y(), b.me.z()) > 9) b.push(new Tasks.Goto(b, sown[0], sown[1], sown[2], 5).within(120), "over to the field"); else { b.push(new Tasks.Study(b, List.of(P.pack(sown[0], sown[1] - 1, sown[2])), null, null, 40), "is it tilled"); if (!looked.add(P.pack(sown[0], sown[1], sown[2]))) { skip.add(P.pack(sown[0], sown[1], sown[2])); given++; } } }
                else { given++; b.push(new Tasks.Place(b, s.item, sown[0], sown[1], sown[2], true).within(30), "to finish " + file); }
            }
            case "wait" -> { waitFor = b.tick + Integer.parseInt(s.face) * 20L; seen = b.tick - 198; }
            case "throw" -> b.push(new Throw(b, s.item, Integer.parseInt(s.face), s.x, s.y, s.z), "to finish " + file);
            case "break" -> { for (Step q : steps.subList(at + 1, steps.size())) if (q.kind.equals("place") && q.x == s.x && q.y == s.y && q.z == s.z) b.setByHand.add(key(s)); b.laid(s.x, s.y, s.z); b.push(new Tasks.Mine(b, s.x, s.y, s.z), "to finish " + file); }
            case "redo" -> {
                // what a cannon has put there belongs to nobody, and a claim lets it do nothing
                b.laid(s.x, s.y, s.z); // he wrote it down himself, so it may go
                if (stage == 0) { stage = 1; b.push(new Tasks.Collect(b, i -> i.equals(s.item), 6, 6).at_(P.pack(s.x, s.y, s.z)), "to set it by hand"); if (!clear(s.x, s.y, s.z)) b.push(new Tasks.Mine(b, s.x, s.y, s.z), "to set it by hand"); }
                else { stage = 0; b.push(new Tasks.Place(b, s.item, s.x, s.y, s.z, false).facing(s.face), "to set it by hand"); }
            }
        }
        return R.RUN;
    }

    /** Lets so many of a thing fall into one spot. */
    private static final class Throw extends Task {
        private final String item; private final int n, x, y, z; private int thrown, tries, nudge; private long wait, since;
        Throw(Brain b, String item, int n, int x, int y, int z) { super(b, "throw"); this.item = item; this.n = n; this.x = x; this.y = y; this.z = z; note = n + " " + item + " to " + x + " " + y + " " + z; at(P.pack(x, y, z)); }
        /** Eggs and the like are thrown with the use key, and fly straight. */
        private boolean flies() { return item.matches("minecraft:(egg|snowball|experience_bottle)"); }
        private boolean sees(double ex, double ey, double ez) { double d = Math.sqrt(Math.pow(x + 0.5 - ex, 2) + Math.pow(y + 0.55 - ey, 2) + Math.pow(z + 0.5 - ez, 2)); return d < 3.6 && d > 0.9 && Goal.open(b.mem, ex, ey, ez, x + 0.5, y + 0.55, z + 0.5, x, y, z); }
        private R fling(Out out) {
            if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
            if (thrown >= n || b.bag.count(item) == 0) return thrown > 0 ? done(thrown + " " + item) : fail("I have no " + item);
            if (!sees(b.me.x(), b.me.eyeY(), b.me.z()) || !b.me.onGround()) {
                List<Goal> gs = new ArrayList<>(); for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 2; dy++) for (int dz = -3; dz <= 3; dz++) if ((dx != 0 || dz != 0) && sees(x + dx + 0.5, y + dy + 1.62, z + dz + 0.5) && b.mem.info(x + dx, y + dy, z + dz).height <= 0) gs.add(new Goal.At(x + dx, y + dy, z + dz));
                if (gs.isEmpty()) return fail("no view into " + x + " " + y + " " + z);
                Nav.State s = Tasks.walk(b, out, new Goal.Any(gs), new Nav.Style());
                if (s == Nav.State.MOVING) return R.RUN;
                // in the right cell but at its edge: to the middle of it
                double mx = P.floor(b.me.x()) + 0.5 - b.me.x(), mz = P.floor(b.me.z()) + 0.5 - b.me.z(); if (s == Nav.State.ARRIVED && Math.hypot(mx, mz) > 0.1 && ++nudge < 200) { out.move(b.me, mx, mz); out.sneak = true; return R.RUN; }
                b.nav.stop(); if (++tries > 20) return fail("I do not get near enough to " + x + " " + y + " " + z); return R.RUN;
            }
            b.nav.stop(); if (!b.bag.hold(i -> i.id.equals(item), i -> 0)) return R.RUN;
            out.lookAt(b.me, x + 0.5, y + 0.55, z + 0.5); out.precise = true;
            double[] v = Vision.dir(b.me.yaw(), b.me.pitch()); double ax = x + 0.5 - b.me.x(), ay = y + 0.55 - b.me.eyeY(), az = z + 0.5 - b.me.z(), l = Math.sqrt(ax * ax + ay * ay + az * az);
            Avatar.Cross c = b.me.cross(); boolean free = c == null || c.block() && !b.mem.info(c.x(), c.y(), c.z()).is(Cells.INTERACT | Cells.CONTAINER | Cells.MACHINE);
            if (b.tick >= wait && (v[0] * ax + v[1] * ay + v[2] * az) / l > 0.997) { if (!free) { if (++since > 60) return fail("something in there opens when I click"); return R.RUN; } out.useTap = true; thrown++; wait = b.tick + 6; }
            return R.RUN;
        }
        /** How far up or down to look so that it drops in, as things fly in this game. NaN: not from here. */
        private double pitch() {
            double d = Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()), from = b.me.eyeY() - 0.3; if (d > 3.5 || from < y + 0.9) return Double.NaN;
            double best = Double.NaN, off = 0.3;
            for (int p = 85; p >= -40; p -= 3) {
                double q = Math.toRadians(p), v = Math.cos(q) * 0.3, u = 0.1 - Math.sin(q) * 0.3, r = 0, h = from; boolean clear = true;
                for (int k = 0; k < 60 && h > y + 0.3; k++) { u -= 0.04; r += v; h += u; v *= 0.98; u *= 0.98; if (h < y + 1.1 && Math.abs(r - d) > 0.38) { clear = false; break; } }
                if (clear && Math.abs(r - d) < off) { off = Math.abs(r - d); best = p; }
            }
            return best;
        }
        public R tick(Out out) {
            MenuView m = b.me.menu();
            if (flies()) return fling(out);
            if (thrown >= n || b.bag.count(item) == 0) { if (m != null) { b.me.closeMenu(); return R.RUN; } return thrown > 0 ? done(thrown + " " + item) : fail("I have no " + item); }
            double aim = m == null ? pitch() : 0;
            if (m == null && Double.isNaN(aim)) {
                // right beside it, and when that is no good one step further off
                Nav.State s = Tasks.walk(b, out, tries % 2 == 0 ? new Goal.Any(List.of(new Goal.Near(x, y + 1, z, 1.1), new Goal.Near(x, y, z, 1.5), new Goal.Near(x, y + 1, z, 1.5))) : new Goal.Reach(x, y, z, 2.4, b.mem), new Nav.Style());
                if (s != Nav.State.MOVING) { b.nav.stop(); if (++tries > 40) return fail("I do not get near enough to " + x + " " + y + " " + z); } since = 0; return R.RUN;
            }
            if (m == null) { b.nav.stop(); double dx = x + 0.5 - b.me.x(), dz = z + 0.5 - b.me.z(); out.look = true; out.yaw = Math.toDegrees(Math.atan2(-dx, dz)); out.pitch = aim; out.precise = true; if (since == 0) since = b.tick; if (b.tick - since > 8 && Math.abs(b.me.pitch() - aim) < 3 && Math.abs(Head.wrap(b.me.yaw() - out.yaw)) < 3) { b.me.openInventory(); wait = b.tick + 7; since = b.tick + 20; } return R.RUN; }
            if (b.tick < wait) return R.RUN;
            for (int i = 0; i < 36; i++) { ItemView v = b.me.bag().get(i); if (!v.empty() && v.id.equals(item)) { b.me.click(m.mine[i], 0, Avatar.Click.THROW); thrown++; b.thrown.put(P.pack(x, y, z), b.tick + 6000); wait = b.tick + 3; return R.RUN; } }
            return R.RUN;
        }
    }
}
