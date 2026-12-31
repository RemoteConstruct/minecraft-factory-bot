package factorybot.core;

import java.util.*;

/**
 * What the bot wants, what it does about it and what stops it. Every job is written down when it starts and when it is over, and from that
 * comes the one thing it could not see before: that it has been at the same thing over and over.
 */
final class JobLog {
    private static final int DAY = 24000;
    static final class Entry {
        final String key; int starts, done, idle, fails, cuts; long ticks, lastFail = -999999; double gain;
        /** The last few tries that came to nothing, by the clock. */
        final Deque<Long> misses = new ArrayDeque<>(), calls = new ArrayDeque<>(); int doneThen; long banUntil;
        final Map<String, Integer> why = new HashMap<>();
        Entry(String key) { this.key = key; }
    }
    private record Open(Entry e, long at, double had, double x, double z) {}
    /** Where a look round ended, and when: the same corner again and again is no exploring. */
    private final ArrayDeque<long[]> ends = new ArrayDeque<>();
    private boolean stale(Open o) {
        long c = P.pack(P.floor(b.me.x()) >> 4, P.floor(b.me.y()) >> 4, P.floor(b.me.z()) >> 4); int n = 0;
        for (long[] q : ends) if (q[0] == c && b.tick - q[1] < 7000) n++;
        ends.addLast(new long[] {c, b.tick}); while (ends.size() > 40) ends.removeFirst();
        return n >= 2 || Math.hypot(b.me.x() - o.x, b.me.z() - o.z) < 8;
    }
    private final Brain b;
    private final Map<String, Entry> all = new HashMap<>();
    private final Map<Task, Open> open = new IdentityHashMap<>();
    private final Map<String, Integer> cut = new HashMap<>();
    private final StringBuilder lines = new StringBuilder();
    private long told;
    /** Little jobs at one exact spot: how often failed running, and when last. */
    private final Map<String, long[]> spots = new HashMap<>();
    private static String spot(Task t) { return t.name + " " + P.floor(t.target[0]) + " " + P.floor(t.target[1]) + " " + P.floor(t.target[2]); }
    /** Five times running the same thing for nothing is a fault, whatever the thing is: then it is left alone for a while, longer each time, and said aloud. */
    private static final int TOO_OFTEN = 5;
    private static final class Streak { int n, bans; long last, until; String why = ""; }
    private final Map<String, Streak> streaks = new HashMap<>();
    int repeats;
    /** What counts as the same thing: a block at its exact spot, a way down from where it started, all else by its wish. */
    private String same(Task t) {
        if (t.target != null && Set.of("mine", "place", "use").contains(t.name)) return spot(t);
        if (Set.of("stairs", "rise", "pokes", "descend", "break_out").contains(t.name)) return key(t) + " from " + (P.floor(b.me.x()) >> 2) + " " + (P.floor(b.me.y()) >> 2) + " " + (P.floor(b.me.z()) >> 2);
        return key(t);
    }
    private final Map<Task, String> sames = new IdentityHashMap<>();
    JobLog(Brain b) { this.b = b; }

    /** The same wish has the same name however far it has got: "gather: 5/24 raw_iron" and "gather: 1/24 raw_iron" are one. */
    static String key(Task t) {
        String own = t.wish();
        if (!own.isEmpty()) return t.name + " " + own;
        if (t.name.equals("goto") || t.name.equals("explore")) return t.name + " " + t.note.replaceAll("([0-9])\\b", "x"); // ten blocks here or there is the same place
        String n = t.note.replaceAll("-?[0-9]+(\\.[0-9]+)?", "#").replace("minecraft:", "");
        int c = n.indexOf(','); if (c > 0) n = n.substring(0, c);
        c = n.indexOf(": "); if (c > 0) n = n.substring(0, c);
        if (n.length() > 60) n = n.substring(0, 60);
        return t.name + (n.isEmpty() ? "" : " " + n) + (t.target != null && !t.name.equals("gather") ? " @" + (P.floor(t.target[0]) >> 3) + "," + (P.floor(t.target[1]) >> 3) + "," + (P.floor(t.target[2]) >> 3) : "");
    }
    private static String plain(String s) { String r = s.replaceAll("-?[0-9]+(\\.[0-9]+)?", "#"); return r.length() > 90 ? r.substring(0, 90) : r; }
    private static String q(String s) { return "\"" + s.replace("\\", "/").replace("\"", "'").replace("\n", " ") + "\""; }
    private void line(String what, Task t, String more) {
        lines.append("{\"t\":").append(b.me.gameTime()).append(",\"what\":\"").append(what).append("\",\"job\":").append(q(t.describe())).append(more).append("}\n");
        if (lines.length() > 6000) flush();
    }
    void flush() { if (lines.length() > 0) { b.link.jobs(lines.toString()); lines.setLength(0); } }

    void began(Task t, Task under) {
        Entry e = all.computeIfAbsent(key(t), Entry::new);
        e.starts++;
        open.put(t, new Open(e, b.tick, b.carried(), b.me.x(), b.me.z())); sames.put(t, same(t)); if (sames.size() > 300) sames.clear();
        if (under != null && t.side) cut.merge(under.name + " by " + t.name, 1, Integer::sum);
        line(t.side ? "cuts_in" : "starts", t, ",\"for\":" + q(under == null ? "" : under.name) + ",\"because\":" + q(t.because));
    }
    /** @param how "done", "failed" or "dropped" */
    void ended(Task t, String how) {
        Open o = open.remove(t);
        if (o == null) return;
        Entry e = o.e;
        long took = b.tick - o.at;
        if (t.target != null && t.refused == null) { if (how.equals("done")) spots.remove(spot(t)); else if (how.equals("failed")) { long[] s = spots.computeIfAbsent(spot(t), k -> new long[2]); s[0]++; s[1] = b.tick; if (spots.size() > 800) spots.values().removeIf(v -> b.tick - v[1] > 6000); } }
        double gain = b.carried() - o.had;
        e.ticks += took; e.gain += gain;
        String it = sames.remove(t);
        if (it != null && !how.equals("dropped") && t.refused == null && !b.me.dead() && !LITTLE.contains(t.name) && !t.name.equals("plan") && !t.name.equals("collect")) {
            boolean nothing = how.equals("failed") ? gain <= 0 && !t.note.contains("full") : BIG.contains(t.name) && !t.name.equals("goto") && !t.name.equals("look_around") && gain <= 0 && !(b.asked() && t.note.startsWith("took ")) && (t.name.equals("explore") ? stale(o) && !t.note.startsWith("spotted") : took <= 100);
            if (!nothing) streaks.remove(it);
            else {
                Streak s = streaks.computeIfAbsent(it, k -> new Streak());
                if (b.tick - s.last > 12000) s.n = 0;
                s.n++; s.last = b.tick; s.why = plain(t.note);
                if (s.n >= TOO_OFTEN) {
                    long rest = 2400L << Math.min(4, s.bans++); s.until = b.tick + rest; s.n = TOO_OFTEN - 2; repeats++;
                    b.log("REPEAT " + repeats + ": " + it + ", " + TOO_OFTEN + " times running for nothing (" + s.why + "). Left alone for " + rest / 1200 + " minutes");
                }
                if (streaks.size() > 1000) streaks.values().removeIf(v -> b.tick - v.last > 24000);
            }
        }
        if (how.equals("done")) { if (gain > 0 || took > 100 || !BIG.contains(t.name) || t.name.equals("goto") || t.name.equals("look_around")) e.done++; else e.idle++; if (took > 100 || gain > 0) e.misses.clear(); }
        else {
            if (how.equals("failed")) e.fails++; else e.cuts++;
            e.lastFail = b.tick; e.why.merge(how.equals("failed") ? plain(t.note) : "dropped", 1, Integer::sum);
            if (gain <= 0 && !b.me.dead() && !t.note.contains("full") && t.refused == null && how.equals("failed")) { e.misses.addLast(b.tick); while (e.misses.size() > 6) e.misses.removeFirst(); }
        }
        if (took > 40 || !how.equals("done")) line(how, t, ",\"s\":" + took / 20 + ",\"itself\":" + t.active / 20 + ",\"gain\":" + Math.round(gain * 10) / 10.0);
        if (open.size() > 200) open.clear();
    }
    /** Trips that cost minutes. Three of them for nothing within half a day, and the fourth is not started: something else first, then see again. */
    private static final Set<String> BIG = Set.of("gather", "recover_items", "descend", "explore", "hunt", "forage", "fish", "goto", "loot", "withdraw", "fetch", "into_cave", "farm", "kelp", "look_around");
    private static final Set<String> LITTLE = Set.of("shelter", "sleep", "wear", "tidy", "torch", "surface");
    String tired(Task t) {
        Streak k = streaks.get(same(t));
        if (k != null && b.tick < k.until) return "five times running for nothing (" + k.why + "), not now";
        Entry e = all.get(key(t));
        if (e == null) return null;
        // asked for thirty times in a minute and never got: two jobs that call each other round and round
        if (b.tick < e.banUntil) return "round in circles with it";
        e.calls.addLast(b.tick); while (e.calls.size() > 30) e.calls.removeFirst();
        if (e.calls.size() == 30 && b.tick - e.calls.peekFirst() < 1200 && e.done == e.doneThen && !LITTLE.contains(t.name)) { e.banUntil = b.tick + 2400; e.calls.clear(); return "round in circles with it"; }
        if (e.done != e.doneThen) { e.doneThen = e.done; e.calls.clear(); }
        if (!BIG.contains(t.name)) {
            // a little job at one spot that failed six times running is not going to work now
            long[] s = t.target == null || !Set.of("mine", "place", "use").contains(t.name) ? null : spots.get(spot(t));
            return s == null || LITTLE.contains(t.name) || s[0] < 5 || b.tick - s[1] > 6000 ? null : "that failed five times running at this spot";
        }
        e.misses.removeIf(m -> b.tick - m > DAY / 2);
        if (e.misses.size() < 3 || b.tick - e.lastFail > 6000) return null;
        String most = ""; int n = 0; for (var w : e.why.entrySet()) if (w.getValue() > n) { n = w.getValue(); most = w.getKey(); }
        return "that came to nothing " + e.misses.size() + " times already (" + most + ")";
    }
    void tick(Collection<Task> stack) {
        if (b.tick % 20 == 0 && open.size() > stack.size()) for (Task t : new ArrayList<>(open.keySet())) if (!stack.contains(t)) ended(t, "dropped");
        if (b.tick - told < 12000) return;
        told = b.tick; flush();
        List<Entry> l = new ArrayList<>(all.values());
        l.sort((p, q) -> Long.compare(q.ticks, p.ticks));
        StringBuilder s = new StringBuilder("jobs: ");
        int n = 0; for (Entry e : l) { if (n++ == 7) break; s.append(e.key).append(' ').append(e.ticks / 20).append(" s in ").append(e.starts).append(" (").append(e.done).append(" ok, ").append(e.fails).append(" failed, ").append(e.cuts).append(" dropped); "); }
        b.log(s.toString());
        l.sort((p, q) -> Integer.compare(q.fails + q.cuts, p.fails + p.cuts));
        s = new StringBuilder("jobs again and again: "); n = 0;
        for (Entry e : l) { if (n++ == 6 || e.fails + e.cuts < 3) break; String most = ""; int k = 0; for (var w : e.why.entrySet()) if (w.getValue() > k) { k = w.getValue(); most = w.getKey(); } s.append(e.key).append(" x").append(e.starts).append(", ").append(e.fails + e.cuts).append(" for nothing, mostly: ").append(most).append("; "); }
        b.log(s.toString());
        List<Map.Entry<String, Integer>> c = new ArrayList<>(cut.entrySet()); c.sort((p, q) -> q.getValue() - p.getValue());
        s = new StringBuilder("jobs cut short: "); n = 0; for (var e : c) { if (n++ == 8) break; s.append(e.getKey()).append(' ').append(e.getValue()).append("; "); }
        b.log(s.toString());
        if (all.size() > 1500) all.values().removeIf(e -> b.tick - e.lastFail > DAY && e.ticks < 2000);
    }
}
