package factorybot.core;

import com.google.gson.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Asks the Claude API when the bot is stuck. Off until a key file exists. The key goes into one request header to one
 * fixed address and nowhere else: not into logs, state, diary or messages. What comes back is untrusted: it is either
 * one of the offered answers or an order from a short list, checked like any order from outside.
 */
public final class Oracle implements AutoCloseable {
    static final URI ADDRESS = URI.create("https://api.anthropic.com/v1/messages");
    private static final String VERSION = "2026-10-21", TOOL = "act";
    /** What Claude may have the bot do. No building, claiming, digging at places, settings or plan control. */
    static final Set<String> MAY = new LinkedHashSet<>(List.of("get", "gather", "hunt", "craft", "smelt", "goto", "explore", "scan_chests", "withdraw", "deposit", "stow", "sleep", "shelter", "go_home", "module", "idle"));

    public static final class Reply {
        /** One of the options, or "" when none was chosen. */
        public String choice = "", text = "", error = "";
        public Orders.Order order;
        public int in, out;
    }
    private record Waiting(Reply r, Consumer<Reply> then) {}

    private final Config cfg;
    private final Path keyFile, usageFile;
    private final URI address;
    private final HttpClient http;
    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "factorybot-claude"); t.setDaemon(true); return t; });
    private final Queue<Waiting> back = new ConcurrentLinkedQueue<>();
    private volatile long quietUntil;
    private volatile String quietWhy = "";
    private volatile FileTimeStamp refused;
    private String day = "";
    private int used;
    private record FileTimeStamp(long time) {}

    public Oracle(Config cfg, Path keyFile, Path usageFile) { this(cfg, keyFile, usageFile, ADDRESS); }
    /** For tests against a local server. */
    Oracle(Config cfg, Path keyFile, Path usageFile, URI address) {
        this.cfg = cfg; this.keyFile = keyFile; this.usageFile = usageFile; this.address = address;
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
    }
    private static long time(Path f) { try { return Files.getLastModifiedTime(f).toMillis(); } catch (Exception e) { return -1; } }
    /** Null when Claude can be asked now, else the reason in plain words. */
    public synchronized String problem() {
        if (cfg.claudeCalls <= 0) return "claude_daily_calls is 0";
        if (!Files.isRegularFile(keyFile)) return "there is no key file";
        FileTimeStamp r = refused;
        if (r != null && r.time == time(keyFile)) return "the key was refused, put a working one in the file";
        if (System.currentTimeMillis() < quietUntil) return quietWhy;
        count();
        return used >= cfg.claudeCalls ? "today's " + cfg.claudeCalls + " calls are used up" : null;
    }
    private void count() {
        String d = LocalDate.now().toString();
        if (d.equals(day)) return;
        day = d; used = 0;
        try { if (Files.isRegularFile(usageFile)) { JsonObject o = JsonParser.parseString(Files.readString(usageFile)).getAsJsonObject(); if (o.get("day").getAsString().equals(d)) used = o.get("calls").getAsInt(); } }
        catch (Exception e) { used = cfg.claudeCalls; } // an unreadable count must not lift the limit
    }
    /** Counts before sending, so a crash cannot give calls away for free. */
    private boolean take() {
        count();
        if (used >= cfg.claudeCalls) return false;
        used++;
        try {
            JsonObject o = new JsonObject(); o.addProperty("day", day); o.addProperty("calls", used);
            Files.createDirectories(usageFile.toAbsolutePath().getParent());
            Files.writeString(usageFile, o.toString());
            return true;
        } catch (Exception e) { return false; }
    }
    public synchronized int used() { count(); return used; }

    /** Returns at once. The answer is handed over by {@link #poll()} on the caller's own thread. */
    public void ask(JsonObject state, String question, List<String> options, Consumer<Reply> then) {
        String no;
        synchronized (this) { no = problem(); if (no == null && !take()) no = "the call count cannot be saved"; }
        if (no != null) { Reply r = new Reply(); r.error = no; back.add(new Waiting(r, then)); return; }
        JsonObject body = body(state, question, options);
        List<String> may = List.copyOf(options);
        pool.execute(() -> {
            Reply r;
            try { r = call(body, may); }
            catch (Throwable t) { r = new Reply(); r.error = "no answer: " + t.getClass().getSimpleName(); } // the message could hold anything, the class name cannot
            back.add(new Waiting(r, then));
        });
    }
    public void poll() { Waiting w; while ((w = back.poll()) != null) w.then.accept(w.r); }

    JsonObject body(JsonObject state, String question, List<String> options) {
        JsonObject b = new JsonObject();
        b.addProperty("model", cfg.claudeModel);
        b.addProperty("max_tokens", cfg.claudeTokens);
        b.addProperty("system", "You help a Minecraft bot that plays a Create modpack in survival, like a person would: it only knows what it has seen. It asks you when it is stuck. "
                + "Always reply by calling the tool \"" + TOOL + "\" once. Choose one of the offered options, and if it helps, name one order the bot should carry out first. "
                + "Keep the bot alive before anything else. Item names are registry ids. Keep the reason under 25 words.");
        JsonObject m = new JsonObject();
        m.addProperty("role", "user");
        m.addProperty("content", "State of the bot:\n" + state + "\n\nQuestion: " + question + (options.isEmpty() ? "" : "\nOptions: " + String.join(", ", options)));
        JsonArray ms = new JsonArray(); ms.add(m); b.add("messages", ms);
        JsonArray ts = new JsonArray(); ts.add(tool(options)); b.add("tools", ts);
        JsonObject c = new JsonObject();
        if (cfg.claudeModel.startsWith("claude-haiku-")) {
            // small model, small limit: no thinking, straight to the call
            c.addProperty("type", "tool"); c.addProperty("name", TOOL);
            JsonObject t = new JsonObject(); t.addProperty("type", "disabled"); b.add("thinking", t);
        } else { c.addProperty("type", "auto"); c.addProperty("disable_parallel_tool_use", true); } // the larger ones refuse a forced call
        b.add("tool_choice", c);
        return b;
    }
    private static JsonObject prop(String type, String what) { JsonObject o = new JsonObject(); o.addProperty("type", type); o.addProperty("description", what); return o; }
    private static JsonObject tool(List<String> options) {
        JsonObject props = new JsonObject();
        if (!options.isEmpty()) { JsonObject c = prop("string", "Your answer to the question."); JsonArray e = new JsonArray(); options.forEach(e::add); c.add("enum", e); props.add("choice", c); }
        props.add("reason", prop("string", "Why, in a few words, for the player to read."));
        JsonObject task = prop("string", "Optional: an order to carry out first.");
        JsonArray e = new JsonArray(); MAY.forEach(e::add); task.add("enum", e); props.add("task", task);
        JsonObject args = new JsonObject(), ap = new JsonObject();
        args.addProperty("type", "object");
        StringBuilder d = new StringBuilder("Arguments of the order. ");
        for (String t : MAY) { d.append(t).append("(").append(Orders.describe(t)).append(") "); for (String[] a : Orders.args(t)) if (!ap.has(a[0])) ap.add(a[0], prop(a[1], a[0].equals("what") ? "Item or block id, for module the module id." : a[0])); }
        args.addProperty("description", d.toString().trim());
        args.add("properties", ap);
        args.addProperty("additionalProperties", false);
        props.add("args", args);
        JsonObject s = new JsonObject();
        s.addProperty("type", "object"); s.add("properties", props);
        JsonArray req = new JsonArray(); if (!options.isEmpty()) req.add("choice"); req.add("reason"); s.add("required", req);
        s.addProperty("additionalProperties", false);
        JsonObject t = new JsonObject();
        t.addProperty("name", TOOL); t.addProperty("description", "Answer the bot's question and, if useful, give it one order to carry out first."); t.add("input_schema", s);
        return t;
    }

    private Reply call(JsonObject body, List<String> options) throws Exception {
        Reply r = new Reply();
        long stamp = time(keyFile);
        String key = Files.readString(keyFile).trim();
        if (!key.matches("[A-Za-z0-9_\\-]{16,400}")) { refused = new FileTimeStamp(stamp); r.error = "the key file does not hold a key"; return r; }
        HttpRequest q = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(40))
                .header("content-type", "application/json").header("anthropic-version", VERSION).header("authorization", "Bearer " + key)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build();
        HttpResponse<java.io.InputStream> a = http.send(q, HttpResponse.BodyHandlers.ofInputStream());
        byte[] raw;
        try (var in = a.body()) { raw = in.readNBytes(1 << 20); }
        int st = a.statusCode();
        if (st != 200) {
            // the server's own words are left out on purpose, only the number is told
            if (st == 401 || st == 403) { refused = new FileTimeStamp(stamp); r.error = "the key was refused (" + st + ")"; }
            else if (st == 402) { quiet(3600, "the account has no credit"); r.error = quietWhy; }
            else if (st == 429 || st >= 500) { long s = 600; try { s = Math.max(30, Math.min(7200, a.headers().firstValueAsLong("retry-after").orElse(600))); } catch (NumberFormatException e) { /* keep ten minutes */ } quiet(s, "the service is busy (" + st + ")"); r.error = quietWhy; }
            else r.error = "the request was not accepted (" + st + ")";
            return r;
        }
        return read(new String(raw, StandardCharsets.UTF_8), options);
    }
    private void quiet(long seconds, String why) { quietWhy = why; quietUntil = System.currentTimeMillis() + seconds * 1000; }

    /** Everything in here is untrusted. */
    static Reply read(String json, List<String> options) {
        Reply r = new Reply();
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            if (o.has("usage")) { JsonObject u = o.getAsJsonObject("usage"); r.in = u.get("input_tokens").getAsInt(); r.out = u.get("output_tokens").getAsInt(); }
            JsonObject in = null;
            for (JsonElement e : o.getAsJsonArray("content")) { JsonObject c = e.getAsJsonObject(); if (c.get("type").getAsString().equals("tool_use") && c.get("name").getAsString().equals(TOOL)) { in = c.getAsJsonObject("input"); break; } }
            if (in == null) { r.error = "the answer had no decision in it"; return r; }
            if (in.has("reason") && in.get("reason").isJsonPrimitive()) r.text = clean(in.get("reason").getAsString());
            if (in.has("choice") && in.get("choice").isJsonPrimitive()) { String c = in.get("choice").getAsString(); if (options.contains(c)) r.choice = c; }
            if (!options.isEmpty() && r.choice.isEmpty()) { r.error = "the answer was not one of the options"; return r; }
            if (in.has("task") && in.get("task").isJsonPrimitive() && !in.get("task").getAsString().isEmpty()) {
                String t = in.get("task").getAsString();
                if (!MAY.contains(t)) r.text += " (it named an order that is not allowed)";
                else {
                    JsonObject c = new JsonObject();
                    c.addProperty("id", "claude"); c.addProperty("task", t);
                    if (in.has("args") && in.get("args").isJsonObject()) c.add("args", in.getAsJsonObject("args"));
                    try { r.order = Orders.fromJson(c.toString()); r.order.id = ""; }
                    catch (Orders.Bad | Orders.Named e) { r.text += " (its order was not valid)"; }
                }
            }
        } catch (RuntimeException e) { r.error = "the answer could not be read"; r.order = null; r.choice = ""; }
        return r;
    }
    static String clean(String s) { String t = s.replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim(); return t.length() > 300 ? t.substring(0, 300) : t; }
    @Override public void close() { pool.shutdownNow(); }
}
