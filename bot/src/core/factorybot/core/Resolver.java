package factorybot.core;

import java.util.*;

/**
 * Works out how to get things from what is owned, by hand, in a furnace, at a built station, or from the world.
 * It finds the cheapest derivation of every item with a shortest path search over recipes, so an item can only be
 * made from things that were settled before it: the plan can never go round in circles.
 */
public final class Resolver {
    public enum Kind { GATHER, HUNT, FILL, STRIP, APPLY, CRAFT, SMELT, SLICE, SAND, COMPOST, HANDMILL, CATCH, BENCH, STATION }
    public record In(List<String> any, double n) {}
    public static final class Way {
        public Kind kind; public String out, station = "", heat = "", recipe = "", word = "", block = "", dim = "";
        public double makes = 1, cost;
        public List<In> in = List.of();
        public Recipes.Grid grid;
        public Set<String> fluids = Set.of();
        /** Buckets of fluid for one run. */
        public double pour;
        /** What is mixed first in the same basin and used up from there. */
        public String first = "";
        /** For a sequence done by carrying: the station of every step, and what the step uses. */
        public List<String> chain = List.of();
        /** How many deployers of a line a whole round needs; 0 when it does not fit on one. */
        public int line;
        public List<int[]> steps = List.of();
        public int loops = 1;
        public String key() { return kind + "|" + out + "|" + recipe + "|" + word; }
        public String toString() { return kind + (station.isEmpty() ? "" : " " + station + (heat.isEmpty() ? "" : " " + heat)) + " " + out; }
    }
    public record Cook(List<String> in, String out) {}
    /** Which stations stand ready. */
    public interface Ready { boolean has(String station, String heat, Set<String> fluids); }
    public static final class World {
        /** Distance to the nearest one of the notable blocks that are remembered. */
        public Map<String, Double> near = Map.of();
        public Set<String> seen = Set.of(), banned = Set.of();
        public String dimension = "minecraft:overworld";
        /** Stonecutter, smithing table and Chipped tables may be used. */
        public boolean benches;
        /** The wood we hold is not to be had here: take what stands near by. */
        public boolean anyWood;
        public Ready stations = (s, h, f) -> false;
        /** Blocks a built generator turns out for free, once one of them is there to show it. */
        public Set<String> makes = Set.of();
        /** Things a farm turns out while I wait beside it. */
        public Set<String> slow = Set.of();
    }
    public static final class Act {
        public Way way; public int runs; public double amount;
        /** Item chosen for each input. */
        public final List<String> pick = new ArrayList<>();
        public Map<String, Integer> needs() { Map<String, Integer> m = new LinkedHashMap<>(); for (int i = 0; i < pick.size(); i++) m.merge(pick.get(i), (int) Math.ceil(way.in.get(i).n * runs - 1e-9), Integer::sum); return m; }
        public boolean raw() { return way.kind == Kind.GATHER || way.kind == Kind.HUNT; }
        public String toString() { return way.kind.name().toLowerCase(Locale.ROOT) + " " + (int) Math.ceil(amount) + " " + way.out + (way.station.isEmpty() ? "" : " at " + way.station); }
    }
    public static final class Plan {
        public final List<Act> acts = new ArrayList<>();
        /** Item to reason. */
        public final Map<String, String> impossible = new LinkedHashMap<>();
        public boolean ok() { return impossible.isEmpty(); }
    }

    // ---------------------------------------------------------------- where raw things come from

    private static final Map<String, Object[]> RAW = new HashMap<>();
    /** Grows only in some places, which may be very far away. */
    private static final Set<String> LOCAL = Set.of("bamboo", "kelp", "sugar_cane", "cactus", "pumpkin", "melon", "cocoa", "vine", "ice", "snow", "flax", "cobweb");
    private static void g(String item, String word, double cost) { RAW.put("minecraft:" + item, new Object[] {Kind.GATHER, word, cost}); }
    private static void h(String item, String types, double cost) { RAW.put("minecraft:" + item, new Object[] {Kind.HUNT, types, cost}); }
    static {
        g("cobblestone", "cobblestone", 0.5); g("dirt", "dirt", 0.5); g("sand", "sand", 1.6); g("red_sand", "red_sand", 4); g("gravel", "gravel", 1); g("clay_ball", "clay", 2); g("flint", "flint", 9);
        g("andesite", "minecraft:andesite", 1.2); g("diorite", "minecraft:diorite", 1.2); g("granite", "minecraft:granite", 1.2); g("tuff", "minecraft:tuff", 2.5); g("cobbled_deepslate", "deepslate", 2); g("calcite", "minecraft:calcite", 8); g("dripstone_block", "minecraft:dripstone_block", 6);
        g("coal", "minecraft:coal_ore", 2); g("raw_iron", "minecraft:iron_ore", 4); g("raw_copper", "minecraft:copper_ore", 2); g("raw_gold", "minecraft:gold_ore", 10); g("redstone", "minecraft:redstone_ore", 4); g("lapis_lazuli", "minecraft:lapis_ore", 5);
        g("diamond", "minecraft:diamond_ore", 45); g("emerald", "minecraft:emerald_ore", 90); g("obsidian", "minecraft:obsidian", 60);
        RAW.put("create:raw_zinc", new Object[] {Kind.GATHER, "create:zinc_ore", 5.0});
        g("wheat", "wheat", 3); g("carrot", "carrot", 4); g("potato", "potato", 4); g("beetroot", "beetroot", 4); g("sugar_cane", "minecraft:sugar_cane", 3); g("bamboo", "minecraft:bamboo", 24); g("cactus", "minecraft:cactus", 6); g("pumpkin", "minecraft:pumpkin", 6); g("melon", "minecraft:melon", 7); g("kelp", "minecraft:kelp", 6); g("vine", "minecraft:vine", 9); g("snowball", "minecraft:snow", 6); g("ice", "minecraft:ice", 9);
        h("beef", "cow,mooshroom", 3); h("leather", "cow,mooshroom", 6); h("porkchop", "pig", 3); h("mutton", "sheep", 3); h("white_wool", "sheep", 5); h("chicken", "chicken", 3); h("feather", "chicken", 5); h("rabbit_hide", "rabbit", 9);
        h("string", "spider", 12); h("spider_eye", "spider", 18); h("bone", "skeleton", 12); h("rotten_flesh", "zombie", 8); h("gunpowder", "creeper", 70); h("ink_sac", "squid", 14);
        for (String f : new String[] {"dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "oxeye_daisy", "cornflower", "lily_of_the_valley", "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "rose_bush", "lilac", "peony", "sunflower", "brown_mushroom", "red_mushroom", "sweet_berries"}) g(f, "minecraft:" + f, 7);
    }
    private static final Set<String> FAR = Set.of("aether", "betterend", "betternether", "eternalnether", "ends_delight", "cosmonautics", "rocketnautics_addon");
    static String elsewhere(String id, String dim) {
        int c = id.indexOf(':');
        String ns = id.substring(0, Math.max(0, c)), p = Names.path(id);
        if (FAR.contains(ns)) return dim.startsWith(ns) ? null : "is only found in the " + (ns.contains("nether") ? "Nether" : ns.contains("end") ? "End" : ns);
        if (ns.equals("minecraft") && (p.contains("nether") || p.contains("crimson") || p.contains("warped") || p.contains("quartz") || p.contains("glowstone") || p.contains("soul_") || p.contains("blackstone") || p.equals("basalt") || p.equals("magma_block") || p.equals("ancient_debris") || p.contains("shroomlight") || p.contains("weeping") || p.contains("twisting")))
            return dim.equals("minecraft:the_nether") ? null : "is only found in the Nether";
        if (ns.equals("minecraft") && (p.contains("chorus") || p.equals("end_stone") || p.contains("shulker"))) return dim.equals("minecraft:the_end") ? null : "is only found in the End";
        return null;
    }

    // ---------------------------------------------------------------- the search

    private final Map<String, Double> cost = new HashMap<>();
    private final Map<String, Way> best = new HashMap<>();
    private final Map<String, Integer> order = new HashMap<>();
    private final Map<List<String>, Integer> groupOf = new HashMap<>();
    private final List<String> groupPick = new ArrayList<>();
    private final Set<String> scarce = new HashSet<>();
    private final Recipes db;
    private final World w;
    private final boolean dream;

    /** Slow (up to a few tenths of a second): run it off the game thread. */
    public Resolver(Recipes db, World w, Map<String, Integer> own) { this(db, w, own, false); }
    private Resolver(Recipes db, World w, Map<String, Integer> own, boolean dream) { this.db = db; this.w = w; this.dream = dream; solve(own); }

    static List<In> group(List<List<String>> slots) {
        Map<List<String>, Double> m = new LinkedHashMap<>();
        for (List<String> s : slots) if (!s.isEmpty()) m.merge(s, 1.0, Double::sum);
        List<In> l = new ArrayList<>();
        m.forEach((k, v) -> l.add(new In(k, v)));
        return l;
    }
    /** Nobody digs up a beach to make tools of sandstone. */
    private static Recipes.Grid sane(Recipes.Grid g) {
        // another colour onto something coloured already eats what somebody has just made: red carpets went into yellow ones. White is for dyeing
        if (g.recipe().contains(":dye_") && !g.out().contains(":white_")) {
            List<List<String>> l = new ArrayList<>();
            for (List<String> s : g.slots()) { List<String> white = s.size() < 8 ? List.of() : s.stream().filter(q -> q.contains(":white_")).toList(); l.add(white.isEmpty() ? s : white); }
            g = new Recipes.Grid(g.recipe(), g.w(), g.h(), l, g.out(), g.count());
        }
        // planks from the Nether make another table and another chest in this pack
        if (g.out().matches("minecraft:(crafting_table|chest|barrel|ladder|bookshelf|composter|bowl)")) {
            List<List<String>> s = new ArrayList<>();
            for (List<String> o : g.slots()) { List<String> k = o.stream().filter(i -> !i.contains("crimson") && !i.contains("warped") && !i.startsWith("betternether:")).toList(); s.add(k.isEmpty() ? o : k); }
            return new Recipes.Grid(g.recipe(), g.w(), g.h(), s, g.out(), g.count());
        }
        if (!g.out().matches("minecraft:stone_(pickaxe|axe|sword|shovel|hoe)")) return g;
        List<List<String>> s = new ArrayList<>();
        for (List<String> o : g.slots()) { List<String> k = o.stream().filter(i -> !i.contains("sandstone")).toList(); s.add(k.isEmpty() ? o : k); }
        return new Recipes.Grid(g.recipe(), g.w(), g.h(), s, g.out(), g.count());
    }
    static Way craft(Recipes.Grid raw) { Recipes.Grid g = sane(raw); Way y = new Way(); y.kind = Kind.CRAFT; y.out = g.out(); y.makes = g.count(); y.recipe = g.recipe(); y.grid = g; y.in = group(g.slots()); y.cost = g.small() ? 0.15 : 0.25; return y; }

    /** Things that lie about pressed into blocks: hay for wheat, blocks of iron. By what comes out. */
    private Map<String, List<Way>> packed() { return packed(db); }
    static Map<String, List<Way>> packed(Recipes db) {
        if (db.pack == null) return Map.of();
        if (db.pack.unpack != null) return db.pack.unpack;
        Map<String, Set<String>> press = new HashMap<>();
        for (Way y : db.pack.ways) if (y.kind == Kind.CRAFT && y.in.size() == 1 && y.in.get(0).n >= 4 && y.makes == 1) for (String o : y.in.get(0).any) press.computeIfAbsent(o, k -> new HashSet<>()).add(y.out);
        Map<String, List<Way>> m = new HashMap<>();
        for (Way y : db.pack.ways) if (y.kind == Kind.CRAFT && y.makes >= 4 && y.in.size() == 1 && y.in.get(0).n == 1 && y.in.get(0).any.size() == 1 && press.getOrDefault(y.out, Set.of()).contains(y.in.get(0).any.get(0))) m.computeIfAbsent(y.out, k -> new ArrayList<>()).add(y);
        return db.pack.unpack = m;
    }
    /** Ingots into nuggets and back again, blocks taken apart: not by this short cut. */
    private static boolean press(String in, String out) { return in.endsWith("_block") || out.endsWith("_block") && !out.contains("hay") || in.endsWith("_nugget") || out.endsWith("_nugget"); }
    private List<Way> crafts(String id) {
        if (db.pack == null) return List.of();
        if (db.pack.crafts == null) { Map<String, List<Way>> m = new HashMap<>(); for (Way y : db.pack.ways) if (y.kind == Kind.CRAFT) m.computeIfAbsent(y.out, k -> new ArrayList<>()).add(y); db.pack.crafts = m; }
        return db.pack.crafts.getOrDefault(id, List.of());
    }
    private boolean linked(Way y) { if (y.line > 0 && w.stations.has("LINE", "", Set.of())) return true; for (String s : y.chain) if (!w.stations.has(s.startsWith("SPOUT") ? "SPOUT" : s, "", s.startsWith("SPOUT") ? Set.of("fluid:minecraft:" + s.substring(6)) : Set.of())) return false; return true; }
    private List<Way> ways(Map<String, Integer> own) {
        List<Way> l = new ArrayList<>();
        if (db.pack != null) {
            if (db.book != null) db.pack.fit(db.book.all());
            for (Way y : db.pack.ways) {
                if (w.banned.contains(y.key()) && !(dream && y.kind == Kind.STATION)) continue;
                if (!Pack.here(y.dim, w.dimension)) continue;
                if (y.kind == Kind.STATION) {
                    boolean up = y.chain.isEmpty() ? w.stations.has(y.station, y.heat, y.fluids) : linked(y);
                    if (!up && !dream) continue;
                    y = Pack.copy(y);
                    y.cost = up ? 0.4 : 500;
                } else if (y.kind == Kind.BENCH) {
                    if (!w.benches) continue;
                    // a bench that stands somewhere we know needs no making
                    boolean known = false;
                    for (String q : Bench.blocks(y.station)) known |= w.seen.contains(q);
                    if (known) { y = Pack.copy(y); y.in = y.in.subList(0, y.in.size() - 1); }
                } else if (y.kind == Kind.GATHER && (w.seen.contains(y.block) || w.seen.contains(y.block.replace("minecraft:", "minecraft:deepslate_").replace("create:", "create:deepslate_")))) { y = Pack.copy(y); y.cost *= 0.3 + Math.min(2, w.near.getOrDefault(y.block, 15.0) / 90); }
                else if (y.kind == Kind.HUNT && Arrays.stream(y.word.split(",")).allMatch(Threats::monster)) { y = Pack.copy(y); y.cost *= 3; } // a night of waiting, and then they may not come
                else if (y.kind == Kind.GATHER) { y = Pack.copy(y); y.cost *= 2; if (LOCAL.contains(Names.path(y.block))) y.cost = Math.max(y.block.endsWith("flax") || y.block.endsWith("cobweb") ? 80 : 12, y.cost); } // it has to be found first
                // wood of a kind we already hold decides what kind of planks everything is made of
                if (y.kind == Kind.GATHER && Names.isLog(y.out) && own.getOrDefault(y.out, 0) >= 2 && !w.anyWood) { y = Pack.copy(y); y.cost *= 0.05; }
                // what I hold a good deal of already, loose or pressed, need not be looked for
                if (y.kind == Kind.GATHER && !Names.isLog(y.out)) {
                    double held = own.getOrDefault(y.out, 0);
                    for (Way u : packed().getOrDefault(y.out, List.of())) held += own.getOrDefault(u.in.get(0).any.get(0), 0) * u.makes;
                    if (held >= 9) { y = Pack.copy(y); y.cost *= 0.08; }
                }
                l.add(y);
            }
            for (String m : w.slow) { Way y = new Way(); y.kind = Kind.STATION; y.station = "FARM"; y.out = m; y.recipe = "generator"; y.cost = 18; if (!w.banned.contains(y.key())) l.add(y); }
            for (String m : w.makes) { Way y = new Way(); y.kind = Kind.STATION; y.station = "STONE"; y.out = m; y.recipe = "generator"; y.cost = 0.01; if (!w.banned.contains(y.key())) l.add(y); }
            if (db.book != null) {
                boolean known = false;
                for (String q : Bench.CHIPPED) known |= w.seen.contains(q);
                if (w.benches) for (List<String> g : db.book.chipped()) {
                    List<In> in = known ? List.of(new In(g, 1)) : List.of(new In(g, 1), new In(Bench.CHIPPED, 0.02));
                    for (String x : g) { Way y = new Way(); y.kind = Kind.BENCH; y.station = Bench.CHIP; y.out = x; y.recipe = "chipped"; y.cost = 0.6; y.in = in; if (!w.banned.contains(y.key())) l.add(y); }
                }
            }
            // the game itself knows a few recipes the file could not express, like the plain chest
            if (db.book != null) for (Recipes.Grid gr : db.book.all()) if (!db.pack.ids.contains(gr.recipe())) { Way y = craft(gr); if (!w.banned.contains(y.key())) l.add(y); }
            return l;
        }
        Map<String, Recipes.Route> rs = db.routes;
        for (Recipes.Route r : rs.values()) {
            if (r.id.startsWith("fluid:") || r.id.startsWith("vein:")) continue;
            if (r.grid != null) l.add(craft(r.grid));
            else if (r.station.equals("SMELT") && r.inputs.size() == 1) { Way y = new Way(); y.kind = Kind.SMELT; y.out = r.id; y.recipe = r.recipe; y.makes = 1; y.in = List.of(new In(List.of(r.inputs.keySet().iterator().next()), 1)); y.cost = 0.6; l.add(y); }
            if (r.station.equals("SMELT") && r.inputs.size() == 1 && (w.stations.has("SMELT", "", Set.of()))) { Way y = new Way(); y.kind = Kind.STATION; y.station = "SMELT"; y.out = r.id; y.recipe = r.recipe; y.in = List.of(new In(List.of(r.inputs.keySet().iterator().next()), 1)); y.cost = 0.2; l.add(y); }
            if (!r.station.equals("SMELT") && r.grid == null && !r.inputs.isEmpty() && !r.station.isEmpty() && !r.station.equals("CRAFT") && !r.station.equals("DRILL") && !r.station.startsWith("BOT_")) {
                Way y = new Way();
                y.kind = Kind.STATION; y.out = r.id; y.station = r.station; y.heat = r.heat; y.recipe = r.recipe; y.makes = r.makes;
                List<In> in = new ArrayList<>(); Set<String> fl = new TreeSet<>();
                r.inputs.forEach((k, v) -> { if (k.startsWith("fluid:")) fl.add(k); else in.add(new In(List.of(k), v)); });
                y.in = in; y.fluids = fl;
                boolean up = w.stations.has(y.station, y.heat, fl);
                if (up || dream) { y.cost = up ? 0.4 : 500; l.add(y); }
                // casings: Create also lets a player click the plate onto a stripped log
                if (r.station.equals("DEPLOY") && Names.path(r.id).endsWith("_casing") && in.size() == 2) {
                    String log = null, use = null;
                    for (In i : in) if (Names.path(i.any.get(0)).startsWith("stripped_")) log = i.any.get(0); else use = i.any.get(0);
                    if (log != null && use != null) { Way a = new Way(); a.kind = Kind.APPLY; a.out = r.id; a.recipe = r.recipe; a.cost = 1; a.in = List.of(new In(List.of(log), 1), new In(List.of(use), 1)); l.add(a); }
                }
            }
            String p = Names.path(r.id);
            if (p.startsWith("stripped_")) { String base = r.id.replace("stripped_", ""); if (rs.containsKey(base)) { Way y = new Way(); y.kind = Kind.STRIP; y.out = r.id; y.cost = 0.6; y.in = List.of(new In(List.of(base), 1)); l.add(y); } }
            source(r, l);
        }
        for (Object[] x : new Object[][] {{"stone", "cobblestone"}, {"smooth_stone", "stone"}, {"glass", "sand"}, {"charcoal", "oak_log"}, {"iron_ingot", "raw_iron"}, {"copper_ingot", "raw_copper"}, {"gold_ingot", "raw_gold"}, {"brick", "clay_ball"}, {"deepslate", "cobbled_deepslate"}, {"cooked_beef", "beef"}, {"cooked_porkchop", "porkchop"}, {"cooked_mutton", "mutton"}, {"cooked_chicken", "chicken"}, {"green_dye", "cactus"}, {"dried_kelp", "kelp"}}) l.add(cook(List.of("minecraft:" + x[1]), "minecraft:" + x[0]));
        l.add(fill("minecraft:water_bucket", "water", 2)); l.add(fill("minecraft:lava_bucket", "lava", 14));
        if (db.book != null) {
            for (Recipes.Grid gr : db.book.all()) l.add(craft(gr));
            for (Cook c : db.book.smelting()) l.add(cook(c.in, c.out));
        }
        l.removeIf(y -> w.banned.contains(y.key()));
        return l;
    }
    private static Way cook(List<String> in, String out) { Way y = new Way(); y.kind = Kind.SMELT; y.out = out; y.cost = 0.6; y.in = List.of(new In(in, 1)); y.recipe = "smelting"; return y; }
    private static Way fill(String out, String what, double c) { Way y = new Way(); y.kind = Kind.FILL; y.out = out; y.word = what; y.cost = c; y.in = List.of(new In(List.of("minecraft:bucket"), 1)); return y; }
    private void source(Recipes.Route r, List<Way> l) {
        String id = r.id;
        if (elsewhere(id, w.dimension) != null) return;
        Way y = new Way();
        y.out = id;
        Object[] raw = RAW.get(id);
        if (raw != null) { y.kind = (Kind) raw[0]; y.word = (String) raw[1]; y.cost = (Double) raw[2]; }
        else if (Names.isLog(id) && r.source.equals("TREE")) { y.kind = Kind.GATHER; y.word = id; y.cost = 3; }
        else if (Set.of("stone", "grass_block", "deepslate", "mycelium", "podzol", "clay", "snow", "farmland", "glowstone", "melon").contains(Names.path(id)) || id.endsWith("_ore")) return; // these drop something else
        else if (Set.of("MINE", "DIG", "TREE", "CROP", "STONE").contains(r.source) && !Names.path(id).matches(".*(coral|sculk|head|skull|_bucket|spawn|leaves|budding|infested|anvil).*")) { y.kind = Kind.GATHER; y.word = id; y.cost = 14; }
        else return;
        // things we have already seen are worth much more than things we would have to look for
        String block = y.word.contains(":") ? y.word : "minecraft:" + y.word;
        if (y.kind == Kind.GATHER && (w.seen.contains(block) || w.seen.contains(block.replace("minecraft:", "minecraft:deepslate_")))) y.cost *= 0.4;
        l.add(y);
    }

    private record Open(double c, String id, Way way) {}
    private void solve(Map<String, Integer> own) {
        List<Way> ways = ways(own);
        Map<String, List<Integer>> groupsWith = new HashMap<>();
        List<List<int[]>> uses = new ArrayList<>();
        int[] wait = new int[ways.size()];
        double[] acc = new double[ways.size()];
        PriorityQueue<Open> q = new PriorityQueue<>(Comparator.comparingDouble(Open::c).thenComparing(Open::id));
        for (int i = 0; i < ways.size(); i++) {
            Way y = ways.get(i);
            wait[i] = y.in.size();
            acc[i] = y.cost;
            if (wait[i] == 0) { q.add(new Open(y.cost / Math.max(0.001, y.makes), y.out, y)); continue; }
            for (int s = 0; s < y.in.size(); s++) {
                List<String> any = y.in.get(s).any;
                Integer gr = groupOf.get(any);
                if (gr == null) {
                    gr = groupPick.size();
                    groupOf.put(any, gr);
                    groupPick.add(null);
                    uses.add(new ArrayList<>());
                    for (String o : any) groupsWith.computeIfAbsent(o, k -> new ArrayList<>()).add(gr);
                }
                uses.get(gr).add(new int[] {i, s});
            }
        }
        boolean lent = false;
        // of several things that would do, one that only has to be picked up comes before one that has to be made
        Set<String> plain = new HashSet<>(), here = new HashSet<>();
        for (Way y : ways) if (y.kind == Kind.GATHER) { plain.add(y.out); String k = y.block.isEmpty() ? y.word.contains(":") ? y.word : "minecraft:" + y.word : y.block; if (w.seen.contains(k) || w.seen.contains(k.replace("minecraft:", "minecraft:deepslate_"))) here.add(y.out); }
        List<List<String>> members = new ArrayList<>(Collections.nCopies(groupPick.size(), null));
        groupOf.forEach((k, v) -> { if (v < members.size()) members.set(v, k); });
        List<Open> put = new ArrayList<>();
        Set<String> late = new HashSet<>();
        while (true) {
            Open o = q.poll();
            if (o == null && !put.isEmpty()) {
                o = put.remove(0);
                late.add(o.id);
                cost.remove(o.id);
            }
            if (o == null) {
                if (lent) break;
                lent = true;
                // owned things nobody can make more of may still be spent
                for (var e : own.entrySet()) if (e.getValue() > 0 && !cost.containsKey(e.getKey())) { scarce.add(e.getKey()); q.add(new Open(200, e.getKey(), null)); }
                continue;
            }
            if (cost.containsKey(o.id)) {
                // some of it lies here, but not enough, and what it is made of is only lent as well: cracked bricks out of bricks. It can be made after all
                if (o.way != null && scarce.contains(o.id) && !best.containsKey(o.id) && !leads(o.way, o.id, new HashSet<>())) { best.put(o.id, o.way); scarce.remove(o.id); order.put(o.id, order.size()); }
                continue;
            }
            cost.put(o.id, o.c);
            if (o.way != null) best.put(o.id, o.way);
            if (!order.containsKey(o.id)) order.put(o.id, order.size());
            String id0 = o.id;
            for (int gr : groupsWith.getOrDefault(o.id, List.of())) {
                if (groupPick.get(gr) != null) continue;
                if (o.way != null && (o.way.kind == Kind.CRAFT || o.way.kind == Kind.SMELT) && !late.contains(o.id) && own.getOrDefault(o.id, 0) == 0 && members.get(gr) != null && members.get(gr).stream().anyMatch((o.way.kind == Kind.CRAFT ? plain : here)::contains)) { if (put.stream().noneMatch(x -> x.id.equals(id0))) put.add(o); continue; }
                groupPick.set(gr, o.id);
                for (int[] u : uses.get(gr)) {
                    Way y = ways.get(u[0]);
                    acc[u[0]] += o.c * y.in.get(u[1]).n;
                    if (--wait[u[0]] == 0 && (!cost.containsKey(y.out) || scarce.contains(y.out))) q.add(new Open(acc[u[0]] / Math.max(0.001, y.makes), y.out, y));
                }
            }
        }
    }

    /** Whether making it this way would in the end take the thing itself. */
    private boolean leads(Way y, String id, Set<String> seen) {
        for (In in : y.in) {
            Integer g = groupOf.get(in.any); String k = g == null ? null : groupPick.get(g);
            if (k == null || k.equals(id)) return true;
            Way z = best.get(k); if (z != null && seen.add(k) && leads(z, id, seen)) return true;
        }
        return false;
    }
    public double cost(String id) { return cost.getOrDefault(id, Double.POSITIVE_INFINITY); }
    public Way way(String id) { return best.get(id); }

    /** Everything to do, raw things first, each item once however many recipes want it. */
    public Plan plan(Map<String, Integer> want, Map<String, Integer> own) { return plan(want, own, true); }
    private Plan plan(Map<String, Integer> want, Map<String, Integer> own, boolean explain) {
        Plan p = new Plan();
        Map<String, Integer> have = new HashMap<>(own);
        Map<String, Double> need = new HashMap<>();
        PriorityQueue<String> q = new PriorityQueue<>(Comparator.comparingInt((String s) -> -order.getOrDefault(s, -1)).thenComparing(Comparator.naturalOrder()));
        for (var e : want.entrySet()) if (e.getValue() > 0) { need.merge(e.getKey(), (double) e.getValue(), Double::sum); if (!q.contains(e.getKey())) q.add(e.getKey()); }
        int smelts = 0;
        while (!q.isEmpty()) {
            String id = q.poll();
            double n = need.remove(id);
            int take = (int) Math.min(Math.ceil(n - 1e-9), have.getOrDefault(id, 0));
            if (take > 0) { have.merge(id, -take, Integer::sum); n -= take; }
            if (n <= 1e-9) continue;
            Way y = best.get(id);
            for (Way u : packed().getOrDefault(id, List.of())) {
                String block = u.in.get(0).any.get(0);
                int free = have.getOrDefault(block, 0) - (int) Math.ceil(need.getOrDefault(block, 0.0));
                if (n <= 1e-9 || free <= 0 || want.containsKey(block) || w.banned.contains(u.key())) continue;
                Act a = new Act();
                a.way = u; a.runs = Math.min(free, (int) Math.ceil(n / u.makes - 1e-9)); a.amount = Math.min(Math.ceil(n - 1e-9), a.runs * u.makes);
                a.pick.add(block);
                have.merge(block, -a.runs, Integer::sum);
                double left = a.runs * u.makes - n;
                if (left > 0) have.merge(id, (int) left, Integer::sum);
                n -= a.runs * u.makes;
                p.acts.add(a);
            }
            // nuggets that lie about are ingots as well, as far as they go
            if (n > 1e-9 && id.endsWith("_ingot")) for (Way u : crafts(id)) {
                if (u.in.size() != 1 || u.in.get(0).n != 9 || u.makes != 1 || w.banned.contains(u.key())) continue;
                String nug = null; int free = 0;
                for (String o : u.in.get(0).any) if (o.endsWith("_nugget") && !want.containsKey(o)) { int hv = have.getOrDefault(o, 0) - (int) Math.ceil(need.getOrDefault(o, 0.0)); if (hv > free) { free = hv; nug = o; } }
                if (free < 9) continue;
                Act a = new Act();
                a.way = u; a.runs = Math.min(free / 9, (int) Math.ceil(n - 1e-9)); a.amount = a.runs; a.pick.add(nug);
                have.merge(nug, -9 * a.runs, Integer::sum);
                n -= a.runs;
                p.acts.add(a);
                if (n <= 1e-9) break;
            }
            if (n <= 1e-9) continue;
            // ingots that lie about, loose or as nuggets, go into the block before anybody digs for ore: only what they lack is made new
            if (id.endsWith("_block")) {
                boolean pressed = false;
                for (Way u : crafts(id)) {
                    if (u.in.size() != 1 || u.in.get(0).n != 9 || u.makes != 1 || w.banned.contains(u.key())) continue;
                    String ing = null; int most = 0;
                    for (String o : u.in.get(0).any) if (o.endsWith("_ingot") && !want.containsKey(o) && order.containsKey(o)) {
                        int hv = have.getOrDefault(o, 0) - (int) Math.ceil(need.getOrDefault(o, 0.0)), nug = have.getOrDefault(o.replace("_ingot", "_nugget"), 0);
                        if (Math.max(0, hv) + nug / 9 > most) { most = Math.max(0, hv) + nug / 9; ing = o; }
                    }
                    if (ing == null) continue;
                    Act a = new Act(); a.way = u; a.runs = (int) Math.ceil(n - 1e-9); a.amount = a.runs; a.pick.add(ing);
                    if (!need.containsKey(ing)) q.add(ing);
                    need.merge(ing, 9.0 * a.runs, Double::sum); p.acts.add(a); pressed = true; break;
                }
                if (pressed) continue;
            }
            // everything for it lies here: then it is made of that, whatever would be cheaper from nothing
            Act ready = null;
            for (Way u : crafts(id)) {
                if (w.banned.contains(u.key()) || u.in.isEmpty()) continue;
                int runs = (int) Math.ceil(n / Math.max(0.001, u.makes) - 1e-9);
                Map<String, Integer> use = new HashMap<>();
                List<String> picks = new ArrayList<>();
                for (In in : u.in) {
                    int k = (int) Math.ceil(in.n * runs - 1e-9), most = 0;
                    String pick = null;
                    for (String o : in.any) { int hv = have.getOrDefault(o, 0) - use.getOrDefault(o, 0) - (int) Math.ceil(need.getOrDefault(o, 0.0)); if (hv >= k && hv > most && !want.containsKey(o) && !press(o, id)) { most = hv; pick = o; } }
                    if (pick == null) { picks = null; break; }
                    use.merge(pick, k, Integer::sum); picks.add(pick);
                }
                if (picks == null) continue;
                ready = new Act();
                ready.way = u; ready.runs = runs; ready.amount = Math.ceil(n - 1e-9); ready.pick.addAll(picks);
                use.forEach((k, v) -> have.merge(k, -v, Integer::sum));
                double left = runs * u.makes - n;
                if (left >= 1) have.merge(id, (int) left, Integer::sum);
                break;
            }
            if (ready != null) { p.acts.add(ready); continue; }
            if (y == null) { p.impossible.put(id, scarce.contains(id) ? "only have " + own.getOrDefault(id, 0) + " and cannot make more" : why(id)); continue; }
            Act a = new Act();
            a.way = y; a.amount = Math.ceil(n - 1e-9); a.runs = (int) Math.ceil(n / Math.max(0.001, y.makes) - 1e-9);
            if (y.kind == Kind.SMELT) smelts += a.runs;
            int mine = order.get(id);
            for (In in : y.in) {
                double k = in.n * a.runs;
                String pick = null;
                int most = 0;
                for (String o : in.any) { int hv = have.getOrDefault(o, 0) - (int) Math.ceil(need.getOrDefault(o, 0.0)); if (hv >= k && hv > most) { most = hv; pick = o; } /* it is all here, so it does not matter what making it would take: charcoal for coal */ }
                // one step away counts as well: oak logs in the bag are oak planks, no need to fell a spruce
                if (pick == null) for (String o : in.any) {
                    Way z = best.get(o);
                    if (z == null || z.kind != Kind.CRAFT || z.in.size() != 1 || order.getOrDefault(o, -1) >= mine) continue;
                    double hv = have.getOrDefault(o, 0) - need.getOrDefault(o, 0.0);
                    int raw = 0;
                    for (String l : z.in.get(0).any) raw = Math.max(raw, have.getOrDefault(l, 0) - (int) Math.ceil(need.getOrDefault(l, 0.0)));
                    hv += Math.floor(raw / z.in.get(0).n) * z.makes;
                    if (raw > 0 && hv >= k && hv > most) { most = (int) hv; pick = o; }
                }
                if (pick == null) pick = groupPick.get(groupOf.get(in.any));
                a.pick.add(pick);
                if (!need.containsKey(pick)) q.add(pick);
                need.merge(pick, k, Double::sum);
            }
            p.acts.add(a);
        }
        Collections.reverse(p.acts);
        fuel(p, have, smelts);
        if (!p.ok() && explain && !dream) reasons(p, want, own);
        return p;
    }
    static double burn(String id) { String p = Names.path(id); return p.equals("coal") || p.equals("charcoal") ? 8 : Names.isLog(id) || p.endsWith("_planks") ? 1.5 : p.equals("coal_block") ? 80 : 0; }
    private void fuel(Plan p, Map<String, Integer> have, int smelts) {
        double b = 0;
        for (var e : have.entrySet()) b += burn(e.getKey()) * Math.max(0, e.getValue());
        double left = smelts - b;
        if (left <= 0) return;
        String id = left > 40 && cost("minecraft:coal") < 50 ? "minecraft:coal" : null;
        if (id == null) for (String k : cost.keySet()) if (Names.isLog(k) && best.get(k) != null && best.get(k).kind == Kind.GATHER && (id == null || cost(k) < cost(id) || cost(k) == cost(id) && k.compareTo(id) < 0)) id = k;
        if (id == null) return;
        int n = (int) Math.ceil(left / burn(id));
        for (Act a : p.acts) if (a.way.out.equals(id) && a.raw()) { a.amount += n; a.runs += n; return; }
        Act a = new Act(); a.way = best.get(id); a.amount = n; a.runs = n;
        if (a.way != null && a.raw()) p.acts.add(0, a);
    }
    private String why(String id) {
        Recipes.Route r = db.routes.get(id);
        if (db.pack != null && db.pack.only.containsKey(id) && !Pack.here(db.pack.only.get(id), w.dimension)) return "is only found in the " + db.pack.only.get(id);
        String e = elsewhere(id, w.dimension);
        if (e != null) return e;
        if (r == null) return "is not in the recipe data";
        return switch (r.tier.isEmpty() ? r.source : r.tier) { case "LOOTED" -> "can only be looted"; case "HUNTED" -> "comes from a fight I do not do by myself"; case "NO-RECIPE" -> "has no survival recipe"; default -> r.station.startsWith("BOT_") ? "needs hand work I have not learned (" + r.station + ")" : r.source.isEmpty() ? "cannot be made from what is reachable" : "comes from " + r.source.toLowerCase(Locale.ROOT) + ", which I cannot do yet"; };
    }
    /** Suppose every station stood ready: which ones would we use? Those are what is missing. */
    private void reasons(Plan p, Map<String, Integer> want, Map<String, Integer> own) {
        Map<String, Integer> others = new HashMap<>(own);
        others.keySet().removeAll(p.impossible.keySet());
        Resolver d = new Resolver(db, w, others, true);
        for (String id : new ArrayList<>(p.impossible.keySet())) {
            if (scarce.contains(id) && d.best.get(id) == null) continue;
            Map<String, Integer> rest = new HashMap<>(own);
            rest.remove(id);
            Plan q = d.plan(Map.of(id, 1), rest, false);
            Set<String> st = new LinkedHashSet<>();
            for (Act a : q.acts) if (a.way.kind == Kind.STATION && !a.way.chain.isEmpty()) { for (String s : a.way.chain) if (!w.stations.has(s.split(" ")[0], "", Set.of())) st.add(s.split(" ")[0]); } else if (a.way.kind == Kind.STATION && !w.stations.has(a.way.station, a.way.heat, a.way.fluids)) st.add(a.way.station + (a.way.heat.isEmpty() ? "" : " " + a.way.heat) + (a.way.fluids.isEmpty() ? "" : " with " + String.join(" and ", a.way.fluids)));
            if (!q.ok()) p.impossible.put(id, String.join("; ", q.impossible.entrySet().stream().map(e -> e.getKey().equals(id) ? e.getValue() : "needs " + e.getKey() + ", which " + e.getValue()).limit(3).toList()));
            else if (!st.isEmpty()) p.impossible.put(id, "needs " + String.join(", then ", st) + ", not built");
        }
    }
    /** Stations missing for a plan of this item, for deciding what to build next. */
    public static Set<String> missingStations(Recipes db, World w, Map<String, Integer> own, Map<String, Integer> want) {
        Resolver d = new Resolver(db, w, own, true);
        Set<String> st = new LinkedHashSet<>();
        for (Act a : d.plan(want, own, false).acts) if (a.way.kind == Kind.STATION && !w.stations.has(a.way.station, a.way.heat, a.way.fluids)) st.add(a.way.station + (a.way.heat.isEmpty() ? "" : ":" + a.way.heat));
        return st;
    }
}
