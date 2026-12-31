package factorybot.core;

/** At the stonecutter in my own backpack: out of the backpack, through the cutter and back in, without a step. */
public final class PackCut extends Tasks.AtBox {
    private final String in, out; private final int n;
    private int start = -1, last = -1, idle, asks, sum; private long next; private String err = "";
    public PackCut(Brain b, String in, String out, int n) { super(b, "bench"); this.in = in; this.out = out; this.n = Math.max(1, n); note = n + "x " + out; }
    private int total(MenuView m) { int k = 0; for (int i = 0; i < m.own; i++) if (m.slots.get(i).id.equals(out)) k += m.slots.get(i).count; for (int s = 0; s < 36; s++) if (m.mine[s] >= 0 && m.slots.get(m.mine[s]).id.equals(out)) k += m.slots.get(m.mine[s]).count; return k; }
    private int made() { return start < 0 ? 0 : sum - start; }
    R inside(MenuView m, Out o) {
        if (b.tick < next) return R.RUN;
        next = b.tick + 3 + b.rnd.nextInt(3);
        if (m.cutIn < 0) { err = "there is no stonecutter in my backpack"; return R.DONE; }
        sum = total(m); if (start < 0) start = sum;
        if (sum != last) { last = sum; idle = 0; } else if (++idle > 40) err = "the stonecutter in my backpack does not go on";
        boolean over = made() >= n || !err.isEmpty();
        if (!m.carried.empty()) {
            if (!over && m.carried.id.equals(in) && m.cutItem.empty()) { b.me.click(m.cutIn, 0, Avatar.Click.PICKUP); return R.RUN; }
            int to = -1; for (int i = 0; i < m.own && to < 0; i++) if (m.slots.get(i).id.equals(m.carried.id) && m.slots.get(i).count + m.carried.count <= m.slots.get(i).max * Chests.deep(m)) to = i;
            for (int i = 0; i < m.own && to < 0; i++) if (m.slots.get(i).empty()) to = i;
            for (int s = 0; s < 36 && to < 0; s++) if (m.mine[s] >= 0 && m.slots.get(m.mine[s]).empty()) to = m.mine[s];
            if (to >= 0) { b.me.click(to, 0, Avatar.Click.PICKUP); return R.RUN; }
            return R.DONE; // closing puts it into my bag
        }
        if (!m.cutItem.empty() && (over || !m.cutItem.id.equals(in)) && idle < 60) { b.me.click(m.cutIn, 0, Avatar.Click.QUICK); if (over) idle++; return R.RUN; }
        if (over) { b.chests.record(b.me.dimension(), Chests.PACK, Chests.WORN, m); return R.DONE; }
        // what comes out may land in my bag: over into the backpack before it is full
        if (b.bag.free() < 3) for (int s = 0; s < 36; s++) if (m.mine[s] >= 0 && m.slots.get(m.mine[s]).id.equals(out)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; }
        if (m.cutItem.empty()) {
            int from = -1; for (int i = 0; i < m.own; i++) if (m.slots.get(i).id.equals(in) && (from < 0 || m.slots.get(i).count > m.slots.get(from).count)) from = i;
            if (from < 0) for (int s = 0; s < 36; s++) if (m.mine[s] >= 0 && m.slots.get(m.mine[s]).id.equals(in)) from = m.mine[s];
            if (from < 0) { err = "ran out of " + in; return R.RUN; }
            b.me.click(from, 0, Avatar.Click.PICKUP); return R.RUN;
        }
        if (!m.cutResult.id.equals(out) || m.cutResult.empty()) { if (++asks > 12 + made() / 16) err = "the stonecutter in my backpack does not offer " + out; else b.me.cut(out); next = b.tick + 6; return R.RUN; }
        b.me.click(m.cutOut, 0, Avatar.Click.QUICK);
        return R.RUN;
    }
    void unreachable(String why) { err = why; b.missed(box); }
    public R tick(Out o) {
        if (box == Long.MIN_VALUE) { begin(Chests.PACK); return R.RUN; }
        if (!run(o)) return R.RUN;
        if (made() > 0) b.cutFails = 0;
        return made() > 0 ? done("cut " + made() + " " + out) : fail(err.isEmpty() ? "nothing was cut" : err);
    }
    /** Out of what in my backpack this can be cut, and how many of it at most: {thing, number}. What a building itself still needs of that thing stays. Null when not. */
    static Object[] source(Brain b, String id, java.util.Map<String, Integer> keep) {
        Chests.Rec pk = b.me.hasPack() ? b.chests.pack() : null;
        if (pk == null || !pk.cutter || !b.cfg.useBenches || b.recipes == null || b.recipes.pack == null) return null;
        String best = null; int most = 0;
        for (Resolver.Way y : b.recipes.pack.ways) {
            if (y.kind != Resolver.Kind.BENCH || !y.station.equals(Bench.CUTTER) || !y.out.equals(id) || y.in.isEmpty()) continue;
            for (String o : y.in.get(0).any()) { int k = pk.items.getOrDefault(o, 0); k = (int) (Math.min(k, b.owned(true).getOrDefault(o, 0) - keep.getOrDefault(o, 0)) * y.makes); if (k > most && !o.equals(id)) { most = k; best = o; } }
        }
        return best == null ? null : new Object[] {best, most};
    }
}
