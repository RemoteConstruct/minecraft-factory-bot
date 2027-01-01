package factorybot.core;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Every recipe of the modpack (recipes_all.json) and what the world gives by hand (sources.json). */
public final class Pack {
    public final List<Resolver.Way> ways = new ArrayList<>();
    Map<String, List<Resolver.Way>> unpack, crafts;
    /** Dimension each world source needs, by item. */
    public final Map<String, String> only = new HashMap<>();
    /** Recipe ids the file covers. */
    public final Set<String> ids = new HashSet<>();
    private final List<List<String>> groups = new ArrayList<>();
    private static final List<String> TIERS = List.of("wooden", "stone", "iron", "diamond", "netherite");

    public static Pack load(Path recipes, Path sources) throws IOException {
        Pack p = new Pack();
        try (Reader r = Files.newBufferedReader(recipes, StandardCharsets.UTF_8)) { p.recipes(JsonParser.parseReader(r).getAsJsonObject()); }
        try (Reader r = Files.newBufferedReader(sources, StandardCharsets.UTF_8)) { p.sources(JsonParser.parseReader(r).getAsJsonObject()); }
        return p;
    }
    private List<String> ref(JsonElement e) { return e.getAsJsonPrimitive().isNumber() ? groups.get(e.getAsInt()) : List.of(e.getAsString()); }

    void recipes(JsonObject root) {
        for (JsonElement g : root.getAsJsonArray("groups")) { List<String> l = new ArrayList<>(); for (JsonElement i : g.getAsJsonArray()) l.add(i.getAsString()); groups.add(List.copyOf(l)); }
        for (JsonElement e : root.getAsJsonArray("recipes")) try { recipe(e.getAsJsonObject()); } catch (RuntimeException x) { /* one odd recipe must not lose the rest */ }
        quark();
        brew();
    }
    /** Fluids that come out of a mixer, by name. */
    private final Map<String, List<Resolver.Way>> brews = new HashMap<>();
    /** What a smoker takes. */
    private final Set<String> food = new HashSet<>();
    private static final Set<String> BUCKET = Set.of("fluid:minecraft:water", "fluid:minecraft:lava");
    /** A mixture that needs a fluid nobody can scoop up: when a mixer makes that fluid from solid things and water, do both in one go in the same basin. */
    private void brew() {
        cast();
        flat();
        // food in front of a fan that blows through lava burns to nothing
        ways.removeIf(y -> { if (y.kind != Resolver.Kind.STATION || !y.station.equals("SMELT") || y.in.size() != 1) return false; for (String i : y.in.get(0).any()) if (food.contains(i)) return true; return false; });
        for (Resolver.Way y : ways) {
            if (y.kind != Resolver.Kind.STATION || !y.station.equals("MIX") && !y.station.equals("PACK") || y.fluids.isEmpty() || BUCKET.containsAll(y.fluids) && y.fluids.size() == 1) continue;
            Resolver.Way b = null;
            if (y.fluids.size() == 1 && y.station.equals("MIX") && y.pour > 0) for (Resolver.Way c : brews.getOrDefault(y.fluids.iterator().next(), List.of())) {
                if (c.fluids.size() != 1 || !BUCKET.containsAll(c.fluids) || c.in.isEmpty() || c.heat.equals("superheated") && !y.heat.equals("superheated")) continue;
                if (c.recipe.contains("/palettes/dye/")) { // paint comes in colours; the name of the recipe tells which, and the longest name that fits is the right one
                    String col = c.recipe.substring(c.recipe.lastIndexOf('/') + 1), want = y.recipe.substring(y.recipe.lastIndexOf('/') + 1);
                    if (!want.startsWith(col + "_") || b != null && b.recipe.length() > c.recipe.length()) continue;
                    if (!COLOURS.stream().filter(k -> want.startsWith(k + "_")).max(Comparator.comparingInt(String::length)).orElse("").equals(col)) continue;
                } else if (b != null) continue;
                b = c;
            }
            if (b == null) { y.station = y.station + " with " + String.join(" and ", y.fluids); continue; }
            double part = y.pour / b.makes;
            List<Resolver.In> l = new ArrayList<>(y.in);
            // what binds goes in before what colours: colour and water alone make something else
            for (int pass = 0; pass < 2; pass++) for (Resolver.In i : b.in) if (i.any().contains("minecraft:clay_ball") == (pass == 0)) l.add(new Resolver.In(i.any(), i.n() * part));
            y.in = l; y.first = b.recipe; y.fluids = b.fluids; y.pour = b.pour * part;
            if (y.heat.isEmpty() || y.heat.equals("none")) y.heat = b.heat;
        }
    }
    /** Every colour of paint, those that are mixed from two paints too. */
    private static final List<String> COLOURS = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black", "diorite", "dripstone", "granite", "limestone", "ochrum", "scorchia", "tuff", "chartreuse", "maroon", "olive_green", "pine_green", "royal_blue", "sea_green", "turquoise", "vermilion");
    /** How many of this may lie in a press basin before Create packs them together as in a crafting grid: a square of four or nine of one thing. */
    int square(String item) {
        if (squares == null) { squares = new HashMap<>(); for (Resolver.Way y : ways) if (y.kind == Resolver.Kind.CRAFT && y.grid != null && y.in.size() == 1 && y.grid.w() == y.grid.h() && y.grid.w() > 1 && y.grid.slots().stream().noneMatch(List::isEmpty)) for (String i : y.in.get(0).any()) squares.merge(i, y.grid.w() * y.grid.w() - 1, Math::min); }
        return squares.getOrDefault(item, 999);
    }
    private Map<String, Integer> squares;
    private boolean fitted;
    /** Eight of one certain stone make a furnace of their own: such a stone is no good for the plain one. The game's own book knows recipes that the file lacks. */
    void fit(Collection<Recipes.Grid> book) {
        if (fitted || book.isEmpty()) return;
        fitted = true;
        Map<String, String> own = new HashMap<>();
        List<Recipes.Grid> all = new ArrayList<>(book); for (Resolver.Way y : ways) if (y.kind == Resolver.Kind.CRAFT && y.grid != null) all.add(y.grid);
        for (Recipes.Grid g : all) { List<String> u = Recipes.uniform(g); if (u != null && u.size() == 1) own.putIfAbsent(Recipes.mask(g) + u.get(0), g.out()); }
        for (Resolver.Way y : ways) {
            if (y.kind != Resolver.Kind.CRAFT || y.grid == null) continue;
            List<String> u = Recipes.uniform(y.grid); if (u == null || u.size() < 2) continue;
            String m = Recipes.mask(y.grid); Set<String> not = new HashSet<>(); for (String i : u) if (!own.getOrDefault(m + i, y.out).equals(y.out)) not.add(i);
            without(y, not);
        }
    }
    /** It came out as something else, made of this: from now on it is made of another one. True when there is another. */
    synchronized boolean unfit(String recipe, String out, Collection<String> of) {
        boolean any = false; for (Resolver.Way y : ways) if (y.kind == Resolver.Kind.CRAFT && y.grid != null && y.out.equals(out) && y.grid.recipe().equals(recipe)) any |= without(y, of);
        return any;
    }
    private static boolean without(Resolver.Way y, Collection<String> not) {
        boolean less = false; List<List<String>> s = new ArrayList<>();
        for (List<String> o : y.grid.slots()) { List<String> k = o.size() < 2 ? o : o.stream().filter(i -> !not.contains(i)).toList(); if (k.isEmpty()) k = o; less |= k.size() < o.size(); s.add(k); }
        if (less) { y.grid = new Recipes.Grid(y.grid.recipe(), y.grid.w(), y.grid.h(), s, y.grid.out(), y.grid.count()); y.in = Resolver.group(s); }
        return less;
    }
    /** Quark turns eight equal planks into its own coloured chest, and any of those into the plain one. That last recipe is in a nested data pack the file misses. */
    private void quark() {
        List<String> l = new ArrayList<>();
        for (String w : "oak spruce birch jungle acacia dark_oak warped crimson azalea blossom bamboo mangrove cherry ancient".split(" ")) l.add("quark:" + w + "_chest");
        boolean there = false;
        for (Resolver.Way y : ways) if (y.out.equals("quark:oak_chest") && y.grid != null) { there = true; break; }
        if (!there) return;
        ids.add("minecraft:chest"); // never matches with equal planks
        if (ids.add("quark:building/crafting/chest_revert")) ways.add(Resolver.craft(new Recipes.Grid("quark:building/crafting/chest_revert", 1, 1, List.of(l), "minecraft:chest", 1)));
    }
    private static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }

    private void recipe(JsonObject o) {
        String st = str(o, "st"), id = str(o, "id"), type = str(o, "type"), heat = str(o, "heat");
        ids.add(id);
        if (st.equals("DRILL")) return; // a vein drill is a site of its own, not a bench
        Map<List<String>, Double> in = new LinkedHashMap<>();
        Set<String> fluids = new TreeSet<>();
        double pour = 0;
        List<List<String>> slots = new ArrayList<>();
        for (JsonElement q : o.getAsJsonArray("in")) {
            JsonArray a = q.getAsJsonArray();
            List<String> any = ref(a.get(0));
            double n = a.get(1).getAsDouble();
            if (any.isEmpty()) return;
            if (any.get(0).startsWith("fluid:")) { fluids.add(any.get(0)); pour += n; continue; }
            in.merge(any, n, Double::sum);
            for (int i = 0; i < Math.round(n) && slots.size() < 10; i++) slots.add(any);
        }
        List<Resolver.In> tools = new ArrayList<>();
        if (o.has("tools")) for (JsonElement t : o.getAsJsonArray("tools")) tools.add(new Resolver.In(ref(t), 0.02));
        List<Resolver.In> ins = new ArrayList<>();
        in.forEach((k, v) -> ins.add(new Resolver.In(k, v)));
        if (type.equals("minecraft:smoking")) for (Resolver.In i : ins) food.addAll(i.any());
        if (st.equals("TFMG_INDUSTRIAL_BLASTING") && ins.size() == 1 && fluids.isEmpty() || st.equals("TFMG_CASTING")) melts.add(o);
        for (JsonElement q : o.getAsJsonArray("out")) {
            String out = q.getAsJsonArray().get(0).getAsString();
            double n = q.getAsJsonArray().get(1).getAsDouble();
            if (st.equals("TFMG_COKING") && SCOOPED.contains(out) && ids.add(out + "/scoop")) { Resolver.Way f = new Resolver.Way(); f.kind = Resolver.Kind.STATION; f.station = "SCOOP " + out.substring(6); f.out = out.substring(6) + "_bucket"; f.makes = 1; f.recipe = out + "/scoop"; f.in = List.of(new Resolver.In(List.of("minecraft:bucket"), 1), new Resolver.In(ins.get(0).any(), 4)); f.cost = 6; f.fluids = Set.of(); f.heat = ""; ways.add(f); }
            if (st.equals("MIX") && n > 0 && out.startsWith("fluid:")) { Resolver.Way f = new Resolver.Way(); f.kind = Resolver.Kind.STATION; f.station = st; f.out = out; f.makes = n; f.recipe = id; f.in = ins; f.fluids = fluids; f.pour = pour; f.heat = heat; brews.computeIfAbsent(out, k -> new ArrayList<>()).add(f); }
            if (n <= 0 || out.startsWith("fluid:")) continue;
            Resolver.Way w = new Resolver.Way();
            w.out = out; w.makes = n; w.recipe = id; w.in = ins; w.fluids = fluids; w.pour = pour; w.heat = heat;
            if (st.equals("CRAFT")) {
                if (!fluids.isEmpty()) continue;
                Recipes.Grid g = grid(o, id, out, (int) Math.max(1, Math.round(n)), slots);
                if (g != null) ways.add(Resolver.craft(g));
                continue;
            }
            if (type.equals("minecraft:smelting") && ins.size() == 1 && n == 1) { Resolver.Way h = copy(w); h.kind = Resolver.Kind.SMELT; h.cost = 0.6; ways.add(h); }
            if (type.equals("minecraft:stonecutting") && ins.size() == 1) { Resolver.Way h = copy(w); h.kind = Resolver.Kind.BENCH; h.station = Bench.CUTTER; h.cost = 0.3; h.in = with(ins, new Resolver.In(List.of(Bench.CUTTER), 0.02)); ways.add(h); }
            if (st.equals("BOT_SMITH") && ins.size() == 3) { Resolver.Way h = copy(w); h.kind = Resolver.Kind.BENCH; h.station = Bench.SMITH; h.cost = 1; h.in = with(ins, new Resolver.In(List.of(Bench.SMITH), 0.02)); ways.add(h); }
            if (st.equals("BOT_HAND")) { if (type.equals("bot:strip_with_axe") && ins.size() == 1) { w.kind = Resolver.Kind.STRIP; w.cost = 0.6; ways.add(w); } continue; }
            if (st.equals("MILL") && ins.size() == 1 && ins.get(0).n() == 1 && fluids.isEmpty()) { Resolver.Way h = copy(w); h.kind = Resolver.Kind.HANDMILL; h.cost = 8; h.in = with(ins, new Resolver.In(List.of("create:millstone"), 0.02), new Resolver.In(List.of("create:cogwheel"), 0.02), new Resolver.In(List.of("create:hand_crank"), 0.02)); ways.add(h); }
            if (st.equals("SAND") && ins.size() == 1) { Resolver.Way h = copy(w); h.kind = Resolver.Kind.SAND; h.cost = 1.5; h.in = with(ins, new Resolver.In(List.of("create:sand_paper", "create:red_sand_paper"), 0.125)); ways.add(h); }
            if (st.equals("SLICE") && ins.size() == 1 && !tools.isEmpty()) { Resolver.Way h = copy(w); h.kind = Resolver.Kind.SLICE; h.cost = 1; h.in = with(ins, tools.get(0), new Resolver.In(List.of("farmersdelight:cutting_board"), 0.02)); ways.add(h); }
            // casings: Create lets a player click the plate onto a stripped log
            if (st.equals("DEPLOY") && Names.path(out).endsWith("_casing") && ins.size() == 2) {
                int log = -1;
                for (int i = 0; i < 2; i++) for (String s : ins.get(i).any()) if (Names.path(s).startsWith("stripped_")) log = i;
                if (log >= 0) { Resolver.Way h = copy(w); h.kind = Resolver.Kind.APPLY; h.cost = 1; h.in = List.of(ins.get(log), ins.get(1 - log)); ways.add(h); }
            }
            if (st.startsWith("BOT_") || st.equals("OTHER")) continue;
            w.kind = Resolver.Kind.STATION; w.station = st;
            if (st.equals("BIGCRAFT")) {
                Recipes.Grid g = big(o, id, out, (int) Math.max(1, Math.round(n)));
                if (g == null) continue;
                w.grid = g;
                w.in = Resolver.group(g.slots());
                if (g.w() > 5 || g.h() > 5) w.station = "BIGCRAFT of " + g.w() + " by " + g.h();
            }
            // three deployers in a row: only sequences that use three things equally often fit that
            if (st.equals("SEQ")) { 
                List<String> sts = new ArrayList<>();
                List<int[]> line = sequence(o, ins, sts);
                if (line == null) w.station = "SEQ of another kind";
                else {
                    w.word = str(o, "incomplete");
                    int loops = o.has("loops") ? o.get("loops").getAsInt() : 1;
                    // the amounts used up tell the rounds more surely than the number in the file
                    for (int[] x : line) if (x[1] > 0) { int same = 0; for (int[] z : line) if (z[1] == x[1]) same++; loops = (int) Math.max(1, Math.round(ins.get(x[1]).n() / same)); break; }
                    // the half made part remembers its step, so it can also be carried from machine to machine
                    Resolver.Way c = copy(w);
                    c.kind = Resolver.Kind.STATION; c.station = "CHAIN"; c.chain = sts; c.steps = line; c.loops = loops; c.cost = 3.0 * loops * sts.size(); c.fluids = Set.of(); c.line = onLine(sts);
                    if (sts.stream().anyMatch(x -> x.startsWith("SPOUT"))) c.in = with(ins, new Resolver.In(List.of("minecraft:bucket"), 0.02));
                    ways.add(c);
                    if (ins.size() == 4 && sts.equals(List.of("DEPLOY", "DEPLOY", "DEPLOY"))) w.cost = 4; else continue;
                }
            }
            // a bucket is only borrowed
            if (st.equals("SPOUT") && fluids.size() == 1 && SCOOPED.containsAll(fluids)) { if (out.endsWith("_bucket")) continue; w.station = "SPOUT_ANY"; w.in = with(ins, new Resolver.In(List.of(fluids.iterator().next().substring(6) + "_bucket"), pour)); }
            else if (st.equals("SPOUT")) { if (fluids.size() != 1 || !List.of("fluid:minecraft:water", "fluid:minecraft:lava").containsAll(fluids)) w.station = "SPOUT with " + String.join(" and ", fluids); else w.in = with(ins, new Resolver.In(List.of("minecraft:bucket"), 0.02)); }
            if (!tools.isEmpty()) { List<Resolver.In> l = new ArrayList<>(ins); l.addAll(tools); w.in = l; }
            ways.add(w);
        }
    }
    /** Fluids that a machine keeps ready in a basin. */
    static final Set<String> SCOOPED = Set.of("fluid:tfmg:creosote");
    private final List<JsonObject> melts = new ArrayList<>();
    /** What melts in the small blast furnace and hardens in the basin next to it. One coke dust burns 600 ticks, and at three blocks high a step takes 17 of its 20 parts. */
    private void cast() {
        for (JsonObject m : melts) if (str(m, "st").equals("TFMG_INDUSTRIAL_BLASTING")) for (JsonObject c : melts) if (str(c, "st").equals("TFMG_CASTING")) {
            JsonArray got = m.getAsJsonArray("out").get(0).getAsJsonArray(), use = c.getAsJsonArray("in").get(0).getAsJsonArray(), out = c.getAsJsonArray("out").get(0).getAsJsonArray(), from = m.getAsJsonArray("in").get(0).getAsJsonArray();
            if (m.getAsJsonArray("out").size() != 1 || !ref(use.get(0)).contains(got.get(0).getAsString())) continue;
            double k = use.get(1).getAsDouble() / got.get(1).getAsDouble();
            Resolver.Way w = new Resolver.Way(); w.kind = Resolver.Kind.STATION; w.station = "TFMG_SILICON"; w.out = out.get(0).getAsString(); w.makes = out.get(1).getAsDouble(); w.recipe = str(m, "id") + "/cast"; w.fluids = Set.of(); w.heat = "";
            w.in = List.of(new Resolver.In(List.of("tfmg:coal_coke_dust"), 0.15 * k), new Resolver.In(ref(from.get(0)), from.get(1).getAsDouble() * k));
            ways.add(w);
        }
        melts.clear();
    }
    /** Saw, deployer, deployer, press in this order, each at most once and at least one deployer (an empty one lets nothing pass). The number of deployers, or 0. */
    static int onLine(List<String> steps) {
        int i = 0, n = 0;
        if (i < steps.size() && steps.get(i).equals("SAW")) i++;
        while (i < steps.size() && n < 2 && steps.get(i).equals("DEPLOY")) { i++; n++; }
        if (n > 0 && i < steps.size() && steps.get(i).equals("PRESS")) i++;
        return i == steps.size() ? n : 0;
    }
    /** What comes off the line without a press step passes under the press all the same: not when that would flatten it. */
    private void flat() {
        Set<String> soft = new HashSet<>();
        for (Resolver.Way y : ways) if (y.kind == Resolver.Kind.STATION && y.station.equals("PRESS")) for (Resolver.In i : y.in) soft.addAll(i.any());
        for (Resolver.Way y : ways) if (y.line > 0 && !y.chain.get(y.chain.size() - 1).equals("PRESS") && soft.contains(y.out)) y.line = 0;
    }
    private static List<Resolver.In> with(List<Resolver.In> a, Resolver.In... b) { List<Resolver.In> l = new ArrayList<>(a); l.addAll(List.of(b)); return l; }
    static Resolver.Way copy(Resolver.Way w) { Resolver.Way c = new Resolver.Way(); c.kind = w.kind; c.out = w.out; c.station = w.station; c.heat = w.heat; c.recipe = w.recipe; c.word = w.word; c.block = w.block; c.makes = w.makes; c.cost = w.cost; c.in = w.in; c.grid = w.grid; c.fluids = w.fluids; c.pour = w.pour; c.first = w.first; c.chain = w.chain; c.steps = w.steps; c.loops = w.loops; c.line = w.line; c.dim = w.dim; return c; }
    /** The steps of a sequenced recipe, each as the station it needs and the input it uses up (-1 for none). Null when a step has no machine here. */
    private List<int[]> sequence(JsonObject o, List<Resolver.In> ins, List<String> stations) {
        if (!o.has("steps") || !o.has("incomplete") || ins.isEmpty()) return null;
        List<int[]> l = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("steps")) {
            JsonObject s = e.getAsJsonObject();
            String st = switch (str(s, "do")) { case "deploying" -> "DEPLOY"; case "pressing" -> "PRESS"; case "cutting" -> "SAW"; case "filling" -> "SPOUT"; default -> ""; };
            if (st.isEmpty()) return null;
            int in = -1, mb = 0;
            if (st.equals("DEPLOY")) {
                String item = str(s, "item");
                // the steps come in the order of the inputs; a tag is the next input not used yet
                for (int k = 1; k < ins.size() && in < 0; k++) if (!item.isEmpty() && ins.get(k).any().contains(item)) in = k;
                if (in < 0) { int used = 0; for (int[] q : l) used = Math.max(used, q[1]); in = Math.min(used + 1, ins.size() - 1); }
                if (in < 1) return null;
            }
            if (st.equals("SPOUT")) { mb = s.has("mb") ? s.get("mb").getAsInt() : 0; String f = str(s, "fluid"); if (!Set.of("minecraft:water", "minecraft:lava").contains(f)) return null; st = "SPOUT " + Names.path(f); }
            stations.add(st);
            l.add(new int[] {0, in, mb});
        }
        return l;
    }
    private Recipes.Grid big(JsonObject o, String id, String out, int n) {
        if (!o.has("grid")) return null;
        List<List<String>> s = new ArrayList<>();
        JsonArray g = o.getAsJsonArray("grid");
        int w = 0;
        for (JsonElement r : g) w = Math.max(w, r.getAsJsonArray().size());
        for (JsonElement r : g) for (int i = 0; i < w; i++) { JsonArray a = r.getAsJsonArray(); s.add(i < a.size() && !a.get(i).isJsonNull() ? ref(a.get(i)) : List.of()); }
        return new Recipes.Grid(id, w, g.size(), s, out, n);
    }
    private Recipes.Grid grid(JsonObject o, String id, String out, int n, List<List<String>> flat) {
        List<List<String>> s = new ArrayList<>();
        int w = 0, h;
        if (o.has("grid")) {
            JsonArray g = o.getAsJsonArray("grid");
            h = g.size();
            for (JsonElement r : g) w = Math.max(w, r.getAsJsonArray().size());
            for (JsonElement r : g) for (int i = 0; i < w; i++) { JsonArray a = r.getAsJsonArray(); s.add(i < a.size() && !a.get(i).isJsonNull() ? ref(a.get(i)) : List.of()); }
        } else {
            if (flat.isEmpty() || flat.size() > 9) return null;
            s.addAll(flat);
            w = s.size() == 1 ? 1 : s.size() <= 4 ? 2 : 3;
            h = (s.size() + w - 1) / w;
            while (s.size() < w * h) s.add(List.of());
        }
        return w == 0 || w > 3 || h > 3 ? null : new Recipes.Grid(id, w, h, s, out, n);
    }

    void sources(JsonObject root) {
        compost();
        Resolver.Way web = new Resolver.Way(); // cut with a sword, when one has been seen
        web.kind = Resolver.Kind.GATHER; web.out = "minecraft:string"; web.makes = 1; web.cost = 5; web.recipe = "source"; web.heat = ""; web.station = ""; web.word = web.block = "minecraft:cobweb"; web.in = List.of(new Resolver.In(atLeast("stone_sword"), 0.02));
        ways.add(web);
        for (var e : root.entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            String item = e.getKey(), how = str(o, "how"), dim = str(o, "dim");
            Resolver.Way w = new Resolver.Way();
            w.out = item; w.cost = o.has("effort") ? o.get("effort").getAsDouble() : 10; w.heat = ""; w.recipe = "source";
            String block = str(o, "block"), tool = str(o, "tool");
            switch (how) {
                case "mine", "gather", "crop" -> {
                    w.kind = Resolver.Kind.GATHER; w.word = block; w.block = block;
                    if (!tool.isEmpty()) w.in = List.of(new Resolver.In(atLeast(tool), 0.02));
                }
                case "hunt" -> { w.kind = Resolver.Kind.HUNT; w.word = Names.path(str(o, "mob")); }
                case "scoop" -> { w.kind = Resolver.Kind.FILL; w.word = Names.path(block); w.out = "minecraft:" + w.word + "_bucket"; w.in = List.of(new Resolver.In(List.of("minecraft:bucket"), 1)); }
                case "capture" -> { if (!item.equals("create:blaze_burner")) { if (!dim.isEmpty()) only.put(item, dim); continue; } w.kind = Resolver.Kind.CATCH; w.cost = 200; w.in = List.of(new Resolver.In(List.of("create:empty_blaze_burner"), 1)); }
                default -> { continue; } // strip is a recipe already
            }
            w.station = "";
            w.dim = dim;
            if (!dim.isEmpty()) only.put(w.out, dim);
            ways.add(w);
        }
    }
    /** Plants into bone meal, for when no skeleton is to be had. */
    private void compost() {
        Resolver.Way w = new Resolver.Way();
        w.kind = Resolver.Kind.COMPOST; w.out = "minecraft:bone_meal"; w.makes = 1; w.cost = 6; w.recipe = "composter"; w.heat = ""; w.station = "";
        List<String> any = new ArrayList<>(List.of("minecraft:kelp", "minecraft:sugar_cane", "minecraft:wheat_seeds", "minecraft:beetroot_seeds", "minecraft:sweet_berries", "minecraft:cactus", "minecraft:wheat", "minecraft:apple"));
        for (String t : "oak birch spruce jungle acacia dark_oak cherry".split(" ")) any.add("minecraft:" + t + "_sapling");
        w.in = List.of(new Resolver.In(List.copyOf(any), 22), new Resolver.In(List.of("minecraft:composter"), 0.02));
        ways.add(w);
    }
    /** This tool or any better one. */
    static List<String> atLeast(String tool) {
        int u = tool.indexOf('_');
        int t = u < 0 ? -1 : TIERS.indexOf(tool.substring(0, u));
        if (t < 0) return List.of(tool.contains(":") ? tool : "minecraft:" + tool);
        List<String> l = new ArrayList<>();
        for (int i = t; i < TIERS.size(); i++) l.add("minecraft:" + TIERS.get(i) + tool.substring(u));
        return l;
    }
    static boolean here(String dim, String now) { return dim.isEmpty() || switch (dim) { case "nether" -> now.equals("minecraft:the_nether"); case "end" -> now.equals("minecraft:the_end"); default -> now.equals("minecraft:" + dim); }; }
}
