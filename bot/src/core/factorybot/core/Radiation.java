package factorybot.core;

import java.util.*;

/**
 * Create Nuclear: some things harm whoever carries them. The doses of all stacks add up, from 10 on it hurts.
 * Every piece of the anti radiation suit takes off a quarter, so the whole suit makes it safe.
 */
final class Radiation {
    private Radiation() {}
    private static final Map<String, Double> DOSE = Map.of("yellowcake", 4.0, "raw_uranium", 3.0, "enriched_yellowcake", 2.0, "uranium_powder", 2.0, "uranium_rod", 100.0, "raw_uranium_block", 27.0, "uranium_bucket", 25.0);
    static final List<String> SUIT = List.of("createnuclear:default_anti_radiation_helmet", "createnuclear:default_anti_radiation_chestplate", "createnuclear:default_anti_radiation_leggings", "createnuclear:default_anti_radiation_boots");
    static final double LIMIT = 8;
    static double dose(String id) {
        if (id.equals("create:crushed_raw_uranium")) return 0.5;
        if (!id.startsWith("createnuclear:")) return 0;
        String p = Names.path(id);
        return DOSE.getOrDefault(p, p.endsWith("uranium_ore") ? 3.0 : p.contains("uranium") ? 4.0 : 0.0);
    }
    static boolean hot(String id) { return dose(id) > 0; }
    static int worn(Brain b) { int n = 0; List<ItemView> l = b.me.bag(); for (int s = 36; s < 40 && s < l.size(); s++) if (!l.get(s).empty() && l.get(s).id.contains("anti_radiation_")) n++; return n; }
    static double carried(Brain b) { double d = 0; for (ItemView i : b.me.bag()) if (!i.empty()) d += dose(i.id) * i.count; return d; }
    /** Enough on me to hurt, and no whole suit. */
    static boolean harmful(Brain b) { return carried(b) * (1 - worn(b) * 0.25) >= LIMIT; }

    /** Puts the suit on. In the inventory screen the head is slot 5 and the feet are slot 8. */
    static final class SuitUp extends Task {
        private long wait;
        private int clicks;
        SuitUp(Brain b) { super(b, "wear"); note = "the radiation suit"; }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); }
        public R tick(Out out) {
            if (b.tick < wait) return R.RUN;
            wait = b.tick + 5 + b.rnd.nextInt(5);
            MenuView m = b.me.menu();
            if (m != null && !m.kind.equals("inventory")) { b.me.closeMenu(); return R.RUN; }
            if (worn(b) == 4) { if (m != null) { b.me.closeMenu(); return R.RUN; } return done("the suit is on"); }
            if (++clicks > 20) { if (m != null) b.me.closeMenu(); return fail("the suit will not go on"); }
            if (m == null) { b.me.openInventory(); return R.RUN; }
            List<ItemView> bag = b.me.bag();
            for (int k = 0; k < 4; k++) {
                int have = -1;
                for (int s = 0; s < 36; s++) if (bag.get(s).id.equals(SUIT.get(k)) && !bag.get(s).empty()) have = s;
                if (have < 0 || bag.get(39 - k).id.contains("anti_radiation_")) continue;
                b.me.click(bag.get(39 - k).empty() ? m.mine[have] : 5 + k, 0, Avatar.Click.QUICK);
                return R.RUN;
            }
            b.me.closeMenu();
            return fail("a piece of the suit is missing");
        }
    }
}
