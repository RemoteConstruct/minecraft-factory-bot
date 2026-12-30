package factorybot.core;

import java.util.*;

/** Claim a rectangle of chunks: look first, stay inside the limit, never touch land of others, check afterwards. */
public final class Claim extends Task {
    public boolean patient() { return true; }
    private final int cx, cz, w, h;
    private int phase, tries, walks;
    private long wait;
    public Claim(Brain b, int cx, int cz, int w, int h) { super(b, "claim"); this.cx = cx; this.cz = cz; this.w = w; this.h = h; note = w + " by " + h + " chunks"; }
    /** The chunks that come first when there are not enough: x0, z0, x1, z1. */
    private int[] core;
    /** The castle: 6 by 4 chunks, the vault, the throne and the power first. */
    static Claim castle(Brain b) { int x = b.plan.castle[0] >> 4, z = b.plan.castle[2] >> 4; Claim c = new Claim(b, x, z, 6, 4); c.core = new int[] {x + 2, z + 1, x + 5, z + 3}; return c; }
    /** Land for the castle is due: the place is set, I am near it, and I have not just found out that there is no more to be had. */
    static boolean due(Brain b) {
        if (b.claims == null || b.cfg.castleSpot == null || b.plan.castle == null || !b.me.dimension().equals("minecraft:overworld") || b.partClaim > 0 && b.tick - b.partClaim < 24000) return false;
        return Math.hypot(b.plan.castle[0] + 48 - b.me.x(), b.plan.castle[2] + 32 - b.me.z()) < 130;
    }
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
        if (free.isEmpty()) { if (core != null) b.plan.parts.add("castle/claimed"); return done("all " + w * h + " chunks are ours"); }
        if (phase == 2 && ++tries > 3) return fail(free.size() + " chunks could not be claimed");
        int room = lim[1] - lim[0];
        if (core != null && room < free.size()) {
            // not enough for all of it: what matters most first. Land is given back by the player only, never by me
            if (room <= 0 || phase == 2) { b.partClaim = b.tick; b.event("note", "the castle needs " + free.size() + " more chunks: give back the old base on the claim map when it is empty"); return fail("the castle still needs " + free.size() + " chunks and I may claim " + Math.max(0, room) + " more. Give back the old base on the claim map when it is empty (right mouse button), then I take the rest"); }
            free.sort(Comparator.comparingDouble(c -> Math.max(0, Math.max(core[0] - c[0], c[0] - core[2])) + Math.max(0, Math.max(core[1] - c[1], c[1] - core[3])) + 0.01 * Math.hypot(c[0] - (core[0] + core[2]) / 2.0, c[1] - (core[1] + core[3]) / 2.0)));
            b.claims.claim(new ArrayList<>(free.subList(0, room))); phase = 2; wait = b.tick + 60; return R.RUN;
        }
        if (lim[0] + free.size() > lim[1]) return fail("needs " + free.size() + " more chunks, but only " + (lim[1] - lim[0]) + " are left of " + lim[1]);
        b.claims.claim(free);
        phase = 2;
        wait = b.tick + 60;
        return R.RUN;
    }
}
