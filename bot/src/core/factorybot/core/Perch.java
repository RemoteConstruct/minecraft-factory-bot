package factorybot.core;

import java.util.*;

/** The night with empty hands on ground no hole can be dug in, such as a beach: a pillar of sand or dirt four high, and wait on top. */
final class Perch extends Task {
    private int phase, x, y, z, tries, moves;
    private long since;
    private final Set<Long> dug = new HashSet<>();
    Perch(Brain b) { super(b, "perch"); note = "getting up out of reach"; }
    public boolean patient() { return phase >= 2; }
    public void pause() { b.nav.stop(); }
    /** Up there already: whatever walks about below is no reason to come down. */
    boolean up() { return (phase == 1 || phase == 2) && b.me.y() > y + 2.4; }
    private static boolean loose(String id) { return Set.of("minecraft:dirt", "minecraft:grass_block", "minecraft:sand", "minecraft:red_sand", "minecraft:gravel", "minecraft:coarse_dirt", "minecraft:podzol", "minecraft:clay").contains(id); }
    private boolean fits(ItemView i) { return i.building || !i.empty() && loose(i.id); }
    private int have() { return b.bag.count(i -> fits(i)); }
    /** Water within so many blocks of a place, as far as I know. */
    static boolean shore(Brain b, int x, int y, int z, int r) {
        for (int dx = -r; dx <= r; dx += 2) for (int dz = -r; dz <= r; dz += 2) for (int dy = 1; dy >= -3; dy--) if (dx * dx + dz * dz <= r * r && PathSearch.wet(b.mem.info(x + dx, y + dy, z + dz))) return true;
        return false;
    }
    /** Nothing so close to my bed that it would keep me awake. The game asks for eight blocks round it. */
    static boolean quiet(Brain b) {
        if (b.bedAt == Long.MIN_VALUE) return b.threats.nearest() > 14;
        double me = P.dist(b.bedAt, b.me.x(), b.me.y(), b.me.z());
        for (Sighting s : b.threats.hostile) if (b.tick - s.seenTick < 200 && (Math.hypot(s.x - P.x(b.bedAt) - 0.5, s.z - P.z(b.bedAt) - 0.5) < 9.5 && Math.abs(s.y - P.y(b.bedAt)) < 6 || s.dist(b.me.x(), b.me.y(), b.me.z()) < Math.min(7, me))) return false;
        return true;
    }
    private long bedAsk;
    public R tick(Out out) {
        Avatar a = b.me;
        // from up here I see when they have gone: down and to bed, that ends the night at once
        if (phase >= 1 && b.tick - bedAsk > 60) { bedAsk = b.tick; if (a.dayTime() > 12560 && a.dayTime() < 22500 && b.bedNear() && quiet(b) && !b.hasTask("sleep")) { b.push(new Tasks.Sleep(b).within(100), "they are gone: to bed"); return R.RUN; } }
        long t = a.dayTime();
        boolean day = t < 12500 || t > 23200;
        int fx = P.floor(a.x()), fy = P.floor(a.y() + 0.2), fz = P.floor(a.z());
        switch (phase) {
            case 0 -> {
                if (day) return done("it is day");
                if (a.inWater() || moves < 2 && shore(b, fx, fy, fz, 8)) {
                    int[] to = null; double bd = 1e9;
                    if (moves++ < 3) for (int dx = -30; dx <= 30; dx += 2) for (int dz = -30; dz <= 30; dz += 2) for (int dy = 5; dy >= -4; dy--) {
                        double d = Math.hypot(dx, dz) + Math.abs(dy);
                        if (d >= bd || !b.mem.known(fx + dx, fy + dy - 1, fz + dz) || Double.isNaN(PathSearch.floorY(b.mem, fx + dx, fy + dy, fz + dz)) || PathSearch.wet(b.mem.info(fx + dx, fy + dy, fz + dz)) || shore(b, fx + dx, fy + dy, fz + dz, a.inWater() && moves > 1 ? 2 : 8)) continue;
                        bd = d; to = new int[] {fx + dx, fy + dy, fz + dz};
                    }
                    if (to != null) { b.push(new Tasks.Goto(b, to[0], to[1], to[2], 1.5).within(25), "away from the water"); return R.RUN; }
                }
                if (!a.onGround()) return R.RUN;
                if (have() >= 5) { x = fx; y = fy; z = fz; phase = 1; since = b.tick; return R.RUN; }
                note = "blocks to stand on";
                long best = Long.MIN_VALUE; double bd = 99;
                for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = 1; dy >= -2; dy--) {
                    if (dx == 0 && dz == 0) continue;
                    long p = P.pack(fx + dx, fy + dy, fz + dz);
                    double d = P.dist(p, a.x(), a.eyeY(), a.z());
                    if (d < bd && d < 4.2 && !dug.contains(p) && !b.shut(p) && loose(b.mem.info(fx + dx, fy + dy, fz + dz).id) && b.mem.info(fx + dx, fy + dy + 1, fz + dz).height <= 0) { bd = d; best = p; }
                }
                if (best == Long.MIN_VALUE || ++tries > 16) return fail("nothing here to build a perch with");
                dug.add(best);
                b.push(new Tasks.Collect(b, i -> loose(i), 5, 3), "for the perch");
                b.push(new Tasks.Mine(b, P.x(best), P.y(best), P.z(best)), "for the perch");
            }
            case 1 -> {
                note = "getting up out of reach";
                if (a.onGround() && a.y() > y + 3.8) { phase = 2; return R.RUN; }
                if (b.tick - since > 400 || have() == 0 || b.mem.info(fx, fy + 2, fz).height > 0) { if (a.y() > y + 1.8) phase = 2; else return fail("could not get up there"); return R.RUN; }
                b.nav.stop();
                double dx = Math.floor(a.x()) + 0.5 - a.x(), dz = Math.floor(a.z()) + 0.5 - a.z();
                if (a.onGround() && Math.hypot(dx, dz) > 0.2) { out.move(a, dx, dz); out.sneak = true; return R.RUN; }
                out.look = true; out.yaw = a.yaw(); out.pitch = 88; out.precise = true;
                if (!b.bag.hold(this::fits, i -> 0)) return R.RUN;
                if (a.onGround() && a.pitch() > 80) out.jump = true;
                Avatar.Cross c = a.cross();
                if (!a.onGround() && c != null && c.block() && c.face() == 1 && a.y() > c.y() + 2.0) out.useTap = true;
            }
            case 2 -> {
                note = "waiting for morning up here";
                if (day) { phase = 3; since = b.tick; return R.RUN; }
                if (a.y() < y + 1.5) { phase = 0; tries = 0; dug.clear(); return R.RUN; } // knocked off
                b.nav.stop();
                out.sneak = true;
            }
            default -> {
                note = "coming down";
                if (a.y() < y + 0.5 || b.tick - since > 600) return done("night is over");
                Cells.Info i = b.mem.info(fx, fy - 1, fz);
                if (a.onGround() && i.height > 0) b.hands.mine(out, fx, fy - 1, fz);
            }
        }
        return R.RUN;
    }
}
