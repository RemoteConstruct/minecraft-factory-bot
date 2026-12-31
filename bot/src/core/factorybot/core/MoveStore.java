package factorybot.core;

import java.util.*;

/** "/bot move_store x y z": all that lies in the old store goes into the new one there, by the backpackful. What is my own in bag and backpack stays with me. */
public final class MoveStore extends Task {
    private final Long to; private long from = Long.MIN_VALUE;
    private int phase, trips, moved, before, stale, loads;
    /** Put into the backpack for the move, and in my bag for it. */
    private final Map<String, Integer> packed = new LinkedHashMap<>(), load = new LinkedHashMap<>(), mine = new HashMap<>();
    /** Every kind I took out of the old store. */
    private final Set<String> kinds = new HashSet<>(); private Map<String, Integer> own;
    private Map<String, Integer> was = Map.of(); private final Set<String> never = new HashSet<>(); private final Map<String, Integer> misses = new HashMap<>();
    MoveStore(Brain b, Long to) { super(b, "move_store"); this.to = to; note = "moving the store"; }
    public boolean patient() { return true; }
    private Chests.Rec rec(long p) { return b.chests.get(b.me.dimension(), p); }
    private int sum(long p) { Chests.Rec r = rec(p); return r == null ? 0 : r.items.values().stream().mapToInt(i -> i).sum(); }
    private Map<String, Integer> bag() { Map<String, Integer> m = new HashMap<>(); for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty()) m.merge(i.id, i.count, Integer::sum); } return m; }
    /** What of this kind is for the move: all but what I had on me when I began. */
    private int extra(String id) { return Math.max(0, b.bag.count(id) - mine.getOrDefault(id, 0)); }
    /** What lies in the backpack for the move: what it holds now less what it held when I began. */
    private void count() { packed.clear(); Chests.Rec p = b.me.hasPack() ? b.chests.pack() : null; if (p == null) return; for (var e : p.items.entrySet()) { int n = e.getValue() - own.getOrDefault(e.getKey(), 0); if (n > 0 && kinds.contains(e.getKey())) packed.put(e.getKey(), n); } }
    private void look(long p, String why) { b.push(new Work.Visit(b, why, p, 200, (m, o) -> { if (m.loading) return R.RUN; b.chests.record(b.me.dimension(), p, b.mem.info(P.x(p), P.y(p), P.z(p)).id, m); return R.DONE; }), why); }
    public R tick(Out out) {
        b.grant(400);
        note = "moving the store, " + moved + " things, trip " + (trips + 1);
        switch (phase) {
            case 0 -> {
                if (to == null) return fail("say where the new store is: /bot move_store x y z");
                Chests.Rec best = null; for (Chests.Rec r : b.chests.all.values()) if (r.pos != Chests.PACK && r.pos != to && r.dim.equals(b.me.dimension()) && Chests.terminal(r) && !r.items.isEmpty() && (best == null || r.items.size() > best.items.size())) best = r;
                if (best == null) return fail("I know no storage terminal with anything in it. Scan it first");
                from = best.pos; mine.putAll(bag()); phase = 1;
                if (b.me.hasPack()) b.push(new Tasks.LookInPack(b).within(30), "what is in my backpack");
                look(to, "looking into the new store");
            }
            case 1 -> { if (rec(to) == null) return ++stale > 2 ? fail("I cannot open the new store at " + P.str(to)) : retry(to); own = b.me.hasPack() && b.chests.pack() != null ? new HashMap<>(b.chests.pack().items) : new HashMap<>(); if (Chests.terminal(rec(to)) && rec(to).items.keySet().containsAll(rec(from).items.keySet()) && sum(to) >= sum(from)) return fail("that is the same store: both list the same things"); phase = 2; loads = 0; stale = 0; look(from, "looking into the old store"); }
            // one bagful, most of a kind first
            case 2 -> {
                load.clear(); int room = b.bag.free() - 2;
                Chests.Rec r = rec(from); if (r == null) return fail("I cannot open the old store");
                List<Map.Entry<String, Integer>> l = new ArrayList<>(r.items.entrySet()); l.removeIf(e -> e.getValue() <= 0 || never.contains(e.getKey())); l.sort((x, y) -> y.getValue() - x.getValue());
                if (l.isEmpty()) { phase = packed.isEmpty() && kinds.stream().allMatch(k -> extra(k) == 0) ? 9 : 5; return R.RUN; }
                boolean more = true;
                while (room > 0 && more) { more = false; for (var e : l) { int have = load.getOrDefault(e.getKey(), 0), n = Math.min(64, e.getValue() - have); if (n <= 0 || room <= 0) continue; load.merge(e.getKey(), n, Integer::sum); room--; more = true; } }
                if (load.isEmpty()) return fail("my bag is full of my own things, I need some free slots");
                kinds.addAll(load.keySet()); was = bag(); phase = 3; b.push(new Tasks.Fetch(b, load).just(from).keep(load.keySet()), "for the new store");
            }
            case 3 -> {
                Map<String, Integer> now = bag(); int got = 0; for (String k : load.keySet()) { int d = now.getOrDefault(k, 0) - was.getOrDefault(k, 0); if (d > 0) { got += d; misses.remove(k); } else if (b.bag.free() > 2 && misses.merge(k, 1, Integer::sum) >= 3) never.add(k); }
                load.keySet().removeIf(k -> extra(k) <= 0);
                if (got == 0) { if (++stale > 4) { stale = 0; phase = packed.isEmpty() && kinds.stream().allMatch(k -> extra(k) == 0) ? 9 : 5; return R.RUN; } phase = 2; return R.RUN; }
                stale = 0;
                Chests.Rec pk = b.me.hasPack() ? b.chests.pack() : null;
                // things I carry some of myself stay in the bag, or mine would go along with them
                Set<String> ids = new HashSet<>(load.keySet()); ids.removeIf(k -> mine.getOrDefault(k, 0) > 0);
                if (pk != null && pk.free >= 6 && loads++ < 24 && !ids.isEmpty()) { was = bag(); phase = 4; b.push(new Tasks.Deposit(b, "the store", 0, Chests.PACK).these(ids).within(90), "into the backpack"); return R.RUN; }
                phase = 5;
            }
            case 4 -> { int d = 0; for (String k : kinds) d += Math.max(0, was.getOrDefault(k, 0) - b.bag.count(k)); count(); phase = d == 0 || b.bag.free() < 6 ? 5 : 2; }
            // over there: out of the bag, then the backpack by the bagful
            case 5 -> { Set<String> ids = new HashSet<>(); for (String k : bag().keySet()) if (extra(k) > 0 && kinds.contains(k)) ids.add(k); before = total(ids); if (ids.isEmpty()) { phase = 7; return R.RUN; } phase = 6; load.clear(); for (String k : ids) load.put(k, extra(k)); for (String k : ids) if (mine.getOrDefault(k, 0) > 0) { b.push(new Tasks.Deposit(b, k, extra(k), to), "into the new store"); ids.remove(k); break; } if (!ids.isEmpty()) b.push(new Tasks.Deposit(b, "the store", 0, to).these(ids), "into the new store"); }
            case 6 -> { int d = before - total(load.keySet()); moved += Math.max(0, d); if (d <= 0) { if (++stale > 3) return fail("the new store takes nothing more. " + moved + " things are over there, the rest of this load is in my bag and backpack"); } else stale = 0; phase = 5; }
            case 7 -> {
                count(); if (packed.isEmpty()) { trips++; phase = 2; loads = 0; load.clear(); look(from, "looking into the old store"); return R.RUN; }
                int room = b.bag.free() - 2; load.clear(); for (var e : packed.entrySet()) { int n = Math.min(e.getValue(), room * 64); if (n <= 0) break; load.put(e.getKey(), n); room -= (n + 63) / 64; }
                if (load.isEmpty()) return fail("no free slot in my bag to unpack with");
                was = bag(); phase = 8; b.push(new Tasks.Fetch(b, load).just(Chests.PACK).keep(load.keySet()), "out of the backpack");
            }
            case 8 -> { int got = 0; for (String k : load.keySet()) got += Math.max(0, b.bag.count(k) - was.getOrDefault(k, 0)); if (got == 0 && ++stale > 3) return fail("I do not get the things out of my backpack"); phase = 5; }
            default -> { String t = moved + " things moved in " + trips + (trips == 1 ? " trip" : " trips") + (never.isEmpty() ? "" : ". I could not take " + never.size() + " kinds"); b.event("store_moved", t); return done(t); }
        }
        return R.RUN;
    }
    private R retry(long p) { look(p, "looking into the new store"); return R.RUN; }
    private int total(Collection<String> ids) { int n = 0; for (String k : ids) n += extra(k); return n; }
}
