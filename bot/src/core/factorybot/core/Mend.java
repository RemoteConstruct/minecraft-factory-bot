package factorybot.core;

import java.util.*;

/** Two worn tools of a kind put together in the grid of the bag: what is left in both, and a little on top. */
final class Mend extends Task {
    private final String id;
    private long next, opened;
    private int step, waits;
    Mend(Brain b, String id) { super(b, "mend"); this.id = id; note = "two worn " + Names.path(id) + " into one"; }
    /** The tool worth doing it for: two of it where nothing much is lost by joining them. */
    static String pair(Brain b) {
        Map<String, List<ItemView>> m = new HashMap<>();
        for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (fits(i)) m.computeIfAbsent(i.id, k -> new ArrayList<>()).add(i); }
        for (var e : m.entrySet()) if (e.getValue().size() > 1) {
            List<ItemView> l = e.getValue(); l.sort(Comparator.comparingInt(ItemView::left));
            if (l.get(0).left() < l.get(0).maxDamage * 0.3 && l.get(0).left() + l.get(1).left() <= l.get(0).maxDamage) return e.getKey();
        }
        return null;
    }
    private static boolean fits(ItemView i) { return !i.empty() && i.maxDamage > 0 && i.damage > 0 && !i.enchanted && i.id.matches("minecraft:(wooden|stone|iron|golden|diamond)_(pickaxe|axe|shovel|sword|hoe)"); }
    public void pause() { if (b.me.menu() != null) b.me.closeMenu(); }
    public R tick(Out out) {
        MenuView v = b.me.menu();
        if (v == null) {
            if (step == 9) return done("joined two " + id);
            if (opened > 0 && b.tick - opened < 30) return R.RUN;
            if (opened > 0 && ++waits > 3) return fail("the inventory will not open");
            opened = b.tick; next = b.tick + 8; b.me.openInventory(); return R.RUN;
        }
        if (b.tick < next) return R.RUN;
        next = b.tick + 3 + b.rnd.nextInt(3);
        if (!v.kind.equals("inventory") || ++waits > 60) { b.me.closeMenu(); return fail("that did not work"); }
        if (step < 4) {
            // the two with the least left, one after the other: up, and down into the grid
            int cell = 1 + step / 2;
            if (step % 2 == 0) {
                int at = -1; for (int s = 0; s < 36; s++) if (v.mine[s] >= 0) { ItemView i = v.slots.get(v.mine[s]); if (i.id.equals(id) && fits(i) && (at < 0 || i.left() < v.slots.get(v.mine[at]).left())) at = s; }
                if (at < 0) { step = 8; return R.RUN; }
                b.me.click(v.mine[at], 0, Avatar.Click.PICKUP);
            } else b.me.click(cell, 0, Avatar.Click.PICKUP);
            step++; return R.RUN;
        }
        if (step == 4) { if (v.slots.get(0).empty()) return R.RUN; if (!v.slots.get(0).id.equals(id)) { step = 8; return R.RUN; } b.me.click(0, 0, Avatar.Click.QUICK); step = 8; return R.RUN; }
        for (int s = 1; s <= 4; s++) if (!v.slots.get(s).empty()) { b.me.click(s, 0, Avatar.Click.QUICK); return R.RUN; }
        step = 9; b.me.closeMenu(); return R.RUN;
    }
}
