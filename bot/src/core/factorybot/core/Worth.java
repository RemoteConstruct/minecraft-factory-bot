package factorybot.core;

import java.util.*;

/**
 * What a thing is worth to me at this moment: how much of it the step I am on and the next few steps still ask for,
 * and how much work it would be to get it again.
 */
public final class Worth {
    /** How far ahead it looks, and how much less a later step counts. */
    static final double[] AHEAD = {1, 0.8, 0.6, 0.45, 0.3};
    private final Brain b;
    /** What the next steps eat up, and how soon. */
    private volatile Map<String, Double> need = Map.of(), soon = Map.of();
    private volatile Resolver costs;
    private volatile boolean busy;
    private long at = Long.MIN_VALUE / 2;
    private String key = "";
    Worth(Brain b) { this.b = b; }

    /** The steps in the order they come: the first is the one at hand. Slow part off the game thread, now and then. */
    public void look(List<Plan.Step> steps) {
        if (b.recipes == null || busy || steps.isEmpty()) return;
        String k = steps.get(0).id;
        if (k.equals(key) && b.tick - at < 6000) return;
        key = k; at = b.tick; busy = true;
        List<Map<String, Integer>> wants = new ArrayList<>();
        for (Plan.Step s : steps) {
            Map<String, Integer> m = new TreeMap<>(s.materials);
            for (Plan.Act a : s.acts) if (a.kind.equals("get")) m.merge(a.what, a.count, Math::max);
            wants.add(m);
        }
        Resolver.World w = b.world(Set.of());
        Recipes r = b.recipes;
        b.pool.execute(() -> {
            try {
                Resolver q = new Resolver(r, w, Map.of());
                Map<String, Double> n = new HashMap<>(), g = new HashMap<>();
                for (int i = 0; i < wants.size() && i < AHEAD.length; i++) {
                    double near = AHEAD[i];
                    for (var e : wants.get(i).entrySet()) {
                        n.merge(e.getKey(), (double) e.getValue(), Double::sum); g.merge(e.getKey(), near, Math::max);
                        // one thing that cannot be had must not hide what the others need
                        for (Resolver.Act a : q.plan(Map.of(e.getKey(), e.getValue()), Map.of()).acts) if (!a.way.out.equals(e.getKey())) { n.merge(a.way.out, a.amount, Double::sum); g.merge(a.way.out, near, Math::max); }
                    }
                }
                soon = g; need = n; costs = q;
            } catch (Throwable e) { b.log("worth: " + e); }
            busy = false;
        });
    }
    /** So many are asked for by the next steps, all together. */
    double need(String id) { return need.getOrDefault(id, 0.0); }
    public boolean known() { return costs != null; }
    /** An ore by its metal: "zinc". */
    double needOre(String metal) {
        double n = 0;
        for (var e : need.entrySet()) { String p = Names.path(e.getKey()); if (p.equals("raw_" + metal) || p.equals(metal) || p.equals(metal + "_lazuli")) n = Math.max(n, e.getValue()); }
        return n;
    }
    /** Work to get one again; what nobody can make or find is dear. */
    private double effort(String id) {
        Resolver q = costs;
        if (q != effortOf) { effortOf = q; efforts.clear(); }
        return efforts.computeIfAbsent(id, k -> work(q, k));
    }
    private Resolver effortOf;
    private final Map<String, Double> efforts = new java.util.concurrent.ConcurrentHashMap<>();
    /** What so many of it are worth, lying in some chest: the work to get them again, and more when the next steps want them. */
    double value(String id, int n) {
        if (costs == null && !(Haul.rank(id) == 5 && !id.endsWith("bucket") || id.contains("diamond") || id.contains("netherite") || id.contains("emerald"))) return Math.min(60, 12 + n); // nothing worked out yet
        if (costs == null || Haul.rank(id) == 5 && !id.endsWith("bucket") || id.contains("diamond") || id.contains("netherite") || id.contains("emerald")) return 99;
        double again = 6 * Math.log(1 + effort(id) * Math.min(n, 64) / 4.0) / Math.log(2), k = need(id);
        return again + (k > 0 ? 25 * soon.getOrDefault(id, 0.0) * Math.min(1, n / Math.min(k, 64)) : 0);
    }
    private static double work(Resolver q, String id) {
        double c = q == null ? 8 : q.cost(id);
        return Double.isInfinite(c) ? 30 : Math.max(0.1, Math.min(60, c));
    }
    /** More is dearer, about 0 to 100. */
    public double price(ItemView i) {
        if (i.empty()) return -1;
        double old = Haul.price(i);
        String p = Names.path(i.id);
        // what I fight, dig and sleep with is no question of recipes
        if (i.maxDamage > 0 || p.endsWith("_bed")) return old;
        if (i.building && b.bag.countBuilding() - i.count < 24 && (p.contains("cobble") || p.equals("dirt"))) old = Math.max(old, 40); // the last stack to build and climb with
        if (costs == null) return old;
        double again = 6 * Math.log(1 + effort(i.id) * Math.min(i.count, 32) / 4.0) / Math.log(2), n = need(i.id), want = 0;
        if (n > 0) want = 38 * soon.getOrDefault(i.id, 0.0) * Math.min(1, i.count / Math.min(n, i.max > 0 ? i.max : 64));
        double v = Math.min(45, again) * (n > 0 ? 1 : 0.7) + want;
        if (Haul.rank(i.id) == 1) v += Work.meals(b) < 8 ? 35 : 12;
        if (n <= 0 && old < 9) v = Math.min(v, 6 + old / 4); // rubble stays rubble, however long it took to dig
        return Math.max(v, old >= 70 || old == 40 ? old : 0);
    }
}
