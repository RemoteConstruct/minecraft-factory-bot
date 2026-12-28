package factorybot.core;

import java.util.*;

/** Fishing from the shore: slow, but it needs no animals, no light in the dark and no walk, and it never fails where there is water. */
final class Fish extends Task {
    private static final String ROD = "minecraft:fishing_rod";
    private final int n, had;
    private int phase, tries, casts, misses;
    private int[] stand, aim;
    private long since, wait;
    private int last;
    Fish(Brain b, int n) { super(b, "fish"); this.n = n; had = count(b); note = "0/" + n + " fish"; }
    static int count(Brain b) { return b.bag.count("minecraft:cod") + b.bag.count("minecraft:salmon") + b.bag.count("minecraft:cooked_cod") + b.bag.count("minecraft:cooked_salmon"); }
    public boolean patient() { return phase == 3; }
    public void pause() { b.nav.stop(); }
    public void childDone(Task c, boolean good) { if (!good) tries++; }
    /** A rod, or string for one near by, and water to throw it into. */
    static boolean can(Brain b) {
        if (b.me.fishing() < 0 || !b.me.dimension().equals("minecraft:overworld") || b.tick < b.noFish) return false;
        Map<String, Integer> m = b.atHand();
        if (m.getOrDefault(ROD, 0) == 0 && (b.recipes == null || m.getOrDefault("minecraft:string", 0) < 2)) return false;
        return spot(b, null) != null;
    }
    private static boolean water(Brain b, int x, int y, int z) {
        Cells.Info i = b.mem.info(x, y, z);
        String l = i.prop("level");
        return i.height <= 0 && Names.path(i.id).equals("water") && (l.isEmpty() || l.equals("0")) && b.mem.known(x, y + 1, z) && b.mem.info(x, y + 1, z).is(Cells.AIR) && b.mem.info(x, y + 2, z).height <= 0;
    }
    /** Dry ground with five blocks of open water in front of it: x, y, z, and the way to look. */
    static int[] spot(Brain b, Set<Long> not) {
        int[] f = Nav.feet(b.me, b.mem);
        int[] best = null; double bd = 1e9;
        for (int c = 0; c < 2 && best == null; c++) {
            int mx = f[0], my = f[1], mz = f[2];
            if (c == 1) { if (b.home == null || !b.home.dim().equals(b.me.dimension()) || Math.hypot(P.x(b.home.pos()) - mx, P.z(b.home.pos()) - mz) > 200) break; mx = P.x(b.home.pos()); my = P.y(b.home.pos()); mz = P.z(b.home.pos()); }
            for (int dx = -36; dx <= 36; dx++) for (int dz = -36; dz <= 36; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > 36 || d + 1 > bd) continue;
                for (int y = my + 4; y >= my - 8; y--) {
                    int x = mx + dx, z = mz + dz;
                    if (!b.mem.known(x, y, z) || b.mem.info(x, y - 1, z).height < 0.9 || Double.isNaN(PathSearch.floorY(b.mem, x, y, z)) || PathSearch.wet(b.mem.info(x, y, z))) continue;
                    double s = d + Math.abs(y - my);
                    if (s >= bd || not != null && not.contains(P.pack(x, y, z)) || b.avoid.getOrDefault(P.pack(x, y, z), 0L) > b.tick || b.foreign(x, z)) break;
                    for (int k = 0; k < 4; k++) {
                        int ex = k == 0 ? 1 : k == 1 ? -1 : 0, ez = k == 2 ? 1 : k == 3 ? -1 : 0;
                        for (int down = 1; down <= 2; down++) {
                            boolean ok = true;
                            for (int r = 1; r <= 6 && ok; r++) {
                                if (r >= 2 && !water(b, x + ex * r, y - down, z + ez * r)) ok = false;
                                if (b.mem.info(x + ex * r, y, z + ez * r).height > 0 || b.mem.info(x + ex * r, y + 1, z + ez * r).height > 0) ok = false;
                            }
                            if (ok) { double w = s; for (int h = 3; h < 14; h++) if (b.mem.info(x + ex * 4, y + h, z + ez * 4).height > 0) { w = s + 14; break; } if (w >= bd) continue; bd = w; best = new int[] {x, y, z, ex, ez, y - down}; k = 4; break; }
                        }
                    }
                    break;
                }
            }
        }
        return best;
    }
    /** The rod belongs in the chest at home: there it still is after I have died with everything else. */
    private R home(String w) {
        if (b.home != null && b.home.dim().equals(b.me.dimension()) && P.dist(b.home.pos(), b.me.x(), b.me.y(), b.me.z()) < 70 && b.bag.count(ROD) > 0 && b.after == null && b.chests.hasSpaceNear(b.home.pos(), b.cfg.homeRadius, b.me.dimension())) b.after = new Tasks.Deposit(b, ROD, 1, null).within(90);
        return done(w);
    }
    private final Set<Long> bad = new HashSet<>();
    public R tick(Out out) {
        Avatar a = b.me;
        int got = count(b) - had;
        note = got + "/" + n + " fish";
        if (got >= n && a.fishing() == 0) return home("caught " + got + " fish");
        if (tries > 4) { b.noFish = b.tick + 24000; return got > 0 ? home("caught " + got + " fish") : fail("no luck with the fishing"); }
        switch (phase) {
            case 0 -> {
                if (b.bag.count(ROD) > 0) { phase = 1; return R.RUN; }
                if (++casts > 2) return fail("I have no fishing rod");
                { Task g = Work.obtain(b, ROD, 1).within(200); if (g instanceof Work.Get q) q.stayFor("minecraft:string"); b.push(g, "to go fishing"); }
                return R.RUN;
            }
            case 1 -> {
                stand = spot(b, bad);
                if (stand == null) { b.noFish = b.tick + 12000; return got > 0 ? home("caught " + got + " fish") : fail("no water to fish in"); }
                at(P.pack(stand[0], stand[1], stand[2]));
                phase = 2; casts = 0; misses = 0;
                b.nav.stop();
            }
            case 2 -> {
                Nav.State s = Tasks.walk(b, out, new Goal.At(stand[0], stand[1], stand[2]), Tasks.travel(b));
                if (s == Nav.State.FAILED) { b.nav.stop(); bad.add(P.pack(stand[0], stand[1], stand[2])); tries++; phase = 1; }
                if (s == Nav.State.ARRIVED) { b.nav.stop(); phase = 3; since = b.tick; wait = b.tick + 5; }
            }
            default -> {
                if (b.bag.count(ROD) == 0) { phase = 0; casts = 0; return R.RUN; }
                if (Math.hypot(stand[0] + 0.5 - a.x(), stand[2] + 0.5 - a.z()) > 1.6 || Math.abs(a.y() - stand[1]) > 1.2) { phase = 2; return R.RUN; }
                if (!b.bag.hold(i -> i.id.equals(ROD), i -> -i.damage)) { since = b.tick; return R.RUN; }
                out.lookAt(a, stand[0] + 0.5 + stand[3] * 4.5, stand[5] + 1.1, stand[2] + 0.5 + stand[4] * 4.5);
                double off = Math.abs(Head.wrap(out.yaw - a.yaw())) + Math.abs(out.pitch - a.pitch());
                int f = a.fishing();
                if (f != last) { since = b.tick; last = f; }
                if (b.tick < wait) return R.RUN;
                if (f == 0) {
                    if (off > 6) return R.RUN;
                    if (++misses > 5) { bad.add(P.pack(stand[0], stand[1], stand[2])); tries++; phase = 1; return R.RUN; }
                    out.useTap = true; wait = b.tick + 14;
                } else if (f == 3) { out.useTap = true; misses = 0; casts++; wait = b.tick + 22; }
                else if (f == 1 && b.tick - since > 60 || f == 2 && b.tick - since > 1000) { out.useTap = true; wait = b.tick + 14; misses++; }
                else if (f == 2) misses = 0;
            }
        }
        return R.RUN;
    }
}
