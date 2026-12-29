package factorybot.core;

import java.util.List;

/**
 * Gravel and sand come down from above as fast as they are dug. The old trick: out with the lowest one, and before the next
 * has come down a torch in its place. Whatever falls on a torch breaks by itself, the whole column in a second or two, and no shovel wears out over it.
 */
final class Sand extends Task {
    private final int x, y, z;
    private int phase, tries, dug, off;
    private long since, broke, put;
    private int[] stand;
    Sand(Brain b, int x, int y, int z) { super(b, "torch_trick"); this.x = x; this.y = y; this.z = z; note = "a torch under what comes down"; at(P.pack(x, y, z)); }

    static boolean loose(Brain b, int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.GRAVITY) && b.mem.info(x, y, z).is(Cells.FULL); }
    /** Loose blocks one on the other from here up, as far as I have seen them. */
    static int column(Brain b, int x, int y, int z) { int n = 0; while (n < 24 && loose(b, x, y + n, z)) n++; return n; }
    /** @param again it has come down into this cell before: more of it is up there than I can see */
    static boolean worth(Brain b, int x, int y, int z, boolean again) {
        if (b.bag.count(i -> i.kind.equals("torch")) < 2 || !b.me.onGround() || b.me.inWater() || b.threats.near() || b.me.menu() != null) return false;
        int above = column(b, x, y + 1, z);
        if (!(again && loose(b, x, y, z)) && above < 2) return false;
        return spot(b, x, y, z) != null;
    }
    /** Where to stand for it: right beside it, with the floor of its cell in view from there. */
    private static int[] spot(Brain b, int x, int y, int z) {
        Cells.Info floor = b.mem.info(x, y - 1, z);
        if (b.mem.known(x, y - 1, z) && (!floor.is(Cells.FULL) || floor.is(Cells.GRAVITY)) || b.foreign(x, z) || b.shut(P.pack(x, y, z))) return null;
        for (int[] d : Avatar.FACE) for (int h = 0; h < 3; h++) if (b.mem.info(x + d[0], y + h + (d[1] == 0 ? 0 : 1), z + d[2]).is(Cells.WATER | Cells.LAVA)) return null;
        int[] best = null; double bd = 3.2;
        for (int[] d : Avatar.FACE) if (d[1] == 0) for (int h = 0; h <= 1; h++) {
            int sx = x + d[0], sy = y - h, sz = z + d[2];
            if (b.me.footY() != sy || b.mem.info(sx, sy, sz).height > 0.1 || b.mem.info(sx, sy + 1, sz).height > 0.1 || b.mem.info(sx, sy - 1, sz).height < 0.9) continue;
            if (loose(b, sx, sy + 2, sz)) continue; // not with the next one over my own head
            double far = Math.hypot(sx + 0.5 - b.me.x(), sz + 0.5 - b.me.z());
            if (far < bd) { bd = far; best = new int[] {sx, sy, sz}; }
        }
        return best;
    }
    /** It does not work on this column: the shovel then, and no second try for a good while. */
    private R not(String why) { b.hands.sandNot(x, z); return done(why); }
    private boolean torch() { return b.bag.hold(i -> i.kind.equals("torch"), i -> i.count); }
    private void look(Out out) { out.lookAt(b.me, x + 0.5, y + 0.02, z + 0.5); out.precise = true; out.planned = true; }
    public void pause() { b.nav.stop(); }
    public R tick(Out out) {
        Avatar a = b.me;
        Cells.Info c = b.mem.info(x, y, z);
        if (since == 0) since = b.tick;
        if (b.tick - since > 500) return not("that took too long");
        if (phase == 0) {
            stand = spot(b, x, y, z);
            if (stand == null) return not("no place for it");
            if (Math.hypot(stand[0] + 0.5 - a.x(), stand[2] + 0.5 - a.z()) > 0.25) {
                Nav.State s = Tasks.walk(b, out, new Goal.At(stand[0], stand[1], stand[2]), Tasks.travel(b).dig(false).place(false));
                if (s == Nav.State.FAILED) return not("no way to stand beside it");
                if (s == Nav.State.MOVING) return R.RUN;
            }
            b.nav.stop();
            // the torch within reach of the hand first, later there is no time to look for it
            boolean ready = false; for (int k = 0; k < 9; k++) ready |= a.bag().get(k).kind.equals("torch");
            if (!ready) { torch(); return R.RUN; }
            phase = 1; dug = 0;
            return R.RUN;
        }
        if (phase == 1) {
            if (b.mem.known(x, y, z) && c.height <= 0 && !c.is(Cells.LIGHT)) { phase = 2; broke = b.tick; torch(); look(out); return R.RUN; }
            if (++dug > 200) return not("it does not break");
            look(out);
            int tool = c.is(Cells.LIGHT) ? -1 : b.bag.toolFor(b.mem.cell(x, y, z));
            if (tool >= 0 && !b.bag.holdSlot(tool)) return R.RUN;
            Avatar.Cross q = a.cross();
            if (q != null && q.block() && q.x() == x && q.y() == y && q.z() == z) { out.attackHold = true; off = 0; }
            else if (++off > 30) return not("I do not get at it");
            return R.RUN;
        }
        if (phase == 2) {
            look(out);
            if (c.is(Cells.LIGHT)) { phase = 3; put = b.tick; return R.RUN; }
            if (loose(b, x, y, z) || b.tick - broke > 14) { // too late, or nothing more came
                if (!loose(b, x, y, z) && !loose(b, x, y + 1, z)) return done("all of it is down");
                if (++tries > 3) return not("too slow for it"); phase = 1; dug = 0; return R.RUN;
            }
            boolean held = torch();
            Avatar.Cross q = a.cross();
            // not before the next one has let go: on a torch that stands there already it would just stay lying
            if (held && b.tick - broke >= 2 && q != null && q.block() && q.x() == x && q.y() == y - 1 && q.z() == z) out.useTap = true;
            return R.RUN;
        }
        // it rains gravel, and all of it ends on the torch
        look(out);
        if (!c.is(Cells.LIGHT)) { if (!loose(b, x, y, z)) return done("cleared with a torch"); if (++tries > 3) return not("it goes on"); phase = 1; dug = 0; return R.RUN; }
        if (b.tick - put < 14) return R.RUN;
        // one that had not let go yet lies on the torch now: the torch out, and the same once more
        if (loose(b, x, y + 1, z) && b.mem.ageSeconds(x, y + 1, z, a.gameTime()) <= 1) { if (++tries > 3) return not("it stays up there"); phase = 1; dug = 0; return R.RUN; }
        // on the floor I walk on it may stay, it gives light. One step up it would fall with the stone under it, so the rest has to be down first
        if (y == stand[1] || b.tick - put > 60) return done("cleared with a torch");
        return R.RUN;
    }
}
