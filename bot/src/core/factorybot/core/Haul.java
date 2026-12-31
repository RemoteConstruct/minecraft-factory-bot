package factorybot.core;

import java.util.*;

/** After a move: what matters out of the old chests into the row at the new home, a full bag at a time, by day. Rubble stays where it is. */
public final class Haul extends Task {
    static final int TRIPS = 12, FAR = 500, NEAR = 40;
    private final Set<Long> skip = new HashSet<>();
    private final List<Long> took = new ArrayList<>();
    private int phase, trips, stores, stacks, carried;
    private boolean good = true;
    private long lift = Long.MIN_VALUE;
    public Haul(Brain b) { super(b, "haul"); note = "my things to the new home"; }
    public void childDone(Task c, boolean ok) { good = ok; }

    /** Lower is dearer; 99 is not worth the walk. */
    static int rank(String id) {
        String p = Names.path(id);
        if (p.equals("raw_iron") || p.equals("iron_ingot") || p.equals("iron_block") || p.equals("raw_iron_block") || p.equals("iron_sheet")) return 0;
        if (Work.meal(id) || p.equals("wheat") || p.equals("hay_block") || Set.of("beef", "porkchop", "mutton", "chicken", "cod", "salmon", "rabbit", "potato", "carrot", "apple").contains(p)) return 1;
        if (p.equals("andesite") || p.equals("andesite_alloy")) return 2;
        if (p.equals("kelp") || p.equals("dried_kelp") || p.equals("dried_kelp_block")) return 3;
        if (p.equals("redstone")) return 4;
        if (p.matches("(iron|diamond|netherite|steel)_(pickaxe|axe|shovel|sword|hoe|helmet|chestplate|leggings|boots)") || Set.of("shield", "bucket", "water_bucket", "lava_bucket", "bow", "shears", "flint_and_steel").contains(p)) return 5;
        if (p.equals("gunpowder")) return 2;
        if (id.startsWith("create:") && !p.contains("zinc") && !p.contains("copper") && !rock(p) || Set.of("diamond", "gold_ingot", "raw_gold", "emerald", "quartz", "lapis_lazuli", "obsidian").contains(p)) return 7;
        if (p.contains("zinc")) return 8;
        if (p.equals("coal") || p.equals("charcoal")) return 9;
        if (p.equals("raw_copper") || p.equals("copper_ingot")) return 10;
        if (Names.isLog(id) || p.endsWith("_planks")) return 11;
        if (p.endsWith("_wool")) return 12;
        return 99;
    }
    /** Lies about everywhere: digging it at home is quicker than any walk for it. */
    private static final Set<String> PLENTY = Set.of("cobblestone", "dirt", "sand", "gravel", "cobbled_deepslate", "stone", "andesite", "mud", "clay_ball", "tuff", "granite", "diorite");
    /** The same, but what the next steps of the plan ask for comes right after iron and food. */
    static int rk(Brain b, String id) { int r = rank(id); if (r == 99 && b.cfg.oldBase != null && !PLENTY.contains(Names.path(id)) && !Tasks.Toss.litter(id)) r = 13; return b.worths.need(id) > 0 && !PLENTY.contains(Names.path(id)) ? Math.min(r, 2) : r; }
    /** What a stack is worth to me when the bag is too small for everything: more is dearer. */
    static double price(ItemView i) {
        if (i.empty()) return -1;
        String p = Names.path(i.id);
        double some = Math.min(i.count, 16) / 4.0;
        if (p.contains("netherite") || p.matches("diamond_(pickaxe|sword|axe|shovel|helmet|chestplate|leggings|boots)")) return 100;
        if (i.maxDamage > 0) return i.spent() ? 1 : i.cheap() ? 9 : 84 + 6.0 * i.left() / i.maxDamage;
        if (p.endsWith("_bed")) return 80;
        if (p.equals("diamond") || p.equals("emerald")) return 78;
        int r = rank(i.id);
        if (r == 5) return 76;
        if (Tasks.Toss.litter(i.id) || rock(p) || Set.of("lily_pad", "moss_carpet", "mangrove_roots", "muddy_mangrove_roots", "mud", "tuff", "granite", "diorite", "dirt", "coarse_dirt", "cobbled_deepslate", "sandstone", "vine").contains(p) || p.endsWith("_leaves") || p.endsWith("_seeds")) return some / 4;
        if (p.equals("cobblestone")) return 4 + some;
        if (r == 1) return 70 + some;
        if (r < 99) return 62 - r * 2.5 + some;
        if (Set.of("torch", "crafting_table", "furnace", "stick", "string", "arrow").contains(p)) return 30 + some;
        return (i.id.startsWith("minecraft:") ? 12 : 22) + some;
    }
    private static boolean rock(String p) { return Set.of("crimsite", "ochrum", "veridium", "asurine", "scoria", "scorchia", "limestone").contains(p); }
    /** Of these no more than that at home. */
    private static int cap(int rank) { return switch (rank) { case 9, 11, 12 -> 64; case 10 -> 128; default -> 100000; }; }

    private static double off(Brain b, long p) { long h = b.home.pos(); return Math.hypot(P.x(p) - P.x(h), P.z(p) - P.z(h)); }
    static boolean row(Brain b, long p) {
        int dx = P.x(b.home.pos()) - 3 - P.x(p), dz = P.z(p) - P.z(b.home.pos()) + 5;
        return dx >= 0 && dx <= 9 && dx % 3 == 0 && dz >= 0 && dz <= 10 && dz % 2 == 0 && Math.abs(P.y(p) - P.y(b.home.pos())) <= 1;
    }
    /** Down in a mine: nobody carries that up for tidiness. */
    private static boolean sunk(Brain b, long p) {
        int up = b.chart.height(P.x(p), P.z(p));
        if (up == Integer.MIN_VALUE) up = Math.min(P.y(b.home.pos()), 70);
        return up - P.y(p) > 12;
    }
    private static boolean house(Brain b, Chests.Rec r) { return off(b, r.pos) < 20 && Math.abs(P.y(r.pos) - P.y(b.home.pos())) < 10; }
    /** Before a move: what the next steps ask for and what is dear, as much as fits in, out of the chests round here. */
    static Map<String, Integer> along(Brain b, double r, int room) {
        Map<String, Integer> all = new HashMap<>(), m = new LinkedHashMap<>(); Map<Integer, Integer> had = new HashMap<>();
        for (Chests.Rec c : b.chests.all.values()) if (c.dim.equals(b.me.dimension()) && !c.block.startsWith("lootr:") && !c.block.contains(":lootr_") && P.dist(c.pos, b.me.x(), b.me.y(), b.me.z()) < r && !b.chests.machine.test(c) && !b.chests.closed.test(c)) c.items.forEach((k, v) -> all.merge(k, v, Integer::sum));
        List<String> ids = new ArrayList<>(all.keySet());
        ids.removeIf(k -> { int q = rk(b, k); return q == 5 || q > 11 || PLENTY.contains(Names.path(k)) && b.worths.need(k) <= 0; });
        ids.sort(Comparator.<String>comparingInt(k -> rk(b, k)).thenComparing(k -> -all.get(k)).thenComparing(k -> k));
        for (String k : ids) { int q = rk(b, k), n = Math.min(all.get(k), Math.min(cap(q), 128) - had.getOrDefault(q, 0)); if (q == 7) n = Math.min(all.get(k), 64); n = Math.min(n, room * 64); if (n <= 0) continue; if (q != 7) had.merge(q, n, Integer::sum); m.put(k, n); room -= slots(k, n); if (room <= 0) break; }
        return m;
    }
    /** Old chests worth a visit: on the surface, mine, and not part of a machine. */
    private static List<Chests.Rec> old(Brain b, Set<Long> skip) {
        List<Chests.Rec> l = new ArrayList<>();
        for (Chests.Rec r : b.chests.all.values()) {
            if (!r.dim.equals(b.me.dimension()) || skip.contains(r.pos) || r.block.startsWith("lootr:") || b.chests.machine.test(r) || b.chests.closed.test(r) || b.stations.inside(r.dim, P.x(r.pos), P.y(r.pos), P.z(r.pos))) continue;
            double d = off(b, r.pos);
            if (d > FAR || row(b, r.pos) || d < 20 && house(b, r) || b.avoid.getOrDefault(r.pos ^ 77, 0L) > b.tick || sunk(b, r.pos)) continue;
            // a day's walk for a few odds and ends costs more than making them again
            if (d > 150 && b.worths.known() && !Unbuild.inside(b, P.x(r.pos), P.z(r.pos))) { double v = 0; for (var e : r.items.entrySet()) if (rk(b, e.getKey()) != 99 && !PLENTY.contains(Names.path(e.getKey()))) v += b.worths.value(e.getKey(), e.getValue()); if (v < d / 2) continue; }
            l.add(r);
        }
        return l;
    }
    /** What is still wanted from there, dearest first, with the caps against what lies at home already. */
    private static Map<String, Integer> wanted(Brain b, List<Chests.Rec> l) {
        Map<Integer, Integer> home = new HashMap<>();
        for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && house(b, r) && !b.chests.machine.test(r)) r.items.forEach((k, v) -> home.merge(rank(k), v, Integer::sum));
        for (ItemView i : b.me.bag()) if (!i.empty()) home.merge(rank(i.id), i.count, Integer::sum);
        Map<String, Integer> all = new HashMap<>();
        for (Chests.Rec r : l) r.items.forEach((k, v) -> all.merge(k, v, Integer::sum));
        List<String> ids = new ArrayList<>(all.keySet());
        ids.sort(Comparator.<String>comparingInt(k -> rk(b, k)).thenComparing(k -> -all.get(k)).thenComparing(k -> k));
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String k : ids) {
            int q = rk(b, k); if (q == 99) continue;
            int n = Math.min(all.get(k), cap(q) - home.getOrDefault(q, 0));
            if (n <= 0) continue;
            home.merge(q, n, Integer::sum);
            m.put(k, n);
        }
        return m;
    }
    private static int slots(String id, int n) { return rank(id) == 5 ? n : (n + 63) / 64; }
    private static boolean fit(Brain b) {
        Avatar a = b.me;
        return a.hasSky() && a.dayTime() < 10000 && a.food() >= 14 && a.health() > 12 && b.threats.nearest() > 12;
    }
    /** How many stacks were waiting out there when it was last looked at. */
    static int load0;
    static boolean due(Brain b) {
        if (b.home == null || !b.home.dim().equals(b.me.dimension()) || !fit(b) || b.me.dayTime() > 8000 || !b.me.openSky()) return false;
        int k = 0;
        for (var e : wanted(b, old(b, Set.of())).entrySet()) k += slots(e.getKey(), e.getValue());
        load0 = k;
        return k >= 6; // a long walk is for a full bag
    }
    /** The old chest that is worth the walk most, and those round it. */
    private List<Chests.Rec> next() {
        List<Chests.Rec> l = old(b, skip);
        Map<String, Integer> w = wanted(b, l);
        Chests.Rec best = null; double bs = 0;
        for (Chests.Rec r : l) {
            double v = 0;
            for (var e : r.items.entrySet()) if (w.containsKey(e.getKey())) v += slots(e.getKey(), Math.min(e.getValue(), w.get(e.getKey()))) * (16.0 - rk(b, e.getKey()));
            v /= 40 + off(b, r.pos);
            if (v > bs) { bs = v; best = r; }
        }
        List<Chests.Rec> g = new ArrayList<>();
        if (best != null) for (Chests.Rec r : l) if (P.dist(r.pos, P.x(best.pos), P.y(best.pos), P.z(best.pos)) < 30 && r.items.keySet().stream().anyMatch(w::containsKey)) if (r == best) g.add(0, r); else g.add(r);
        return g;
    }
    /** What to take from these chests: the wanted things first, then the next best until the bag is full. */
    private Map<String, Integer> pick(List<Chests.Rec> g, int room) {
        Map<String, Integer> l = new LinkedHashMap<>(), there = new HashMap<>();
        for (Chests.Rec r : g) r.items.forEach((k, v) -> there.merge(k, v, Integer::sum));
        for (var e : wanted(b, g).entrySet()) { int n = Math.min(e.getValue(), room * (rank(e.getKey()) == 5 ? 1 : 64)); if (n <= 0) break; l.put(e.getKey(), n); room -= slots(e.getKey(), n); }
        List<String> rest = new ArrayList<>(there.keySet());
        rest.removeIf(k -> l.containsKey(k) || worth(k, there.get(k)) < 10);
        rest.sort(Comparator.comparingDouble(k -> -worth(k, there.get(k))));
        for (String k : rest) { if (room <= 0) break; int n = Math.min(there.get(k), 64); l.put(k, n); room -= slots(k, n); }
        return l;
    }
    private double worth(String id, int n) { ItemView i = new ItemView(); i.id = id; i.count = Math.min(n, 64); if (id.matches(".*_(pickaxe|axe|shovel|sword|hoe)")) return rank(id) == 5 ? 60 : 0; return b.worths.price(i); }
    /** More of my chests not far from where I stand, while there is still room in the bag. */
    private List<Chests.Rec> onward() {
        List<Chests.Rec> l = old(b, skip), g = new ArrayList<>();
        l.removeIf(r -> seen.contains(r.pos) || P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) > 110);
        Chests.Rec best = null; double bd = 1e9;
        for (Chests.Rec r : l) { double d = P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()); if (d < bd && !pick(List.of(r), 9).isEmpty()) { bd = d; best = r; } }
        if (best != null) for (Chests.Rec r : l) if (r != best && P.dist(r.pos, P.x(best.pos), P.y(best.pos), P.z(best.pos)) < 30) g.add(r);
        if (best != null) g.add(0, best);
        return g;
    }
    private final Set<Long> seen = new HashSet<>();
    private int hops;
    private R over() { return done(stacks == 0 ? "nothing more worth fetching" : "brought " + stacks + " stacks home in " + trips + " trips"); }
    public R tick(Out out) {
        if (b.home == null) return fail("no home");
        int free = b.bag.free();
        switch (phase) {
            case 0 -> { // an empty bag to start with, and room to put things
                phase = 1;
                if (next().isEmpty()) return over();
                if (off(b, P.pack(P.floor(b.me.x()), 0, P.floor(b.me.z()))) > 12) { phase = 0; if (stores++ > 2) return fail("I do not get home"); b.push(new Tasks.GoHome(b), "from home"); return R.RUN; }
                stores = 0;
            }
            case 1 -> {
                int have = 0, room = 0, k = 0;
                for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && house(b, r) && !b.chests.machine.test(r)) { have++; room += r.free; }
                for (var e : wanted(b, old(b, skip)).entrySet()) k += slots(e.getKey(), e.getValue());
                int want = Math.max(4, Math.min(6, have + Math.max(0, k + 6 - room + 26) / 27));
                if (have < want && stores++ < 3) { b.push(new Work.Storage(b, want).within(400), "room for my things"); return R.RUN; }
                if (room < 6 && have >= want) return fail("no room at home");
                phase = 2;
            }
            case 2 -> {
                if (free < 20 && !cleared) { cleared = true; b.push(new Tasks.Deposit(b, "junk", 0, null).within(90), "an empty bag for the trip"); return R.RUN; }
                if (trips >= TRIPS || !fit(b)) return over();
                List<Chests.Rec> g = next();
                if (g.isEmpty() || free < 6) return over();
                Map<String, Integer> l = pick(g, free - 2);
                int much = 0; for (var e : wanted(b, old(b, skip)).entrySet()) much += slots(e.getKey(), e.getValue());
                if (much < (off(b, g.get(0).pos) < 60 ? 1 : trips > 0 ? 6 : 3)) return over(); // no long walk for a handful
                took.clear(); seen.clear(); hops = 0;
                for (Chests.Rec r : g) { took.add(r.pos); seen.add(r.pos); }
                carried = free;
                long to = took.get(0);
                load = l; phase = 3; good = true; counted = false;
                b.log("haul: trip " + (trips + 1) + " to " + P.str(to) + " for " + Work.text(l));
                if (P.dist(to, b.me.x(), b.me.y(), b.me.z()) > 40) b.push(new Tasks.Goto(b, P.x(to), null, P.z(to), 6).within(240), "to my old chests");
            }
            case 3 -> {
                if (!good && P.dist(took.get(0), b.me.x(), b.me.y(), b.me.z()) > 48) { giveUp(); phase = 5; return R.RUN; }
                Tasks.Fetch f = new Tasks.Fetch(b, load);
                for (Chests.Rec r : b.chests.all.values()) if (!took.contains(r.pos)) f.not(r.pos);
                phase = 4; good = true;
                b.push(f.within(200), "my old chests");
            }
            case 4 -> { // empty ones near home come along, the row can use them
                if (!counted) { counted = true; trips++; int k = carried - b.bag.free(); if (k <= 0) giveUp(); else stacks += k; }
                for (long p : took) {
                    Chests.Rec r = b.chests.get(b.me.dimension(), p);
                    if (r != null && r.items.isEmpty() && off(b, p) <= NEAR && !row(b, p) && r.block.startsWith("minecraft:chest") && !b.foreign(P.x(p), P.z(p)) && b.bag.free() > 0 && lifted.add(p)) {
                        phase = 6; lift = p; good = true;
                        b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)).within(40), "this chest goes into the row");
                        return R.RUN;
                    }
                }
                phase = 5;
                List<Chests.Rec> g = b.bag.free() >= 4 && hops++ < 6 && b.me.dayTime() < 11500 ? onward() : List.of();
                if (!g.isEmpty()) {
                    took.clear();
                    for (Chests.Rec r : g) { took.add(r.pos); seen.add(r.pos); }
                    load = pick(g, b.bag.free() - 1);
                    if (load.isEmpty()) return R.RUN;
                    b.log("haul: still room, on to " + P.str(took.get(0)) + " for " + Work.text(load));
                    trips--; counted = false; carried = b.bag.free(); phase = 3; good = true;
                    if (P.dist(took.get(0), b.me.x(), b.me.y(), b.me.z()) > 40) b.push(new Tasks.Goto(b, P.x(took.get(0)), null, P.z(took.get(0)), 6).within(120), "more of my chests");
                }
            }
            case 6 -> {
                phase = 4;
                if (good) { b.chests.forget(b.me.dimension(), lift); b.push(new Tasks.Collect(b, i -> i.equals("minecraft:chest"), 6, 5).at_(lift), "my chest"); }
            }
            case 5 -> {
                if (off(b, P.pack(P.floor(b.me.x()), 0, P.floor(b.me.z()))) > 12) { if (++walks > 6) return fail("I do not get home with it"); b.push(new Tasks.GoHome(b), "home with it"); return R.RUN; }
                walks = 0; phase = 7;
                if (b.bag.count("minecraft:chest") > 0) {
                    int[] s = Work.Storage.row(b);
                    if (s != null && lifted.size() > set) { set++; phase = 5; b.push(new Tasks.Place(b, "minecraft:chest", s[0], s[1], s[2], true).within(30), "into the row"); return R.RUN; }
                }
                b.push(new Tasks.Deposit(b, "junk", 0, null).within(120), "into my chests");
            }
            case 7 -> { cleared = false; stores = 0; phase = 1; }
        }
        return R.RUN;
    }
    private void giveUp() { for (long p : took) { skip.add(p); b.avoid.put(p ^ 77, b.tick + 48000); } }
    private Map<String, Integer> load = Map.of();
    private final Set<Long> lifted = new HashSet<>();
    private int set, walks;
    private boolean cleared, counted;
}
