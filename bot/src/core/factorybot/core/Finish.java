package factorybot.core;

import java.util.*;

/**
 * What a cannon leaves to do by hand once a building is printed: water into the wheels, a filter on a hopper, a machine that has to be set by a player.
 * The steps stand in steps.txt beside the schematics, one a line: "name pour water x y z", "name use item x y z face", "name place item x y z",
 * "name emitter item count more|less x y z" (a level emitter of Tom's storage), "name module id x y z rotation" (one of my machines that has been printed there), "name redo item x y z facing" (broken and placed again), "name break x y z", "name tell words for the player". Any of them may end in "from x y z": where to stand for it.
 */
final class Finish extends Task {
    private record Step(String kind, String item, int x, int y, int z, String face, int[] from, String line) {}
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

    private static Step parse(String l) {
        String[] q = l.trim().split("\\s+");
        int[] from = null;
        if (q.length > 4 && q[q.length - 4].equals("from")) { from = new int[] {n(q, q.length - 3), n(q, q.length - 2), n(q, q.length - 1)}; q = Arrays.copyOf(q, q.length - 4); }
        String k = q[0].toLowerCase(Locale.ROOT);
        return switch (k) {
            case "tell" -> new Step(k, "", 0, 0, 0, "", null, l.trim().substring(4).trim());
            case "break" -> new Step(k, "", n(q, 1), n(q, 2), n(q, 3), "", from, l);
            case "pour" -> new Step(k, q[1].contains("lava") ? "minecraft:lava_bucket" : "minecraft:water_bucket", n(q, 2), n(q, 3), n(q, 4), "", from, l);
            case "emitter" -> { if (!q[3].equals("more") && !q[3].equals("less") || n(q, 2) < 0) throw new IllegalArgumentException("more or less"); yield new Step(k, q[1].contains(":") ? q[1] : "minecraft:" + q[1], n(q, 4), n(q, 5), n(q, 6), q[2] + " " + q[3], from, l); }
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
        if (!b.mem.known(s.x, s.y, s.z)) return false;
        Cells.Info i = b.mem.info(s.x, s.y, s.z);
        return switch (s.kind) {
            case "pour" -> i.is(s.item.contains("lava") ? Cells.LAVA : Cells.WATER) && (i.prop("level").isEmpty() || i.prop("level").equals("0"));
            case "place" -> i.id.equals(s.item);
            case "break" -> clear(s.x, s.y, s.z);
            // what is planted stands on it; a filter cannot be seen, so that is remembered
            case "use" -> b.setByHand.contains(key(s)) || s.face.equals("up") && i.id.endsWith("farmland") && b.mem.known(s.x, s.y + 1, s.z) && !clear(s.x, s.y + 1, s.z);
            default -> b.setByHand.contains(key(s));
        };
    }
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
    private void next() { set = false; rounds = 0; at++; fetched = stage = 0; began = stood = false; ok = true; }
    private R miss(Step s, String t) { left.add(s.line + " (" + t + ")"); b.event("finish_left", s.line + ": " + t); next(); return R.RUN; }

    public R tick(Out out) {
        if (!read) {
            read = true;
            for (String l : b.cannon.steps(file)) try { steps.add(parse(l)); } catch (RuntimeException e) { left.add(l + " (I do not understand this line)"); }
            b.log("finish " + file + ": " + steps.size() + " steps");
        }
        if (at >= steps.size()) {
            String t = file + " is finished off, " + did + " of " + steps.size() + " steps by hand" + (left.isEmpty() ? "" : ". Left for you: " + String.join("; ", left));
            b.event("finish_done", t); b.say.accept(t);
            return done(t);
        }
        Step s = steps.get(at);
        note = "finishing " + file + ": " + s.line;
        if (s.kind.equals("tell")) { left.add(s.line); next(); return R.RUN; }
        if (!ok && began) return miss(s, why);
        if (stage == 0 && so(s)) { if (began) did++; next(); return R.RUN; }
        // done what can be done, and it is not to be seen whether it is so
        if (began && stage == 0) {
            String looks = b.mem.info(s.x, s.y, s.z).prop("facing");
            if (s.kind.equals("redo") && !s.face.isEmpty() && !looks.isEmpty() && !looks.equals(s.face)) return miss(s, "it looks " + looks);
            if (s.kind.equals("emitter") && !set) return miss(s, "it does not stay set");
            if (s.kind.equals("use") || s.kind.equals("redo") || s.kind.equals("emitter")) { b.setByHand.add(key(s)); did++; next(); return R.RUN; }
            return miss(s, "it did not turn out so");
        }
        if (!ok) return miss(s, why);
        // all the water on one way: as many buckets as I have
        if (!s.item.isEmpty() && b.bag.count(s.item) == 0 && !s.kind.equals("redo") && !s.kind.equals("module")) {
            if (fetched++ > 1) return miss(s, "no " + Names.path(s.item).replace('_', ' '));
            int n = 0;
            for (Step q : steps.subList(at, steps.size())) if (q.item.equals(s.item) && !so(q)) n++;
            if (s.kind.equals("pour")) n = Math.min(n, Math.max(1, b.owned(true).getOrDefault("minecraft:bucket", 0) + b.owned(true).getOrDefault(s.item, 0)));
            b.push(new Work.Get(b, Map.of(s.item, Math.min(n, 16)), true), "to finish " + file);
            return R.RUN;
        }
        if ((s.kind.equals("redo") || s.kind.equals("place")) && !s.face.isEmpty() && stage == 0) { String no = Tasks.Place.cannot(b, s.item, s.x, s.y, s.z, s.face); if (no != null) return miss(s, no + ". I left it as it is"); }
        if (s.from != null && !stood) { stood = true; b.push(new Tasks.Goto(b, s.from[0], s.from[1], s.from[2], 0.5), "where that is done from"); return R.RUN; }
        Stations.Module mod = null;
        if (s.kind.equals("module")) { for (Stations.Module k : b.stations.modules.values()) if (k.id.equalsIgnoreCase(s.item)) mod = k; if (mod == null) return miss(s, "I do not know that machine"); }
        began = true;
        switch (s.kind) {
            case "pour" -> b.push(new Work.Pour(b, s.item, s.x, s.y, s.z), "to finish " + file);
            case "use" -> b.push(new Work.UseOn(b, s.item, s.x, s.y, s.z, s.face, 1), "to finish " + file);
            case "place" -> b.push(new Tasks.Place(b, s.item, s.x, s.y, s.z, false).facing(s.face), "to finish " + file);
            case "module" -> b.push(new Work.MakeModule(b, mod, s.x, s.y, s.z, Math.floorMod(Integer.parseInt(s.face) / 90, 4)), "to finish " + file);
            case "emitter" -> emitter(s);
            case "break" -> { b.laid(s.x, s.y, s.z); b.push(new Tasks.Mine(b, s.x, s.y, s.z), "to finish " + file); }
            case "redo" -> {
                // what a cannon has put there belongs to nobody, and a claim lets it do nothing
                b.laid(s.x, s.y, s.z); // he wrote it down himself, so it may go
                if (stage == 0) { stage = 1; b.push(new Tasks.Collect(b, i -> i.equals(s.item), 6, 6).at_(P.pack(s.x, s.y, s.z)), "to set it by hand"); if (!clear(s.x, s.y, s.z)) b.push(new Tasks.Mine(b, s.x, s.y, s.z), "to set it by hand"); }
                else { stage = 0; b.push(new Tasks.Place(b, s.item, s.x, s.y, s.z, false).facing(s.face), "to set it by hand"); }
            }
        }
        return R.RUN;
    }
}
