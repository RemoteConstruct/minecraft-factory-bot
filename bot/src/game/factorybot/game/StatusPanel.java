package factorybot.game;

import factorybot.core.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** The small panel for the player: the goal, what it is doing now, what that is for, and what comes next. */
final class StatusPanel {
    boolean on = true;
    private static final Map<String, String> WORDS = new HashMap<>();
    static {
        String[] w = {"apply", "Using an item on a block", "bench", "Working at a crafting station", "build", "Building", "burrow", "Digging away under ground", "build_module", "Building a machine", "catch_blaze", "Catching a blaze",
            "check_machine", "Checking a machine", "claim", "Claiming land", "collect", "Collecting", "collect_all", "Collecting one of everything", "compost", "Composting", "cook", "Cooking",
            "count_out", "Counting out items", "craft", "Crafting", "craft_step", "Crafting", "deposit", "Putting things in a chest", "explore", "Exploring", "farm", "Working in the wheat field", "home_bed", "Putting up my bed", "start_afresh", "Starting afresh from my bed", "fill", "Filling a machine", "follow", "Following",
            "food", "Getting food", "forage", "Looking for food", "gather", "Gathering", "generate", "Running a generator", "get", "Getting", "go_home", "Going home", "goto", "Walking", "hand_mill", "Turning the hand crank",
            "hunt", "Hunting", "idle", "Waiting", "look_around", "Looking around", "make_near", "Making it from what is close by", "look_at", "Looking", "mine", "Mining", "obsidian", "Making obsidian", "place", "Placing a block", "plan", "Following the plan",
            "polish", "Polishing", "portal", "Building a portal", "gateway", "Through the gateway", "look_back", "Looking where I came out", "pour", "Pouring", "recover_items", "Getting my lost items back", "refill", "Refilling", "scan_chests", "Looking through chests", "cannon", "Keeping the cannon filled", "sequence", "Running an assembly",
            "shelter", "Taking shelter", "fish", "Fishing", "rise", "Digging stairs up", "descend", "Digging stairs down", "sleep", "Sleeping", "slice", "Slicing", "smelt", "Smelting", "smelt_many", "Smelting", "sort", "Sorting chests", "station", "Using a machine", "steps_down", "Digging stairs down",
            "storage", "Setting up storage", "stow", "Putting things away", "strip", "Stripping logs", "surface", "Going up to the surface", "throw_away", "Dropping junk", "loot", "Looting", "tidy", "Sorting", "torch", "Placing a torch", "travel", "Travelling",
            "use", "Using something", "visit", "Going to look", "wait_for_dawn", "Waiting for morning", "way_back", "Going back", "way_down", "Digging down", "wear", "Putting on armor", "withdraw", "Taking from a chest"};
        for (int i = 0; i < w.length; i += 2) WORDS.put(w[i], w[i + 1]);
    }
    static String words(String name) { String s = WORDS.get(name); return s != null ? s : name.replace('_', ' '); }
    /** Notes hold ids such as minecraft:iron_ore; people read "iron ore". */
    static String plain(String s) { return s.replaceAll("\\b[a-z0-9_]+:(?=[a-z])", "").replace('_', ' '); }
    private static String line(Task t) { return words(t.name) + (t.note.isEmpty() ? "" : ": " + plain(t.note)); }

    private record Row(String head, String text, int color) {}

    void draw(GuiGraphics g, Minecraft mc, Brain brain, String blocked) {
        if (!on || mc.options.hideGui || mc.player == null) return;
        List<Task> ts = brain.tasks();
        Plan plan = brain.plan;
        boolean planned = plan != null && plan.on && !plan.steps.isEmpty();
        if (ts.isEmpty() && !planned && blocked == null) return;
        List<Row> rows = new ArrayList<>();
        String run = brain.run.name().toLowerCase(Locale.ROOT);
        boolean going = blocked == null && run.equals("running");
        if (blocked != null) rows.add(new Row("Stopped", blocked, 0xFFFF7060));
        else if (!going) rows.add(new Row("State", run, 0xFFFFD060));
        // the lowest job is the order itself, the first one is what happens right now
        Task root = ts.isEmpty() ? null : ts.get(ts.size() - 1);
        int over = 0;
        if (planned) {
            Plan.Step now = null, next = null;
            for (Plan.Step s : plan.steps) if (plan.over(s.id)) over++;
            String title = root != null && root.name.equals("plan") ? root.note : "";
            for (Plan.Step s : plan.steps) if (now == null && !title.isEmpty() && title.startsWith(s.title)) now = s;
            for (Plan.Step s : plan.steps) if (s != now && !plan.over(s.id) && s.after.stream().allMatch(a -> plan.over(a) || false)) { next = s; break; }
            rows.add(new Row("Goal", now != null ? now.title : title.isEmpty() ? root == null ? "choosing the next step" : root.name.equals("shelter") ? "Safe until it is light, then on with the plan" : root.name.equals("recover_items") ? "Getting my things back, then on with the plan" : line(root) : plain(title), 0xFFFFFFFF));
            if (now != null && title.length() > now.title.length() + 2) rows.add(new Row("Part", plain(title.substring(now.title.length() + 2)), 0xFFC8C8C8));
            if (next != null) rows.add(new Row("Next", next.title, 0xFF9A9A9A));
        } else if (root != null) rows.add(new Row("Goal", line(root), 0xFFFFFFFF));
        int at = Math.min(rows.size(), (blocked != null || !going) ? 1 : 0);
        List<Row> doing = new ArrayList<>();
        if (!brain.survival.doing.isEmpty()) doing.add(new Row("Careful", plain(brain.survival.doing), 0xFFFF9060));
        if (!ts.isEmpty() && ts.get(0) != root) doing.add(new Row("Now", line(ts.get(0)), 0xFF90E090));
        // why: the jobs in between, nearest first, the same words only once
        StringBuilder why = new StringBuilder();
        String last = ts.isEmpty() ? "" : words(ts.get(0).name);
        int shown = 0;
        for (int i = 1; i < ts.size() - 1 && shown < 3; i++) {
            String s = words(ts.get(i).name);
            if (s.equals(last)) continue;
            last = s;
            String n = plain(ts.get(i).note);
            if (shown++ > 0) why.append(" < ");
            why.append(s.toLowerCase(Locale.ROOT)); if (shown == 1 && !n.isEmpty()) why.append(" (").append(n).append(")");
        }
        if (why.length() > 0) doing.add(new Row("For", why.toString(), 0xFFB8D8B8));
        int goalAt = at; while (goalAt < rows.size() && !rows.get(goalAt).head.equals("Next")) goalAt++;
        rows.addAll(goalAt, doing);
        if (brain.question != null) rows.add(new Row("Asking", brain.question.text(), 0xFFFFD060));

        int max = Math.min(230, g.guiWidth() / 2 - 10), headW = 0;
        for (Row r : rows) headW = Math.max(headW, mc.font.width(r.head) + 6);
        List<net.minecraft.util.FormattedCharSequence> text = new ArrayList<>(); List<Row> of = new ArrayList<>();
        int w = mc.font.width("Factory Bot  00 of 00 steps");
        for (Row r : rows) {
            int k = 0;
            for (var part : mc.font.split(net.minecraft.network.chat.Component.literal(r.text), max - headW)) {
                if (k == 2) break; // two lines each at most
                text.add(part); of.add(k++ == 0 ? r : new Row("", "", r.color)); w = Math.max(w, headW + mc.font.width(part));
            }
        }
        int h = 14 + (planned ? 5 : 0) + text.size() * 10, x = 5, y = Math.max(4, (g.guiHeight() - h) / 2);
        g.fill(x - 3, y - 4, x + w + 4, y + h + 1, 0xA0101010);
        g.fill(x - 3, y - 4, x - 2, y + h + 1, going ? 0xFF90E090 : 0xFFFFD060);
        g.drawString(mc.font, "Factory Bot" + (planned ? "  " + over + " of " + plan.steps.size() + " steps" : ""), x, y, 0xFFFFC850);
        y += 12;
        if (planned) { g.fill(x, y - 1, x + w, y + 1, 0xFF404040); g.fill(x, y - 1, x + w * over / plan.steps.size(), y + 1, 0xFF90E090); y += 5; }
        for (int i = 0; i < text.size(); i++, y += 10) {
            g.drawString(mc.font, of.get(i).head, x, y, 0xFF8FB8FF);
            g.drawString(mc.font, text.get(i), x + headW, y, of.get(i).color);
        }
    }
}
