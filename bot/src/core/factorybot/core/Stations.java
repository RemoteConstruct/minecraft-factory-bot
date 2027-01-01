package factorybot.core;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Machine modules the bot can build and use: their description (modules.json) and the ones standing in this world. */
public final class Stations implements Resolver.Ready {
    public static final class Port { public int x, y, z, keep = 8; public String kind = "container", item = "", how = ""; public double seconds = 80; public String role = ""; public int step, row = -1, col = -1; public List<String> items = List.of(); }
    public static final class Step { public String use = ""; public boolean click, cell; public int x, y, z, times = 1; public String face = ""; }
    public static final class Module {
        public String id = "", schematic = "", heat = "none";
        public List<String> station = List.of();
        public int sx, sy, sz;
        /** A wall of crafters that was found standing: the side it is filled from, and how big it is. */
        public boolean wall; public String face = ""; public int cols, rows;
        public final List<Port> input = new ArrayList<>(), output = new ArrayList<>(), fuel = new ArrayList<>();
        public final List<Step> after = new ArrayList<>();
        public Set<String> fluids = Set.of();
        /** A generator: what it can be set to, and where to click for that. */
        public List<String> makes = List.of();
        public int[] select, start, tank, filter;
        /** On a line: the lever that lets everything pass the second deployer. */
        public int[] lever;
        /** Where a bucket of what it makes on the side can be taken. */
        public int[] scoop;
        /** Where the parts of a line go in: in front of the saw, or behind it. */
        public Port entry(boolean saw) { for (Port p : input) if (p.role.equals("past_saw") != saw && !p.role.equals("held")) return p; return null; }
        /** Blocks to take out and put back when something is left in them. */
        public final List<Step> flush = new ArrayList<>();
        public int tankMax = 8000;
        /** Fills up by itself as long as somebody stays near; there is nothing to set. */
        public boolean slow;
        /** Nobody waits beside it for one piece: what lies there is fetched, the rest is found elsewhere. */
        public boolean harvest;
        /** Things a visit there saves me from digging for, and what it makes on the side that nobody needs by the thousand. */
        public List<String> saves = List.of(), waste = List.of();
        /** The block at the fluid input, when the file names it. */
        public String tankBlock = "";
        public final Map<String, Integer> testFluid = new LinkedHashMap<>();
        public String testGrid = "";
        public Port held(int step) { for (Port p : input) if (p.role.equals("held") && (p.step == step || p.step == 0 && step == 1)) return p; return null; }
        public boolean gridded() { return !input.isEmpty() && input.get(0).row >= 0; }
        boolean flows(Set<String> want) { return want.isEmpty() || fluids.contains("fluid:*") || fluids.containsAll(want); }
        public double seconds = 5;
        public final Map<String, Integer> testIn = new LinkedHashMap<>(), testOut = new LinkedHashMap<>(), testHeld = new LinkedHashMap<>();
        /** Any of these coming out proves it too. */
        public List<String> testAny = List.of();

        boolean heats(String want) { return want.isEmpty() || want.equals("none") || heat.equals("superheated") || heat.equals(want); }
    }
    /** One that stands. x y z is its lowest corner. */
    public static final class Built {
        public String id = "", dim = "", trouble = ""; /** When I noticed it. Not saved. */ long since = -1;
        public int x, y, z, turns;
        public boolean tested;
        /** Only a hand crank turns it, and that one he has to turn. */
        public boolean cranked;
        /** Batches in a row that went wrong; not saved. */
        public int stalls;
        /** When the chest of a farm was emptied last. Not saved. */
        public long reaped = -99999;
        /** The last batch came out whole: nothing of it is left inside. Not saved. */
        public boolean clean;
        /** What the tank held last. */
        public String fluid = "";
        /** The lever as I left it, for when it cannot be read off the block. */
        public boolean lever;
        /** Steps of "after" already done. */
        public int after;
    }
    public final Map<String, Module> modules = new LinkedHashMap<>();
    public final List<Built> built = new ArrayList<>();
    public String problem = "";
    /** Land where nothing may be built. */
    /** What else is spoken for besides machines. */
    java.util.function.Supplier<Care> care;
    public java.util.function.BiPredicate<Integer, Integer> barred = (x, z) -> false;

    private static int[] pos(JsonObject o) { JsonArray a = o.getAsJsonArray("pos"); return new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()}; }
    private static String str(JsonObject o, String k, String d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d; }
    private static List<String> strings(JsonElement e) { List<String> l = new ArrayList<>(); if (e == null || e.isJsonNull()) return l; if (e.isJsonPrimitive()) l.add(e.getAsString()); else for (JsonElement x : e.getAsJsonArray()) l.add(x.getAsString()); return l; }
    private static List<Port> ports(JsonObject m, String k) {
        List<Port> l = new ArrayList<>();
        if (m.has(k)) for (JsonElement e : m.getAsJsonArray(k)) { JsonObject o = e.getAsJsonObject(); Port p = new Port(); int[] q = pos(o); p.x = q[0]; p.y = q[1]; p.z = q[2]; p.kind = str(o, "kind", "container"); p.item = str(o, "item", ""); p.how = str(o, "how", ""); p.role = str(o, "role", ""); if (o.has("step")) p.step = o.get("step").getAsInt(); if (o.has("row")) p.row = o.get("row").getAsInt(); if (o.has("col")) p.col = o.get("col").getAsInt(); if (o.has("seconds_each")) p.seconds = Math.max(5, o.get("seconds_each").getAsDouble()); p.items = strings(o.get("items")); if (o.has("keep")) p.keep = o.get("keep").getAsInt(); l.add(p); }
        return l;
    }
    private static int[] spot(JsonObject o, String k, String in) { if (!o.has(k)) return null; JsonArray a = o.getAsJsonObject(k).getAsJsonArray(in); return new int[] {a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()}; }
    /** One bad module does not lose the others; what is wrong is kept in {@link #problem}. */
    public void read(String json) {
        List<String> bad = new ArrayList<>();
        Map<String, Module> in = new LinkedHashMap<>();
        JsonElement root = JsonParser.parseString(json);
        JsonArray list = root.isJsonArray() ? root.getAsJsonArray() : root.getAsJsonObject().getAsJsonArray("modules");
        for (JsonElement e : list) {
            String id = "?";
            try {
                JsonObject o = e.getAsJsonObject();
                Module m = new Module();
                id = m.id = o.get("id").getAsString();
                m.station = strings(o.get("station")); m.schematic = str(o, "schematic", "");
                JsonArray s = o.getAsJsonArray("size"); m.sx = s.get(0).getAsInt(); m.sy = s.get(1).getAsInt(); m.sz = s.get(2).getAsInt();
                m.input.addAll(ports(o, "input")); m.output.addAll(ports(o, "output")); m.fuel.addAll(ports(o, "fuel"));
                if (o.has("supports")) { JsonObject u = o.getAsJsonObject("supports"); m.heat = str(u, "heat", "none"); m.fluids = new TreeSet<>(); for (String f : strings(u.get("fluids"))) m.fluids.add(f.startsWith("fluid:") ? f : "fluid:" + f); }
                if (o.has("seconds_per_run")) m.seconds = Math.max(0.05, o.get("seconds_per_run").getAsDouble());
                if (o.has("after")) for (JsonElement a : o.getAsJsonArray("after")) {
                    JsonObject q = a.getAsJsonObject();
                    Step t = new Step();
                    int[] p;
                    if (q.has("click")) { t.click = true; JsonElement c = q.get("click"); p = c.isJsonArray() ? new int[] {c.getAsJsonArray().get(0).getAsInt(), c.getAsJsonArray().get(1).getAsInt(), c.getAsJsonArray().get(2).getAsInt()} : pos(q); }
                    else { t.use = q.get("use").getAsString(); t.cell = q.has("cell"); if (t.cell) { JsonArray c = q.getAsJsonArray("cell"); p = new int[] {c.get(0).getAsInt(), c.get(1).getAsInt(), c.get(2).getAsInt()}; } else p = pos(q); }
                    t.x = p[0]; t.y = p[1]; t.z = p[2]; t.face = str(q, "face", ""); if (q.has("times")) t.times = Math.max(1, Math.min(64, q.get("times").getAsInt()));
                    m.after.add(t);
                }
                if (o.has("test")) { JsonObject t = o.getAsJsonObject("test"); if (t.has("in")) t.getAsJsonObject("in").entrySet().forEach(x -> m.testIn.put(x.getKey(), x.getValue().getAsInt())); m.testAny = strings(t.get("out_any")); m.testGrid = str(t, "grid", ""); if (t.has("fluid")) t.getAsJsonObject("fluid").entrySet().forEach(x -> m.testFluid.put(x.getKey(), x.getValue().getAsInt())); if (t.has("held")) t.getAsJsonObject("held").entrySet().forEach(x -> m.testHeld.put(x.getKey(), x.getValue().getAsInt())); if (t.has("out")) t.getAsJsonObject("out").entrySet().forEach(x -> m.testOut.put(x.getKey(), x.getValue().getAsInt())); }
                m.makes = strings(o.get("makes"));
                m.select = spot(o, "select", "pos"); m.start = spot(o, "start", "click"); m.tank = spot(o, "fluid_input", "pos"); m.filter = spot(o, "filter", "pos"); m.lever = spot(o, "switch", "pos"); m.scoop = spot(o, "fluid_output", "pos"); if (m.scoop != null) { String f = str(o.getAsJsonObject("fluid_output"), "fluid", ""); if (f.isEmpty()) m.scoop = null; else { m.station = new ArrayList<>(m.station); m.station.add("SCOOP " + f); } }
                if (o.has("flush")) for (JsonElement a : o.getAsJsonArray("flush")) { JsonObject q = a.getAsJsonObject(); Step t = new Step(); t.use = q.get("item").getAsString(); int[] p = pos(q); t.x = p[0]; t.y = p[1]; t.z = p[2]; m.flush.add(t); }
                if (m.tank != null) m.tankBlock = str(o.getAsJsonObject("fluid_input"), "block", "");
                if (m.tank != null && o.getAsJsonObject("fluid_input").has("mb_max")) m.tankMax = o.getAsJsonObject("fluid_input").get("mb_max").getAsInt();
                m.slow = o.has("slow") && o.get("slow").getAsBoolean();
                m.harvest = o.has("harvest_only") && o.get("harvest_only").getAsBoolean(); m.saves = strings(o.get("instead_of")); m.waste = strings(o.get("waste"));
                if (!m.makes.isEmpty() && m.select == null && !m.slow) throw new IllegalArgumentException("makes things but has no place to choose them");
                if (m.input.isEmpty() && m.makes.isEmpty() || m.output.isEmpty()) throw new IllegalArgumentException("needs an input and an output");
                in.put(id, m);
            } catch (RuntimeException x) { bad.add(id + ": " + x.getMessage()); }
        }
        modules.clear();
        modules.putAll(in);
        Own.add(modules);
        problem = String.join("; ", bad);
    }
    public void load(Path f) throws IOException { if (Files.isRegularFile(f)) read(Files.readString(f)); }

    /** Offset inside a module to a place in the world, turned the way the schematic was. */
    public int[] at(Built b, int dx, int dy, int dz) {
        Module m = modules.get(b.id);
        int sx = m.sx, sz = m.sz;
        return switch (b.turns & 3) { case 1 -> new int[] {b.x + sz - 1 - dz, b.y + dy, b.z + dx}; case 2 -> new int[] {b.x + sx - 1 - dx, b.y + dy, b.z + sz - 1 - dz}; case 3 -> new int[] {b.x + dz, b.y + dy, b.z + sx - 1 - dx}; default -> new int[] {b.x + dx, b.y + dy, b.z + dz}; };
    }
    public int[] box(Built b) { Module m = modules.get(b.id); boolean t = (b.turns & 1) == 1; return new int[] {b.x, b.y, b.z, b.x + (t ? m.sz : m.sx) - 1, b.y + m.sy - 1, b.z + (t ? m.sx : m.sz) - 1}; }
    /** Compass word after turning clockwise. */
    static String turn(String face, int turns) { List<String> r = List.of("north", "east", "south", "west"); int i = r.indexOf(face); return i < 0 ? face : r.get((i + turns) & 3); }

    public String dim = "";
    public Built find(String station, String heat, Set<String> fluids) {
        Built r = null, by = null;
        boolean cold = heat.isEmpty() || heat.equals("none");
        for (Built b : built) { Module m = modules.get(b.id); if (m != null && b.tested && b.trouble.isEmpty() && b.dim.equals(dim) && m.station.contains(station) && m.heats(heat) && m.flows(fluids)) { if (Own.hand(m)) { if (by == null || by.cranked && !b.cranked || by.cranked == b.cranked && !cold && !m.heat.equals("none")) by = b; continue; } if (!cold || m.heat.equals("none")) return b; if (r == null) r = b; } }
        return r == null ? by : r; // one that is fed by hand only when there is no other; a heated one also does cold work, but needs no fuel then
    }
    /** The generator that can make this. */
    /** A farm that has had time to make something that saves the digging for this, in reach for what it holds. */
    public Built ripe(String item, double x, double z, long now) {
        for (Built b : built) { Module m = modules.get(b.id); if (m != null && b.tested && b.trouble.isEmpty() && b.dim.equals(dim) && m.saves.contains(item) && now - b.reaped > 4000 + 40 * Math.hypot(b.x - x, b.z - z)) return b; }
        return null;
    }
    public Built maker(String item) { for (Built b : built) { Module m = modules.get(b.id); if (m != null && b.tested && b.trouble.isEmpty() && b.dim.equals(dim) && !m.harvest && m.makes.contains(item)) return b; } return null; }
    /** Seen that the chest of a machine is gone: the machine is gone. */
    public void lost(String d, int x, int y, int z) {
        built.removeIf(b -> { Module m = modules.get(b.id); if (m == null || !b.dim.equals(d)) return false;
            for (List<Port> l : List.of(m.input, m.output)) for (Port p : l) { int[] w = at(b, p.x, p.y, p.z); if (w[0] == x && w[1] == y && w[2] == z) return true; }
            return false; });
    }
    /** Does this place belong to a machine? */
    public boolean inside(String d, int x, int y, int z) { for (Built b : built) if (b.dim.equals(d) && modules.containsKey(b.id)) { int[] q = box(b); if (x >= q[0] && x <= q[3] && y >= q[1] && y <= q[4] && z >= q[2] && z <= q[5]) return true; } return false; }
    @Override public boolean has(String station, String heat, Set<String> fluids) { return find(station, heat, fluids) != null; }
    /** Frozen for the solver thread. */
    public Resolver.Ready freeze() {
        List<Object[]> l = new ArrayList<>();
        for (Built b : built) { Module m = modules.get(b.id); if (m != null && b.tested && b.trouble.isEmpty() && b.dim.equals(dim)) l.add(new Object[] {m}); }
        return (s, h, f) -> { for (Object[] o : l) { Module m = (Module) o[0]; if (m.station.contains(s) && m.heats(h) && m.flows(f)) return true; } return false; };
    }
    /** A module that would provide a station, smallest first. */
    public Module offering(String station, String heat) { Module r = null; for (Module m : modules.values()) if ((!Own.hand(m) || Own.planned(m)) && m.station.contains(station) && m.heats(heat) && (r == null || m.sx * m.sz < r.sx * r.sz)) r = m; return r; }

    public JsonArray toJson() {
        JsonArray a = new JsonArray();
        for (Built b : built) { if (b.id.equals(Wall.ID)) continue; JsonObject o = new JsonObject(); o.addProperty("id", b.id); if (b.cranked) o.addProperty("cranked", true); o.addProperty("dimension", b.dim); o.addProperty("x", b.x); o.addProperty("y", b.y); o.addProperty("z", b.z); o.addProperty("turns", b.turns); o.addProperty("tested", b.tested); o.addProperty("after", b.after); o.addProperty("trouble", b.trouble); o.addProperty("fluid", b.fluid); if (b.lever) o.addProperty("lever", true); a.add(o); }
        return a;
    }
    /** Not the machine's fault: I did not get at something or did not hit it. */
    static boolean mine(String why) { return why.matches("(?s).*(I cannot get at it|cannot get (to|at|the crosshair)|no way (there|to)|it took too long|it keeps closing|stuck: nothing happened|a clear look).*"); }
    /** What went wrong by my own clumsiness is worth another try after ten minutes, and with a new build of me at once. */
    void again(long tick) {
        for (Built b : built) if (!b.trouble.isEmpty() && mine(b.trouble) && (b.since < 0 || tick - b.since > 12000 || tick < b.since)) { b.trouble = ""; b.stalls = 0; b.tested = true; b.since = tick; }
    }
    public void fromJson(JsonArray a) {
        built.clear();
        for (JsonElement e : a) { JsonObject o = e.getAsJsonObject(); Built b = new Built(); b.id = o.get("id").getAsString(); b.cranked = o.has("cranked"); b.dim = o.get("dimension").getAsString(); b.x = o.get("x").getAsInt(); b.y = o.get("y").getAsInt(); b.z = o.get("z").getAsInt(); b.turns = o.get("turns").getAsInt(); b.tested = o.get("tested").getAsBoolean(); b.after = o.get("after").getAsInt(); b.trouble = str(o, "trouble", ""); b.fluid = str(o, "fluid", ""); b.lever = o.has("lever") && o.get("lever").getAsBoolean(); built.add(b); }
    }
}
