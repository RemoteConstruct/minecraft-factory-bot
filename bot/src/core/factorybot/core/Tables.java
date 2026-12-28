package factorybot.core;

import java.util.*;

/** One crafting table at home is enough: the others are taken up again, the one closest to the middle of home stays. */
public final class Tables extends Task {
    private static final int NEAR = 40;
    private final Set<Long> left = new HashSet<>();
    private long going = Long.MIN_VALUE;
    private int got;
    public Tables(Brain b) { super(b, "tables"); note = "taking up the crafting tables nobody needs"; }

    /** All crafting tables I remember round home, the closest to the middle first. What the memory of an older version did not know as a table is put on the list of things worth knowing. */
    static List<Long> known(Brain b) {
        List<Long> l = new ArrayList<>();
        if (b.home == null || !b.home.dim().equals(b.me.dimension())) return l;
        b.scanNear(i -> i.is(Cells.WORKBENCH), NEAR * 2, (p, d) -> { if (P.dist(p, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < NEAR) l.add(p); });
        l.sort(Comparator.comparingDouble(p -> P.dist(p, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos()))));
        for (long p : l) b.mem.notable.put(p, b.mem.cell(P.x(p), P.y(p), P.z(p)));
        return l;
    }
    public static boolean due(Brain b) { int n = 0; for (long p : known(b)) if (!b.shut(p)) n++; return n > 1; }
    private final Map<Long, Integer> tried = new HashMap<>();
    public R tick(Out out) {
        List<Long> l = known(b); l.removeIf(p -> b.shut(p) || left.contains(p));
        note = "crafting tables: " + got + " taken up";
        if (l.size() < 2) return done("took up " + (got + (going == Long.MIN_VALUE ? 0 : 1)) + " crafting tables, one stays");
        if (b.bag.free() == 0 && b.bag.count("minecraft:crafting_table") == 0) return fail("bag is full");
        long keep = l.get(0), next = Long.MIN_VALUE; double bd = 1e9;
        for (long p : l) { double d = P.dist(p, b.me.x(), b.me.y(), b.me.z()); if (p != keep && d < bd) { bd = d; next = p; } }
        // broken by now: counted; still standing after two tries: that one stays as well
        if (going != Long.MIN_VALUE && !b.mem.info(P.x(going), P.y(going), P.z(going)).is(Cells.WORKBENCH)) got++;
        going = next;
        if (tried.merge(next, 1, Integer::sum) > 2) { left.add(next); going = Long.MIN_VALUE; return R.RUN; }
        b.push(new Tasks.Collect(b, i -> i.endsWith("crafting_table"), 6, 5).at_(next), "the table");
        b.push(new Tasks.Mine(b, P.x(next), P.y(next), P.z(next)).within(40), "one table is enough");
        return R.RUN;
    }
}
