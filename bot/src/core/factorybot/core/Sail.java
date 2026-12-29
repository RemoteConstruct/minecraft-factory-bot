package factorybot.core;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Over wide water in a boat: four times as fast as swimming and nobody pulls at my feet. Make one, set it down, get in, steer, get out at the shore and take it along. */
final class Sail extends Task {
    /** Shorter stretches are swum before a boat is in the water. */
    static final double LEAST = 32;
    private final double tx, tz;
    private final BooleanSupplier stop;
    private int phase, tries, blocked, spots, water = Integer.MIN_VALUE;
    private long since, cool, cell = Long.MIN_VALUE, backTill, planned;
    private double lx, lz, ax, az;
    private int had;
    private boolean made, away, pushed; private double heading;
    private List<int[]> way = List.of(); private final Set<Long> bad = new HashSet<>();
    private String why = "";
    Sail(Brain b, double x, double z, BooleanSupplier stop) { super(b, "sail"); tx = x; tz = z; this.stop = stop; note = "by boat to " + P.floor(x) + " " + P.floor(z); at(x, b.me.y(), z); ax = b.me.x(); az = b.me.z(); }
    static boolean isBoat(String id) { return id.endsWith("_boat") && !id.endsWith("chest_boat") || id.endsWith(":bamboo_raft"); }
    static String have(Brain b) { for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && isBoat(i.id)) return i.id; } return ""; }
    /** The kind of boat the wood in the bag is good for, or "". */
    private static String could(Brain b) {
        for (String k : List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry")) if (b.bag.count("minecraft:" + k + "_planks") + 4 * (b.bag.count("minecraft:" + k + "_log") + b.bag.count("minecraft:stripped_" + k + "_log")) >= 5) return "minecraft:" + k + "_boat";
        return "";
    }
    private static boolean wet(Brain b, int x, int z) {
        int y = 62;
        for (int d = 0; d <= 3; d++) for (int s : new int[] {0, 1, -1}) { int q = b.me.footY() + d * (s == 0 ? 0 : s); if (b.mem.known(x, q, z) && b.mem.info(x, q, z).is(Cells.WATER) && b.mem.info(x, q + 1, z).height <= 0) return true; }
        return b.chart.water(x, z) && Math.abs(b.me.y() - y) < 12;
    }
    /** Is the straight way there mostly water, and can I have a boat? */
    static boolean worth(Brain b, double x, double z) {
        Avatar a = b.me;
        if (b.tick < b.noSail || a.riding() || !a.dimension().equals("minecraft:overworld") || !a.openSky() || a.eyesInWater() || a.menu() != null || b.threats.near() || b.recipes == null) return false;
        double dx = x - a.x(), dz = z - a.z(), l = Math.hypot(dx, dz);
        if (l < LEAST || Set.of("sail", "kelp", "fish", "recover_items", "shelter", "build", "pour", "fill", "home_bed").stream().anyMatch(b::hasTask)) return false;
        if (have(b).isEmpty() && (could(b).isEmpty() || !a.onGround() || a.inWater())) return false;
        int n = 0, w = 0; boolean soon = a.inWater();
        for (double d = 3; d <= Math.min(l, 64); d += 3) { boolean q = wet(b, P.floor(a.x() + dx / l * d), P.floor(a.z() + dz / l * d)); n++; if (q) w++; if (q && d <= 12) soon = true; }
        if (!soon || w < n * 0.7 || w * 3 < LEAST * 0.7) return false;
        // water on the map is not yet a way: trees stand in it, or it is a pond
        for (double d = 2; d <= 14; d++) { int px = P.floor(a.x() + dx / l * d), pz = P.floor(a.z() + dz / l * d), py = level(b, px, pz); if (py == Integer.MIN_VALUE) continue; if (Water.gain(b, px, py, pz, x, z) >= 20) return true; }
        b.noSail = b.tick + 300; return false;
    }
    /** The block the water surface lies in, there. */
    private static int level(Brain b, int x, int z) {
        for (int h = 2; h >= -5; h--) { int y = b.me.footY() + h; if (b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.WATER)) return b.mem.info(x, y + 1, z).height <= 0.2 && !b.mem.info(x, y + 1, z).is(Cells.WATER) ? y : Integer.MIN_VALUE; }
        return Integer.MIN_VALUE;
    }
    private R off(String w) { b.noSail = b.tick + 2400; return fail(w); }
    public void childDone(Task c, boolean good) { if (!good && phase == 0) made = true; }
    public void pause() { b.nav.stop(); }
    private Sighting boat(double r) {
        Sighting best = null; double bd = r;
        for (Sighting s : b.vision.sightings.values()) { if (!s.type.contains("boat") || s.detail.equals("taken") || s.type.contains("chest") || b.tick - s.seenTick > 40) continue; double d = s.dist(b.me.x(), b.me.y(), b.me.z()); if (d < bd) { bd = d; best = s; } }
        return best;
    }
    public R tick(Out out) {
        Avatar a = b.me;
        if (since == 0) since = b.tick;
        if (a.riding() && phase < 3) { phase = 3; since = b.tick; lx = a.x(); lz = a.z(); blocked = 0; }
        switch (phase) {
            case 0 -> {
                String id = have(b);
                if (id.isEmpty()) { String c = could(b); if (made || c.isEmpty()) return off("no boat to be had"); made = true; b.push(new Tasks.Craft(b, c, 1, 1).within(90), "a boat for the way over the water"); return R.RUN; }
                if (++spots > 4) return off("no good water for a boat");
                // open water close by on the side I want to go
                double dx = tx - a.x(), dz = tz - a.z(), l = Math.max(1, Math.hypot(dx, dz)), bs = 1e9; cell = Long.MIN_VALUE;
                int fx = P.floor(a.x()), fy = a.footY(), fz = P.floor(a.z());
                for (int i = -14; i <= 14; i++) for (int k = -14; k <= 14; k++) for (int h = 2; h >= -5; h--) {
                    int x = fx + i, y = fy + h, z = fz + k;
                    if (!b.mem.info(x, y, z).is(Cells.WATER) || !b.mem.known(x, y + 1, z) || !b.mem.info(x, y + 1, z).is(Cells.AIR)) continue;
                    long p = P.pack(x, y, z); if (b.avoid.getOrDefault(p, 0L) > b.tick) break;
                    int open = 0; for (int q = -1; q <= 1; q++) for (int r = -1; r <= 1; r++) if (b.mem.info(x + q, y, z + r).is(Cells.WATER) && b.mem.info(x + q, y + 1, z + r).height <= 0) open++;
                    if (open < 8) break;
                    double s = Math.abs(Math.hypot(i, k) - 2.5) - (i * dx + k * dz) / l * 0.4;
                    if (s < bs) { bs = s; cell = p; }
                    break;
                }
                if (cell == Long.MIN_VALUE) { b.push(new Tasks.Goto(b, P.floor(a.x() + dx / l * 9), null, P.floor(a.z() + dz / l * 9), 2).within(40), "down to the water"); return R.RUN; }
                phase = 1; since = b.tick; had = b.bag.count(Sail::boatItem);
            }
            case 1 -> {
                if (b.bag.count(Sail::boatItem) < had) { phase = 2; since = b.tick; b.nav.stop(); return R.RUN; }
                if (b.tick - since > 300) { b.avoid.put(cell, b.tick + 6000); phase = 0; return R.RUN; }
                double px = P.x(cell) + 0.5, py = P.y(cell) + 0.88, pz = P.z(cell) + 0.5, d = Math.sqrt(Math.pow(px - a.x(), 2) + Math.pow(py - a.eyeY(), 2) + Math.pow(pz - a.z(), 2));
                if (d > 3.9) { Nav.State s = Tasks.walk(b, out, new Goal.Near(P.x(cell), P.y(cell) + 1, P.z(cell), 2.6), new Nav.Style()); if (s != Nav.State.MOVING) { b.nav.stop(); if (s == Nav.State.FAILED) { b.avoid.put(cell, b.tick + 6000); phase = 0; } } return R.RUN; }
                b.nav.stop();
                if (!b.bag.hold(Sail::boatItem, i -> 0)) return R.RUN;
                out.lookAt(a, px, py, pz); out.precise = true;
                if (a.inWater()) out.jump = true;
                if (b.tick > cool && Math.abs(Head.wrap(out.yaw - a.yaw())) < 4 && Math.abs(out.pitch - a.pitch()) < 4) { out.useTap = true; cool = b.tick + 14; }
            }
            case 2 -> {
                note = "getting into the boat";
                Sighting s = boat(9);
                if (b.tick - since > 240) return off("I cannot get into the boat");
                if (s == null) { out.lookAt(a, P.x(cell) + 0.5, P.y(cell) + 1, P.z(cell) + 0.5); if (a.inWater()) out.jump = true; return R.RUN; }
                double d = Math.sqrt(Math.pow(s.x - a.x(), 2) + Math.pow(s.y + 0.3 - a.eyeY(), 2) + Math.pow(s.z - a.z(), 2));
                out.lookAt(a, s.x, s.y + 0.35, s.z); out.precise = true;
                if (a.inWater()) out.jump = true;
                if (d > 2.7) out.move(a, s.x - a.x(), s.z - a.z());
                Avatar.Cross c = a.cross();
                if (c != null && !c.block() && c.entity() == s.id && b.tick > cool) { out.useTap = true; out.sneak = false; cool = b.tick + 12; }
            }
            case 3 -> {
                note = "by boat to " + P.floor(tx) + " " + P.floor(tz);
                if (!a.riding()) { phase = 5; since = b.tick; cool = b.tick + 24; return R.RUN; }
                double dx = tx - a.x(), dz = tz - a.z(), l = Math.hypot(dx, dz), went = Math.hypot(a.x() - lx, a.z() - lz);
                lx = a.x(); lz = a.z();
                if (l < 5) { why = "there"; phase = 4; return R.RUN; }
                if (stop != null && b.tick - since > 20 && stop.getAsBoolean()) { why = "seen what I was looking for"; phase = 4; return R.RUN; }
                if (a.health() <= 8 && b.threats.near()) { why = "hurt"; phase = 4; return R.RUN; }
                if (b.tick - since > 6000) { why = "long enough"; phase = 4; return R.RUN; }
                double turn = Head.wrap(a.boatYaw() - heading); heading = a.boatYaw();
                if (water == Integer.MIN_VALUE) { int q = level(b, P.floor(a.x()), P.floor(a.z())); water = q == Integer.MIN_VALUE ? P.floor(a.y()) : q; }
                // against something: back off, and not that way again
                if (b.tick >= backTill && pushed && went < 0.03) blocked++; else blocked = Math.max(0, blocked - 2);
                if (blocked > 12) {
                    blocked = 0;
                    if (++tries > 8) { why = "as far as the water goes"; phase = 4; return R.RUN; }
                    double hx = -Math.sin(Math.toRadians(heading)), hz = Math.cos(Math.toRadians(heading)); Water w = new Water(b, water, bad);
                    for (double d = 1; d <= 2; d += 0.5) w.block(a.x() + hx * d, a.z() + hz * d);
                    backTill = b.tick + 30; way = List.of(); b.log("sail: bumped into something at " + P.floor(a.x() + hx) + " " + P.floor(a.z() + hz) + ", back and round it");
                }
                pushed = false;
                Water w = new Water(b, water, bad);
                if (way.isEmpty() || b.tick - planned > 25) { way = w.way(a.x(), a.z(), tx, tz); planned = b.tick; }
                int[] e = way.get(way.size() - 1);
                double left = Math.hypot(e[0] + 0.5 - a.x(), e[1] + 0.5 - a.z());
                if (left < 1.6 && b.tick >= backTill) { why = "as far as the water goes"; phase = 4; return R.RUN; }
                // the farthest point of the way that lies straight before me
                int near = 0; double nd = 1e9; for (int q = 0; q < way.size(); q++) { double d = Math.hypot(way.get(q)[0] + 0.5 - a.x(), way.get(q)[1] + 0.5 - a.z()); if (d < nd) { nd = d; near = q; } }
                int[] aim = way.get(Math.min(way.size() - 1, near + 1));
                for (int q = near + 2; q < Math.min(way.size(), near + 18); q++) { int[] c = way.get(q); if (!w.straight(a.x(), a.z(), c[0] + 0.5, c[1] + 0.5)) break; aim = c; }
                double want = Math.toDegrees(Math.atan2(-(aim[0] + 0.5 - a.x()), aim[1] + 0.5 - a.z()));
                double err = Head.wrap(want - a.boatYaw()), coast = err - turn * 8; // it goes on turning for a while after the key is up
                if (Math.abs(coast) > 3) { if (coast > 0) out.right = true; else out.left = true; }
                if (b.tick < backTill) out.back = true;
                else if (Math.abs(err) < 30 || Math.abs(err) < 60 && w.straight(a.x(), a.z(), a.x() - Math.sin(Math.toRadians(heading)) * 5, a.z() + Math.cos(Math.toRadians(heading)) * 5)) pushed = out.fwd = true;
                out.look = true; out.yaw = a.yaw() + Math.max(-60, Math.min(60, Head.wrap(want - a.yaw()))); out.pitch = 8; out.follow = true;
                b.sailing = b.tick;
            }
            case 4 -> {
                note = "out of the boat";
                if (a.riding()) { b.getOut = b.tick; out.sneak = true; return R.RUN; }
                phase = 5; since = b.tick;
            }
            default -> {
                note = "taking the boat along";
                Sighting s = boat(7);
                if (s == null || b.tick - since > 400) {
                    if (away) { b.push(new Tasks.Collect(b, Sail::isBoat, 8, 6), "the boat comes along"); away = false; return R.RUN; }
                    double far = Math.hypot(a.x() - ax, a.z() - az);
                    b.noSail = b.tick + (far > 20 ? 200 : 2400);
                    return done(String.format(Locale.ROOT, "%.0f blocks by boat%s", far, why.isEmpty() ? "" : ", " + why));
                }
                // light blows wear off before the next one lands: an axe breaks it at once, bare hands only in quick succession
                boolean axe = b.bag.count(i -> i.kind.equals("axe") || i.kind.equals("sword")) > 0;
                if (axe && !b.bag.hold(i -> i.kind.equals("axe") || i.kind.equals("sword"), i -> i.attack)) { cool = b.tick + 24; return R.RUN; }
                double d = Math.sqrt(Math.pow(s.x - a.x(), 2) + Math.pow(s.y + 0.3 - a.eyeY(), 2) + Math.pow(s.z - a.z(), 2));
                out.lookAt(a, s.x, s.y + 0.35, s.z); out.precise = true;
                if (a.inWater()) out.jump = true;
                if (d > 2.7) out.move(a, s.x - a.x(), s.z - a.z());
                Avatar.Cross c = a.cross();
                if (c != null && !c.block() && c.entity() == s.id && b.tick > cool) { away = true; out.attackTap = true; cool = b.tick + (axe ? 24 : 5); }
            }
        }
        return R.RUN;
    }
    private static boolean boatItem(ItemView i) { return isBoat(i.id); }
}
