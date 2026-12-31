package factorybot.core;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Loads item_routes.json and answers "what do I need for X, given what I own". */
public final class Recipes {
    /** A crafting grid recipe. Each slot lists the item ids that fit; empty list = leave empty. */
    public record Grid(String recipe, int w, int h, List<List<String>> slots, String out, int count) {
        public boolean small() { return w <= 2 && h <= 2; }
    }
    /** Eight stones make a furnace, but eight of one certain stone make another furnace by a recipe of their own: that stone is taken off the list of the first. */
    public static void distinct(Map<String, List<Grid>> all) {
        Map<String, String> own = new HashMap<>();
        for (List<Grid> l : all.values()) for (Grid g : l) { List<String> u = uniform(g); if (u != null && u.size() == 1) own.putIfAbsent(mask(g) + u.get(0), g.out()); }
        for (List<Grid> l : all.values()) for (int i = 0; i < l.size(); i++) {
            Grid g = l.get(i); List<String> u = uniform(g);
            if (u == null || u.size() < 2) continue;
            List<String> left = new ArrayList<>(u); String m = mask(g);
            left.removeIf(o -> own.containsKey(m + o) && !own.get(m + o).equals(g.out()));
            if (left.isEmpty() || left.size() == u.size()) continue;
            List<List<String>> s = new ArrayList<>(); for (List<String> o : g.slots()) s.add(o.isEmpty() ? o : List.copyOf(left));
            l.set(i, new Grid(g.recipe(), g.w(), g.h(), s, g.out(), g.count()));
        }
    }
    static List<String> uniform(Grid g) { List<String> u = null; for (List<String> o : g.slots()) if (!o.isEmpty()) { if (u == null) u = o; else if (!u.equals(o)) return null; } return u; }
    static String mask(Grid g) { StringBuilder s = new StringBuilder().append(g.w()).append('x').append(g.h()); for (List<String> o : g.slots()) s.append(o.isEmpty() ? '.' : '#'); return s.toString(); }
    /** The game's own recipe book (what JEI shows a player). May be null. */
    public interface Book {
        /** Groups of blocks that a Chipped table turns into one another. */
        default List<List<String>> chipped() { return List.of(); }
        List<Grid> making(String item);
        /** Everything at once, for the resolver. */
        default Collection<Grid> all() { return List.of(); }
        default Collection<Resolver.Cook> smelting() { return List.of(); }
        /** Ticks that one of these takes in a furnace, blast_furnace or smoker; 0 when it does not cook in there. */
        default int cookTicks(String in, String out, String oven) { return oven.equals("furnace") ? 200 : 0; }
    }

    public static final class Route {
        public String id, tier = "", station = "", recipe = "", source = "", type = "", heat = "";
        public double makes = 1;
        public Map<String, Double> inputs = Map.of();
        public Grid grid;
    }
    public static final class Make {
        public String item, station, recipe;
        public int runs;
        public double makes;
        public Grid grid;
        /** Item picked for each grid slot, "" = empty. */
        public List<String> pick = List.of();
        public Map<String, Integer> inputs = new LinkedHashMap<>();
        public String toString() { return runs + "x " + recipe + " @" + station + " -> " + item; }
    }
    public static final class Plan {
        public final List<Make> steps = new ArrayList<>();
        /** Still to be found: item to amount. */
        public final Map<String, Double> missing = new LinkedHashMap<>();
        /** Taken from what was owned at the start. */
        public final Map<String, Integer> used = new LinkedHashMap<>();
        public boolean complete() { return missing.isEmpty(); }
        /** Everything can be done by hand at a table or furnace. */
        public boolean byHand() { return steps.stream().allMatch(s -> s.station.equals("CRAFT") || s.station.equals("SMELT")); }
    }

    public final Map<String, Route> routes = new HashMap<>();
    public Book book;
    /** Complete recipe list; when present the resolver uses only this. */
    public Pack pack;

    public static Recipes load(Path f) throws IOException {
        try (Reader r = new InputStreamReader(new BufferedInputStream(Files.newInputStream(f)), StandardCharsets.UTF_8)) { return load(r); }
    }
    public static Recipes load(Reader in) throws IOException {
        Recipes db = new Recipes();
        JsonReader r = new JsonReader(in);
        r.beginObject();
        while (r.hasNext()) {
            Route o = new Route();
            o.id = r.nextName();
            JsonObject j = JsonParser.parseReader(r).getAsJsonObject();
            o.tier = str(j, "tier"); o.station = str(j, "station"); o.recipe = str(j, "recipe"); o.source = str(j, "source"); o.type = str(j, "type"); o.heat = str(j, "heat");
            if (j.has("makes")) o.makes = j.get("makes").getAsDouble();
            if (j.has("inputs")) {
                o.inputs = new LinkedHashMap<>();
                for (var e : j.getAsJsonObject("inputs").entrySet()) o.inputs.put(e.getKey(), e.getValue().getAsDouble());
            }
            if (o.station.equals("CRAFT")) o.grid = grid(o, j);
            db.routes.put(o.id, o);
        }
        r.endObject();
        return db;
    }
    private static String str(JsonObject j, String k) { return j.has(k) && j.get(k).isJsonPrimitive() ? j.get(k).getAsString() : ""; }

    private static Grid grid(Route o, JsonObject j) {
        List<List<String>> s = new ArrayList<>();
        int w = 0, h = 0;
        if (j.has("grid") && j.get("grid").isJsonArray()) {
            JsonArray g = j.getAsJsonArray("grid");
            h = g.size();
            for (JsonElement row : g) w = Math.max(w, row.getAsJsonArray().size());
            for (JsonElement row : g) for (int i = 0; i < w; i++) {
                JsonArray a = row.getAsJsonArray();
                s.add(i < a.size() && !a.get(i).isJsonNull() ? List.of(a.get(i).getAsString()) : List.of());
            }
        } else {
            for (var e : o.inputs.entrySet()) for (int i = 0; i < Math.round(e.getValue()); i++) s.add(List.of(e.getKey()));
            if (s.size() > 9 || s.isEmpty()) return null;
            w = s.size() <= 1 ? 1 : s.size() <= 4 ? 2 : 3;
            h = (s.size() + w - 1) / w;
            while (s.size() < w * h) s.add(List.of());
        }
        if (w > 3 || h > 3 || w == 0) return null;
        return new Grid(o.recipe, w, h, s, o.id, (int) Math.max(1, Math.round(o.makes)));
    }

    // --- solver -----------------------------------------------------------------------------------

    private final Map<String, Double> costs = new HashMap<>();
    /** Rough effort to get one of something from nothing. */
    double effort(String id) {
        Double c = costs.get(id);
        if (c != null) return c;
        costs.put(id, 1e5); // guards against a loop
        Route r = routes.get(id);
        double v;
        if (r == null) v = 400;
        else if (r.inputs.isEmpty()) v = switch (r.tier) { case "LOOTED" -> 300; case "NO-RECIPE" -> 5000; case "HUNTED" -> 12; default -> common(id) ? 1 : 4; };
        else {
            v = r.station.equals("CRAFT") ? 0.2 : r.station.equals("SMELT") ? 1.5 : 8;
            for (var e : r.inputs.entrySet()) v += effort(e.getKey()) * e.getValue() / Math.max(0.01, r.makes);
        }
        costs.put(id, v);
        return v;
    }
    private static boolean common(String id) {
        String p = Names.path(id);
        return id.startsWith("minecraft:") && (p.contains("oak_log") || p.contains("birch_log") || p.contains("spruce_log") || p.contains("cobblestone") || p.contains("dirt") || p.equals("sand") || p.equals("coal"));
    }

    public Plan solve(String item, int n, Map<String, Integer> own) {
        Plan p = new Plan();
        need(item, n, new HashMap<>(own), p, new HashSet<>(), true, own);
        return p;
    }

    private void need(String item, double amount, Map<String, Integer> own, Plan p, Set<String> stack, boolean top, Map<String, Integer> start) {
        if (item.startsWith("fluid:") || item.startsWith("vein:")) { fluid(item, amount, own, p, stack, start); return; }
        int n = (int) Math.ceil(amount - 1e-9);
        if (!top) { // asked for n MORE of the top item, so what is owned of it does not count
            int have = Math.min(n, own.getOrDefault(item, 0));
            if (have > 0) {
                own.merge(item, -have, Integer::sum);
                int fromStart = Math.min(have, start.getOrDefault(item, 0) - p.used.getOrDefault(item, 0));
                if (fromStart > 0) p.used.merge(item, fromStart, Integer::sum);
                n -= have;
            }
        }
        if (n <= 0) return;
        if (stack.contains(item) || stack.size() > 30) { p.missing.merge(item, (double) n, Double::sum); return; }
        Route r = routes.get(item);
        if (r != null && byMining(r)) { p.missing.merge(item, (double) n, Double::sum); return; }
        List<Grid> gs = new ArrayList<>();
        if (book != null) gs.addAll(book.making(item));
        if (gs.isEmpty() && r != null && r.grid != null) gs.add(r.grid);
        stack.add(item);
        Grid best = null;
        double bc = 1e8;
        for (Grid g : gs) {
            double c = 0.2;
            int runs = (n + g.count - 1) / g.count;
            for (String s : choose(g, runs, own, stack)) if (!s.isEmpty()) c += own.getOrDefault(s, 0) >= runs ? 0.01 : stack.contains(s) ? 1e6 : effort(s);
            c /= g.count;
            if (c < bc) { bc = c; best = g; }
        }
        boolean machine = r != null && !r.inputs.isEmpty() && !r.station.equals("CRAFT") && !r.station.isEmpty();
        if (machine) {
            double c = r.station.equals("SMELT") ? 1.5 : 8;
            for (var e : r.inputs.entrySet()) c += own.getOrDefault(e.getKey(), 0) >= e.getValue() ? 0.01 : stack.contains(e.getKey()) ? 1e6 : effort(e.getKey()) * e.getValue();
            c /= Math.max(0.01, r.makes);
            if (c < bc) { bc = c; best = null; } else machine = false;
        }
        double raw = r == null || r.inputs.isEmpty() ? effort(item) : 1e7;
        if (best == null && !machine || bc >= raw && bc > 3) { stack.remove(item); p.missing.merge(item, (double) n, Double::sum); return; }

        Make m = new Make();
        m.item = item;
        if (best != null) {
            m.station = "CRAFT"; m.recipe = best.recipe; m.grid = best; m.makes = best.count;
            m.runs = (n + best.count - 1) / best.count;
            m.pick = choose(best, m.runs, own, stack);
            for (String s : m.pick) if (!s.isEmpty()) m.inputs.merge(s, m.runs, Integer::sum);
        } else {
            m.station = r.station; m.recipe = r.recipe; m.makes = r.makes;
            m.runs = (int) Math.ceil(n / Math.max(0.01, r.makes) - 1e-9);
            for (var e : r.inputs.entrySet()) m.inputs.put(e.getKey(), (int) Math.ceil(e.getValue() * m.runs - 1e-9));
        }
        for (var e : m.inputs.entrySet()) {
            double q = best == null && r != null && e.getKey().startsWith("fluid:") ? r.inputs.get(e.getKey()) * m.runs : e.getValue();
            need(e.getKey(), q, own, p, stack, false, start);
        }
        stack.remove(item);
        p.steps.add(m);
        int extra = (int) Math.floor(m.runs * m.makes + 1e-9) - n;
        if (extra > 0) own.merge(item, extra, Integer::sum);
    }

    /** The data makes ores with a drill, but a player can also just mine them. */
    private static boolean byMining(Route r) {
        for (String k : r.inputs.keySet()) if (k.startsWith("vein:")) return true;
        return false;
    }
    private void fluid(String item, double amount, Map<String, Integer> own, Plan p, Set<String> stack, Map<String, Integer> start) {
        Route r = routes.get(item);
        if (r == null || r.inputs.isEmpty() || stack.contains(item)) { p.missing.merge(item, amount, Double::sum); return; }
        Make m = new Make();
        m.item = item; m.station = r.station; m.recipe = r.recipe; m.makes = r.makes;
        m.runs = (int) Math.ceil(amount / Math.max(1e-4, r.makes) - 1e-9);
        stack.add(item);
        for (var e : r.inputs.entrySet()) {
            m.inputs.put(e.getKey(), (int) Math.ceil(e.getValue() * m.runs - 1e-9));
            need(e.getKey(), e.getValue() * m.runs, own, p, stack, false, start);
        }
        stack.remove(item);
        p.steps.add(m);
    }

    /** Pick an item for every slot, using what is owned before anything else. */
    private List<String> choose(Grid g, int runs, Map<String, Integer> own, Set<String> stack) {
        Map<String, Integer> taken = new HashMap<>();
        List<String> out = new ArrayList<>();
        String lastNew = null;
        for (List<String> opt : g.slots) {
            if (opt.isEmpty()) { out.add(""); continue; }
            String pick = null;
            int bestHave = 0;
            for (String o : opt) {
                int have = own.getOrDefault(o, 0) - taken.getOrDefault(o, 0);
                if (have >= runs && have > bestHave) { bestHave = have; pick = o; }
            }
            if (pick == null && lastNew != null && opt.contains(lastNew)) pick = lastNew;
            if (pick == null) {
                double b = 1e18;
                for (String o : opt) {
                    double c = stack.contains(o) ? 1e9 : effort(o);
                    // something we can make from what we hold, such as planks from logs in the bag
                    Route r = routes.get(o);
                    if (r != null && c < 1e9 && !r.inputs.isEmpty() && r.inputs.keySet().stream().allMatch(k -> own.getOrDefault(k, 0) > 0)) c *= 0.01;
                    if (c < b) { b = c; pick = o; }
                }
                lastNew = pick;
            }
            taken.merge(pick, runs, Integer::sum);
            out.add(pick);
        }
        return out;
    }
}
