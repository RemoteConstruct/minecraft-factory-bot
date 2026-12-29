package factorybot.core;

/** Stuck on top of a tree or of my own pillar: the block under my feet goes, one after the other, until I stand on the ground. */
final class ClimbDown extends Task {
    private int gone, top = -999;
    ClimbDown(Brain b) { super(b, "climb_down"); note = "down through what I stand on"; }
    private static boolean loose(Brain b, int x, int y, int z) {
        Cells.Info i = b.mem.info(x, y, z);
        return i.height > 0 && i.breakable() && (i.is(Cells.LEAVES | Cells.LOG) || java.util.Set.of("cobblestone", "dirt", "cobbled_deepslate", "netherrack", "andesite", "diorite", "granite", "tuff").contains(Names.path(i.id))) && !b.kept(x, y, z);
    }
    /** Air on most sides, four blocks deep and more, and something under me that may go. */
    static boolean high(Brain b) {
        int[] f = Nav.feet(b.me, b.mem); int deep = 0;
        for (int[] d : Avatar.FACE) if (d[1] == 0) { int h = 0; while (h < 5 && b.mem.info(f[0] + d[0], f[1] - h, f[2] + d[2]).height <= 0) h++; if (h >= 4) deep++; }
        return deep >= 2 && loose(b, f[0], f[1] - 1, f[2]);
    }
    public void pause() { }
    public R tick(Out out) {
        Avatar a = b.me;
        if (a.menu() != null) { a.closeMenu(); return R.RUN; }
        if (!a.onGround()) return R.RUN;
        int[] f = Nav.feet(a, b.mem); int x = f[0], y = f[1], z = f[2];
        if (top == -999) top = y; gone = top - y;
        if (!loose(b, x, y - 1, z) || gone > 2 && !high(b)) return done("down from there, " + gone + " blocks");
        // what is under that one: no fall of more than three, nothing that burns
        int drop = 1; while (drop < 6 && b.mem.info(x, y - 1 - drop, z).height <= 0 && !b.mem.info(x, y - 1 - drop, z).is(Cells.LAVA | Cells.WATER)) drop++;
        Cells.Info land = b.mem.info(x, y - 1 - drop, z);
        if (drop > (a.health() > 12 ? 4 : 3) || land.is(Cells.LAVA | Cells.HURT)) {
            // over to a neighbour that goes on further down, the trunk most likely
            for (int[] d : Avatar.FACE) if (d[1] == 0 && loose(b, x + d[0], y - 1, z + d[2]) && loose(b, x + d[0], y - 2, z + d[2]) && b.mem.info(x + d[0], y, z + d[2]).height <= 0) { out.move(a, d[0], d[2]); out.sneak = true; return R.RUN; }
            return fail("nothing under me to climb down on");
        }
        double cx = x + 0.5 - a.x(), cz = z + 0.5 - a.z();
        if (Math.hypot(cx, cz) > 0.2) { out.move(a, cx, cz); out.sneak = true; }
        b.hands.mine(out, x, y - 1, z);
        return R.RUN;
    }
}
