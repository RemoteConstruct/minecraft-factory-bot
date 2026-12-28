package factorybot.core;

import java.util.*;

/** Work at a stonecutter, a smithing table or one of the Chipped tables: exactly as many as wanted, no whole stacks by accident. */
public final class Bench extends Task {
    static final String CUTTER = "minecraft:stonecutter", SMITH = "minecraft:smithing_table", CHIP = "chipped";
    static final List<String> CHIPPED = List.of("chipped:mason_table", "chipped:carpenters_table", "chipped:glassblower", "chipped:botanist_workbench", "chipped:loom_table", "chipped:alchemy_bench", "chipped:tinkering_table");
    /** Every block that does this kind of work. Any Chipped table takes any Chipped recipe. */
    static List<String> blocks(String station) { return station.equals(CHIP) ? CHIPPED : List.of(station); }
    static boolean is(String station) { return station.equals(CUTTER) || station.equals(SMITH) || station.equals(CHIP); }

    private final String station, out;
    private final List<String> in;
    private final int runs, had;
    private int left, tries, placedAt;
    private long at = Long.MIN_VALUE;
    private String err = "";
    /** @param in items in the order of the recipe; for smithing: thing, material, template */
    public Bench(Brain b, String station, List<String> in, String out, int runs) { super(b, "bench"); this.station = station; this.in = List.copyOf(in); this.out = out; this.runs = runs; left = runs; had = b.bag.count(out); note = runs + "x " + out; }
    public void childDone(Task c, boolean good) { if (!good) { tries++; err = c.note; if (c instanceof Work.Visit) at = Long.MIN_VALUE; } }
    public R tick(Out o) {
        int made = b.bag.count(out) - had;
        if (left <= 0) return made > 0 || in.contains(out) ? done("made " + made + " " + out) : fail("the " + station + " gave no " + out);
        if (tries > 4) return fail(err);
        for (String i : in) if (b.bag.count(i) == 0) return made > 0 ? done("made " + made + " " + out) : fail("I have no " + i + " in my bag");
        if (at == Long.MIN_VALUE) {
            List<String> bs = blocks(station);
            double[] bd = {1e9};
            b.scanNear(i -> bs.contains(i.id), 48, (p, d) -> { if (d < bd[0] && b.avoid.getOrDefault(p, 0L) <= b.tick) { bd[0] = d; at = p; } });
            if (at != Long.MIN_VALUE) return R.RUN;
            if (++placedAt > 4) return fail("no place for a " + station);
            for (String i : bs) if (b.bag.count(i) > 0) {
                int[] s = Tasks.spot(b);
                if (s == null) { b.push(Tasks.stepAside(b), "room to work"); return R.RUN; }
                b.push(new Tasks.Place(b, i, s[0], s[1], s[2], true), "to work at");
                return R.RUN;
            }
            for (String i : bs) if (b.chests.total(i, b.me.dimension()) > 0) { b.push(new Tasks.Withdraw(b, i, 1, null), "to work at"); return R.RUN; }
            return fail("I have no " + station);
        }
        int n = Math.min(left, station.equals(SMITH) ? 1 : 64);
        for (String i : in) n = Math.min(n, b.bag.count(i));
        if (station.equals(CHIP)) {
            // a Chipped table turns over the whole stack, so there has to be one of just the right size
            int s = stack(in.get(0), n);
            if (s < 0) { b.push(new Portion(b, in.get(0), n), "the right number"); return R.RUN; }
        }
        int k = n;
        steps = 0; clicks = 0; before = b.bag.count(out);
        b.push(new Work.Visit(b, "at the " + station, at, 700, (m, q) -> work(m, k)), out);
        return R.RUN;
    }
    private int stack(String id, int n) { for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && i.id.equals(id) && i.count == n) return s; } return -1; }
    private int steps, clicks, before;
    private long next;
    private R work(MenuView m, int n) {
        if (b.tick < next) return R.RUN;
        next = b.tick + 4 + b.rnd.nextInt(3);
        if (++clicks > 120) { tries++; err = "the " + station + " does not take it"; return R.DONE; }
        if (steps == 9) { left -= n; return R.DONE; }
        if (station.equals(CHIP)) {
            if (!m.kind.equals("chipped")) { tries++; err = "that is no Chipped table"; b.avoid.put(at, b.tick + 6000); at = Long.MIN_VALUE; return R.DONE; }
            int s = stack(in.get(0), n);
            if (steps == 2) { if (b.bag.count(out) > before) { steps = 9; return R.RUN; } if (clicks % 20 == 0) steps = 0; return R.RUN; }
            if (s < 0) { tries++; err = "the stack is gone"; return R.DONE; }
            if (steps == 0) { b.me.click(m.mine[s], 0, Avatar.Click.PICKUP); steps = 1; return R.RUN; }
            if (b.me.chisel(out)) { steps = 2; clicks = 1; return R.RUN; }
            if (clicks > 12) { tries++; err = "the table does not offer " + out; return R.DONE; }
            return R.RUN;
        }
        // things go in one after the other, counted out by hand
        boolean cut = station.equals(CUTTER);
        String[] slot = cut ? new String[] {in.get(0)} : new String[] {in.get(2), in.get(0), in.get(1)};
        int take = slot.length;
        if (steps == 0) {
            for (int i = 0; i < slot.length; i++) if (m.slots.get(i).empty() || !m.slots.get(i).id.equals(slot[i]) || m.slots.get(i).count < n) { Tasks.fill(b, m, i, slot[i], n); return R.RUN; }
            if (!Tasks.putBack(b, m)) return R.RUN;
            steps = 1;
            return R.RUN;
        }
        if (steps == 1) { if (cut && !b.me.cut(out)) { if (clicks > 80) { tries++; err = "the stonecutter does not offer " + out; return R.DONE; } return R.RUN; } steps = 2; return R.RUN; }
        ItemView r = m.slots.get(take);
        if (!r.empty() && r.id.equals(out)) { b.me.click(take, 0, Avatar.Click.QUICK); steps = 3; return R.RUN; }
        if (steps == 3 && b.bag.count(out) > before) steps = 9;
        return R.RUN;
    }

    /** Make a stack of exactly this many, in the bag. */
    static final class Portion extends Task {
        private final String id;
        private final int n;
        private Tasks.Split split;
        private long next;
        private int opens;
        Portion(Brain b, String id, int n) { super(b, "count_out"); this.id = id; this.n = n; note = n + " " + id; }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); }
        public R tick(Out o) {
            if (b.tick < next) return R.RUN;
            next = b.tick + 3 + b.rnd.nextInt(2);
            MenuView m = b.me.menu();
            if (m != null && !m.kind.equals("inventory")) { b.me.closeMenu(); return R.RUN; }
            if (split == null) {
                int from = -1, to = -1;
                for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (i.empty()) { if (to < 0) to = s; } else if (i.id.equals(id)) { if (i.count == n) { if (m != null) { b.me.closeMenu(); return R.RUN; } return done("counted out " + n); } if (i.count > n) from = s; } }
                if (from < 0) return fail("no stack of " + id + " is big enough");
                if (to < 0) return fail("no empty slot in my bag");
                if (m == null) { if (++opens > 5) return fail("cannot count out " + id); b.me.openInventory(); return R.RUN; }
                split = new Tasks.Split(m.mine[from], m.mine[to], n);
            }
            if (m == null) { split = null; return R.RUN; }
            if (split.step(b)) split = null;
            return R.RUN;
        }
    }
}
