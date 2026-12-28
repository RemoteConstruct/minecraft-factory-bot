package factorybot.core;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** The big plan (plan.json) and how far this world has come with it. The file is data: only the kinds of work listed here can come out of it. */
public final class Plan {
    public static final class Act { public String kind = "", what = "", room = "", text = ""; public int count = 1, up; public final Map<String, String> args = new TreeMap<>(); public String toString() { return kind + (what.isEmpty() ? "" : " " + (count > 1 ? count + " " : "") + what); } }
    public static final class Step {
        public String id = "", title = "", why = "", ask = "", status = "ready", module = "", other = "";
        /** Nice to have: no longer than this at a time, then the plan goes on and comes back to it later. */
        public int minutes;
        public int phase;
        public boolean high, medium;
        public final List<String> after = new ArrayList<>();
        public final List<Act> acts = new ArrayList<>();
        public final Map<String, Integer> have = new TreeMap<>(), materials = new TreeMap<>();
        /** "chests ready, vaults untested" counts, "designed, not proven" does not. */
        public boolean ready() { return status.isEmpty() || status.contains("ready") && !status.startsWith("not"); }
    }
    public final List<Step> steps = new ArrayList<>();
    public String problem = "";
    public Path folder;

    // --- progress in this world
    public boolean on;
    public final Set<String> finished = new LinkedHashSet<>(), skipped = new LinkedHashSet<>(), allowed = new HashSet<>();
    /** Finished parts of steps, as "step/number". */
    public final Set<String> parts = new HashSet<>();
    public final Map<String, Integer> fails = new HashMap<>();
    public int[] castle;
    /** Where the plan began. */
    public int[] start;
    public String startDim = "";
    public final Map<String, Integer> misses = new LinkedHashMap<>();

    private static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }
    public void load(Path f) throws IOException { if (!Files.isRegularFile(f)) { problem = "there is no " + f; return; } folder = f.toAbsolutePath().getParent(); read(Files.readString(f)); }
    public void read(String json) {
        List<String> bad = new ArrayList<>();
        List<Step> l = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("steps")) {
            Step s = new Step();
            try {
                JsonObject o = e.getAsJsonObject();
                s.id = o.get("id").getAsString();
                if (!s.id.matches("[A-Za-z0-9_.\\-]{1,64}")) throw new IllegalArgumentException("odd id");
                s.title = str(o, "title"); s.why = str(o, "why"); s.status = str(o, "status"); s.other = str(o, "alternatives");
                String a = str(o, "ask"); s.ask = a.equals("false") || a.equals("None") ? "" : a.equals("true") ? s.title + "?" : a;
                if (o.has("minutes")) s.minutes = Math.max(1, o.get("minutes").getAsInt());
                s.high = str(o, "danger").equals("high"); s.medium = str(o, "danger").equals("medium");
                if (o.has("phase")) s.phase = o.get("phase").getAsInt();
                if (o.has("after") && o.get("after").isJsonArray()) for (JsonElement x : o.getAsJsonArray("after")) s.after.add(x.getAsString());
                if (o.has("done") && o.get("done").isJsonObject()) {
                    JsonObject d = o.getAsJsonObject("done");
                    s.module = str(d, "module");
                    if (d.has("have")) d.getAsJsonObject("have").entrySet().forEach(x -> s.have.put(x.getKey(), x.getValue().getAsInt()));
                }
                if (o.has("materials") && o.get("materials").isJsonObject()) o.getAsJsonObject("materials").entrySet().forEach(x -> { try { s.materials.put(x.getKey(), x.getValue().getAsInt()); } catch (RuntimeException z) { /* a note, not a number */ } });
                for (JsonElement x : o.getAsJsonArray("do")) s.acts.add(act(x.getAsJsonObject()));
                l.add(s);
            } catch (RuntimeException x) { bad.add(s.id + ": " + x.getMessage()); }
        }
        Set<String> ids = new HashSet<>();
        for (Step s : l) ids.add(s.id);
        for (Step s : l) for (String a : s.after) if (!ids.contains(a)) bad.add(s.id + " waits for " + a + ", which does not exist");
        steps.clear(); steps.addAll(l);
        problem = String.join("; ", bad);
    }
    private static final List<String> KINDS = List.of("get", "order", "place_storage", "build_module", "build", "sort_storage", "collect_all", "note");
    private static Act act(JsonObject o) {
        Act a = new Act();
        for (String k : KINDS) if (o.has(k)) { a.kind = k; break; }
        if (a.kind.isEmpty()) throw new IllegalArgumentException("unknown kind of work " + o.keySet());
        if (a.kind.equals("order")) {
            JsonObject q = o.getAsJsonObject("order");
            a.what = q.get("task").getAsString();
            for (String k : q.keySet()) if (!k.equals("task")) a.args.put(k, q.get(k).isJsonPrimitive() ? q.get(k).getAsString() : q.get(k).toString());
            if (q.has("count")) a.count = q.get("count").getAsInt();
            if (!Set.of("farm", "home_bed", "hunt", "home", "claim", "portal", "stow", "sleep", "go_home", "scan_chests").contains(a.what)) throw new IllegalArgumentException("order " + a.what + " is not allowed in a plan");
        } else if (a.kind.equals("place_storage")) a.count = o.get(a.kind).getAsInt();
        else if (a.kind.equals("note")) a.text = o.get(a.kind).getAsString();
        else {
            a.what = o.get(a.kind).getAsString();
            if (!a.what.matches("[A-Za-z0-9_.:/\\-]{1,128}")) throw new IllegalArgumentException("odd name");
            if (a.kind.equals("get") && !a.what.contains(":")) a.what = "minecraft:" + a.what;
        }
        if (o.has("count")) a.count = Math.max(1, Math.min(100000, o.get("count").getAsInt()));
        if (o.has("up")) a.up = o.get("up").getAsInt();
        a.room = str(o, "room");
        return a;
    }
    public Step step(String id) { for (Step s : steps) if (s.id.equals(id)) return s; return null; }
    public boolean over(String id) { return finished.contains(id) || skipped.contains(id); }
    /** Everything this one waits for is behind us. A failed step holds up only what depends on it. */
    public boolean open(Step s) { if (over(s.id)) return false; if (s.high && step("armor") != null && s.after.contains("armor") && !over("armor")) return false; for (String a : s.after) if (step(a) != null && !over(a) && !aside(a)) return false; return true; }
    /** Failed three times, and what comes after it can do without: a machine that only gives one more way of making things, food, comfort. It stays on the list and is tried again later. */
    public boolean aside(String id) { Step s = step(id); return s != null && fails.getOrDefault(id, 0) >= 3 && (!s.module.isEmpty() || Set.of("bed", "food", "food2", "armor").contains(id)); }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("on", on);
        o.add("finished", list(finished)); o.add("skipped", list(skipped)); o.add("parts", list(parts)); o.add("allowed", list(allowed));
        JsonObject f = new JsonObject(); fails.forEach(f::addProperty); o.add("fails", f);
        JsonObject m = new JsonObject(); misses.forEach(m::addProperty); o.add("misses", m);
        if (start != null) { JsonArray c = new JsonArray(); for (int v : start) c.add(v); o.add("start", c); o.addProperty("start_dim", startDim); }
        if (castle != null) { JsonArray c = new JsonArray(); for (int v : castle) c.add(v); o.add("castle", c); }
        return o;
    }
    private static JsonArray list(Collection<String> c) { JsonArray a = new JsonArray(); c.forEach(a::add); return a; }
    public void reset() { on = false; finished.clear(); skipped.clear(); parts.clear(); allowed.clear(); fails.clear(); misses.clear(); castle = null; start = null; }
    public void fromJson(JsonObject o) {
        reset();
        for (JsonElement e : o.getAsJsonArray("finished")) finished.add(e.getAsString());
        for (JsonElement e : o.getAsJsonArray("skipped")) skipped.add(e.getAsString());
        for (JsonElement e : o.getAsJsonArray("parts")) parts.add(e.getAsString());
        for (JsonElement e : o.getAsJsonArray("allowed")) allowed.add(e.getAsString());
        o.getAsJsonObject("fails").entrySet().forEach(e -> fails.put(e.getKey(), e.getValue().getAsInt()));
        o.getAsJsonObject("misses").entrySet().forEach(e -> misses.put(e.getKey(), e.getValue().getAsInt()));
        if (o.has("start")) { JsonArray c = o.getAsJsonArray("start"); start = new int[] {c.get(0).getAsInt(), c.get(1).getAsInt(), c.get(2).getAsInt()}; startDim = str(o, "start_dim"); }
        if (o.has("castle")) { JsonArray c = o.getAsJsonArray("castle"); castle = new int[] {c.get(0).getAsInt(), c.get(1).getAsInt(), c.get(2).getAsInt()}; }
        on = o.get("on").getAsBoolean();
    }
}
