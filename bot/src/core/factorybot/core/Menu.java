package factorybot.core;

import java.util.*;
import java.util.function.*;

/**
 * The bot's own menu: what it does now, buildings with their pictures, everything in the stores, jobs, and all settings.
 * Drawn anew every frame; what can be clicked is noted down while drawing. It only gives orders a player could type.
 */
public final class Menu {
    /** The rest of the game, as far as the menu asks. */
    public interface Host {
        /** Like "/bot ..." in the chat. The answer comes back through {@link Menu#say}. */
        void order(String line);
        void save();
        void close();
        /** The colour a block has on a map. */
        int color(String block);
        String name(String item);
        /** Everything that can be made. */
        default List<String> makeable() { return List.of(); }
    }
    private static final int BACK = 0xF0140F1C, SIDE = 0xFF1D1629, CARD = 0xFF281F38, HOT = 0xFF3A2D52, LINE = 0xFF4A3A66, GOLD = 0xFFFFC850, TEXT = 0xFFEDE6F7, DIM = 0xFFA89CBC, GOOD = 0xFF7FE08A, BAD = 0xFFFF7A66, WARN = 0xFFFFD060, BLUE = 0xFF8FB8FF;
    private static final String[][] TABS = {{"Home", "minecraft:red_bed"}, {"Build", "create:schematicannon"}, {"Storage", "minecraft:chest"}, {"Jobs", "minecraft:diamond_pickaxe"}, {"Settings", "minecraft:comparator"}};
    private record Zone(int x, int y, int w, int h, Runnable go) { boolean in(double a, double b) { return a >= x && b >= y && a < x + w && b < y + h; } }

    private final Brain b; private final Host host;
    private Paint p; private int mx, my, clipTop = Integer.MIN_VALUE, clipEnd = Integer.MAX_VALUE;
    private final List<Zone> zones = new ArrayList<>();
    private int tab, tick; private final int[] scroll = new int[8]; private int tall, view;
    private String said = "", tip = ""; private int saidAt = -1000;
    /** The box that is being typed in, and what is in each. */
    private String focus = ""; private final Map<String, String> typed = new HashMap<>(); private boolean fresh;
    /** Where in it the next letter goes, and the first letter that is in view. */
    private int caret, off; private double clickX;
    private String chosen = "", item = "", group = "Easy"; private long from = Long.MIN_VALUE;
    /** A second click makes it so. */
    private String sure = ""; private int sureAt;

    public Menu(Brain b, Host host) { this.b = b; this.host = host; }
    public void say(String s) { said = s; saidAt = tick; }
    public void tab(int t) { tab = Math.floorMod(t, TABS.length); focus = ""; }
    public void choose(String schematic) { chosen = schematic; spot(schematic); }
    public void tick() { tick++; }

    // ---------------------------------------------------------------- hands

    public boolean click(double x, double y) {
        focus = ""; clickX = x;
        for (int i = zones.size() - 1; i >= 0; i--) if (zones.get(i).in(x, y)) { zones.get(i).go.run(); return true; }
        return false;
    }
    public void wheel(double d) { scroll[tab] = Math.max(0, Math.min(Math.max(0, tall - view), scroll[tab] - (int) (d * 24))); }
    public boolean type(char c) {
        if (focus.isEmpty() || c < 32 || c == 127) return false;
        String s = fresh ? "" : typed.getOrDefault(focus, ""); fresh = false;
        caret = Math.max(0, Math.min(caret, s.length()));
        if (s.length() < 60) { typed.put(focus, s.substring(0, caret) + c + s.substring(caret)); caret++; }
        if (focus.equals("search")) scroll[tab] = 0;
        return true;
    }
    public boolean back() { if (focus.isEmpty()) return false; return cut(false, false); }
    private int step(String s, int at, int way, boolean word) {
        int n = Math.max(0, Math.min(s.length(), at + way)); if (!word) return n;
        while (n > 0 && n < s.length() && !(s.charAt(n - 1) == ' ' && s.charAt(n) != ' ')) n += way;
        return n;
    }
    /** Backspace, or the key for the letter behind; a whole word with Ctrl. */
    public boolean cut(boolean ahead, boolean word) {
        if (focus.isEmpty()) return false;
        String s = typed.getOrDefault(focus, ""); if (fresh) { fresh = false; typed.put(focus, ""); caret = 0; return true; }
        caret = Math.max(0, Math.min(caret, s.length())); int to = step(s, caret, ahead ? 1 : -1, word), a = Math.min(caret, to), e = Math.max(caret, to);
        typed.put(focus, s.substring(0, a) + s.substring(e)); caret = a; if (focus.equals("search")) scroll[tab] = 0; return true;
    }
    /** The arrows, Home and End: -1, 1, or a far way for the ends. */
    public boolean go(int way, boolean word) {
        if (focus.isEmpty()) return false;
        String s = typed.getOrDefault(focus, ""); caret = Math.abs(way) > 1 ? way < 0 ? 0 : s.length() : fresh ? way < 0 ? 0 : s.length() : step(s, Math.max(0, Math.min(caret, s.length())), way, word); fresh = false; return true;
    }
    /** All of it: the next letter takes its place. */
    public boolean all() { if (focus.isEmpty()) return false; fresh = !typed.getOrDefault(focus, "").isEmpty(); caret = typed.getOrDefault(focus, "").length(); return true; }
    public boolean enter() { if (focus.isEmpty()) return false; Runnable r = onEnter.get(focus); focus = ""; if (r != null) r.run(); return true; }
    public boolean typing() { return !focus.isEmpty(); }
    private final Map<String, Runnable> onEnter = new HashMap<>();

    // ---------------------------------------------------------------- pieces

    private void zone(int x, int y, int w, int h, Runnable r) { int t = Math.max(y, clipTop), e = Math.min(y + h, clipEnd); if (e > t) zones.add(new Zone(x, t, w, e - t, r)); }
    private boolean over(int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= Math.max(y, clipTop) && my < Math.min(y + h, clipEnd); }
    private String fit(String s, int w) { if (p.width(s) <= w) return s; while (s.length() > 1 && p.width(s + "...") > w) s = s.substring(0, s.length() - 1); return s.stripTrailing() + "..."; }
    private void text(String s, int x, int y, int w, int c) { p.text(fit(s, w), x, y, c); }
    private List<String> wrap(String s, int w, int max) {
        List<String> l = new ArrayList<>(); String at = "";
        for (String q : s.split(" ")) { String n = at.isEmpty() ? q : at + " " + q; if (p.width(n) > w && !at.isEmpty()) { l.add(at); at = q; } else at = n; }
        if (!at.isEmpty()) l.add(at);
        if (l.size() > max) { String end = String.join(" ", l.subList(max - 1, l.size())); l = new ArrayList<>(l.subList(0, max - 1)); l.add(fit(end, w)); }
        return l;
    }
    private int para(String s, int x, int y, int w, int max, int c) { for (String q : wrap(s, w, max)) { text(q, x, y, w, c); y += 10; } return y; }
    private void frame(int x, int y, int w, int h, int fill, int edge) { p.rect(x, y, w, h, edge); p.rect(x + 1, y + 1, w - 2, h - 2, fill); }
    /** A button with a picture on it. */
    private void button(String icon, String s, int x, int y, int w, int h, int c, String help, Runnable r) {
        boolean o = r != null && over(x, y, w, h);
        frame(x, y, w, h, o ? HOT : CARD, o ? GOLD : LINE);
        p.rect(x + 1, y + h - 2, w - 2, 1, 0x60000000);
        int tx = x + 5;
        if (!icon.isEmpty()) { p.item(icon, x + 3, y + (h - 16) / 2, 1); tx = x + 22; }
        String q = fit(s, x + w - 3 - tx); int tw = p.width(q);
        p.text(q, icon.isEmpty() ? x + (w - tw) / 2 : tx, y + (h - 8) / 2, r == null ? DIM : c);
        if (o && !help.isEmpty()) tip = help;
        if (r != null) zone(x, y, w, h, r);
    }
    private void cross(int x, int y, Runnable r) { boolean o = over(x, y, 10, 10); if (o) p.rect(x, y, 10, 10, HOT); p.text("x", x + 3, y + 1, o ? BAD : DIM); zone(x, y, 10, 10, r); }
    private void careful(String icon, String s, int x, int y, int w, int h, String help, Runnable r) {
        boolean armed = sure.equals(s) && tick - sureAt < 80;
        button(icon, armed ? p.width("Click again") > w - 25 ? "Sure?" : "Click again" : s, x, y, w, h, armed ? WARN : TEXT, help, () -> { if (armed) { sure = ""; r.run(); } else { sure = s; sureAt = tick; } });
    }
    private void box(String key, String hint, int x, int y, int w, Runnable enter) {
        boolean f = focus.equals(key); String s = typed.getOrDefault(key, "");
        frame(x, y, w, 16, 0xFF0D0914, f ? GOLD : over(x, y, w, 16) ? DIM : LINE);
        int a = 0;
        if (f) { caret = Math.max(0, Math.min(caret, s.length())); a = p.width(s) <= w - 12 ? 0 : Math.min(off, caret); while (p.width(s.substring(a, caret)) > w - 12) a++; off = a; }
        else while (a < s.length() - 1 && p.width(s.substring(a)) > w - 12) a++;
        String q = s.substring(a); while (q.length() > 1 && p.width(q) > w - 10) q = q.substring(0, q.length() - 1);
        if (f && fresh) p.rect(x + 3, y + 3, p.width(q) + 2, 10, 0xFF4A3B6B);
        if (s.isEmpty() && !f) p.text(fit(hint, w - 8), x + 4, y + 4, 0xFF6F6484); else p.text(q, x + 4, y + 4, TEXT);
        if (f && !fresh && tick / 10 % 2 == 0) p.rect(x + 3 + p.width(s.substring(a, caret)), y + 3, 1, 10, GOLD);
        int first = a; String seen = q; Paint pen = p;
        onEnter.put(key, enter);
        // between the two letters he clicked
        zone(x, y, w, 16, () -> { focus = key; fresh = false; off = first; int n = 0; while (n < seen.length() && pen.width(seen.substring(0, n)) + pen.width(seen.substring(n, n + 1)) / 2.0 < clickX - x - 4) n++; caret = first + n; });
    }
    private void toggle(int x, int y, boolean on, Runnable r) {
        frame(x, y, 28, 12, on ? 0xFF2F7A3C : 0xFF4A3340, over(x, y, 28, 12) ? GOLD : LINE);
        p.rect(on ? x + 16 : x + 2, y + 2, 10, 8, on ? 0xFFD8FFDC : 0xFFB59AA6); zone(x, y, 28, 12, r);
    }
    private void bar(int x, int y, int w, double part, int c) { p.rect(x, y, w, 4, 0xFF0D0914); p.rect(x, y, (int) Math.round(w * Math.max(0, Math.min(1, part))), 4, c); }
    private void begin(int x, int y, int w, int h) { p.clip(x, y, w, h); clipTop = y; clipEnd = y + h; view = h; }
    private void end(int x, int y, int w, int h, int used) {
        p.unclip(); clipTop = Integer.MIN_VALUE; clipEnd = Integer.MAX_VALUE; tall = used;
        scroll[tab] = Math.max(0, Math.min(Math.max(0, tall - view), scroll[tab]));
        if (tall > h) { int n = Math.max(12, h * h / tall); p.rect(x + w + 2, y, 3, h, 0xFF0D0914); p.rect(x + w + 2, y + (h - n) * scroll[tab] / Math.max(1, tall - h), 3, n, DIM); }
    }
    static String many(long n) { return n < 1000 ? "" + n : n < 100000 ? String.format(Locale.ROOT, n < 10000 ? "%.1fk" : "%.0fk", Math.floor(n / 100.0) / 10) : n / 1000 + "k"; }
    private static String nice(String s) { String q = s.replaceAll("\\b[a-z0-9_]+:(?=[a-z])", "").replace('_', ' '); return q.isEmpty() ? q : Character.toUpperCase(q.charAt(0)) + q.substring(1); }

    // ---------------------------------------------------------------- the whole

    public void draw(Paint paint, int sw, int sh, int mouseX, int mouseY) {
        p = paint; mx = mouseX; my = mouseY; zones.clear(); tip = "";
        int w = Math.min(sw - 12, 430), h = Math.min(sh - 12, 260), x = (sw - w) / 2, y = (sh - h) / 2, side = 82;
        p.rect(0, 0, sw, sh, 0x90000000);
        frame(x, y, w, h, BACK, LINE); p.rect(x + 1, y + 1, side, h - 2, SIDE); p.rect(x + side, y + 1, 1, h - 2, LINE);
        p.text("Factory Bot", x + 9, y + 9, GOLD);
        for (int i = 0; i < TABS.length; i++) {
            int ty = y + 26 + i * 24, n = i; boolean on = i == tab, o = over(x + 1, ty, side - 1, 22);
            if (on || o) p.rect(x + 1, ty, side - 1, 22, on ? HOT : CARD); if (on) p.rect(x + 1, ty, 2, 22, GOLD);
            p.item(TABS[i][1], x + 8, ty + 3, 1); p.text(TABS[i][0], x + 29, ty + 7, on ? TEXT : DIM);
            zone(x + 1, ty, side - 1, 22, () -> tab(n));
        }
        boolean run = b.run == Brain.Run.RUNNING, paused = b.run == Brain.Run.PAUSED;
        int by = y + h - 46;
        button("minecraft:barrier", "Stop", x + 6, by, side - 12, 18, BAD, "Stops whatever it is doing. Also the K key", () -> host.order("stop"));
        button(paused ? "minecraft:lime_dye" : "minecraft:clock", paused ? "Go on" : "Pause", x + 6, by + 21, side - 12, 18, paused ? GOOD : TEXT, paused ? "Carry on where it was" : "Wait, and keep the job", run || paused ? () -> host.order(paused ? "resume" : "pause") : null);
        if (by - 20 >= y + 26 + TABS.length * 24) { p.text("Stay open", x + 8, by - 17, DIM); toggle(x + side - 34, by - 19, b.cfg.menuStays, () -> { b.cfg.menuStays = !b.cfg.menuStays; host.save(); }); if (over(x + 1, by - 20, side - 2, 15)) tip = "On: this menu stays when you press Load, Fire or a job. Off: it closes"; }
        cross(x + w - 13, y + 3, host::close);
        int cx = x + side + 9, cy = y + 15, cw = w - side - 24, ch = h - 40;
        switch (tab) { case 0 -> home(cx, cy, cw, ch); case 1 -> build(cx, cy, cw, ch); case 2 -> store(cx, cy, cw, ch); case 3 -> jobs(cx, cy, cw, ch); default -> settings(cx, cy, cw, ch); }
        String foot = !tip.isEmpty() ? tip : tick - saidAt < 200 ? said : ""; int fy = y + h - 21;
        p.rect(x + side + 1, fy, w - side - 2, 20, SIDE);
        if (!foot.isEmpty()) { List<String> l = wrap(foot, w - side - 16, 2); for (int i = 0; i < l.size(); i++) p.text(l.get(i), cx - 1, fy + (l.size() == 1 ? 6 : 1) + i * 9, tip.isEmpty() ? GOLD : DIM); }
    }

    // ---------------------------------------------------------------- home

    private void home(int x, int y, int w, int h) {
        List<Task> ts = b.tasks(); Task now = ts.isEmpty() ? null : ts.get(0), root = ts.isEmpty() ? null : ts.get(ts.size() - 1);
        String state = switch (b.run) { case RUNNING -> ts.isEmpty() ? "Ready" : "Working"; case PAUSED -> "Paused"; case DEAD -> "Dead"; default -> "Stopped"; };
        int c = b.run == Brain.Run.RUNNING ? GOOD : b.run == Brain.Run.DEAD ? BAD : WARN;
        frame(x, y, w, 62, CARD, LINE); p.rect(x + 1, y + 1, 3, 60, c);
        p.item(icon(root == null ? "" : root.name), x + 11, y + 13, 2);
        p.text(state, x + 52, y + 8, c);
        if (root == null) para("It has nothing to do. Pick a job, or a building.", x + 52, y + 21, w - 60, 3, DIM);
        else { text(nice(root.describe()), x + 52, y + 21, w - 60, TEXT); if (now != root) para("Now: " + nice(now.describe()), x + 52, y + 33, w - 60, 2, DIM); }
        y += 68;
        if (b.question != null) {
            Brain.Question q = b.question; List<String> l = wrap(q.text(), w - 34, 4); int qh = 26 + l.size() * 10 + 6;
            frame(x, y, w, qh, 0xFF3A3018, WARN); p.item("minecraft:writable_book", x + 6, y + 6, 1); int ty = y + 6; for (String s : l) { p.text(s, x + 28, ty, TEXT); ty += 10; }
            int bx = x + 28; for (String o : q.options()) { int bw = Math.max(44, p.width(nice(o)) + 14); button("", nice(o), bx, ty + 2, bw, 16, o.equals("yes") ? GOOD : TEXT, "", () -> host.order("answer " + o)); bx += bw + 6; }
            y += qh + 6;
        }
        // me, in four little cards
        String[][] cards = {{"minecraft:apple", Math.round(b.me.health()) + " of " + Math.round(b.me.maxHealth()), "Health"}, {"minecraft:bread", b.me.food() + " of 20", "Food"}, {"minecraft:bundle", b.bag.free() + " of 36", "Free slots"}, {"minecraft:compass", P.floor(b.me.x()) + " " + P.floor(b.me.y()) + " " + P.floor(b.me.z()), "Position"}};
        int cw = (w - 6) / 2;
        for (int i = 0; i < 4; i++) { int a = x + (i % 2) * (cw + 6), d = y + i / 2 * 29; frame(a, d, cw, 25, CARD, LINE); p.item(cards[i][0], a + 5, d + 5, 1); text(cards[i][1], a + 27, d + 4, cw - 30, TEXT); text(cards[i][2], a + 27, d + 14, cw - 30, DIM); }
        y += 62;
        if (b.job != null && b.cannon != null && b.cannon.names().contains(b.job.file)) {
            Build.Job q = b.job; String n = q.file; boolean o = over(x, y, w, 58); frame(x, y, w, 58, o ? HOT : CARD, o ? GOLD : LINE); picture(n, x + 4, y + 4, 86, 50);
            text(nice(n), x + 97, y + 7, w - 102, GOLD); text("Corner " + q.x + " " + q.y + " " + q.z, x + 97, y + 19, w - 102, DIM);
            text(q.total > 0 ? many(q.placed) + " of " + many(q.total) + " blocks" : nice(q.stage.name().toLowerCase(Locale.ROOT)), x + 97, y + 30, w - 102, TEXT); bar(x + 97, y + 44, w - 104, q.total > 0 ? q.placed / (double) q.total : 0, GOOD);
            if (o) tip = "Click to open this building"; zone(x, y, w, 58, () -> { tab(1); chosen = n; scroll[1] = 0; spot(n); }); y += 62;
        } else { int bw = (w - 8) / 3; button("create:schematicannon", "Build", x, y, bw, 22, TEXT, "Pick a building", () -> tab(1)); button("minecraft:chest", "Storage", x + bw + 4, y, bw, 22, TEXT, "Everything the bot knows of", () -> tab(2)); button("minecraft:diamond_pickaxe", "Jobs", x + 2 * bw + 8, y, bw, 22, TEXT, "Give it something to do", () -> tab(3)); y += 27; }
        Chests.Rec pk = b.chests.pack();
        int lw = w; boolean set = b.leaving.on(); frame(x, y, lw, 38, CARD, set ? GOLD : LINE); p.item("minecraft:clock", x + 4, y + 2, 1);
        text(set ? (b.leaving.quits() ? "Leaves and closes the game in " : "Leaves in ") + b.leaving.countdown() : "Leave by itself", x + 24, y + 6, lw - 26 - (set ? 84 : 132), set ? GOLD : TEXT);
        if (set) { button("", "+15 min", x + lw - 82, y + 3, 46, 15, TEXT, "A quarter of an hour longer", () -> host.order("leave more 15")); button("", "Off", x + lw - 33, y + 3, 30, 15, BAD, "It stays", () -> host.order("leave off")); }
        else { int k = 0; for (String s : List.of("1h", "2h", "4h")) button("", s, x + lw - 130 + 26 * k++, y + 3, 24, 15, TEXT, "Leaves the world or server after that time, the normal way", () -> host.order((closes ? "quit in " : "leave in ") + s)); button("", closes ? "+ close" : "leave", x + lw - 51, y + 3, 48, 15, closes ? WARN : DIM, closes ? "It closes the game as well" : "It leaves, the game stays open", () -> closes = !closes); }
        text("Keep printing my list until then", x + 24, y + 23, lw - 60, DIM); toggle(x + lw - 32, y + 21, b.cfg.keepPrinting, () -> { b.cfg.keepPrinting = !b.cfg.keepPrinting; host.save(); });
        y += 42;
        if (b.me.hasPack()) text("Backpack: " + (pk == null ? "not looked into yet" : pk.free + " of " + pk.slots + " slots free"), x + 2, y, w, DIM);
    }
    private boolean closes;
    private static String icon(String task) {
        return switch (task) {
            case "build", "cannon" -> "create:schematicannon"; case "scan_chests", "deposit", "withdraw", "fetch", "haul", "storage", "stow" -> "minecraft:chest"; case "craft", "get", "craft_step" -> "minecraft:crafting_table";
            case "gather", "strip" -> "minecraft:iron_axe"; case "mine", "stairs" -> "minecraft:diamond_pickaxe"; case "hunt" -> "minecraft:iron_sword"; case "sleep", "shelter", "home_bed" -> "minecraft:red_bed"; case "fish" -> "minecraft:fishing_rod"; case "farm" -> "minecraft:wheat";
            case "goto", "go_home", "explore", "follow" -> "minecraft:leather_boots"; case "smelt" -> "minecraft:furnace"; case "plan" -> "minecraft:filled_map"; case "claim" -> "minecraft:white_banner"; case "backpack" -> "sophisticatedbackpacks:backpack"; case "" -> "minecraft:clock"; default -> "minecraft:redstone_torch"; };
    }

    // ---------------------------------------------------------------- buildings

    /** A file, read and drawn on another thread. */
    private static final class Plan3 { volatile Schem s; volatile int[] px; volatile int w, h; volatile String bad; Map<String, Integer> need; }
    private final Map<String, Plan3> plans = new HashMap<>();
    private Map<String, Integer> own = Map.of(); private int ownAt = -1000;
    private Map<String, Integer> own() { if (tick - ownAt > 40 || tick < ownAt) { b.chests.showAll = true; try { own = b.owned(true); } finally { b.chests.showAll = false; } ownAt = tick; } return own; }
    private Plan3 plan(String n) {
        return plans.computeIfAbsent(n, k -> { Plan3 q = new Plan3(); b.pool.execute(() -> { try { Schem s = Schem.read(b.cannon.read(k)); picture(q, s); q.s = s; } catch (Exception | LinkageError e) { q.bad = "cannot read it: " + e.getMessage(); } }); return q; });
    }
    /** The building from the south west, seen from above. */
    private void picture(Plan3 q, Schem s) {
        int big = Math.max(1, Math.min(4, 180 / Math.max(1, s.sx + s.sz))), w = (s.sx + s.sz) * big + 2, h = (s.sx + s.sz) * big / 2 + s.sy * big + 4;
        int[] px = new int[w * h]; int[] col = new int[s.palette.size()];
        for (int i = 0; i < col.length; i++) col[i] = Schem.air(s.palette.get(i)) ? 0 : 0xFF000000 | host.color(Schem.id(s.palette.get(i)));
        List<int[]> l = new ArrayList<>(s.blocks); l.sort(Comparator.<int[]>comparingInt(a -> a[0] + a[2]).thenComparingInt(a -> a[1]));
        for (int[] a : l) {
            int c = col[a[3]]; if (c == 0) continue;
            int cx = (a[0] - a[2] + s.sz) * big, cy = (a[0] + a[2]) * big / 2 + (s.sy - 1 - a[1]) * big + 1;
            for (int dx = -big; dx < big; dx++) {
                int t = Math.max(1, big / 2 + (big - Math.abs(dx)) / 2);
                for (int dy = 0; dy < t + big; dy++) { int X = cx + dx, Y = cy + dy; if (X < 0 || Y < 0 || X >= w || Y >= h) continue; px[Y * w + X] = shade(c, dy < t ? 1.12 : dx < 0 ? 0.78 : 0.56); }
            }
        }
        q.w = w; q.h = h; q.px = px;
    }
    private static int shade(int c, double f) { int r = (int) Math.min(255, (c >> 16 & 255) * f), g = (int) Math.min(255, (c >> 8 & 255) * f), a = (int) Math.min(255, (c & 255) * f); return 0xFF000000 | r << 16 | g << 8 | a; }
    private void picture(String n, int x, int y, int w, int h) {
        Plan3 q = plan(n); frame(x, y, w, h, 0xFF0D0914, LINE);
        if (q.px == null) { text(q.bad == null ? "..." : "?", x + w / 2 - 3, y + h / 2 - 4, w, DIM); return; }
        double f = Math.min((w - 6.0) / q.w, (h - 6.0) / q.h); int dw = Math.max(1, (int) (q.w * f)), dh = Math.max(1, (int) (q.h * f));
        p.image("schem/" + n, q.px, q.w, q.h, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh);
    }
    private void pick(String n) { chosen = n; scroll[1] = 0; spot(n); }
    private int tiles(List<String> names, int x, int y0, int w, int y, int h, boolean tick) {
        int cw = (w - 8) / 3, i = 0;
        for (String n : names) {
            int a = x + i % 3 * (cw + 4), d = y0 + i / 3 * 72; i++;
            if (d > y + h || d + 68 < y) continue;
            boolean o = over(a, d, cw, 68); frame(a, d, cw, 68, o ? HOT : CARD, o ? GOLD : LINE); picture(n, a + 3, d + 3, cw - 6, 48); text(nice(n), a + 4, d + 55, cw - (tick ? 18 : 8), tick ? DIM : TEXT);
            if (tick) p.text("\u2714", a + cw - 11, d + 55, GOOD);
            zone(a, d, cw, 68, () -> pick(n));
        }
        return y0 + (i + 2) / 3 * 72;
    }
    /** A row of what is to be printed: its number, why, what it waits for, and the two arrows. The first one with its button. */
    private void queued(Prints.Row r, int i, int n, int x, int y, int w) {
        boolean first = i == 0; int h = first ? 46 : 32; if (y > clipEnd || y + h < clipTop) return;
        frame(x, y, w, h, over(x, y, w, h) ? HOT : CARD, first ? GOLD : LINE);
        p.text("" + (i + 1), x + 6, y + 6, first ? GOLD : DIM); picture(r.name(), x + 18, y + 3, h - 2, h - 6);
        int tx = x + 22 + h, tw = w - h - 42; String lacks = b.prints.lacks(r, own());
        zone(x, y, w, h, () -> pick(r.name()));
        if (first) { p.text("NEXT", tx, y + 5, GOLD); text(nice(r.name()), tx + 30, y + 5, tw - 30, TEXT); } else text(nice(r.name()), tx, y + 5, tw, TEXT);
        text(r.why(), tx, y + (first ? 16 : 18), first || lacks.isEmpty() ? tw : tw / 2 - 4, DIM);
        if (first) {
            int bw = Math.min(104, tw / 2); text(lacks.isEmpty() ? "ready to print" : lacks, tx, y + 31, tw - bw - 6, lacks.isEmpty() ? GOOD : WARN);
            boolean at = b.cannon.spot(r.name()) != null;
            careful("create:schematicannon", "Load and fire", tx + tw - bw, y + 25, bw, 18, "Puts it into the cannon I placed, makes what is missing, presses play and does the last steps by hand", at ? () -> host.order("cannon print " + r.name()) : () -> { pick(r.name()); say("No spot is written down for it: type the corner first"); });
        } else if (!lacks.isEmpty()) text(lacks, tx + tw / 2, y + 18, tw / 2, WARN);
        arrow("\u25B2", x + w - 16, y + 3, i > 0 ? () -> b.prints.move(r.name(), -1) : null); arrow("\u25BC", x + w - 16, y + h - 15, i < n - 1 ? () -> b.prints.move(r.name(), 1) : null);
    }
    private void arrow(String s, int x, int y, Runnable r) { boolean o = r != null && over(x, y, 13, 12); p.rect(x, y, 13, 12, o ? HOT : 0xFF0D0914); p.text(s, x + 3, y + 2, r == null ? LINE : o ? GOLD : TEXT); zone(x, y, 13, 12, r == null ? () -> { } : r); }
    private void build(int x, int y, int w, int h) {
        if (b.cannon == null) { para("Create is not installed, so there is nothing to build with.", x, y, w, 3, DIM); return; }
        List<String> names = b.cannon.names().stream().filter(q -> !q.startsWith("mod_")).toList(); // the machine parts are the business of the bot
        if (chosen.isEmpty() || !names.contains(chosen)) {
            p.text("Buildings", x, y, GOLD); text("Pick one to see what it takes", x + 60, y, w - 60, DIM); y += 14; h -= 14;
            begin(x, y, w, h); int y0 = y - scroll[tab], d = y0;
            List<Prints.Row> rows = b.prints.rows(), todo = rows.stream().filter(r -> !b.prints.done(r.name())).toList(); Set<String> listed = new HashSet<>(); for (Prints.Row r : rows) listed.add(r.name());
            if (!todo.isEmpty()) {
                p.text("Print next", x, d + 2, GOLD); d += 14;
                for (int i = 0; i < todo.size(); i++) { queued(todo.get(i), i, todo.size(), x, d, w); d += i == 0 ? 50 : 36; }
            }
            List<String> ready = new ArrayList<>(), others = new ArrayList<>();
            for (Prints.Row r : rows) if (!todo.contains(r)) ready.add(r.name());
            for (String n : names) if (!listed.contains(n)) (b.prints.done(n) ? ready : others).add(n);
            if (!ready.isEmpty()) { p.text("Printed", x, d + 4, GOOD); d = tiles(ready, x, d + 16, w, y, h, true); }
            if (!others.isEmpty()) { if (d > y0) { p.text("Others", x, d + 4, DIM); d += 16; } d = tiles(others, x, d, w, y, h, false); }
            end(x, y, w, h, d - y0);
            if (names.isEmpty()) para("The schematics folder is empty.", x, y, w, 2, DIM);
            return;
        }
        String n = chosen; Plan3 q = plan(n);
        button("", "< All", x, y - 2, 36, 14, DIM, "Back to all buildings", () -> { chosen = ""; scroll[1] = 0; });
        text(nice(n), x + 42, y + 1, w - 112, GOLD);
        button("", wide ? "Building" : "What it needs", x + w - 70, y - 2, 70, 14, wide ? DIM : GOLD, wide ? "Back to the buttons" : "The whole list, with what is still missing in stacks", () -> { wide = !wide; scroll[1] = 0; }); y += 16; h -= 16;
        if (wide) { list(q, x, y, w, h); return; }
        int pw = Math.min(124, w * 2 / 5); picture(n, x, y, pw, 74);
        int rx = x + pw + 6, rw = w - pw - 6;
        if (q.s != null) text(q.s.sx + " x " + q.s.sy + " x " + q.s.sz + ", " + many(q.s.solid()) + " blocks", x, y + 78, pw, DIM);
        text("Corner (x, y, z)", rx, y, rw, DIM);
        int fw = (rw - 6) / 3; for (int i = 0; i < 3; i++) box("c" + "xyz".charAt(i), "xyz".substring(i, i + 1), rx + i * (fw + 3), y + 11, fw, null);
        String at = coords(); boolean ok = !at.isEmpty();
        button("minecraft:compass", "Here", rx, y + 30, (rw - 3) / 2, 18, TEXT, "Use the spot where I stand", () -> { typed.put("cx", "" + P.floor(b.me.x())); typed.put("cy", "" + P.floor(b.me.y())); typed.put("cz", "" + P.floor(b.me.z())); });
        int[] own1 = b.cannon.spot(n), s = own1 != null ? own1 : b.cfg.castleSpot;
        button("minecraft:nether_brick", own1 != null ? "Its place" : "Castle", rx + (rw + 3) / 2, y + 30, (rw - 3) / 2, 18, TEXT, own1 != null ? "The corner that was planned for this one" : "Use the corner of the castle from the settings", s == null ? null : () -> { typed.put("cx", "" + s[0]); typed.put("cy", "" + s[1]); typed.put("cz", "" + s[2]); });
        if (unfolded) button("minecraft:writable_book", "Inspect", rx + rw / 2 + 2, y + 52, rw - rw / 2 - 2, 20, TEXT, "Walks over the finished building and compares it with the schematic", ok ? () -> host.order("cannon verify " + at + " " + n) : () -> say("Type the corner first"));
        if (unfolded) careful("create:schematicannon", "Do it all", rx, y + 52, rw / 2 - 2, 20, "The bot sets up its own cannon, hauls the blocks and prints", ok ? () -> host.order("build " + n + " " + at) : () -> say("Type the corner first"));
        if (!unfolded) careful("create:schematicannon", "Load and fire", rx, y + 52, rw, 20, "Puts it into the cannon I placed, makes what is missing, presses play and does the last steps by hand. One that is still being printed is finished first", ok ? () -> host.order("cannon print " + at + " " + n) : () -> say("Type the corner first"));
        y += 90; int bw = (w - 16) / 5;
        if (!unfolded) {
            int cw = (w - 8) / 4;
            button("minecraft:barrier", "Stop", x, y, cw, 20, BAD, "I stop what I am doing. The cannon itself goes on until it lacks something", () -> host.order("stop"));
            frame(x + cw + 4, y, 2 * cw, 20, CARD, LINE); text("Finish prints by myself", x + cw + 9, y + 6, 2 * cw - 44, TEXT); toggle(x + 3 * cw - 26, y + 4, b.cfg.finishPrints, () -> { b.cfg.finishPrints = !b.cfg.finishPrints; host.save(); });
            button("", "More", x + 3 * cw + 8, y, w - 3 * cw - 8, 20, DIM, "Load, Fire, Check, Fix, Finish, Inspect, Do it all", () -> unfolded = true);
            list(q, x, y + 26, w, h - 116); return;
        }
        button("", "Less", x + w - 110, y - 90 - 18, 36, 14, DIM, "Back to the few buttons", () -> unfolded = false);
        careful("create:schematic", "Load", x, y, bw, 20, "Writes this schematic and puts it into the cannon I placed, at this corner. An old one comes out", ok ? () -> host.order("cannon load " + at + " " + n) : () -> say("Type the corner first"));
        button("minecraft:spyglass", "Check", x + bw + 4, y, bw, 20, TEXT, "Is the schematic in the cannon I placed in the right place, and what is missing?", () -> host.order("cannon check" + (ok ? " " + at : "")));
        careful("minecraft:compass", "Fix", x + 2 * (bw + 4), y, bw, 20, "Moves the schematic in the cannon I placed to this corner. The chests stay as they are", ok ? () -> host.order("cannon fix " + at) : () -> say("Type the corner first"));
        careful("minecraft:gunpowder", "Fire", x + 3 * (bw + 4), y, bw, 20, "Keeps the chest at my cannon full and presses play", () -> host.order("cannon"));
        button("minecraft:water_bucket", "Finish", x + 4 * (bw + 4), y, bw, 20, TEXT, "What is left to do by hand once it is printed: water, filters and the rest of steps.txt", Finish.has(b, n) ? () -> host.order("finish " + n) : null);
        list(q, x, y + 26, w, h - 116);
    }
    private boolean unfolded;
    private boolean wide; public boolean listed() { return wide; }
    static String stacks(int n) { int s = n / 64, r = n % 64; return s == 0 ? "" + r : s + (s == 1 ? " stack" : " stacks") + (r == 0 ? "" : " + " + r); }
    /** What it takes, what is short comes first. */
    private void list(Plan3 q, int x, int y, int w, int h) {
        if (q.s == null) { text(q.bad == null ? "Reading it..." : q.bad, x, y, w, DIM); return; }
        if (q.need == null) { q.need = new TreeMap<>(q.s.materials(b.cannon::cost)); q.need.merge(Build.POWDER, q.s.gunpowder(), Integer::sum); }
        Map<String, Integer> own = own(); List<Map.Entry<String, Integer>> l = new ArrayList<>(q.need.entrySet());
        l.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(e -> own.getOrDefault(e.getKey(), 0) >= e.getValue() ? 1 : 0).thenComparing(e -> -e.getValue()));
        long miss = l.stream().filter(e -> own.getOrDefault(e.getKey(), 0) < e.getValue()).count();
        p.text(miss == 0 ? "You have everything for it" : miss + " of " + l.size() + " materials are short", x, y, miss == 0 ? GOOD : WARN); y += 12; h -= 12;
        begin(x, y, w, h); int per = wide ? 1 : 2, cw = wide ? w : (w - 4) / 2, i = 0, y0 = y - scroll[tab];
        for (var e : l) {
            int a = x + i % per * (cw + 4), d = y0 + i / per * 22, have = own.getOrDefault(e.getKey(), 0); i++;
            if (d > y + h || d + 20 < y) continue;
            boolean full = have >= e.getValue(); frame(a, d, cw, 20, CARD, over(a, d, cw, 20) ? GOLD : LINE); p.item(e.getKey(), a + 2, d + 2, 1);
            String num = wide ? full ? "ok" : "need " + stacks(e.getValue() - have) : many(have) + "/" + many(e.getValue()); text(host.name(e.getKey()), a + 21, d + 3, cw - 28 - p.width(num), TEXT); p.text(num, a + cw - 4 - p.width(num), d + 3, full ? GOOD : BAD);
            bar(a + 21, d + 13, cw - 25, have / (double) e.getValue(), full ? GOOD : BAD);
            if (over(a, d, cw, 20)) tip = host.name(e.getKey()) + ": " + (full ? "enough" : "you have " + have + " of " + e.getValue() + ", " + stacks(e.getValue() - have) + " more needed") + ". Click to see it in the storage";
            zone(a, d, cw, 20, () -> { tab(2); typed.put("search", Names.path(e.getKey()).replace('_', ' ')); item = e.getKey(); scroll[2] = 0; });
        }
        end(x, y, w, h, (i + per - 1) / per * 22);
    }
    /** Where it goes by default: where I am at work on it, else the castle. */
    private void spot(String n) {
        int[] s = b.job != null && b.job.file.equalsIgnoreCase(n) ? new int[] {b.job.x, b.job.y, b.job.z} : b.cannon.spot(n);
        for (int i = 0; i < 3; i++) typed.put("c" + "xyz".charAt(i), s == null ? "" : "" + s[i]);
    }
    private String coords() { StringJoiner j = new StringJoiner(" "); for (String k : List.of("cx", "cy", "cz")) { String s = typed.getOrDefault(k, "").trim(); if (!s.matches("-?\\d{1,8}")) return ""; j.add(s); } return j.toString(); }

    // ---------------------------------------------------------------- the stores

    private void store(int x, int y, int w, int h) {
        Map<String, Integer> own = own(); String find = typed.getOrDefault("search", "").toLowerCase(Locale.ROOT).trim();
        box("search", "Search...", x, y - 2, w - 88, null);
        button("minecraft:spyglass", "Look again", x + w - 84, y - 3, 84, 18, TEXT, "Reads the chests, the storage terminal and the backpack near me", () -> host.order("scan 48"));
        y += 20; h -= 20;
        if (!item.isEmpty()) {
            int have = own.getOrDefault(item, 0); String it = item;
            List<Chests.Rec> at = new ArrayList<>(); for (Chests.Rec q : b.chests.all.values()) if (q.dim.equals(b.me.dimension()) && q.items.getOrDefault(it, 0) > 0 && !b.chests.twice(q)) at.add(q);
            at.sort((q, c) -> c.items.get(it) - q.items.get(it)); if (at.size() > 5) at = at.subList(0, 5);
            if (at.stream().noneMatch(q -> q.pos == from)) from = Long.MIN_VALUE;
            int rows = at.isEmpty() ? 0 : (at.size() + 2) / 2, ch = 62 + rows * 16 + (rows > 0 ? 3 : 0), most = Math.max(1, Math.min(2304, b.bag.free() * 64));
            frame(x, y, w, ch, CARD, GOLD); p.item(it, x + 6, y + 6, 2); text(host.name(it), x + 44, y + 5, w - 62, TEXT); p.text(have == 0 ? "You have none" : many(have) + " in all", x + 44, y + 15, DIM);
            cross(x + w - 13, y + 3, () -> item = "");
            int bx = x + 44; box("amount", "64", bx, y + 26, 44, null); bx += 48; int qw = (w - 98 - 4 * 3) / 5;
            for (String k : new String[] {"1", "64", "256", "640", "Max"}) { button("", k, bx, y + 26, qw, 16, TEXT, k.equals("Max") ? "As much as fits into my bag" : "", () -> typed.put("amount", k.equals("Max") ? "" + (have > 0 ? Math.min(have, most) : most) : k)); bx += qw + 3; }
            String s = typed.getOrDefault("amount", "").trim(); int n = s.matches("\\d{1,5}") ? Math.max(1, Integer.parseInt(s)) : 64, take = Math.min(n, 2304), hw = (w - 54) / 2; long src = from;
            button("minecraft:hopper", "Bring " + n, x + 44, y + 44, hw, 16, have > 0 ? TEXT : DIM, src == Long.MIN_VALUE ? "Fetches it into my bag. Chests beside a cannon are left alone: pick one below to take from it" : "Fetches it from the place picked below", have > 0 ? () -> host.order("withdraw " + it + " " + take + (src == Long.MIN_VALUE || src == Chests.PACK ? "" : " " + P.str(src))) : null);
            button("minecraft:crafting_table", "Make " + n, x + 48 + hw, y + 44, hw, 16, TEXT, "Makes this many more, out of what is in the stores and in my bag", () -> host.order("get " + it + " " + (b.owned(true).getOrDefault(it, 0) + n)));
            Chests.Rec sel = null; for (Chests.Rec q : at) if (q.pos == from && q.pos != Chests.PACK) sel = q;
            if (sel != null) { Chests.Rec q = sel; button("minecraft:barrier", sel.off ? "Use it" : "Never", x + 2, y + 44, 40, 16, sel.off ? GOOD : BAD, sel.off ? "This place may be used again" : "Never take things from this place, nor put any in", () -> { q.off = !q.off; b.chests.dirty = true; ownAt = -1000; b.save(); say(q.off ? "I leave that one alone from now on" : "I use that one again"); }); }
            for (int i = 0; i < at.size() + (at.isEmpty() ? 0 : 1); i++) {
                Chests.Rec q = i == 0 ? null : at.get(i - 1); int cw = (w - 15) / 2, a = x + 6 + i % 2 * (cw + 3), d = y + 64 + i / 2 * 16; long pos = q == null ? Long.MIN_VALUE : q.pos; boolean on = pos == from, o = over(a, d, cw, 14);
                String t = q == null ? "From anywhere" : (q.pos == Chests.PACK ? "Backpack" : Chests.terminal(q) ? "Storage terminal" : q.supply ? "By the cannon" : "Chest " + P.x(q.pos) + " " + P.y(q.pos) + " " + P.z(q.pos)), c = q == null ? "" : many(q.items.get(it));
                frame(a, d, cw, 14, on ? HOT : SIDE, on || o ? GOLD : LINE); text(t, a + 4, d + 3, cw - 12 - p.width(c), on ? TEXT : DIM); p.text(c, a + cw - 4 - p.width(c), d + 3, q != null && q.supply ? WARN : DIM);
                if (q != null && b.chests.outside(q)) p.rect(a + 2, d + 7, cw - 4, 1, BAD);
                if (o) tip = q == null ? "The nearest place, never the chests beside a cannon" : (q.off ? "You said never. " : b.chests.outside(q) ? "Not part of your storage, only used when picked. " : "") + (q.supply ? "Meant for the building. " : "") + "At " + (q.pos == Chests.PACK ? "my back" : P.str(q.pos)) + ", " + q.items.get(it) + " in there"; zone(a, d, cw, 14, () -> from = pos);
            }
            y += ch + 5; h -= ch + 5;
        }
        List<Map.Entry<String, Integer>> l = new ArrayList<>();
        for (var e : own.entrySet()) if (e.getValue() > 0 && (find.isEmpty() || host.name(e.getKey()).toLowerCase(Locale.ROOT).contains(find) || e.getKey().replace('_', ' ').contains(find))) l.add(e);
        l.sort((a, c) -> c.getValue() - a.getValue());
        // what I have none of, but could make
        if (find.length() > 1) { int k = 0; for (String id : host.makeable()) if (own.getOrDefault(id, 0) <= 0 && (id.replace('_', ' ').contains(find) || host.name(id).toLowerCase(Locale.ROOT).contains(find))) { l.add(Map.entry(id, 0)); if (++k >= 60) break; } }
        begin(x, y, w, h); int n = Math.max(4, w / 26), step = w / n, i = 0, y0 = y - scroll[tab];
        for (var e : l) {
            int a = x + i % n * step, d = y0 + i / n * 28; i++;
            if (d > y + h || d + 26 < y) continue;
            boolean o = over(a, d, step - 2, 26); frame(a, d, step - 2, 26, o || e.getKey().equals(item) ? HOT : CARD, o || e.getKey().equals(item) ? GOLD : 0xFF33284A);
            p.item(e.getKey(), a + (step - 18) / 2, d + 1, 1); String s = many(e.getValue()); p.text(e.getValue() == 0 ? "make" : s, a + (step - 2 - p.width(e.getValue() == 0 ? "make" : s)) / 2, d + 17, e.getValue() == 0 ? BLUE : DIM);
            if (o) tip = host.name(e.getKey()) + (e.getValue() == 0 ? ": you have none, it can be made" : ": " + e.getValue()); zone(a, d, step - 2, 26, () -> { item = e.getKey(); from = Long.MIN_VALUE; });
        }
        end(x, y, w, h, (i + n - 1) / n * 28);
        if (l.isEmpty()) para(own.isEmpty() ? "I do not know of anything yet. Stand by your storage and press Look again." : "Nothing by that name.", x + 4, y + 6, w - 8, 3, DIM);
    }

    // ---------------------------------------------------------------- jobs

    private void jobs(int x, int y, int w, int h) {
        String[][] j = {
            {"minecraft:chest", "Empty my bag", "Everything but tools and food goes into the storage", "deposit junk"}, {"minecraft:spyglass", "Look into chests", "Reads the chests and the terminal round here", "scan 48"},
            {"minecraft:oak_log", "Chop wood", "Brings 32 logs", "gather logs 32"}, {"minecraft:beef", "Hunt", "Gets meat from 4 animals", "hunt 4"},
            {"minecraft:fishing_rod", "Get food", "Brings 16 bread, made or found", "get bread 16"}, {"minecraft:red_bed", "Sleep", "Goes to bed", "sleep"},
            {"minecraft:leather_boots", "Go home", "Walks to the home spot", "go_home"}, {"minecraft:recovery_compass", "Get my things", "Goes back for what I dropped when I died", "recover_items"},
            {"minecraft:barrel", "Restock", "Tops up what the store runs low on", "restock"}, {"minecraft:wheat", "Farm", "Looks after the wheat field", "farm"},
            {"minecraft:respawn_anchor", "Home is here", "Makes this spot the home", "sethome"}, {"minecraft:filled_map", "The big plan", "Works through the plan by itself", "plan start"}};
        begin(x, y, w, h); int cw = (w - 6) / 2, y0 = y - scroll[tab], i = 0;
        for (String[] q : j) {
            int a = x + i % 2 * (cw + 6), d = y0 + i / 2 * 36; i++; boolean o = over(a, d, cw, 32), arm = q[3].equals("plan start") || q[3].equals("sethome"), armed = arm && sure.equals(q[1]) && tick - sureAt < 80;
            frame(a, d, cw, 32, o ? HOT : CARD, o ? GOLD : LINE); p.item(q[0], a + 7, d + 8, 1); text(armed ? "Click again" : q[1], a + 30, d + 5, cw - 34, armed ? WARN : TEXT);
            List<String> l = wrap(q[2], cw - 34, 1); text(l.isEmpty() ? "" : l.get(0), a + 30, d + 17, cw - 34, DIM); if (o) tip = q[2];
            zone(a, d, cw, 32, () -> { if (arm && !armed) { sure = q[1]; sureAt = tick; } else { sure = ""; host.order(q[3]); } });
        }
        int d = y0 + (i + 1) / 2 * 36 + 4; frame(x, d, w, 40, CARD, LINE); p.item("minecraft:name_tag", x + 6, d + 12, 1); p.text("Any order, as after /bot", x + 28, d + 5, TEXT);
        Runnable go = () -> { String s = typed.getOrDefault("order", "").trim(); if (s.startsWith("/bot ")) s = s.substring(5); if (!s.isEmpty()) { host.order(s); typed.put("order", ""); } };
        box("order", "gather logs 64", x + 28, d + 18, w - 80, go); button("", "Go", x + w - 46, d + 18, 40, 16, GOOD, "", go);
        end(x, y, w, h, (i + 1) / 2 * 36 + 48);
    }

    // ---------------------------------------------------------------- settings

    private record Look(String group, String icon, String title) {}
    private static final Map<String, Look> LOOKS = new LinkedHashMap<>();
    private static void look(String group, String... q) { for (int i = 0; i < q.length; i += 3) LOOKS.put(q[i], new Look(group, q[i + 1], q[i + 2])); }
    static {
        look("Easy", "keep_on_me", "minecraft:ender_pearl", "Always keep these on me", "only_my_storage", "toms_storage:crafting_terminal", "Use only my storage, no far chests", "auto_gather_for_builds", "minecraft:iron_pickaxe", "Gather missing building blocks itself", "at_night", "minecraft:clock", "At night", "auto_resume_seconds", "minecraft:repeater", "Go on after I touch the mouse (seconds)", "auto_home", "minecraft:oak_door", "Go home when hungry or full",
                "recover_after_death", "minecraft:recovery_compass", "Get my things back after dying", "auto_respawn", "minecraft:totem_of_undying", "Respawn by itself", "run_unfocused", "minecraft:ender_eye", "Work while the window is behind others", "show_path", "minecraft:glowstone_dust", "Show where it walks", "fullbright", "minecraft:lantern", "Bright caves (own worlds)");
        look("Places", "castle_spot", "minecraft:nether_brick", "Castle corner", "home_spot", "minecraft:red_bed", "Home", "mine_area", "minecraft:diamond_ore", "Mine area", "mine_door", "minecraft:oak_door", "Mine entrance", "keep_away", "minecraft:crossbow", "Keep away from", "old_base", "minecraft:barrel", "Old base to pack up", "home_radius", "minecraft:lead", "Size of home (blocks)", "protect_home", "minecraft:shield", "Never dig at home");
        look("Work", "eat_at", "minecraft:bread", "Eat at this much food", "travel_dig", "minecraft:iron_shovel", "Dig through on the way", "travel_place", "minecraft:cobblestone", "Bridge and climb on the way", "side_ores", "minecraft:raw_gold", "Take other ores along", "shut_mine", "minecraft:cobbled_deepslate", "Close the mine stairs behind me", "night_mine", "minecraft:torch", "Mine from the night shelter",
                "fell_whole_tree", "minecraft:iron_axe", "Always finish a tree", "replant_trees", "minecraft:oak_sapling", "Plant trees again", "max_tree_logs", "minecraft:oak_log", "Leave trees bigger than", "spare_home_animals", "minecraft:wheat", "Leave the animals at home", "map_animals", "minecraft:map", "Go to animals on the minimap", "barrel_room", "minecraft:barrel", "Build a barrel room", "max_furnaces", "minecraft:furnace", "Furnaces side by side", "use_benches", "minecraft:stonecutter", "Use the stonecutter", "server_sleep", "minecraft:white_bed", "Sleep on servers too", "death_reset", "minecraft:rotten_flesh", "Start afresh when starving", "ore_search", "minecraft:raw_iron", "When no ore is in view", "search_radius", "minecraft:compass", "How far it wanders");
    }
    private final List<Config.Key> keys = new ArrayList<>();
    private void settings(int x, int y, int w, int h) {
        if (keys.isEmpty()) keys.addAll(b.cfg.keys());
        String[] g = {"Easy", "Places", "Work", "Expert"}; int gw = (w - 9) / 4;
        for (int i = 0; i < 4; i++) { String q = g[i]; boolean on = q.equals(group); int a = x + i * (gw + 3); frame(a, y - 2, gw, 15, on ? HOT : CARD, on ? GOLD : LINE); p.text(q, a + (gw - p.width(q)) / 2, y + 2, on ? TEXT : DIM); zone(a, y - 2, gw, 15, () -> { group = q; scroll[4] = 0; }); }
        y += 18; h -= 18; begin(x, y, w, h); int d = y - scroll[tab], start = d;
        List<Config.Key> l = new ArrayList<>();
        for (var e : LOOKS.entrySet()) if (e.getValue().group.equals(group)) for (Config.Key k : keys) if (k.name().equals(e.getKey())) l.add(k);
        if (group.equals("Expert")) for (Config.Key k : keys) if (!LOOKS.containsKey(k.name())) l.add(k);
        for (Config.Key k : l) { Look q = LOOKS.getOrDefault(k.name(), new Look("Expert", "minecraft:redstone", nice(k.name()))); d += row(k, q, x, d, w) + 3; }
        end(x, y, w, h, d - start);
    }
    private static final Map<String, List<String>> CHOICE = Map.of("at_night", List.of("work", "sleep", "shelter"), "ore_search", List.of("ask", "strip", "explore"), "plan_ask", List.of("wait", "go"));
    private void set(Config.Key k, String v) {
        try { k.set().accept(v.trim()); host.save(); typed.remove("s/" + k.name()); say("Saved: " + LOOKS.getOrDefault(k.name(), new Look("", "", nice(k.name()))).title + " = " + (k.get().get().isEmpty() ? "none" : k.get().get())); }
        catch (RuntimeException e) { say("That does not work: " + (e instanceof NumberFormatException ? "numbers only" : e.getMessage())); }
    }
    private int row(Config.Key k, Look q, int x, int y, int w) {
        String v = k.get().get(); boolean flag = v.equals("true") || v.equals("false"), num = v.matches("-?\\d{1,7}") && !q.group.equals("Places") || k.name().equals("home_radius"), place = Set.of("home_spot", "castle_spot", "mine_door").contains(k.name());
        List<String> ch = CHOICE.get(k.name()); boolean wide = !flag && !num && ch == null; int h = wide ? 39 : 21;
        if (y > clipEnd || y + h < clipTop) return h;
        frame(x, y, w, h, CARD, over(x, y, w, h) ? DIM : 0xFF33284A); p.item(q.icon, x + 4, y + 2, 1); if (over(x, y, w, h)) tip = k.help();
        int right = flag ? 34 : num ? 74 : ch != null ? ch.size() * 45 + 3 : 6; text(q.title, x + 25, y + 6, w - 28 - right, TEXT);
        if (flag) toggle(x + w - 32, y + 4, v.equals("true"), () -> set(k, "" + !v.equals("true")));
        else if (ch != null) { int a = x + w - 3 - ch.size() * 45; for (String c : ch) { boolean on = c.equals(v); frame(a, y + 3, 43, 15, on ? 0xFF2F7A3C : SIDE, over(a, y + 3, 43, 15) ? GOLD : LINE); String s = nice(c); p.text(s, a + (43 - p.width(s)) / 2, y + 7, on ? TEXT : DIM); zone(a, y + 3, 43, 15, () -> set(k, c)); a += 45; } }
        else if (num) {
            int n = Integer.parseInt(v), s = n >= 1000 ? 1000 : n >= 200 ? 20 : n >= 60 ? 5 : 1; button("", "-", x + w - 70, y + 3, 15, 15, TEXT, k.help(), () -> set(k, "" + (n - s))); p.text(v, x + w - 36 - p.width(v) / 2, y + 7, TEXT); button("", "+", x + w - 19, y + 3, 15, 15, TEXT, k.help(), () -> set(k, "" + (n + s)));
        } else {
            String key = "s/" + k.name(); if (!focus.equals(key)) typed.put(key, v); int bw = place ? 62 : 0;
            Runnable go = () -> set(k, typed.getOrDefault(key, "")); box(key, "empty", x + 25, y + 19, w - 66 - bw, go); button("", "Save", x + w - 38 - bw, y + 19, 34, 16, GOOD, k.help(), () -> set(k, typed.getOrDefault(key, "")));
            if (place) button("minecraft:compass", "Here", x + w - 62, y + 19, 58, 16, TEXT, "Use the spot where I stand", () -> set(k, P.floor(b.me.x()) + (k.name().equals("castle_spot") ? " " + P.floor(b.me.y()) : "") + " " + P.floor(b.me.z())));
        }
        return h;
    }
}
