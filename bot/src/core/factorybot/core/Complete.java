package factorybot.core;

import java.util.*;

/** Tab completion and "did you mean" for the /bot command. Pure text work, no game classes. */
public final class Complete {
    private Complete() {}
    public static final int CAP = 200;
    public static final List<String> GROUPS = List.of("logs", "wood", "stone", "cobblestone", "dirt", "sand", "gravel", "clay", "flint", "crops", "wheat", "ores",
            "coal", "iron", "copper", "zinc", "gold", "lapis", "redstone", "diamond", "emerald", "quartz");
    private static final List<String> COUNTS = List.of("1", "8", "16", "32", "64");

    /** Lists the game layer supplies. Full id lists are built once; the others are small and current. */
    public interface Source {
        List<String> blocks(); List<String> items(); List<String> makeable(); List<String> smeltable();
        List<String> seen(); List<String> inChests(); List<String> inBag(); List<String> placeable(); List<String> players();
        default List<String> modules() { return List.of(); }
        default List<String> schematics() { return List.of(); }
        /** Block under the crosshair, or null; and where we stand. */
        int[] lookingAt(); int[] standing();
    }
    /** @param start index in the typed text where the suggestions go */
    public record Result(int start, List<String> options) {}

    /** Smaller is better, -1 = no match. */
    static int score(String id, String typed) {
        if (typed.isEmpty()) return 3;
        id = id.toLowerCase(Locale.ROOT);
        String p = Names.path(id);
        boolean full = typed.indexOf(':') >= 0;
        String in = full ? id : p;
        if (in.equals(typed)) return 0;
        if (in.startsWith(typed)) return 1;
        int at = in.indexOf(typed);
        if (at > 0) return in.contains("_" + typed) ? 2 : 3;
        return id.contains(typed) ? 4 : -1; // matches the mod name
    }
    /** Preferred entries that match come first in their given order, then the best of the rest. */
    public static List<String> rank(Collection<String> prefer, List<String> all, String typed, int cap) {
        String t = typed.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String s : prefer) if (out.size() < cap && score(s, t) >= 0) out.add(s);
        if (out.size() >= cap) return new ArrayList<>(out);
        List<List<String>> by = new ArrayList<>();
        for (int i = 0; i < 10; i++) by.add(new ArrayList<>());
        for (String s : all) { int k = score(s, t); if (k >= 0) by.get(k * 2 + (s.startsWith("minecraft:") || s.indexOf(':') < 0 ? 0 : 1)).add(s); }
        for (List<String> l : by) {
            if (!t.isEmpty()) l.sort(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()));
            for (String s : l) { if (out.size() >= cap) return new ArrayList<>(out); out.add(s); }
        }
        return new ArrayList<>(out);
    }

    public static Result suggest(String line, Collection<String> extraTasks, Source s) {
        int start = line.lastIndexOf(' ') + 1;
        String word = line.substring(start);
        String[] before = start == 0 ? new String[0] : line.substring(0, start).trim().split("\\s+");
        if (before.length == 0) {
            List<String> t = new ArrayList<>(Orders.names());
            t.addAll(extraTasks);
            return new Result(start, rank(List.of(), t, word, CAP));
        }
        String task = before[0].toLowerCase(Locale.ROOT);
        if (task.equals("home")) task = "go_home";
        if (task.equals("scan")) task = "scan_chests";
        String first = before.length > 1 ? before[1] : word;
        if (task.equals("mine") && (first.isEmpty() || !first.matches("[-~^]?\\d*"))) task = "gather"; // names work after "mine" too
        List<String> args = Orders.argNames(task);
        int n = before.length - 1;
        if (n >= args.size()) return new Result(start, List.of());
        String arg = args.get(n);
        List<String> l = switch (arg) {
            case "what" -> what(task, word, s);
            case "file" -> rank(s.schematics(), List.of(), word, CAP);
            case "who" -> rank(s.players(), List.of(), word, CAP);
            case "time" -> { String k = before[before.length - 1]; yield prefix(k.equals("at") ? List.of("23:00", "01:00", "04:00") : k.equals("more") ? List.of("15", "30", "1h") : List.of("30m", "1h", "2h30m", "4h"), word); }
            case "count" -> prefix(task.equals("deposit") ? List.of("0", "1", "8", "16", "32", "64") : COUNTS, word);
            case "x", "y", "z" -> coords(task, arg, before, word, s);
            case "seconds" -> prefix(List.of("60", "300", "600", "1800"), word);
            case "radius" -> prefix(task.equals("scan_chests") ? List.of("16", "32", "48", "64") : List.of("1", "2", "5"), word);
            case "rotation" -> prefix(List.of("0", "90", "180", "270"), word);
            case "legs" -> prefix(List.of("1", "3", "10"), word);
            case "heading" -> prefix(List.of("0", "90", "180", "-90"), word);
            default -> List.of();
        };
        return new Result(start, l);
    }
    private static List<String> what(String task, String w, Source s) {
        switch (task) {
            case "gather" -> { List<String> f = new ArrayList<>(s.seen()); if (w.isEmpty()) f.addAll(0, GROUPS.subList(0, 4)); f.addAll(GROUPS); return rank(f, s.blocks(), w, CAP); }
            case "leave", "quit" -> { return prefix(List.of("in", "at", "now", "off", "more"), w); }
            case "tank" -> { return prefix(List.of("lava", "water"), w); }
            case "finish" -> { return rank(new ArrayList<>(s.schematics()), List.of(), w, CAP); }
            case "build" -> { List<String> f = new ArrayList<>(s.schematics()); f.addAll(List.of("status", "resume", "anyway", "stop")); return rank(f, List.of(), w, CAP); }
            case "cannon" -> { return prefix(List.of("check", "fix", "load", "print", "verify"), w); }
            case "module" -> { return rank(s.modules(), List.of(), w, CAP); }
            case "get", "deliver", "where" -> { return rank(List.of("minecraft:iron_ingot", "minecraft:oak_log"), s.items(), w, CAP); }
            case "craft", "need" -> { return rank(List.of(), s.makeable(), w, CAP); }
            case "smelt" -> { return rank(List.of(), s.smeltable(), w, CAP); }
            case "withdraw" -> { return rank(s.inChests(), w.isEmpty() ? List.of() : s.items(), w, CAP); }
            case "deposit" -> { List<String> f = new ArrayList<>(List.of("all", "junk")); f.addAll(s.inBag()); return rank(f, List.of(), w, CAP); }
            case "place" -> { return rank(s.placeable(), w.isEmpty() ? List.of() : s.blocks(), w, CAP); }
            default -> { return rank(List.of(), s.items(), w, CAP); }
        }
    }
    private static List<String> prefix(List<String> l, String w) { List<String> o = new ArrayList<>(); for (String s : l) if (s.startsWith(w)) o.add(s); return o; }
    private static List<String> coords(String task, String arg, String[] before, String w, Source s) {
        LinkedHashSet<String> o = new LinkedHashSet<>();
        for (int[] p : new int[][] {s.lookingAt(), s.standing()}) {
            if (p == null) continue;
            // once x is typed only offer the spot it belongs to
            int k = arg.equals("x") ? 0 : arg.equals("y") ? 1 : 2;
            boolean same = true;
            for (int i = 0; i < k; i++) same &= before[before.length - k + i].equals("" + p[i]);
            if (!same) continue;
            StringBuilder b = new StringBuilder();
            for (int i = k; i < 3; i++) { if (i > k) b.append(' '); b.append(p[i]); }
            o.add(b.toString());
            if (k < 2) o.add("" + p[k]);
        }
        return prefix(new ArrayList<>(o), w);
    }

    /** The one id a typed name stands for, or null. A bare name may belong to any mod, but only if there is just one. */
    public static String resolve(String typed, Collection<String> ids) {
        String t = typed.toLowerCase(Locale.ROOT);
        if (t.indexOf(':') >= 0) return ids.contains(t) ? t : null;
        if (ids.contains("minecraft:" + t)) return "minecraft:" + t;
        String hit = null;
        for (String s : ids) if (Names.path(s).equals(t)) { if (hit != null) return null; hit = s; }
        return hit;
    }
    /** The few closest names to a mistyped one. */
    public static List<String> closest(String typed, Collection<String> ids, int n) {
        String t = Names.path(typed.toLowerCase(Locale.ROOT));
        PriorityQueue<Object[]> q = new PriorityQueue<>((a, b) -> Double.compare((double) b[0], (double) a[0]));
        for (String s : ids) {
            String p = Names.path(s);
            if (Math.abs(p.length() - t.length()) > 12) continue;
            double d = distance(t, p) - (p.contains(t) ? 3 : 0) + (s.startsWith("minecraft:") ? 0 : 0.5) + p.length() * 0.01;
            if (q.size() < n) q.add(new Object[] {d, s}); else if (d < (double) q.peek()[0]) { q.poll(); q.add(new Object[] {d, s}); }
        }
        LinkedList<String> o = new LinkedList<>();
        while (!q.isEmpty()) o.addFirst((String) q.poll()[1]);
        return o;
    }
    /** Edits between two words, a swap of neighbours counting once. */
    static int distance(String a, String b) {
        int[] pp = new int[b.length() + 1], p = new int[b.length() + 1], c = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            c[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int k = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                c[j] = Math.min(Math.min(c[j - 1], p[j]) + 1, p[j - 1] + k);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) c[j] = Math.min(c[j], pp[j - 2] + 1);
            }
            int[] t = pp; pp = p; p = c; c = t;
        }
        return p[b.length()];
    }
    /** Fix up or refuse the name in a typed order. Null when fine, otherwise what to tell the player. */
    public static String check(Orders.Order o, Source s) {
        String w = o.s("what");
        if (w == null || o.task.equals("leave") || o.task.equals("quit") || o.task.equals("cannon") || o.task.equals("claim") || o.task.equals("plan") || o.task.equals("deliver") || o.task.equals("where") || o.task.equals("build") || o.task.equals("module") || o.task.equals("deposit") && (w.equals("all") || w.equals("junk"))) return null;
        if (o.task.equals("gather")) {
            if (GROUPS.contains(w) || Names.isGroup(w)) return null;
            List<String> all = s.blocks();
            if (resolve(w, new HashSet<>(all)) != null || resolve(w, new HashSet<>(s.items())) != null) return null;
            for (String b : all) if (Names.path(b).equals(Names.path(w)) && w.indexOf(':') < 0) return null; // several mods have it: any will do
            List<String> c = new ArrayList<>(GROUPS);
            c.addAll(all);
            return "I do not know \"" + w + "\". Did you mean " + String.join(", ", closest(w, c, 3)) + "?";
        }
        Set<String> ids = new HashSet<>(s.items());
        if (ids.isEmpty()) return null; // lists not ready yet
        if (ids.contains(w)) return null;
        String bare = w.startsWith("minecraft:") ? w.substring(10) : w, hit = resolve(bare, ids);
        if (hit != null) { o.args.put("what", hit); return null; }
        List<String> same = new ArrayList<>();
        for (String i : ids) if (Names.path(i).equals(bare)) same.add(i);
        Collections.sort(same);
        return "I do not know \"" + bare + "\". Did you mean " + String.join(", ", same.isEmpty() ? closest(bare, ids, 3) : same.subList(0, Math.min(3, same.size()))) + "?";
    }
}
