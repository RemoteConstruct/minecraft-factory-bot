package factorybot.core;

/** At the tank in my own backpack, by clicks on it with a bucket on the mouse: empty ones are filled there, or full ones emptied into it. */
public final class PackTank extends Tasks.AtBox {
    private final String what, give, get; private final int n; private final boolean put;
    private int moved, asks; private long next; private String err = "";
    /** @param put into the tank, else out of it */
    public PackTank(Brain b, String what, int n, boolean put) {
        super(b, "backpack_tank"); this.what = what; this.n = Math.max(1, n); this.put = put;
        String full = "minecraft:" + what + "_bucket", empty = "minecraft:bucket"; give = put ? full : empty; get = put ? empty : full;
        note = (put ? what + " into" : what + " out of") + " the tank in my backpack";
    }
    private MenuView.Tank tank(MenuView m) { for (MenuView.Tank t : m.tanks) if (put ? t.cap() - t.mb() >= 1000 && (t.fluid().isEmpty() || t.fluid().equals(what)) : t.mb() >= 1000 && t.fluid().equals(what)) return t; return null; }
    private int room(MenuView m) { for (int s = 35; s >= 0; s--) if (m.mine[s] >= 0 && m.slots.get(m.mine[s]).empty()) return m.mine[s]; return -1; }
    R inside(MenuView m, Out o) {
        if (b.tick < next) return R.RUN;
        next = b.tick + 3 + b.rnd.nextInt(3);
        MenuView.Tank t = tank(m);
        boolean over = moved >= n || !err.isEmpty() || t == null;
        int free = room(m);
        if (!m.carried.empty()) {
            if (m.carried.id.equals(give) && !over) {
                // only a single bucket is taken: the others go down one by one
                if (m.carried.count > 1 && free >= 0) { b.me.click(free, 1, Avatar.Click.PICKUP); return R.RUN; }
                if (m.carried.count == 1) { if (++asks > 4) err = "the tank in my backpack does not answer"; else { b.me.tank(t.index()); next = b.tick + 10; } return R.RUN; }
            }
            if (m.carried.id.equals(get)) { asks = 0; moved++; }
            int to = -1;
            if (m.carried.max > 1) for (int s = 0; s < 36 && to < 0; s++) if (m.mine[s] >= 0 && m.slots.get(m.mine[s]).id.equals(m.carried.id) && m.slots.get(m.mine[s]).count + m.carried.count <= m.carried.max) to = m.mine[s];
            if (to < 0) to = free;
            if (to < 0) { if (m.carried.id.equals(get)) moved--; err = "no room in my bag"; return R.DONE; } // closing gives it back to me
            b.me.click(to, 0, Avatar.Click.PICKUP); return R.RUN;
        }
        if (over) { b.chests.record(b.me.dimension(), Chests.PACK, Chests.WORN, m); return R.DONE; }
        int from = -1;
        for (int s = 0; s < 36; s++) if (m.mine[s] >= 0 && m.slots.get(m.mine[s]).id.equals(give) && (from < 0 || m.slots.get(m.mine[s]).count < m.slots.get(from).count)) from = m.mine[s];
        for (int i = 0; i < m.own && from < 0; i++) if (m.slots.get(i).id.equals(give)) from = i;
        if (from < 0) { err = "no " + Names.path(give).replace('_', ' '); return R.RUN; }
        if (free < 0 && (from < m.own || m.slots.get(from).count > 1)) { err = "no room in my bag"; return R.RUN; }
        b.me.click(from, 0, Avatar.Click.PICKUP);
        return R.RUN;
    }
    void unreachable(String why) { err = why; b.missed(box); }
    int moved() { return moved; }
    public R tick(Out o) {
        if (box == Long.MIN_VALUE) { begin(Chests.PACK); return R.RUN; }
        if (!run(o)) return R.RUN;
        return moved > 0 ? done(moved + (moved == 1 ? " bucket of " : " buckets of ") + note) : fail(err.isEmpty() ? put ? "the tank in my backpack takes no " + what : "no " + what + " in the tank of my backpack" : err);
    }
    /** So many more buckets of it into the tank: what I have of it, then from where it is found. */
    static final class Up extends Task {
        private final String what, full; private final int n; private int done, tries, had; private boolean looked; private String why = "";
        private Task now;
        Up(Brain b, String what, int n) { super(b, "tank"); this.what = what; this.n = n; full = "minecraft:" + what + "_bucket"; note = what + " for the tank in my backpack"; }
        public void childDone(Task c, boolean good) { if (c instanceof PackTank t) done += t.moved(); if (!good) { tries++; why = c.note; } now = null; }
        public R tick(Out out) {
            if (!b.me.hasPack()) return fail("I carry no backpack");
            if (!looked) { looked = true; b.push(new Tasks.LookInPack(b), "how full the tank is"); return R.RUN; }
            Chests.Rec r = b.chests.pack(); int room = r == null ? 0 : (r.room.getOrDefault(what, 0) + r.room.getOrDefault("", 0)) / 1000;
            if (done >= n || room < 1 || tries > 2) { String t = done + " of " + n + " buckets of " + what + " put into the tank" + (done < n ? room < 1 ? ", more does not go in" : ": " + why : ""); return done > 0 ? done(t) : fail(t); }
            int have = b.bag.count(full), want = Math.min(n - done, room);
            if (have > 0) { b.push(new PackTank(b, what, Math.min(have, want), true), "into the tank"); return R.RUN; }
            if (b.bag.count("minecraft:bucket") == 0 && had++ < 1) { b.push(new Work.Get(b, java.util.Map.of("minecraft:bucket", Math.min(want, Math.max(1, Math.min(8, b.owned(true).getOrDefault("minecraft:bucket", 0))))), true), "to carry it"); return R.RUN; }
            b.push(new Work.Fill(b, what).many(Math.min(want, Math.max(1, b.bag.count("minecraft:bucket")))).outside(), "for the tank");
            return R.RUN;
        }
    }
}
