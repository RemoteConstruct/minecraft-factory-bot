package factorybot.core;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.regex.*;

/**
 * "I go to bed, leave the server at four": a time of day at which the bot says goodbye by itself, and what it does until then.
 * Only the one who plays sets it. The last five minutes nothing new is begun, and it waits for the end in a lit place under a roof.
 */
public final class Leave {
    static final long MIN = 60_000, CLOSING = 5 * MIN, CUT = 3 * MIN, GRACE = 2 * MIN, LONGEST = 24 * 60 * MIN;
    private final Brain b;
    public LongSupplier clock = System::currentTimeMillis;
    private long at; private boolean quit; private int told;
    /** For the game: 1 back to the title, 2 and close the game as well. Whoever does it sets it to 0. */
    public int go;
    private Path file; private boolean read;
    private final Map<String, Long> not = new HashMap<>(); private String tried = ""; private boolean rest; private long nextAt;
    Leave(Brain b) { this.b = b; }

    public boolean on() { return at > 0; }
    public boolean quits() { return quit; }
    public long left() { return at == 0 ? 0 : at - clock.getAsLong(); }
    public boolean closing() { return on() && left() <= CLOSING; }
    /** 2:07 for the menu. */
    public String countdown() { long m = Math.max(0, (left() + 59_999) / MIN); return m < 1 ? "now" : m / 60 + ":" + String.format(Locale.ROOT, "%02d", m % 60); }
    static String span(long ms) { long m = Math.max(1, Math.round(ms / (double) MIN)), h = m / 60; m %= 60; return (h > 0 ? h + " h" : "") + (h > 0 && m > 0 ? " " : "") + (m > 0 || h == 0 ? m + " min" : ""); }
    private String when() { return LocalTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()).toString().substring(0, 5); }
    private String what() { return quit ? "leave and close the game" : "leave"; }
    public String say() { return !on() ? "no time to leave is set" : "I " + what() + " at " + when() + ", in " + span(left()); }

    private static final Pattern SPAN = Pattern.compile("(?:(\\d+(?:\\.\\d+)?)h(?:ours?|rs?)?)?(?:(\\d+(?:\\.\\d+)?)(?:m(?:in(?:utes?|s)?)?)?)?"), CLOCK = Pattern.compile("(\\d{1,2})[:.](\\d{2})(am|pm)?|(\\d{1,2})(am|pm)");
    /** Milliseconds of "2h30m", "2.5h", "150m", "150"; -1 when it is none. */
    static long span(String s) {
        Matcher m = SPAN.matcher(s.toLowerCase(Locale.ROOT)); if (s.isEmpty() || !m.matches()) return -1;
        return Math.round(((m.group(1) == null ? 0 : Double.parseDouble(m.group(1)) * 60) + (m.group(2) == null ? 0 : Double.parseDouble(m.group(2)))) * MIN);
    }
    /** The next time the clock on the wall shows that; -1 when it is no time. */
    static long clock(String s, long now, ZoneId z) {
        Matcher m = CLOCK.matcher(s.toLowerCase(Locale.ROOT)); if (!m.matches()) return -1;
        int h = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(4)), k = m.group(2) == null ? 0 : Integer.parseInt(m.group(2)); String half = m.group(3) != null ? m.group(3) : m.group(5);
        if (half != null) { if (h < 1 || h > 12) return -1; h = h % 12 + (half.equals("pm") ? 12 : 0); }
        if (h > 23 || k > 59) return -1;
        ZonedDateTime n = Instant.ofEpochMilli(now).atZone(z), t = n.with(LocalTime.of(h, k)); if (!t.isAfter(n)) t = t.plusDays(1);
        return t.toInstant().toEpochMilli();
    }

    /** /bot leave in 2h30m, at 04:10, now, off, more 15. */
    String order(Orders.Order o) {
        boolean q = o.task.equals("quit") || Set.of("true", "1", "yes").contains(String.valueOf(o.s("quit")));
        String w = o.s("what") == null ? "" : o.s("what"), t = o.s("time") == null ? "" : o.s("time"); long now = clock.getAsLong();
        if (o.i("minutes") != null) { w = "in"; t = o.i("minutes") + "m"; }
        switch (w) {
            case "" -> { return say() + ". " + HOW; }
            case "off", "stop", "no" -> { if (!on()) return "no time to leave was set"; at = 0; save(); return "I stay"; }
            case "now" -> { at = 0; save(); b.event("leaving", "told to leave now"); go = q ? 2 : 1; return q ? "leaving and closing the game" : "leaving"; }
            case "more" -> { long d = span(t); if (d <= 0) return HOW; if (!on()) return "no time to leave is set. " + HOW; if (left() + d > LONGEST) return "a day at most"; at += d; told = 0; save(); return say(); }
            default -> { }
        }
        if (!w.equals("in") && !w.equals("at")) { t = w + t; w = ""; }
        long a = w.equals("at") || w.isEmpty() && span(t) < 0 ? clock(t, now, ZoneId.systemDefault()) : span(t) < 0 ? -1 : now + span(t);
        if (a < 0) return "I do not understand that time. " + HOW;
        if (a - now < MIN) return "a minute at least, or /bot " + o.task + " now";
        if (a - now > LONGEST) return "a day at most";
        at = a; quit = q; told = 0; not.clear(); tried = ""; rest = false; nextAt = 0; save();
        // told when to go means: be busy until then
        if (b.run == Brain.Run.STOPPED && b.me != null && !b.dimension().isEmpty()) b.run = Brain.Run.RUNNING;
        b.event("leave_set", say());
        return say() + ". /bot leave off keeps me here";
    }
    static final String HOW = "Say /bot leave in 2h30m, at 04:10, now, more 15 or off. /bot quit closes the game as well";

    /** Every tick, whoever has the controls. */
    public void tick(String blocked) {
        if (!on()) return;
        long l = left();
        if (l <= 0) {
            // not in the middle of a fight, but not for ever either. In no world there is nothing to leave, only a game to close
            if (blocked == null && b.threats.busy() && b.run == Brain.Run.RUNNING && l > -GRACE) return;
            boolean in = blocked == null; at = 0; save();
            if (in || quit) { b.event("leaving", "it is time"); go = quit ? 2 : 1; }
            return;
        }
        if (blocked != null) return;
        int n = l <= MIN ? 2 : l <= CLOSING ? 1 : 0;
        if (n > told) { told = n; b.say.accept("I " + what() + " in " + span(l) + ". /bot leave more 15 or /bot leave off if you want to stay"); }
        if (!closing() || b.run != Brain.Run.RUNNING || !b.hasWork() || b.hasTask("leaving")) return;
        List<Task> ts = b.tasks();
        if (l <= CUT || ts.size() == 1 && b.me.menu() == null && !b.threats.busy()) { b.stop("I leave soon"); b.run = Brain.Run.RUNNING; }
    }
    /** He let go of the mouse a while ago and there is a time to go: on with it then. */
    public boolean goesOn() { return on() && !closing(); }

    /** What to print next while nobody is here. Null: stand by. */
    Task next() {
        if (!on() || closing() || !b.cfg.keepPrinting || b.cannon == null || b.recipes == null || !"minecraft:overworld".equals(b.dimension())) return null;
        if (b.tick < nextAt) return null;
        nextAt = b.tick + 200;
        Map<String, Integer> own = b.owned(true);
        // called away in the middle of it is no reason to leave that one alone
        if (!tried.isEmpty()) { if (!b.prints.done(tried) && (given == null || given.over || ++dropped.computeIfAbsent(tried, q -> new int[1])[0] > 5)) { not.put(tried, b.tick + 24000); if (given != null && !given.waits.isEmpty()) lacked.put(tried, Map.entry(given.waits, own.getOrDefault(given.waits, 0))); } tried = ""; given = null; }
        // what it waited for has turned up in the meantime
        for (var it = lacked.entrySet().iterator(); it.hasNext(); ) { var e = it.next(); if (own.getOrDefault(e.getValue().getKey(), 0) > e.getValue().getValue()) { not.remove(e.getKey()); idle = false; it.remove(); } } Prints.Row best = null; int bw = 9;
        for (Prints.Row r : b.prints.open()) {
            if (not.getOrDefault(r.name(), -1L) > b.tick || b.cannon.spot(r.name()) == null) continue;
            String s = b.prints.lacks(r, own); int k = s.isEmpty() ? 0 : s.contains("waits for") || s.contains("needs ") ? 9 : 1; // words only he understands come last
            if (k < bw) { bw = k; best = r; }
        }
        if (best == null) {
            // one that is half printed is better than standing about
            if (!rest) { rest = true; return new Feeder(b, false).relay(); }
            // and what a later one needs can be made by now
            for (Prints.Row r : b.prints.open()) if (b.cannon.spot(r.name()) != null && !b.prints.lacks(r, own).contains("waits for")) for (var e : b.prints.wants(r, own).entrySet()) {
                String k = "make " + e.getKey(); if (not.getOrDefault(k, -1L) > b.tick) continue;
                not.put(k, b.tick + 24000); b.say.accept("Meanwhile " + e.getValue() + " " + Names.path(e.getKey()).replace('_', ' ') + " for " + r.name().replace('_', ' '));
                return new Work.Get(b, Map.of(e.getKey(), own.getOrDefault(e.getKey(), 0) + e.getValue()), true).indoors().just(e.getKey(), e.getValue()).within(6000);
            }
            if (b.tick > again) { if (again > 0) rest = false; again = b.tick + 6000; }
            if (!idle) { idle = true; b.say.accept("Nothing on your list can be printed right now, something is missing for each. I look again every few minutes"); }
            return null;
        }
        idle = false; rest = false; tried = best.name(); b.say.accept("Next: " + best.name().replace('_', ' '));
        return given = new Feeder(b, false).load(best.name()).fire(true).relay();
    }
    private Feeder given; private final Map<String, int[]> dropped = new HashMap<>(); private final Map<String, Map.Entry<String, Integer>> lacked = new HashMap<>();
    private long again;
    private boolean idle;

    // ---------------------------------------------------------------- written down, for a newer build that takes over

    private void save() {
        if (file == null) return; Path f = file;
        JsonObject o = new JsonObject(); o.addProperty("at", at); o.addProperty("quit", quit); o.addProperty("told", told); String s = at == 0 ? null : o.toString();
        b.io.execute(() -> { try { if (s == null) Files.deleteIfExists(f); else { Files.createDirectories(f.getParent()); Files.writeString(f, s); } } catch (IOException e) { b.log("could not write " + f.getFileName() + ": " + e); } });
    }
    void load(Path dir) {
        if (read || dir == null) return; read = true; file = dir.resolveSibling("leave.json");
        if (on()) { save(); return; }
        if (!Files.isRegularFile(file)) return;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject(); long a = o.get("at").getAsLong(), l = a - clock.getAsLong();
            if (l < -GRACE || l > LONGEST) { save(); return; } // it passed while the game was shut
            at = a; quit = o.get("quit").getAsBoolean(); told = o.has("told") ? o.get("told").getAsInt() : 0;
            b.say.accept(say() + ". /bot leave off keeps me here");
        } catch (IOException | RuntimeException e) { b.log("leave.json was not readable: " + e); }
    }

    /** The last minutes: bag in order, then to a lit spot under a roof, away from everything that turns, and no step more. */
    static final class Wind extends Task {
        private int stage, fails; private boolean stowed; private long spot = Long.MIN_VALUE; private final Set<Long> bad = new HashSet<>();
        Wind(Brain b) { super(b, "leaving"); note = "getting ready to leave"; }
        public boolean patient() { return true; }
        public R tick(Out out) {
            if (b.leaving.go == 0 && !b.leaving.closing()) return done("I stay after all");
            if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
            if (!stowed) { stowed = true; if (b.leaving.left() > 2 * MIN && b.bag.free() < 12) { b.push(new Work.Stow(b).within(1200), "before I leave"); return R.RUN; } }
            if (stage == 0) {
                spot = find(); stage = spot == Long.MIN_VALUE ? 2 : 1;
                if (spot != Long.MIN_VALUE) b.log("I wait at " + P.str(spot) + " until it is time");
                else if (fails++ == 0 && b.home != null && b.home.dim().equals(b.me.dimension()) && P.dist(b.home.pos(), b.me.x(), b.me.y(), b.me.z()) > 12 && P.dist(b.home.pos(), b.me.x(), b.me.y(), b.me.z()) < 300) { stage = 0; b.push(new Tasks.GoHome(b).within(1800), "a safe place to leave from"); return R.RUN; }
            }
            if (stage == 1) {
                int x = P.x(spot), y = P.y(spot), z = P.z(spot);
                Nav.State s = Tasks.walk(b, out, new Goal.At(x, y, z), new Nav.Style());
                if (s == Nav.State.MOVING) return R.RUN;
                b.nav.stop();
                if (s == Nav.State.FAILED) { bad.add(spot); stage = bad.size() < 5 ? 0 : 2; return R.RUN; }
                stage = 2; note = "waiting until it is time to leave";
            }
            b.rest(out); return R.RUN;
        }
        private boolean free(int x, int y, int z) { Cells.Info i = b.mem.info(x, y, z); return b.mem.known(x, y, z) && i.height <= 0 && !i.is(Cells.WATER | Cells.LAVA | Cells.PORTAL | Cells.DOOR | Cells.CLIMB); }
        private static boolean works(Cells.Info i) { return i.is(Cells.MACHINE) || i.id.startsWith("create:") || i.is(Cells.LAVA) || i.id.contains("fire"); }
        /** The best place I remember near here, the castle before anything else. */
        private long find() {
            long best = Long.MIN_VALUE; double bw = 60; int mx = P.floor(b.me.x()), my = P.floor(b.me.y() + 0.01), mz = P.floor(b.me.z());
            for (int dx = -24; dx <= 24; dx++) for (int dz = -24; dz <= 24; dz++) for (int dy = -8; dy <= 8; dy++) {
                int x = mx + dx, y = my + dy, z = mz + dz; double w = Math.sqrt(dx * dx + dz * dz) + Math.abs(dy) * 2;
                if (w >= bw || bad.contains(P.pack(x, y, z))) continue;
                Cells.Info f = b.mem.info(x, y - 1, z); if (!f.is(Cells.FULL) || works(f) || f.is(Cells.GRAVITY) || f.is(Cells.CONTAINER) || !free(x, y, z) || !free(x, y + 1, z)) continue;
                int l = b.mem.light(x, y, z); if (l >= 0 && l < 8) continue; if (l < 0) w += 12;
                boolean roof = false; for (int k = 2; k < 24 && !roof; k++) roof = b.mem.info(x, y + k, z).is(Cells.FULL); if (!roof) w += 40;
                if (!b.onSite(x, z)) w += 15;
                for (int a = -2; a <= 2 && w < 900; a++) for (int c = -2; c <= 2 && w < 900; c++) for (int d = -1; d <= 2; d++) if (works(b.mem.info(x + a, y + d, z + c))) { if (Math.abs(a) < 2 && Math.abs(c) < 2) { w = 999; break; } w += 3; }
                if (w < bw) { bw = w; best = P.pack(x, y, z); }
            }
            return best;
        }
    }
}
