package factorybot.core;

import java.util.*;

/** Steady food and a bed at home: a small wheat field round one block of water, and what goes with it. */
final class Farm {
    private Farm() {}
    static final int HALF = 3;
    private static boolean soil(Cells.Info i) { return Set.of("minecraft:grass_block", "minecraft:dirt", "minecraft:farmland", "minecraft:podzol", "minecraft:coarse_dirt").contains(i.id); }
    private static String hoe(Brain b) { for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (i.kind.equals("hoe") && !i.empty()) return i.id; } return ""; }

    /** Makes the field when there is none, and otherwise looks after it: reap, sow again, make bread. */
    static final class Field extends Task {
        private int phase, tries, seeds, looks, spots, earths, posts;
        private String err = "";
        private final Set<Long> done = new HashSet<>();
        private boolean stocked, asked, homed, made, ok = true;
        private int[] place;
        private int reaped = -1, had;
        /** Water reaches four blocks: with seeds to spare the field grows by one more ring wherever there is earth for it. */
        private boolean row(int dx, int dz) {
            if (Math.abs(dx) <= HALF && Math.abs(dz) <= HALF) return true;
            int a = P.x(b.farm) + dx, y = P.y(b.farm), c = P.z(b.farm) + dz;
            Cells.Info up = b.mem.info(a, y, c);
            return b.mem.known(a, y - 1, c) && soil(b.mem.info(a, y - 1, c)) && (up.is(Cells.CROP | Cells.AIR) || Hands.soft(up) && !up.id.endsWith("torch")) && b.mem.info(a, y + 1, c).height <= 0
                    && !b.stations.inside(b.me.dimension(), a, y, c) && (up.is(Cells.CROP) || b.farmed > 0 && b.bag.count("minecraft:wheat_seeds") > 0);
        }
        Field(Brain b) { super(b, "farm"); note = b.farm == Long.MIN_VALUE ? "a small wheat field" : "looking after the wheat"; }
        public void childDone(Task c, boolean good) { ok = good; if (!good) { err = c.note; tries++; } }
        /** Seven by seven of earth, open above, nothing of ours on it. */
        private boolean fits(int x, int y, int z) { return fits(x, y, z, 0); }
        /** Ground that is no good for wheat but can be changed for earth. */
        private boolean swap(Cells.Info g) { return Site.ground(g) && g.breakable() && Names.natural(g.id) && !g.is(Cells.LOG) && (made || !g.is(Cells.GRAVITY)); }
        private int bad;
        private boolean fits(int x, int y, int z, int most) {
            bad = 0;
            for (int dx = -HALF - 1; dx <= HALF + 1; dx++) for (int dz = -HALF - 1; dz <= HALF + 1; dz++) {
                int a = x + dx, c = z + dz;
                if (!b.mem.known(a, y - 1, c) || b.foreign(a, c) || b.stations.inside(b.me.dimension(), a, y, c) || b.stations.inside(b.me.dimension(), a, y + 1, c)) return false;
                boolean edge = Math.abs(dx) > HALF || Math.abs(dz) > HALF;
                Cells.Info g = b.mem.info(a, y - 1, c), at = b.mem.info(a, y, c);
                if (edge ? !Site.ground(g) : !soil(g) && (!(swap(g) && (made || !b.mem.known(a, y - 2, c) || b.mem.info(a, y - 2, c).height > 0)) || ++bad > most)) return false;
                if (at.height > 0 || at.is(Cells.WATER | Cells.LAVA | Cells.INTERACT) || b.mem.info(a, y + 1, c).height > 0 || b.mem.info(a, y + 3, c).height > 0) return false;
            }
            return true;
        }
        private long site() {
            int[] h = b.home != null && b.home.dim().equals(b.me.dimension()) ? new int[] {P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())} : Nav.feet(b.me, b.mem);
            // good earth as it is, near by; then with some of the ground changed; then further away
            for (int[] w : new int[][] {{7, 44, 0}, {7, 44, 12}, {44, 72, 0}, {7, 60, 49}}) for (int r = w[0]; r <= w[1]; r += 2) for (int k = 0; k < 8 * r; k += 2) {
                int side = k / (2 * r), q = k % (2 * r) - r, x = h[0] + (side == 0 ? q : side == 1 ? r : side == 2 ? -q : -r), z = h[2] + (side == 0 ? -r : side == 1 ? q : side == 2 ? r : -q);
                for (int y = h[1] + 4; y >= h[1] - 4; y--) if ((soil(b.mem.info(x, y - 1, z)) || w[2] > 0 && swap(b.mem.info(x, y - 1, z))) && b.mem.info(x, y, z).height <= 0) { if (fits(x, y, z, w[2])) { b.farmEarth = bad; return P.pack(x, y, z); } break; }
            }
            return Long.MIN_VALUE;
        }
        public R tick(Out out) {
            if (tries > 14) return fail("the field does not work out: " + err);
            if (b.recipes == null) return fail("the recipe file is not loaded");
            if (phase == 0) {
                if (b.farm == Long.MIN_VALUE || !b.farmDim.equals(b.me.dimension())) {
                    if (!homed && b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) > 30) { homed = true; b.push(new Tasks.Goto(b, P.x(b.home.pos()), null, P.z(b.home.pos()), 5).within(500), "home, the field goes there"); return R.RUN; }
                    long p = place != null && fits(place[0] + 3, place[1], place[2] + 3, 49) ? P.pack(place[0] + 3, place[1], place[2] + 3) : site();
                    if (place != null) b.farmEarth = Math.max(b.farmEarth, bad);
                    if (p == Long.MIN_VALUE && spots > 1 && !made && b.home != null) {
                        made = true;
                        int[] h = {P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())}, q = Site.leastWork(b, 7, 4, 7, h, 420, Set.of());
                        place = q;
                        if (q != null) { b.event("note", "no level earth, making a place for the field at " + q[0] + " " + q[1] + " " + q[2]); b.push(new Flatten(b, new int[] {q[0] - 1, q[2] - 1, q[0] + 7, q[2] + 7, q[1]}).wide(4).within(600), "a place for the field"); return R.RUN; }
                    }
                    if (p == Long.MIN_VALUE && b.tick < b.noField && spots == 0) return fail("no level earth for a field near home, I have looked all round");
                    if (p == Long.MIN_VALUE) {
                        if (++spots > 4) b.noField = b.tick + 72000;
                        if (spots > 4 && place != null) for (int dz = -4; dz <= 4; dz++) { StringBuilder q = new StringBuilder("farm: "); for (int dx = -4; dx <= 4; dx++) { int a = place[0] + 3 + dx, c = place[2] + 3 + dz; q.append(Names.path(b.mem.info(a, place[1] - 1, c).id)).append(b.stations.inside(b.me.dimension(), a, place[1], c) || b.stations.inside(b.me.dimension(), a, place[1] + 1, c) ? "#" : "").append('/').append(Names.path(b.mem.info(a, place[1], c).id)).append(b.mem.info(a, place[1] + 3, c).height > 0 ? "^" : "").append(' '); } b.log(q.toString()); }
                        if (spots > 4) return fail("I see no level earth for a field near home");
                        double a = spots * Math.PI / 2;
                        int hx = b.home == null ? P.floor(b.me.x()) : P.x(b.home.pos()), hz = b.home == null ? P.floor(b.me.z()) : P.z(b.home.pos());
                        b.push(new Tasks.Goto(b, hx + (int) (Math.cos(a) * 22), null, hz + (int) (Math.sin(a) * 22), 3).within(60), "looking for a place for the field");
                        return R.RUN;
                    }
                    b.farm = p; b.farmDim = b.me.dimension();
                    b.save();
                    b.event("farm_site", "the field goes round " + P.str(p));
                }
                phase = 1;
            }
            int x = P.x(b.farm), y = P.y(b.farm), z = P.z(b.farm);
            at(b.farm);
            Cells.Info mid = b.mem.info(x, y - 1, z);
            boolean wet = mid.is(Cells.WATER);
            // in the snow the hole freezes over: a post beside it with a torch on top
            if (posts < 6 && b.mem.known(x, y - 1, z) && Math.hypot(x - b.me.x(), z - b.me.z()) < 12 && (mid.id.endsWith("ice") || wet) && !Frost.lit(b, x, y - 1, z) && Frost.cold(b, x, y - 1, z)) {
                posts++;
                int[] c = null;
                for (int[] d : Avatar.FACE) if (d[1] == 0) { Cells.Info q = b.mem.info(x + d[0], y, z + d[2]); if (q.is(Cells.FULL) && b.mem.info(x + d[0], y + 1, z + d[2]).height <= 0) { c = new int[] {x + d[0], y, z + d[2]}; break; } }
                String stone = b.bag.count("minecraft:cobblestone") > 0 ? "minecraft:cobblestone" : b.bag.count("minecraft:cobbled_deepslate") > 0 ? "minecraft:cobbled_deepslate" : "minecraft:dirt";
                if (c == null) {
                    if (b.bag.count(stone) == 0) { b.push(Work.obtain(b, "minecraft:dirt", 2).within(200), "a post for the torch"); return R.RUN; }
                    double best = 1e9; for (int[] d : Avatar.FACE) if (d[1] == 0) { double q = Math.hypot(x + d[0] + 0.5 - b.me.x(), z + d[2] + 0.5 - b.me.z()); if (q < best) { best = q; c = new int[] {x + d[0], y, z + d[2]}; } }
                    if (b.mem.info(c[0], c[1], c[2]).is(Cells.CROP)) { b.push(new Tasks.Mine(b, c[0], c[1], c[2]).within(30), "room for the post"); return R.RUN; }
                    b.push(new Tasks.Place(b, stone, c[0], c[1], c[2], true).within(40), "a post for the torch"); return R.RUN;
                }
                if (b.bag.count(Frost.TORCH) == 0) { b.push(new Work.Get(b, Map.of(Frost.TORCH, 4), true).within(400), "against the frost"); return R.RUN; }
                b.event("note", "the water of the field freezes: a torch beside it");
                b.push(new Tasks.Place(b, Frost.TORCH, c[0], c[1] + 1, c[2], true).within(40), "against the frost"); return R.RUN;
            }
            if (phase == 1) { // what is needed
                boolean bare = !b.mem.known(x, y - 1, z) || !wet;
                if (!bare) { phase = 2; return R.RUN; }
                if (Math.hypot(x - b.me.x(), z - b.me.z()) > 12 && b.farmed > 0 && !asked) { asked = true; b.push(new Tasks.Goto(b, x + HALF + 2, null, z, 2).within(90), "to the field"); return R.RUN; }
                Map<String, Integer> m = new LinkedHashMap<>();
                if (hoe(b).isEmpty()) m.put("minecraft:stone_hoe", 1);
                if (b.bag.count("minecraft:water_bucket") == 0) m.put("minecraft:water_bucket", 1);
                if (!m.isEmpty()) {
                    if (++looks > 3) return fail("I could not get " + Work.text(m) + ": " + err);
                    Map<String, Integer> goal = new LinkedHashMap<>();
                    m.forEach((k, v) -> goal.put(k, v));
                    b.push(new Work.Get(b, goal, true), "for the field");
                    return R.RUN;
                }
                if (b.farmEarth > b.bag.count("minecraft:dirt") && earths++ < 2) { b.push(Work.obtain(b, "minecraft:dirt", b.farmEarth).within(300), "earth for the field"); return R.RUN; }
                if (b.bag.count("minecraft:wheat_seeds") < 12 && seeds < 2) {
                    seeds++;
                    int n = b.chests.total("minecraft:wheat_seeds", b.me.dimension());
                    b.push(n >= 12 ? new Tasks.Withdraw(b, "minecraft:wheat_seeds", Math.min(48, n), null) : new Tasks.Gather(b, "minecraft:short_grass", "minecraft:wheat_seeds", 12).reach(90).within(300), "seeds");
                    return R.RUN;
                }
                if (b.bag.count("minecraft:wheat_seeds") == 0) return fail("I found no seeds");
                // one hole in the middle for the water
                if (b.mem.info(x, y, z).height <= 0 && !b.mem.info(x, y, z).is(Cells.AIR) && b.mem.known(x, y, z) && looks++ < 6) { b.push(new Tasks.Mine(b, x, y, z), "clearing the ground"); return R.RUN; }
                if (mid.height > 0) { b.push(new Tasks.Mine(b, x, y - 1, z), "a hole for the water"); return R.RUN; }
                // wheat on all four sides hides the hole: one stalk out of the way, there I stand and pour
                boolean hidden = true; long stalk = Long.MIN_VALUE; double sd = 1e9;
                for (int[] d : Avatar.FACE) if (d[1] == 0) { if (!b.mem.info(x + d[0], y, z + d[2]).is(Cells.CROP)) hidden = false; else { double q = P.dist(P.pack(x + d[0], y, z + d[2]), b.me.x(), b.me.y(), b.me.z()); if (q < sd) { sd = q; stalk = P.pack(x + d[0], y, z + d[2]); } } }
                if (hidden && looks++ < 6) { b.push(new Tasks.Mine(b, P.x(stalk), P.y(stalk), P.z(stalk)), "a place to pour from"); return R.RUN; }
                b.push(new Work.Pour(b, "minecraft:water_bucket", x, y - 1, z), "water for the field");
                return R.RUN;
            }
            if (phase == 2) { // reap what is ripe first
                if (!asked && Math.hypot(x - b.me.x(), z - b.me.z()) > 10) { asked = true; b.push(new Tasks.Goto(b, x + HALF + 2, null, z, 2).within(120), "to the field"); return R.RUN; }
                if (reaped < 0) {
                    reaped = 0; had = b.bag.count("minecraft:wheat");
                    List<Long> pts = new ArrayList<>();
                    for (int dx = -HALF; dx <= HALF; dx += 2) for (int dz = -HALF; dz <= HALF; dz += 2) { b.mem.doubt(x + dx, y, z + dz); pts.add(P.pack(x + dx, y, z + dz)); }
                    b.push(new Tasks.Study(b, pts, null, null, 60), "is it ripe?");
                    return R.RUN;
                }
                int ripe = 0;
                for (int dx = -HALF - 1; dx <= HALF + 1; dx++) for (int dz = -HALF - 1; dz <= HALF + 1; dz++) if (b.mem.info(x + dx, y, z + dz).is(Cells.RIPE)) ripe++;
                if (ripe > 0 && reaped++ < 3) { b.push(new Tasks.Gather(b, "wheat", ripe).reach(16).within(240), "it is ripe"); return R.RUN; }
                phase = 3; looks = 0;
            }
            if (phase == 3 && !stocked && b.bag.count("minecraft:wheat_seeds") < 32 && b.chests.total("minecraft:wheat_seeds", b.me.dimension()) >= 16) { stocked = true; b.push(new Tasks.Withdraw(b, "minecraft:wheat_seeds", 48, null).within(90), "seeds for the field"); return R.RUN; }
            if (phase == 3) { // till and sow, from the water outwards
                int sown = 0, free = 0;
                int[] next = null;
                double bd = 1e9;
                for (int dx = -HALF - 1; dx <= HALF + 1; dx++) for (int dz = -HALF - 1; dz <= HALF + 1; dz++) {
                    if (dx == 0 && dz == 0 || !row(dx, dz)) continue;
                    long p = P.pack(x + dx, y, z + dz);
                    Cells.Info up = b.mem.info(x + dx, y, z + dz);
                    if (up.is(Cells.CROP)) { sown++; continue; }
                    if (done.contains(p) || b.shut(p) || b.mem.info(x + dx, y + 1, z + dz).id.endsWith("torch") || up.id.endsWith("torch")) continue; // the post against the frost stays
                    free++;
                    double d = Math.max(Math.abs(dx), Math.abs(dz)) * 3 + P.dist(p, b.me.x(), b.me.y(), b.me.z());
                    if (d < bd) { bd = d; next = new int[] {x + dx, y, z + dz}; }
                }
                note = sown + " sown";
                if (next != null && b.bag.count("minecraft:wheat_seeds") > 0) {
                    int a = next[0], c = next[2];
                    long p = P.pack(a, y, c);
                    if (!ok) { ok = true; if (++looks > 1) { looks = 0; done.add(p); b.avoid.put(p, b.tick + 48000); return R.RUN; } } // not again at the next visit either: the field is big enough without that corner
                    Cells.Info up = b.mem.info(a, y, c), g = b.mem.info(a, y - 1, c);
                    if (!up.is(Cells.AIR) && b.mem.known(a, y, c) && (Hands.soft(up) || Tasks.loose(b, a, y, c))) { b.push(new Tasks.Mine(b, a, y, c), "clearing the ground"); return R.RUN; }
                    // a stone hanging right over it is as bad: no room to stand, no light
                    if (Tasks.loose(b, a, y + 1, c)) { b.push(new Tasks.Mine(b, a, y + 1, c), "clearing the ground"); return R.RUN; }
                    if (!g.id.endsWith("farmland")) {
                        if (!soil(g)) {
                            if (b.bag.count("minecraft:dirt") == 0 || tilled.merge(p, 1, Integer::sum) > 4) { done.add(p); return R.RUN; }
                            if (g.height <= 0 && !g.is(Cells.WATER | Cells.LAVA)) b.push(new Tasks.Place(b, "minecraft:dirt", a, y - 1, c, true), "earth");
                            else if (swap(g)) b.push(new Tasks.Mine(b, a, y - 1, c), "better earth here");
                            else done.add(p);
                            return R.RUN;
                        }
                        String h = hoe(b);
                        if (h.isEmpty()) { if (++tries > 3) return over(); b.push(Work.obtain(b, "minecraft:stone_hoe", 1), "the old one broke"); return R.RUN; }
                        b.push(new Work.UseOn(b, h, a, y - 1, c, "up", 1), "tilling");
                        if (tilled.merge(p, 1, Integer::sum) > 3) done.add(p);
                        return R.RUN;
                    }
                    looks = 0;
                    b.push(new Tasks.Place(b, "minecraft:wheat_seeds", a, y, c, true), "sowing");
                    if (tilled.merge(p, 1, Integer::sum) > 6) done.add(p);
                    return R.RUN;
                }
                phase = 4;
            }
            if (phase == 4) { // light at the corners keeps it growing and monsters off
                for (int k = 0; k < 4; k++) {
                    int a = x + (k < 2 ? -HALF - 1 : HALF + 1), c = z + (k % 2 == 0 ? -HALF - 1 : HALF + 1);
                    if (b.bag.count("minecraft:torch") == 0 || !lit.add(k) || !b.mem.known(a, y, c) || b.mem.info(a, y, c).id.endsWith("torch") || !b.mem.info(a, y, c).is(Cells.AIR | Cells.REPLACEABLE) || !b.mem.info(a, y - 1, c).is(Cells.FULL)) continue;
                    b.push(new Tasks.Place(b, "minecraft:torch", a, y, c, true).within(20), "light for the field");
                    return R.RUN;
                }
                phase = 5;
                int bread = b.bag.count("minecraft:wheat") / 3;
                if (bread > 0) { b.push(Work.obtain(b, "minecraft:bread", bread).within(120), "bread"); return R.RUN; }
            }
            return over();
        }
        private final Set<Integer> lit = new HashSet<>();
        private final Map<Long, Integer> tilled = new HashMap<>();
        private R over() {
            int sown = 0;
            int x = P.x(b.farm), y = P.y(b.farm), z = P.z(b.farm);
            for (int dx = -HALF - 1; dx <= HALF + 1; dx++) for (int dz = -HALF - 1; dz <= HALF + 1; dz++) if (b.mem.info(x + dx, y, z + dz).is(Cells.CROP)) sown++;
            if (sown == 0 && b.farmed == 0) return fail("nothing was sown: " + err);
            b.farmed = b.tick; b.reapedAt = b.me.gameTime();
            b.save();
            b.event("farm_done", sown + " blocks sown at " + P.str(b.farm));
            return done(sown + " sown" + (b.bag.count("minecraft:bread") > 0 ? ", " + b.bag.count("minecraft:bread") + " bread in the bag" : ""));
        }
    }

    /** Put a bed up at home and touch it by day, so that this is where I wake up after dying. */
    static final class HomeBed extends Task {
        private int phase, tries, clicks;
        private long bed = Long.MIN_VALUE, wait;
        HomeBed(Brain b) { super(b, "home_bed"); note = "my bed at home"; }
        static String item(Brain b) { for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (i.kind.equals("bed") && !i.empty() || i.id.endsWith("_bed")) return i.id; } return ""; }
        public void childDone(Task c, boolean good) { if (!good) tries++; }
        private boolean clear(int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.AIR | Cells.REPLACEABLE) && !b.mem.info(x, y, z).is(Cells.WATER) && b.mem.info(x, y + 1, z).height <= 0 && b.mem.info(x, y - 1, z).is(Cells.FULL); }
        public R tick(Out out) {
            if (b.home == null || !b.home.dim().equals(b.me.dimension())) return fail("no home here");
            if (tries > 6 || clicks > 3) return fail("the bed does not work out");
            if (b.me.sleeping()) { b.bedStale = false; b.bedAt = bed; b.save(); return done("slept in it"); }
            int hx = P.x(b.home.pos()), hy = P.y(b.home.pos()), hz = P.z(b.home.pos());
            if (phase == 0) {
                if (Math.hypot(hx - b.me.x(), hz - b.me.z()) > 8) { if (++phaseGo > 3) return fail("cannot get home"); b.push(new Tasks.GoHome(b), "to put up my bed"); return R.RUN; }
                for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(e.getIntValue()).is(Cells.BED) && P.dist(e.getLongKey(), hx, hy, hz) < 14 && !b.shut(e.getLongKey())) bed = e.getLongKey();
                if (bed != Long.MIN_VALUE) { phase = 1; return R.RUN; }
                String have = item(b);
                if (have.isEmpty()) return fail("I have no bed");
                int[] f = Nav.feet(b.me, b.mem);
                for (int[] d : Avatar.FACE) {
                    if (d[1] != 0 || !clear(f[0] + d[0], f[1], f[2] + d[2]) || !clear(f[0] + d[0] * 2, f[1], f[2] + d[2] * 2) || !clear(f[0] + d[0] * 3, f[1], f[2] + d[2] * 3)) continue;
                    b.push(new Tasks.Place(b, have, f[0] + d[0] * 2, f[1], f[2] + d[2] * 2, true), "my bed");
                    return R.RUN;
                }
                tries++;
                b.push(Tasks.stepAside(b), "room for the bed");
                return R.RUN;
            }
            int x = P.x(bed), y = P.y(bed), z = P.z(bed);
            if (!b.mem.info(x, y, z).is(Cells.BED)) { bed = Long.MIN_VALUE; phase = 0; tries++; return R.RUN; }
            if (b.tick < wait) return R.RUN;
            if (clicks > 0) { b.bedStale = false; b.bedAt = bed; b.save(); b.event("bed_set", "I wake up at " + P.str(bed) + " from now on"); return done("this is where I wake up now"); }
            if (Goal.canReach(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), x, y, z, 2.9) && b.me.onGround()) { b.nav.stop(); if (b.hands.click(out, x, y, z)) { clicks++; wait = b.tick + 30; } return R.RUN; }
            Nav.State s = Tasks.walk(b, out, new Goal.Reach(x, y, z, 2.8, b.mem), new Nav.Style());
            if (s == Nav.State.FAILED) { b.nav.stop(); tries++; }
            return R.RUN;
        }
        private int phaseGo;
    }

    /**
     * Starving, nothing to eat, nothing found, and a bed at home: put everything into the chests there and start afresh.
     * Only in a world of one's own that is not hardcore, and only when nothing of value is left in the bag.
     */
    static final class Afresh extends Task {
        private int phase, tries, x, y, z;
        private long since;
        Afresh(Brain b) { super(b, "start_afresh"); note = "starving, everything goes into the chests first"; }
        /** Nearly dead, nearly starved, nothing in the bag that is worth a walk: waking up in bed with a full bar is ten minutes quicker than crawling home. */
        static boolean lost(Brain b) {
            return b.cfg.deathReset && !b.multiplayer && !b.hardcore && b.bedAt != Long.MIN_VALUE && b.home != null && b.home.dim().equals(b.me.dimension()) && !b.bedStale && b.me.food() <= 4 && b.me.health() <= 8
                    && !b.hands.hasFood(true) && b.carried() < 4 && b.me.armor() < 6 && b.me.openSky() && b.tick - b.freshStart > 12000;
        }
        static boolean may(Brain b) {
            return lost(b) || b.cfg.deathReset && !b.multiplayer && !b.hardcore && b.bedAt != Long.MIN_VALUE && b.home != null && b.home.dim().equals(b.me.dimension()) && b.mem.info(P.x(b.bedAt), P.y(b.bedAt), P.z(b.bedAt)).is(Cells.BED)
                    && b.me.food() <= 3 && !b.hands.hasFood(true) && P.dist(b.home.pos(), b.me.x(), b.me.y(), b.me.z()) < 250 && b.tick - b.freshStart > 24000;
        }
        public void childDone(Task c, boolean good) { if (!good) tries++; }
        public R tick(Out out) {
            Avatar a = b.me;
            if (b.hands.hasFood(true) || a.food() > 6) return fail("I found something to eat after all");
            if (tries > 5) return fail("it did not work out");
            switch (phase) {
                case 0 -> { phase = lost(b) ? 2 : 1; if (phase == 1) if (Math.hypot(P.x(b.home.pos()) - a.x(), P.z(b.home.pos()) - a.z()) > 8) b.push(new Tasks.GoHome(b), "home first"); }
                case 1 -> {
                    int left = 0;
                    for (int s = 0; s < 36; s++) if (!a.bag().get(s).empty() && !a.bag().get(s).building) left++;
                    if (left > 0) {
                        if (++stows > 4) return fail("no room in the chests for my things");
                        for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(a.dimension()) && r.free > 0 && P.dist(r.pos, a.x(), a.y(), a.z()) < 40) { b.push(new Tasks.Deposit(b, "all", 0, null), "nothing is lost that way"); return R.RUN; }
                        if (b.bag.count("minecraft:chest") == 0) return fail("no chest with room at home");
                        int[] s = Tasks.spot(b);
                        if (s == null) { b.push(Tasks.stepAside(b), "room for a chest"); return R.RUN; }
                        b.push(new Tasks.Place(b, "minecraft:chest", s[0], s[1], s[2], true), "for my things");
                        return R.RUN;
                    }
                    phase = 2;
                }
                case 2 -> {
                    int need = (int) Math.ceil(a.health()) + 6;
                    if (b.bag.countBuilding() < need) { if (++digs > 2) return fail("not enough earth for a tower"); b.push(new Tasks.Gather(b, "minecraft:dirt", need - b.bag.countBuilding()).within(200), "for a high place"); return R.RUN; }
                    int[] f = Nav.feet(a, b.mem);
                    x = f[0]; y = f[1] + need; z = f[2];
                    phase = 3; since = b.tick;
                }
                case 3 -> {
                    note = "up to a high place";
                    if (!a.openSky() || b.tick - since > 1600) return fail("I cannot get up high here");
                    Nav.State s = Tasks.walk(b, out, new Goal.At(x, y, z), new Nav.Style().place(true));
                    if (s == Nav.State.ARRIVED) { b.nav.stop(); phase = 4; since = b.tick; b.leap = true; b.freshStart = b.tick; b.diary("Starving and nothing to eat anywhere, and nothing worth keeping on me. I start afresh from my bed."); }
                    if (s == Nav.State.FAILED) { b.nav.stop(); tries++; }
                }
                default -> {
                    note = "starting afresh";
                    out.look = true; out.yaw = 0; out.pitch = 30;
                    if (Math.abs(Head.wrap(a.yaw())) < 8) out.fwd = true;
                    if (b.tick - since > 200) { b.leap = false; return fail("still here"); }
                }
            }
            return R.RUN;
        }
        private int stows, digs;
    }
}
