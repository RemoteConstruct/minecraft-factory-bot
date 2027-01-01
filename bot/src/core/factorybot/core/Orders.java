package factorybot.core;

import com.google.gson.*;
import java.util.*;

/** Checks and builds jobs from outside: the link folder and the /bot chat command. Unknown names and fields are refused. */
public final class Orders {
    private Orders() {}
    public static final class Bad extends Exception { public Bad(String m) { super(m); } }
    public static final class Order {
        public String id = "", task = "", mode = "replace";
        public final Map<String, Object> args = new LinkedHashMap<>();
        Integer i(String k) { Object o = args.get(k); return o == null ? null : ((Number) o).intValue(); }
        int i(String k, int d) { Integer v = i(k); return v == null ? d : v; }
        String s(String k) { return (String) args.get(k); }
    }
    /** type: i = whole number with limits, s = short text, w = word (registry id or group name). A leading ! means required. */
    private record Arg(String name, char type, boolean req, int lo, int hi) {}
    private static final Map<String, List<Arg>> SPEC = new LinkedHashMap<>();
    private static void spec(String task, String... as) {
        List<Arg> l = new ArrayList<>();
        for (String a : as) {
            boolean r = a.startsWith("!");
            String[] p = a.substring(r ? 1 : 0).split(" ");
            l.add(new Arg(p[0], p[1].charAt(0), r, p.length > 2 ? Integer.parseInt(p[2]) : 0, p.length > 3 ? Integer.parseInt(p[3]) : 0));
        }
        SPEC.put(task, l);
    }
    private static final int W = 29999999;
    static {
        spec("goto", "!x i " + -W + " " + W, "y i -2032 2031", "!z i " + -W + " " + W, "radius i 0 64");
        spec("explore", "seconds i 0 7200", "legs i 0 500", "heading i -360 360");
        spec("gather", "!what w", "count i 1 2304");
        spec("hunt", "count i 1 64");
        spec("scan_chests", "radius i 1 256");
        spec("deposit", "!what w", "count i 0 2304", "x i " + -W + " " + W, "y i -2032 2031", "z i " + -W + " " + W);
        spec("withdraw", "!what w", "count i 1 2304", "x i " + -W + " " + W, "y i -2032 2031", "z i " + -W + " " + W);
        spec("move_store", "x i " + -W + " " + W, "y i -2032 2031", "z i " + -W + " " + W);
        spec("craft", "!what w", "count i 1 2304");
        spec("smelt", "!what w", "count i 1 64");
        spec("place", "!what w", "!x i " + -W + " " + W, "!y i -2032 2031", "!z i " + -W + " " + W, "face w");
        spec("mine", "!x i " + -W + " " + W, "!y i -2032 2031", "!z i " + -W + " " + W);
        spec("follow", "!who w");
        spec("idle", "seconds i 0 7200");
        spec("get", "!what w", "count i 1 100000");
        spec("restock");
        spec("deliver", "!what w", "count i 1 2304");
        spec("where", "!what w");
        spec("module", "!what w", "x i " + -W + " " + W, "y i -2032 2031", "z i " + -W + " " + W, "rotation i 0 270");
        spec("stow");
        spec("plan", "what w", "step w");
        spec("claim", "what w", "radius i 0 8");
        spec("build", "!what w", "x i " + -W + " " + W, "y i -2032 2031", "z i " + -W + " " + W, "rotation i 0 270");
        spec("finish", "what w"); spec("next");
        spec("tank", "!what w", "count i 1 64");
        spec("cannon", "what w", "x i " + -W + " " + W, "y i -2032 2031", "z i " + -W + " " + W, "file w");
        spec("farm"); spec("home_bed"); spec("sleep"); spec("shelter"); spec("go_home"); spec("recover_items", "x i " + -W + " " + W, "y i -2032 2031", "z i " + -W + " " + W);
        spec("grave", "!x i " + -W + " " + W, "!y i -2032 2031", "!z i " + -W + " " + W, "dimension w");
        spec("pour", "!what w", "!x i " + -W + " " + W, "!y i -2032 2031", "!z i " + -W + " " + W);
        spec("use", "!what w", "!x i " + -W + " " + W, "!y i -2032 2031", "!z i " + -W + " " + W, "face w", "times i 1 64");
        spec("avoid", "!x i " + -W + " " + W, "!y i -2032 2031", "!z i " + -W + " " + W);
        spec("need", "!what w", "count i 1 100000");
        spec("sethome"); spec("map"); spec("stop"); spec("pause"); spec("resume"); spec("status");
        spec("leave", "what w", "time w", "minutes i 1 1440", "quit w"); spec("quit", "what w", "time w", "minutes i 1 1440");
    }
    /** Argument names in the order they are typed, empty for unknown tasks. */
    public static List<String> argNames(String task) { List<Arg> l = SPEC.get(task); return l == null ? List.of() : l.stream().map(Arg::name).toList(); }
    /** Name and JSON type of every argument. */
    static List<String[]> args(String task) { return SPEC.get(task).stream().map(a -> new String[] {a.name, a.type == 'i' ? "integer" : "string"}).toList(); }
    static String describe(String task) { StringJoiner j = new StringJoiner(", "); for (Arg a : SPEC.get(task)) j.add(a.name + (a.req ? "" : "?")); return j.toString(); }
    public static Set<String> names() { return SPEC.keySet(); }
    private static final Set<String> MODES = Set.of("replace", "push", "queue");

    private static Object value(Arg a, String v) throws Bad {
        if (a.type == 'i') {
            int n;
            try { n = Integer.parseInt(v); } catch (NumberFormatException e) { throw new Bad(a.name + " must be a whole number"); }
            if (n < a.lo || n > a.hi) throw new Bad(a.name + " must be between " + a.lo + " and " + a.hi);
            return n;
        }
        if (!v.matches("[A-Za-z0-9_.:/\\-]{1,128}")) throw new Bad(a.name + " has characters that are not allowed");
        return a.name.equals("who") ? v : v.toLowerCase(Locale.ROOT);
    }

    /** {"id":"c1","task":"goto","args":{"x":1,"z":2},"mode":"replace"} */
    public static Order fromJson(String line) throws Bad {
        if (line.length() > 8192) throw new Bad("too long");
        JsonObject j;
        try { j = JsonParser.parseString(line).getAsJsonObject(); } catch (RuntimeException e) { throw new Bad("not a JSON object"); }
        Order o = new Order();
        for (String k : j.keySet()) if (!Set.of("id", "task", "args", "mode", "time", "note").contains(k)) throw new Bad("unknown field " + k);
        o.id = text(j, "id");
        if (!o.id.matches("[A-Za-z0-9_.\\-]{1,64}")) { o.id = ""; throw new Bad("id must be 1 to 64 letters, digits, dots, dashes"); }
        try {
            o.task = text(j, "task");
            List<Arg> spec = SPEC.get(o.task);
            if (spec == null) throw new Bad("unknown task " + o.task.replaceAll("[^A-Za-z0-9_]", "?"));
            if (j.has("mode")) o.mode = text(j, "mode");
            if (!MODES.contains(o.mode)) throw new Bad("mode must be replace, push or queue");
            JsonObject a = !j.has("args") ? new JsonObject() : j.get("args").isJsonObject() ? j.getAsJsonObject("args") : null;
            if (a == null) throw new Bad("args must be an object");
            for (String key : a.keySet()) {
                String k = key.equals("facing") && !a.has("face") ? "face" : key;
                Arg s = spec.stream().filter(x -> x.name.equals(k)).findFirst().orElseThrow(() -> new Bad("unknown argument " + k.replaceAll("[^A-Za-z0-9_]", "?") + " for " + o.task));
                if (!a.get(key).isJsonPrimitive()) throw new Bad(k + " must be a plain value");
                String v = a.get(key).getAsString();
                if (s.type == 'i' && v.endsWith(".0")) v = v.substring(0, v.length() - 2);
                o.args.put(k, value(s, v));
            }
            check(o, spec);
            return o;
        } catch (Bad e) { throw new Named(o.id, e.getMessage()); }
    }
    /** A refusal that still knows which order it was about. */
    public static final class Named extends RuntimeException { public final String id; Named(String id, String m) { super(m); this.id = id; } }
    private static String text(JsonObject j, String k) throws Bad {
        if (!j.has(k) || !j.get(k).isJsonPrimitive()) throw new Bad("missing " + k);
        return j.get(k).getAsString();
    }
    private static void check(Order o, List<Arg> spec) throws Bad {
        for (Arg a : spec) if (a.req && !o.args.containsKey(a.name)) throw new Bad(o.task + " needs " + a.name);
        if (o.args.containsKey("x") != o.args.containsKey("z")) throw new Bad("x and z go together");
        if (Set.of("deposit", "withdraw", "build", "module").contains(o.task) && o.args.containsKey("x") != o.args.containsKey("y")) throw new Bad("give x, y and z or none of them");
        if (o.args.containsKey("rotation") && o.i("rotation") % 90 != 0) throw new Bad("rotation must be 0, 90, 180 or 270");
        if (o.task.equals("deposit") && !Set.of("all", "junk").contains(o.s("what")) || Set.of("withdraw", "craft", "smelt", "place", "need", "get").contains(o.task)) {
            String w = o.s("what");
            if (!w.contains(":")) o.args.put("what", "minecraft:" + w);
        }
    }

    /** "deliver 3 Iron Ingots" and "get iron ingot 3" as people type them: the words of the name become one, the number goes last. */
    private static String[] plain(String[] p) {
        if (p.length < 3 || !Set.of("deliver", "where", "get", "need", "craft").contains(p[0].toLowerCase(Locale.ROOT))) return p;
        List<String> name = new ArrayList<>(); String n = "";
        for (int i = 1; i < p.length; i++) { if (n.isEmpty() && (i == 1 || i == p.length - 1) && p[i].matches("\\d+")) n = p[i]; else if (!p[i].matches("(?i)a|an|the|some|of|me|is|are|my")) name.add(p[i].toLowerCase(Locale.ROOT)); }
        if (name.isEmpty()) return p;
        String w = String.join("_", name);
        return n.isEmpty() ? new String[] {p[0], w} : new String[] {p[0], w, n};
    }
    /** Chat form: "goto 10 64 -20", "gather logs 16", "deposit junk". */
    public static Order fromChat(String line) throws Bad {
        String[] p = plain(line.trim().split("\\s+"));
        Order o = new Order();
        o.task = p[0].toLowerCase(Locale.ROOT);
        if (o.task.equals("home")) o.task = "go_home";
        if (o.task.equals("scan")) o.task = "scan_chests";
        // "mine stone 30" is how people say it; "mine 10 64 -5" is one block at a place
        if (o.task.equals("mine") && p.length > 1 && !p[1].matches("[-~^]?\\d*")) o.task = "gather";
        List<Arg> spec = SPEC.get(o.task);
        if (spec == null) throw new Bad("I do not know \"" + p[0] + "\". Try: " + String.join(", ", SPEC.keySet()));
        List<Arg> order = spec;
        if (Set.of("leave", "quit").contains(o.task) && p.length > 3) p = new String[] {p[0], p[1], String.join("", Arrays.copyOfRange(p, 2, p.length))}; // in 2h 30m
        if (o.task.equals("goto") && p.length == 3) order = List.of(spec.get(0), spec.get(2)); // goto x z
        if (o.task.equals("cannon") && p.length == 3 && !p[2].matches("-?\\d+")) order = List.of(spec.get(0), spec.get(4)); // cannon print name
        if (p.length - 1 > order.size()) throw new Bad("too many words for " + o.task);
        for (int i = 1; i < p.length; i++) o.args.put(order.get(i - 1).name, value(order.get(i - 1), p[i]));
        check(o, spec);
        return o;
    }

    /** Null for orders that are not jobs. */
    static Task build(Brain b, Order o) {
        Long pos = o.args.containsKey("x") && o.args.containsKey("y") ? P.pack(o.i("x"), o.i("y"), o.i("z")) : null;
        return switch (o.task) {
            case "goto" -> new Tasks.Goto(b, o.i("x"), o.i("y"), o.i("z"), o.i("radius", 1));
            case "explore" -> new Tasks.Explore(b, o.i("seconds", 300), o.i("legs", 0), o.i("heading") == null ? null : (double) o.i("heading"), null);
            case "gather" -> Tasks.gather(b, o.s("what"), null, o.i("count", 16));
            case "hunt" -> new Tasks.Hunt(b, o.i("count", 3));
            case "finish" -> Finish.make(b, o);
            case "next" -> new Feeder(b, false).load(o.s("what")).fire(true);
            case "tank" -> new PackTank.Up(b, Names.path(o.s("what")).replace("_bucket", ""), o.i("count", 1));
            case "cannon" -> "verify".equals(o.s("what")) ? Inspect.make(b, o) : new Feeder(b, "check".equals(o.s("what"))).at_("fix".equals(o.s("what")), o.i("x") == null || o.i("y") == null || o.i("z") == null ? null : new int[] {o.i("x"), o.i("y"), o.i("z")}).load(Set.of("load", "print").contains("" + o.s("what")) ? o.s("file") == null ? "" : o.s("file") : null).fire("print".equals(o.s("what")));
            case "scan_chests" -> new Tasks.ScanChests(b, o.i("radius", 48));
            case "deposit" -> new Tasks.Deposit(b, o.s("what"), o.i("count", 0), pos);
            case "withdraw" -> new Tasks.Withdraw(b, o.s("what"), o.i("count", 1), pos);
            case "move_store" -> new MoveStore(b, pos);
            case "craft" -> new Tasks.Craft(b, o.s("what"), o.i("count", 1), 0);
            case "smelt" -> new Tasks.Craft(b, o.s("what"), o.i("count", 1), 0);
            case "place" -> new Tasks.Place(b, o.s("what"), o.i("x"), o.i("y"), o.i("z"), false).facing(o.s("face") == null ? "" : o.s("face"));
            case "use" -> new Work.UseOn(b, Set.of("hand", "nothing", "empty").contains(o.s("what")) || o.s("what").endsWith(":hand") ? "" : o.s("what").contains(":") ? o.s("what") : "minecraft:" + o.s("what"), o.i("x"), o.i("y"), o.i("z"), o.s("face") == null ? "" : o.s("face"), o.i("times", 1));
            case "pour" -> { String k = o.s("what"); k = k.contains("lava") ? "minecraft:lava_bucket" : "minecraft:water_bucket"; yield new Work.Pour(b, k, o.i("x"), o.i("y"), o.i("z")); }
            case "mine" -> new Tasks.Mine(b, o.i("x"), o.i("y"), o.i("z"));
            case "follow" -> new Tasks.Follow(b, o.s("who"));
            case "idle" -> new Tasks.Idle(b, o.i("seconds", 0));
            case "get" -> new Work.Get(b, Map.of(o.s("what"), b.owned(true).getOrDefault(o.s("what"), 0) + o.i("count", 1)), true).just(o.s("what"), o.i("count", 1));
            case "restock" -> new Barrels.Restock(b, 400);
            case "deliver" -> new Barrels.Deliver(b, o.s("what"), o.i("count", 1));
            case "stow" -> new Work.Stow(b);
            case "claim" -> { boolean c = "castle".equals(o.s("what")); int r = o.i("radius", 0); yield c ? Claim.castle(b) : new Claim(b, (P.floor(b.me.x()) >> 4) - r, (P.floor(b.me.z()) >> 4) - r, 2 * r + 1, 2 * r + 1); }
            case "module" -> { Stations.Module m = null; for (Stations.Module k : b.stations.modules.values()) if (k.id.equalsIgnoreCase(o.s("what"))) m = k; yield new Work.MakeModule(b, m, o.i("x"), o.i("y"), o.i("z"), o.i("rotation", 0) / 90); }
            case "build" -> Build.make(b, o);
            case "farm" -> new Farm.Field(b);
            case "home_bed" -> new Farm.HomeBed(b);
            case "sleep" -> new Tasks.Sleep(b);
            case "shelter" -> new Tasks.Shelter(b);
            case "recover_items" -> o.args.containsKey("x") && o.args.containsKey("y") && o.args.containsKey("z") ? new Tasks.Recover(b, o.i("x", 0), o.i("y", 0), o.i("z", 0)) : new Tasks.Recover(b);
            case "go_home" -> new Tasks.GoHome(b);
            default -> null;
        };
    }
}
