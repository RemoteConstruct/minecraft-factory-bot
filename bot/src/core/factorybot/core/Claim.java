package factorybot.core;

import java.util.*;

/** Claim a rectangle of chunks: look first, stay inside the limit, never touch land of others, check afterwards. */
public final class Claim extends Task {
    public boolean patient() { return true; }
    private final int cx, cz, w, h;
    private int phase, tries, walks;
    private long wait;
    public Claim(Brain b, int cx, int cz, int w, int h) { super(b, "claim"); this.cx = cx; this.cz = cz; this.w = w; this.h = h; note = w + " by " + h + " chunks"; }
    private List<int[]> with(Claims.Owner o) { List<int[]> l = new ArrayList<>(); for (int x = cx; x < cx + w; x++) for (int z = cz; z < cz + h; z++) if (b.claims.owner(x, z) == o) l.add(new int[] {x, z}); return l; }
    public R tick(Out out) {
        if (b.claims == null) return fail("the claim mod is not here");
        b.rest(out);
        if (b.tick < wait) return R.RUN;
        if (phase == 0) {
            // the claim map only shows what is near, so go and stand in the middle
            int px = P.floor(b.me.x()) >> 4, pz = P.floor(b.me.z()) >> 4, v = b.claims.view();
            if (Math.max(Math.abs(cx - px), Math.abs(cx + w - 1 - px)) > v || Math.max(Math.abs(cz - pz), Math.abs(cz + h - 1 - pz)) > v) {
                if (++walks > 3) return fail("I cannot get to the middle of that land");
                b.push(new Tasks.Goto(b, (cx * 16 + (cx + w) * 16) / 2, null, (cz * 16 + (cz + h) * 16) / 2, 12), "to the middle of the land");
                return R.RUN;
            }
            b.claims.look(); phase = 1; wait = b.tick + 40; return R.RUN;
        }
        int unknown = with(Claims.Owner.UNKNOWN).size(), others = with(Claims.Owner.OTHER).size();
        List<int[]> free = with(Claims.Owner.FREE);
        int[] lim = b.claims.limit();
        if (unknown > 0 || lim == null) { if (++tries > 4) return fail("the claim map does not answer"); phase = 0; wait = b.tick + 60; return R.RUN; }
        if (others > 0) return fail(others + " of these chunks belong to someone else");
        if (free.isEmpty()) return done("all " + w * h + " chunks are ours");
        if (phase == 2 && ++tries > 3) return fail(free.size() + " chunks could not be claimed");
        if (lim[0] + free.size() > lim[1]) return fail("needs " + free.size() + " more chunks, but only " + (lim[1] - lim[0]) + " are left of " + lim[1]);
        b.claims.claim(free);
        phase = 2;
        wait = b.tick + 60;
        return R.RUN;
    }
}
