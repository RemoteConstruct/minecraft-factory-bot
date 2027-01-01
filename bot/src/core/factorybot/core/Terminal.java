package factorybot.core;

import java.util.*;

/**
 * Crafting where the things lie: a storage terminal with a crafting grid of its own (Tom's crafting terminal) lists the whole store and has
 * the nine squares below it. What the plan needs stays in the store until it is laid out, and what is over goes back there.
 */
public final class Terminal {
    private Terminal() {}
    /** As far as I go for it when something I need lies in there, and as a mere table. */
    private static final double FAR = 64, TABLE = 48;

    static boolean is(String id) { return id != null && id.endsWith(":crafting_terminal"); }
    private static boolean usable(Brain b, long p) {
        if (b.shut(p) || b.chestOff.getOrDefault(p, 0L) > b.tick || !Tasks.open(b, p)) return false;
        Chests.Rec r = b.chests.get(b.me.dimension(), p);
        return r == null || !b.chests.closed.test(r) && !b.chests.machine.test(r);
    }
    /** Have I ever looked into one here? Without that nothing changes in how I craft. */
    static boolean known(Brain b) { if (pack(b)) return true; for (Chests.Rec r : b.chests.all.values()) if (is(r.block) && r.dim.equals(b.me.dimension())) return true; return false; }
    /** My backpack has a crafting table in it, and that one works. */
    /** Off for now: on his server the squares did not do what they were told (crafting tables, comparator). */
    public static boolean PACKGRID = false;
    static boolean pack(Brain b) { if (!PACKGRID) return false; Chests.Rec p = b.me.hasPack() ? b.chests.pack() : null; return p != null && p.crafter && b.gridFails < 3; }
    /** What of this is not in my bag. */
    static Map<String, Integer> lack(Brain b, Map<String, Integer> need) {
        Map<String, Integer> l = new LinkedHashMap<>();
        for (var e : need.entrySet()) { int d = e.getValue() - b.bag.count(e.getKey()); if (d > 0) l.put(e.getKey(), d); }
        return l;
    }
    /**
     * The terminal at which these things are best put together, or MIN_VALUE for a table (or my own four squares). It is the terminal when
     * something that is missing lies in it and nowhere much closer, else when it is the nearest place to work at.
     */
    static long pick(Brain b, Map<String, Integer> need, boolean small) {
        long best = Long.MIN_VALUE; double bs = 1e9, table = -1;
        Map<String, Integer> lack = null;
        // the table I carry: when all of it lies in there or in my bag, or when there is no other within a few steps
        if (pack(b)) {
            Map<String, Integer> l = lack(b, need); Map<String, Integer> in = b.chests.pack().items;
            if (l.entrySet().stream().allMatch(e -> in.getOrDefault(e.getKey(), 0) >= e.getValue()) && (!l.isEmpty() || !small && Tasks.station(b, Cells.WORKBENCH, 5) == Long.MIN_VALUE)) return Chests.PACK;
        }
        for (var e : b.mem.notable.long2IntEntrySet()) {
            long p = e.getLongKey(); Cells.Info i = b.mem.cells.info(e.getIntValue());
            if (!i.is(Cells.CONTAINER) || !is(i.id) || !usable(b, p)) continue;
            if (lack == null) { lack = lack(b, need); long t = Tasks.station(b, Cells.WORKBENCH, TABLE); table = t == Long.MIN_VALUE ? 1e9 : P.dist(t, b.me.x(), b.me.y(), b.me.z()); }
            double d = P.dist(p, b.me.x(), b.me.y(), b.me.z());
            Chests.Rec r = b.chests.get(b.me.dimension(), p);
            boolean holds = false, else_ = true;
            for (var q : lack.entrySet()) if (r != null && r.items.getOrDefault(q.getKey(), 0) > 0) {
                holds = true;
                Chests.Rec w = b.chests.with(q.getKey(), b.me.dimension(), b.me.x(), b.me.y(), b.me.z(), Set.of(p));
                else_ &= w != null && w.items.getOrDefault(q.getKey(), 0) >= q.getValue() && (w.pos == Chests.PACK ? 0 : P.dist(w.pos, b.me.x(), b.me.y(), b.me.z())) + 16 < d;
            }
            holds &= !else_;
            if (holds ? d > FAR : small ? d > 5 : d > TABLE || d > table + 1) continue;
            double s = d - (holds ? 1000 : 0);
            if (s < bs) { bs = s; best = p; }
        }
        return best;
    }
    /** What has to be in the bag before I go to work: all of it, less what is drawn from the terminal while I stand there. */
    static Map<String, Integer> rest(Brain b, Map<String, Integer> need, boolean small) {
        long p = pick(b, need, small); Chests.Rec r = p == Long.MIN_VALUE ? null : p == Chests.PACK ? b.chests.pack() : b.chests.get(b.me.dimension(), p);
        if (r == null) return need;
        Map<String, Integer> l = new LinkedHashMap<>(need);
        lack(b, need).forEach((k, d) -> { int t = Math.min(d, r.items.getOrDefault(k, 0)); if (t > 0) l.merge(k, -t, Integer::sum); });
        l.values().removeIf(v -> v <= 0);
        return l;
    }

    /**
     * One visit to the nine squares. Every click goes by what the screen shows this very moment: the list above gets shorter and longer
     * under my hands, and all numbers below it move along. After a click nothing more happens until something has changed.
     */
    static final class Grid {
        private enum From { BAG, STORE, MADE }
        private final Brain b; private final Tasks.CraftStep c;
        private From held = From.BAG;
        private long next, until, seen; private boolean asked, hand, wasHand;
        private int misses, clicks, waits, lacks, pushes, clears, room, tried = -1, had, stuck;
        /** Why it ends without all of it made, or "". */
        String why = "";
        /** Nothing wrong with the recipe, this terminal is the trouble: a table then. */
        boolean broken;
        Grid(Brain b, Tasks.CraftStep c) { this.b = b; this.c = c; }

        private static ItemView cell(MenuView v, int i) { return v.slots.get(v.grid + 1 + i); }
        private String want(int i) { Recipes.Grid g = c.m.grid; int x = i % 3, y = i / 3; return x < g.w() && y < g.h() ? c.m.pick.get(y * g.w() + x) : ""; }
        private static long mix(long h, ItemView i) { return h * 31 + (i.empty() ? 0 : i.id.hashCode() * 67L + i.count); }
        /** My hand, my bag and the nine squares. Not the result, that follows by itself. */
        private static long look(MenuView v) {
            long h = mix(7, v.carried);
            for (int i = 0; i < 9; i++) h = mix(h, cell(v, i));
            for (int s = 0; s < 36; s++) if (v.mine[s] >= 0) h = mix(h, v.slots.get(v.mine[s]));
            return h;
        }
        /** @param hand it is my hand that has to fill or empty itself: only the store can do that, and it takes a moment */
        private void click(MenuView v, int slot, int button, Avatar.Click how, boolean hand) { asks(v, hand); b.me.click(slot, button, how); }
        private void asks(MenuView v, boolean hand) { asked = true; this.hand = hand; wasHand = !v.carried.empty(); seen = look(v); until = b.tick + 40; clicks++; }
        private ItemView bag(MenuView v, int s) { return v.mine[s] < 0 ? ItemView.EMPTY : v.slots.get(v.mine[s]); }
        /** An enchanted tool is never an ingredient. */
        private static boolean fits(ItemView i, String id) { return !i.empty() && i.id.equals(id) && !(i.maxDamage > 0 && i.enchanted); }
        private int inBag(MenuView v, String id) {
            int r = -1; for (int s = 0; s < 36; s++) { ItemView i = bag(v, s); if (fits(i, id) && (r < 0 || i.maxDamage > 0 ? r < 0 || i.left() < bag(v, r).left() : i.count > bag(v, r).count)) r = s; }
            return r;
        }
        private static int inStore(MenuView v, String id) { int r = -1; for (int i = 0; i < v.own; i++) { ItemView q = v.slots.get(i); if (fits(q, id) && (r < 0 || q.count > v.slots.get(r).count)) r = i; } return r; }
        private static int freeStore(MenuView v) { if (v.pack && !v.carried.empty()) for (int i = 0; i < v.own; i++) if (joins(v.slots.get(i), v.carried) && v.slots.get(i).count + v.carried.count <= v.carried.max * v.deep) return i; for (int i = 0; i < v.own; i++) if (v.slots.get(i).empty()) return i; return -1; }
        /** The same thing, stack on stack: never one thing on top of another, that would swap the two. */
        private static boolean joins(ItemView at, ItemView x) { return !at.empty() && at.max > 1 && at.id.equals(x.id) && at.name.equals(x.name) && at.enchanted == x.enchanted; }
        private int spot(MenuView v, ItemView x) {
            for (int s = 0; s < 36; s++) if (joins(bag(v, s), x) && bag(v, s).count < bag(v, s).max) return s;
            for (int s = 0; s < 36; s++) if (v.mine[s] >= 0 && bag(v, s).empty()) return s;
            return -1;
        }
        private int room(MenuView v, ItemView x) { int n = 0; for (int s = 0; s < 36; s++) { if (v.mine[s] < 0) continue; ItemView i = bag(v, s); n += i.empty() ? x.max : joins(i, x) ? Math.max(0, i.max - i.count) : 0; } return n; }
        private boolean product(ItemView i) { return !i.empty() && i.id.equals(c.m.item); }

        /** What is in my hand goes where it came from, else to the other place. It is never dropped. */
        private void stow(MenuView v) {
            for (int k = 0; k < 2; k++) {
                if (k == 0 == (held != From.STORE)) { int s = spot(v, v.carried); if (s >= 0) { click(v, v.mine[s], 0, Avatar.Click.PICKUP, false); return; } }
                else if (v.own > 0 && pushes < 3) { pushes++; int f = freeStore(v); if (v.pack && f < 0) continue; click(v, Math.max(0, f), 0, Avatar.Click.PICKUP, false); return; }
            }
            for (int i = 0; i < 9; i++) if (cell(v, i).empty()) { click(v, v.grid + 1 + i, 0, Avatar.Click.PICKUP, false); return; }
            next = b.tick + 20; if (pushes++ > 8) { broken = true; if (why.isEmpty()) why = "nowhere to put the " + v.carried.id; }
        }
        /** The squares are emptied into the store: whatever stays in there is gone from my bag when I leave. True when they are bare, or nothing can be done about it. */
        private boolean bare(MenuView v) {
            // what did not get less by my last click will not go into the store
            if (tried >= 0) { if (cell(v, tried).count >= had && !cell(v, tried).empty()) stuck |= 1 << tried; tried = -1; }
            boolean any = false; for (int i = 0; i < 9; i++) any |= !cell(v, i).empty();
            if (!any) return true;
            if (clears++ < 2 && freeStore(v) >= 0) { asks(v, false); if (b.me.clearGrid()) return false; }
            if (clears < 60) for (int i = 0; i < 9; i++) if (!cell(v, i).empty() && (stuck & 1 << i) == 0) { tried = i; had = cell(v, i).count; click(v, v.grid + 1 + i, 0, Avatar.Click.QUICK, false); return false; }
            if (clears < 60) for (int i = 0; i < 9; i++) if (!cell(v, i).empty() && room(v, cell(v, i)) >= cell(v, i).count) { held = From.BAG; click(v, v.grid + 1 + i, 0, Avatar.Click.PICKUP, false); return false; }
            b.log("something stays in the grid of the terminal, there is no room for it anywhere");
            return true;
        }
        /** Called off in the middle of it: in the same moment my hand is emptied and the squares are cleared. */
        void leave(MenuView v) {
            if (v == null || v.grid < 0) return;
            int f = freeStore(v); if (f < 0) return;
            if (!v.carried.empty() && !(asked && hand) && spot(v, v.carried) < 0) b.me.click(f, 0, Avatar.Click.PICKUP);
            for (int i = 0; i < 9; i++) if (!cell(v, i).empty()) { b.me.clearGrid(); return; }
        }
        /** Stacks of plain stuff that go into the store to make room. Nothing that is worn, wielded, eaten or one of a kind. */
        private int spare(MenuView v) {
            Set<Integer> stay = Tasks.Deposit.holdOn(b);
            int best = -1; double most = 0;
            for (int s = 0; s < 36; s++) {
                ItemView i = bag(v, s);
                if (i.empty() || i.max < 64 || i.maxDamage > 0 || i.enchanted || !i.kind.isEmpty() || i.nutrition > 0 || stay.contains(s) || product(i) || c.uses(i.id)) continue;
                // what I have most of, and what nobody is waiting for
                double w = i.count + (b.wanted(i.id) ? 0 : 100);
                if (w > most) { most = w; best = s; }
            }
            return best;
        }

        /** One click at most. DONE when nothing of mine is left lying there: all made, or `why` says what went wrong. */
        Task.R step(MenuView v) {
            if (b.tick < next) return Task.R.RUN;
            next = b.tick + 2 + b.rnd.nextInt(2);
            if (v.grid < 0 || v.grid + 10 > v.slots.size()) { broken = true; why = "that terminal has no grid"; return Task.R.DONE; }
            if (asked) {
                boolean moved = hand ? v.carried.empty() == wasHand : look(v) != seen;
                if (!moved && b.tick < until) { next = b.tick + 1; return Task.R.RUN; }
                asked = false;
                if (moved) misses = 0; else if (++misses > 6) { broken = true; why = "the terminal does not answer"; }
            }
            if (v.carried.empty() && !asked) pushes = 0;
            if (clicks > 4000 && why.isEmpty()) why = "crafting got stuck";
            int got = c.made() + (product(v.carried) && held == From.MADE ? v.carried.count : 0);
            if (got >= c.want || !why.isEmpty()) {
                if (!v.carried.empty() && !(broken && pushes > 8)) { stow(v); return Task.R.RUN; }
                if (!bare(v)) return Task.R.RUN;
                if (why.isEmpty() && c.advance()) { waits = lacks = clears = room = stuck = 0; b.log("and now " + c.m.item + ", right here"); return Task.R.RUN; }
                return Task.R.DONE;
            }
            clears = stuck = 0; tried = -1;
            int runs = (int) Math.ceil((c.want - got) / c.m.makes);
            // what does not belong there
            for (int i = 0; i < 9; i++) if (!cell(v, i).empty() && !cell(v, i).id.equals(want(i))) {
                if (misses > 2) { if (v.carried.empty() && spot(v, cell(v, i)) >= 0) { held = From.BAG; click(v, v.grid + 1 + i, 0, Avatar.Click.PICKUP, false); } else if (!v.carried.empty()) stow(v); else why = "the grid of the terminal is full of other things"; }
                else click(v, v.grid + 1 + i, 0, Avatar.Click.QUICK, false);
                return Task.R.RUN;
            }
            boolean all = true; for (int i = 0; i < 9; i++) all &= want(i).isEmpty() || !cell(v, i).empty();
            if (!v.carried.empty() && held != From.MADE) return lay(v, runs);
            if (!all) { if (!v.carried.empty()) { stow(v); return Task.R.RUN; } return fetch(v, runs); }
            lacks = 0;
            return take(v, runs, got);
        }
        /** One each when it comes out of the store: the terminal fills up the squares by itself for as long as there is more. Out of the bag as many as are needed. */
        private int goal(String id, int runs, int max) { return Math.max(1, Math.min(Math.min(runs, 64), max)); }
        private Task.R lay(MenuView v, int runs) {
            ItemView x = v.carried; List<Integer> at = new ArrayList<>(); boolean none = true; int low = -1;
            int goal = held == From.STORE ? 1 : goal(x.id, runs, x.max);
            for (int i = 0; i < 9; i++) if (want(i).equals(x.id) && cell(v, i).count < goal) { at.add(i); none &= cell(v, i).empty(); if (low < 0 || cell(v, i).count < cell(v, low).count) low = i; }
            if (at.isEmpty()) { stow(v); return Task.R.RUN; }
            int k = at.size();
            if (k > 1 && none && x.count >= k && x.count / k <= goal && misses == 0) {
                List<Integer> to = new ArrayList<>(); for (int i : at) to.add(v.grid + 1 + i);
                asks(v, false); if (b.me.spread(to)) return Task.R.RUN;
            }
            click(v, v.grid + 1 + low, k == 1 && x.count <= goal - cell(v, low).count ? 0 : 1, Avatar.Click.PICKUP, false);
            return Task.R.RUN;
        }
        private Task.R fetch(MenuView v, int runs) {
            for (int i = 0; i < 9; i++) {
                String id = want(i); if (id.isEmpty() || !cell(v, i).empty()) continue;
                int s = inBag(v, id);
                if (s >= 0) { held = From.BAG; click(v, v.mine[s], 0, Avatar.Click.PICKUP, false); return Task.R.RUN; }
                int r = inStore(v, id);
                if (r >= 0) { held = From.STORE; click(v, r, 0, Avatar.Click.PICKUP, true); return Task.R.RUN; }
                if (lacks++ < 5) { next = b.tick + 6; return Task.R.RUN; }
                why = "ran out of " + id; b.log("terminal: short of " + id + ", made " + c.made() + " of " + c.want);
                return Task.R.RUN;
            }
            return Task.R.RUN;
        }
        private Task.R take(MenuView v, int runs, int got) {
            ItemView r = v.slots.get(v.grid);
            if (r.empty()) { next = b.tick + 4; if (++waits > 15) why = "the game does not accept recipe " + c.m.recipe; return Task.R.RUN; }
            if (!product(r)) { if (b.recipes.pack != null) b.recipes.pack.unfit(c.m.recipe, c.m.item, c.m.pick); why = "that made " + r.id + " instead of " + c.m.item; return Task.R.RUN; }
            waits = 0;
            ItemView x = v.carried; int per = Math.max(1, r.count), lot = Math.max(per, r.max / per * per), free = room(v, r);
            if (!x.empty() && (x.count + per > x.max || free < x.count + per)) { stow(v); return Task.R.RUN; }
            if (free < per) {
                int s = !v.pack && room++ < 6 ? spare(v) : -1;
                if (s < 0 || freeStore(v) < 0) { why = "bag is full"; return Task.R.RUN; }
                b.log("no room in the bag for it: the " + v.slots.get(v.mine[s]).id + " goes into the store");
                click(v, v.mine[s], 0, Avatar.Click.QUICK, false); return Task.R.RUN;
            }
            boolean empty = false; for (int s = 0; s < 36; s++) empty |= v.mine[s] >= 0 && bag(v, s).empty();
            // a whole stack at once when that many are wanted. It goes on for as long as there is material, so never for less, and never without a place for all of it
            if (x.empty() && lot > per && !Work.meal(c.m.item) && c.want - got >= lot && empty) { c.crafted += lot; click(v, v.grid, 0, Avatar.Click.QUICK, false); return Task.R.RUN; }
            // less than a stack, and the store has no more to fill the squares up with: what lies in them is all it can make, and that is wanted
            int least = 64; boolean more = false; for (int i = 0; i < 9; i++) if (!want(i).isEmpty()) { least = Math.min(least, cell(v, i).count); more |= inStore(v, want(i)) >= 0 || v.pack && inBag(v, want(i)) >= 0; }
            if (x.empty() && !more && least > 1 && least * per <= Math.min(lot, c.want - got) && !Work.meal(c.m.item) && empty) { c.crafted += least * per; click(v, v.grid, 0, Avatar.Click.QUICK, false); return Task.R.RUN; }
            held = From.MADE; c.crafted += per; click(v, v.grid, 0, Avatar.Click.PICKUP, false);
            return Task.R.RUN;
        }
    }
}
