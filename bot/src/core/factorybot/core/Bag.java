package factorybot.core;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/** Questions about the inventory, and getting the right thing in hand. */
public final class Bag {
    private final Brain b;
    /** Bag slot waiting to be moved to the hotbar through the inventory screen. */
    int fetch = -1;
    private int stage;
    private long wait, noFetchUntil;

    Bag(Brain b) { this.b = b; }

    public int count(Predicate<ItemView> p) {
        int n = 0;
        for (ItemView i : b.me.bag()) if (!i.empty() && p.test(i)) n += i.count;
        return n;
    }
    public int count(String id) { return count(i -> i.id.equals(id)); }
    public int free() {
        int n = 0;
        List<ItemView> l = b.me.bag();
        for (int s = 0; s < 36; s++) if (l.get(s).empty()) n++;
        return n;
    }
    /** Logs may be stood on while felling a tall tree. */
    boolean logsAsBlocks;
    private boolean brick(ItemView i) { return i.building || logsAsBlocks && Names.isLog(i.id); }
    /** The kind of plain block I have most of, or "". */
    String building() { String r = ""; int n = 0; for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && brick(i) && count(i.id) > n) { n = count(i.id); r = i.id; } } return r; }
    public int countBuilding() { return count(this::brick); }
    public ItemView held() { return b.me.bag().get(b.me.selected()); }

    /** Hold the best stack that matches. True once it is in hand. */
    public boolean hold(Predicate<ItemView> p, ToDoubleFunction<ItemView> score) {
        List<ItemView> l = b.me.bag();
        ItemView best = null;
        double bs = -1e18;
        for (int s = 0; s < 36; s++) {
            ItemView i = l.get(s);
            if (i.empty() || !p.test(i)) continue;
            double v = score.applyAsDouble(i) + (s < 9 ? 1e-3 : 0) + (s == b.me.selected() ? 1e-3 : 0);
            if (v > bs) { bs = v; best = i; }
        }
        return best != null && holdSlot(best.slot);
    }
    public boolean holdSlot(int slot) {
        if (slot < 0) return false;
        if (slot < 9) {
            if (b.me.selected() != slot) { b.me.select(slot); return false; }
            return true;
        }
        if (slot < 36 && b.tick > noFetchUntil) fetch = slot;
        return false;
    }
    public boolean holdBuilding() { return hold(this::brick, i -> junk(i.id)); }
    /** Falls when nothing is under it, but to climb with it does as well as stone. */
    static boolean loose(ItemView i) { return i.id.equals("minecraft:gravel") || i.id.equals("minecraft:sand") || i.id.equals("minecraft:red_sand"); }
    public boolean holdLoose() { return hold(i -> loose(i) && !i.empty(), i -> i.count); }
    private static double junk(String id) {
        return id.endsWith("cobblestone") || id.endsWith("dirt") || id.endsWith("cobbled_deepslate") || id.endsWith("netherrack") ? 2 : id.contains("planks") ? 0.5 : Names.isLog(id) ? 0.2 : 1;
    }

    public double bestDigTicks(int cell, List<ItemView> bag) {
        double t = b.me.digTicks(cell, -1);
        for (int s = 0; s < 36; s++) if (!bag.get(s).empty() && bag.get(s).maxDamage > 0 && !bag.get(s).kind.equals("hammer")) t = Math.min(t, b.me.digTicks(cell, s));
        return t;
    }
    /** Slot of the best tool, or -1 for a bare hand. Sticks with the hotbar unless the bag has something much better. */
    public int toolFor(int cell) {
        List<ItemView> l = b.me.bag();
        boolean must = b.mem.cells.info(cell).needsTool;
        int best = -1;
        double bt = b.me.digTicks(cell, -1) * (must && !b.me.harvests(cell, -1) ? 20 : 1);
        for (int s = 0; s < 36; s++) {
            ItemView i = l.get(s);
            if (i.empty() || i.maxDamage == 0 || i.spent() || i.kind.equals("hammer")) continue;
            double t = b.me.digTicks(cell, s) * (s < 9 ? 1 : 1.4) * (must && !b.me.harvests(cell, s) ? 20 : 1);
            // two of the same: finish the worn one first
            if (t < bt - 0.5 || best >= 0 && i.plain() && i.id.equals(l.get(best).id) && i.left() < l.get(best).left() && (s < 9 || best >= 9)) { bt = Math.min(t, bt); best = s; }
        }
        // three iron for 250 blocks of plain rock is a bad bargain while iron is what I am short of
        if (best >= 0 && l.get(best).id.equals("minecraft:iron_pickaxe") && b.thrifty()) for (int s = 0; s < 36; s++) {
            ItemView i = l.get(s);
            if (i.id.equals("minecraft:stone_pickaxe") && i.left() > 1 && (!must || b.me.harvests(cell, s))) return s;
        }
        return best;
    }
    public boolean canHarvest(int cell) {
        if (!b.mem.cells.info(cell).needsTool || b.me.harvests(cell, -1)) return true;
        List<ItemView> l = b.me.bag();
        for (int s = 0; s < 36; s++) if (!l.get(s).empty() && !l.get(s).spent() && !l.get(s).kind.equals("hammer") && b.me.harvests(cell, s)) return true;
        return false;
    }
    public ItemView weapon() {
        ItemView w = ItemView.EMPTY;
        for (int s = 0; s < 36; s++) {
            ItemView i = b.me.bag().get(s);
            if (!i.empty() && i.left() > 1 && !i.kind.equals("hammer") && i.attack * Math.min(i.attackSpeed, 2) > w.attack * Math.min(w.attackSpeed, 2) && i.attack > 1.5) w = i;
        }
        return w;
    }

    /** Moves the wanted stack to the hotbar like a person: open the bag, press a number key, close it. Returns true while busy. */
    boolean fetching() {
        if (fetch < 0) return false;
        MenuView m = b.me.menu();
        if (stage == 0) {
            if (b.threats.near() && b.threats.nearest() < 7) { fetch = -1; noFetchUntil = b.tick + 40; return false; }
            if (m != null && !m.kind.equals("inventory")) { b.me.closeMenu(); return true; }
            if (m == null) b.me.openInventory();
            stage = 1;
            wait = b.tick + 5 + b.rnd.nextInt(5);
            return true;
        }
        if (b.tick < wait) return true;
        if (stage == 1) {
            if (m == null) { stage = 0; fetch = -1; noFetchUntil = b.tick + 60; return false; }
            int hot = spareHotbar();
            if (m.mine[fetch] >= 0) b.me.swap(m.mine[fetch], hot);
            stage = 2;
            wait = b.tick + 4 + b.rnd.nextInt(4);
            return true;
        }
        b.me.closeMenu();
        stage = 0;
        fetch = -1;
        return true;
    }
    void reset() { fetch = -1; stage = 0; }
    private int spareHotbar() {
        List<ItemView> l = b.me.bag();
        int best = b.me.selected();
        double bs = 1e9;
        for (int s = 0; s < 9; s++) {
            ItemView i = l.get(s);
            double v = i.empty() ? 0 : i.kind.isEmpty() ? i.nutrition > 0 && !i.riskyFood ? 5 : i.building ? 4 : 1 : i.kind.equals("hoe") ? 2 : 8 + i.attack;
            if (v < bs) { bs = v; best = s; }
        }
        return best;
    }
}
