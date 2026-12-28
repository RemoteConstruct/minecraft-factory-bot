package factorybot.core;

import java.util.*;

/**
 * Villages, ruins and dungeons: loot chests and barrels that hold something of their own for every player (Lootr),
 * urns to break, and hay for bread. Never the plain chests of other people.
 */
final class Loot extends Task {
    private long at = Long.MIN_VALUE;
    private boolean opened;
    private int taken, found;
    private final Set<Long> skip = new HashSet<>();
    Loot(Brain b) { super(b, "loot"); note = "what lies about here"; }

    static boolean box(Cells.Info i) { return i.id.startsWith("lootr:") && i.is(Cells.CONTAINER); }
    static boolean urn(Cells.Info i) { return i.id.endsWith(":urn"); }
    static boolean hay(Cells.Info i) { return i.id.equals("minecraft:hay_block"); }
    private static int bread(Brain b) { Map<String, Integer> o = b.owned(false); return o.getOrDefault("minecraft:hay_block", 0) * 3 + o.getOrDefault("minecraft:wheat", 0) / 3 + o.getOrDefault("minecraft:bread", 0); }
    /** The nearest thing worth a stop, or MIN_VALUE. */
    static long near(Brain b, double r, Set<Long> skip) {
        Avatar a = b.me;
        long best = Long.MIN_VALUE;
        double bd = r;
        boolean food = bread(b) < 24, weak = a.armor() < 8;
        for (var e : b.mem.notable.long2IntEntrySet()) {
            Cells.Info i = b.mem.cells().info(e.getIntValue());
            boolean h = hay(i), x = box(i);
            if (!x && !urn(i) && !(h && food)) continue;
            long p = e.getLongKey();
            double d = P.dist(p, a.x(), a.y(), a.z());
            if (d >= bd || Math.abs(P.y(p) - a.y()) > 10 || skip.contains(p) || b.avoid.getOrDefault(p, 0L) > b.tick || b.foreign(p) || b.zoned(p) || h && b.nearHome(P.x(p), P.z(p), 20)) continue;
            if (x && b.chests.get(a.dimension(), p) != null) continue; // seen what is in it
            if (weak) { boolean cage = false; for (var q : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(q.getIntValue()).is(Cells.SPAWNER) && P.dist(q.getLongKey(), P.x(p), P.y(p), P.z(p)) < 14) cage = true; if (cage) continue; }
            bd = d; best = p;
        }
        return best;
    }
    private long noToss;
    public void childDone(Task c, boolean good) {
        if (at == Long.MIN_VALUE || c.name.equals("collect") || c.name.equals("throw_away")) return;
        if (!good) { skip.add(at); b.avoid.put(at, b.tick + 24000); at = Long.MIN_VALUE; return; }
        long p = at; at = Long.MIN_VALUE;
        skip.add(p); found++;
        if (c.name.equals("mine")) b.push(new Tasks.Collect(b, i -> true, 6, 8).at_(p), "what was in it");
    }
    public R tick(Out out) {
        note = found == 0 ? "having a look" : found + " places, " + taken + " stacks";
        if (b.bag.free() < 4 && b.tick > noToss && Tasks.Toss.rubble(b).size() >= 2) { noToss = b.tick + 1200; b.push(new Tasks.Toss(b), "room for better things"); return R.RUN; }
        if (b.bag.free() < 3 || found >= 24) return done(note);
        long p = near(b, found == 0 ? 48 : 30, skip);
        if (p == Long.MIN_VALUE) return done(note);
        at = p; at(p);
        Cells.Info i = b.mem.info(P.x(p), P.y(p), P.z(p));
        if (box(i)) b.push(new Work.Visit(b, "looking what is in here", p, 700, this::take).within(60), "loot");
        else b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)).within(40), hay(i) ? "hay for bread" : "an urn");
        return R.RUN;
    }
    private long next;
    private R take(MenuView m, Out out) {
        if (b.tick < next) return R.RUN;
        next = b.tick + 4 + b.rnd.nextInt(4);
        // the best first, in case the bag fills up
        int slot = -1; double best = 0;
        for (int s = 0; s < m.own; s++) { double v = worth(m.slots.get(s)); if (v > best) { best = v; slot = s; } }
        if (slot < 0 || b.bag.free() < 2) { b.chests.record(b.me.dimension(), at, b.mem.info(P.x(at), P.y(at), P.z(at)).id, m); return R.DONE; }
        if (last == slot && ++same > 3) { b.chests.record(b.me.dimension(), at, b.mem.info(P.x(at), P.y(at), P.z(at)).id, m); return R.DONE; }
        if (last != slot) same = 0;
        last = slot;
        b.me.click(slot, 0, Avatar.Click.QUICK); taken++;
        return R.RUN;
    }
    private int last = -1, same;
    private static double worth(ItemView i) {
        if (i.empty() || Radiation.hot(i.id)) return 0;
        if (Tasks.Toss.litter(i.id)) return 0;
        if (i.maxDamage > 0) return 50 + i.attack;
        if (i.nutrition > 0 && !i.riskyFood) return 30;
        if (i.id.matches(".*(_ingot|diamond|emerald|:raw_.*|_nugget|obsidian|bucket|string|gunpowder|redstone)")) return 60;
        return 10;
    }
}
