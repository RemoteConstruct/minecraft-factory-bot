package factorybot.core;

import java.util.*;

/** What is to be printed one after the other: order.txt beside the schematics, a line each, "name | why | what it needs first". Printed is what I remember finishing and what I see standing at its spot. */
public final class Prints {
    public record Row(String name, String why, String needs) {}
    private final Brain b;
    final Set<String> finished = new TreeSet<>();
    private List<String> lines = List.of(); private long readAt = -99999;
    private static final class Look { volatile Schem s; volatile boolean bad; long at = -99999; Boolean stands; }
    private final Map<String, Look> looks = new HashMap<>();
    Prints(Brain b) { this.b = b; }

    private void read() { if (b.cannon != null && (b.tick - readAt > 200 || b.tick < readAt)) { readAt = b.tick; lines = new ArrayList<>(b.cannon.order()); } }
    private static Row row(String l) { String[] q = l.split("\\|", -1); return new Row(q[0].trim(), q.length > 1 ? q[1].trim() : "", q.length > 2 ? q[2].trim() : ""); }
    private static boolean holds(String l) { return !l.isBlank() && !l.trim().startsWith("#"); }
    private String real(String n) { for (String k : b.cannon.names()) if (k.equalsIgnoreCase(n)) return k; return null; }
    /** In order, printed ones too, and only what there is a file of. */
    public List<Row> rows() {
        if (b.cannon == null) return List.of();
        read(); List<Row> r = new ArrayList<>();
        for (String l : lines) if (holds(l)) { Row q = row(l); String n = real(q.name); if (n != null && r.stream().noneMatch(k -> k.name.equals(n))) r.add(new Row(n, q.why, q.needs)); }
        return r;
    }
    public List<Row> open() { return rows().stream().filter(q -> !done(q.name)).toList(); }
    public Row next() { List<Row> l = open(); return l.isEmpty() ? null : l.get(0); }

    /** Its blocks stand where it belongs, null when I have not seen enough of the place. */
    private Boolean stands(String name) {
        int[] at = b.cannon.spot(name); if (at == null || b.me == null || !"minecraft:overworld".equals(b.me.dimension())) return null;
        Look k = looks.get(name);
        if (k == null) { Look n = new Look(); looks.put(name, n); b.pool.execute(() -> { try { n.s = Schem.read(b.cannon.read(name)); } catch (Exception | LinkageError e) { n.bad = true; } }); return null; }
        if (k.s == null || k.bad) return null;
        if (b.tick - k.at > 200 || b.tick < k.at) {
            k.at = b.tick + Math.floorMod(name.hashCode(), 60); // not all of them in one tick
            Schem.Seen s = k.s.compare(b.mem, at[0], at[1], at[2], 0, (x, y, z) -> true); int seen = s.right() + s.wrong();
            k.stands = seen * 2 < k.s.solid() || seen == 0 ? null : (Boolean) (s.right() >= seen * 0.85);
        }
        return k.stands;
    }
    public boolean done(String name) { Boolean s = stands(name); return s != null ? s : finished.contains(name.toLowerCase(Locale.ROOT)); }
    public void finish(String name) { if (finished.add(name.toLowerCase(Locale.ROOT))) b.save(); Look k = looks.get(name); if (k != null) k.at = -99999; }

    private static final java.util.regex.Pattern COUNT = java.util.regex.Pattern.compile("(?:about |some )?(\\d+) (.+)");
    /** What it still lacks, short: "waits for castle brass", "needs 1 ender pearl". Empty when all is there. */
    public String lacks(Row r, Map<String, Integer> own) {
        List<String> l = new ArrayList<>();
        for (String part : r.needs.split(",")) {
            String s = part.trim(); if (s.isEmpty()) continue;
            String n = real(s.replace(' ', '_'));
            if (n != null) { if (!done(n)) l.add("waits for " + n.replace('_', ' ')); continue; }
            var m = COUNT.matcher(s);
            if (m.matches()) { int want = Integer.parseInt(m.group(1)), have = count(m.group(2), own); if (have < want) l.add("needs " + want + " " + m.group(2) + (have > 0 ? " (" + have + " there)" : "")); continue; }
            l.add(s);
        }
        return String.join(", ", l);
    }
    /** The counted things it still lacks, as items: what I may make while nobody is here. */
    Map<String, Integer> wants(Row r, Map<String, Integer> own) {
        Map<String, Integer> l = new LinkedHashMap<>(); if (b.recipes == null) return l;
        for (String part : r.needs.split(",")) {
            var m = COUNT.matcher(part.trim()); if (!m.matches()) continue;
            int want = Integer.parseInt(m.group(1)), have = count(m.group(2), own); if (have >= want) continue;
            Set<String> as = forms(m.group(2)); String id = null;
            for (Set<String> from : List.of(own.keySet(), b.recipes.routes.keySet())) for (String k : from) if (as.contains(Names.path(k)) && (id == null || k.startsWith("minecraft:"))) id = k;
            if (id != null) l.put(id, want - have);
        }
        return l;
    }
    private static Set<String> forms(String words) {
        String w = words.trim().toLowerCase(Locale.ROOT).replace(' ', '_'); Set<String> as = new LinkedHashSet<>(List.of(w));
        if (w.endsWith("s")) as.add(w.substring(0, w.length() - 1)); if (w.endsWith("es")) as.add(w.substring(0, w.length() - 2)); if (w.endsWith("ies")) as.add(w.substring(0, w.length() - 3) + "y");
        return as;
    }
    private int count(String words, Map<String, Integer> own) {
        String w = words.trim().toLowerCase(Locale.ROOT).replace(' ', '_'); Set<String> as = new LinkedHashSet<>(List.of(w));
        if (w.endsWith("s")) as.add(w.substring(0, w.length() - 1)); if (w.endsWith("es")) as.add(w.substring(0, w.length() - 2)); if (w.endsWith("ies")) as.add(w.substring(0, w.length() - 3) + "y");
        int n = 0;
        for (var e : own.entrySet()) { String p = Names.path(e.getKey()); if (as.contains(p) || (as.contains("log") || as.contains("iron") || as.contains("gold")) && (as.contains("log") ? Names.isLog(e.getKey()) : as.contains(p.replace("_ingot", "")))) n += e.getValue(); }
        for (String a : as) if (a.endsWith("_bucket") && b.me != null && b.me.hasPack()) { n += b.chests.tank(a.substring(0, a.length() - 7)); break; }
        return n;
    }

    /** One place up (-1) or down (+1) among those still to come, and written down. */
    public void move(String name, int by) {
        List<Row> l = open(); int i = -1; for (int k = 0; k < l.size(); k++) if (l.get(k).name.equals(name)) i = k;
        if (i < 0 || i + by < 0 || i + by >= l.size()) return;
        int a = line(name), c = line(l.get(i + by).name); if (a < 0 || c < 0) return;
        // right before or behind the other one; what is printed or has no file in between stays in its order
        List<String> n = new ArrayList<>(lines); String s = n.remove(a); int to = line(n, l.get(i + by).name); n.add(by < 0 ? to : to + 1, s);
        lines = n; readAt = b.tick; if (!b.cannon.order(n)) b.say.accept("I could not write order.txt, the list goes back to how it was");
    }
    private int line(String name) { return line(lines, name); }
    private static int line(List<String> l, String name) { for (int i = 0; i < l.size(); i++) if (holds(l.get(i)) && row(l.get(i)).name.equalsIgnoreCase(name)) return i; return -1; }

    /** "Next on your list: ...", or empty. */
    String after() {
        if (rows().isEmpty()) return "";
        Row r = next(); if (r == null) return "Everything on your list is printed";
        String l = lacks(r, b.owned(true));
        return "Next on your list: " + r.name.replace('_', ' ') + (r.why.isEmpty() ? "" : ", " + r.why) + (l.isEmpty() ? "" : " (" + l + ")") + ". /bot next prints it";
    }
}
