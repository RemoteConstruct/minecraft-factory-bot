package factorybot.core;

import java.util.*;

/** Nether portals: building one and going through. */
public final class Gate {
    private Gate() {}
    static final Set<String> NETHER = Set.of("minecraft:nether_portal");
    static long find(Brain b) {
        long[] r = {Long.MIN_VALUE}; double[] d = {1e9};
        b.scanNear(i -> i.id.equals("minecraft:nether_portal"), 400, (p, q) -> { if (q < d[0]) { d[0] = q; r[0] = p; } });
        if (r[0] != Long.MIN_VALUE) return r[0];
        return b.portals.getOrDefault(b.me.dimension(), Long.MIN_VALUE);
    }
    /** Ten obsidian, cheap corners, and a spark. */
    static final class Make extends Task {
        private static final String OBS = "minecraft:obsidian", CORNER = "minecraft:cobblestone";
        private int[] at;
        private int i, tries, looks;
        private long lit;
        private boolean tidy, levelled;
        private int climbs;
        private int[] from;
        Make(Brain b) { super(b, "portal"); }
        private static final int[][] FRAME = {{0, 0, 0}, {1, 0, 1}, {2, 0, 1}, {3, 0, 0}, {0, 1, 1}, {3, 1, 1}, {0, 2, 1}, {3, 2, 1}, {0, 3, 1}, {3, 3, 1}, {0, 4, 0}, {3, 4, 0}, {1, 4, 1}, {2, 4, 1}};
        private int[] made; private boolean good;
        public void childDone(Task c, boolean ok) { if (c.name.equals("flatten")) good = ok; if (!ok) { tries++; note = c.note; } }
        public R tick(Out out) {
            if (tries > 8) return fail(note);
            if (find(b) != Long.MIN_VALUE) return done("there is a portal at " + P.str(find(b)));
            if (at == null && b.portals.containsKey("site " + b.me.dimension())) { long p = b.portals.get("site " + b.me.dimension()); at = new int[] {P.x(p), P.y(p), P.z(p)}; }
            int left = 0;
            for (int[] f : FRAME) if (f[2] == 1 && (at == null || !b.mem.info(at[0] + f[0], at[1] + f[1], at[2] + 1).id.equals(OBS))) left++;
            if (b.bag.count(OBS) < left) {
                int o = b.bag.count(OBS);
                { if (!Work.bring(b, Map.of(OBS, left), "for the portal")) b.push(Work.obtain(b, OBS, left - o), "for the portal"); tries++; return R.RUN; }
            }
            if (made != null && good && at == null) { at = made; b.portals.put("site " + b.me.dimension(), P.pack(at[0], at[1], at[2])); b.save(); }
            if (at == null) {
                for (Map.Entry<String, Integer> e : Map.of(CORNER, 4, "minecraft:flint_and_steel", 1).entrySet()) if (b.bag.count(e.getKey()) < e.getValue()) { tries++; if (!Work.bring(b, Map.of(e.getKey(), e.getValue()), "for the portal")) b.push(Work.obtain(b, e.getKey(), e.getValue()), "for the portal"); return R.RUN; }
                if (b.home != null && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) > 40 && looks == 0) { looks++; b.push(new Tasks.GoHome(b), "the portal goes near home"); return R.RUN; }
                int[] f = b.home != null && b.home.dim().equals(b.me.dimension()) ? new int[] {P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())} : Nav.feet(b.me, b.mem);
                at = Site.find(b.mem, 4, 5, 3, f, b.stations);
                if (at != null) { b.portals.put("site " + b.me.dimension(), P.pack(at[0], at[1], at[2])); b.save(); }
                if (at == null && looks >= 2 && !levelled) {
                    // hills all round: then a place is made for it
                    levelled = true;
                    int[] q = Site.leastWork(b, 4, 5, 3, f, 600, Set.of());
                    if (q != null) { made = new int[] {q[0], q[1], q[2]}; good = false; b.event("note", "no flat place for the portal, making one at " + q[0] + " " + q[1] + " " + q[2]); b.push(new Flatten(b, new int[] {q[0], q[2], q[0] + 3, q[2] + 2, q[1]}).wide(5).within(600), "a place for the portal"); return R.RUN; }
                }
                if (at == null) { if (++looks > 4) return fail("no flat clear place for a portal near home"); b.push(new Tasks.Survey(b, null, 4), "a place for the portal"); return R.RUN; }
                return R.RUN;
            }
            if (from == null) from = Nav.feet(b.me, b.mem);
            while (i < FRAME.length) {
                int x = at[0] + FRAME[i][0], y = at[1] + FRAME[i][1], z = at[2] + 1;
                Cells.Info c = b.mem.info(x, y, z);
                if (c.id.equals(FRAME[i][2] == 1 ? OBS : CORNER)) { i++; continue; }
                int[] here = Nav.feet(b.me, b.mem);
                if (i >= 10 && (here[0] != at[0] + 1 || here[1] < at[1] + 3 || here[2] != at[2] + 2) && climbs < 3) {
                    // the top row is laid from a little pillar in front of the frame, never from inside it
                    if (b.bag.countBuilding() < 9) { if (++tries > 6) return fail("no blocks to climb on"); b.push(Work.obtain(b, CORNER, 12), "steps for the portal"); return R.RUN; }
                    Nav.State s = Tasks.walk(b, out, new Goal.At(at[0] + 1, at[1] + 3, at[2] + 2), new Nav.Style().place(true));
                    if (s == Nav.State.FAILED) climbs++;
                    if (s != Nav.State.MOVING) b.nav.stop();
                    return R.RUN;
                }
                b.push(new Tasks.Place(b, FRAME[i][2] == 1 ? OBS : CORNER, x, y, z, false), "portal frame");
                return R.RUN;
            }
            if (!tidy) { tidy = true; b.push(new Work.StepsDown(b, at[0] + 1, at[1], at[2] + 1, from), "clearing up"); return R.RUN; }
            for (int dx = 1; dx <= 2; dx++) for (int dy = 1; dy <= 3; dy++) if (b.mem.info(at[0] + dx, at[1] + dy, at[2] + 1).height > 0) { b.push(new Tasks.Mine(b, at[0] + dx, at[1] + dy, at[2] + 1), "clearing the inside"); return R.RUN; }
            if (lit == 0 || b.tick - lit > 60) {
                if (lit != 0) tries += 2;
                lit = b.tick;
                b.push(new Work.UseOn(b, "minecraft:flint_and_steel", at[0] + 1, at[1], at[2] + 1, "up", 1), "lighting it");
                return R.RUN;
            }
            out.lookAt(b.me, at[0] + 2, at[1] + 1.5, at[2] + 1.5);
            return R.RUN;
        }
    }
    /** First thing in the Nether: down into the rock beside the portal. Ghasts and floating things do not see through netherrack. */
    static final class Cover extends Task {
        private int tries, x, y, z;
        private boolean dug;
        private int[] d;
        Cover(Brain b) { super(b, "cover"); note = "under the ground, out of sight"; }
        public void childDone(Task c, boolean good) { if (c instanceof Stairs && !good) dug = b.me.y() < y - 2.5; }
        /** The side where the next steps down are all rock, and no lava anywhere near them. */
        private int[] side() {
            int[] f = Nav.feet(b.me, b.mem), best = null; double bs = 3;
            for (int[] q : Avatar.FACE) {
                if (q[1] != 0) continue;
                double s = 0;
                for (int k = 1; k <= 7; k++) for (int h = 0; h <= 1; h++) {
                    int a = f[0] + q[0] * k, c = f[2] + q[2] * k, g = f[1] - k + h;
                    Cells.Info i = b.mem.info(a, g, c);
                    if (!b.mem.known(a, g, c)) s += 0.6;
                    else if (i.is(Cells.LAVA) || i.id.endsWith("obsidian")) s -= 50;
                    else if (i.is(Cells.FULL)) s += 1;
                    else s -= 1;
                }
                if (s > bs) { bs = s; best = q; }
            }
            return best;
        }
        public R tick(Out out) {
            b.covering = b.tick;
            if (dug || b.me.y() < y - 5 && d != null) {
                // shut behind me: a block in the way I came
                if (tries < 90 && d != null) { tries = 90; int a = x + d[0], c = z + d[2]; if (b.mem.info(a, y, c).height <= 0 && b.bag.countBuilding() > 0) { b.push(new Tasks.Place(b, "minecraft:cobblestone", a, y, c, false).within(8), "shut behind me"); return R.RUN; } }
                return done("under the ground");
            }
            if (++tries > 4) return done("no good ground to dig in here");
            d = side();
            int[] f = Nav.feet(b.me, b.mem);
            x = f[0]; y = f[1]; z = f[2];
            if (d == null) { b.push(new Tasks.Goto(b, x + (tries % 2 == 0 ? 5 : -5), null, z + (tries > 2 ? 5 : -5), 2).within(12), "better ground"); return R.RUN; }
            dug = true;
            b.push(new Stairs(b, d[0], d[2], y - 7, 7, null).within(40), "down into the rock");
            return R.RUN;
        }
    }
    /** My old outfits lie near the portal over there. With nothing on me there is nothing to lose: in, take them, dress, and only stay when well dressed. */
    /** No shield on the arm or in the bag, and the makings of one at hand. */
    static boolean noShield(Brain b) {
        if (b.threats.shielded() || b.bag.count("minecraft:shield") > 0 || b.recipes == null) return false;
        Map<String, Integer> my = b.atHand(); int wood = 0, iron = my.getOrDefault("minecraft:iron_ingot", 0) + my.getOrDefault("minecraft:iron_nugget", 0) / 9;
        for (var e : my.entrySet()) wood += Names.isLog(e.getKey()) ? 4 * e.getValue() : e.getKey().endsWith("_planks") ? e.getValue() : 0;
        return my.getOrDefault("minecraft:shield", 0) > 0 || iron > 0 && wood >= 6;
    }
    static final class Raid extends Task {
        private int phase, went;
        private boolean ready, hard, fed, guarded; private int kit;
        Raid(Brain b) { super(b, "raid"); note = "my things on the other side"; }
        /** Take along what lies in the chests at the door; and where it was lava or a fight, blocks to build with and something to hit with, come what may. */
        Raid ready(boolean hard) { ready = true; this.hard = hard; return this; }
        private boolean barred;
        public void childDone(Task c, boolean good) { if (phase == 0 && !good && c instanceof Tasks.Recover) barred = true; }
        private boolean pack() {
            String here = b.me.dimension();
            if (kit == 0) {
                kit = 1;
                Map<String, Integer> l = new LinkedHashMap<>();
                String[][] sorts = {{"diamond_sword", "iron_sword", "stone_sword"}, {"shield"}, {"diamond_chestplate", "iron_chestplate", "chainmail_chestplate", "golden_chestplate", "leather_chestplate"}, {"diamond_leggings", "iron_leggings", "chainmail_leggings", "golden_leggings", "leather_leggings"}, {"golden_helmet", "diamond_helmet", "iron_helmet", "chainmail_helmet", "leather_helmet"}, {"diamond_boots", "iron_boots", "chainmail_boots", "golden_boots", "leather_boots"}, {"iron_pickaxe", "stone_pickaxe", "diamond_pickaxe"}, {"bread", "cooked_beef", "cooked_porkchop", "cooked_mutton", "cooked_chicken", "cooked_cod"}, {"cobblestone", "cobbled_deepslate", "dirt"}};
                for (String[] g : sorts) for (String q : g) {
                    String id = "minecraft:" + q; int n = g[0].equals("bread") ? 8 : g[0].equals("cobblestone") ? 48 : 1;
                    if (b.bag.count(id) >= n) break;
                    int near = 0; for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(here) && P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) < 48) near += r.items.getOrDefault(id, 0);
                    if (near >= (n > 8 ? 16 : 1)) { l.put(id, Math.min(n, near)); break; }
                }
                if (!l.isEmpty()) { b.push(new Tasks.Fetch(b, l).within(150), "for the way back there"); return true; }
            }
            if (kit == 1) { kit = 2; Task w = Work.wear(b, true); if (w != null) { b.push(w, "putting it on"); return true; } }
            // without a tool and some blocks there is no way through the rock and none across the lava
            if (kit == 2) { kit = 3; if (b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 20) == 0 && b.recipes != null) { b.push(Work.obtain(b, "minecraft:stone_pickaxe", 1).within(240), "a tool for the way"); return true; } }
            // it does not heal over there without something to eat
            if (kit == 3 && !fed) { fed = true; Map<String, Integer> my = b.atHand(); if (b.bag.count(i -> i.nutrition > 0) < 3 && my.getOrDefault("minecraft:wheat", 0) + 9 * my.getOrDefault("minecraft:hay_block", 0) >= 6 && b.recipes != null) { b.push(Work.obtain(b, "minecraft:bread", Math.min(6, (my.getOrDefault("minecraft:wheat", 0) + 9 * my.getOrDefault("minecraft:hay_block", 0)) / 3)).within(240), "food for over there"); return true; } }
            if (kit == 3) { kit = 4; if (hard && b.bag.weapon().empty() && b.recipes != null) { b.push(Work.obtain(b, "minecraft:stone_sword", 1).within(200), "not there with bare hands"); return true; } }
            // most of what kills over there throws or shoots, and one ingot and a few planks stop that
            if (kit == 4 && !guarded) { guarded = true; if (noShield(b)) { b.push(Work.obtain(b, "minecraft:shield", 1).within(200), "a shield against what they throw"); return true; } if (b.bag.count("minecraft:shield") > 0) { Task w = Work.wear(b, true); if (w != null) { b.push(w, "putting it on"); return true; } } }
            if (kit == 4) { kit = 5; boolean room = b.plan.on && Haven.spot(b) == Long.MIN_VALUE && b.tick > b.havenAt; if (room && !Haven.hasDoor(b) && b.recipes != null) b.push(Work.obtain(b, "minecraft:oak_door", 1).within(120), "a door for the safe room"); int n = room ? Haven.NEED + 8 : hard ? 32 : 12; if ((room ? b.bag.count("minecraft:cobblestone") : b.bag.countBuilding()) < n) { b.push(room ? Work.obtain(b, "minecraft:cobblestone", n).within(240) : new Tasks.Gather(b, "minecraft:cobblestone", n).within(240), "blocks to build with over there"); return true; } }
            return false;
        }
        /** The nearest of my graves in the Nether that is worth it, close enough to where the portal comes out. */
        static Brain.Grave next(Brain b) {
            Brain.Grave r = null; double bd = 90;
            Long g = b.portals.get("minecraft:the_nether");
            boolean there = b.me.dimension().equals("minecraft:the_nether");
            for (Brain.Grave q : b.graves) if (q.dim.equals("minecraft:the_nether") && q.goes < 3 && (there || g != null)) { double d = there ? P.dist(q.at, b.me.x(), b.me.y(), b.me.z()) : P.dist(q.at, P.x(g), P.y(g), P.z(g)); if (d < bd) { bd = d; r = q; } }
            return r;
        }
        public R tick(Out out) {
            boolean there = b.me.dimension().equals("minecraft:the_nether");
            if (phase == 0 && ready && !there && barred) return fail("something still stands at the portal");
            if (phase == 0 && ready && !there && next(b) == null) return done("I have it already");
            if (phase == 0 && ready && !there && pack()) return R.RUN;
            if (phase == 0) { phase = 1; if (!there) { Go g = new Go(b, "minecraft:the_nether"); g.bare = true; b.push(g.within(300), ready ? "back to my things" : "nothing to lose"); return R.RUN; } }
            if (!there) return went > 0 ? done("back with it") : fail("I did not get there");
            if (phase == 1) {
                Task w = Work.wear(b, true);
                if (w != null && went > 0 && b.tick % 200 < 20) { b.push(w, "putting it on"); return R.RUN; }
                Brain.Grave g = went < 5 && b.me.health() > 7 && b.bag.free() > 2 ? next(b) : null;
                if (g != null) { went++; b.push(new Tasks.Recover(b, g).within(ready ? 400 : 160), "one of my outfits"); return R.RUN; }
                phase = 2;
                if (w != null) { b.push(w, "putting it on"); return R.RUN; }
            }
            if (b.me.armor() >= 12 && b.me.health() > 13) return done("dressed again");
            if (phase == 2) { phase = 3; b.push(new Go(b, "minecraft:overworld").within(300), "home with it"); return R.RUN; }
            return fail("I cannot find back");
        }
    }
    /** Walk into a portal and wait until the world changes. */
    public static final class Go extends Task {
        private final String to;
        private int tries, legs, kit, stepOut; private long outOf, inFrom, stoodIn = -99;
        private long gate = Long.MIN_VALUE, since, arrived;
        private boolean bricked; private double lookYaw; private long outAt; private boolean near, covered, retraced, meal, hunted, spare, built, stones; private long rested;
        boolean bare;
        /** Not a trip but a way out: called off as soon as nothing threatens any more, and what I was at over there does not go on over here. */
        private boolean out, calm; private long hurtAt; private float was = 99;
        /** Just come through, and no stone laid yet. */
        boolean fresh() { return !bricked && !out && b.me.dimension().equals(to) && (arrived == 0 || b.tick - arrived < 60); }
        Go flee(boolean calm) { out = true; this.calm = calm; hurtAt = b.tick; return this; }
        public Go(Brain b, String to) { super(b, "travel"); this.to = to; note = "to " + to; }
        public void childDone(Task c, boolean good) { if (!good) tries++; }
        private boolean shut(int x, int y, int z) { return b.mem.known(x, y, z) && (b.mem.info(x, y, z).height >= 0.9 || b.mem.info(x, y + 1, z).height >= 0.9); }
        /** In front of it or behind it, never beside the frame: from there it cannot be walked into. */
        private Goal front(int x, int y, int z) {
            // round it stands my room: through its door, the back is walled up
            long room = b.me.dimension().equals("minecraft:the_nether") ? Haven.spot(b) : Long.MIN_VALUE;
            if (room != Long.MIN_VALUE && tries < 3) return new Goal.At(P.x(room), P.y(room), P.z(room));
            if (tries > 2) { // any side of it, but on its floor or one above: from the cellar below there is no getting in
                List<Goal> l = new ArrayList<>(); double r = 1.8 + tries * 0.4;
                for (int a = -3; a <= 3; a++) for (int c = -3; c <= 3; c++) if (a * a + c * c <= r * r) for (int h = 0; h <= 1; h++) l.add(new Goal.At(x + a, y + h, z + c));
                return new Goal.Any(l);
            }
            boolean alongX = false;
            for (int d = -1; d <= 1; d += 2) { String i = b.mem.info(x + d, y, z).id; if (i.endsWith("nether_portal") || i.endsWith("obsidian")) alongX = true; }
            int ax = alongX ? 0 : 1, az = alongX ? 1 : 0;
            boolean one = shut(x + ax, y, z + az), two = shut(x - ax, y, z - az);
            if (one != two) return new Goal.Near(one ? x - ax : x + ax, y, one ? z - az : z + az, 0.9);
            return new Goal.Any(List.of(new Goal.Near(x + ax, y, z + az, 1.2), new Goal.Near(x - ax, y, z - az, 1.2)));
        }
        public R tick(Out out) {
            if (this.out && b.me.dimension().equals(to)) b.dropTo = "plan";
            if (this.out && calm && !b.me.dimension().equals(to)) {
                float h = (float) b.me.health(); if (h < was - 0.01f || b.me.onFire() || b.me.inLava()) hurtAt = b.tick; was = h;
                boolean quiet = b.tick - hurtAt > 100 && !b.threats.busy() && b.threats.nearest() > 14;
                if (quiet && h >= 9 && (h >= 14 || b.hands.canHeal()) && !b.mem.info(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z())).is(Cells.PORTAL)) { b.nav.stop(); return done("nothing is after me any more, on with it"); }
            }
            if (b.me.dimension().equals(to)) {
                if (arrived == 0) { arrived = b.tick; lookYaw = b.me.yaw(); b.nav.stop(); b.portals.put(to, P.pack(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z()))); b.save(); b.diary("Went through the portal to " + to); }
                if (to.equals("minecraft:the_nether")) {
                    long home = Haven.spot(b);
                    // behind walls and a door: out of the portal, look, get well, and only then out
                    if (home != Long.MIN_VALUE) {
                        if (Math.hypot(P.x(home) + 0.5 - b.me.x(), P.z(home) + 0.5 - b.me.z()) > 0.6 && b.tick - arrived < 160) { Nav.State s = Tasks.walk(b, out, new Goal.At(P.x(home), P.y(home), P.z(home)), new Nav.Style()); if (s == Nav.State.FAILED) { b.nav.stop(); b.portals.remove(Haven.key()); b.save(); } return R.RUN; }
                        b.nav.stop();
                        if (b.me.health() < 17 && b.tick - arrived < 1200 && (b.me.food() >= 18 || b.hands.hasFood(false)) && b.threats.nearest() > 1.8) { note = "getting well in the safe room"; if (b.me.food() < 20 && b.hands.hasFood(false)) b.hands.eat(out, false); else b.lookAround(out); return R.RUN; }
                        return done("arrived in " + to);
                    }
                    // they are here already: not one step out before there is something between us
                    if (!bricked && b.tick - arrived < 60) { if (Haven.besieged(b)) { bricked = true; b.push(new Haven.Front(b).within(100), "somebody waits here already"); return R.RUN; } if (b.tick - arrived < 36) { b.nav.stop(); out.look = true; out.yaw = lookYaw + (b.tick - arrived < 4 ? 0 : b.tick - arrived < 14 ? 100 : b.tick - arrived < 26 ? 200 : 290); out.pitch = 5; return R.RUN; } }
                    if (bricked && !built && Haven.spot(b) == Long.MIN_VALUE) {
                        if (outAt == 0) outAt = b.tick;
                        if (Haven.anyway(b)) { built = true; b.push(new Haven(b).under().within(240), "a safe room, they are still here"); return R.RUN; }
                        if (b.tick - outAt < 300 && b.me.health() > 6 && b.bag.count("minecraft:cobblestone") >= Haven.NEED - 12 && Haven.hasDoor(b)) { b.lookAround(out); return R.RUN; }
                    }
                    if (!built && b.tick - arrived > 20 && Haven.wanted(b)) { built = true; b.push(new Haven(b).within(240), "a safe room first"); return R.RUN; }
                }
                if (to.equals("minecraft:the_nether") && !bare && !covered && b.tick - arrived > 6) { covered = true; if (b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 20) > 0) { b.push(new Cover(b).within(120), "out of sight of the ghasts"); return R.RUN; } }
                if (covered) { b.nav.stop(); return done("arrived in " + to); }
                // look before stepping out
                if (b.tick - arrived < 40) { b.lookAround(out); return R.RUN; }
                if (b.tick - arrived < 200 && b.mem.info(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z())).is(Cells.PORTAL)) {
                    Nav.State s = Tasks.walk(b, out, new Goal.Away(new double[][] {{P.x(b.portals.get(to)) + 0.5, P.z(b.portals.get(to)) + 0.5}}, 3), new Nav.Style());
                    if (s != Nav.State.MOVING) { b.nav.stop(); return done("arrived in " + to); }
                    return R.RUN;
                }
                b.nav.stop();
                return done("arrived in " + to);
            }
            // the way I came is open, whatever the search makes of it: back along it to where I stepped out
            if (tries >= 1 && !retraced && to.equals("minecraft:overworld") && b.me.onGround() && b.me.menu() == null) {
                List<Long> r = b.route(); Long g = b.portals.get(b.me.dimension());
                if (r.size() > 5 && g != null && P.dist(r.get(0), P.x(g), P.y(g), P.z(g)) < 14 && P.dist(g, b.me.x(), b.me.y(), b.me.z()) > 10) {
                    retraced = true; tries = 0; gate = Long.MIN_VALUE; near = false; b.nav.stop(); b.nav.hopeless = 0;
                    Collections.reverse(r); b.log("travel: back the way I came, " + r.size() + " marks");
                    b.grant(9000); b.push(new Tasks.WayBack(b, r).within(600), "back the way I came"); return R.RUN;
                }
            }
            if (tries > 4) return fail("I cannot get through the portal");
            if (!bare && to.equals("minecraft:the_nether") && b.plan.on && b.plan.finished.contains("armor") && b.me.armor() < 10) return fail("not into the Nether without armour, iron first");
            if (!bare && kit < 4 && to.equals("minecraft:the_nether") && b.plan.on && b.recipes != null && b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) < 150) {
                // over there grows no wood: a pickaxe that lasts, and what the next one is made of
                int k = kit++, life = 0; for (ItemView i : b.me.bag()) if (i.kind.equals("pickaxe") && !i.cheap() && !i.spent()) life += i.left();
                if (k == 0 && life < 380) { /* two of them: one wears out over there in a few minutes, and there is no stone for the next */ b.push(Work.obtain(b, "minecraft:iron_pickaxe", b.bag.count("minecraft:iron_pickaxe") + 1).within(500), "a good pickaxe for the other side"); return R.RUN; }
                if (k == 3 && noShield(b)) { b.push(Work.obtain(b, "minecraft:shield", 1).within(200), "a shield for the other side"); return R.RUN; }
                if (k == 1 && b.bag.count("minecraft:stick") < 8) { b.push(Work.obtain(b, "minecraft:stick", 12).within(300), "handles for over there"); return R.RUN; }
                if (k == 2 && b.bag.count("minecraft:crafting_table") == 0) { b.push(Work.obtain(b, "minecraft:crafting_table", 1).within(300), "a table for over there"); return R.RUN; }
            }
            // stone and a door for the room round the portal over there, once
            if (!stones && !this.out && to.equals("minecraft:the_nether") && b.plan.on && b.recipes != null && b.home != null && b.home.dim().equals(b.me.dimension()) && Haven.spot(b) == Long.MIN_VALUE && b.tick > b.havenAt) {
                stones = true;
if (b.bag.count("minecraft:cobblestone") < Haven.NEED && !Work.bring(b, Map.of("minecraft:cobblestone", Haven.NEED + 12), "stone for a safe room over there")) b.push(Work.obtain(b, "minecraft:cobblestone", Haven.NEED + 12).within(300), "stone for a safe room over there");
                if (!Haven.hasDoor(b)) b.push(Work.obtain(b, "minecraft:oak_door", 1).within(200), "a door for the safe room");
                return R.RUN;
            }
            // one shield on the arm is enough: the spare one stays in a chest at home, not in a slot over there
            if (!spare && !this.out && !bare && to.equals("minecraft:the_nether") && b.home != null && b.home.dim().equals(b.me.dimension())) {
                spare = true; int n = b.bag.count("minecraft:shield");
                if (n > 0 && b.threats.shielded() && b.me.bag().get(40).left() > 60 && b.chests.room(List.of("minecraft:shield"), b.me.dimension(), b.me.x(), b.me.y(), b.me.z(), 40, Set.of()) != null) { b.push(new Tasks.Deposit(b, "minecraft:shield", n, null).within(120), "the spare shield stays here"); return R.RUN; }
            }
            // hurt or hungry nobody goes through there: it does not get better on the other side
            if (to.equals("minecraft:the_nether") && !this.out && (b.me.health() < 16 || b.me.food() < 16) && !b.threats.busy() && (rested == 0 || b.tick - rested < 1600)) {
                if (rested == 0) { rested = b.tick; b.log("travel: " + Math.round(b.me.health()) + " hearts halves and " + b.me.food() + " food, not through there yet"); }
                boolean food = b.hands.hasFood(false);
                if (!food && !meal && b.recipes != null && b.home != null && b.home.dim().equals(b.me.dimension())) { meal = true; b.push(Work.obtain(b, "minecraft:bread", 8).within(400), "something to eat before I go"); return R.RUN; }
                if (food || b.me.food() >= 18) { note = "getting well before I go through"; b.nav.stop(); if (food && b.me.food() < 19) b.hands.eat(out, false); return R.RUN; }
                // with next to no health and nothing to eat it is not a trip but a second death
                if (!bare && b.me.health() < 10) {
                    if (!hunted && b.recipes != null) { hunted = true; rested = b.tick; b.push(new Work.Food(b, 4).within(500), "something to eat before I go"); return R.RUN; }
                    return fail("too hurt to go through there, and nothing to eat");
                }
            }
            if (gate == Long.MIN_VALUE) {
                gate = find(b);
                if (gate == Long.MIN_VALUE) {
                    if (b.me.dimension().equals("minecraft:overworld") && b.home != null) { if (++legs > 2) return fail("I know no portal"); b.push(new Make(b), "a way to the Nether"); return R.RUN; }
                    if (++legs > 4) return fail("I know no portal here");
                    b.push(new Tasks.Survey(b, i -> i.id.equals("minecraft:nether_portal"), 4), "looking for the portal");
                    return R.RUN;
                }
                near = false; b.nav.stop(); at(gate);
            }
            int x = P.x(gate), y = P.y(gate), z = P.z(gate);
            while (b.mem.info(x, y - 1, z).id.equals("minecraft:nether_portal")) y--;
            Cells.Info here = b.mem.info(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z()));
            if (b.tick < outOf) {
                if (!here.id.equals("minecraft:nether_portal") && b.tick > outOf - 45) { outOf = 0; b.nav.stop(); return R.RUN; }
                Nav.State s = Tasks.walk(b, out, new Goal.Away(new double[][] {{x + 0.5, z + 0.5}}, 2.2), new Nav.Style());
                if (s != Nav.State.MOVING && s != Nav.State.ARRIVED) { double ox = b.me.x() - x - 0.5, oz = b.me.z() - z - 0.5; boolean ax = b.mem.info(x + 1, y, z).is(Cells.PORTAL) || b.mem.info(x - 1, y, z).is(Cells.PORTAL); out.move(b.me, ax ? 0 : ox >= 0 ? 1 : -1, ax ? oz >= 0 ? 1 : -1 : 0); }
                return R.RUN;
            }
            if (here.id.equals("minecraft:nether_portal")) { // stand still, it takes four seconds
                if (since == 0) since = b.tick;
                // only just come through it: it takes nobody back before he has been out of it once
                if (b.tick - stoodIn > 3) inFrom = b.tick;
                stoodIn = b.tick;
                if (b.tick - inFrom > 130 && stepOut < 4) { stepOut++; since = 0; near = false; b.log("travel: this portal does not take me, out of it and in again"); outOf = b.tick + 60; }
                if (b.tick - since > 300) { since = 0; tries++; gate = Long.MIN_VALUE; }
                return R.RUN;
            }
            if (!near) {
                Nav.State s = Tasks.walk(b, out, front(x, y, z), Tasks.travel(b));
                if (s == Nav.State.ARRIVED) { near = true; since = b.tick; b.nav.stop(); }
                if (s == Nav.State.FAILED) { b.log("travel: no way to the portal at " + x + " " + y + " " + z + ": " + b.nav.why); b.nav.stop(); tries++; gate = Long.MIN_VALUE; }
                return R.RUN;
            }
            // down to the lowest portal block, then straight in
            while (b.mem.info(x, y - 1, z).id.equals("minecraft:nether_portal")) y--;
            out.lookAt(b.me, x + 0.5, y + 1.4, z + 0.5);
            double dx = x + 0.5 - b.me.x(), dz = z + 0.5 - b.me.z();
            if (Math.hypot(dx, dz) < 2.6) b.entering = b.tick;
            out.move(b.me, dx, dz);
            if (b.me.bumped() || b.me.onGround() && b.me.y() < y - 0.4 && Math.hypot(dx, dz) < 1.9) out.jump = true;
            if (b.tick - since > 80 && b.tick % 40 == 0) { StringBuilder q = new StringBuilder("travel: bumped " + b.me.bumped() + " ground " + b.me.onGround() + " here"); for (int d = -2; d <= 2; d++) for (int h = -1; h <= 2; h++) q.append(' ').append(Names.path(b.mem.info(Math.abs(dz) > Math.abs(dx) ? x : x + d, y + h, Math.abs(dz) > Math.abs(dx) ? z + d : z).id)); b.log(q.toString()); }
            // something grown or put in the way
            if (b.tick - since > 60) for (int h = 0; h <= 1; h++) { int fx = P.floor(b.me.x() + Math.signum(dx) * (Math.abs(dx) > 0.4 ? 0.7 : 0)), fz = P.floor(b.me.z() + Math.signum(dz) * (Math.abs(dz) > 0.4 ? 0.7 : 0)), fy = b.me.footY() + h; Cells.Info i = b.mem.info(fx, fy, fz); if (i.height > 0 && i.breakable() && !i.id.endsWith("obsidian") && Names.natural(i.id)) { b.hands.mine(out, fx, fy, fz); return R.RUN; } }
            if (b.tick - since > 160) { b.log("travel: at " + b.me.x() + " " + b.me.y() + " " + b.me.z() + " and not into the portal at " + x + " " + y + " " + z); near = false; since = 0; tries++; gate = Long.MIN_VALUE; }
            return R.RUN;
        }
    }
}
