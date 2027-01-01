package factorybot.core;

import com.google.gson.*;
import java.util.*;

/** What was in each container the last time the bot opened it. */
public final class Chests {
    public static final class Rec {
        /** Stacks to a slot, 1 for anything ordinary. */ public int deep = 1; /** With a stonecutter in it. */ public boolean cutter; /** With a crafting table in it. */ public boolean crafter; /** Tanks in the backpack: thousandths of a bucket of each fluid, and how much more goes in of it ("" for any). */ public final Map<String, Integer> tank = new TreeMap<>(), room = new TreeMap<>();
        public long pos;
        public String dim = "", block = "", title = "", when = "";
        public int slots, free;
        /** Stands beside a schematicannon: what is in it is for the building, nobody helps himself there unless he is told to. */
        public boolean supply;
        /** He said: never this one. */
        public boolean off;
        /** How often I stood there and never got it open, and when that was last (game time): each time I leave it alone for longer. */
        int missed; long missAt;
        boolean shut(long now, boolean home) { return missed > 0 && now - missAt < (home ? 4000 : 4000L * (long) Math.pow(6, Math.min(missed, 4) - 1)); }
        public final Map<String, Integer> items = new TreeMap<>();
        /** Tools in it with little life left: two of them make a good one. Known from the last look inside. */
        final Map<String, Integer> worn = new TreeMap<>();
    }
    public final Map<String, Rec> all = new LinkedHashMap<>();
    /** Only his own store counts, not every chest I ever looked into. How far one is from where I stand comes from {@link #way}. */
    public java.util.function.BooleanSupplier mineOnly = () -> false;
    private static final int STORE = 48;
    /** Not one to take from: he said so, or he keeps his things behind a terminal and this one stands somewhere else. */
    boolean outside(Rec r) {
        if (r.off) return true;
        if (r.pos == PACK || r.supply || terminal(r) || !mineOnly.getAsBoolean()) return false;
        boolean any = false, loot = r.block != null && r.block.startsWith("lootr:");
        for (Rec t : all.values()) if (terminal(t) && !t.off && t.dim.equals(r.dim) && !closed.test(t)) { any = true; if (!loot && P.dist(t.pos, P.x(r.pos), P.y(r.pos), P.z(r.pos)) <= STORE) return false; }
        // where I stand he can see what I open; a chest of loot is no store even there
        return any && (loot || way.applyAsDouble(r) > STORE);
    }
    public boolean dirty;
    /** Chests that belong to a machine: nothing is stored there. */
    public java.util.function.Predicate<Rec> machine = r -> false;

    /** Deep in a mine while I have nothing to dig with: not a place to fetch things from. */
    public java.util.function.Predicate<Rec> buried = r -> false;

    /** Far under the ground, and I am not near it. */
    public java.util.function.Predicate<Rec> deep = r -> false;
    /** Stone tools are made in a minute, nobody climbs down a mine for them. */
    /** How far off this chest is, and whether it stands at home: set by the brain. */
    public java.util.function.ToDoubleFunction<Rec> way = r -> 0;
    public java.util.function.Predicate<Rec> athome = r -> true;
    private static final java.util.regex.Pattern SMALL = java.util.regex.Pattern.compile("quark:[a-z_]+_chest|minecraft:(stick|.*_planks|.*_log|cobblestone|cobbled_deepslate|dirt|sand|gravel|torch|furnace|crafting_table|salmon|cod|beef|porkchop|mutton|chicken|rabbit|potato|egg|.*_seeds|string|flint|coal|charcoal|(?:stone|wooden)_(?:pickaxe|axe|shovel|sword|hoe)|andesite|granite|diorite|chest|bucket|bone|bone_meal|arrow|leather|feather)");
    private static final java.util.regex.Pattern PLAIN = java.util.regex.Pattern.compile(".*(raw_|_nugget|_ingot|cooked_|bread|baked_).*");
    /** Not worth the walk: two fish a hundred blocks away are no fish at all. */
    java.util.function.ToDoubleBiFunction<String, Integer> value = (id, n) -> 99;
    /** The player wants something built: what lies in his stores is fetched, however far that is. */
    java.util.function.BooleanSupplier ordered = () -> false;
    boolean notWorth(String id, Rec r) {
        if (r.pos == PACK || ordered.getAsBoolean()) return false;
        double d = way.applyAsDouble(r);
        if (d < 48) return false;
        int n = r.items.getOrDefault(id, 0);
        boolean home = athome.test(r);
        // he asked for something and it lies in his stores: that is what they are for, however far they are
        if (asked.getAsBoolean() && (home || terminal(r))) return false;
        if (!home && d > 60 && value.applyAsDouble(id, n) < d / 7) return true; // four hundred blocks for one shaft: no
        if (SMALL.matcher(id).matches()) return d > (home ? 90 : 36) + 2.0 * Math.min(n, 64);
        // three ingots make a new one: no expedition for it
        if (!home && id.matches("minecraft:(iron_[a-z]+|shield)") && d > 70 + 20.0 * Math.min(n, 4)) return true;
        return !home && PLAIN.matcher(id).matches() && d > 60 + 14.0 * Math.min(n, 64);
    }
    private boolean cheap(String id, Rec r) { return notWorth(id, r) || (id.startsWith("minecraft:stone_") || id.startsWith("minecraft:wooden_")) && id.matches(".*_(pickaxe|axe|shovel|sword|hoe)") && deep.test(r); }

    /** One of the barrels round the spot where I need not walk. */
    public java.util.function.Predicate<Rec> roomy = r -> false;
    /** For the menu, that shows all there is. */
    boolean showAll;
    /** His errand is on, not my own plan. */
    public java.util.function.BooleanSupplier asked = () -> false;
    /** On land of others. */
    public java.util.function.Predicate<Rec> closed = r -> false;

    /** Where the backpack on my back counts as standing: nowhere, it comes along. */
    public static final long PACK = P.pack(31000000, 0, 31000000);
    public static final String WORN = "sophisticatedbackpacks:worn";
    static String key(String dim, long pos) { return pos == PACK ? "worn" : dim + "|" + P.str(pos); }
    /** How many ordinary stacks one slot takes, as far as what lies in there shows it: a stack upgrade makes it 2, 4, 8 or 16. */
    static int deep(MenuView m) { int k = Math.max(1, m.deep); for (int i = 0; i < m.own; i++) { ItemView v = m.slots.get(i); if (v.max > 1) while (v.count > v.max * k && k < 1 << 20) k *= 2; } return k; }
    /** What I know to be in my backpack, or null. */
    public Rec pack() { return all.get("worn"); }

    /** Full buckets of it in the tank of my backpack, as far as I have seen. */
    int tank(String fluid) { Rec r = pack(); return r == null ? 0 : r.tank.getOrDefault(fluid, 0) / 1000; }
    /** "lava: 20 buckets in the backpack", or empty. */
    String tanks() { Rec r = pack(); StringJoiner j = new StringJoiner(", "); if (r != null) r.tank.forEach((k, v) -> { if (v >= 1000) j.add(k.replace('_', ' ') + ": " + v / 1000 + (v < 2000 ? " bucket" : " buckets") + " in the backpack"); }); return j.toString(); }
    Runnable sawPack = () -> { };
    public Rec record(String dim, long pos, String block, MenuView m) {
        Rec r = new Rec();
        r.pos = pos; r.dim = dim; r.block = pos == PACK ? WORN : block; r.title = m.title; r.slots = m.own; r.deep = m.pack ? deep(m) : 1; r.cutter = m.pack && m.cutIn >= 0; r.crafter = m.pack && m.grid >= 0;
        for (MenuView.Tank t : m.tanks) { if (!t.fluid().isEmpty()) r.tank.merge(t.fluid(), t.mb(), Integer::sum); r.room.merge(t.fluid(), t.cap() - t.mb(), Integer::sum); }
        r.when = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString();
        for (int i = 0; i < m.own; i++) {
            ItemView v = m.slots.get(i);
            if (v.empty()) r.free++; else { r.items.merge(v.id, v.count, Integer::sum); if (v.maxDamage > 0 && !v.enchanted && v.left() < v.maxDamage * 0.3) r.worn.merge(v.id, 1, Integer::sum); }
        }
        if (pos == PACK) sawPack.run();
        Rec o = all.put(key(dim, pos), r); if (o != null) { r.supply = o.supply; r.off = o.off; }
        dirty = true;
        return r;
    }
    /** One we put down ourselves this moment: no need to open it to know that it is empty. */
    public void fresh(String dim, long pos, String block, int slots) {
        Rec r = new Rec();
        r.pos = pos; r.dim = dim; r.block = block; r.slots = r.free = slots;
        r.when = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString();
        all.put(key(dim, pos), r);
        dirty = true;
    }
    public Rec get(String dim, long pos) { return all.get(key(dim, pos)); }
    public void forget(String dim, long pos) { if (all.remove(key(dim, pos)) != null) dirty = true; }
    static boolean terminal(Rec r) { return r.block != null && r.block.endsWith("_terminal"); }
    /** The store terminal nearest to there, or MIN_VALUE. */
    long terminalBy(String dim, double x, double y, double z, double r) { long best = Long.MIN_VALUE; double d = r; for (Rec t : all.values()) if (terminal(t) && t.dim.equals(dim) && !t.off && t.pos != PACK && !closed.test(t) && P.dist(t.pos, x, y, z) < d) { d = P.dist(t.pos, x, y, z); best = t.pos; } return best; }
    /** Everything in it is listed by a terminal close by as well: the same things, seen twice. */
    boolean twice(Rec r) {
        if (r.items.isEmpty()) return false;
        for (Rec t : all.values()) {
            if (t == r || !terminal(t) || !t.dim.equals(r.dim) || P.dist(t.pos, P.x(r.pos), P.y(r.pos), P.z(r.pos)) > 32 || closed.test(t)) continue;
            if (terminal(r) && t.items.equals(r.items) && t.pos > r.pos) continue; // of two alike one counts
            boolean in = true;
            for (var e : r.items.entrySet()) if (t.items.getOrDefault(e.getKey(), 0) < e.getValue()) { in = false; break; }
            if (in) return true;
        }
        return false;
    }
    public int total(String id, String dim) { int n = 0; for (Rec r : all.values()) if (r.dim.equals(dim) && r.items.containsKey(id) && !outside(r) && !closed.test(r) && !buried.test(r) && !cheap(id, r) && !twice(r)) n += r.items.getOrDefault(id, 0); return n; }
    public Map<String, Integer> totals(String dim) {
        Map<String, Integer> m = new TreeMap<>();
        for (Rec r : all.values()) if (r.dim.equals(dim) && !outside(r) && !closed.test(r) && !buried.test(r) && !twice(r)) r.items.forEach((k, v) -> { if (!cheap(k, r)) m.merge(k, v, Integer::sum); });
        return m;
    }
    int worn(String id, String dim) { int n = 0; for (Rec r : all.values()) if (r.dim.equals(dim) && athome.test(r) && !closed.test(r)) n = Math.max(n, r.worn.getOrDefault(id, 0)); return n; }
    /** The store that work in hand draws on. */
    java.util.function.LongPredicate first = p -> false;
    /** Nearest container known to hold the item. */
    public Rec with(String id, String dim, double x, double y, double z, Set<Long> skip) {
        Rec b = null;
        double bd = 1e9;
        for (Rec r : all.values()) {
            if (!r.dim.equals(dim) || !r.items.containsKey(id) || skip.contains(r.pos) || outside(r) || closed.test(r) || buried.test(r) || cheap(id, r)) continue;
            double d = r.pos == PACK ? -1 : P.dist(r.pos, x, y + (P.y(r.pos) - y) * -1.2, z);
            // the whole store behind one door comes before a handful in some chest: the one the cannon draws on always, any other when it is not far
            if (terminal(r) && r.pos != PACK) d = first.test(r.pos) ? -0.5 : d <= 64 ? d / 10 : d;
            if (d < bd) { bd = d; b = r; }
        }
        return b;
    }
    /** Where to put things: somewhere that already has them, else the nearest with room. */
    public Rec room(Collection<String> ids, String dim, double x, double y, double z, double r, Set<Long> skip) {
        Rec b = null;
        double bs = 1e9;
        for (Rec c : all.values()) {
            if (!c.dim.equals(dim) || c.free == 0 || c.block != null && c.block.startsWith("lootr:") || skip.contains(c.pos) || machine.test(c) || outside(c) || closed.test(c)) continue;
            double d = P.dist(c.pos, x, y + (P.y(c.pos) - y) * -1.2, z);
            if (d > r) continue;
            long same = ids.stream().filter(c.items::containsKey).count();
            double s = d - same * 12 - (d < 70 && roomy.test(c) ? 200 : 0);
            if (s < bs) { bs = s; b = c; }
        }
        return b;
    }
    public boolean hasSpaceNear(long p, double r, String dim) { return room(List.of(), dim, P.x(p), P.y(p), P.z(p), r, Set.of()) != null; }

    /** The other half of a double chest, or the same spot. The lower position stands for the pair. */
    public static long canonical(Remembered w, long p) {
        Cells.Info i = w.info(P.x(p), P.y(p), P.z(p));
        String t = i.prop("type"), f = i.prop("facing");
        if (!t.equals("left") && !t.equals("right") || f.isEmpty()) return p;
        int dx = 0, dz = 0;
        switch (f) { case "north" -> dx = 1; case "south" -> dx = -1; case "east" -> dz = 1; default -> dz = -1; }
        if (t.equals("right")) { dx = -dx; dz = -dz; }
        return Math.min(p, P.add(p, dx, 0, dz));
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (Rec r : all.values()) { if (machine.test(r)) continue;
            JsonObject c = new JsonObject();
            c.addProperty("dimension", r.dim);
            c.addProperty("x", P.x(r.pos)); c.addProperty("y", P.y(r.pos)); c.addProperty("z", P.z(r.pos));
            c.addProperty("block", r.block); c.addProperty("title", r.title);
            if (r.supply) c.addProperty("supply", true);
            if (r.off) c.addProperty("off", true);
            if (r.missed > 0) { c.addProperty("missed", r.missed); c.addProperty("miss_at", r.missAt); }
            c.addProperty("slots", r.slots); c.addProperty("free", r.free); c.addProperty("seen", r.when);
            JsonObject it = new JsonObject();
            r.items.forEach(it::addProperty);
            c.add("items", it);
            if (!r.tank.isEmpty()) { JsonObject k = new JsonObject(); r.tank.forEach(k::addProperty); c.add("tank", k); }
            if (!r.room.isEmpty()) { JsonObject k = new JsonObject(); r.room.forEach(k::addProperty); c.add("room", k); }
            a.add(c);
        }
        o.add("containers", a);
        return o;
    }
    public void fromJson(JsonObject o) {
        if (!o.has("containers")) return;
        for (JsonElement e : o.getAsJsonArray("containers")) {
            JsonObject c = e.getAsJsonObject();
            Rec r = new Rec();
            r.pos = P.pack(c.get("x").getAsInt(), c.get("y").getAsInt(), c.get("z").getAsInt());
            r.dim = c.get("dimension").getAsString();
            r.block = c.get("block").getAsString(); r.title = c.get("title").getAsString();
            r.slots = c.get("slots").getAsInt(); r.free = c.get("free").getAsInt(); r.when = c.get("seen").getAsString();
            r.supply = c.has("supply"); r.off = c.has("off");
            if (c.has("missed")) { r.missed = c.get("missed").getAsInt(); r.missAt = c.get("miss_at").getAsLong(); }
            if (c.has("tank")) c.getAsJsonObject("tank").entrySet().forEach(x -> r.tank.put(x.getKey(), x.getValue().getAsInt()));
            if (c.has("room")) c.getAsJsonObject("room").entrySet().forEach(x -> r.room.put(x.getKey(), x.getValue().getAsInt()));
            c.getAsJsonObject("items").entrySet().forEach(x -> r.items.put(x.getKey(), x.getValue().getAsInt()));
            all.put(key(r.dim, r.pos), r);
        }
    }
}
