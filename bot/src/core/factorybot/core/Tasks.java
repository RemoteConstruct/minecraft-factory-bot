package factorybot.core;

import java.util.*;
import java.util.function.Predicate;

/** All the jobs the bot knows. */
public final class Tasks {
    private Tasks() {}

    static Nav.State walk(Brain b, Out out, Goal g, Nav.Style s) {
        if (!s.flee && !s.underground && b.tick % 10 == 0 && b.wayBack(g)) { b.push(new WayBack(b), "back up the way I came"); return Nav.State.MOVING; }
        if (!s.flee && !s.underground && b.tick % 20 == 0) {
            double[] t = g instanceof Goal.Column c ? new double[] {c.gx() + 0.5, c.gz() + 0.5} : g instanceof Goal.Near n ? new double[] {n.gx() + 0.5, n.gz() + 0.5} : null;
            if (t != null && Sail.worth(b, t[0], t[1])) { b.nav.stop(); b.push(new Sail(b, t[0], t[1], null).within(420), "that is a long way over water"); return Nav.State.MOVING; }
        }
        if (!s.flee && !s.underground && !s.brief) { Rift.Ring r = b.rift.shortcut(g); if (r != null) { b.nav.stop(); b.push(new Rift.Through(b, r).within(420), "the gateway is much shorter"); return Nav.State.MOVING; } }
        // on his building site: no standing place inside a machine from which there is no way out again, as long as there is another
        if (!s.flee && !s.underground && !(g instanceof Goal.Away) && b.onSite(P.floor(b.me.x()), P.floor(b.me.z())) && !g.equals(b.shutIn) && Goal.Open.out(b.mem, P.floor(b.me.x()), P.floor(b.me.y() + 0.01), P.floor(b.me.z()))) {
            b.nav.go(new Goal.Open(g, b.mem), s); Nav.State r = b.nav.tick(out);
            if (r == Nav.State.FAILED) { b.shutIn = g; b.nav.stop(); return Nav.State.MOVING; }
            return r;
        }
        b.nav.go(g, s);
        return b.nav.tick(out);
    }
    /** Down in the rock what I have not seen is rock too: with that the search gets through to a place near by. */
    static Nav.Style through(Brain b, int tries) { boolean rock = tries % 2 == 1 && !b.me.openSky() && b.cfg.travelDig; return travel(b).under(rock); }
    static boolean stairsFit(Brain b, int x, int y, int z) { return Descend.fits(b, x, y, z); }
    static Nav.Style travel(Brain b) { return new Nav.Style().dig(b.cfg.travelDig).place(b.cfg.travelPlace); }

    // ---------------------------------------------------------------- going places

    /** Out of the mine through our own tunnel. */
    static final class WayBack extends Task {
        private final List<Long> way;
        private final boolean down;
        private int i, bad, naps, digs;
        private boolean waiting;
        public boolean patient() { return waiting; }
        private int soaked, dry = -1;
        private long last;
        private long since = b.tick;
        private Nav.Style wayRound() { Nav.Style s = travel(b).dig(true).place(true); s.dry = true; return s; }
        /** Far down still: the bed I sleep in is where I wake up after dying, and that must not be down here. On up my own stairs first. */
        private boolean low(Brain b) { return i > 9 && P.y(way.get(0)) - b.me.y() > 9; }
        WayBack(Brain b) { super(b, "way_back"); way = new ArrayList<>(b.crumbs); i = way.size() - 1; down = false; b.keepMine(); }
        /** Down again to where the last dig ended. */
        WayBack(Brain b, List<Long> mine) { super(b, "way_down"); way = new ArrayList<>(mine); Collections.reverse(way); i = way.size() - 1; down = true; }
        public void pause() { b.nav.stop(); }
        public R tick(Out out) {
            Avatar a = b.me;
            long t = a.dayTime();
            if (!down && t > 12700 && t < 22900 && !a.openSky() && Surface.deep(b) && !b.nightWork() && (waiting && !low(b) || i > 3 && !low(b))) {
                // nobody walks out of a safe mine into the dark
                waiting = true;
                b.nav.stop();
                if (naps < 2 && b.maySleep() && b.tick > b.stayUp && b.threats.nearest() > 10 && b.bag.count(q -> q.id.endsWith("_bed")) > 0) { naps++; b.push(new Sleep(b).here(), "night up there"); return R.RUN; }
                if (digs < 1 && t < 21000 && b.cfg.nightMine && b.bag.free() > 3 && b.bag.count(q -> q.kind.equals("pickaxe") && q.left() > 40) > 0) { digs++; Gather g = Gather.night(b); g.deadline = b.tick + (22600 - t); b.push(g, "night up there"); return R.RUN; }
                note = "waiting for light"; if (deadline != Long.MAX_VALUE) b.grant(1); b.rest(out);
                return R.RUN;
            }
            if (waiting) { waiting = false; if (!b.crumbs.isEmpty()) { way.clear(); way.addAll(b.crumbs); i = way.size() - 1; } }
            if (way.isEmpty() || !down && a.openSky() && P.y(way.get(0)) - a.y() < 3 && !b.inPit()) return done("up again");
            // our own two blocks in the stairs
            for (Iterator<Long> it = b.plugs.iterator(); it.hasNext(); ) {
                long p = it.next();
                if (P.dist(p, a.x(), a.eyeY(), a.z()) > 4.3 || !b.mem.known(P.x(p), P.y(p), P.z(p))) continue;
                it.remove();
                if (b.mem.info(P.x(p), P.y(p), P.z(p)).height > 0) { b.nav.stop(); b.push(new Mine(b, P.x(p), P.y(p), P.z(p)), "opening the way"); return R.RUN; }
            }
            // under water twice in the same place is enough: a dry way round it, dug if need be
            if (b.gaspTick > since) { since = b.tick; if (++soaked >= 2) dry = Math.max(0, i - 14); }
            // or right away when the water ahead is longer than one breath should last
            if (dry < 0 && b.tick % 20 == 0) {
                int wet = 0, last = -1;
                for (int k = i - 1; k >= Math.max(0, i - 40); k--) {
                    long c = way.get(k);
                    if (PathSearch.wet(b.mem.info(P.x(c), P.y(c) + 1, P.z(c)))) { wet++; last = k; } else if (wet > 0 && last - k > 2) break;
                }
                if (wet >= 2) { dry = Math.max(0, last - 3); b.nav.stop(); b.log("way_back: the tunnel ahead is flooded, a dry way round it"); }
            }
            // the furthest spot along it that is close enough to walk to in one go
            for (int k = Math.max(0, i - 10); k < i; k++) if (P.dist(way.get(k), a.x(), a.y(), a.z()) < 5) { i = k; break; }
            int to = Math.max(0, i - 6);
            if (dry >= 0) { to = dry; while (to > 0 && b.mem.info(P.x(way.get(to)), P.y(way.get(to)), P.z(way.get(to))).is(Cells.WATER)) to--; }
            long p = way.get(to);
            note = to + " to go";
            if (to != 0) last = 0; else if (last == 0) last = b.tick;
            // the end of it: there, or not to be had by the way I came
            if (to == 0 && !down && (P.dist(p, a.x(), a.y(), a.z()) < 2.2 && a.onGround() || b.tick - last > 700)) { b.nav.stop(); if (!a.openSky()) { b.noClimb = b.tick + 1200; b.crumbs.clear(); } return done("up again"); }
            Nav.State s = walk(b, out, new Goal.Near(P.x(p), P.y(p), P.z(p), 1.5), dry >= 0 ? wayRound() : travel(b).dig(true).place(true));
            if (s == Nav.State.ARRIVED) { b.nav.stop(); dry = -1; soaked = 0; if (to == 0) { if (!down && a.hasSky() && !a.openSky()) { b.noClimb = b.tick + 1200; b.crumbs.clear(); } return done(down ? "back at the end of the mine" : "up again"); } i = to; }
            if (s == Nav.State.FAILED) { b.nav.stop(); if (++bad > 3) { if (down) { b.mine = null; b.lostWay(List.of(way.get(way.size() - 1))); } else b.noClimb = b.tick + 2400; return fail("the way is blocked"); } i = to; }
            return R.RUN;
        }
    }
    /** Water has the shaft: back up the stairs until it is dry, shut them below me, and a good piece aside before going down again. */
    static final class Dodge extends Task {
        private final int[] w;
        private int phase, tries;
        private long stand = Long.MIN_VALUE;
        private int[] way;
        Dodge(Brain b, int[] w) { super(b, "dodge"); this.w = w; note = "leaving a flooded shaft"; }
        public void pause() { b.nav.stop(); }
        public void childDone(Task c, boolean good) { if (!good && phase == 1) phase = tries++ < 2 ? 0 : 1; }
        public R tick(Out out) {
            if (phase == 0) {
                // the last place on my way that lies dry above the water
                stand = Long.MIN_VALUE;
                for (int k = b.crumbs.size() - 1 - tries * 3; k >= 0; k--) {
                    long c = b.crumbs.get(k);
                    if (P.y(c) < w[1] + 3 || PathSearch.wet(b.mem.info(P.x(c), P.y(c), P.z(c))) || PathSearch.wet(b.mem.info(P.x(c), P.y(c) + 1, P.z(c)))) continue;
                    stand = c; break;
                }
                b.zones.add(new Brain.Zone(w[0], w[1] + 1, w[2], b.me.dimension(), true, b.me.gameTime() + 72000));
                b.log("flooded: no more digging round " + w[0] + " " + w[2] + " below y " + (w[1] + 1));
                b.mine = null;
                if (stand == Long.MIN_VALUE) { phase = 3; b.push(new Surface(b), "out of the water"); return R.RUN; }
                phase = 1;
                b.push(new Goto(b, P.x(stand), P.y(stand), P.z(stand), 1).within(50), "up where it is dry");
                return R.RUN;
            }
            if (phase == 1) {
                phase = 2;
                int[] f = Nav.feet(b.me, b.mem);
                // away from the water: the side where nothing wet or hollow is known
                double best = -1e9;
                for (int[] d : Avatar.FACE) {
                    if (d[1] != 0) continue;
                    double s = 0;
                    for (int k = 1; k <= 22; k++) for (int h = -1; h <= 2; h++) { Cells.Info i = b.mem.info(f[0] + d[0] * k, f[1] + h, f[2] + d[2] * k); if (!b.mem.known(f[0] + d[0] * k, f[1] + h, f[2] + d[2] * k)) continue; if (i.is(Cells.WATER | Cells.LAVA)) s -= 8; else if (i.height <= 0) s -= 0.5; }
                    s += Math.hypot(f[0] + d[0] * 22 - w[0], f[2] + d[2] * 22 - w[2]);
                    if (s > best) { best = s; way = d; }
                }
                // two blocks in the stairs below me, so that nothing comes after me
                String brick = "";
                for (int s = 0; s < 36; s++) if (b.me.bag().get(s).building && b.me.bag().get(s).count > 3) brick = b.me.bag().get(s).id;
                if (!brick.isEmpty()) for (int k = b.crumbs.size() - 1; k >= 0; k--) {
                    long c = b.crumbs.get(k); double q = Math.hypot(P.x(c) + 0.5 - b.me.x(), P.z(c) + 0.5 - b.me.z());
                    if (P.y(c) >= f[1] || q < 1.4 || q > 3.4) continue;
                    for (int h = 1; h >= 0; h--) if (b.mem.info(P.x(c), P.y(c) + h, P.z(c)).height <= 0) b.push(new Place(b, brick, P.x(c), P.y(c) + h, P.z(c), false).within(8), "shutting the flooded stairs");
                    break;
                }
                return R.RUN;
            }
            if (phase == 2) { phase = 3; b.push(new Burrow(b, way[0], way[2], 22).within(70), "round the water"); return R.RUN; }
            return done("out of the flooded shaft");
        }
    }
    /** So many blocks straight on under ground. */
    static final class Burrow extends Task {
        private final int x, z;
        private final int[] f;
        private int bad;
        Burrow(Brain b, int dx, int dz, int n) { super(b, "burrow"); f = Nav.feet(b.me, b.mem); x = f[0] + dx * n; z = f[2] + dz * n; }
        public void pause() { b.nav.stop(); }
        public R tick(Out out) {
            Nav.Style s = new Nav.Style().dig(true).place(true).under(true);
            s.maxY = f[1]; // level: a step up would take the lid off my own hole
            if (Math.hypot(x - b.me.x(), z - b.me.z()) < 3) return done("far enough");
            int[] n = Nav.feet(b.me, b.mem);
            int dx = Integer.signum(x - n[0]), dz = Integer.signum(z - n[2]);
            if (b.nav.state != Nav.State.MOVING) { if (b.nav.state == Nav.State.FAILED && ++bad > 3) return done("as far as I get"); b.nav.stop(); b.nav.go(new Goal.Near(n[0] + dx * 7, f[1], n[2] + dz * 7, 2), s); }
            b.nav.tick(out);
            return R.RUN;
        }
    }
    /** Back to the last place under the open sky. */
    public static final class Surface extends Task {
        private int tries;
        private long aim;
        private boolean waits;
        public boolean patient() { return waits; }
        public Surface(Brain b) { super(b, "surface"); aim = b.skyPos; }
        static boolean deep(Brain b) { return b.skyPos != Long.MIN_VALUE && b.me.hasSky() && !b.me.openSky() && P.y(b.skyPos) - b.me.y() > 5; }
        // arriving somewhere that is still under the ground counts as a try too
        public void childDone(Task c, boolean good) { tries++; }
        public R tick(Out out) {
            if (b.me.openSky() && (tries > 5 || !b.me.onGround() || !b.inPit()) || !b.me.hasSky() || b.skyPos == Long.MIN_VALUE) return done("up in the open");
            // nobody with bare hands climbs out into the dark
            long now = b.me.dayTime();
            waits = now > 12600 && now < 23100 && !b.armed() && !b.me.openSky() && P.y(b.skyPos) - b.me.y() < 14 && b.me.food() > 2 && !b.me.inWater() && b.me.onGround();
            if (waits) { b.nav.stop(); note = "it is dark up there and I have nothing to fight with"; if (deadline != Long.MAX_VALUE) deadline++; b.rest(out); return R.RUN; }
            if (tries > 7) return fail("I cannot find a way up");
            int x = P.floor(b.me.x()), z = P.floor(b.me.z());
            // nothing to dig with: no path search makes sense of that. My own stairs if they are open, else new ones by hand, always on in one direction
            boolean bare = P.y(aim) - b.me.y() > 5 && b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent()) == 0;
            if (bare && tries < 6) {
                b.crumbsOfMine();
                if (tries == 0 && b.crumbs.size() > 3) b.push(new WayBack(b).within(300), "up");
                else if (tries == 0 || tries == 1 && b.crumbs.size() > 3) b.push(new Goto(b, P.x(aim), P.y(aim), P.z(aim), 2).within(P.y(aim) - b.me.y() > 30 ? 110 : 45), "up");
                else { b.grant(6000); b.push(new Rise(b).within(1100), "stairs by hand"); }
                return R.RUN;
            }
            // the way I came; if that is blocked, up through natural ground beside me; last, straight up and higher each time
            // twice no way through: water comes down it, or the digging leads nowhere. Dry stairs round it
            if (tries == 3 || tries == 6) { b.grant(8000); b.push(new Rise(b).within(900), "stairs round it"); return R.RUN; }
            if (tries == 0 && b.crumbs.size() > 3) b.push(new WayBack(b), "up");
            else if (tries == 0) b.push(new Goto(b, P.x(aim), P.y(aim), P.z(aim), 2), "up");
            else if (tries <= 2) b.push(new Goto(b, x + (tries == 1 ? 6 : -6), P.y(aim) + 1, z, 5), "up");
            else b.push(new Goto(b, x, Math.max(P.y(aim), P.floor(b.me.y())) + 2 * (tries - 2), z, 1.5), "up");
            return R.RUN;
        }
    }
    public static final class Goto extends Task {
        private final Goal goal;
        private int tries;
        private boolean up;
        private final String to;
        private final Integer deepY;
        private int downs;
        public Goto(Brain b, int x, Integer y, int z, double r) {
            super(b, "goto");
            goal = y == null ? new Goal.Column(x, z, Math.max(1, r)) : r <= 0.5 ? new Goal.At(x, b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.FULL) && b.mem.info(x, y + 1, z).height <= 0 && b.mem.info(x, y + 2, z).height <= 0 ? y + 1 : y, z) : new Goal.Near(x, y, z, r);
            deepY = y;
            to = x + " " + (y == null ? "~" : y) + " " + z;
            note = "to " + to;
            at(x + 0.5, y == null ? b.me.y() : y + 0.5, z + 0.5);
        }
        private int took; private final Set<Long> steps = new HashSet<>();
        /** In his building no block of mine stays behind, as far as I get at it from here. */
        private long mine(Brain b) {
            int fx = P.floor(b.me.x()), fy = P.floor(b.me.y() - 0.1), fz = P.floor(b.me.z()); if (b.scaffold.isEmpty() || !b.onSite(fx, fz) || b.hasTask("pour") || b.hasTask("build") || b.hasTask("finish")) return Long.MIN_VALUE;
            for (long p : b.scaffold) if (!steps.contains(p) && b.mem.info(P.x(p), P.y(p), P.z(p)).is(Cells.FULL) && b.bag.free() > 0 && !(P.x(p) == fx && P.z(p) == fz && P.y(p) <= fy) && Goal.canReach(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), P.x(p), P.y(p), P.z(p), 4.2)) return p;
            return Long.MIN_VALUE;
        }
        /** Something worth stopping for on the way. */
        Predicate<Cells.Info> stopOn;
        Predicate<Sighting> stopSee;
        public R tick(Out out) {
            if (stopSee != null) for (Sighting s : b.vision.sightings.values()) if (stopSee.test(s)) return done("spotted " + s.type);
            if (stopOn != null) for (long p : b.freshSeen) if (stopOn.test(b.mem.info(P.x(p), P.y(p), P.z(p)))) return done("spotted something on the way");
            // a long way off and I am down in the rock: up first, nobody digs two hundred blocks sideways
            if (goal instanceof Goal.Column && !up && target != null && Surface.deep(b) && b.me.onGround() && Math.hypot(target[0] - b.me.x(), target[2] - b.me.z()) > 40 && !b.hasTask("surface") && !b.hasTask("way_back") && !b.hasTask("stairs")) { up = true; b.nav.stop(); b.push(new Surface(b), "up before the long walk"); return R.RUN; }
            if (deepY != null && downs < 2 && b.me.onGround() && Descend.fits(b, P.floor(target[0]), deepY, P.floor(target[2]))) { downs++; b.nav.stop(); b.push(new Descend(b, P.floor(target[0]), deepY, P.floor(target[2])).within(420), "it is far below me"); return R.RUN; }
            Nav.State s = walk(b, out, goal, through(b, tries));
            if (s == Nav.State.ARRIVED) { long p = mine(b); if (p != Long.MIN_VALUE && took++ < 8) { b.nav.stop(); steps.add(p); b.push(new Mine(b, P.x(p), P.y(p), P.z(p)).within(12), "my own step goes again"); return R.RUN; } return done("arrived at " + to); }
            if (s == Nav.State.FAILED) {
                if (++tries >= 3) return fail(b.nav.why);
                b.nav.stop();
            }
            return R.RUN;
        }
    }

    /** Settle on level ground: a base on a steep slope has no room for a single machine. */
    static final class Settle extends Task {
        private final double most;
        private int tries, legs, no; private boolean seen;
        private double course;
        private int[] to; private final List<int[]> had = new ArrayList<>();
        Settle(Brain b, double most) { super(b, "settle"); this.most = most; note = "level ground for the base"; }
        public R tick(Out out) {
            if (tries == 0 && !b.chart.ready() && b.me.hasSky() && b.tick - born < 400) { b.lookAround(out); return R.RUN; }
            if (to == null && tries++ < 2) {
                to = b.chart.ready() ? b.chart.flat(b.me.x(), b.me.z(), most, had) : null;
                if (to != null && Math.hypot(to[0] - b.me.x(), to[2] - b.me.z()) > 8) { at(P.pack(to[0], to[1], to[2])); b.push(new Goto(b, to[0], null, to[2], 3).within(160), "level ground"); return R.RUN; }
            }
            if (to != null && Math.hypot(to[0] - b.me.x(), to[2] - b.me.z()) > 24) { had.add(to); if (tries < 2) { to = null; return R.RUN; } return fail("I could not get to level ground"); }
            if (most > 200 && b.home != null && to != null) {
                // the map only knows heights: moving is for ground a machine really fits on, and that I see from here
                if (Site.find(b.mem, 9, 5, 9, Nav.feet(b.me, b.mem), b.stations) == null) {
                    if (!seen) { seen = true; b.push(new Survey(b, null, 5), "is there room here"); return R.RUN; }
                    seen = false; had.add(to); to = null;
                    if (++no > 5) return fail("no better ground than at home");
                }
            }
            if (to == null && most > 200) {
                // nothing on the map as far as I have been: on, always the same way, until there is
                if (legs == 0) course = b.heading;
                if (legs++ >= 14) return fail("the map shows no level ground");
                if (legs % 5 == 0) course += 90;
                tries = 0;
                note = "looking for level ground, leg " + legs;
                double h = Math.toRadians(course);
                b.push(new Goto(b, P.floor(b.me.x() - Math.sin(h) * 90), null, P.floor(b.me.z() + Math.cos(h) * 90), 12).within(75), "further on");
                return R.RUN;
            }
            b.setHome();
            return done("this is home");
        }
        private final long born = b.tick;
    }

    /** Straight home, and what I carry into the chests. */
    static final class HomeWith extends Task {
        private int phase;
        HomeWith(Brain b) { super(b, "home_with_it"); note = "my things into the chests"; }
        public R tick(Out out) {
            if (b.home == null) return done("no home");
            if (phase == 0) { phase = 1; if (!b.home.dim().equals(b.me.dimension())) { b.push(new Gate.Go(b, b.home.dim()).within(500), "home with it"); return R.RUN; } }
            if (!b.home.dim().equals(b.me.dimension())) return fail("I do not get home");
            if (phase == 1) { phase = 2; b.push(new GoHome(b).within(900), "home with it"); return R.RUN; }
            if (phase == 2) { phase = 3; Task w = Work.wear(b, false); if (w != null) { b.push(w, "putting it on"); return R.RUN; } }
            if (phase == 3) { phase = 4; b.push(new Deposit(b, "junk", 0, null).within(200), "into the chests"); return R.RUN; }
            return done("home with it");
        }
    }
    public static final class GoHome extends Task {
        private int tries;
        private boolean upped;
        public GoHome(Brain b) { super(b, "go_home"); }
        public R tick(Out out) {
            if (b.home == null) return fail("no home set. Use /bot sethome");
            if (!b.home.dim().equals(b.me.dimension())) return fail("home is in " + b.home.dim());
            at(b.home.pos());
            // through rock with bare hands: up into the open first, by the shortest stairs
            if (!upped && PlanRun.stranded(b)) { upped = true; b.nav.stop(); b.push(new Surface(b).within(900), "nothing to dig with: up first"); return R.RUN; }
            Nav.State s = walk(b, out, new Goal.Near(P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos()), 2.5), travel(b));
            if (s == Nav.State.ARRIVED) return done("home");
            if (s == Nav.State.FAILED) { if (++tries >= 3) return fail(b.nav.why); b.nav.stop(); }
            return R.RUN;
        }
    }

    public static final class Follow extends Task {
        public boolean patient() { return true; }
        private final String who;
        private long lost;
        public Follow(Brain b, String who) { super(b, "follow"); this.who = who; note = who; lost = b.tick; }
        public R tick(Out out) {
            Sighting t = null;
            for (Sighting s : b.vision.sightings.values()) if (s.player && s.detail.equalsIgnoreCase(who)) t = s;
            if (t == null) {
                if (b.tick - lost > 600) return fail("lost sight of " + who);
                b.lookAround(out);
                return R.RUN;
            }
            lost = b.tick;
            at(t.x, t.y + 1, t.z);
            double d = t.dist(b.me.x(), b.me.y(), b.me.z());
            if (d < 3.5) { b.nav.stop(); out.lookAt(b.me, t.x, t.y + 1.5, t.z); return R.RUN; }
            Goal g = b.nav.goal();
            if (!(g instanceof Goal.Near n) || Math.hypot(n.gx() + 0.5 - t.x, n.gz() + 0.5 - t.z) > 2.5 || b.nav.state != Nav.State.MOVING) b.nav.stop();
            walk(b, out, b.nav.goal() != null ? b.nav.goal() : new Goal.Near(P.floor(t.x), P.floor(t.y + 0.2), P.floor(t.z), 2.5), travel(b));
            return R.RUN;
        }
    }

    public static final class Idle extends Task {
        public boolean patient() { return true; }
        private final long until;
        public Idle(Brain b, int seconds) { super(b, "idle"); until = seconds <= 0 ? Long.MAX_VALUE : b.tick + seconds * 20L; }
        public R tick(Out out) { b.rest(out); return b.tick > until ? done("waited") : R.RUN; }
    }

    /** Walk to the edge of what has been seen, look around, pick the next spot. */
    public static final class Explore extends Task {
        private final long until;
        private final int legs;
        private final Predicate<Cells.Info> stopOn;
        private int leg, misses, looks, climbs, walled;
        private Sweep round;
        private volatile List<Frontier.Spot> found;
        private boolean asked;
        private Frontier.Spot spot;
        private double heading;
        private long lookEnd;
        private double lookYaw;
        private double lx, lz;
        /** Stop as soon as something like this is noticed. */
        Predicate<Sighting> stopSee;
        Explore until(Predicate<Sighting> p) { stopSee = p; return this; }
        private boolean up;
        /** For things that only live under the sky. */
        Explore outside() { outside = true; return this; }
        private boolean outside; private int strides, seaLegs;
        /** Only into caves, for ore. Gives up at once when none is known. */
        Explore caves() { caves = true; return this; }
        private boolean caves, peered, mapped, toMap;
        private boolean tunnel;
        public void childDone(Task c, boolean ok) { if (tunnel && c.name.equals("goto")) { tunnel = false; if (!ok) heading += 90; b.heading = heading; } if (toMap && c.name.equals("goto")) { toMap = false; if (ok) { leg++; looks = 2; b.nav.stop(); } } }
        /** x, z, radius, or null. */
        double[] leash;
        Explore within(double[] l) { leash = l; return this; }
        public Explore(Brain b, int seconds, int legs, Double heading, Predicate<Cells.Info> stopOn) {
            super(b, "explore");
            until = seconds <= 0 ? Long.MAX_VALUE : b.tick + seconds * 20L;
            this.legs = legs <= 0 ? Integer.MAX_VALUE : legs;
            this.stopOn = stopOn;
            this.heading = heading != null ? heading : b.heading;
            looks = 4; lookYaw = b.me.yaw();
        }
        public R tick(Out out) {
            if (stopOn != null) for (long p : b.freshSeen) if (stopOn.test(b.mem.info(P.x(p), P.y(p), P.z(p)))) return done("spotted " + b.mem.info(P.x(p), P.y(p), P.z(p)).id + " at " + P.str(p));
            if (stopSee != null) for (Sighting s : b.vision.sightings.values()) if (stopSee.test(s)) return done("spotted " + s.type);
            if (outside && !up && Surface.deep(b)) { up = true; b.push(new Surface(b), "what I want is up in the open"); return R.RUN; }
            if (climbs < 3 && b.me.onGround() && b.inPit() && (b.me.openSky() || b.me.hasSky() && !Surface.deep(b) && b.skyPos != Long.MIN_VALUE && P.y(b.skyPos) > b.me.y() + 0.8)) {
                // standing in a hole there is nowhere to walk to: out first, digging steps by hand if need be
                climbs++;
                int px = P.floor(b.me.x()), py = b.me.footY(), pz = P.floor(b.me.z()), top = b.skyPos != Long.MIN_VALUE && P.dist(b.skyPos, px, py, pz) < 14 && P.y(b.skyPos) > py ? P.y(b.skyPos) : py + 3;
                int[] d = Avatar.FACE[new int[] {0, 1, 4, 5}[(climbs + b.rnd.nextInt(4)) & 3]];
                b.push(climbs == 1 && top == P.y(b.skyPos) ? new Goto(b, P.x(b.skyPos), top, P.z(b.skyPos), 1) : new Goto(b, px + d[0] * 5, top, pz + d[2] * 5, 2.5), "out of this hole");
                return R.RUN;
            }
            boolean over = b.tick > until && (spot == null || b.tick > until + 2400); // the time is for looking about: a way once begun is walked to its end
            if (over && leg == 0) b.puzzle("no way to anything new, last to " + note + ": " + b.nav.why);
            if (over) return done("looked around for a while, " + leg + " legs");
            if (leg >= legs) return done("explored " + leg + (leg == 1 ? " leg" : " legs"));
            if (looks > 0 && round == null && misses == 0 && !b.worthScan(true)) looks = 0;
            if (looks > 0) {
                note = "looking around";
                if (round == null) round = new Sweep(b, b.neverScanned() && (stopOn != null || stopSee != null) ? 290 : 200, 66, 6);
                if (round.tick(out)) { round = null; looks = 0; b.scanned(); }
                return R.RUN;
            }
            if (spot == null && stopOn != null && !caves && !mapped && b.chart.ready() && b.me.hasSky()) {
                // the map shows from above where that grows or lies: straight there
                mapped = true;
                int[] m = b.chart.nearest(stopOn, 130, leash);
                if (m != null) {
                    b.avoid.put(P.pack(m[0], 0, m[2]), b.tick + 6000);
                    b.log("map: " + P.floor(Math.hypot(m[0] - b.me.x(), m[2] - b.me.z())) + " blocks off at " + m[0] + " " + m[2]);
                    Goto to = new Goto(b, m[0], null, m[2], 4);
                    to.stopOn = stopOn; to.stopSee = stopSee;
                    note = "going where the map shows it";
                    toMap = true;
                    b.push(to.within(260), "the map shows it there");
                    return R.RUN;
                }
            }
            if (spot == null) {
                if (!asked) {
                    asked = true;
                    found = null;
                    Remembered snap = b.mem.snapshot();
                    int[] f = Nav.feet(b.me, b.mem);
                    boolean cv = caves;
                    var been = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(b.been);
                    long seed = b.rnd.nextLong();
                    double h = heading;
                    double[] tie = leash;
                    List<int[]> tr = new ArrayList<>(b.trail), pk = new ArrayList<>(b.picks);
                    long now = b.tick;
                    b.pool.execute(() -> {
                        try { found = Frontier.find(snap, f[0], f[1], f[2], h, been, 12000, new Random(seed), tie, tr, pk, now, cv); }
                        catch (Throwable e) { b.log("frontier search failed: " + e); found = List.of(); }
                    });
                }
                List<Frontier.Spot> l = found;
                if (l == null) { b.lookAround(out); return R.RUN; }
                asked = false;
                l = new ArrayList<>(l);
                l.removeIf(s -> b.shut(P.pack(s.x(), s.y(), s.z())));
                if (b.green() && b.me.openSky()) l.removeIf(s -> b.hollow(s.x(), s.y(), s.z()));
                if (outside && !caves && b.me.dimension().equals("minecraft:overworld")) {
                    // animals, trees and grass are not down in a hole
                    l.removeIf(s -> { int top = b.chart.ready() ? b.chart.height(s.x(), s.z()) : Integer.MIN_VALUE; return top != Integer.MIN_VALUE ? s.y() < top - 6 : b.me.openSky() && s.y() < b.me.y() - 14; });
                    if (l.isEmpty() && b.me.openSky() && strides < 4) {
                        // all of it seen round here: a good stretch over land, the way I was going, bent a little each time
                        double an = Math.toRadians(heading + strides * 70); int far = 55; strides++; misses = 0; looks = 3;
                        Goto to = new Goto(b, P.floor(b.me.x() - Math.sin(an) * far), null, P.floor(b.me.z() + Math.cos(an) * far), 5);
                        to.stopOn = stopOn; to.stopSee = stopSee;
                        b.push(to.within(60), "new land to look at");
                        return R.RUN;
                    }
                }
                if (l.isEmpty() && caves) {
                    // one look round first: in the dark only what I look at from close by shows
                    if (!peered && !b.me.openSky()) { peered = true; round = new Sweep(b, 260, 80, 18); looks = 1; return R.RUN; }
                    return fail("no cave in sight from " + P.floor(b.me.x()) + " " + P.floor(b.me.y()) + " " + P.floor(b.me.z()));
                }
                if (l.isEmpty()) {
                    if (++misses > 3) {
                        // at the end of a tunnel there is nothing new: back up into the open and on from there
                        if (!up && Surface.deep(b)) { up = true; misses = 0; looks = 4; b.push(new Surface(b), "nothing more to see down here"); return R.RUN; }
                        if (!b.me.hasSky() && walled < 6) {
                            // solid rock all round, as in the Nether as often as not: one long straight tunnel, for a cave or the open is never far. Short ones in all directions lead nowhere
                            walled++; misses = 0; looks = 3; tunnel = true;
                            double an = Math.toRadians(heading); int far = 40;
                            b.push(new Goto(b, P.floor(b.me.x() - Math.sin(an) * far), null, P.floor(b.me.z() + Math.cos(an) * far), 3).within(150), "a long tunnel straight on");
                            return R.RUN;
                        }
                        if (walled < 2) {
                            // shut in somewhere, by our own blocks perhaps: dig through to another place
                            walled++; misses = 0; looks = 3;
                            double an = b.rnd.nextDouble() * 6.28;
                            boolean known = b.skyPos != Long.MIN_VALUE && walled == 1 && P.dist(b.skyPos, b.me.x(), b.me.y(), b.me.z()) < 60 && P.dist(b.skyPos, b.me.x(), b.me.y(), b.me.z()) > 3;
                            b.push((known ? new Goto(b, P.x(b.skyPos), P.y(b.skyPos), P.z(b.skyPos), 1.5) : new Goto(b, P.floor(b.me.x() + Math.cos(an) * 12), null, P.floor(b.me.z() + Math.sin(an) * 12), 2)).within(150), "shut in here");
                            return R.RUN;
                        }
                        return fail("nowhere new to walk to from here");
                    }
                    looks = 4;
                    return R.RUN;
                }
                if (!caves && b.chart.ready() && l.size() > 1) {
                    // no use walking to the shore of a lake
                    Map<Frontier.Spot, Double> v = new HashMap<>();
                    for (Frontier.Spot s : l) { double dx = s.x() - b.me.x(), dz = s.z() - b.me.z(), q = Math.max(1, Math.hypot(dx, dz)); v.put(s, s.score() - 45 * (1 - b.chart.land(s.x() + dx / q * 20, s.z() + dz / q * 20))); }
                    l.sort(Comparator.comparingDouble(s -> -v.get(s)));
                }
                spot = l.get(0);
                if (!caves && b.me.openSky() && seaLegs < 3) {
                    // nothing but sea: not from wave to wave, a good stretch straight on by boat until there is land or what I am after
                    double an = Math.toRadians(heading), sx = b.me.x() - Math.sin(an) * 170, sz = b.me.z() + Math.cos(an) * 170;
                    if (Sail.worth(b, sx, sz)) {
                        seaLegs++; spot = null; looks = 2; leg++;
                        b.push(new Sail(b, sx, sz, () -> {
                            if (stopOn != null) for (long p : b.freshSeen) if (stopOn.test(b.mem.info(P.x(p), P.y(p), P.z(p)))) return true;
                            if (stopSee != null) for (Sighting q : b.vision.sightings.values()) if (stopSee.test(q)) return true;
                            return false;
                        }).within(420), "looking further out on the sea");
                        return R.RUN;
                    }
                }
                b.pick(spot.x(), spot.z());
                lx = b.me.x(); lz = b.me.z();
                b.nav.stop();
            }
            note = "heading for " + spot.x() + " " + spot.y() + " " + spot.z();
            at(spot.x() + 0.5, spot.y() + 0.5, spot.z() + 0.5);
            Nav.Style eyes = travel(b); eyes.curious = true;
            Nav.State s = walk(b, out, new Goal.Near(spot.x(), spot.y(), spot.z(), caves ? 1 : 3), eyes);
            if (s == Nav.State.MOVING) return R.RUN;
            if (s == Nav.State.FAILED) { b.avoid.put(P.pack(spot.x(), spot.y(), spot.z()), b.tick + 6000); if (++misses > 5) return fail("could not get to new ground: " + b.nav.why); }
            else {
                leg++;
                misses = 0;
                if (Math.hypot(b.me.x() - lx, b.me.z() - lz) > 6) heading += 0.6 * Head.wrap(Math.toDegrees(Math.atan2(-(b.me.x() - lx), b.me.z() - lz)) - heading); // the way we have been going
                b.heading = heading;
            }
            b.nav.stop();
            spot = null;
            looks = 2;
            lookYaw = b.me.yaw() - 90;
            return R.RUN;
        }
    }

    /** Keep the eyes on one thing, a build or a hole, going from one part not seen yet to the next. Can walk past it meanwhile. */
    public static final class Study extends Task {
        private final List<Long> left;
        private final java.util.function.LongPredicate seen;
        private final Goal way;
        private final int most;
        private long at = Long.MIN_VALUE, since, end;
        private int looks;
        Study(Brain b, Collection<Long> points, java.util.function.LongPredicate seen, Goal way, int ticks) {
            super(b, "look_at");
            left = new ArrayList<>(points); this.way = way; most = ticks;
            this.seen = seen != null ? seen : p -> b.mem.known(P.x(p), P.y(p), P.z(p));
        }
        /** The floor of an area, every third block. */
        static List<Long> floor(int x0, int z0, int x1, int z1, int y) { List<Long> l = new ArrayList<>(); for (int x = x0; x <= x1; x += 3) for (int z = z0; z <= z1; z += 3) l.add(P.pack(x, y, z)); return l; }
        public void pause() { b.nav.stop(); }
        public R tick(Out out) {
            Avatar a = b.me;
            boolean going = false;
            if (way != null && end == 0) {
                Nav.Style st = travel(b); st.eyesOff = true;
                Nav.State s = walk(b, out, way, st);
                going = s == Nav.State.MOVING;
                if (!going) { b.nav.stop(); end = b.tick + 60; }
            } else if (end == 0) end = b.tick + most;
            if (b.tick % 4 == 0) left.removeIf(seen::test);
            if (!going && (left.isEmpty() || b.tick > end)) return done("had a look");
            if (at == Long.MIN_VALUE || b.tick - since > 22 || !left.contains(at)) {
                if (at != Long.MIN_VALUE && b.tick - since > 22) left.remove(at); // hidden from here
                at = Long.MIN_VALUE;
                double best = 1e9;
                for (long p : left) {
                    double dx = P.x(p) + 0.5 - a.x(), dy = P.y(p) + 0.5 - a.eyeY(), dz = P.z(p) + 0.5 - a.z(), d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d > 48 || d < 1) continue;
                    // the next one over, not one at the other end
                    double c = Math.abs(Head.wrap(Math.toDegrees(Math.atan2(-dx, dz)) - a.yaw())) + Math.abs(-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))) - a.pitch()) + d * 0.5;
                    if (c < best) { best = c; at = p; }
                }
                since = b.tick;
                if (at == Long.MIN_VALUE) { if (!going) return done("had a look"); return R.RUN; }
            }
            out.lookAt(a, P.x(at) + 0.5, P.y(at) + 0.5, P.z(at) + 0.5);
            out.follow = true;
            b.attend(P.x(at) + 0.5, P.y(at) + 0.5, P.z(at) + 0.5);
            return R.RUN;
        }
    }

    /** A proper look round: turn on the spot, then climb the nearest rise or two and turn again. */
    public static final class Survey extends Task {
        private final Predicate<Cells.Info> want;
        private int turns = 6, views, moves;
        private Sweep round;
        private long next;
        private double yaw;
        private Goal to;
        private final int[] from;
        /** From below only the side of a hill shows. Its highest visible block is a good guess at the top. */
        private int[] hillTop(int[] f) {
            int[] best = null;
            double bs = 0;
            for (int dx = -26; dx <= 26; dx++) for (int dz = -26; dz <= 26; dz++) for (int dy = 14; dy >= 1; dy--) {
                int x = f[0] + dx, y = f[1] + dy, z = f[2] + dz;
                Cells.Info i = b.mem.info(x, y, z);
                if (!i.is(Cells.FULL)) continue;
                double sc = (dy + 1) * 4 - Math.hypot(dx, dz) * 0.35;
                if (Names.natural(i.id) && !i.is(Cells.LEAVES | Cells.LOG) && !b.mem.info(x, y + 1, z).is(Cells.FULL) && sc > bs && !tried.contains(P.pack(x >> 2, y >> 2, z >> 2))) { bs = sc; best = new int[] {x, y + 1, z}; }
                break;
            }
            if (best != null) tried.add(P.pack(best[0] >> 2, best[1] - 1 >> 2, best[2] >> 2));
            return best;
        }
        private final Set<Long> tried = new HashSet<>();
        /** Only turn on the spot, n looks. */
        Survey(Brain b, Predicate<Cells.Info> want, int n) { this(b, want); turns = n; views = 2; must = true; }
        private boolean must;
        public Survey(Brain b, Predicate<Cells.Info> want) { super(b, "look_around"); this.want = want; yaw = b.me.yaw(); from = Nav.feet(b.me, b.mem); }
        public R tick(Out out) {
            if (want != null) for (long p : b.freshSeen) if (want.test(b.mem.info(P.x(p), P.y(p), P.z(p)))) return done("spotted something at " + P.str(p));
            if (to != null) {
                note = "going to a better viewpoint";
                Nav.State s = walk(b, out, to, travel(b).dig(false));
                if (s == Nav.State.MOVING) return R.RUN;
                b.nav.stop();
                to = null;
                if (s == Nav.State.ARRIVED) turns = 6; else views--; // could not get up there, try another
                yaw = b.me.yaw();
            }
            if (turns > 0 && round == null && orderId == null && !must && !b.worthScan(true)) { turns = 0; if (moves > 0) views = 2; }
            if (turns > 0) {
                note = "looking around";
                if (round == null) round = new Sweep(b, turns <= 2 ? 100 : turns <= 4 ? 190 : 270, 66, 8);
                if (round.tick(out)) { round = null; turns = 0; b.scanned(); }
                return R.RUN;
            }
            if (views >= 2 || moves++ > 4 || Surface.deep(b) || b.inPit() || !b.me.openSky()) return done("nothing new in view"); // no viewpoints down in a tunnel
            views++;
            int[] f = Nav.feet(b.me, b.mem);
            Frontier.Spot s = Frontier.lookout(b.mem, f[0], f[1], f[2], 28);
            int[] top = s == null ? hillTop(f) : null;
            if (top != null) { to = new Goal.Near(top[0], top[1], top[2], 2); at(top[0] + 0.5, top[1], top[2] + 0.5); return R.RUN; }
            if (s != null && Math.hypot(s.x() - from[0], s.z() - from[2]) < 40) { to = new Goal.Near(s.x(), s.y(), s.z(), 1); at(s.x() + 0.5, s.y(), s.z() + 0.5); return R.RUN; }
            // no rise: a few steps to one side still shows what was hidden
            double a = Math.toRadians(b.me.yaw() + 90);
            to = new Goal.Column(f[0] - (int) Math.round(Math.sin(a) * 10), f[2] + (int) Math.round(Math.cos(a) * 10), 2);
            return R.RUN;
        }
    }

    // ---------------------------------------------------------------- breaking and placing

    /** Walk up to one block and break it. */
    public static final class Mine extends Task {
        private final int x, y, z;
        private int work, tries;
        public Mine(Brain b, int x, int y, int z) { super(b, "mine"); this.x = x; this.y = y; this.z = z; at(P.pack(x, y, z)); }
        public R tick(Out out) {
            Cells.Info i = b.mem.info(x, y, z);
            if (b.foreign(x, z)) return fail("claimed by " + b.whose(x, z));
            if (b.mem.known(x, y, z) && !i.is(Cells.AIR) && b.sited(x, y, z)) return fail("it is part of his building, I leave it");
            if (b.mem.known(x, y, z) && (i.is(Cells.AIR) || i.is(Cells.WATER) && i.height <= 0)) return done("broken");
            // a machine or a piece of one is not broken with a full bag: it would lie there until it is gone
            if (made(i.id) && !room(i.id)) { if (full++ < 2) { b.nav.stop(); b.push(new Work.Stow(b).within(240), "room in the bag first"); return R.RUN; } return fail("my bag is full, so I do not break the " + Names.path(i.id).replace('_', ' ')); }
            if (b.me.inWater() && !b.me.onGround() && Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < 5 && b.hands.perch(out, x, y, z)) { b.nav.stop(); return R.RUN; }
            // one stalk among many: the others are in front of it, so right into its place and straight down
            if (i.is(Cells.CROP) && there && !into && work > 20 && b.hands.idle() > 15) { into = true; there = false; work = 0; }
            if (into && i.is(Cells.CROP) && Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) > 0.3) {
                if (walk(b, out, new Goal.At(x, y, z), new Nav.Style()) == Nav.State.FAILED) return fail("cannot get to that stalk");
                if (b.nav.state == Nav.State.ARRIVED) { b.nav.stop(); out.move(b.me, x + 0.5 - b.me.x(), z + 0.5 - b.me.z()); out.sneak = true; }
                return R.RUN;
            }
            if (into && i.is(Cells.CROP)) { b.nav.stop(); b.hands.mine(out, x, y, z); return ++work > 100 ? fail("cannot break it") : R.RUN; }
            boolean can = Goal.canReach(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), x, y, z, b.me.reach() - 0.2);
            if (there && !can) there = false;
            if (!there && can && b.me.onGround() && b.scaffold.contains(P.pack(x, y, z))) { there = true; b.nav.stop(); } // my own steps, also from on top
            if (there) {
                b.hands.mine(out, x, y, z);
                if (++work > 60 && b.hands.idle() > 45) return fail("cannot break it");
                return R.RUN;
            }
            Nav.State s = walk(b, out, new Goal.Reach(x, y, z, 4.1, b.mem), travel(b));
            if (s == Nav.State.ARRIVED) { there = true; b.nav.stop(); if (!can && ++blind > 4) return fail("I cannot get a clear look at it"); }
            if (s == Nav.State.FAILED) { if (++tries > 2) return fail(b.nav.why); b.nav.stop(); }
            return R.RUN;
        }
        private int blind, full;
        private static boolean made(String id) { return id.contains(":") && !id.startsWith("minecraft:") && (id.startsWith("create") || id.startsWith("toms_storage:")) && !Names.natural(id); }
        private boolean room(String id) { if (b.bag.free() > 0) return true; for (ItemView v : b.me.bag()) if (v.id.equals(id) && v.count < v.max) return true; return false; }
        private boolean there, into;
        public void pause() { there = false; }
    }

    public static final class Place extends Task {
        private final int x, y, z;
        private final String item;
        private int work, tries, taps, peek, pulled, aside, carved, filled;
        private final boolean floorOnly;
        private int peeked;
        private static final List<String> SIDE = List.of("down", "up", "north", "south", "west", "east");
        /** What looks at the block it is clicked onto, and what looks back at whoever sets it. */
        private static final java.util.regex.Pattern CLICKED = java.util.regex.Pattern.compile("minecraft:hopper|toms_storage:.*hopper.*"), LOOKED = java.util.regex.Pattern.compile("create:(deployer|mechanical_press|mechanical_saw|(andesite|brass)_funnel)");
        /** The way it is to look, -1 for any; the side of a neighbour it has to be laid against for that. */
        private int way = -1, only = -1;
        private boolean drop;
        private static final java.util.regex.Pattern DEPOT = java.util.regex.Pattern.compile("create:(deployer|mechanical_press|mechanical_mixer)");
        /** Why it cannot be laid so that it looks that way, or null. */
        static String cannot(Brain b, String item, int x, int y, int z, String face) {
            int f = SIDE.indexOf(face.split("/")[0]); if (f < 0) return null;
            int[] d = Avatar.FACE[f];
            if (CLICKED.matcher(item).matches()) { if (f == 1) return "it never looks up"; Cells.Info n = b.mem.info(x + d[0], y + d[1], z + d[2]); return !b.mem.known(x + d[0], y + d[1], z + d[2]) || n.height > 0.5f ? null : "nothing stands " + face + " of it to lay it against"; }
            if (LOOKED.matcher(item).matches()) return null;
            return "I do not know how to set " + Names.path(item).replace('_', ' ') + " so that it looks " + face;
        }
        /** Only from the block above it. */
        Place hanging() { only = 0; return this; }
        /** "up/north": its front up, set by somebody who looks north, which turns the shaft. */
        Place facing(String face) { String[] q = face.split("/"); way = SIDE.indexOf(q[0]); toward = q.length > 1 ? SIDE.indexOf(q[1]) : -1; if (way >= 0 && CLICKED.matcher(item).matches()) { only = way ^ 1; way = -1; } return this; }
        private int toward = -1, still; private boolean bend, wasBent, propped; private final Set<Long> poor = new HashSet<>();
        private boolean upright() { return way == 0 || way == 1; }
        /** The side of a neighbour which, clicked with the eye there, makes it look up or down. It looks back at me, and the other way when I crouch. -1: none. Sets bend. */
        private int steep(double ex, double ey, double ez, double reach, boolean known) {
            int best = -1; boolean bow = false; double bl = reach;
            for (int f = 0; f < 6; f++) {
                int[] d = Avatar.FACE[f]; int nx = x - d[0], ny = y - d[1], nz = z - d[2]; Cells.Info n = b.mem.info(nx, ny, nz);
                if (!b.mem.known(nx, ny, nz) || !b.hands.grips(n) || f == 1 && n.height > 1.01f) continue;
                double px = nx + 0.5 + d[0] * 0.5, py = f == 1 ? ny + n.height : ny + 0.5 + d[1] * 0.5, pz = nz + 0.5 + d[2] * 0.5, lx = px - ex, ly = py - ey, lz = pz - ez, l = Math.sqrt(lx * lx + ly * ly + lz * lz);
                if (-(lx * d[0] + ly * d[1] + lz * d[2]) <= 0.02 || l > bl || Math.abs(ly) < 1.15 * Math.max(Math.abs(lx), Math.abs(lz)) + 0.05) continue;
                boolean low = ly < 0 == (way == 0);
                if (!low && n.is(Cells.INTERACT)) continue; // it would open, or take what I hold
                if (toward >= 2) { int[] w = Avatar.FACE[toward]; double in = lx * w[0] + lz * w[2]; if (in < 1.2 * Math.abs(w[0] != 0 ? lz : lx) + 0.05) continue; }
                if (!Goal.open(b.mem, ex, ey, ez, px + d[0] * 0.01, py + d[1] * 0.01, pz + d[2] * 0.01, nx, ny, nz)) continue;
                best = f; bow = low; bl = l;
            }
            if (known) bend = bow;
            return best;
        }
        /** The way I look this very moment does it. */
        private boolean aimed() {
            double[] v = Vision.dir(b.me.yaw(), b.me.pitch()); if (Math.abs(v[1]) <= 1.02 * Math.max(Math.abs(v[0]), Math.abs(v[2]))) return false;
            if (v[1] < 0 == (way == 0) != bend) return false;
            if (toward >= 2) { int[] w = Avatar.FACE[toward]; return v[0] * w[0] + v[2] * w[2] > 1.05 * Math.abs(w[0] != 0 ? v[2] : v[0]); }
            return true;
        }
        /** Front up or down: it depends on where I stand, how steeply I look and whether I crouch. */
        private R upright(Out out) {
            if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
            int f = b.nav.state == Nav.State.MOVING && !b.me.onGround() ? -1 : steep(b.me.x(), b.me.eyeY(), b.me.z(), b.me.reach() - 0.1, true);
            if (f >= 0 && b.occupied(x, y, z) == null) {
                b.nav.stop(); still = bend == wasBent ? still + 1 : 0; wasBent = bend;
                b.hands.crouch = bend; b.hands.gate = () -> still > 2 && aimed();
                b.hands.place(out, x, y, z, v -> v.id.equals(item), false, f);
                out.sneak = bend; b.hands.crouch = null; b.hands.gate = null;
                if (++work > 120) { work = 0; poor.add(P.pack(P.floor(b.me.x()), P.floor(b.me.y() + 0.01), P.floor(b.me.z()))); if (++tries > 4) return fail("I cannot aim so that it looks " + SIDE.get(way)); }
                return R.RUN;
            }
            List<Goal> gs = new ArrayList<>(); boolean b0 = bend;
            for (int dy = -4; dy <= 3; dy++) for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                int cx = x + dx, cy = y + dy, cz = z + dz; if (dx == 0 && dz == 0 && dy <= 0 && dy > -2 || poor.contains(P.pack(cx, cy, cz))) continue;
                if (b.mem.info(cx, cy, cz).is(Cells.FULL) || b.mem.info(cx, cy + 1, cz).height > 0) continue;
                Cells.Info u = b.mem.info(cx, cy - 1, cz); if (b.mem.known(cx, cy - 1, cz) && u.height <= 0) continue;
                for (double eye : new double[] {1.62, 1.27}) { int g = steep(cx + 0.5, cy + eye, cz + 0.5, b.me.reach() - 0.3, true); if (g >= 0 && bend == eye < 1.5) { gs.add(new Goal.At(cx, cy, cz)); break; } }
            }
            bend = b0;
            if (gs.isEmpty()) {
                if (P.dist(P.pack(x, y, z), b.me.x(), b.me.eyeY(), b.me.z()) < 7 && peek < 15) { peek++; out.lookAt(b.me, x + 0.5, y, z + 0.5); return R.RUN; }
                if (peek == 0 && ++peeked < 200) { Nav.State s = walk(b, out, new Goal.Near(x, y, z, 3), travel(b)); if (s == Nav.State.MOVING) return R.RUN; b.nav.stop(); peek = 1; return R.RUN; }
                // nothing beside it that can be clicked like that: a block below it for the while
                if (!propped && b.mem.known(x, y - 1, z) && b.mem.info(x, y - 1, z).is(Cells.AIR) && b.bag.countBuilding() > 0) { propped = true; prop = P.pack(x, y - 1, z); peek = 0; b.push(new Place(b, b.bag.building(), x, y - 1, z, false), "something to lay it against"); return R.RUN; }
                return fail("nowhere to stand from where it would look " + SIDE.get(way));
            }
            Nav.State s = walk(b, out, new Goal.Any(gs), travel(b));
            if (s == Nav.State.ARRIVED) { poor.add(P.pack(P.floor(b.me.x()), P.floor(b.me.y() + 0.01), P.floor(b.me.z()))); b.nav.stop(); if (++tries > 8) return fail("nowhere to stand from where it would look " + SIDE.get(way)); }
            if (s == Nav.State.FAILED) { String t = b.nav.why; b.nav.stop(); if (++tries > 4) return fail(t); }
            return R.RUN;
        }
        private long prop = Long.MIN_VALUE; private boolean gone;
        /** From where I stand it comes out looking the way it should. */
        private boolean right() {
            if (way < 0) return true;
            int[] s = b.hands.support(x, y, z, floorOnly, only); if (s == null) return false;
            int[] d = Avatar.FACE[s[3]], w = Avatar.FACE[way]; double lx = s[0] + 0.5 + d[0] * 0.5 - b.me.x(), ly = s[1] + 0.5 + d[1] * 0.5 - b.me.eyeY(), lz = s[2] + 0.5 + d[2] * 0.5 - b.me.z(), in = -(lx * w[0] + lz * w[2]);
            if (b.mem.info(s[0], s[1], s[2]).is(Cells.INTERACT)) in = -in; // crouching turns it round
            return in > 0.3 && in * 0.9 > Math.abs(ly) && in * 0.9 > Math.abs(w[0] != 0 ? lz : lx);
        }
        /** With the eye there a side of a neighbour is to be seen, and I look the way that makes it face as wanted. */
        private boolean looks(double ex, double ey, double ez) {
            int[] w = Avatar.FACE[way];
            for (int f = 0; f < 6; f++) {
                int[] d = Avatar.FACE[f]; int nx = x - d[0], ny = y - d[1], nz = z - d[2]; Cells.Info n = b.mem.info(nx, ny, nz); if (!b.mem.known(nx, ny, nz) || !b.hands.grips(n) || n.is(Cells.INTERACT)) continue;
                double px = nx + 0.5 + d[0] * 0.5, py = ny + 0.5 + d[1] * 0.5, pz = nz + 0.5 + d[2] * 0.5, lx = px - ex, ly = py - ey, lz = pz - ez, in = -(lx * w[0] + lz * w[2]);
                if (Math.sqrt(lx * lx + ly * ly + lz * lz) > b.me.reach() - 0.3 || -(lx * d[0] + ly * d[1] + lz * d[2]) <= 0.02) continue;
                if (in > 0.3 && in * 0.85 > Math.abs(ly) && in * 0.85 > Math.abs(w[0] != 0 ? lz : lx) && Goal.open(b.mem, ex, ey, ez, px + d[0] * 0.01, py + d[1] * 0.01, pz + d[2] * 0.01, nx, ny, nz)) return true;
            }
            return false;
        }
        public Place(Brain b, String item, int x, int y, int z, boolean floorOnly) {
            super(b, "place"); this.item = item; this.x = x; this.y = y; this.z = z; this.floorOnly = floorOnly;
            note = item; at(P.pack(x, y, z));
            if (item.endsWith("pointed_dripstone") && b.mem.info(x, y + 1, z).is(Cells.FULL)) only = 0;
        }
        public R tick(Out out) {
            Cells.Info i = b.mem.info(x, y, z);
            if (b.mem.known(x, y, z) && work == 0 && (!i.is(Cells.AIR | Cells.REPLACEABLE | Cells.WATER) || i.height > 0 && i.is(Cells.REPLACEABLE)) && Hands.soft(i) && pulled++ < 2) { b.push(new Mine(b, x, y, z), "a plant is in the way"); return R.RUN; }
            if (work == 0 && carved < 2 && rock(b, x, y, z) && (item.equals("minecraft:furnace") || item.equals("minecraft:crafting_table") || item.equals("minecraft:chest")) && !b.me.openSky()) { carved++; b.push(new Mine(b, x, y, z), "a niche for it"); return R.RUN; }
            if (b.foreign(x, z)) return fail("claimed by " + b.whose(x, z));
            if (work > 0 && i.is(Cells.CONTAINER) && i.id.equals("minecraft:chest") && item.equals(i.id) && !i.prop("type").equals("left") && !i.prop("type").equals("right") && b.chests.get(b.me.dimension(), P.pack(x, y, z)) == null) b.chests.fresh(b.me.dimension(), P.pack(x, y, z), i.id, 27);
            if (work > 0) b.laid(x, y, z);
            if (b.mem.known(x, y, z) && !i.is(Cells.AIR | Cells.REPLACEABLE | Cells.WATER)) {
                if (work > 0 && prop != Long.MIN_VALUE && !gone) { gone = true; b.laid(P.x(prop), P.y(prop), P.z(prop)); b.push(new Mine(b, P.x(prop), P.y(prop), P.z(prop)), "the block it was laid against"); return R.RUN; }
                return work > 0 || drop ? done("placed " + item) : fail("something is already there: " + i.id);
            }
            if (b.bag.count(item) == 0) return fail("I have no " + item);
            // over a depot or a belt: that one is clicked from above, crouching, and the thing hangs two above it looking down
            if (way == 0 && DEPOT.matcher(item).matches() && b.mem.info(x, y - 2, z).id.matches("create:(depot|belt)") && b.mem.info(x, y - 1, z).is(Cells.AIR)) {
                if (drop && ++tries > 2) return fail("clicking the " + Names.path(b.mem.info(x, y - 2, z).id) + " below it does not hang it there");
                drop = true; b.push(new Work.UseOn(b, item, x, y - 2, z, "up", 1).crouching(toward), "it hangs over that"); return R.RUN;
            }
            if (upright()) return upright(out);
            double d = P.dist(P.pack(x, y, z), b.me.x(), b.me.eyeY(), b.me.z());
            boolean inside = Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < 0.8 && y - b.me.y() > -0.9 && y - b.me.y() < 1.8;
            boolean seed = floorOnly && (item.endsWith("_seeds") || item.equals("minecraft:carrot") || item.equals("minecraft:potato"));
            if (seed && b.mem.known(x, y - 1, z) && !b.mem.info(x, y - 1, z).id.endsWith("farmland")) return fail("the ground is not tilled");
            if (inside && i.height <= 0 && !seed && !(floorOnly && item.endsWith("_sapling"))) {
                if (++aside > 160) return fail("I am standing in the way");
                Nav.State s = walk(b, out, new Goal.Away(new double[][] {{x + 0.5, z + 0.5}}, 1.6), new Nav.Style().dig(tries > 0 || aside > 60));
                if (s == Nav.State.FAILED && ++tries > 3) return fail("I am standing in the way");
                if (s != Nav.State.MOVING) b.nav.stop();
                return R.RUN;
            }
            // only cables or chests beside it: against those then, crouching, so that none opens
            if (!floorOnly && only < 0) only = b.hands.loose(x, y, z) ? Hands.LOOSE : -1;
            boolean within = d < b.me.reach() && b.hands.support(x, y, z, floorOnly, only) != null && right();
            // half way through a jump is no moment to stop climbing
            if (within && work == 0 && !b.me.onGround() && !b.me.inWater() && !b.me.climbing() && b.nav.state == Nav.State.MOVING) { b.nav.tick(out); return R.RUN; }
            Sighting body = within ? b.occupied(x, y, z) : null;
            if (body != null) {
                // whoever walks there moves on; what lies there stays, and then it is another spot
                b.nav.stop(); out.lookAt(b.me, x + 0.5, y + 0.3, z + 0.5);
                if (++filled > (body.moving ? 160 : 50)) return fail("a " + Names.path(body.type) + " is in the way");
                return R.RUN;
            }
            if (within) {
                b.nav.stop();
                if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
                b.hands.place(out, x, y, z, v -> v.id.equals(item), floorOnly, only);
                if (out.useTap) taps++;
                if (++work > 160) {
                    Avatar.Cross c = b.me.cross();
                    int[] s = b.hands.support(x, y, z, floorOnly, only);
                    b.log("place " + item + " at " + x + " " + y + " " + z + " did not work: " + taps + " clicks, holding " + b.bag.held().id + ", crosshair on " + (c == null ? "nothing" : c.block() ? b.mem.info(c.x(), c.y(), c.z()).id + " " + c.x() + " " + c.y() + " " + c.z() + " side " + c.face() : "entity " + c.entity())
                            + ", wanted " + (s == null ? "nothing in reach" : s[0] + " " + s[1] + " " + s[2] + " side " + s[3]) + ", standing at " + b.me.x() + " " + b.me.y() + " " + b.me.z() + ", looking " + b.me.yaw() + " " + b.me.pitch() + ", there is " + i.id);
                    return fail("it will not go there");
                }
                return R.RUN;
            }
            // stand where a side to place against can be seen; something may well be in between from here
            if (tries != peeked) { peeked = tries; peek = 0; }
            List<Goal> gs = new ArrayList<>();
            for (int f = 0; f < 6; f++) {
                if (floorOnly && f != 1 || only >= 0 && f != only) continue;
                int[] q = Avatar.FACE[f];
                Cells.Info n = b.mem.info(x - q[0], y - q[1], z - q[2]);
                if (n.is(Cells.FULL) && !n.is(Cells.DOOR) || only >= 0 && n.height > 0.5f || only == Hands.LOOSE && b.hands.grips(n) || f == 1 && (!b.mem.known(x, y - 1, z) || n.height > 0.8f)) gs.add(new Goal.Face(x - q[0], y - q[1], z - q[2], f, 3.9, b.mem, -999));
            }
            if (seed) gs.add(new Goal.At(x, y, z)); // among tall wheat only from right on top of it
            if (way >= 0) {
                gs.clear(); int[] w = Avatar.FACE[way]; int fy = P.floor(b.me.y() + 0.01);
                for (int k = tries == 0 ? 2 : 3; k <= 3; k++) for (int dy = -1; dy <= 1; dy++) gs.add(new Goal.At(x + w[0] * k, (Math.abs(fy - y) <= 3 ? fy : y) + dy, z + w[2] * k));
                // and every other place from which a side of a neighbour can be clicked while I look the right way: over a lever, past a burner, from a step up
                List<Goal> more = new ArrayList<>();
                for (int k = 1; k <= 4; k++) for (int q = -2; q <= 2; q++) for (int dy = -4; dy <= 2; dy++) { int cx = x + w[0] * k + w[2] * q, cy = y + dy, cz = z + w[2] * k + w[0] * q; if (!b.mem.known(cx, cy, cz) || b.mem.info(cx, cy, cz).height > 0 || b.mem.info(cx, cy + 1, cz).height > 0 || b.mem.info(cx, cy - 1, cz).height <= 0 || poor.contains(P.pack(cx, cy, cz))) continue; if (looks(cx + 0.5, cy + 1.62, cz + 0.5)) more.add(new Goal.At(cx, cy, cz)); }
                if (!more.isEmpty()) gs = more;
            }
            if ((gs.isEmpty() || !b.mem.known(x, y - 1, z)) && d < 7 && peek < 15) { peek++; out.lookAt(b.me, x + 0.5, y, z + 0.5); return R.RUN; } // have a look at the spot first
            Nav.State s = walk(b, out, gs.isEmpty() || tries > 2 && way < 0 ? new Goal.Near(x, y, z, tries == 0 ? 3 : 2) : new Goal.Any(gs), travel(b));
            if (s != Nav.State.MOVING) { if (++tries > 3) return fail(s == Nav.State.FAILED ? b.nav.why : "nothing to place it against"); b.log("place " + x + " " + y + " " + z + ": " + (s == Nav.State.FAILED ? b.nav.why : "") + " at " + b.me.x() + " " + b.me.y() + " " + b.me.z() + " " + s + ", sides " + gs.size() + ", target known " + b.mem.known(x, y, z) + ", floor " + b.mem.info(x, y - 1, z).id); b.nav.stop(); }
            return R.RUN;
        }
    }

    /** Pick up dropped things nearby. Never fails: missing a drop is not a disaster. */
    public static final class Collect extends Task {
        private final Predicate<String> want;
        private final double r, sx, sy, sz;
        private long until;
        private final int seconds;
        private final Set<Integer> skip = new HashSet<>();
        private int going = -1;
        /** The block that was broken: drops often stay in its pocket. */
        long from = Long.MIN_VALUE;
        private boolean stepped;
        private long began;
        private int settle;
        Collect at_(long p) { from = p; return this; }
        private Predicate<Sighting> leave = s -> false;
        /** Those stay where they lie. */
        Collect leave(Predicate<Sighting> p) { leave = p; return this; }
        public Collect(Brain b, Predicate<String> want, double r, int seconds) {
            super(b, "collect"); this.want = want; this.r = r; this.seconds = seconds;
            sx = b.me.x(); sy = b.me.y(); sz = b.me.z();
        }
        public R tick(Out out) {
            // the clock starts when it is our turn: this is often lined up behind the digging
            if (until == 0) { until = b.tick + seconds * 20L; began = b.tick; }
            if (b.tick > until || b.bag.free() == 0) return done("picked up what I could");
            Sighting t = null;
            double bd = r;
            boolean kelp = b.tasks().stream().anyMatch(q -> q instanceof Kelp);
            for (Sighting s : b.vision.sightings.values()) {
                if (!s.item || skip.contains(s.id) || !want.test(s.detail) || leave.test(s)) continue;
                if (!kelp && PathSearch.wet(b.mem.info(P.floor(s.x), P.floor(s.y) + 1, P.floor(s.z))) && PathSearch.wet(b.mem.info(P.floor(s.x), P.floor(s.y) + 2, P.floor(s.z)))) continue; // not worth a dive
                if (b.threats.waters() && (PathSearch.wet(b.mem.info(P.floor(s.x), P.floor(s.y), P.floor(s.z))) || PathSearch.wet(b.mem.info(P.floor(s.x), P.floor(s.y) - 1, P.floor(s.z))))) continue; // not with a drowned down there
                double d = Math.sqrt((s.x - sx) * (s.x - sx) + (s.y - sy) * (s.y - sy) + (s.z - sz) * (s.z - sz));
                if (d < bd) { bd = d; t = s; }
            }
            if (t == null) {
                // give drops a moment to come into view, looking down where they fell
                long t0 = b.tick - began;
                if (from == Long.MIN_VALUE && t0 > 22) return done("picked up drops");
                if (from != Long.MIN_VALUE && t0 < 13) { out.lookAt(b.me, P.x(from) + 0.5, P.y(from) + 0.15, P.z(from) + 0.5); return R.RUN; }
                // it may lie in a pocket we cannot see into: step up to it, that picks it up
                if (from != Long.MIN_VALUE && !stepped && Math.abs(P.y(from) - b.me.y()) < 2.6) {
                    Goal g = new Goal.Near(P.x(from), b.me.footY(), P.z(from), 1.5);
                    Nav.State s = walk(b, out, g, new Nav.Style());
                    if (s != Nav.State.MOVING || t0 > 60) { stepped = true; b.nav.stop(); }
                    return R.RUN;
                }
                if (stepped && t0 < 70 && ++settle < 8) return R.RUN;
                if (t0 > 24) return done("picked up drops");
                out.look = true; out.yaw = b.me.yaw(); out.pitch = 40;
                return R.RUN;
            }
            note = t.detail;
            at(t.x, t.y, t.z);
            if (going != t.id) { b.nav.stop(); going = t.id; }
            Goal g = new Goal.Near(P.floor(t.x), P.floor(t.y + 0.3), P.floor(t.z), 1.0);
            Nav.State s = walk(b, out, b.nav.goal() == null ? g : b.nav.goal(), new Nav.Style().dig(b.cfg.travelDig));
            if (s == Nav.State.FAILED) { skip.add(t.id); b.nav.stop(); }
            if (s == Nav.State.ARRIVED) {
                // last step by hand, then it should be in the bag
                double d = Math.hypot(t.x - b.me.x(), t.z - b.me.z());
                if (d > 0.4 && Math.abs(t.y - b.me.y()) < 1.3) { out.move(b.me, t.x - b.me.x(), t.z - b.me.z()); out.sneak = true; out.lookAt(b.me, t.x, t.y, t.z); }
                if (b.tick - t.seenTick > 12 || d < 0.6 && b.tick % 25 == 0) { b.vision.sightings.remove(t.id); b.nav.stop(); going = -1; }
            }
            return R.RUN;
        }
    }

    /** Get n more of something by finding and breaking blocks. */
    /** The right way to gather something. */
    static Task gather(Brain b, String block, String item, int n) {
        String p = Names.path(block);
        if (p.equals("kelp") || p.equals("kelp_plant")) return new Kelp(b, n);
        return item == null ? new Gather(b, block, n) : new Gather(b, block, item, n);
    }
    /** Cut kelp from the top of the water. The bot stays afloat; the cut pieces come up by themselves. */
    public static final class Kelp extends Task {
        private final int n, had;
        private long col = Long.MIN_VALUE, target;
        private int top, tries, legs, cut;
        private boolean there;
        private long work, wait;
        public Kelp(Brain b, int n) { super(b, "gather"); this.n = n; had = b.bag.count("minecraft:kelp"); note = "kelp"; dry = b.dryWater; been = b.lowGround; }
        String wish() { return "kelp"; }
        /** A sea goes on: a pond or a river ends a few steps further. */
        private boolean wide(double x, double z) { int n = 0; for (int k = 0; k < 8; k++) if (b.chart.land(x + Math.cos(k * Math.PI / 4) * 36, z + Math.sin(k * Math.PI / 4) * 36) < 0.35) n++; return n >= 3; }
        private static boolean kelp(Cells.Info i) { return i.id.equals("minecraft:kelp") || i.id.equals("minecraft:kelp_plant"); }
        private double course, fromX, fromZ;
        private int dive, noDive;
        private long diveAt;
        boolean diving() { return dive == 1; }
        /** Water and low ground I have looked at already, on this try or an earlier one: the same lake does not grow kelp the second time. */
        private final List<int[]> dry, been;
        /** The nearest wide water the map shows where I have not looked yet. */
        private int[] sea() {
            if (!b.chart.ready()) return null;
            int[] best = null; double bd = 1e9;
            for (int r = 24; r <= 124; r += 20) for (int k = 0; k < 16; k++) {
                double x = b.me.x() + Math.cos(k * Math.PI / 8) * r, z = b.me.z() + Math.sin(k * Math.PI / 8) * r;
                if (r >= bd || b.chart.land(x, z) > 0.25) continue;
                boolean seen = false;
                for (int[] d : dry) seen |= Math.hypot(d[0] - x, d[1] - z) < 40;
                if (!seen && wide(x, z)) { bd = r; best = new int[] {P.floor(x), P.floor(z)}; }
            }
            return best;
        }
        private void afloat(Out out) { if (b.me.eyesInWater() || b.me.inWater() && b.me.y() < top + 0.1) out.jump = true; }
        public void pause() { there = false; dive = 0; }
        /** Where the water over this kelp ends, or MIN when that is not known. */
        private int surface(int x, int y, int z) {
            for (int k = 0; k < 24; k++) { Cells.Info i = b.mem.info(x, y + k, z); if (!b.mem.known(x, y + k, z)) return Integer.MIN_VALUE; if (!PathSearch.wet(i) && !kelp(i)) return i.is(Cells.AIR) ? y + k - 1 : Integer.MIN_VALUE; }
            return Integer.MIN_VALUE;
        }
        public R tick(Out out) {
            int got = b.bag.count("minecraft:kelp") - had;
            note = got + "/" + n + " kelp";
            if (got >= n) { b.nav.stop(); return done("gathered " + got + " kelp"); }
            if (b.tick < wait) { afloat(out); out.look = true; out.yaw = b.me.yaw(); out.pitch = 30; return R.RUN; }
            if (cut > 0) { cut = 0; b.push(new Collect(b, s -> s.contains("kelp"), 9, 12), "kelp that floats up"); return R.RUN; }
            if (col == Long.MIN_VALUE) {
                double[] bd = {1e9};
                b.scanNear(Kelp::kelp, b.cfg.searchRadius, (p, d) -> {
                    if (d >= bd[0] || b.avoid.getOrDefault(P.pack(P.x(p), 0, P.z(p)), 0L) > b.tick) return;
                    int s = surface(P.x(p), P.y(p), P.z(p));
                    if (s == Integer.MIN_VALUE || P.y(p) < s - 3) return;
                    bd[0] = d; col = p; top = s;
                });
                if (col == Long.MIN_VALUE) {
                    // kelp is a thing of the sea, and the sea can be far: one long trip the same way, not circles round the house
                    if (Surface.deep(b)) { b.push(new Surface(b), "kelp grows out in the open"); return R.RUN; }
                    if (++legs > 34) return fail("I found no kelp that reaches near the surface");
                    if (legs == 1) {
                        // out into country I have not seen: away from the middle of everything I have looked at for this so far
                        course = b.heading;
                        double mx = 0, mz = 0; int n = 0;
                        for (List<int[]> l : List.of(dry, been)) for (int[] d : l) { mx += d[0]; mz += d[1]; n++; }
                        if (n > 2 && Math.hypot(mx / n - b.me.x(), mz / n - b.me.z()) > 20) course = Math.toDegrees(Math.atan2(mx / n - b.me.x(), b.me.z() - mz / n));
                        else if (n > 2) course = b.rnd.nextInt(360);
                    }
                    if (legs > 1 && legs % 4 == 1) { if (Math.hypot(b.me.x() - fromX, b.me.z() - fromZ) < 110) course += 100; }
                    if (legs % 4 == 1) { fromX = b.me.x(); fromZ = b.me.z(); }
                    int[] sea = sea();
                    if (sea != null) {
                        dry.add(sea);
                        Goto to = new Goto(b, sea[0], null, sea[1], 4);
                        to.stopOn = Kelp::kelp;
                        b.push(new Explore(b, 12, 1, course, Kelp::kelp).outside(), "a look round for kelp");
                        b.push(to.within(80), "open water on the map");
                        return R.RUN;
                    }
                    // no wide water on the map: down along the lowest land, past rivers, that is where the sea is
                    int[] low = b.chart.ready() ? b.chart.sea(been) : null;
                    if (low != null) {
                        been.add(low);
                        b.log("map: " + (low[2] == 1 ? "water at " : "low ground towards ") + low[0] + " " + low[1]);
                        Goto to = new Goto(b, low[0], null, low[1], 9);
                        to.stopOn = Kelp::kelp;
                        b.push(to.within(120), "downhill to the sea");
                        return R.RUN;
                    }
                    b.push(new Explore(b, 75, 1, course, Kelp::kelp).outside(), "looking for the sea");
                    return R.RUN;
                }
                b.nav.stop(); there = false; at(col);
            }
            int x = P.x(col), z = P.z(col);
            // the lowest piece in reach takes everything above it along; the root stays and grows again
            target = Long.MIN_VALUE;
            for (int y = top - 3; y <= top; y++) if (kelp(b.mem.info(x, y, z)) && (kelp(b.mem.info(x, y - 1, z)) || !kelp(b.mem.info(x, y + 1, z)))) { target = P.pack(x, y, z); break; }
            if (target == Long.MIN_VALUE) { col = Long.MIN_VALUE; b.avoid.put(P.pack(x, 0, z), b.tick + 6000); wait = b.tick + 22; cut = 1; return R.RUN; }
            if (!there) {
                Nav.State s = walk(b, out, new Goal.Any(List.of(new Goal.Near(x, top, z, 1.5), new Goal.Near(x, top + 1, z, 2.2))), new Nav.Style());
                afloat(out);
                if (s == Nav.State.ARRIVED) { there = true; work = b.tick; b.nav.stop(); }
                if (s == Nav.State.FAILED) { b.nav.stop(); b.avoid.put(P.pack(x, 0, z), b.tick + 6000); col = Long.MIN_VALUE; if (++tries > 10) return fail("cannot swim to the kelp: " + b.nav.why); }
                return R.RUN;
            }
            // the whole stalk at once: down along it, cut it just above the root, and everything floats up to me
            int base = top; while (base > top - 16 && kelp(b.mem.info(x, base - 1, z))) base--;
            boolean calm = b.me.health() > 13 && b.threats.nearest() > 14 && b.me.food() > 6;
            if (dive == 0 && noDive < 2 && calm && n - got > 3 && top - base >= 5 && b.me.air() >= b.me.maxAir() - 20 && b.mem.known(x, base - 1, z)) { dive = 1; diveAt = b.tick; }
            if (dive > 0) {
                note += dive == 1 ? ", diving to the root" : ", back up";
                double mx = x + 0.5 - b.me.x(), mz = z + 0.5 - b.me.z(), off = Math.hypot(mx, mz);
                if (dive == 1) {
                    if (b.me.air() < b.me.maxAir() * 0.5 || !calm || b.tick - diveAt > 170) { dive = 2; noDive++; return R.RUN; }
                    if (P.dist(P.pack(x, base + 1, z), b.me.x(), b.me.eyeY(), b.me.z()) < 3.6) {
                        if (!kelp(b.mem.info(x, base + 1, z))) { dive = 2; cut = 1; noDive = 0; b.avoid.put(P.pack(x, 0, z), b.tick + 6000); return R.RUN; }
                        b.hands.mine(out, x, base + 1, z);
                        return R.RUN;
                    }
                    out.sneak = true; out.look = true; out.yaw = Math.toDegrees(Math.atan2(-mx, mz)); out.pitch = 70;
                    if (off > 1.1) out.move(b.me, mx, mz); else if (off < 0.7) out.move(b.me, -mx, -mz);
                    return R.RUN;
                }
                out.jump = true;
                if (!b.me.eyesInWater() || b.tick - diveAt > 420) { dive = 0; if (cut > 0) { col = Long.MIN_VALUE; wait = b.tick + 50; } }
                return R.RUN;
            }
            afloat(out);
            if (Math.hypot(b.me.x() - x - 0.5, b.me.z() - z - 0.5) > 3) { there = false; return R.RUN; }
            // whatever piece of this plant is under the crosshair will do
            Avatar.Cross c = b.me.cross();
            int y = P.y(target);
            if (c != null && c.block() && c.x() == x && c.z() == z && kelp(b.mem.info(x, c.y(), z)) && c.y() > y) y = c.y();
            b.hands.mine(out, x, y, z);
            if (b.tick - work > 160) { there = false; b.avoid.put(P.pack(x, 0, z), b.tick + 6000); col = Long.MIN_VALUE; if (++tries > 10) return fail("cannot cut the kelp"); }
            return R.RUN;
        }
    }
    public static final class Gather extends Task {
        private int emptied;
        final Names.Want want;
        final int n;
        private final int had;
        private int broken, misses, digs;
        private long mining = Long.MIN_VALUE;
        private int work;
        private List<Long> targets = List.of();
        private boolean needCollect;
        private String mode = "";
        private long asked;
        private int dirX, dirZ, turns;
        private String replantSeed = "";
        private long replantAt;
        /** Break these blocks, count this item: for things whose drop has another name. */
        public Gather(Brain b, String block, String item, int n) {
            this(b, block, n, item);
        }
        public Gather(Brain b, String what, int n) { this(b, what, n, null); }
        String wish() { return want == null ? "" : String.valueOf(want.word); }
        private Gather(Brain b, String what, int n, String item) {
            super(b, "gather");
            want = item == null ? Names.want(what) : Names.want(what, item);
            this.n = n;
            had = b.bag.count(i -> want.item.test(i.id)); stored = store = inChests();
            if (want.ore) mode = b.cfg.oreSearch;
            else if (Set.of("minecraft:cobblestone", "minecraft:stone", "minecraft:cobbled_deepslate").contains(item == null ? Names.path(what).equals("stone") || Names.path(what).equals("cobblestone") ? "minecraft:cobblestone" : "" : item)) { mode = "strip"; want.bestY = Math.min(P.floor(b.me.y()) - 24, 40); } // there is always stone further down
            else if (what.equals("minecraft:obsidian") && b.me.dimension().equals("minecraft:overworld")) { mode = "strip"; want.bestY = -52; } // down there is the lava to make it from
            else if (want.bestY != 9999) mode = "strip";
            // in the Nether everything of rock comes out of a tunnel: out in the open the ghasts shoot
            if (b.me.dimension().equals("minecraft:the_nether") && ("" + what + " " + item).matches("(?s).*(netherrack|quartz|nether_gold|gold_nugget|magma|blackstone).*")) { mode = "strip"; want.bestY = b.me.y() < 24 ? Math.max(8, Math.min(13, P.floor(b.me.y()))) : Math.max(36, Math.min(100, P.floor(b.me.y()) - 3)); /* from 16 to 33 the lava sea is overhead or all round: under it or over it, never through */ }
            main = want.block;
            stone = Set.of("cobblestone", "stone", "cobbled_deepslate", "andesite", "diorite", "granite").contains(Names.path(what));
            side = want.ore && b.cfg.sideOres && b.me.dimension().equals("minecraft:overworld");
            if (side) want.block = main.or(i -> i.is(Cells.ORE) && can(i));
            leash = new double[] {b.me.x(), b.me.z(), b.cfg.searchRadius};
            start = Nav.feet(b.me, b.mem);
        }
        int enough = 9999;
        /** So many are really needed, the rest is for later. */
        Gather needs(int k) { enough = k; return this; }
        private final double[] leash;
        /** What this job is really after; other ores are only taken along when they are right here. */
        private Predicate<Cells.Info> main;
        private boolean side;
        private final int[] start;
        private boolean surveyed;
        private String giveUp = "";
        /** Not found: walk back to where the job began before reporting, so the bot is never left far out. */
        private R comeBack(String why) {
            if (Math.hypot(b.me.x() - leash[0], b.me.z() - leash[1]) < 12 || !b.me.openSky() && start[1] < b.me.y() - 6 || b.me.openSky() && P.y(b.skyPos) - start[1] > 6) return fail(why); // no digging back down for nothing
            giveUp = why;
            Goto back = new Goto(b, start[0], start[1], start[2], 4);
            back.stopOn = main;
            b.push(back, "back to where I started");
            return R.RUN;
        }
        /** Really in rock: no sky, and stone on most sides within a few steps. */
        private boolean enclosed() {
            if (b.me.openSky()) return false;
            int[] f = Nav.feet(b.me, b.mem);
            int sides = 0;
            for (int[] d : Avatar.FACE) if (d[1] == 0 && rockAhead(f, d[0], d[2])) sides++;
            boolean roof = false;
            for (int h = 2; h <= 8 && !roof; h++) { Cells.Info i = b.mem.info(f[0], f[1] + h, f[2]); roof = i.is(Cells.FULL) && !i.is(Cells.LEAVES | Cells.LOG); if (!b.mem.known(f[0], f[1] + h, f[2])) { roof = true; } }
            return roof && sides >= 1;
        }
        private boolean rockAhead(int[] f, int dx, int dz) {
            for (int k = 1; k <= 5; k++) { Cells.Info i = b.mem.info(f[0] + dx * k, f[1] + 1, f[2] + dz * k); if (i.is(Cells.FULL)) return i.hardness > 0.7f && Names.natural(i.id) && !i.is(Cells.LEAVES | Cells.LOG); }
            return false;
        }
        /** What was put away on the way counts too, or a trip to the chest would start the job over. */
        private int stored, store;
        private long storeAt;
        private int inChests() { int k = 0; for (var e : b.chests.totals(b.me.dimension()).entrySet()) if (want.item.test(e.getKey())) k += e.getValue(); return k; }
        /** Trees, plants, sand and the like, up in the open. */
        boolean surface() { return want.tree || want.crop || !want.ore && !mode.equals("strip"); }
        int got() {
            if (b.tick - storeAt > 100) { storeAt = b.tick; store = inChests(); }
            return Math.max(0, b.bag.count(i -> want.item.test(i.id)) - had + store - stored);
        }
        public void pause() { b.nav.stop(); }
        // --- one tree at a time
        private final Set<Long> tree = new LinkedHashSet<>();
        private long base = Long.MIN_VALUE;
        private String treeId = "";
        private int felled;
        private boolean huge;
        /** Every log joined to this one that has been seen, branches included. */
        private void flood(long from) {
            Deque<Long> q = new ArrayDeque<>();
            q.add(from);
            Set<Long> seen = new HashSet<>();
            while (!q.isEmpty() && seen.size() < 600) {
                long p = q.poll();
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    long k = P.add(p, dx, dy, dz);
                    Cells.Info i = b.mem.info(P.x(k), P.y(k), P.z(k));
                    if (!i.id.equals(treeId) || b.scaffold.contains(k) || !seen.add(k)) continue;
                    tree.add(k);
                    ever.add(k);
                    q.add(k);
                }
            }
            if (felled + tree.size() > b.cfg.maxTreeLogs) huge = true;
        }
        private void startTree(long p) {
            treeId = b.mem.info(P.x(p), P.y(p), P.z(p)).id;
            tree.clear();
            ever.clear(); felled = 0; huge = false; retried = false; base = p;
            tree.add(p);
            flood(p);
            for (long k : tree) if (P.y(k) < P.y(base)) base = k;
        }
        private boolean inTree() { return want.tree && b.cfg.fellWholeTree && !huge && !tree.isEmpty(); }
        /** Take our own steps down again, top one first. True while busy with it. */
        private boolean clearScaffold(Out out) {
            Avatar a = b.me;
            while (!b.scaffold.isEmpty()) {
                long top = Long.MIN_VALUE;
                for (long p : b.scaffold) if (top == Long.MIN_VALUE || P.y(p) > P.y(top)) top = p;
                int x = P.x(top), y = P.y(top), z = P.z(top);
                if (b.mem.info(x, y, z).height <= 0 || b.avoid.getOrDefault(top, 0L) > b.tick || P.dist(top, a.x(), a.y(), a.z()) > 24) { b.scaffold.remove(top); scaffoldWork = 0; continue; }
                note += ", taking my steps down";
                if (++scaffoldWork > 400) { skip(top); continue; }
                if (P.floor(a.x()) == x && P.floor(a.z()) == z && a.footY() == y + 1) { b.nav.stop(); if (a.onGround()) b.hands.mine(out, x, y, z); return true; }
                b.push(new Mine(b, x, y, z), "taking my steps down");
                scaffoldWork += 100;
                return true;
            }
            return false;
        }
        private int scaffoldWork;
        private long lookUpUntil;
        private boolean treeOver(Out out) {
            if (base == Long.MIN_VALUE) return false;
            // one look up the trunk line: anything left above?
            if (lookUpUntil == 0) lookUpUntil = b.tick + 14;
            if (b.tick < lookUpUntil) {
                out.lookAt(b.me, P.x(base) + 0.5, Math.max(P.y(base) + 5, b.me.eyeY() + 3), P.z(base) + 0.5);
                out.pitch = Math.max(-70, out.pitch);
                for (int h = 0; h < 18; h++) for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                    long k = P.add(base, dx, h, dz);
                    if (b.scaffold.contains(k) || !b.mem.info(P.x(k), P.y(k), P.z(k)).id.equals(treeId) || realTree(P.x(k), P.y(k), P.z(k)) != 2) continue;
                    if (!retried) b.avoid.remove(k); // one more go at anything we gave up on
                    tree.add(k);
                }
                for (long k : ever) if (b.mem.info(P.x(k), P.y(k), P.z(k)).id.equals(treeId) && !b.scaffold.contains(k)) { if (!retried) b.avoid.remove(k); tree.add(k); }
                retried = true;
                if (inTree() && find().isEmpty()) tree.clear();
                if (inTree()) lookUpUntil = 0;
                return true;
            }
            if (clearScaffold(out)) return true;
            b.bag.logsAsBlocks = false;
            long at = base;
            base = Long.MIN_VALUE;
            lookUpUntil = 0;
            leafOk = false;
            b.hands.throughLeaves = false;
            String sapling = Names.saplingFor(treeId);
            b.push(new Collect(b, s -> want.item.test(s) || s.endsWith("_sapling") || s.endsWith("apple") || s.endsWith("stick"), 9, 15), "drops");
            needCollect = false;
            Cells.Info soil = b.mem.info(P.x(at), P.y(at) - 1, P.z(at));
            if (b.cfg.replantTrees && !sapling.isEmpty() && b.bag.count(sapling) > 0 && (Names.path(soil.id).contains("dirt") || Names.path(soil.id).equals("grass_block") || Names.path(soil.id).equals("podzol")))
                b.push(new Place(b, sapling, P.x(at), P.y(at), P.z(at), true), "replanting");
            return true;
        }
        private boolean wentDown, stone;
        private final Set<Long> ever = new LinkedHashSet<>();
        private boolean retried;
        private long next = Long.MIN_VALUE, planFor = Long.MIN_VALUE;
        /** This tree has logs that can only be had by breaking leaves. */
        private boolean leafOk;
        private boolean canGet(long p, double reach) { return want.block.test(b.mem.info(P.x(p), P.y(p), P.z(p))) && Goal.aim(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), P.x(p), P.y(p), P.z(p), reach, leafOk, Long.MIN_VALUE) != null; }
        /** Lowest log of this trunk that we know of, or one above it: where a person starts. */
        private boolean low(long p) { return !b.mem.info(P.x(p), P.y(p) - 1, P.z(p)).is(Cells.LOG) || !b.mem.info(P.x(p), P.y(p) - 2, P.z(p)).is(Cells.LOG); }
        private int toolTries, toolsMade;
        private long lastDug = Long.MIN_VALUE, checking = Long.MIN_VALUE, checkUntil;
        /** Make the tool ourselves when the materials are in the bag or in chests we know. */
        private boolean makeTool(int cell, String kind) {
            if (b.recipes == null || kind.isEmpty() || toolTries >= 2 || toolsMade >= 12) return false;
            for (String m : new String[] {"stone", "wooden", "iron", "diamond"}) {
                String id = "minecraft:" + m + "_" + kind;
                if (cell > 0 && !b.me.harvestsWith(cell, id)) continue;
                Recipes.Plan p = b.recipes.solve(id, 1, b.owned(true));
                if (!p.complete() || !p.byHand()) continue;
                toolTries++;
                b.push(new Craft(b, id, 1, 0), "need a " + kind + " for " + want.word);
                return true;
            }
            return false;
        }
        /** How many jobs started this one just to get materials. Keeps "get wood to get stone to get iron" from going round for ever. */
        private int depth, trips;
        private Gather deeper(int d) { depth = d; return this; }
        /**
         * Nothing to make the tool from yet: fetch it the way a new player does. Wood first, then stone with a
         * wooden pickaxe, then iron with a stone one. Only what the job really needs.
         */
        private boolean fetchForTool(int cell, String kind) {
            if (b.recipes == null || !kind.equals("pickaxe") || depth >= 3 || trips >= 4) return false;
            String tier = null;
            for (String m : new String[] {"wooden", "stone", "iron"}) if (cell == 0 || b.me.harvestsWith(cell, "minecraft:" + m + "_" + kind)) { tier = m; break; }
            if (tier == null) return false;
            Map<String, Integer> own = b.owned(true);
            int planks = 0;
            for (var e : own.entrySet()) {
                String id = Names.path(e.getKey());
                if (id.endsWith("_planks")) planks += e.getValue();
                else if (id.endsWith("_log") || id.endsWith("_stem")) planks += 4 * e.getValue();
                else if (id.equals("stick")) planks += Math.min(4, e.getValue() / 2);
            }
            String what = null;
            int k = 0;
            if (tier.equals("iron") && own.getOrDefault("minecraft:iron_ingot", 0) + own.getOrDefault("minecraft:raw_iron", 0) < 3) { what = "minecraft:iron_ore"; k = 3; }
            else if (tier.equals("iron") && own.getOrDefault("minecraft:furnace", 0) == 0 && own.getOrDefault("minecraft:cobblestone", 0) < 8) { what = "cobblestone"; k = 8; }
            else if (tier.equals("stone") && own.getOrDefault("minecraft:cobblestone", 0) < 3) { what = "cobblestone"; k = 3; }
            else if (planks < 12) { what = "logs"; k = 3; }
            if (what == null) return false;
            trips++;
            toolTries = 0; // new materials, so it is worth trying again
            b.push(new Gather(b, what, k).deeper(depth + 1), "to make a " + tier + " " + kind);
            return true;
        }
        private long ironAt;
        /** Three pieces of iron, something to burn and a furnace or the stones for one: better tools now, not after the shift. */
        private boolean ironPick() {
            if (b.hasTask("smelt_many")) return false; // the furnaces are busy with something else, and their iron is spoken for
            if (!sealed && want.word.contains("iron") && b.hasTask("get")) return false; // that iron has a purpose already
            if (b.recipes == null || !want.ore && !sealed || depth > 0 || b.tick < ironAt || !b.me.onGround() || b.threats.near()) return false;
            ironAt = b.tick + 60;
            if (b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap() && i.left() > 20) > 0 || b.bag.count("minecraft:raw_iron") + b.bag.count("minecraft:iron_ingot") < 3) return false;
            Map<String, Integer> have = b.owned(false);
            Recipes.Plan p = b.recipes.solve("minecraft:iron_pickaxe", 1, have);
            if (!p.complete() || !p.byHand()) return false;
            if (b.bag.count("minecraft:iron_ingot") < 3 && (b.bag.count(i -> Resolver.burn(i.id) >= 1 && !p.used.containsKey(i.id)) == 0 || b.bag.count("minecraft:furnace") == 0 && b.bag.count("minecraft:cobblestone") < 12 && station(b, Cells.FURNACE, 24) == Long.MIN_VALUE)) return false;
            // no trip up into the night for a table
            int planks = 0;
            for (var e : have.entrySet()) planks += Names.isLog(e.getKey()) ? 4 * e.getValue() : e.getKey().endsWith("_planks") ? e.getValue() : 0;
            if (b.bag.count("minecraft:crafting_table") == 0 && station(b, Cells.WORKBENCH, 24) == Long.MIN_VALUE && planks < 4 + (have.getOrDefault("minecraft:stick", 0) < 2 ? 2 : 0)) return false;
            if (b.chests.total("minecraft:iron_pickaxe", b.me.dimension()) > 0) return false; // there is one at home already
            ironAt = b.tick + 2400;
            b.nav.stop();
            b.push(new Collect(b, i -> i.endsWith("furnace") || i.endsWith("crafting_table"), 6, 5), "my things");
            b.push(new Craft(b, "minecraft:iron_pickaxe", 1, 0).within(150), "a better pickaxe first");
            return true;
        }
        private long haul;
        /** The job is done, but good ore I have seen lies close by: that comes along before the long way up. */
        private boolean hauling() {
            if (haul < 0) return false;
            Avatar a = b.me;
            boolean fit = b.bag.free() > 3 && a.health() > 10 && a.food() > 6 && !a.openSky() && b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap() && i.left() > 60) > 0;
            if (haul == 0) {
                if (!fit || !want.ore || !side || sealed || depth > 0 || !Surface.deep(b)) { haul = -1; return false; }
                haul = b.tick; gained = b.tick; misses = 0;
                main = i -> i.is(Cells.ORE) && (i.id.contains("iron") || i.id.contains("diamond") || i.id.contains("gold") || i.id.contains("emerald") || i.id.contains("coal") || i.id.contains("zinc") || i.id.contains("redstone")) && can(i) && b.worthTaking(i.id);
                want.block = main;
                targets = List.of(); b.nav.stop();
                b.log("gather: enough " + want.word + ", " + find().size() + " more good ores close by");
            }
            if (!fit || b.tick - haul > 3600 || mining == Long.MIN_VALUE && targets.isEmpty() && find().isEmpty()) { haul = -1; b.nav.stop(); return false; }
            note = "good ore close by, before I go up";
            return true;
        }
        private String world = "";
        public R tick(Out out) {
            // driven out through the portal: what I was after is on the other side
            if (world.isEmpty()) world = b.me.dimension(); else if (!world.equals(b.me.dimension())) return fail("I am not in " + world + " any more");
            R r = work(out);
            return r == R.FAIL && haul != 0 && got() >= n ? done("got " + got() + " " + want.word) : r;
        }
        private R work(Out out) {
            if (mining == Long.MIN_VALUE && ironPick()) return R.RUN;
            if (b.oreGone != Long.MIN_VALUE && mining == Long.MIN_VALUE) { if (P.dist(b.oreGone, b.me.x(), b.me.y(), b.me.z()) < 8 && !needCollect) { lastDug = b.oreGone; needCollect = true; } b.oreGone = Long.MIN_VALUE; }
            int g = got();
            note = g + "/" + n + " " + want.word;
            if (!giveUp.isEmpty()) {
                if (find().stream().noneMatch(p -> main.test(b.mem.info(P.x(p), P.y(p), P.z(p)))) || giveUp.startsWith("told")) return fail(giveUp);
                giveUp = ""; digs = 0; lost = 0; // saw some on the way back
            }
            if (want.tree && mining == Long.MIN_VALUE && !inTree() && treeOver(out)) return R.RUN;
            if (g >= n && !inTree() && needCollect && b.bag.free() > 0 && want.ore) { needCollect = false; b.push(new Collect(b, want.item.or(Names::fromOre), 7, 8).at_(lastDug), "drops"); return R.RUN; } // nothing stays lying there
            if (g >= n && !inTree() && !hauling()) { b.bag.logsAsBlocks = false; return done("got " + g + " " + want.word); }
            // more than was asked for is a bonus: never worth a trip for a chest or the last of the pickaxe
            if (g >= enough && !inTree() && mining == Long.MIN_VALUE && want.ore && (b.bag.free() <= 1 || b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap() && i.left() > 12) == 0)) return done("got " + g + " " + want.word + ", that is enough");
            // nor is it worth walking half round the world
            if (g >= enough && g < n && b.tick % 20 == 0 && !inTree() && mining == Long.MIN_VALUE && want.ore && targets.isEmpty() && b.home != null && b.home.dim().equals(b.me.dimension())
                    && (Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) > 130 || b.tick - startTick > 9000 && g >= enough + 6) && find().isEmpty()) return done("got " + g + " " + want.word + ", that will do, home is far");
            if (b.bag.free() == 0 && emptied < 2 && b.worths.known() && !inTree()) { emptied++; b.push(new Toss(b).cheap(Math.min(16, b.worths.value(want.word, Math.min(64, n)))), "room for " + want.word); return R.RUN; }
            if (b.bag.free() == 0) return fail("bag is full, got " + g + "/" + n + " " + want.word);
            if (mining != Long.MIN_VALUE) {
                int x = P.x(mining), y = P.y(mining), z = P.z(mining);
                Cells.Info i = b.mem.info(x, y, z);
                boolean gone = !want.block.test(i);
                if (gone) {
                    gained = b.tick;
                    mining = Long.MIN_VALUE;
                    broken++;
                    misses = 0;
                    lastDug = P.pack(x, y, z);
                    if (want.tree) { felled++; tree.remove(P.pack(x, y, z)); flood(P.pack(x, y, z)); if (y < P.y(base)) base = P.pack(x, y, z); }
                    needCollect = true;
                    if (!replantSeed.isEmpty() && b.bag.count(replantSeed) > 0) { b.push(new Place(b, replantSeed, x, y, z, true), "replanting"); replantSeed = ""; return R.RUN; }
                }
                else if (Goal.aim(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), x, y, z, b.me.reach() - 0.1, leafOk, Long.MIN_VALUE) != null) {
                    if (want.crop) replantSeed = Names.seedFor(i.id);
                    // decide what comes next while this one is still cracking
                    if (planFor != mining || b.tick % 10 == 0) { planFor = mining; next = inReach(want.tree ? 4.3 : 3.4, mining); }
                    if (next != Long.MIN_VALUE && !want.block.test(b.mem.info(P.x(next), P.y(next), P.z(next)))) next = Long.MIN_VALUE;
                    b.hands.throughLeaves = leafOk;
                    b.hands.mine(out, x, y, z, next);
                    if (++work > 60 && b.hands.idle() > 45) { skip(mining); mining = Long.MIN_VALUE; }
                    return R.RUN;
                }
                else mining = Long.MIN_VALUE;
                g = got();
            }
            // something else in arm's reach? take it before walking
            // the one we had in mind, if it is still good; otherwise look again
            double far = want.tree ? tree.isEmpty() ? 2.3 : 4.3 : b.nav.state == Nav.State.MOVING ? 3.1 : 3.4;
            long go = next != Long.MIN_VALUE && planFor == lastDug && ok(next) && canGet(next, b.me.reach() - 0.1) ? next : inReach(far, Long.MIN_VALUE);
            next = Long.MIN_VALUE;
            if (go != Long.MIN_VALUE) return begin(out, go);
            if (needCollect && !inTree()) { needCollect = false; b.push(new Collect(b, want.crop ? s -> true : want.ore ? want.item.or(Names::fromOre) : want.item, want.tree ? 9 : 7, 12).at_(lastDug), "drops"); return R.RUN; }
            if (b.nav.state != Nav.State.MOVING || targets.isEmpty() || b.tick % 100 == 0) {
                List<Long> t = sealed && b.me.openSky() ? List.of() : find(); // a night job: under ground or not at all
                if (sealed && !t.isEmpty()) { t = new ArrayList<>(t); t.removeIf(p -> P.dist(p, b.me.x(), b.me.y(), b.me.z()) > 22); }
                // the order changes with every step: keep to the first choice unless something clearly nearer turns up
                boolean same = !targets.isEmpty() && b.nav.state == Nav.State.MOVING;
                for (long p : targets) if (!ok(p) || !want.block.test(b.mem.info(P.x(p), P.y(p), P.z(p)))) same = false;
                if (same && !t.isEmpty() && P.dist(t.get(0), b.me.x(), b.me.y(), b.me.z()) < 0.5 * P.dist(targets.get(0), b.me.x(), b.me.y(), b.me.z())) same = false;
                if (!same && !t.equals(targets)) { targets = t; b.nav.stop(); }
            }
            if (targets.isEmpty() && !tree.isEmpty()) { tree.clear(); return R.RUN; } // the rest of it is out of reach for good
            if (!inTree() && b.me.onGround() && !b.me.inWater() && (targets.isEmpty() || P.dist(targets.get(0), b.me.x(), b.me.y(), b.me.z()) > 4)) {
                // what I am standing on is some of it too: one step off it, and then it is in reach like any other
                long u = P.pack(P.floor(b.me.x()), b.me.footY() - 1, P.floor(b.me.z()));
                if (want.block.test(b.mem.info(P.x(u), P.y(u), P.z(u))) && b.avoid.getOrDefault(u, 0L) <= b.tick && fine(u)) {
                    if (u != asideFor) { asideFor = u; asides = 0; b.nav.stop(); }
                    if (asides++ < 120) {
                        Nav.State s = walk(b, out, new Goal.Away(new double[][] {{P.x(u) + 0.5, P.z(u) + 0.5}}, 1.1), new Nav.Style().dig(true));
                        if (s == Nav.State.FAILED) asides = 120;
                        if (s != Nav.State.MOVING) b.nav.stop();
                        return R.RUN;
                    }
                    skip(u); b.nav.stop();
                }
            }
            if (targets.isEmpty() && haul > 0) return R.RUN;
            if (targets.isEmpty()) return search(out);
            if (stone && !wentDown && n - g > 6 && b.me.openSky() && b.mineNear(70) && P.dist(targets.get(0), b.me.x(), b.me.y(), b.me.z()) > 6) {
                // there is a mine with rock on all sides: no new hole in the hillside
                wentDown = true;
                b.nav.stop();
                b.push(new WayBack(b, b.mine), "stone from the mine");
                return R.RUN;
            }
            // swimming under a trunk that is cut off too high: that does not get any better, all of it is left alone
            if (want.tree && b.me.inWater() && !b.hands.gaining() && b.tick - gained > 500) {
                gained = b.tick; int px = P.x(targets.get(0)), pz = P.z(targets.get(0));
                for (var e : b.mem.notable.long2IntEntrySet()) if (want.block.test(b.mem.cells.info(e.getIntValue())) && Math.hypot(P.x(e.getLongKey()) - px, P.z(e.getLongKey()) - pz) < 4) b.avoid.put(e.getLongKey(), b.tick + 24000);
                b.log("gather: that tree at " + px + " " + pz + " stands in the water and I do not reach it, another one");
                tree.clear(); base = Long.MIN_VALUE; targets = List.of(); b.nav.stop();
                return R.RUN;
            }
            if (b.tick - gained > 1800) {
                // two minutes of walking about and nothing to show for it
                gained = b.tick;
                for (long p : targets) skip(p);
                b.log("gather: leaving " + P.str(targets.get(0)) + " alone, I am getting nowhere with it");
                targets = List.of(); b.nav.stop();
                if (++misses > 8) return fail("I can see some but cannot get to it");
                return R.RUN;
            }
            boolean high = inTree() && P.y(targets.get(0)) > b.me.y() + 2;
            b.bag.logsAsBlocks = inTree();
            // steps to reach the top are made from what just fell
            if (high && needCollect && b.bag.countBuilding() < 5) { needCollect = false; b.push(new Collect(b, want.item, 9, 10).at_(P.add(base, 0, 0, 0)), "wood to stand on"); return R.RUN; }
            List<Goal.Reach> gs = new ArrayList<>();
            if (want.tree && !inTree()) {
                // go for the foot of the trunk, from under the canopy
                List<Long> feet = new ArrayList<>();
                for (long p : targets) { long q = p; for (int k = 0; k < 20 && b.mem.info(P.x(q), P.y(q) - 1, P.z(q)).is(Cells.LOG); k++) q = P.add(q, 0, -1, 0); if (!feet.contains(q) && ok(q)) feet.add(q); }
                if (!feet.isEmpty() && !feet.equals(targets)) { targets = feet; b.nav.stop(); }
            }
            for (long p : targets) gs.add(new Goal.Reach(P.x(p), P.y(p), P.z(p), want.tree && !inTree() ? 2.7 : 4.1, b.mem, leafOk));
            at(targets.get(0));
            Nav.Style st = travel(b).dig(true).place(high || b.cfg.travelPlace && !want.tree);
            st.noLeaves = want.tree && !leafOk;
            if (st.noLeaves) st.dig = false; // walk in under the canopy, do not dig in
            st.brief = want.tree && inTree();
            Nav.State s = walk(b, out, new Goal.Any(gs), st);
            if (s == Nav.State.ARRIVED) {
                long p = inReach(b.me.reach() - 0.1, Long.MIN_VALUE);
                b.nav.stop();
                if (p != Long.MIN_VALUE) return begin(out, p);
                for (long q : targets) if (P.dist(q, b.me.x(), b.me.eyeY(), b.me.z()) < 6) skip(q);
                targets = List.of();
            } else if (s == Nav.State.FAILED && want.tree && !leafOk) {
                leafOk = true; // no clean way in: now a leaf or two may go
                b.nav.stop();
            } else if (s == Nav.State.FAILED) {
                for (long p : targets) skip(p);
                leafOk = false;
                targets = List.of();
                b.nav.stop();
                if (++misses > 8) return fail("I can see some but cannot get to it: " + b.nav.why);
            }
            return R.RUN;
        }
        private R begin(Out out, long p) {
            if (want.tree && !inTree() && realTree(P.x(p), P.y(p), P.z(p)) == 1) {
                // look up the trunk before the first swing: is this a tree at all?
                if (checking != p) { checking = p; checkUntil = b.tick + 24; }
                if (b.tick > checkUntil) { skip(p); return R.RUN; }
                out.lookAt(b.me, P.x(p) + 0.5, P.y(p) + 2 + (24 - (checkUntil - b.tick)) * 0.25, P.z(p) + 0.5);
                b.attend(P.x(p) + 0.5, P.y(p) + 3.5, P.z(p) + 0.5);
                return R.RUN;
            }
            int c = b.mem.cell(P.x(p), P.y(p), P.z(p));
            if (Radiation.hot(b.mem.cells.info(c).id) && Radiation.worn(b) < 4) return fail("I need the whole radiation suit on for " + b.mem.cells.info(c).id);
            if (!b.bag.canHarvest(c) && (makeTool(c, b.mem.cells.info(c).tool) || fetchForTool(c, b.mem.cells.info(c).tool))) return R.RUN;
            if (!b.bag.canHarvest(c) && side && !main.test(b.mem.cells.info(c))) { b.avoid.put(p, b.tick + 24000); return R.RUN; }
            // the pickaxe is there and good enough: something was just being moved about in the bag
            if (!b.bag.canHarvest(c) && can(b.mem.cells.info(c)) && fumble++ < 40) { b.rest(out); return R.RUN; }
            // earth by the stack: a shovel is one stone and two sticks and four times as fast as the hand
            if (b.mem.cells.info(c).tool.equals("shovel") && !shovelled && n - got() >= 20 && b.recipes != null && b.bag.count(i -> i.kind.equals("shovel") && !i.spent()) == 0) {
                shovelled = true;
                for (String q : List.of("minecraft:iron_shovel", "minecraft:stone_shovel")) if (b.chests.total(q, b.me.dimension()) > 0 && b.home != null && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) < 40) { b.push(new Withdraw(b, q, 1, null).within(120), "a shovel for that"); return R.RUN; }
                if (makeTool(0, "shovel")) return R.RUN;
            }
            if (!b.bag.canHarvest(c)) return fail("I need a better " + (b.mem.cells.info(c).tool.isEmpty() ? "tool" : b.mem.cells.info(c).tool) + " for " + b.mem.cells.info(c).id);
            if (want.tree && b.cfg.fellWholeTree && !tree.contains(p)) { b.scaffold.clear(); startTree(p); }
            if (plug(p)) return R.RUN;
            mining = p;
            work = 0;
            at(p);
            b.nav.stop();
            b.hands.throughLeaves = leafOk;
            b.hands.mine(out, P.x(p), P.y(p), P.z(p)); // no idle tick between blocks
            return R.RUN;
        }
        private long greenAt = -99;
        private boolean greens;
        private boolean green() { if (b.tick - greenAt > 20) { greenAt = b.tick; greens = b.green() && b.me.openSky(); } return greens; }
        private void skip(long p) { b.avoid.put(p, b.tick + 3600); }
        private boolean ok(long p) { return fine(p) && !underMe(p); }
        private boolean underMe(long p) { return P.floor(b.me.x()) == P.x(p) && P.floor(b.me.z()) == P.z(p) && P.y(p) == b.me.footY() - 1; }
        /** What I am here for may touch water when I can wall that off first: no vein is left half done for a trickle. */
        private boolean canPlug(long p) {
            if (!want.ore || !main.test(b.mem.info(P.x(p), P.y(p), P.z(p))) || !b.mem.info(P.x(p), P.y(p), P.z(p)).is(Cells.ORE) || b.bag.countBuilding() < 6 || b.me.eyesInWater()) return false;
            int n = 0; for (int[] d : Avatar.FACE) if (PathSearch.wet(b.mem.info(P.x(p) + d[0], P.y(p) + d[1], P.z(p) + d[2]))) { n++; if (plugs.getOrDefault(P.add(p, d[0], d[1], d[2]), 0) >= 2) n += 2; }
            return n <= 3;
        }
        private final Map<Long, Integer> plugs = new HashMap<>();
        /** The water beside it shut off before it is broken. */
        private boolean plug(long p) {
            if (b.me.openSky() || !canPlug(p)) return false;
            for (int[] d : Avatar.FACE) {
                long q = P.add(p, d[0], d[1], d[2]);
                if (!PathSearch.wet(b.mem.info(P.x(q), P.y(q), P.z(q))) || plugs.getOrDefault(q, 0) >= 2) continue;
                plugs.merge(q, 1, Integer::sum);
                b.nav.stop();
                b.push(new Place(b, b.bag.building(), P.x(q), P.y(q), P.z(q), false).within(9), "the water shut off first");
                return true;
            }
            return false;
        }
        private int asides; private long asideFor = Long.MIN_VALUE;
        private boolean fine(long p) {
            int x = P.x(p), y = P.y(p), z = P.z(p);
            if (b.shut(p) || !want.crop && b.care().at(x, y, z, b.mem.info(x, y, z)) > (want.tree ? 299 : Care.gain(b.mem.info(x, y, z)))) return false;
            // down in the mine a piece up on the hill, or half a map away, is no reason to leave
            if ((want.ore || stone) && !b.me.openSky() && Surface.deep(b) && P.dist(p, b.me.x(), b.me.y(), b.me.z()) > (haul > 0 || stone ? 22 : 30)) return false;
            if (green() && b.hollow(x, y, z)) return false; // not down a hole with empty hands
            if ((sealed || side && !main.test(b.mem.info(x, y, z))) && b.mem.info(x, y, z).is(Cells.ORE) && !b.worthTaking(b.mem.info(x, y, z).id)) return false;
            if (side && !main.test(b.mem.info(x, y, z))) {
                // in passing only: coal and diamonds are worth some steps, the rest what the arm reaches
                String o = b.mem.info(x, y, z).id;
                if (P.dist(p, b.me.x(), b.me.eyeY(), b.me.z()) > (o.contains("diamond") ? 16 : o.contains("iron") ? 11 : o.contains("coal") ? 6.5 : 4)) return false;
            }
            // real trees may go anywhere
            if (inTree() ? !tree.contains(p) : want.tree && (b.scaffold.contains(p) || realTree(x, y, z) == 0)) return false;
            if (!want.crop && sunken(p)) return false;
            // breaking it would let the water in on me: not for something that is only in passing
            if ((want.ore || stone) && (!b.me.openSky() || !main.test(b.mem.info(x, y, z)))) { boolean wet = false; for (int[] d : Avatar.FACE) wet |= b.mem.info(x + d[0], y + d[1], z + d[2]).is(Cells.WATER); if (wet && !canPlug(p)) return false; }
            if (b.threats.waters() && b.mem.info(x, y, z).height > 0) for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) if (PathSearch.wet(b.mem.info(x + dx, y, z + dz)) || PathSearch.wet(b.mem.info(x + dx, y + 1, z + dz))) return false;
            // breaking it must not let lava out, and never dig the block we stand on
            if (!want.crop) for (int[] d : Avatar.FACE) if (b.mem.info(x + d[0], y + d[1], z + d[2]).is(Cells.LAVA)) return false;
            return true;
        }
        static boolean deepWater(Brain b, int x, int y, int z) { String l = b.mem.info(x, y, z).prop("level"); return (l.isEmpty() || l.equals("0")) && PathSearch.wet(b.mem.info(x, y, z)) && PathSearch.wet(b.mem.info(x, y - 1, z)) && (PathSearch.wet(b.mem.info(x, y - 2, z)) || PathSearch.wet(b.mem.info(x, y + 1, z))); }
        /** Under water, with no air to be had close by: not worth drowning for. */
        private boolean sunken(long p) {
            int x = P.x(p), y = P.y(p), z = P.z(p);
            // next to deep water what falls out of it is gone, and going after it is how people drown
            if (!want.tree) for (int[] d : Avatar.FACE) if (d[1] == 0 && deepWater(b, x + d[0], y, z + d[2])) return true;
            boolean wet = false;
            for (int[] d : Avatar.FACE) { Cells.Info i = b.mem.info(x + d[0], y + d[1], z + d[2]); if (PathSearch.wet(i)) wet = true; else if (i.is(Cells.AIR) && b.mem.known(x + d[0], y + d[1], z + d[2])) return false; }
            if (!wet) return false;
            if (!main.test(b.mem.info(x, y, z))) { b.avoid.put(p, b.tick + 72000); return true; }
            for (int r = 1; r <= 2; r++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) for (int dy = 0; dy <= r; dy++) if (b.mem.known(x + dx, y + dy, z + dz) && b.mem.info(x + dx, y + dy, z + dz).is(Cells.AIR)) return false;
            b.avoid.put(p, b.tick + 72000);
            return true;
        }
        /** 2 = leaves seen on it, 0 = no leaves (a cabin or a pillar), 1 = top not seen yet. */
        private int realTree(int x, int y, int z) {
            for (int h = 0; h < 16; h++) {
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) if (b.mem.info(x + dx, y + h, z + dz).is(Cells.LEAVES)) return 2;
                if (h > 0 && !b.mem.known(x, y + h, z)) return 1;
                if (h > 0 && !b.mem.info(x, y + h, z).is(Cells.LOG)) return 0;
            }
            return 2;
        }
        /** Best block to take from where we stand. @param ghost one that is about to be gone, or MIN_VALUE */
        private long inReach(double reach, long ghost) {
            Avatar a = b.me;
            if (!a.onGround() && !a.inWater() && ghost == Long.MIN_VALUE) return Long.MIN_VALUE;
            double fromYaw = a.yaw(), fromPitch = a.pitch();
            long best = Long.MIN_VALUE;
            double bd = 1e9;
            int x = P.floor(a.x()), y = P.floor(a.eyeY()), z = P.floor(a.z());
            for (int dy = -4; dy <= 5; dy++) for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx + dy * dy + dz * dz > 25) continue;
                Cells.Info i = b.mem.info(x + dx, y + dy, z + dz);
                if (!want.block.test(i)) continue;
                long p = P.pack(x + dx, y + dy, z + dz);
                if (p == ghost || !ok(p) || want.tree && tree.isEmpty() && !low(p)) continue;
                double[] to = Goal.aim(b.mem, a.x(), a.eyeY(), a.z(), x + dx, y + dy, z + dz, reach, leafOk, ghost);
                if (to == null) continue;
                // little turning beats little distance: that is what keeps a rhythm
                double hx = to[0] - a.x(), hy = to[1] - a.eyeY(), hz = to[2] - a.z(), flat = Math.hypot(hx, hz);
                double turn = Math.hypot(flat < 0.4 ? 0 : Head.wrap(Math.toDegrees(Math.atan2(-hx, hz)) - fromYaw), -Math.toDegrees(Math.atan2(hy, flat)) - fromPitch);
                double d = Math.sqrt(hx * hx + hy * hy + hz * hz) * 0.6 + turn * 0.035;
                if (want.tree) d += dy * 1.5; // bottom first
                if (d < bd) { bd = d; best = p; }
            }
            return best;
        }
        private List<Long> find() {
            Avatar a = b.me;
            List<long[]> l = new ArrayList<>();
            Map<Long, Double> sc = new HashMap<>();
            if (!want.common) {
                for (var e : b.mem.notable.long2IntEntrySet()) {
                    long p = e.getLongKey();
                    if (!want.block.test(b.mem.cells.info(e.getIntValue()))) continue;
                    double d = P.dist(p, a.x(), a.y(), a.z()) + Math.abs(P.y(p) - a.y()) * 1.5;
                    if (d < 160 && (d < 12 || !b.cursed(p))) sc.put(p, d);
                }
            } else {
                b.scanNear(want.block, 32, (p, d) -> sc.put(p, d));
                // nothing close: anywhere we remember, before going off to explore
                if (sc.isEmpty() || sc.keySet().stream().noneMatch(this::ok)) b.scanNear(want.block, b.cfg.searchRadius, (p, d) -> sc.put(p, d));
            }
            return sc.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey).filter(this::ok).limit(6).toList();
        }
        private R search(Out out) {
            gained = b.tick;
            if (other != null) {
                boolean[] near = {false};
                for (var e : b.mem.notable.long2IntEntrySet()) if (other.test(b.mem.cells.info(e.getIntValue())) && b.avoid.getOrDefault(e.getLongKey(), 0L) <= b.tick && P.dist(e.getLongKey(), b.me.x(), b.me.y(), b.me.z()) < 70) near[0] = true;
                if (near[0]) { b.anyWood = b.tick + 2400; return done("other wood is closer"); }
            }
            if (!charted && !want.ore && !want.crop && b.me.openSky() && b.chart.ready()) {
                // it lies open somewhere on the map: there, before digging for it or looking round
                charted = true;
                int[] m = b.chart.nearest(main, 130, null);
                if (m != null) {
                    b.log("map: " + want.word + " lies open at " + m[0] + " " + m[2]);
                    b.avoid.put(P.pack(m[0], 0, m[2]), b.tick + 6000);
                    Goto to = new Goto(b, m[0], null, m[2], 3);
                    to.stopOn = main;
                    b.push(to.within(260), "the map shows it there");
                    return R.RUN;
                }
            }
            if (want.crop && leash[2] <= 16) return done("got " + got() + " " + want.word + ", no more of it is ripe"); // my own field: no wandering off for the last stalk
            if (!surveyed) { surveyed = true; b.push(new Survey(b, other == null ? main : main.or(other)), "looking for " + want.word); return R.RUN; }
            if (want.ore && mode.equals("ask") && b.me.dimension().equals("minecraft:overworld")) {
                // caves show the most ore for the least digging. With none about, stairs down to where the ore lies
                // the nearest way in that I have seen, unless I am in a cave already
                boolean own = b.mine != null && b.mineDim.equals(b.me.dimension());
                if ((!own || dressed()) && b.me.openSky() && (caveMiss > 0 || caveLegs == 0) && caveTrips < (dressed() ? 3 : 1) && b.me.health() > 14) {
                    long c = b.cave(45);
                    if (c != Long.MIN_VALUE) {
                        caveTrips++; caveMiss = 0; caveLegs = 1;
                        b.caves.put(c, b.tick + 48000);
                        Goto to = new Goto(b, P.x(c), P.y(c), P.z(c), 2);
                        to.stopOn = main;
                        Long in = b.caveDark.get(c);
                        if (in != null) { List<Long> pts = new ArrayList<>(); for (int[] d : Avatar.FACE) pts.add(P.add(in, d[0] * 2, d[1] * 2 - 1, d[2] * 2)); pts.add(in); pts.add(P.pack((P.x(in) + P.x(c)) / 2, Math.min(P.y(in), P.y(c)) - 1, (P.z(in) + P.z(c)) / 2)); b.push(new Study(b, pts, null, null, 50), "what is in there?"); }
                        b.push(to.within(150), "into the cave there");
                        return R.RUN;
                    }
                }
                if ((!own || dressed()) && caveMiss < (dressed() ? 3 : 1) && caveLegs < (dressed() ? 18 : 4) && !b.me.openSky() && b.me.health() > 12 && (b.bag.count(i -> i.kind.equals("sword")) > 0 || b.bag.count(i -> i.kind.equals("axe")) > 0)) { caveLegs++; caving = true; b.push(new Explore(b, 90, 1, null, main).caves().within(leash), "looking for " + want.word + " in caves"); return R.RUN; }
                if (false && b.me.openSky() && pits < 3 && b.chart.ready()) {
                    // no way in seen yet: holes and steep rock on the map are where caves open
                    for (int[] q : b.chart.rough(110)) {
                        if (leash != null && Math.hypot(q[0] - leash[0], q[2] - leash[1]) > leash[2]) continue;
                        pits++; caveMiss = 0; caveLegs = Math.min(caveLegs, 8);
                        b.avoid.put(P.pack(q[0], 0, q[2]), b.tick + 24000);
                        b.log("map: rough ground at " + q[0] + " " + q[1] + " " + q[2]);
                        Goto to = new Goto(b, q[0], null, q[2], 5);
                        to.stopOn = main;
                        b.push(to.within(200), "the map shows a hole or a cliff there");
                        return R.RUN;
                    }
                }
                mode = "strip";
                // the mine belongs near home: one way down for everything that comes later
                if (!own && b.me.openSky() && b.home != null && b.home.dim().equals(b.me.dimension())) {
                    double hd = Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z());
                    if (hd > 45 && hd < 260) { leash[0] = P.x(b.home.pos()); leash[1] = P.z(b.home.pos()); b.push(new Goto(b, P.x(b.home.pos()) + 18, null, P.z(b.home.pos()) + 6, 4).within(200), "the mine goes near home"); return R.RUN; }
                }
            }
            if (want.ore && mode.equals("ask")) {
                if (asked == 0) {
                    asked = b.tick;
                    b.ask("I looked around and do not see any " + want.word + ". Should I strip mine for it or explore?", List.of("strip", "explore", "stop"), enclosed() ? "strip" : "explore", 30, a -> mode = a);
                }
                b.lookAround(out);
                return R.RUN;
            }
            if (mode.equals("stop")) return comeBack("told to stop looking for " + want.word);
            if (mode.equals("strip")) {
                int down = Nav.feet(b.me, b.mem)[1] - want.bestY;
                boolean deepBelow = down > 4 || down > 1 && b.me.openSky();
                // digging down needs depth to go to; tunnelling needs rock around us. Neither: we are on open ground
                // in the middle of a wide hall there is no rock beside me either, and it is still my mine: nobody climbs seventy blocks up from there to look round
                boolean below = want.ore && b.me.dimension().equals("minecraft:overworld") && !b.me.openSky() && Surface.deep(b) && b.mine != null && b.mineDim.equals(b.me.dimension());
                if (deepBelow || enclosed() || below) return strip(out);
                if (b.nav.state == Nav.State.MOVING) b.nav.stop();
            }
            if (++digs > 14) return comeBack("searched within " + (int) leash[2] + " blocks but found no " + want.word);
            Explore far = new Explore(b, 120, 1, null, other == null ? main : main.or(other)).within(leash);
            if (want.tree || want.crop) far.outside();
            b.push(far, "looking for " + want.word);
            return R.RUN;
        }
        private long stairBad, boreBad;
        private boolean bored, hammered;
        private int[] poked;
        public void childDone(Task c, boolean ok) {
            if (ok && c.name.equals("stairs") && c.note.startsWith("into a cave") && want.ore && mode.equals("strip") && dressed() && b.me.dimension().equals("minecraft:overworld")) { mode = "ask"; caveLegs = 1; caveMiss = 0; }
            if (c instanceof Dodge q) { if (q.way != null) { dirX = q.way[0]; dirZ = q.way[2]; } return; } if (c.name.equals("pokes")) return; if (c instanceof Bore) { if (!ok) boreBad = b.tick + 200; else turns = 0; return; } if (c.name.equals("stairs")) { if (!ok && c.note.contains("water") && ++soaked == 4 && moved < 2 && b.me.dimension().equals("minecraft:overworld")) relocate = true; if (!ok) { stairBad = b.tick + 160; if (c.note.startsWith("water") || c.note.startsWith("lava")) { int t = dirX; dirX = -dirZ; dirZ = t; stairBad = b.tick + 20; } } return; }
            gained = b.tick; storeAt = 0; if (newGround != 0) newGround = b.tick;
            if (caving && c.name.equals("explore")) { caving = false; if (!ok) caveMiss++; return; }
            if (!ok && c.name.equals("explore") && ++lost > 2) digs = 99; // nowhere left to go inside the leash
            else if (ok && c.name.equals("explore")) lost = 0;
            if (ok && c.name.equals("craft")) { toolTries = 0; toolsMade++; } // a long dig wears out more than two
        }
        private boolean extras, charted, fed;
        private int blades, pits, lost, caveMiss, caveLegs, caveTrips;
        private boolean caving;
        static final boolean CAVES = Boolean.getBoolean("CAVE");
        /** Iron from head to foot, a shield and something to eat: then a cave is the better mine. Its walls show more ore in a minute than a tunnel does in ten. */
        private boolean dressed() {
            if (!CAVES || b.me.armor() < 12 || !b.threats.shielded() || !b.armed() || b.me.health() < 14 || b.me.food() < 8) return false;
            int meals = 0; for (ItemView i : b.me.bag()) if (!i.empty() && i.nutrition > 3 && !i.riskyFood) meals += i.count;
            return meals >= 3;
        }
        private long gained = b.tick;
        private void aim(Avatar a) {
            if (dirX != 0 || dirZ != 0) return;
            int q = Math.floorMod(Math.round(a.yaw() / 90), 4); dirX = q == 1 ? -1 : q == 3 ? 1 : 0; dirZ = q == 0 ? 1 : q == 2 ? -1 : 0;
        }
        private static boolean better(Brain b) { return b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap()) > 0; }
        /** For the night: every useful ore, from a tunnel that stays shut against caves. */
        static Gather night(Brain b) {
            Gather g = new Gather(b, "minecraft:iron_ore", 256);
            g.side = false;
            boolean rock = b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap()) > 0 && b.owned(true).getOrDefault("minecraft:andesite", 0) < 192; // iron first, stone picks are for getting it
            g.want.block = i -> i.is(Cells.ORE) && b.me.dimension().equals("minecraft:overworld") && g.can(i) || rock && i.id.equals("minecraft:andesite");
            // stone tools only: iron comes first, and coal to melt it with. The rest can wait for the better pickaxe
            if (!better(b)) g.want.block = i -> { String q = i.id; return i.is(Cells.ORE) && b.me.dimension().equals("minecraft:overworld") && g.can(i) && (better(b) || q.contains("iron_ore") || q.contains("coal_ore")); };
            g.want.item = i -> i.startsWith("minecraft:raw_") || i.endsWith(":raw_zinc") || Set.of("minecraft:coal", "minecraft:redstone", "minecraft:diamond", "minecraft:lapis_lazuli", "minecraft:emerald", "minecraft:andesite").contains(i);
            g.want.word = "whatever is useful, for the night";
            g.want.common = false;
            g.main = g.want.block;
            g.mode = "strip"; g.surveyed = true; g.kit = 9; g.sealed = true;
            g.reach(90);
            return g;
        }
        private final Map<String, Boolean> cans = new HashMap<>();
        private int fumble; private boolean shovelled;
        private boolean can(Cells.Info i) {
            if (tickCan != b.tick / 200) { tickCan = b.tick / 200; cans.clear(); }
            return cans.computeIfAbsent(i.id, k -> { if (Radiation.hot(i.id) && Radiation.worn(b) < 4) return false; if (!i.needsTool) return true; for (String t : new String[] {"diamond", "iron", "stone", "wooden"}) if (b.bag.count("minecraft:" + t + "_pickaxe") > 0) return Names.tier(i.id) <= List.of("wooden", "stone", "iron", "diamond").indexOf(t); return false; });
        }
        private long tickCan = -1;
        private boolean sealed, covered;
        private final Set<Long> trail = new HashSet<>();
        /** Shut the tunnel where it breaks into open dark, then go another way. True while busy with that. */
        private boolean seal(int[] f) {
            trail.add(P.pack(f[0], f[1], f[2]));
            if (dirX == 0 && dirZ == 0 || b.bag.countBuilding() < 3) return false;
            for (int[] d : new int[][] {{dirX, dirZ}, {-dirZ, dirX}, {dirZ, -dirX}}) for (int h = 1; h >= 0; h--) {
                int x = f[0] + d[0], y = f[1] + h, z = f[2] + d[1];
                if (!b.mem.known(x, y, z) || b.mem.info(x, y, z).height > 0 || trail.contains(P.pack(x, f[1], z))) continue;
                // one block of air is our own digging for ore; a cave goes on behind it
                int open = 0;
                for (int k = 1; k <= 4; k++) if (b.mem.known(x + d[0] * k, y, z + d[1] * k) && b.mem.info(x + d[0] * k, y, z + d[1] * k).height <= 0) open++;
                if (open < 3 || b.avoid.getOrDefault(P.pack(x, y, z) ^ 5, 0L) > b.tick) continue;
                b.avoid.put(P.pack(x, y, z) ^ 5, b.tick + 1200);
                String brick = "";
                for (int s = 0; s < 36; s++) if (b.me.bag().get(s).building) brick = b.me.bag().get(s).id;
                if (brick.isEmpty()) return false;
                b.nav.stop();
                if (d[0] == dirX && d[1] == dirZ && h == 0) { int t = dirX; dirX = -dirZ; dirZ = t; }
                b.push(new Place(b, brick, x, y, z, false), "shutting out a cave");
                return true;
            }
            return false;
        }
        private int plugged;
        /** Shut our own stairs behind us, so that nothing walks in from the surface. Two blocks, gone again in a second on the way back. */
        private boolean plug() {
            if (plugged >= 2 || !b.cfg.shutMine || b.crumbs.size() < 3 || P.y(b.crumbs.get(0)) - b.me.y() < 5 || b.bag.countBuilding() < 6) return false;
            long at = b.crumbs.get(b.crumbs.size() - 2);
            int x = P.x(at), y = P.y(at), z = P.z(at);
            double d = P.dist(at, b.me.x(), b.me.eyeY(), b.me.z());
            if (d > 4.2) at = b.crumbs.get(b.crumbs.size() - 1);
            x = P.x(at); y = P.y(at); z = P.z(at);
            if (Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < 1.6 || P.dist(at, b.me.x(), b.me.eyeY(), b.me.z()) > 4.2) return false;
            String brick = "";
            for (int s = 0; s < 36; s++) if (b.me.bag().get(s).building && b.me.bag().get(s).count > 3 && !brick.endsWith("dirt")) brick = b.me.bag().get(s).id;
            if (brick.isEmpty()) return false;
            plugged++;
            b.nav.stop();
            boolean low = b.mem.info(x, y, z).height > 0;
            if (low && b.mem.info(x, y + 1, z).height > 0) { plugged = 2; return false; }
            b.plugs.add(P.pack(x, low ? y + 1 : y, z));
            b.push(new Place(b, brick, x, low ? y + 1 : y, z, false).within(8), "shutting the way in");
            return true;
        }
        /** Another kind that would do as well, for wood: stop when that is found first. */
        private Predicate<Cells.Info> other;
        Gather or(Predicate<Cells.Info> o) { other = o; return this; }
        private Predicate<Cells.Info> halt;
        /** Seeing this is as good as finding the thing. */
        Gather halt(Predicate<Cells.Info> p) { halt = p; return this; }
        Gather reach(double r) { leash[2] = Math.min(leash[2], r); return this; }
        private int kit, larder, dodges;
        private boolean dried, relocate;
        private int soaked, moved;
        private long lowCheck, noMine; private int placed, shifts;
        private int soft;
        private boolean woodTrip, under, bedLooked, handles, box, unloaded;
        /** What a person puts in the bag before a long dig, as far as we own it: spare pickaxe, sticks, a table, torches. */
        private boolean pack() {
            if (b.recipes == null) { kit = 9; return false; }
            // down here already with something to dig with: nobody climbs up for a spare one made of stone
            if (Surface.deep(b) && b.home != null && P.y(b.home.pos()) - b.me.y() > 25 && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 60) > 0) { kit = 9; handles = box = extras = bedLooked = true; return false; }
            Map<String, Integer> own = b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) > 60 ? b.owned(false) : b.atHand(); // out here only what is in the bag
            int wood = 0;
            for (var e : own.entrySet()) if (Names.isLog(e.getKey())) wood += e.getValue() * 4; else if (e.getKey().endsWith("_planks")) wood += e.getValue();
            wood += own.getOrDefault("minecraft:stick", 0) * 2 / 3;
            // sticks for new pickaxes are the one thing a mine does not have
            if (wood < 36 && !woodTrip && (want.ore || n > 32)) { woodTrip = true; b.push(new Gather(b, "logs", 9).deeper(1).reach(90), "wood for spare tools"); return true; }
            if (!unloaded) { unloaded = true; if (b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) < 60 && Deposit.ballast(b) >= 2 && b.chests.hasSpaceNear(b.home.pos(), 40, b.me.dimension())) { b.push(new Deposit(b, "junk", 0, null).within(120), "not down there with that"); return true; } }
            if (!bedLooked && !b.nightWork()) {
                bedLooked = true;
                if (b.bag.count(q -> q.id.endsWith("_bed")) == 0) for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) < 200) for (String q : r.items.keySet()) if (q.endsWith("_bed")) { b.push(new Withdraw(b, q, 1, null).within(200), "for the night down there"); return true; }
            }
            if (!extras) {
                // wood for a table and handles, an iron pickaxe from the chest, a meal or two: whatever saves coming up again
                extras = true;
                Map<String, Integer> l = new LinkedHashMap<>();
                int logs = b.bag.count(i -> Names.isLog(i.id));
                if (logs < 4) for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && l.isEmpty()) for (var e : r.items.entrySet()) if (Names.isLog(e.getKey()) && e.getValue() >= 4) { l.put(e.getKey(), 4 - logs); break; }
                if (b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap() && !i.worn()) == 0) for (String q : List.of("minecraft:diamond_pickaxe", "minecraft:iron_pickaxe")) if (b.chests.total(q, b.me.dimension()) > 0) { l.put(q, 1); break; }
                // and what it takes to smelt and store down there
                for (String q : List.of("minecraft:furnace", "minecraft:chest")) if (want.ore && b.bag.count(q) == 0 && b.chests.total(q, b.me.dimension()) > 0) l.put(q, 1);
                if (want.ore && b.bag.count("minecraft:coal") + b.bag.count("minecraft:charcoal") < 8 && b.chests.total("minecraft:coal", b.me.dimension()) > 0) l.put("minecraft:coal", Math.min(16, b.chests.total("minecraft:coal", b.me.dimension())));
                int meals = 0; for (ItemView i : b.me.bag()) if (!i.empty() && i.nutrition > 3 && !i.riskyFood) meals += i.count;
                if (meals < 6) for (String q : PlanRun.FOOD) if (b.chests.total(q, b.me.dimension()) > 0) { l.put(q, Math.min(8 - meals, b.chests.total(q, b.me.dimension()))); break; }
                if (!l.isEmpty() && b.chests.all.values().stream().anyMatch(r -> r.dim.equals(b.me.dimension()) && P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) < 90)) { b.push(new Fetch(b, l).within(150), "for the mine"); return true; }
            }
            // three smooth stones and three sticks for five hundred blows that take nine blocks each
            if (!hammered && want.ore && n >= 20) { // for a handful it is not worth the smelting
                hammered = true;
                if (Bore.hammer(b) < 0 && b.recipes != null) {
                    String best = null; // whichever is there, the good ones first
                    for (Chests.Rec r : b.chests.all.values()) for (String q : r.items.keySet()) if (q.startsWith("justhammers:") && q.endsWith("_hammer") && b.chests.total(q, b.me.dimension()) > 0 && (best == null || q.contains("netherite") || q.contains("diamond") && !best.contains("netherite"))) best = q;
                    if (best != null) { b.push(new Withdraw(b, best, 1, null).within(200), "for the mine"); return true; }
                    Recipes.Plan p = b.recipes.solve(HAMMER, 1, own);
                    if (p.complete()) { b.push(new Craft(b, HAMMER, 1, 1).within(240), "a hammer for the mine"); return true; }
                }
            }
            while (kit < 4) {
                String id = switch (kit) { case 0 -> "minecraft:crafting_table"; case 1 -> "minecraft:stick"; case 2 -> "minecraft:stone_pickaxe"; default -> "minecraft:torch"; };
                int need = switch (kit) { case 0 -> 1; case 1 -> want.ore ? 24 : 16; case 2 -> want.ore || n > 32 ? 3 : 2; default -> 12; };
                kit++;
                int d = need - (id.endsWith("pickaxe") ? b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 60) : b.bag.count(id));
                if (d <= 0) continue;
                int stored = b.chests.total(id, b.me.dimension());
                if (stored > 0) { b.push(new Withdraw(b, id, Math.min(d, stored), null).within(200), "for the mine"); return true; }
                boolean can = switch (kit - 1) { case 0 -> wood >= 4; case 1 -> { d = Math.min(d, wood / 8 * 4); yield d >= 4; } case 2 -> { d = Math.min(d, own.getOrDefault("minecraft:cobblestone", 0) / 3); yield d > 0 && wood >= 4 * d; } default -> own.getOrDefault("minecraft:coal", 0) + own.getOrDefault("minecraft:charcoal", 0) >= 3 && own.getOrDefault("minecraft:stick", 0) >= 3; };
                if (can) { b.push(new Craft(b, id, d, 1).within(200), "for the mine"); return true; }
            }
            // handles for new pickaxes in the bag itself, not only somewhere in a chest: a mine has stone but no wood
            if (!handles) { handles = true; if (b.bag.count("minecraft:stick") + 2 * b.bag.count(i -> i.id.endsWith("_planks")) + 8 * b.bag.count(i -> Names.isLog(i.id)) < 16) { b.push(new Gather(b, "logs", 4).deeper(1).reach(90), "wood for spare tools"); return true; } }
            if (!box && want.ore) { box = true; int k = 0; for (ItemView i : b.me.bag()) if (Names.isLog(i.id)) k += 4 * i.count; else if (i.id.endsWith("_planks")) k += i.count; if (b.bag.count("minecraft:chest") == 0 && k < 8) { b.push(new Gather(b, "logs", 3).deeper(1).reach(90), "wood for a chest down there"); return true; } }
            return false;
        }
        private int mainX, mainZ, sideways = 1, blockedSides, level, firstY, moves;
        private boolean worked;
        private int shift;
        private int[] sideStep;
        private long levelAt = -999;
        /** Where lanes have run already, in steps of four blocks. */
        private final Set<Long> lanes = new HashSet<>();
        /** Inside the area, and rock to look at. */
        static final String HAMMER = "justhammers:stone_hammer";
        private boolean goodWay(int[] f, int dx, int dz) {
            double then = Math.hypot(f[0] + dx * 8 - leash[0], f[2] + dz * 8 - leash[1]);
            if (Places.leaves(b, f, dx, dz)) return false;
            if (then > leash[2] && then > Math.hypot(f[0] - leash[0], f[2] - leash[1]) + 3) return false; // along the edge is fine, further out is not
            if (b.zoned(f[0] + dx * 6, f[1], f[2] + dz * 6)) return false;
            return rockAhead(f, dx, dz) || !b.mem.known(f[0] + dx * 3, f[1] + 1, f[2] + dz * 3);
        }
        private void deeper() {
            if (level == 0) firstY = want.bestY;
            if (++level > 4) worked = true; else want.bestY = Math.max(-54, firstY + new int[] {-6, 6, -12, 12}[level - 1]);
            if (mainX != 0 || mainZ != 0) { dirX = -mainX; dirZ = -mainZ; }
            sideStep = null; blockedSides = 0;
        }
        /** Where the tunnel has been already, and when it last came to a new place. */
        private final Set<Long> walked = new HashSet<>();
        private long newGround, leakSeen = b.tick;
        /** How much of the rock on both sides of a tunnel that way I have not looked into yet, 0 to 1. Old tunnels close by count against it. */
        private double fresh(int[] f, int dx, int dz, int from, int len) {
            int n = 0; double v = 0;
            for (int s = from; s < from + len; s++) for (int l = -4; l <= 4; l++) {
                if (l == 0) continue;
                int x = f[0] + dx * s + dz * l, z = f[2] + dz * s + dx * l;
                n++;
                if (!b.mem.known(x, f[1] + 1, z)) v++;
                else if (b.mem.info(x, f[1] + 1, z).height <= 0) v -= 2;
            }
            return v / n;
        }
        /** The way with the most rock I know nothing of; null when they are all much the same or all shut. */
        private int[] freshest(int[] f) {
            int[] best = null; double bs = 0.3;
            for (int k = 0; k < 4; k++) {
                int dx = k == 0 ? 1 : k == 1 ? -1 : 0, dz = k == 2 ? 1 : k == 3 ? -1 : 0;
                if (!goodWay(f, dx, dz)) continue;
                double v = Math.max(fresh(f, dx, dz, 3, 12), fresh(f, dx, dz, 9, 16) - 0.15);
                if (v > bs) { bs = v; best = new int[] {dx, dz}; }
            }
            return best;
        }
        private int[] judged;
        /** End of a lane: over to the next one. With no room to the side, a few levels lower. */
        private void turn(int[] f) {
            if (sideStep == null) { mainX = dirX; mainZ = dirZ; blockedSides = 0; }
            else {
                sideways = -sideways;
                if (++blockedSides >= 2) {
                    // two ways shut is not the end of it: any other way that still leads into rock I have not seen will do
                    int[] best = null; double bs = 0;
                    for (int k = 0; k < 4; k++) {
                        int dx = k == 0 ? 1 : k == 1 ? -1 : 0, dz = k == 2 ? 1 : k == 3 ? -1 : 0;
                        if (!goodWay(f, dx, dz) || lanes.contains(P.pack(f[0] + dx * 6 >> 2, f[1] >> 2, f[2] + dz * 6 >> 2))) continue;
                        int fresh = 0; for (int s = 2; s <= 14; s++) if (!b.mem.known(f[0] + dx * s, f[1], f[2] + dz * s)) fresh++;
                        if (fresh > bs) { bs = fresh; best = new int[] {dx, dz}; }
                    }
                    if (best != null) { mainX = dirX = best[0]; mainZ = dirZ = best[1]; sideStep = null; blockedSides = 0; return; }
                    if (b.tick - levelAt < 100) return; // one level at a time
                    levelAt = b.tick;
                    // hemmed in: another level, starting back the way we came
                    deeper();
                    return;
                }
            }
            dirX = -mainZ * sideways; dirZ = mainX * sideways;
            sideStep = new int[] {f[0], f[2]};
        }
        private int pitLine = 99, pitTries; private long pitBad = -1, pitLeak = b.tick;
        /** The laid out mine: back to where the digging stopped, whatever led me away, and on along the same line. Null when there is none to be had here. */
        private R pit(Out out, int[] f, Avatar a) {
            if (!want.ore || sealed || !a.dimension().equals("minecraft:overworld") || a.openSky() || b.tick < pitBad) return null;
            if (!a.onGround() && !a.inWater()) { if (b.nav.state == Nav.State.MOVING) b.nav.tick(out); return R.RUN; }
            Pit p = b.pit(want.bestY, f);
            if (p == null) {
                if (b.pits.stream().anyMatch(q -> q.dim.equals(a.dimension()) && Math.abs(q.y - want.bestY) <= 4 && Math.hypot(q.x - f[0], q.z - f[2]) < 60)) return null; // worked out here: another level
                aim(a);
                if (Math.abs(dirX) + Math.abs(dirZ) != 1 || !goodWay(f, -dirZ, dirX) && !goodWay(f, dirZ, -dirX)) return null;
                int s = goodWay(f, -dirZ, dirX) ? 1 : -1;
                p = new Pit(a.dimension(), f[0], f[1], f[2], -dirZ * s, dirX * s);
                b.pits.add(p); b.save(); b.event("note", "" + p);
            }
            int n = p.next(), line = p.hall < p.off(n) ? 0 : n, got = line == 0 ? p.hall : p.got(n), end = line == 0 ? p.off(n) : Pit.LONG;
            if (line != pitLine) { pitLine = line; pitTries = 0; }
            int in = p.along(line, f[0], f[1], f[2]);
            boolean flood = b.leakTick > pitLeak; if (flood) { pitLeak = leakSeen = b.tick; }
            if (flood && in >= 0 || pitTries > 3) {
                // water, lava or no way on: this one ends here, and with the hall shut the whole level does
                pitTries = 0; b.nav.stop();
                b.log("mine: " + (line == 0 ? "the hall" : "branch " + n) + " ends at " + Math.max(in, got) + " blocks");
                if (line != 0) p.close(n); else if (p.hall >= Pit.FIRST) for (int k = 1; k <= Pit.HALL; k++) { if (p.off(k) > p.hall) { p.close(k); p.close(-k); } } else { b.pits.remove(p); pitBad = b.tick + 6000; }
                b.save();
                return R.RUN;
            }
            if (in < got - 1 || in < 0) {
                int[] h = p.spot(line, got);
                pitTries++; b.nav.stop();
                if (pitTries > 1) b.log("mine: at " + f[0] + " " + f[1] + " " + f[2] + " and not at " + h[0] + " " + h[1] + " " + h[2]);
                note += ", back to where I was digging";
                b.push(new Goto(b, h[0], h[1], h[2], 0.5).within(110), "back to my branch");
                return R.RUN;
            }
            if (in > got) { pitTries = 0; newGround = b.tick; if (line == 0) p.hall = in; else p.dug.put(n, in); if (in % 8 == 0) b.save(); }
            if (in >= end) { b.save(); return R.RUN; }
            dirX = mainX = p.dx(line); dirZ = mainZ = p.dz(line); sideStep = null;
            note += line == 0 ? ", digging the hall" : ", branch " + n + ", " + in + " blocks in";
            for (int s = 1; s <= 2; s++) for (int h = 0; h <= 2; h++) for (int l = -1; l <= 1; l++) if (b.mem.info(f[0] + dirX * s + dirZ * l, f[1] + h, f[2] + dirZ * s + dirX * l).is(Cells.LAVA)) { pitTries = 9; return R.RUN; }
            if (line != 0 && in % Pit.POKE == 0 && (poked == null || poked[0] != f[0] || poked[1] != f[1] || poked[2] != f[2]) && !a.inWater() && b.threats.nearest() > 9 && b.bag.free() > 1 && b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap() && i.left() > 40) > 0) {
                poked = f.clone(); b.nav.stop();
                b.push(new Pokes(b, dirX, dirZ, main), "more rock to see from here");
                return R.RUN;
            }
            if (b.tick > boreBad && !a.inWater() && b.threats.nearest() > 9 && b.bag.free() > 2 && in < end && Bore.hammer(b) >= 0 && f[1] == p.y) {
                b.nav.stop(); b.push(new Bore(b, dirX, dirZ, main).only(Math.min(end - in, Pit.POKE - in % Pit.POKE)), "wide and fast");
                return R.RUN;
            }
            int[] g = p.spot(line, Math.min(end, line == 0 ? in + 4 : in - in % Pit.POKE + Pit.POKE));
            Goal to = new Goal.At(g[0], g[1], g[2]);
            if (b.nav.state != Nav.State.MOVING || !to.equals(b.nav.goal())) {
                if (b.nav.state == Nav.State.FAILED && to.equals(b.nav.goal())) { b.nav.stop(); pitTries++; return R.RUN; }
                Nav.Style st = new Nav.Style().dig(true).place(true).under(true); st.maxY = f[1];
                b.nav.go(to, st);
            }
            b.nav.tick(out);
            return R.RUN;
        }
        /** Staircase down to a good depth, then a two high tunnel, watching the walls. */
        private R strip(Out out) {
            if (halt != null) for (long p : b.freshSeen) if (halt.test(b.mem.info(P.x(p), P.y(p), P.z(p)))) { b.nav.stop(); return done("found something as good at " + P.str(p)); }
            Avatar a = b.me;
            int[] f = Nav.feet(a, b.mem);
            // under a tree or a ledge is still up top, that is where the bag gets packed
            boolean top = a.openSky() || a.hasSky() && b.skyPos != Long.MIN_VALUE && P.y(b.skyPos) - a.y() <= 4 && Math.hypot(P.x(b.skyPos) - a.x(), P.z(b.skyPos) - a.z()) < 12;
            if (!a.openSky()) { if (kit == 4 && !top) under = true; } else if (under) { under = false; kit = 0; woodTrip = unloaded = bedLooked = extras = fed = handles = box = false; } // came up for something: fill up again
            if (want.ore && a.openSky() && a.dayTime() < 12000 && !b.armed() && b.recipes != null && blades++ < 2) { b.push(Work.obtain(b, "minecraft:stone_sword", 1), "not down there without a weapon"); return R.RUN; }
            if (kit < 4 && depth == 0 && top && pack()) return R.RUN;
            if (top && !fed && (want.ore || sealed) && !b.hasTask("food") && !b.hasTask("forage") && !b.hasTask("hunt")) {
                // six meals, or no trip: a hungry man digs himself into a grave
                int meals = 0; for (ItemView i : a.bag()) if (!i.empty() && i.nutrition > 1 && !i.riskyFood) meals += i.count;
                if (meals < 8 && larder++ < 3) for (String q : PlanRun.FOOD) { int k = b.chests.total(q, a.dimension()); if (k > 0) { b.push(new Withdraw(b, q, Math.min(12 - meals, k), null).within(260), "food for the mine"); return R.RUN; } }
                fed = true; larder = 0;
                boolean known = !b.herds.isEmpty() || PlanRun.FOOD.stream().anyMatch(q -> b.chests.total(q, a.dimension()) > 0);
                if (meals < 8 && (a.food() < 18 || known || meals < 3 && b.plan.on) && (a.dayTime() < 10500 || a.food() < 12)) { b.push(new Work.Food(b, 8).within(420), "food for the mine"); return R.RUN; }
            }
            if (b.flooded != null && !b.hasTask("dodge")) {
                int[] w = b.flooded; b.flooded = null;
                if (!a.openSky() && Math.hypot(w[0] - a.x(), w[2] - a.z()) < 16 && dodges++ < 6) { b.nav.stop(); dirX = dirZ = 0; b.push(new Dodge(b, w).within(150), "this shaft is full of water"); return R.RUN; }
            }
            if (worked) {
                // nothing left to look at round here: up, some way off, and down again there
                if (sealed || ++moves > 4) return comeBack("dug all over and found no more " + want.word);
                worked = false; level = 0; want.bestY = firstY; b.mine = null; dirX = dirZ = 0; sideStep = null; shift = 1;
                b.push(new Surface(b), "this ground is worked out");
                return R.RUN;
            }
            if (b.zoned(f[0], f[1], f[2]) && ++digs <= 20) {
                // people drown under here: some way off first
                Brain.Zone z = b.live().stream().filter(q -> q.has(f[0], f[1], f[2])).findFirst().get();
                double dx = a.x() - z.x(), dz = a.z() - z.z(), l = Math.max(0.1, Math.hypot(dx, dz)), t = (digs / 2) * 0.8 * (digs % 2 == 0 ? 1 : -1), c = Math.cos(t), s = Math.sin(t);
                b.push(new Goto(b, (int) (z.x() + (dx * c - dz * s) / l * 26), null, (int) (z.z() + (dx * s + dz * c) / l * 26), 3).within(60), "no digging where I died before");
                return R.RUN;
            }
            if (shift == 1 && a.openSky()) { shift = 2; b.push(new Explore(b, 200, 3, null, main).outside(), "new ground to dig in"); return R.RUN; }
            if (shift == 2) { shift = 0; leash[0] = a.x(); leash[1] = a.z(); }
            boolean pick = b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 5) > 0;
            // see to a new one while the old one still works
            int life = 0; for (ItemView i : a.bag()) if (i.kind.equals("pickaxe") && (i.cheap() || !b.thrifty() || i.id.contains("diamond"))) life += i.left();
            if (pick && !sealed && life < 45 && b.tick > lowCheck) { lowCheck = b.tick + 1200; toolTries = 0; if (makeTool(0, "pickaxe") || fetchForTool(0, "pickaxe")) return R.RUN; }
            if (!pick && (makeTool(0, "pickaxe") || fetchForTool(0, "pickaxe"))) return R.RUN;
            if (!pick) return fail("I need a pickaxe to mine for " + want.word);
            if (sealed && (a.inWater() || covered && a.openSky())) return fail("came out into the open");
            if (sealed && Surface.deep(b)) covered = true;
            if ((sealed || a.armor() < 10) && a.onGround() && !a.openSky() && seal(f)) return R.RUN;
            if (a.openSky()) plugged = 0; else if (a.onGround() && plug()) return R.RUN;
            if (want.ore && !sealed && placed < 6 && (a.openSky() || a.hasSky() && b.skyPos != Long.MIN_VALUE && P.y(b.skyPos) - a.y() < 12)) {
                // the player has said where to dig
                int[] q = Places.mine(b, moves > shifts);
                shifts = moves;
                if (q != null) {
                    placed++;
                    if (b.mine != null && Places.off(b.cfg.mineArea, P.x(b.mine.get(0)), P.z(b.mine.get(0))) > 0) b.mine = null;
                    leash[0] = q[0]; leash[1] = q[1];
                    b.push(new Places.Trip(b, q[0], q[1], 3), "to where the mine is");
                    return R.RUN;
                }
            }
            // the last mine is still there: use its stairs rather than dig new ones
            if (b.mine != null && a.openSky() && b.tick > noMine && a.dimension().equals(b.mineDim)) {
                long in = b.mine.get(0), end = b.mine.get(b.mine.size() - 1);
                if (P.y(end) < f[1] - 5 && Math.hypot(P.x(in) - a.x(), P.z(in) - a.z()) < 150) { noMine = b.tick + 2400; if (Math.hypot(P.x(end) - leash[0], P.z(end) - leash[1]) > leash[2] * 0.7) { leash[0] = P.x(end); leash[1] = P.z(end); } b.push(new WayBack(b, b.mine), "back down the mine"); return R.RUN; }
            }
            // some other old stairs: a walk down beats digging the same thing again next to it
            if (a.openSky() && b.tick > noMine && f[1] > want.bestY + 8) {
                List<Long> w = b.wayDown(Math.max(want.bestY + 6, f[1] - 26), 90);
                noMine = b.tick + 1200;
                if (w != null) { long end = w.get(w.size() - 1); b.event("note", "there are stairs of mine at " + P.str(w.get(0)) + " already, down to y " + P.y(end)); if (Math.hypot(P.x(end) - leash[0], P.z(end) - leash[1]) > leash[2] * 0.7) { leash[0] = P.x(end); leash[1] = P.z(end); } b.push(new WayBack(b, w), "down my old stairs"); return R.RUN; }
            }
            if (b.nearHome(f[0], f[2], Math.min(b.cfg.homeRadius, 14)) && (a.openSky() || b.home == null || P.y(b.home.pos()) - f[1] < 14)) {
                note = "walking away from home before digging";
                if (++digs > 20) return fail("could not get away from home to dig");
                int[] q = ground(b, 32, new double[] {P.x(b.home.pos()), P.z(b.home.pos()), Math.min(b.cfg.homeRadius, 14) + 2});
                if (q != null && digs < 4) { b.push(new Goto(b, q[0], q[1], q[2], 1).within(40), "to where the mine will be"); return R.RUN; }
                b.push(new Explore(b, 60, 1, null, null).within(leash), "digging away from home");
                return R.RUN;
            }
            if (relocate) {
                relocate = false; soaked = 0; moved++; dried = false;
                b.log("gather: water wherever I dig here, up again and somewhere else");
                b.nav.stop(); b.mine = null; dirX = dirZ = 0;
                b.push(new Surface(b).within(500), "this ground is full of water");
                return R.RUN;
            }
            if (!dried && a.openSky() && f[1] > want.bestY + 14 && a.dimension().equals("minecraft:overworld")) {
                dried = true;
                int[] q = Dry.spot(b);
                if (q != null) { b.event("note", "too much water under this ground, starting the mine at " + q[0] + " " + q[2]); b.push(new Goto(b, q[0], q[1], q[2], 4).within(160), "drier ground"); leash[0] = q[0]; leash[1] = q[2]; return R.RUN; }
            }
            if (a.openSky() && f[1] > want.bestY + 4 && !firm(b.mem, f[0], f[1], f[2]) && ++soft < 5) {
                int[] q = ground(b, 24, null);
                if (q != null) { b.push(new Goto(b, q[0], q[1], q[2], 0.5).within(30), "firm ground for the stairs"); return R.RUN; }
            }
            if (f[1] <= want.bestY + 2) { R q = pit(out, f, a); if (q != null) return q; }
            if (b.leakTick > leakSeen) {
                // there is water behind this wall: another way, and not down here again
                leakSeen = b.tick;
                b.nav.stop();
                if (f[1] > want.bestY + 2) { int t = dirX; dirX = -dirZ; dirZ = t; } else turn(f);
            }
            lanes.add(P.pack(f[0] >> 2, f[1] >> 2, f[2] >> 2));
            if (walked.add(P.pack(f[0], f[1], f[2])) || newGround == 0) newGround = b.tick;
            else if (b.tick - newGround > 700 && f[1] <= want.bestY + 3) {
                // to and fro in the same tunnel: this level is done
                newGround = b.tick;
                b.log("gather: nothing new to dig at y " + f[1] + ", another level");
                b.nav.stop();
                deeper();
                return R.RUN;
            }
            Nav.Style st = new Nav.Style().dig(true).place(true).under(true);
            Goal g;
            if (f[1] > want.bestY + (b.me.openSky() ? 1 : 2)) {
                note += ", going down to y " + want.bestY;
                aim(a);
                if (Places.leaves(b, f, dirX, dirZ)) { int[] q = Places.along(b, f, dirX, dirZ); dirX = q[0]; dirZ = q[1]; }
                if ((want.ore || sealed) && b.tick > stairBad && b.me.onGround() && !b.me.inWater() && !b.me.openSky() && Math.abs(dirX) + Math.abs(dirZ) == 1 && b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent()) > 0) {
                    b.nav.stop();
                    b.push(new Stairs(b, dirX, dirZ, want.bestY + 1, 8, side ? i -> main.test(i) || i.is(Cells.ORE) && (i.id.contains("iron") || i.id.contains("diamond") || i.id.contains("gold")) && can(i) && b.worthTaking(i.id) : main), "down to y " + want.bestY);
                    return R.RUN;
                }
                int k = Math.max(1, Math.min(6, f[1] - want.bestY)); // straight stairs: keeps a roof overhead and never makes an open shaft
                g = new Goal.Near(f[0] + dirX * k, f[1] - k, f[2] + dirZ * k, 1.5);
            } else {
                aim(a);
                if (sideStep != null && bored && Math.hypot(f[0] - sideStep[0], f[2] - sideStep[1]) >= 7) { dirX = -mainX; dirZ = -mainZ; sideStep = null; }
                if (want.ore && b.tick > boreBad && !b.me.openSky() && b.me.onGround() && !b.me.inWater() && Math.abs(dirX) + Math.abs(dirZ) == 1 && b.threats.nearest() > 9 && b.bag.free() > 2 && Bore.hammer(b) >= 0
                        && (b.home == null || !b.home.dim().equals(b.me.dimension()) || P.y(b.home.pos()) - f[1] > 12 || Math.hypot(P.x(b.home.pos()) - f[0], P.z(b.home.pos()) - f[2]) > 40) && goodWay(f, dirX, dirZ)) {
                    bored = true;
                    b.nav.stop();
                    b.push(new Bore(b, dirX, dirZ, main), "wide and fast");
                    return R.RUN;
                }
                if (want.ore && !b.me.openSky() && b.me.onGround() && !b.me.inWater() && Math.abs(dirX) + Math.abs(dirZ) == 1 && (poked == null || Math.hypot(f[0] - poked[0], f[2] - poked[2]) + Math.abs(f[1] - poked[1]) >= 3)
                        && b.threats.nearest() > 9 && b.bag.free() > 1 && b.bag.count(i -> i.kind.equals("pickaxe") && !i.cheap() && i.left() > 40) > 0) {
                    poked = f.clone();
                    b.nav.stop();
                    b.push(new Pokes(b, dirX, dirZ, main), "more rock to see from here");
                    return R.RUN;
                }
                // lanes side by side, five blocks apart, like mowing a lawn: never through ground already looked at
                if (sideStep != null && Math.hypot(f[0] - sideStep[0], f[2] - sideStep[1]) >= (poked != null ? 10 : 5)) { dirX = -mainX; dirZ = -mainZ; sideStep = null; }
                for (int k = 0; k < 5 && !goodWay(f, dirX, dirZ); k++) turn(f);
                // right along an old tunnel there is nothing to find: where the rock is new
                if (want.ore && sideStep == null && b.mem.info(f[0], f[1], f[2]).height <= 0 && (judged == null || Math.abs(f[0] - judged[0]) + Math.abs(f[2] - judged[2]) + Math.abs(f[1] - judged[1]) >= 6)) {
                    judged = f.clone();
                    if (fresh(f, dirX, dirZ, 3, 12) < 0.3) {
                        int[] q = freshest(f);
                        if (q != null && (q[0] != dirX || q[1] != dirZ)) { b.log("gather: old tunnels along there, on to the " + (q[0] > 0 ? "east" : q[0] < 0 ? "west" : q[1] > 0 ? "south" : "north")); dirX = mainX = q[0]; dirZ = mainZ = q[1]; b.nav.stop(); poked = null; }
                        else if (q == null && b.tick - levelAt > 1200) { levelAt = b.tick; b.log("gather: old tunnels on every side at y " + f[1] + ", another level"); b.nav.stop(); deeper(); return R.RUN; }
                    }
                }
                note += ", tunnelling";
                g = null;
            }
            if (b.nav.state == Nav.State.MOVING && !(b.nav.goal() instanceof Goal.Any)) { b.nav.tick(out); return R.RUN; }
            if (b.nav.state == Nav.State.FAILED) {
                b.nav.stop();
                turn(f);
                if (++turns > 8) return comeBack("could not dig any further here");
            } else if (b.nav.state == Nav.State.ARRIVED) { b.nav.stop(); turns = Math.max(0, turns - 1); }
            st.maxY = g != null ? f[1] : f[1] + 1; // no popping back up to the surface
            b.nav.go(g != null ? g : new Goal.Near(f[0] + dirX * 8, f[1], f[2] + dirZ * 8, 2), st);
            b.nav.tick(out);
            return R.RUN;
        }
    }

    /** Throw away common rubble that only fills the bag, the way a miner does. */
    public static final class Toss extends Task {
        static final Set<String> RUBBLE = Set.of("cobblestone", "cobbled_deepslate", "dirt", "diorite", "granite", "tuff", "gravel", "netherrack", "deepslate", "blackstone");
        private double yaw;
        private int thrown, aimed;
        private long wait;
        private int nook = -1, cuts;
        private boolean blocked;
        private final Set<Integer> bad = new HashSet<>();
        private final List<int[]> dig = new ArrayList<>();
        private double under;
        private Set<String> only;
        /** Exactly these things and nothing else. */
        Toss only(Set<String> ids) { only = ids; return this; }
        /** Far from home with a full bag: everything that is worth less than this may go, so that nothing good is left in a chest out here. */
        Toss cheap(double most) { under = most; return this; }
        private List<Integer> list() {
            if (only != null) { List<Integer> q = new ArrayList<>(); for (int s = 0; s < 36; s++) if (only.contains(b.me.bag().get(s).id)) q.add(s); return q; }
            List<Integer> l = rubble(b);
            if (under <= 0 || !b.worths.known() || b.hasTask("cannon") || b.hasTask("build")) return l;
            List<Integer> k = new ArrayList<>();
            for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && !b.cfg.stays(i) && !l.contains(s) && !b.wanted(i.id) && b.worths.price(i) < under) k.add(s); }
            k.sort(Comparator.comparingDouble(s -> b.worths.price(b.me.bag().get(s))));
            for (int s : k) if (b.bag.free() + l.size() < 10) l.add(s);
            return l;
        }
        public Toss(Brain b) { super(b, "throw_away"); pick(); wait = b.tick + 4; note = "rubble"; }
        /** What I throw must land out of reach, or I pick it all up again: the longest free way, best where I came from. */
        private void pick() {
            dig.clear(); nook = -1; blocked = false;
            double back = b.me.yaw() + 180, by = back, best = -1;
            for (int k = 0; k < 20; k++) {
                double y = k < 16 ? back + k * 22.5 : (k - 16) * 90, r = run(y), v = r - Math.abs(Head.wrap(y - back)) * 0.005;
                if (v > best) { best = v; by = y; }
            }
            yaw = by;
            if (run(by) >= 3) return;
            // walled in: a small niche at eye height, thrown in there it stays there
            blocked = true;
            int x = P.floor(b.me.x()), y = P.floor(b.me.eyeY()), z = P.floor(b.me.z());
            List<int[]> cut = null; double cy = by; int side = 0;
            if (cuts < 4 && b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent()) > 0) for (int k = 0; k < 4; k++) {
                if (bad.contains(k)) continue;
                int dx = k == 1 ? -1 : k == 3 ? 1 : 0, dz = k == 0 ? 1 : k == 2 ? -1 : 0;
                List<int[]> l = new ArrayList<>(); boolean ok = true;
                for (int s = 1; s <= 3 && ok; s++) {
                    int cx = x + dx * s, cz = z + dz * s;
                    if (!safe(cx, y, cz)) ok = false;
                    if (!b.mem.known(cx, y, cz) || !PathSearch.open(b.mem.info(cx, y, cz))) l.add(new int[] {cx, y, cz});
                }
                if (ok && (cut == null || l.size() < cut.size())) { cut = l; cy = k * 90; side = k; }
            }
            if (cut != null && !cut.isEmpty()) { cuts++; bad.add(side); dig.addAll(cut); nook = 0; yaw = cy; blocked = false; }
        }
        private boolean safe(int x, int y, int z) {
            Cells.Info c = b.mem.info(x, y, z);
            if (c.id.contains("chest") || c.id.contains("barrel") || c.id.contains("furnace") || c.id.contains("bedrock") || c.id.contains("obsidian") || c.is(Cells.WATER) || b.foreign(x, z)) return false;
            for (int[] f : Avatar.FACE) { Cells.Info q = b.mem.info(x + f[0], y + f[1], z + f[2]); if (q.is(Cells.WATER) || q.id.contains("lava") || q.id.contains("gravel") || q.id.contains("sand") && !q.id.contains("stone")) return false; }
            return true;
        }
        /** How far a thing flies that way before a wall stops it. What I have not seen counts as wall. */
        private double run(double yaw) {
            double sx = -Math.sin(Math.toRadians(yaw)), sz = Math.cos(Math.toRadians(yaw));
            int ey = P.floor(b.me.eyeY());
            for (double d = 0.25; d <= 5; d += 0.25) for (int side = -1; side <= 1; side += 2) {
                int x = P.floor(b.me.x() + sx * d - sz * 0.13 * side), z = P.floor(b.me.z() + sz * d + sx * 0.13 * side);
                if (!free(x, ey, z) && !(d > 1.5 && free(x, ey - 1, z))) return d - 0.25;
            }
            return 5;
        }
        private boolean free(int x, int y, int z) { return b.mem.known(x, y, z) && PathSearch.open(b.mem.info(x, y, z)); }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); }
        private static final java.util.regex.Pattern LITTER = java.util.regex.Pattern.compile("(?:minecraft:(?:sand|red_sand|gravel|snowball|rabbit_hide|rabbit_foot|rotten_flesh|spider_eye|poisonous_potato|pointed_dripstone|dripstone_block|calcite|.*_sapling|egg|feather|ink_sac)|create:(?:crimsite|ochrum|veridium|scoria|scorchia|asurine|limestone)|.*:fireclay_ball)");
        static boolean litter(String id) { return LITTER.matcher(id).matches(); }
        /** Stacks that may go. One of cobblestone always stays, two while there is little of it at home. */
        public static List<Integer> rubble(Brain b) {
            int keep = b.owned(true).getOrDefault("minecraft:cobblestone", 0) > 320 ? 1 : 2;
            List<Integer> l = new ArrayList<>();
            Set<String> used = new HashSet<>();
            if (Radiation.harmful(b)) for (int s = 0; s < 36; s++) if (!b.me.bag().get(s).empty() && Radiation.hot(b.me.bag().get(s).id)) l.add(s);
            // on a building site none of it is rubble: walls are made of just that. And what a building still lacks is never thrown away
            if (b.hasTask("cannon") || b.hasTask("build")) return l;
            for (int s = 0; s < 36; s++) {
                ItemView i = b.me.bag().get(s);
                if (b.gunMiss.containsKey(i.id) || i.empty() || !i.id.startsWith("minecraft:") || !RUBBLE.contains(Names.path(i.id))) continue;
                if (i.id.equals("minecraft:cobblestone") && keep > 0) { keep--; continue; }
                if (!i.id.equals("minecraft:cobblestone") && used.add(i.id) && b.wanted(i.id)) continue; // the job is made of it
                l.add(s);
            }
            // worn out tools of my own: nothing they are good for as long as a better one is here
            for (int s = 0; s < 36; s++) {
                ItemView i = b.me.bag().get(s);
                if (i.empty() || !i.spent() || !i.id.matches("minecraft:(wooden|stone|iron)_(pickaxe|axe|shovel|sword|hoe)")) continue;
                if (b.bag.count(q -> q.kind.equals(i.kind) && !q.spent()) > 0) l.add(s);
            }
            // one shield on the arm is what a person carries: a second only fills the bag
            if (b.me.bag().size() > 40 && b.me.bag().get(40).kind.equals("shield") && b.me.bag().get(40).left() > 60 && (b.home == null || !b.nearHome(P.floor(b.me.x()), P.floor(b.me.z())) || !b.me.dimension().equals(b.home.dim()))) for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.equals("minecraft:shield") && !b.me.bag().get(s).enchanted) l.add(s);
            // with iron to spare a stone one that has seen its days only takes up room
            if (!b.thrifty()) for (int s = 0; s < 36; s++) {
                ItemView i = b.me.bag().get(s);
                if (!i.empty() && i.cheap() && !l.contains(s) && b.bag.count(q -> q.kind.equals(i.kind) && !q.cheap() && q.left() > 60) > 0) l.add(s);
            }
            if (b.bag.free() + l.size() < 4 && !b.hasTask("collect_all")) for (int s = 0; s < 36 && b.bag.free() + l.size() < 7; s++) {
                ItemView i = b.me.bag().get(s);
                if (!i.empty() && !l.contains(s) && LITTER.matcher(i.id).matches() && !b.wanted(i.id)) l.add(s);
            }
            // far more copper and lead than anything needs for days: one stack is plenty while the bag is full
            if (b.bag.free() + l.size() < 5 && !b.hasTask("collect_all")) {
                Set<String> kept = new HashSet<>();
                for (int s = 0; s < 36; s++) {
                    ItemView i = b.me.bag().get(s);
                    if (i.empty() || l.contains(s) || !i.id.matches("minecraft:raw_copper|[a-z_]+:raw_lead|createnuclear:nitrate|[a-z_]+:lignite") || b.wanted(i.id)) continue;
                    if (i.id.equals("minecraft:raw_copper") && kept.add(i.id)) continue;
                    l.add(s);
                }
            }
            // things the next steps are made of stay, whatever they are
            Map<String, Integer> own = b.owned(false);
            l.removeIf(k -> { ItemView i = b.me.bag().get(k); return !i.spent() && b.worths.need(i.id) >= own.getOrDefault(i.id, 0) && !Radiation.hot(i.id); });
            // still no room: whatever is worth least just now
            if (b.worths.known() && b.bag.free() + l.size() < 3 && !b.hasTask("collect_all")) {
                List<Integer> k = new ArrayList<>();
                for (int s = 0; s < 36; s++) if (!b.me.bag().get(s).empty() && !l.contains(s) && !b.wanted(b.me.bag().get(s).id) && b.worths.price(b.me.bag().get(s)) < 14) k.add(s);
                k.sort(Comparator.comparingDouble(s -> b.worths.price(b.me.bag().get(s))));
                for (int s : k) if (b.bag.free() + l.size() < 5) l.add(s);
            }
            l.removeIf(k -> b.cfg.stays(b.me.bag().get(k)));
            return l;
        }
        public R tick(Out out) {
            // back to where we came from first, or it all comes along again
            if (nook >= 0 && nook < dig.size()) {
                int[] c = dig.get(nook);
                if (!safe(c[0], c[1], c[2])) { pick(); return R.RUN; } // water or the like came to light
                nook++; wait = b.tick + 4;
                if (!free(c[0], c[1], c[2])) b.push(new Mine(b, c[0], c[1], c[2]).within(20), "a niche for the rubble");
                return R.RUN;
            }
            if (b.me.menu() == null && thrown == 0) {
                if (blocked) return done("no room here to throw rubble away");
                out.look = true; out.yaw = yaw; out.pitch = -12;
                boolean on = Math.abs(Head.wrap(b.me.yaw() - yaw)) < 6 && Math.abs(b.me.pitch() + 12) < 8;
                if (!on && ++aimed < 60) return R.RUN;
                if (b.tick >= wait && run(b.me.yaw()) < 2.7) { if (nook < 0 && cuts == 0 || cuts < 4) { cuts++; pick(); } else blocked = true; wait = b.tick + 4; return R.RUN; }
            }
            if (b.tick < wait) return R.RUN;
            wait = b.tick + 2 + b.rnd.nextInt(3);
            List<Integer> l = list();
            MenuView m = b.me.menu();
            if (l.isEmpty() || thrown > 40) { if (m != null) { b.me.closeMenu(); return R.RUN; } return done("threw away " + thrown + " stacks of rubble"); }
            if (m == null) { b.me.openInventory(); return R.RUN; }
            b.me.click(m.mine[l.get(0)], 1, Avatar.Click.THROW);
            thrown++;
            b.litterAt = P.pack(P.floor(b.me.x()), b.me.footY(), P.floor(b.me.z())); b.litterTick = b.tick;
            return R.RUN;
        }
    }

    /** Go back to where we died and take our things: loose drops, or the body left by the Corpse mod. */
    public static final class Recover extends Task {
        private final long at;
        private final String dim;
        private final Brain.Grave grave;
        private boolean told;
        private boolean arrived;
        private int looks, clicks, tries, empties, taken, blind, digs, downs;
        private final Set<String> left = new HashSet<>();
        private long wait, dig = Long.MIN_VALUE;
        private boolean seen, sunk, counted, retraced; private int filled;
        public Recover(Brain b) { this(b, b.graves.isEmpty() ? null : b.byWorth().get(0)); }
        Recover(Brain b, Brain.Grave g) { super(b, "recover_items"); grave = g; told = false; at = g == null ? Long.MIN_VALUE : g.at; dim = g == null ? "" : g.dim; if (g != null) at(at); }
        /** A place someone told us about. */
        Recover(Brain b, int x, int y, int z) { super(b, "recover_items"); grave = null; told = true; at = P.pack(x, y, z); dim = b.me.dimension(); at(at); }
        /** Killed close by: go and look first. Only when the one that did it still stands there is it worth dressing up for. */
        Recover peek() { peek = true; return this; }
        private boolean inGate() { for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) for (int h = 0; h <= 1; h++) if (b.mem.info(P.floor(b.me.x() + dx * 0.32), b.me.footY() + h, P.floor(b.me.z() + dz * 0.32)).is(Cells.PORTAL)) return true; return false; }
        /** Places to stand beside a body that lies in or at a portal, all of them outside it. Null when there is no portal there. */
        private List<Goal> gateSide(Sighting q) {
            int bx = P.floor(q.x), by = P.floor(q.y + 0.2), bz = P.floor(q.z); boolean gate = false; List<Goal> l = new ArrayList<>();
            for (int x = -3; x <= 3 && !gate; x++) for (int z = -3; z <= 3; z++) for (int y = -1; y <= 2; y++) gate |= b.mem.info(bx + x, by + y, bz + z).is(Cells.PORTAL);
            if (!gate) return null;
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = -1; y <= 1; y++) {
                if (Math.hypot(x, z) > 2.3 || !b.mem.known(bx + x, by + y, bz + z)) continue;
                boolean wet = false; for (int[] e : new int[][] {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) wet |= (e[0] == 0 && e[1] == 0) && (b.mem.info(bx + x, by + y, bz + z).is(Cells.PORTAL) || b.mem.info(bx + x, by + y + 1, bz + z).is(Cells.PORTAL));
                if (!wet && !Double.isNaN(PathSearch.floorY(b.mem, bx + x, by + y, bz + z))) l.add(new Goal.At(bx + x, by + y, bz + z));
            }
            return l;
        }
        private int views; private int[] viewed;
        private final List<double[]> way = new ArrayList<>();
        private boolean peek; private int backs; private long lastHot = -9999;
        /** I am standing next to it: none of the questions about a trip back there matter any more. */
        Recover beside() { told = true; return this; }
        private R over(R r) { if (grave != null) { if (r == R.DONE && (seen || taken > 0) || ++grave.tries > 2) b.graves.remove(grave); if (taken > 0) b.graves.removeIf(g -> g != grave && g.when == grave.when && !g.dim.equals(grave.dim) && (g.moved || grave.moved)); b.save(); } return r; }
        protected R fail(String w) { return over(super.fail(w)); }
        protected R done(String w) {
            R r = over(super.done(w)); next();
            // a bag full of what I had on me then: home with it, everything else can wait
            if (b.after == null && taken >= 8 && b.bag.free() < 20 && b.home != null && b.home.dim().equals(b.me.dimension()) && !b.doing(Set.of("raid"))) { b.event("note", "home with my things first"); b.after = new HomeWith(b).within(1200); }
            return r;
        }
        /** I died here more than once: the other bodies close by are on the same trip. */
        private void next() {
            if (b.bag.free() < 4 || b.me.health() < 12 || b.threats.busy()) return;
            Brain.Grave n = null; double nd = 45;
            for (Brain.Grave g : b.graves) { double d = P.dist(g.at, b.me.x(), b.me.y(), b.me.z()); if (g != grave && g.dim.equals(dim) && g.goes < 3 && b.match(g.at) && (g.worth || d < 16) && d < nd && (b.dares(g) || !b.zoned(g.at))) { nd = d; n = g; } }
            if (n == null) return;
            b.event("note", "another body of mine lies " + Math.round(nd) + " blocks from here");
            b.after = new Recover(b, n).within(400);
        }
        public void pause() { if (b.me.menu() != null) b.me.closeMenu(); b.nav.stop(); }
        public R tick(Out out) {
            if (at == Long.MIN_VALUE) return fail("I do not know of a death to go back to");
            if (!dim.equals(b.me.dimension())) return fail("my things are in " + dim);
            // backed off from what stands there: walking straight back in only meets it again
            if (b.hot != null && b.tick - b.hot[3] < 1200 && taken == 0 && b.me.menu() == null && Math.hypot(b.hot[0] - P.x(at), b.hot[2] - P.z(at)) < 18 && P.dist(at, b.me.x(), b.me.y(), b.me.z()) > 9) {
                if (b.hot[3] - lastHot > 200) {
                    backs++;
                    // the next time from another side
                    if (way.size() > 1) { b.burntWay = List.copyOf(way); b.burntTill = b.tick + 2400; way.clear(); b.log("driven off: next time another way round"); }
                }
                lastHot = (long) b.hot[3];
                if (backs > 2) { b.nav.stop(); b.later = true; b.event("note", "driven off there " + backs + " times: not again like this, better gear first"); return super.fail("they still stand there"); }
                if (!b.threats.busy() && b.tick - b.hot[3] < 700 && (b.me.health() < 18 || b.tick - b.hot[3] < 240)) {
                    note = "letting them calm down first"; b.nav.stop();
                    if (b.me.food() < 20 && b.hands.hasFood(false)) b.hands.eat(out, false); else b.lookAround(out);
                    return R.RUN;
                }
            }
            { double d = P.dist(at, b.me.x(), b.me.y(), b.me.z()); if (d > 3 && d < 17 && b.tick % 3 == 0 && !b.threats.busy()) { double[] l = way.isEmpty() ? null : way.get(way.size() - 1); if (l == null || Math.hypot(l[0] - b.me.x(), l[2] - b.me.z()) > 2) { way.add(new double[] {b.me.x(), b.me.y(), b.me.z()}); if (way.size() > 14) way.remove(0); } } }
            if (peek && taken == 0 && b.me.menu() == null) for (Sighting s : b.threats.hostile) if (!s.heard && P.dist(at, s.x, s.y, s.z) < 16 && P.dist(at, b.me.x(), b.me.y(), b.me.z()) > 5) {
                b.nav.stop(); b.event("note", "a " + Names.path(s.type) + " still stands there: better armour first"); b.later = true;
                return super.fail("not while it stands there");
            }
            // over there at the portal already, to fetch just this: no second thoughts. And not going now does not make the things worth less
            if (!told && !peek && !b.dares(grave) && b.zoned(at) && !b.doing(Set.of("raid"))) return super.fail("that is where the monsters come from, not without armour");
            if (!counted) { counted = true; if (grave != null && ++grave.goes > 3) { b.graves.remove(grave); b.save(); return fail("I have been there often enough, those things are lost"); } }
            MenuView m = b.me.menu();
            if (m != null) {
                if (b.tick < wait) return R.RUN;
                wait = b.tick + 3 + b.rnd.nextInt(3);
                // the dearest first, and when the bag is full the cheapest stack in it makes room
                int top = -1, low = -1;
                for (int i = 0; i < m.own; i++) if (!m.slots.get(i).empty() && (top < 0 || b.worths.price(m.slots.get(i)) > b.worths.price(m.slots.get(top)))) top = i;
                if (top >= 0 && ++empties <= 160) {
                    if (b.bag.free() > 0) { b.me.click(top, 0, Avatar.Click.QUICK); taken++; return R.RUN; }
                    for (int s = 0; s < 36; s++) if (!b.cfg.stays(b.me.bag().get(s))) if (low < 0 || b.worths.price(b.me.bag().get(s)) < b.worths.price(b.me.bag().get(low))) low = s;
                    if (low >= 0 && b.worths.price(b.me.bag().get(low)) + 2 < b.worths.price(m.slots.get(top))) { left.add(b.me.bag().get(low).id); b.me.click(m.mine[low], 1, Avatar.Click.THROW); return R.RUN; }
                }
                b.me.closeMenu();
                b.push(new Collect(b, i -> !left.contains(i), 10, 12), "loose things");
                clicks = 99;
                return R.RUN;
            }
            Sighting body = null;
            for (Sighting s : b.vision.sightings.values()) if (s.type.equals("corpse:corpse") && s.tame && Math.hypot(s.x - P.x(at) - 0.5, s.z - P.z(at) - 0.5) < 12 && (body == null || Math.hypot(s.x - P.x(at) - 0.5, s.z - P.z(at) - 0.5) < Math.hypot(body.x - P.x(at) - 0.5, body.z - P.z(at) - 0.5))) body = s;
            if (body != null) seen = true;
            if (body != null && clicks < 6) {
                double d = body.dist(b.me.x(), b.me.y(), b.me.z());
                // it lies in lava: stone into that, one block after the other from where I stand, until I can get at it
                if (d > 2.4 && d < 7 && filled < 24 && b.bag.countBuilding() > 0 && b.me.onGround()) {
                    int bx = P.floor(body.x), by = P.floor(body.y + 0.2), bz = P.floor(body.z); long hot = Long.MIN_VALUE; double hd = 4.3;
                    for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = 1; dy >= 0; dy--) {
                        int cx = bx + dx, cy = by + dy, cz = bz + dz;
                        if (dx == 0 && dz == 0 && dy >= 0 || !b.mem.info(cx, cy, cz).is(Cells.LAVA) || b.hands.support(cx, cy, cz, false) == null) continue;
                        // a causeway straight to it, not the whole pool
                        double lx = body.x - b.me.x(), lz = body.z - b.me.z(), ll = Math.max(0.5, Math.hypot(lx, lz)), px = cx + 0.5 - b.me.x(), pz = cz + 0.5 - b.me.z(), along = (px * lx + pz * lz) / ll, side = Math.abs(px * lz - pz * lx) / ll;
                        if (along < 0 || along > ll || side > 0.95) continue;
                        double q = P.dist(P.pack(cx, cy, cz), b.me.x(), b.me.eyeY(), b.me.z());
                        if (q < hd) { hd = q; hot = P.pack(cx, cy, cz); }
                    }
                    if (hot != Long.MIN_VALUE) { filled++; b.nav.stop(); b.push(new Place(b, b.bag.building(), P.x(hot), P.y(hot), P.z(hot), false).within(6), "stone into the lava round my things"); return R.RUN; }
                }
                // never with a foot in the portal: that takes me away before I have anything out of it
                List<Goal> dry = gateSide(body);
                if (dry != null && (inGate() || d > 3.1)) {
                    Nav.State s = walk(b, out, dry.isEmpty() ? new Goal.Near(P.floor(body.x), P.floor(body.y + 0.2), P.floor(body.z), 3) : new Goal.Any(dry), through(b, tries));
                    if (s == Nav.State.FAILED && ++tries > 2) return fail("cannot get to my body beside the portal: " + b.nav.why);
                    if (s != Nav.State.MOVING) { b.nav.stop(); if (inGate()) { double gx = b.me.x() - body.x, gz = b.me.z() - body.z; out.move(b.me, gx, gz); } }
                    return R.RUN;
                }
                if (dry == null && d > 2.6) {
                    Nav.State s = walk(b, out, new Goal.Near(P.floor(body.x), P.floor(body.y + 0.2), P.floor(body.z), 2), through(b, tries));
                    if (s == Nav.State.FAILED && ++tries > 2) return fail("cannot get to my body: " + b.nav.why);
                    if (s != Nav.State.MOVING) b.nav.stop();
                    return R.RUN;
                }
                b.nav.stop();
                out.lookAt(b.me, body.x, body.y + body.height * 0.5, body.z);
                out.precise = true;
                Avatar.Cross c = b.me.cross();
                if (c != null && !c.block() && c.entity() == body.id) { if (b.tick > wait) { out.useTap = true; wait = b.tick + 25; clicks++; } return R.RUN; }
                // something is between us: dig it away when it is only ground, else come closer, right on top of it
                if (++blind > 25) {
                    Cells.Info i = c != null && c.block() ? b.mem.info(c.x(), c.y(), c.z()) : null;
                    if (i != null && i.breakable() && Names.natural(i.id) && !b.foreign(c.x(), c.z()) && (dig == Long.MIN_VALUE || dig == P.pack(c.x(), c.y(), c.z()) || digs < 6)) { long q = P.pack(c.x(), c.y(), c.z()); if (q != dig) { dig = q; digs++; } b.hands.mine(out, c.x(), c.y(), c.z()); }
                    else if (Math.hypot(body.x - b.me.x(), body.z - b.me.z()) > 0.4) { out.move(b.me, body.x - b.me.x(), body.z - b.me.z()); if (b.me.bumped()) out.jump = true; }
                    if (blind > 400) return fail("I cannot get a clear view of my body");
                }
                return R.RUN;
            }
            // the way I went that time is open and known: along it, not through new rock from somewhere else
            if (!arrived && !retraced && grave != null && grave.route.size() > 5 && P.dist(at, b.me.x(), b.me.y(), b.me.z()) > 14 && b.me.onGround()) {
                long s = grave.route.get(0);
                if (P.dist(s, b.me.x(), b.me.y(), b.me.z()) < 40) { retraced = true; b.nav.stop(); b.push(new WayBack(b, grave.route).within(500), "the way I went that time"); return R.RUN; }
            }
            if (!arrived) {
                if (downs < 2 && b.me.onGround() && Descend.fits(b, P.x(at), P.y(at), P.z(at))) { downs++; b.nav.stop(); b.push(new Descend(b, P.x(at), P.y(at), P.z(at)).within(420), "my things lie down there"); return R.RUN; }
                Nav.State s = walk(b, out, new Goal.Near(P.x(at), P.y(at), P.z(at), 2.5), through(b, tries));
                if (s == Nav.State.ARRIVED) { arrived = true; b.nav.stop(); b.push(new Collect(b, i -> true, 10, 25), "my things"); }
                if (s == Nav.State.FAILED) { b.nav.stop(); if (++tries > 2) return fail("cannot get back to where I died: " + b.nav.why); }
                return R.RUN;
            }
            if (viewed != null && looks++ < 90 && clicks == 0) { out.lookAt(b.me, P.x(at) + 0.5, P.y(at) + 0.3, P.z(at) + 0.5); return R.RUN; }
            if (looks++ < 90 && clicks == 0) { b.sweep(out, 260, 70, 18); return R.RUN; }
            // a post or a wall between me and that spot proves nothing: from two other sides, where it lies open before me
            if (!seen && taken == 0 && !sunk && views < 2) {
                views++;
                int vx = P.x(at), vy = P.y(at), vz = P.z(at); int[] best = null; double bd = 1e9;
                for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = 1; dy >= -1; dy--) {
                    double r = Math.hypot(dx, dz), away = Math.hypot(vx + dx + 0.5 - b.me.x(), vz + dz + 0.5 - b.me.z());
                    if (r < 1.5 || r > 4.2 || away < 1.5 || viewed != null && Math.hypot(vx + dx - viewed[0], vz + dz - viewed[2]) < 3) continue;
                    double fl = PathSearch.floorY(b.mem, vx + dx, vy + dy, vz + dz);
                    if (Double.isNaN(fl) || !b.mem.known(vx + dx, vy + dy, vz + dz) || b.mem.info(vx + dx, vy + dy, vz + dz).is(Cells.PORTAL | Cells.WATER | Cells.LAVA)) continue;
                    if (!Goal.open(b.mem, vx + dx + 0.5, fl + 1.62, vz + dz + 0.5, vx + 0.5, vy + 0.4, vz + 0.5, vx, vy, vz)) continue;
                    // rather well round it than next to where I stand
                    double s = away * 0.5 - Math.abs((vx + 0.5 - b.me.x()) * dz - (vz + 0.5 - b.me.z()) * dx) / Math.max(1, Math.hypot(vx + 0.5 - b.me.x(), vz + 0.5 - b.me.z()));
                    if (s < bd) { bd = s; best = new int[] {vx + dx, vy + dy, vz + dz}; }
                }
                if (best != null) { viewed = best; looks = 60; b.push(new Goto(b, best[0], best[1], best[2], 0.6).within(25), "a look from the side"); return R.RUN; }
                views = 2;
            }
            // it falls and it sinks: at the bottom below that spot, then
            if (!seen && taken == 0 && !sunk) {
                sunk = true;
                int fy = P.y(at);
                while (P.y(at) - fy < 50 && b.mem.known(P.x(at), fy - 1, P.z(at)) && b.mem.info(P.x(at), fy - 1, P.z(at)).height <= 0) fy--;
                if (P.y(at) - fy >= 3 || Math.abs(b.me.y() - fy) > 5) {
                    looks = 0; tries = 0;
                    b.push(Descend.fits(b, P.x(at), fy, P.z(at)) ? new Descend(b, P.x(at), fy, P.z(at)).within(420) : new Goto(b, P.x(at), fy, P.z(at), 5).within(240), "it may have sunk to the bottom");
                    return R.RUN;
                }
            }
            // killed at the portal: the body may have gone through it without me
            if (!seen && taken == 0 && grave != null && !grave.moved && b.graves.stream().noneMatch(g -> g.moved && g.when == grave.when)) for (String o : new String[] {"minecraft:overworld", "minecraft:the_nether"}) {
                Long here = b.portals.get(dim), there = b.portals.get(o);
                if (o.equals(dim) || here == null || there == null || P.dist(at, P.x(here), P.y(here), P.z(here)) > 9) continue;
                Brain.Grave g = new Brain.Grave(there, o, grave.worth, 0); g.moved = true; g.value = grave.value; g.when = grave.when; b.graves.add(g); b.save();
                b.event("note", "not here: it may have gone through the portal, I look on the other side");
            }
            // I stood there and looked: what lay there is gone, for all that I lost at this place
            if (taken == 0 && !seen && grave != null) { b.graves.removeIf(g -> !g.moved && g.dim.equals(dim) && P.dist(g.at, P.x(at), P.y(at), P.z(at)) < 14); b.save(); }
            return done(taken > 0 ? "got my things back, " + taken + " stacks" : "went back, there was nothing left");
        }
    }

    /**
     * Stay up instead of sleeping, safely under ground and busy, and be on the surface at first light:
     * spiders and creepers do not burn, so that is when they are easy to find and easy to see.
     */
    static final class Vigil extends Task {
        private int digs, shelters;
        private long shut;
        private boolean up;
        Vigil(Brain b) { super(b, "wait_for_dawn"); note = "monsters are out at first light"; }
        public boolean patient() { return true; }
        public R tick(Out out) {
            long t = b.me.dayTime();
            boolean work = b.nightWork() && !b.bag.weapon().empty();
            if (t >= 300 && t < 1800 || work && t > 13100 && t < 21000) {
                if (!up && !b.me.openSky() && Surface.deep(b)) { up = true; b.push(new Surface(b), "first light"); return R.RUN; }
                return done("it is morning");
            }
            b.stayUp = b.tick + 1300;
            long end = work ? t < 13100 ? 13100 : 24000 : t < 12500 ? 12300 : 23000;
            if (digs < (work ? 25 : 6) && end - t > (work ? 400 : 1200) && b.cfg.nightMine && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 30) > 0 && b.bag.free() > 3 && b.me.health() > 10 && !(t > 12500 && b.me.openSky())) {
                digs++;
                Gather g = Gather.night(b);
                g.deadline = b.tick + (end - t);
                b.push(g, "using the time");
                return R.RUN;
            }
            // no more digging: then at least behind a closed lid
            if (t > 12500 && b.me.openSky() && b.tick > shut) { shut = b.tick + 900; if (++shelters < 8) { b.push(new Shelter(b), "until first light"); return R.RUN; } }
            b.rest(out);
            return R.RUN;
        }
    }
    /** Find an animal, kill it, take the meat. */
    public static final class Hunt extends Task {
        static final Set<String> GAME = Set.of("cow", "pig", "sheep", "chicken", "rabbit", "mooshroom", "phyg", "flying_cow", "sheepuff", "hoglin_calf");
        private final int n;
        private int kills, legs, blocked, prey = -1, lairs, waits;
        private long chase;
        /** Circles round home when that is not far, so that one hunt after the other does not lead away for ever. */
        private final double[] mid = b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) < b.cfg.searchRadius * 1.6 ? new double[] {P.x(b.home.pos()), P.z(b.home.pos())} : new double[] {b.me.x(), b.me.z()};
        private final Set<Integer> skip = new HashSet<>();
        private boolean monsters;
        private long grabbed;
        private int armed;
        private int dawns;
        private Set<String> kinds;
        private String item = "";
        private int amount, hadItem;
        /** Only these animals or monsters, until we hold this many more of the item. */
        public Hunt only(Set<String> k, String item, int amount) { kinds = k; this.item = item; this.amount = amount; monsters = k.stream().anyMatch(Threats::monster); hadItem = b.bag.count(item); note = amount + " " + item; return this; }
        /** Animals, not monsters. */
        boolean daylight() { return !monsters; }
        private boolean fair(Sighting s) {
            if (!s.hostile && b.foreign(P.floor(s.x), P.floor(s.z))) return false;
            if (kinds != null && !kinds.contains(Names.path(s.type))) return false;
            if (quick && Math.hypot(s.x - from[0], s.z - from[1]) > 26) return false;
            // a monster is fair game when we are in good shape; the fighting itself is left to the survival part
            if (kinds != null && s.hostile) return !s.heard && !skip.contains(s.id) && b.me.health() > 14 && s.dist(b.me.x(), b.me.y(), b.me.z()) < 40;
            if (quick && Math.hypot(s.x - from[0], s.z - from[1]) > 20 || PathSearch.wet(b.mem.info(P.floor(s.x), P.floor(s.y + 0.1), P.floor(s.z)))) return false;
            return s.animal && !s.baby && !s.named && !s.tame && !b.kept(s) && !s.heard && !skip.contains(s.id) && GAME.contains(Names.path(s.type))
                    && !(b.nearHome(P.floor(s.x), P.floor(s.z)) && b.cfg.spareHomeAnimals && b.me.food() > 6) && s.dist(b.me.x(), b.me.y(), b.me.z()) < 80;
        }
        public Hunt(Brain b, int n) { super(b, "hunt"); this.n = n; }
        private boolean quick;
        private final double[] from = {b.me.x(), b.me.z()};
        /** One that stands by the way: no chase, no search and no cooking for it. */
        Hunt passing() { quick = true; return this; }
        private boolean cooked;
        /** A hunt ends with cooked meat, not with raw meat in the bag. */
        private R over(String w) {
            if (!cooked && !quick && (n > 1 || Work.Cook.raw(b) > 3) && Work.Cook.can(b)) { cooked = true; b.push(new Work.Cook(b), "the meat"); return R.RUN; }
            return done(w);
        }
        public void pause() { b.nav.stop(); }
        public void childDone(Task c, boolean good) { if (good && c instanceof Catch && c.note.startsWith("at their")) waits = 1; }
        public R tick(Out out) {
            note = kinds != null ? b.bag.count(item) - hadItem + "/" + amount + " " + item : kills + "/" + n;
            if (kinds != null && b.bag.count(item) - hadItem >= amount) return done("got " + amount + " " + item);
            if (monsters && armed < 3 && b.me.dimension().equals("minecraft:overworld") && b.threats.nearest() > 16) {
                int k = armed++;
                if (k == 0 && b.bag.count(i -> i.kind.equals("sword") && i.left() > 40) == 0) {
                    for (String m : List.of("diamond", "iron", "stone")) if (b.chests.total("minecraft:" + m + "_sword", b.me.dimension()) > 0) { b.push(new Withdraw(b, "minecraft:" + m + "_sword", 1, null).within(200), "a sword first"); return R.RUN; }
                    if (b.recipes != null) { b.push(new Craft(b, "minecraft:stone_sword", 1, 1).within(200), "a sword first"); return R.RUN; }
                }
                if (k == 1 && b.me.bag().size() > 40 && b.me.bag().get(40).empty() && b.bag.count("minecraft:shield") == 0 && b.chests.total("minecraft:shield", b.me.dimension()) > 0) { b.push(new Withdraw(b, "minecraft:shield", 1, null).within(200), "my shield"); return R.RUN; }
                if (k == 2) { Task w = Work.wear(b, false); if (w != null) { b.push(w, "getting ready"); return R.RUN; } }
                return R.RUN;
            }
            // what fell when the fighting was done by the reflexes
            if (monsters && b.tick > grabbed) for (Sighting q : b.vision.sightings.values()) if (q.item && q.detail.equals(item) && q.dist(b.me.x(), b.me.y(), b.me.z()) < 24) {
                grabbed = b.tick + 300; prey = -1; b.nav.stop();
                b.push(new Collect(b, i -> i.equals(item), 26, 12).at_(P.pack(P.floor(q.x), P.floor(q.y + 0.1), P.floor(q.z))), "drops");
                return R.RUN;
            }
            long h = b.me.dayTime();
            boolean dark = b.nightWork() && h > 13000 && h < 22300 && !b.bag.weapon().empty() && b.me.health() > 12; // they are all out now, no need to wait for the morning
            boolean early = h < 3000 || dark;
            if (monsters && prey < 0 && b.me.hasSky() && b.me.dimension().equals("minecraft:overworld") && legs >= (early ? 9 : 3)) {
                // hardly any about by day
                if (++dawns > 2) return b.bag.count(item) > hadItem ? done("got some " + item) : fail("met no " + String.join(" or ", kinds) + " on two mornings");
                legs = early ? 3 : 0;
                if (!early) { b.push(new Vigil(b), "none about by day"); return R.RUN; }
                b.push(new Explore(b, 100, 1, null, null).until(this::fair).outside().within(new double[] {mid[0], mid[1], b.cfg.searchRadius * 1.5}), "looking for " + String.join(", ", kinds));
                return R.RUN;
            }
            if (kills >= n) return over("hunted " + kills);
            Avatar a = b.me;
            Sighting t = b.vision.sightings.get(prey);
            if (prey >= 0 && t == null) {
                // gone: dead if we were on it, otherwise lost
                boolean close = b.tick - chase < 1200 && target != null && Math.hypot(target[0] - a.x(), target[2] - a.z()) < 5;
                prey = -1;
                b.nav.stop();
                if (close) { kills++; b.push(new Collect(b, i -> true, 7, 8), "drops"); return R.RUN; }
            }
            if (t == null) {
                double bd = 80;
                for (Sighting s : b.vision.sightings.values()) {
                    if (!fair(s)) continue;
                    double d = s.dist(a.x(), a.y(), a.z());
                    if (d < bd) { bd = d; t = s; }
                }
                if (t == null && quick) return kills > 0 ? done("hunted " + kills) : fail("it is gone");
                if (t == null) {
                    long h0 = Long.MIN_VALUE;
                    double far = 220;
                    if (kinds == null) for (var e : b.herds.entrySet()) { double q = Math.hypot(P.x(e.getKey()) - a.x(), P.z(e.getKey()) - a.z()); if (q < far && b.tick - e.getValue() < 48000 && !b.foreign(e.getKey())) { far = q; h0 = e.getKey(); } }
                    if (h0 != Long.MIN_VALUE) {
                        // I have seen some there today
                        b.herds.remove(h0);
                        Goto go = new Goto(b, P.x(h0), null, P.z(h0), 6);
                        go.stopSee = this::fair;
                        b.push(go.within(90), "I saw animals there");
                        return R.RUN;
                    }
                    // blazes: through the fortress the one way that works there, wherever it leads, and not to and fro between two places
                    if (kinds != null && kinds.contains("blaze") && a.dimension().equals("minecraft:the_nether")) {
                        if (Catch.handy(b)) return R.RUN;
                        if (waits > 0 && waits < 9) { waits++; b.push(new Survey(b, null, 1), "they live here"); return R.RUN; }
                        if (++legs > 12) return kills > 0 ? over("hunted " + kills) : fail("I met no blaze");
                        waits = 0; b.push(Catch.search(b, this::fair).within(900), "through the fortress");
                        return R.RUN;
                    }
                    if (kinds != null) for (String k : kinds) {
                        if (k.equals("blaze") && !a.dimension().equals("minecraft:the_nether")) continue;
                        long[] l = {b.lair(k)};
                        if (l[0] == Long.MIN_VALUE && k.equals("blaze")) { double[] nd = {1e9}; b.scanNear(i -> i.is(Cells.SPAWNER), 300, (p, d) -> { if (d < nd[0]) { nd[0] = d; l[0] = p; } }); }
                        if (l[0] == Long.MIN_VALUE) continue;
                        // where they live the next one comes by itself: wait for it there, that is quicker than any search
                        if (P.dist(l[0], a.x(), a.y(), a.z()) < 9) { if (waits++ < 14) { b.push(new Survey(b, null, 1), "they live here"); return R.RUN; } continue; }
                        if (lairs++ >= 5) continue;
                        waits = 0;
                        Goto go = new Goto(b, P.x(l[0]), P.y(l[0]), P.z(l[0]), 5); go.stopSee = this::fair;
                        b.push(go.within(200), "where they live"); return R.RUN;
                    }
                    if (++legs > (kinds != null ? 20 : 10)) return kills > 0 ? over("hunted " + kills) : fail("no animals found");
                    b.push(new Explore(b, 60, 1, null, null).until(this::fair).outside().within(new double[] {mid[0], mid[1], b.cfg.searchRadius * 1.5}), "looking for animals");
                    return R.RUN;
                }
                prey = t.id;
                waits = 0;
                chase = b.tick;
                b.nav.stop();
            }
            if (b.tick - chase > 900) { skip.add(prey); prey = -1; b.nav.stop(); return R.RUN; }
            at(t.x, t.y, t.z);
            double d = t.dist(a.x(), a.y(), a.z());
            if (monsters) b.threats.quarry(t.id);
            if (d >= 4.5) blocked = 0;
            else if (a.cross() == null || a.cross().block() || a.cross().entity() != t.id) { if (++blocked > 110) { blocked = 0; skip.add(prey); prey = -1; b.nav.stop(); return R.RUN; } }
            else blocked = 0;
            if (d < 3.2 && (blocked < 25 || d < 1.2)) { // longer than that there is something in between: closer, and then leave it
                b.nav.stop();
                ItemView w = b.bag.weapon();
                if (w.slot >= 0 && w.slot < 9 && a.selected() != w.slot) a.select(w.slot);
                out.lookAt(a, t.x + t.vx * 2, t.y + t.height * 0.55, t.z + t.vz * 2);
                out.urgent = true;
                if (d > 2.2) out.move(a, t.x - a.x(), t.z - a.z());
                Avatar.Cross c = a.cross();
                if (a.charge() > 0.92f && c != null && !c.block() && c.entity() == t.id) out.attackTap = true;
                return R.RUN;
            }
            Goal g = b.nav.goal();
            // a new way only with the feet on the ground: in the middle of a jump there is no changing one's mind
            if (g instanceof Goal.Near q && Math.hypot(q.gx() + 0.5 - t.x, q.gz() + 0.5 - t.z) > 2 && (a.onGround() || a.inWater() || a.climbing()) || b.nav.state == Nav.State.ARRIVED) { b.nav.stop(); g = null; }
            Nav.State s = walk(b, out, g instanceof Goal.Near ? g : new Goal.Near(P.floor(t.x), P.floor(t.y + 0.2), P.floor(t.z), blocked > 24 ? 0.9 : 1.8), travel(b).dig(false));
            if (s == Nav.State.FAILED) { skip.add(prey); prey = -1; b.nav.stop(); }
            return R.RUN;
        }
    }

    // ---------------------------------------------------------------- containers

    /** Shared part: walk to a container, open it like a player, act, close it. */
    /** Something of no account that stands there and can go: earth and stone, a plank, a crafting table. Never a chest, a machine or a piece of a build. */
    static boolean loose(Brain b, int x, int y, int z) {
        Cells.Info q = b.mem.info(x, y, z);
        return b.mem.known(x, y, z) && q.height > 0 && q.breakable() && !b.foreign(x, z) && !b.stations.inside(b.me.dimension(), x, y, z)
                && (q.is(Cells.WORKBENCH) || !q.is(Cells.CONTAINER | Cells.MACHINE | Cells.FURNACE | Cells.BED | Cells.DOOR | Cells.SPAWNER) && !q.id.endsWith("farmland") && (Names.natural(q.id) || q.id.endsWith("_planks") || q.id.matches("minecraft:(cobblestone|cobbled_deepslate|torch|ladder|scaffolding)")));
    }
    /** What stands on a thing or right before it and keeps me from getting at it, the one nearest to me; or MIN_VALUE. */
    static long inTheWay(Brain b, int x, int y, int z) {
        if (b.mem.info(x, y, z).id.contains("chest") && b.mem.info(x, y + 1, z).is(Cells.OPAQUE) && loose(b, x, y + 1, z)) return P.pack(x, y + 1, z);
        long best = Long.MIN_VALUE; double bd = 1e9;
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {0, 0}}) for (int h = d[0] == 0 && d[1] == 0 ? 1 : 0; h <= 1; h++) {
            if (!loose(b, x + d[0], y + h, z + d[1])) continue;
            double e = P.dist(P.pack(x + d[0], y + h, z + d[1]), b.me.x(), b.me.eyeY(), b.me.z()) - (b.mem.info(x + d[0], y + h, z + d[1]).is(Cells.WORKBENCH) ? 3 : 0);
            if (e < bd) { bd = e; best = P.pack(x + d[0], y + h, z + d[1]); }
        }
        return best;
    }
    abstract static class AtBox extends Task {
        private int more_;
        private static final Set<String> OUT = Set.of("gather", "stairs", "explore", "raid", "recover_items", "hunt", "strip", "haul", "portal", "sail", "fill");
        /**
         * One walk, two jobs: a chest of mine far from home is open and I go back with room in the bag. What is of use at
         * home comes along, the dearest first, so nobody has to come back for it.
         */
        final boolean along(MenuView m) {
            Chests.Rec r = b.chests.all.values().stream().filter(c -> c.pos == box && c.dim.equals(b.me.dimension())).findFirst().orElse(null);
            if (m.terminal || b.asked() || b.errand()) return false; // a store of his is where things belong, and on a job for him only what the job needs comes along
            if (box == Chests.PACK || more_ >= 30 || b.home == null || !b.home.dim().equals(b.me.dimension()) || b.bag.free() < 6 || Math.hypot(P.x(box) - P.x(b.home.pos()), P.z(box) - P.z(b.home.pos())) < 40 && Math.abs(P.y(box) - P.y(b.home.pos())) < 16) return false;
            if (r != null && (b.chests.machine.test(r) || b.chests.closed.test(r) || r.block != null && r.block.startsWith("lootr:"))) return false;
            if (b.doing(OUT)) return false;
            int at = -1; double bp = 0;
            for (int i = 0; i < m.own; i++) { ItemView v = m.slots.get(i); if (v.empty() || Haul.rk(b, v.id) >= 99 || v.spent()) continue; double p = b.worths.price(v); if (p > bp) { bp = p; at = i; } }
            if (at < 0) return false;
            if (more_++ == 0) b.log("while I am here: what is of use at home comes along");
            b.me.click(at, 0, Avatar.Click.QUICK);
            return true;
        }
        /** No way to it: before giving up, whatever blocks it goes. */
        private boolean freeUp() {
            if (cleared >= 5 || b.hasTask("cannon")) return false; // on his building site nothing is cleared away for a look into a chest
            long p = inTheWay(b, P.x(box), P.y(box), P.z(box));
            if (p == Long.MIN_VALUE || P.dist(p, b.me.x(), b.me.y(), b.me.z()) > 12) return false;
            cleared++; near = 0; walkFails = 0; blind = 0; there = false; b.nav.stop();
            b.log(b.mem.info(P.x(p), P.y(p), P.z(p)).id + " at " + P.str(p) + " is in the way, out with it");
            b.push(new Collect(b, i -> i.endsWith("crafting_table"), 5, 3).at_(p), "what stood there");
            b.push(new Mine(b, P.x(p), P.y(p), P.z(p)).within(25), "it is in the way");
            return true;
        }
        protected long box = Long.MIN_VALUE;
        private int clicks, tries, walkFails;
        private long wait;
        private boolean opened, calm; /** Parting a stack in my hand: that goes as fast as with any chest. */ boolean brisk;
        /** Moving a whole store: shift held and the mouse drawn over the slots, as one does with a mouse that takes a slot a tick. */
        final boolean swift() { return b.hasTask("move_store"); }
        /** Slots I have just clicked: what they show is from before that. */
        final Map<Integer, Long> fresh = new HashMap<>();
        final boolean again(int s) { Long t = fresh.get(s); return t != null && b.tick - t < 14; }
        private int loads; private long slowly;
        AtBox(Brain b, String name) { super(b, name); }
        /** @return RUN while busy inside, DONE to close and move on. */
        abstract R inside(MenuView m, Out out);
        abstract void unreachable(String why);
        /** At the end of a job the terminal may be left open for the next one; whoever interrupts me shuts it himself. */
        public void pause() { if (b.me.menu() != null && b.keptOpen == Long.MIN_VALUE) b.me.closeMenu(); opened = false; there = false; b.nav.stop(); }
        private final Set<Long> granted = new HashSet<>();
        protected void begin(long p) { double way = p == Chests.PACK ? 0 : P.dist(p, b.me.x(), b.me.y(), b.me.z()); if (way > 60 && granted.add(p)) b.grant((int) (way * 7)); box = p; clicks = tries = walkFails = near = slow = 0; shy.clear(); opened = false; calm = false; loads = 0; there = false; b.nav.stop(); if (p != Chests.PACK) at(p); }
        /** True when finished with this box. */
        protected boolean run(Out out) {
            int x = P.x(box), y = P.y(box), z = P.z(box);
            MenuView m = b.me.menu();
            // something else is open: the key works only without it
            if (b.keptOpen != Long.MIN_VALUE && m != null) {
                if (b.keptOpen != box) { b.shutKept("next is another chest, " + name); wait = b.tick + 6; return false; }
                b.keptOpen = Long.MIN_VALUE; opened = true; fresh.clear(); wait = b.tick + 3 + b.rnd.nextInt(3); slowly = 0; return false;
            }
            if (m != null && box == Chests.PACK && !m.pack) { if (b.tick >= wait) { b.me.closeMenu(); wait = b.tick + 6; } return false; }
            if (m != null) {
                if (!opened) { opened = true; fresh.clear(); wait = b.tick + (swift() ? 4 : 7) + b.rnd.nextInt(swift() ? 3 : 8); return false; }
                if (b.tick < wait) return false;
                if (m.loading && loads++ < 100) return false;
                if (m.terminal && b.tick < slowly) return false;
                R r = inside(m, out);
                if (m.terminal && !brisk) slowly = b.tick + (swift() ? 1 : 7 + b.rnd.nextInt(4));
                if (r == R.RUN) return false;
                // what it lists now is from before my last click: another look before I write it down
                if (m.terminal && !calm) { calm = true; slowly = b.tick + 12; return false; }
                calm = false; loads = 0;
                // one thing after the other at the same terminal: nobody closes and opens it each time
                if (m.terminal && !m.pack && box != Chests.PACK && !swift() && (b.hasTask("get") || b.hasTask("cannon"))) { b.keptOpen = box; b.keptAt = b.tick; b.keptIdle = 0; opened = false; return true; }
                b.me.closeMenu();
                wait = b.tick + 5;
                return true;
            }
            if (opened) { // closed under us
                opened = false;
                if (++tries > 3) { unreachable("it keeps closing"); return true; }
            }
            if (box == Chests.PACK) {
                if (!b.me.hasPack()) { b.chests.forget(b.me.dimension(), box); unreachable("I have no backpack on me"); return true; }
                if (b.tick < wait || !b.me.onGround() && !b.me.inWater()) return false;
                if (++clicks > 4) { unreachable("the backpack does not open"); return true; }
                b.me.openPack(); wait = b.tick + 25 + b.rnd.nextInt(10);
                return false;
            }
            if (b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.AIR)) { b.chests.forget(b.me.dimension(), box); b.stations.lost(b.me.dimension(), x, y, z); unreachable("it is gone"); return true; }
            if (b.foreign(x, z)) { unreachable("claimed by " + b.whose(x, z)); return true; }
            // straight below me, deep in the rock: no path search gets there, and turning in circles above it does not either. Stairs, once
            if (dug != box && b.me.onGround() && b.tick % 20 == 0 && b.nav.state != Nav.State.ARRIVED && Descend.fits(b, x + 1, y, z) && Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < 7) {
                dug = box; near = 0; walkFails = 0; there = false; b.nav.stop(); b.grant(3000);
                b.push(new Descend(b, x + 1, y, z).within(420), "down to the chest"); return false;
            }
            // buried, or under our own feet: walking round it for ever helps nobody
            if (b.me.onGround() && Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < 7 && (slow == 0 || b.tick >= wait) && (b.nav.state != Nav.State.MOVING || there || b.tick % 3 == 0) && ++near > 200) { if (freeUp()) return false; if (near == 201 || near == 301) { Avatar.Cross q = b.me.cross(); b.log("not open yet: " + b.mem.info(x, y, z).id + " " + x + " " + y + " " + z + " from " + String.format(Locale.ROOT, "%.2f %.2f %.2f", b.me.x(), b.me.y(), b.me.z()) + ", there " + there + ", clicks " + clicks + ", way " + b.nav.state + " " + b.nav.why + ", crosshair " + (q == null ? "nothing" : q.block() ? b.mem.info(q.x(), q.y(), q.z()).id + " " + q.x() + " " + q.y() + " " + q.z() : "a creature") + ", holding " + b.bag.held().id + ", from the other side then"); there = false; back = true; b.nav.stop(); } if (near > 400) { unreachable("I cannot get at it"); return true; } }
            if (there && b.me.y() > y + 0.3 && Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < 1.0) there = false;
            if (there && !Goal.canReach(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), x, y, z, b.me.reach() - 0.3)) there = false;
            if (there && slow > 0 && b.tick < wait) { b.nav.stop(); b.rest(out); aliveNow(); return false; }
            if (there) {
                // something in the line of sight, or on the lid: what am I looking at? Out of the way with it
                long bar = Long.MIN_VALUE;
                Avatar.Cross c = b.me.cross();
                if (c != null && c.block() && !(c.x() == x && c.y() == y && c.z() == z) && Math.hypot(c.x() + 0.5 - b.me.x(), c.z() + 0.5 - b.me.z()) < 4.5 && P.dist(P.pack(c.x(), c.y(), c.z()), x + 0.5, y + 0.5, z + 0.5) < 4.5) { if (++barred > 25 || barred > 10 && shy.size() < 7 && hidden(b.mem.info(c.x(), c.y(), c.z()), P.pack(c.x(), c.y(), c.z()))) bar = P.pack(c.x(), c.y(), c.z()); }
                // a part of a machine that stays where it is hides it from here: another side then
                if (bar != Long.MIN_VALUE && hidden(b.mem.info(P.x(bar), P.y(bar), P.z(bar)), bar) && shy.size() < 7) { b.log(b.mem.info(P.x(bar), P.y(bar), P.z(bar)).id + " at " + P.str(bar) + " hides " + P.str(box) + " from here, another side"); shy.add(new double[] {b.me.x(), b.me.y(), b.me.z()}); b.goodSide.remove(box); b.hands.hidden = 0; barred = near = blind = 0; there = false; b.nav.stop(); return false; }
                else if (clicks > 0 && b.mem.info(x, y, z).id.contains("chest") && b.mem.info(x, y + 1, z).is(Cells.OPAQUE)) bar = P.pack(x, y + 1, z);
                if (bar != Long.MIN_VALUE && cleared < 5) {
                    Cells.Info q = b.mem.info(P.x(bar), P.y(bar), P.z(bar));
                    barred = 0; cleared++;
                    // a furnace or a table on the lid has to go as well, wherever it came from
                    boolean lid = bar == P.pack(x, y + 1, z) && (q.is(Cells.FURNACE) && Names.path(q.id).matches("furnace|smoker|blast_furnace") || q.is(Cells.WORKBENCH));
                    if (q.height > 0 && q.breakable() && (lid || !q.is(Cells.CONTAINER | Cells.MACHINE | Cells.FURNACE | Cells.WORKBENCH | Cells.BED | Cells.DOOR | Cells.SPAWNER)) && (lid || Names.natural(q.id) || q.id.contains("carpet") || q.id.contains("roots") || q.id.equals("minecraft:cobblestone")) && !b.stations.inside(b.me.dimension(), P.x(bar), P.y(bar), P.z(bar))) {
                        b.log(q.id + " at " + P.str(bar) + " is in front of the chest, taking it away");
                        near = 0; clicks = 0;
                        b.push(new Mine(b, P.x(bar), P.y(bar), P.z(bar)).within(20), "it is in front of the chest");
                        return false;
                    }
                }
                if (b.hands.click(out, x, y, z)) { if (!shy.isEmpty()) b.goodSide.put(box, P.pack(P.floor(b.me.x()), P.floor(b.me.y() + 0.01), P.floor(b.me.z()))); wait = b.tick + 30;
                    // the server hangs, or is only slow: that is no reason to run to another one. Wait, and click again
                    if (clicks >= 2 && (b.lagging() ? slow < 12 : slow < 1)) { slow++; wait = b.tick + 100; if (slow == 1) b.log("it does not open yet" + (b.lagging() ? ", the server lags" : "") + ", I wait for it"); return false; }
                    if (++clicks > 3) { if (b.chests.get(b.me.dimension(), box) == null && b.mem.info(x, y, z).is(Cells.CONTAINER) && b.mem.info(x, y + 1, z).height <= 0 && !b.stations.inside(b.me.dimension(), x, y, z)) b.refused(x, z); unreachable("it will not open"); return true; } }
                else if (b.tick - lastTry > 200 || b.hands.hidden > 15) { b.hands.hidden = 0; lastTry = b.tick; there = false; back = true; if (++tries > 3) { unreachable("cannot get the crosshair on it"); return true; } }
                return false;
            }
            lastTry = b.tick;
            // standing on top of it, or a try from here did not work: a step back gives a clear view of its side
            boolean onTop = b.me.y() > y + 0.3 && Math.hypot(x + 0.5 - b.me.x(), z + 0.5 - b.me.z()) < 1.0;
            if (onTop || back) {
                Nav.State s = walk(b, out, new Goal.Away(new double[][] {{x + 0.5, z + 0.5}}, 2.0), new Nav.Style());
                if (s == Nav.State.MOVING) return false;
                b.nav.stop(); back = false;
                if (onTop && s == Nav.State.FAILED && ++walkFails > 1) { unreachable("I cannot get off it"); return true; }
                if (onTop) return false;
            }
            Goal to = new Goal.Reach(x, y, z, 3.6, b.mem);
            // in the barrel room: to the one spot from which all of them can be opened
            if (tries == 0 && walkFails == 0 && b.room != null && b.room.has(b.me.dimension(), box)) to = new Goal.Near(b.room.x, b.room.y, b.room.z, 0);
            Long good = shy.isEmpty() && walkFails == 0 ? b.goodSide.get(box) : null;
            if (good != null) to = new Goal.At(P.x(good), P.y(good), P.z(good));
            if (!shy.isEmpty()) to = new Goal.Except(new Goal.Reach(x, y, z, 4.2, b.mem), x + 0.5, z + 0.5, shy);
            Nav.State s = walk(b, out, tries > 0 && walkFails == 0 && shy.isEmpty() ? new Goal.Under(to, y) : to, travel(b));
            if (s == Nav.State.FAILED) { b.nav.stop(); if (++walkFails > 1) { if (freeUp()) return false; unreachable(b.nav.why.isEmpty() ? "no way to it" : b.nav.why); return true; } }
            if (s == Nav.State.ARRIVED) {
                b.nav.stop(); there = true;
                // here I am, and from here it cannot be reached after all: a step back and another side of it
                if (!Goal.canReach(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), x, y, z, b.me.reach() - 0.3) && ++blind > 3) { if (freeUp()) return false; blind = 0; back = true; if (++tries > 3) { unreachable("I cannot see it from anywhere"); return true; } }
            }
            return false;
        }
        /** From where I stood when something hid it that is to stay. */
        private final List<double[]> shy = new ArrayList<>();
        private boolean hidden(Cells.Info q, long p) { return q.is(Cells.MACHINE | Cells.CONTAINER) || q.id.startsWith("create:") || b.stations.inside(b.me.dimension(), P.x(p), P.y(p), P.z(p)); }
        private void aliveNow() { b.stillThere(); }
        private boolean there, back; private long dug = Long.MIN_VALUE;
        private int blind, barred, cleared, slow;
        private int near;
        private long lastTry = b.tick;
    }

    /** Nothing to do but to say why. */
    static final class Say extends Task { Say(Brain b, String why) { super(b, "note"); note = why; } public R tick(Out out) { return fail(note); } }

    public static final class ScanChests extends AtBox {
        private final double r;
        private final Set<Long> did = new HashSet<>();
        private int ok, bad;
        private double cx, cy, cz;
        private long dwell;
        private int legs;
        private java.util.function.Predicate<Long> only;
        /** Round that spot instead of round where I stand. */
        ScanChests about(long p) { cx = P.x(p); cy = P.y(p); cz = P.z(p); return this; }
        ScanChests only(java.util.function.Predicate<Long> f) { only = f; return this; }
        public ScanChests(Brain b, double r) { super(b, "scan_chests"); this.r = r; cx = b.me.x(); cy = b.me.y(); cz = b.me.z(); }
        R inside(MenuView m, Out out) {
            if (m.own <= 0) { bad++; return R.DONE; }
            if (dwell == 0) dwell = b.tick + 8 + Math.min(20, m.own / 3) + b.rnd.nextInt(10); // reading it
            if (b.tick < dwell) return R.RUN;
            dwell = 0;
            b.chests.record(b.me.dimension(), box, b.mem.info(P.x(box), P.y(box), P.z(box)).id, m);
            ok++;
            return R.DONE;
        }
        void unreachable(String why) { bad++; b.log("skipped container at " + P.str(box) + ": " + why); }
        public R tick(Out out) {
            note = ok + " read, " + bad + " skipped";
            if (box != Long.MIN_VALUE) { if (run(out)) { did.add(box); box = Long.MIN_VALUE; } return R.RUN; }
            if (only == null && b.me.hasPack() && !did.contains(Chests.PACK)) { begin(Chests.PACK); return R.RUN; }
            long best = Long.MIN_VALUE;
            double bd = 1e9;
            for (var e : b.mem.notable.long2IntEntrySet()) {
                if (!b.mem.cells.info(e.getIntValue()).is(Cells.CONTAINER)) continue;
                long p = Chests.canonical(b.mem, e.getLongKey());
                if (did.contains(p) || P.dist(p, cx, cy, cz) > r || b.foreign(p) || only != null && !only.test(p)) continue;
                double d = P.dist(p, b.me.x(), b.me.y(), b.me.z());
                if (d < bd) { bd = d; best = p; }
            }
            if (best == Long.MIN_VALUE) {
                // turn round once to spot any we have not noticed yet
                if (legs++ < 90) { b.sweep(out, 270, 72, 12); return R.RUN; }
                b.event("chests_scanned", ok + " containers read, " + bad + " skipped");
                return ok + bad == 0 ? fail("I see no containers within " + (int) r + " blocks") : done(ok + " containers read, " + bad + " skipped");
            }
            begin(best);
            return R.RUN;
        }
    }

    /** A look into my backpack: what I read there counts like what lies in a chest beside me. */
    public static final class LookInPack extends AtBox {
        private long dwell; private String why = "";
        public LookInPack(Brain b) { super(b, "backpack"); }
        R inside(MenuView m, Out out) {
            if (dwell == 0) dwell = b.tick + 8 + Math.min(20, m.own / 3) + b.rnd.nextInt(10);
            if (b.tick < dwell) return R.RUN;
            b.chests.record(b.me.dimension(), box, Chests.WORN, m);
            return R.DONE;
        }
        void unreachable(String w) { why = w; b.missed(box); }
        public R tick(Out out) {
            if (box == Long.MIN_VALUE) { begin(Chests.PACK); return R.RUN; }
            if (!run(out)) return R.RUN;
            if (!why.isEmpty()) return fail(why);
            Chests.Rec r = b.chests.pack();
            return done(r == null ? "" : r.slots - r.free + " of " + r.slots + " slots in use");
        }
    }

    public static final class Deposit extends AtBox {
        private final String what;
        private int left;
        private final boolean all;
        private final Long fixed;
        private final Set<Long> skip = new HashSet<>();
        private boolean grown;
        private long next;
        private int moved, stall, part = -1;
        private Split split;
        public Deposit(Brain b, String what, int n, Long pos) { super(b, "deposit"); this.what = what; left = n; all = n <= 0; fixed = pos; note = what; }
        private Set<String> these;
        /** Just these kinds, all of them. */
        Deposit these(Collection<String> ids) { these = new HashSet<>(ids); return this; }
        private Map<String, Integer> leave = Map.of();
        /** At least this many of a kind stay in the bag, by whole stacks. */
        Deposit leave(Map<String, Integer> m) { leave = new HashMap<>(m); return this; }
        /** The stacks that may go when so many of each are to stay: the smallest that are enough stay. */
        static List<ItemView> over(List<ItemView> l, Map<String, Integer> leave) {
            Map<String, Integer> all = new HashMap<>(); for (ItemView i : l) all.merge(i.id, i.count, Integer::sum);
            List<ItemView> go = new ArrayList<>(l); go.sort(Comparator.comparingInt((ItemView i) -> -i.count).thenComparingInt(i -> i.slot));
            go.removeIf(i -> { int n = leave.getOrDefault(i.id, 0); if (n <= 0) return false; if (all.get(i.id) - i.count < n) return true; all.merge(i.id, -i.count, Integer::sum); return false; });
            return go;
        }
        private boolean match(ItemView i) {
            if (i.empty() || b.cfg.stays(i) && !i.id.equals(what)) return false;
            if (these != null) return these.contains(i.id);
            if (what.equals("all")) return true;
            if (what.equals("spare")) return hold.contains(i.slot);
            if (!what.equals("junk")) return i.id.equals(what);
            return !hold.contains(i.slot) && !later.contains(i.id);
        }
        private Set<Integer> hold = Set.of();
        private final Set<String> later = new HashSet<>();
        /** The second iron tool of a kind and metal in lumps: what I do not need on the way and would hate to lose. */
        static Set<Integer> spare(Brain b) {
            Set<Integer> l = new HashSet<>();
            Map<String, Integer> best = new HashMap<>();
            List<ItemView> bag = b.me.bag();
            for (int s = 0; s < 36; s++) {
                ItemView i = bag.get(s);
                if (i.empty()) continue;
                if (i.maxDamage > 0 && !i.kind.isEmpty() && i.id.matches(".*:(iron|diamond|netherite)_.*")) {
                    Integer o = best.get(i.kind);
                    if (o == null) { best.put(i.kind, s); continue; }
                    boolean better = bag.get(o).left() < i.left();
                    l.add(better ? o : s);
                    if (better) best.put(i.kind, s);
                } else if (i.id.matches(".*(_ingot|:raw_(iron|gold|copper|zinc)|:diamond|:emerald|:andesite_alloy|_sheet)") && i.count >= 3) l.add(s);
            }
            return l;
        }
        /** What stays in the bag when it is emptied: the good tools, some food, one stack to build with, light and a table. */
        private static int plate(String id) { String p = Names.path(id); return p.startsWith("netherite") ? 6 : p.startsWith("diamond") ? 5 : p.startsWith("iron") ? 4 : p.startsWith("chainmail") ? 3 : p.startsWith("golden") ? 2 : 1; }
        /** A piece no better than what I have on: it takes a place in the bag and is lost with me. A golden helmet keeps the piglins quiet. */
        static boolean spareArmour(Brain b, ItemView i) {
            String[] part = {"_boots", "_leggings", "_chestplate", "_helmet"};
            if (i.empty() || i.maxDamage <= 0 || i.id.endsWith("golden_helmet")) return false;
            for (int k = 0; k < 4 && b.me.bag().size() > 39; k++) if (i.id.endsWith(part[k])) { ItemView on = b.me.bag().get(36 + k); return !on.empty() && plate(on.id) >= plate(i.id); }
            return false;
        }
        /** Stacks that are of no use down in a mine and would be missed: worth the few steps to a chest at home before going. */
        static int ballast(Brain b) {
            Set<Integer> stay = holdOn(b); int n = 0;
            for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && !stay.contains(s) && !b.wanted(i.id) && b.worths.price(i) >= 20) n += spareArmour(b, i) ? 2 : 1; }
            return n;
        }
        static Set<Integer> holdOn(Brain b) {
            Set<Integer> hold = new HashSet<>();
            Map<String, Integer> n = new HashMap<>();
            List<ItemView> l = new ArrayList<>();
            int jobs = 0;
            boolean deep = Surface.deep(b), out = b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) > 60;
            for (int s = 0; s < 36; s++) if (!b.me.bag().get(s).empty()) l.add(b.me.bag().get(s));
            // best first: strong tools, then those with the most left in them, then big stacks
            l.sort(Comparator.comparingDouble(i -> i.maxDamage > 0 ? -Math.min(i.left(), 400) - i.attack * 60 - (i.id.contains("diamond") || i.id.contains("netherite") ? 1000 : 0) : i.nutrition > 0 ? -i.nutrition * (double) i.count : -i.count - (i.id.equals("minecraft:cobblestone") ? 100 : 0)));
            for (ItemView i : l) {
                if (b.cfg.stays(i)) { hold.add(i.slot); continue; }
                if (spareArmour(b, i)) continue;
                String k = i.kind.equals("torch") ? "torch" : !i.kind.isEmpty() ? i.kind : i.maxDamage > 0 ? i.id : i.nutrition > 0 && !i.riskyFood ? "food" : i.id.equals("minecraft:stick") ? "stick" : i.id.equals("minecraft:crafting_table") ? "table" : i.id.equals("minecraft:water_bucket") ? "bucket" : i.id.endsWith("blaze_burner") ? "burner" : i.building ? "build" : "";
                int most = switch (k) { case "" -> 0; case "pickaxe" -> 3; case "food", "torch" -> 2; default -> 1; };
                // down in the mine: what the job at hand is made of stays with me, or I come back for it from the top of the stairs
                if (k.isEmpty() && deep && (i.id.matches("minecraft:(coal|charcoal|stick|raw_iron|iron_ingot)") || Names.isLog(i.id) || i.id.endsWith("_planks") || b.wanted(i.id))) { k = i.id; most = 2; }
                // out in the country the same, for all of it
                if (k.isEmpty() && jobs < (out ? 18 : 11) && !Toss.RUBBLE.contains(Names.path(i.id)) && b.hasTask("get") && b.wanted(i.id)) { k = i.id; most = out ? 3 : 2; jobs++; }
                if (n.merge(k, 1, Integer::sum) <= most) hold.add(i.slot);
            }
            return hold;
        }
        private List<ItemView> mine() {
            if (what.equals("junk")) hold = holdOn(b);
            if (what.equals("spare")) hold = spare(b);
            List<ItemView> l = new ArrayList<>();
            for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (match(i) && !again(s)) l.add(i); }
            return leave.isEmpty() ? l : over(l, leave);
        }
        R inside(MenuView m, Out out) {
            brisk = split != null;
            if (split != null) { if (split.step(b)) { split = null; next = b.tick + 3; } return R.RUN; }
            if (b.tick < next) return R.RUN;
            next = b.tick + (swift() ? 1 : 3 + b.rnd.nextInt(4));
            if (part >= 0) { int s = part; part = -1; if (!b.me.bag().get(s).empty()) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; } }
            List<ItemView> l = mine();
            if (l.isEmpty() && !fresh.isEmpty() && swift() && stall < 45 && b.tick - Collections.max(fresh.values()) < 14) return R.RUN; // has it all gone in?
            if (l.isEmpty() || !all && left <= 0 || ++stall > (swift() ? 110 : 45)) { finish(m); return R.DONE; }
            int free = 0;
            for (int i = 0; i < m.own; i++) if (m.slots.get(i).empty()) free++;
            ItemView i = l.get(0);
            if (free == 0) {
                // every slot is taken, and yet a backpack with a stack upgrade in it has room where the same thing lies already
                int deep = m.pack ? Chests.deep(m) : 1; i = null;
                if (deep > 1) for (ItemView q : l) { for (int k = 0; k < m.own && i == null; k++) { ItemView at = m.slots.get(k); if (q.max > 1 && at.id.equals(q.id) && at.name.equals(q.name) && at.enchanted == q.enchanted && at.count + q.count <= at.max * deep) i = q; } if (i != null) break; }
                if (i == null || !all && i.count > left) { finish(m); skip.add(box); return R.DONE; }
            }
            if (!all && i.count > left) {
                // part of a stack: pick it up, drop the wanted amount one by one, put the rest back
                int spot = -1;
                if (m.terminal) {
                    // there only whole stacks go in: part it in the bag first
                    for (int s = 35; s >= 0 && spot < 0; s--) if (b.me.bag().get(s).empty()) spot = s;
                    if (spot < 0) { finish(m); return R.DONE; }
                    split = new Split(m.mine[i.slot], m.mine[spot], left); part = spot; moved += left; left = 0;
                    return R.RUN;
                }
                for (int k = 0; k < m.own; k++) if (m.slots.get(k).empty() || m.slots.get(k).id.equals(i.id) && m.slots.get(k).count + left <= m.slots.get(k).max) { spot = k; break; }
                if (spot < 0) { finish(m); return R.DONE; }
                split = new Split(m.mine[i.slot], spot, left);
                moved += left; left = 0;
            } else {
                b.me.click(m.mine[i.slot], 0, Avatar.Click.QUICK); if (swift()) fresh.put(i.slot, b.tick);
                moved += i.count;
                if (!all) left -= i.count;
            }
            return R.RUN;
        }
        private void finish(MenuView m) { MenuView now = b.me.menu(); b.chests.record(b.me.dimension(), box, b.mem.info(P.x(box), P.y(box), P.z(box)).id, now != null ? now : m); stall = 0; }
        void unreachable(String why) { b.log("could not open " + P.str(box) + ": " + why); skip.add(box); b.missed(box); }
        public void pause() { super.pause(); split = null; }
        public R tick(Out out) {
            if (box != Long.MIN_VALUE) { if (run(out)) box = Long.MIN_VALUE; return R.RUN; }
            List<ItemView> l = mine();
            if (l.isEmpty() || !all && left <= 0) return moved > 0 ? done("put away " + moved) : fail("nothing to put away");
            if (fixed != null) { if (skip.contains(fixed)) return fail("cannot use that container"); begin(fixed); return R.RUN; }
            Set<String> ids = new HashSet<>();
            for (ItemView i : l) ids.add(i.id);
            Chests.Rec c = b.chests.room(ids, b.me.dimension(), b.me.x(), b.me.y(), b.me.z(), 256, skip);
            // everything at home is full: another chest here, not a walk to the one with room at the other end of the country
            if (!grown && !b.hasTask("storage") && (b.me.openSky() || b.home != null && Math.abs(b.me.y() - P.y(b.home.pos())) < 6) && b.recipes != null && b.home != null && b.home.dim().equals(b.me.dimension()) && Math.hypot(P.x(b.home.pos()) - b.me.x(), P.z(b.home.pos()) - b.me.z()) < 60 && (c == null || P.dist(c.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) > 48)) {
                grown = true;
                int have = 0;
                for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 24 && !b.chests.machine.test(r)) have++;
                if (have >= 3 && have < 24 && b.room == null) { b.push(new Work.Storage(b, have + 2).within(300), "the chests at home are full"); return R.RUN; }
            }
            if (c == null && b.me.hasPack() && !skip.contains(Chests.PACK) && b.chests.pack() != null && b.chests.pack().free > 0) { begin(Chests.PACK); return R.RUN; }
            if (c == null) return moved > 0 ? done("put away " + moved + ", no room for the rest") : fail("no container with room that I know of. Run scan_chests first");
            begin(c.pos);
            return R.RUN;
        }
    }

    public static final class Withdraw extends AtBox {
        private final String id;
        private int left, stall, more;
        private final int n;
        private final Set<Long> skip = new HashSet<>();
        private final Long fixed;
        private long next;
        private Split split;
        private int room;
        /** The stack in the bag that is worth least, and less than what I came for; or -1. */
        private int low() {
            int low = -1; double lp = b.worths.value(id, Math.min(left, 64));
            for (int s = 0; s < 36; s++) { ItemView v = b.me.bag().get(s); if (v.empty() || b.cfg.stays(v) || v.id.equals(id) || v.maxDamage > 0 || v.nutrition > 0 || b.wanted(v.id)) continue; double p = b.worths.price(v); if (p < lp) { lp = p; low = s; } }
            return low;
        }
        /** Leave this container alone. */
        Withdraw not(long pos) { if (pos != Long.MIN_VALUE) skip.add(pos); return this; }
        public Withdraw(Brain b, String id, int n, Long pos) { super(b, "withdraw"); this.id = id; this.n = left = Math.max(1, n); fixed = pos; note = n + " " + id; }
        /** What I held of it before; when nothing of it came into my bag, whole stacks instead of parted ones. */
        private int held = -1, none; private long looked;
        R inside(MenuView m, Out out) {
            brisk = split != null;
            if (split != null) { if (split.step(b)) { split = null; next = b.tick + 3; } return R.RUN; }
            if (b.tick < next) return R.RUN;
            next = b.tick + 3 + b.rnd.nextInt(4);
            int slot = -1;
            for (int i = 0; i < m.own; i++) if (m.slots.get(i).id.equals(id) && !m.slots.get(i).empty() && (slot < 0 || m.slots.get(i).count > m.slots.get(slot).count)) slot = i;
            if (slot >= 0 && left > 0 && b.bag.free() == 0 && room < 4) {
                // no room for it: the cheapest thing I carry goes in there instead, that is what a chest is for
                int low = low(), empty = 0;
                for (int i = 0; i < m.own; i++) if (m.slots.get(i).empty()) empty++;
                if (low >= 0) { room++; if (empty > 0) b.me.click(m.mine[low], 0, Avatar.Click.QUICK); else b.me.click(m.mine[low], 1, Avatar.Click.THROW); return R.RUN; }
            }
            if (slot < 0 || left <= 0 || b.bag.free() == 0 || ++stall > 40) {
                if (fixed == null && along(m)) return R.RUN;
                b.chests.record(b.me.dimension(), box, b.mem.info(P.x(box), P.y(box), P.z(box)).id, m);
                if (left > 0) skip.add(box);
                stall = 0;
                return R.DONE;
            }
            ItemView i = m.slots.get(slot);
            if (i.count <= left || left >= i.max && i.count > i.max || none > 0) { b.me.click(slot, 0, Avatar.Click.QUICK); left -= Math.min(i.count, i.max); }
            else {
                int to = -1;
                for (int s = 35; s >= 0; s--) if (b.me.bag().get(s).empty()) { to = m.mine[s]; break; }
                if (to < 0) return R.DONE;
                split = new Split(slot, to, left);
                left = 0;
            }
            return R.RUN;
        }
        void unreachable(String why) { b.log("could not open " + P.str(box) + ": " + why); skip.add(box); b.missed(box); }
        public void pause() { super.pause(); split = null; }
        private int shortcuts, count = -1;
        /** A tree or a rock on the way may be a good deal closer than the chest. */
        private boolean near(long chest) {
            if (fixed != null || chest == Chests.PACK || shortcuts > 0 || b.me.menu() != null) return false;
            Task t = Work.closer(b, id, left, P.dist(chest, b.me.x(), b.me.y(), b.me.z()));
            if (t == null) return false;
            shortcuts++; count = b.bag.count(id);
            b.push(t, "closer than the chest");
            return true;
        }
        public void childDone(Task c, boolean good) { if (count >= 0) { left -= Math.max(0, b.bag.count(id) - count); count = -1; box = Long.MIN_VALUE; } }
        public R tick(Out out) {
            if (box != Long.MIN_VALUE && b.tick % 40 == 0 && near(box)) return R.RUN;
            if (box != Long.MIN_VALUE) { if (run(out)) box = Long.MIN_VALUE; return R.RUN; }
            if (left <= 0 && b.bag.count(id) <= held) {
                // it looked as if I had taken it, and there is none of it in my bag
                if (looked == 0) looked = b.tick + 30;
                if (b.tick < looked) return R.RUN;
                looked = 0; b.log("the " + id + " did not come into my bag");
                if (++none > 2) return fail("it does not come out of there: " + n + " " + id);
                left = n; return R.RUN;
            }
            if (left <= 0) return done("took " + n + " " + id);
            if (held < 0) held = b.bag.count(id);
            if (b.bag.free() == 0 && (room >= 4 || low() < 0)) return fail("bag is full");
            if (fixed != null) { if (skip.contains(fixed)) return fail("could not get " + left + " more " + id + " from there"); begin(fixed); return R.RUN; }
            Chests.Rec c = b.chests.with(id, b.me.dimension(), b.me.x(), b.me.y(), b.me.z(), skip);
            if (c == null && left <= more) return done("took " + (n + more - left) + " " + id);
            if (c == null) return fail(left == n + more ? "no chest I have looked in has " + id : "only found " + (n + more - left) + "/" + n + " " + id);
            if (near(c.pos)) return R.RUN;
            // a long way for one piece: then a good few of them, or I walk it again tomorrow
            double far = c.pos == Chests.PACK ? 0 : P.dist(c.pos, b.me.x(), b.me.y(), b.me.z());
            if (far > 90 && more == 0 && b.bag.free() > 5 && n < 48) { more = Math.max(0, Math.min(48, c.items.getOrDefault(id, 0)) - n); left += more; }
            begin(c.pos);
            return R.RUN;
        }
    }

    /**
     * A shopping list: every chest is opened once and everything wanted from it comes along. With a full bag the rubble
     * and spare things stay there in the same visit.
     */
    public static final class Fetch extends AtBox {
        private final Map<String, Integer> left = new LinkedHashMap<>(), all;
        private final Set<Long> skip = new HashSet<>();
        private int took, stall;
        private long next;
        private Split split;
        private boolean dropped, full;
        private int shortcuts, count;
        private String now = "";
        private final Set<String> tried = new HashSet<>();
        public void childDone(Task c, boolean good) { if (!now.isEmpty()) { left.merge(now, -Math.max(0, b.bag.count(now) - count), Integer::sum); now = ""; } }
        private final Set<String> hold = new HashSet<>();
        /** Leave this container alone. */
        Fetch not(long pos) { if (pos != Long.MIN_VALUE) skip.add(pos); return this; }
        Fetch not(Collection<Long> all) { skip.addAll(all); return this; }
        private long just = Long.MIN_VALUE;
        /** Out of this one and no other. */
        Fetch just(long pos) { just = pos; return this; }
        /** Things in the bag that somebody is waiting for. */
        Fetch keep(Collection<String> ids) { hold.addAll(ids); return this; }
        /** @param want how many more of each to bring */
        public Fetch(Brain b, Map<String, Integer> want) { super(b, "withdraw"); all = new LinkedHashMap<>(want); left.putAll(want); left.values().removeIf(v -> v <= 0); note = Work.text(all); }
        private void finish(MenuView m) { MenuView now = b.me.menu(); b.chests.record(b.me.dimension(), box, b.mem.info(P.x(box), P.y(box), P.z(box)).id, now != null ? now : m); stall = 0; left.values().removeIf(v -> v <= 0); skip.add(box); }
        R inside(MenuView m, Out out) {
            brisk = split != null;
            if (split != null) { if (split.step(b)) { split = null; next = b.tick + 3; } return R.RUN; }
            if (b.tick < next) return R.RUN;
            next = b.tick + (swift() ? 2 + b.rnd.nextInt(2) : 3 + b.rnd.nextInt(4));
            if (++stall > 90) { finish(m); return R.DONE; }
            // room first
            if (!dropped && (full |= b.bag.free() < 6) && !b.chests.machine.test(b.chests.record(b.me.dimension(), box, b.mem.info(P.x(box), P.y(box), P.z(box)).id, m))) {
                int empty = 0;
                for (int i = 0; i < m.own; i++) if (m.slots.get(i).empty()) empty++;
                Set<Integer> stay = Deposit.holdOn(b);
                if (empty > 2) for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && !stay.contains(s) && !hold.contains(i.id) && !all.containsKey(i.id)) { b.me.click(m.mine[s], 0, Avatar.Click.QUICK); return R.RUN; } }
            }
            dropped = true;
            for (var e : left.entrySet()) {
                int want = e.getValue(), slot = -1;
                if (want <= 0) continue;
                for (int i = 0; i < m.own; i++) if (m.slots.get(i).id.equals(e.getKey()) && !m.slots.get(i).empty() && (slot < 0 || m.slots.get(i).count > m.slots.get(slot).count)) slot = i;
                if (slot < 0) continue;
                if (b.bag.free() == 0) break;
                ItemView i = m.slots.get(slot);
                if (i.count <= want || want >= i.max && i.count > i.max || swift()) { int k = Math.min(i.count, i.max); b.me.click(slot, 0, Avatar.Click.QUICK); e.setValue(want - k); took += k; return R.RUN; }
                int to = -1;
                for (int s = 35; s >= 0; s--) if (b.me.bag().get(s).empty()) { to = m.mine[s]; break; }
                if (to < 0) break;
                split = new Split(slot, to, want); took += want; e.setValue(0);
                return R.RUN;
            }
            if (along(m)) return R.RUN;
            finish(m);
            return R.DONE;
        }
        void unreachable(String why) { b.log("could not open " + P.str(box) + ": " + why); skip.add(box); b.missed(box); note = why; }
        public void pause() { super.pause(); split = null; dropped = false; }
        public R tick(Out out) {
            if (box != Long.MIN_VALUE) { if (run(out)) box = Long.MIN_VALUE; return R.RUN; }
            left.values().removeIf(v -> v <= 0);
            if (left.isEmpty()) return done("took " + Work.text(all));
            if (b.bag.free() == 0) return fail("bag is full");
            Chests.Rec best = null;
            double bs = 1e9;
            for (Chests.Rec r : b.chests.all.values()) {
                if (!r.dim.equals(b.me.dimension()) || skip.contains(r.pos) || b.chests.closed.test(r) || b.chests.buried.test(r)) continue;
                if (just != Long.MIN_VALUE && r.pos != just) continue;
                int kinds = 0;
                for (String id : left.keySet()) if (r.items.getOrDefault(id, 0) > 0 && (just != Long.MIN_VALUE || !b.chests.notWorth(id, r))) kinds++;
                if (kinds == 0) continue;
                // one with several of the things is worth a few steps more
                double d = (r.pos == Chests.PACK ? -500 : P.dist(r.pos, b.me.x(), b.me.y(), b.me.z())) - (kinds - 1) * 10;
                if (d < bs) { bs = d; best = r; }
            }
            if (best == null) return fail(took == 0 ? "no chest I have looked in has " + Work.text(left) : "could not find " + Work.text(left));
            if (shortcuts < 3 && just == Long.MIN_VALUE && best.pos != Chests.PACK) for (var e : left.entrySet()) {
                Task t = tried.contains(e.getKey()) ? null : Work.closer(b, e.getKey(), e.getValue(), P.dist(best.pos, b.me.x(), b.me.y(), b.me.z()));
                if (t == null) continue;
                tried.add(e.getKey()); shortcuts++; now = e.getKey(); count = b.bag.count(now);
                b.push(t, "closer than the chest");
                return R.RUN;
            }
            begin(best.pos);
            return R.RUN;
        }
    }

    // ---------------------------------------------------------------- crafting and smelting

    /** Moves part of a stack one click at a time: pick up, drop singles, put the rest back. */
    static final class Split {
        private int from, to, own = -1, fromBag = -1, toBag = -1;
        private int left, stage, idle; private String id = "";
        Split(int from, int to, int n) { this.from = from; this.to = to; left = n; }
        /**
         * A terminal lists one row less as soon as something is out of it, and every slot of my own moves up with it: the next click would
         * land one further on, and that changed his sword for a stack of iron. So the places in my bag are remembered as such, not by number.
         */
        private void where(MenuView m) {
            if (own < 0) { own = m.own; for (int s = 0; s < 36; s++) { if (m.mine[s] < 0) continue; if (m.mine[s] == from) fromBag = s; if (m.mine[s] == to) toBag = s; } return; }
            if (m.own == own) return;
            if (fromBag >= 0) from = m.mine[fromBag]; else if (from < own) from = Math.max(0, Math.min(from, m.own - 1)); else from += m.own - own;
            if (toBag >= 0) to = m.mine[toBag]; else if (to >= own) to += m.own - own;
            own = m.own;
        }
        /** One click per call. True after the last one. */
        boolean step(Brain b) {
            MenuView v = b.me.menu(); if (v != null) where(v);
            if (v != null && stage == 0) id = from >= 0 && from < v.slots.size() ? v.slots.get(from).id : "";
            // never let go of a piece on top of something else: that swaps the two
            if (v != null && left > 0 && stage == 2 && to >= 0 && to < v.slots.size()) { ItemView at = v.slots.get(to); if (!at.empty() && !v.carried.empty() && !at.id.equals(v.carried.id)) { left = 0; b.log("not onto the " + at.id + ": the rest of the " + v.carried.id + " goes back"); } }
            if (v != null && left <= 0 && stage == 2 && !v.carried.empty() && !v.carried.id.equals(id)) { b.log("I hold " + v.carried.id + " by mistake: back into the bag"); return putBack(b, v); }
            if (stage == 0) { b.me.click(from, 0, Avatar.Click.PICKUP); stage = 1; return false; }
            // out of a terminal it takes a moment until it is in my hand
            if (stage == 1) { MenuView m = b.me.menu(); if (m != null && m.terminal && m.carried.empty() && idle++ < 40) return false; stage = 2; }
            if (left > 0) { b.me.click(to, 1, Avatar.Click.PICKUP); left--; return false; }
            b.me.click(from, 0, Avatar.Click.PICKUP);
            return true;
        }
    }

    /** One click towards having exactly `count` of something in a menu slot. True when it is there. */
    static boolean fill(Brain b, MenuView m, int slot, String id, int count) {
        ItemView at = m.slots.get(slot), c = m.carried;
        if (!at.empty() && !at.id.equals(id)) { b.me.click(slot, 0, Avatar.Click.QUICK); return false; }
        int have = at.empty() ? 0 : at.count;
        if (have >= count) return true;
        if (!c.empty() && c.id.equals(id)) { b.me.click(slot, c.count <= count - have ? 0 : 1, Avatar.Click.PICKUP); return false; }
        if (!c.empty()) { putBack(b, m); return false; }
        for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && i.id.equals(id) && m.mine[s] >= 0) { b.me.click(m.mine[s], 0, Avatar.Click.PICKUP); return false; } }
        return have > 0;
    }
    /** Put the held stack down. True when the cursor is empty. */
    static boolean putBack(Brain b, MenuView m) {
        if (m.carried.empty()) return true;
        for (int pass = 0; pass < 2; pass++) for (int s = 0; s < 36; s++) {
            ItemView i = b.me.bag().get(s);
            if (m.mine[s] < 0) continue;
            if (pass == 0 ? !i.empty() && i.id.equals(m.carried.id) && i.count + m.carried.count <= i.max : i.empty()) { b.me.click(m.mine[s], 0, Avatar.Click.PICKUP); return false; }
        }
        b.me.click(-999, 0, Avatar.Click.PICKUP); // nowhere to put it: drop it like a player would
        return false;
    }
    /** A known station of this kind close by, or MIN_VALUE. */
    static long station(Brain b, int flag, double r) {
        long best = Long.MIN_VALUE;
        double bd = r;
        for (var e : b.mem.notable.long2IntEntrySet()) {
            if (!b.mem.cells.info(e.getIntValue()).is(flag) || b.shut(e.getLongKey())) continue;
            double d = P.dist(e.getLongKey(), b.me.x(), b.me.y(), b.me.z());
            if (d < bd && open(b, e.getLongKey())) { bd = d; best = e.getLongKey(); }
        }
        return best;
    }
    /** At least one side of it is free: what lies buried in an old hole is not worth digging for. */
    static boolean open(Brain b, long p) {
        for (int f = 1; f < 6; f++) { int[] d = Avatar.FACE[f]; int x = P.x(p) + d[0], y = P.y(p) + d[1], z = P.z(p) + d[2]; if (!b.mem.known(x, y, z) || b.mem.info(x, y, z).height <= 0) return true; }
        return false;
    }
    /** Out of a hole or a tight corner: the nearest remembered open ground, else a few steps any way. */
    static Task stepAside(Brain b) {
        int[] f = Nav.feet(b.me, b.mem);
        for (int k = 0; k < 60; k++) {
            int r = 2 + k / 10, x = f[0] + b.rnd.nextInt(2 * r + 1) - r, z = f[2] + b.rnd.nextInt(2 * r + 1) - r;
            for (int y = f[1] + 4; y >= f[1] - 2; y--) {
                int open = 0;
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (!Double.isNaN(PathSearch.floorY(b.mem, x + dx, y, z + dz)) && !PathSearch.wet(b.mem.info(x + dx, y, z + dz))) open++;
                if (open >= 7) return new Goto(b, x, y, z, 0.5);
            }
        }
        if (b.me.inWater()) {
            // no place to work in the water: ashore, the nearest dry ground I remember
            for (int r = 3; r <= 40; r++) for (int a = 0; a < 8 * r; a++) {
                int side = a / (2 * r), k = a % (2 * r) - r, x = f[0] + (side == 0 ? k : side == 1 ? r : side == 2 ? -k : -r), z = f[2] + (side == 0 ? -r : side == 1 ? k : side == 2 ? r : -k);
                for (int y = f[1] + 10; y >= f[1] - 1; y--) if (b.mem.known(x, y, z) && !Double.isNaN(PathSearch.floorY(b.mem, x, y, z)) && !PathSearch.wet(b.mem.info(x, y, z)) && !b.mem.info(x, y - 1, z).is(Cells.LEAVES)) {
                    int dry = 0;
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (!Double.isNaN(PathSearch.floorY(b.mem, x + dx, y, z + dz)) && !PathSearch.wet(b.mem.info(x + dx, y, z + dz))) dry++;
                    if (dry >= 6) return new Goto(b, x, y, z, 1);
                }
            }
            if (b.home != null && b.home.dim().equals(b.me.dimension())) return new GoHome(b);
        }
        return new Goto(b, f[0] + b.rnd.nextInt(13) - 6, null, f[2] + b.rnd.nextInt(13) - 6, 1);
    }
    /** Free floor next to us to put a table or furnace on. */
    private static boolean rock(Brain b, int x, int y, int z) { Cells.Info i = b.mem.info(x, y, z); return b.mem.known(x, y, z) && i.is(Cells.FULL) && !i.is(Cells.ORE | Cells.GRAVITY | Cells.CONTAINER | Cells.MACHINE) && Names.natural(i.id) && !b.foreign(x, z); }
    /** A place for work that is done over and over: the same one again, else right in front of me, so near that what I break falls into my bag without a step. */
    static int[] bench(Brain b, long old) {
        if (b.me.eyesInWater() || !b.me.onGround()) return spot(b);
        int[] f = Nav.feet(b.me, b.mem); int[] best = null; double bs = 1e9, yaw = Math.toRadians(b.me.yaw());
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            int x = f[0] + dx, y = f[1], z = f[2] + dz; double ex = x + 0.5 - b.me.x(), ez = z + 0.5 - b.me.z(), d = Math.hypot(ex, ez); boolean same = P.pack(x, y, z) == old;
            if (Math.max(Math.abs(ex), Math.abs(ez)) < 0.85 || d > (same ? 2.3 : 1.75)) continue;
            Cells.Info i = b.mem.info(x, y, z), under = b.mem.info(x, y - 1, z);
            if (!b.mem.known(x, y, z) || !i.is(Cells.AIR | Cells.REPLACEABLE) || i.is(Cells.WATER) || !under.is(Cells.FULL) || under.is(Cells.CONTAINER) || b.mem.info(x, y + 1, z).height > 0 || b.occupied(x, y, z) != null || b.kept(x, y, z) && !b.onSite(x, z) || b.hands.support(x, y, z, true) == null) continue;
            double s = d + (same ? -5 : b.machineBy(x, y, z, 2) ? 4 : 0) + 0.6 * (1 - (-Math.sin(yaw) * ex + Math.cos(yaw) * ez) / d);
            if (s < bs) { bs = s; best = new int[] {x, y, z}; }
        }
        return best != null ? best : spot(b);
    }
    static int[] spot(Brain b) {
        if (b.me.eyesInWater()) return null; // down here nothing can be set up
        int[] f = Nav.feet(b.me, b.mem);
        // in a tunnel: into the wall beside me, not in the middle of the only way out
        if (!b.me.openSky() && b.me.onGround() && b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent()) > 0) for (int[] d : Avatar.FACE) {
            if (d[1] != 0) continue;
            int x = f[0] + d[0], y = f[1], z = f[2] + d[2];
            if (!rock(b, x, y, z) || !rock(b, x, y + 1, z) || !rock(b, x, y - 1, z)) continue;
            boolean dry = true;
            for (int[] e : Avatar.FACE) if (b.mem.info(x + e[0], y + e[1], z + e[2]).is(Cells.WATER | Cells.LAVA)) dry = false;
            if (dry && !b.nearHome(x, z, 14)) return new int[] {x, y, z};
        }
        for (int r : new int[] {2, 1, 3}) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
            for (int dy : new int[] {0, -1, 1}) {
                Cells.Info i = b.mem.info(f[0] + dx, f[1] + dy, f[2] + dz);
                if (b.mem.info(f[0] + dx, f[1] + dy - 1, f[2] + dz).is(Cells.CONTAINER)) continue; // never on the lid of a chest
                if (b.kept(f[0] + dx, f[1] + dy, f[2] + dz) && !b.onSite(f[0] + dx, f[2] + dz) || b.occupied(f[0] + dx, f[1] + dy, f[2] + dz) != null) continue;
                if (b.mem.known(f[0] + dx, f[1] + dy, f[2] + dz) && i.is(Cells.AIR | Cells.REPLACEABLE) && !i.is(Cells.WATER) && (b.mem.info(f[0] + dx, f[1] + dy - 1, f[2] + dz).is(Cells.FULL) || b.mem.info(f[0] + dx, f[1] + dy - 1, f[2] + dz).height > 0.8 /* mud, paths, farmland, soul sand */)
                        && b.hands.support(f[0] + dx, f[1] + dy, f[2] + dz, true) != null) return new int[] {f[0] + dx, f[1] + dy, f[2] + dz};
            }
        }
        return null;
    }

    /** Work out what is needed, fetch it from known chests, then craft and smelt step by step. */
    public static final class Craft extends Task {
        private final String item;
        private final int n, depth;
        private Recipes.Plan plan;
        private int step, plans, waits;
        private final int had;
        private String childNote = "";
        public Craft(Brain b, String item, int n, int depth) { super(b, "craft"); this.item = item; this.n = n; this.depth = depth; had = b.bag.count(item); note = n + " " + item; }
        public void childDone(Task c, boolean ok) { if (!ok) { childNote = c.note; plan = null; } else if (c instanceof CraftStep q) step += q.also; }
        public R tick(Out out) {
            if (b.bag.count(item) - had >= n) return done("made " + n + " " + item);
            if (b.recipes == null) {
                if (!b.recipesLoading || ++waits > 400) return fail("recipe file is not loaded: " + b.recipeProblem);
                return R.RUN;
            }
            if (plan == null) {
                if (++plans > 5) return fail("could not make " + item + (childNote.isEmpty() ? "" : ": " + childNote));
                Map<String, Integer> bag = b.owned(false), both = b.owned(true);
                plan = b.recipes.solve(item, n - (b.bag.count(item) - had), bag);
                if (!plan.complete()) {
                    Recipes.Plan p = b.recipes.solve(item, n - (b.bag.count(item) - had), both);
                    if (p.complete()) {
                        plan = p;
                        Map<String, Integer> bring = new LinkedHashMap<>();
                        for (var e : p.used.entrySet()) {
                            int short_ = e.getValue() - bag.getOrDefault(e.getKey(), 0);
                            if (short_ > 0) bring.put(e.getKey(), short_);
                        }
                        step = 0;
                        // what lies in a terminal with a grid stays there until I stand before it; only the furnace needs it in the bag
                        Map<String, Integer> lay = new LinkedHashMap<>(p.used); boolean small = true;
                        for (Recipes.Make m : p.steps) { if (m.station.equals("SMELT")) lay.keySet().removeAll(m.inputs.keySet()); else small &= m.grid != null && m.grid.small(); }
                        Map<String, Integer> rest = Terminal.rest(b, lay, small);
                        if (rest != lay) for (String q : lay.keySet()) if (bring.containsKey(q)) { int d = rest.getOrDefault(q, 0) - bag.getOrDefault(q, 0); if (d > 0) bring.put(q, d); else bring.remove(q); }
                        if (!bring.isEmpty()) { b.push(new Fetch(b, bring).keep(p.used.keySet()), "for crafting " + item); return R.RUN; }
                    }
                }
                if (!plan.complete()) return fail("missing " + Brain.list(plan.missing));
                step = 0;
                for (Recipes.Make m : plan.steps) if (!m.station.equals("CRAFT") && !m.station.equals("SMELT")) return fail(m.item + " needs a machine: " + m.station + " (" + m.recipe + ")");
            }
            if (step >= plan.steps.size()) { plan = null; return R.RUN; }
            Recipes.Make m = plan.steps.get(step++);
            note = n + " " + item + ", step " + step + "/" + plan.steps.size() + ": " + m.item;
            if (m.station.equals("SMELT")) b.push(new Smelt(b, m.inputs.keySet().iterator().next(), m.item, m.inputs.values().iterator().next(), depth), "for " + item);
            else {
                CraftStep c = new CraftStep(b, m, depth);
                for (int i = step; i < plan.steps.size() && plan.steps.get(i).station.equals("CRAFT") && plan.steps.get(i).grid != null; i++) c.then.add(plan.steps.get(i));
                b.push(c, "for " + item);
            }
            return R.RUN;
        }
    }

    static final class CraftStep extends AtBox {
        Recipes.Make m;
        int start, want;
        private final int depth;
        /** What comes after this one: made in the same visit when I stand at a terminal. And how many of those that were. */
        final List<Recipes.Make> then = new ArrayList<>(); int also;
        private Terminal.Grid grid; private boolean looked, noTerminal, fetched;
        private long next, openedAt;
        private int stall, phase;
        private long placed = Long.MIN_VALUE;
        private String err = "";
        CraftStep(Brain b, Recipes.Make m, int depth) {
            super(b, "craft_step"); this.m = m; this.depth = depth; note = m.item;
            start = b.bag.count(m.item); want = (int) (m.runs * m.makes);
        }
        public void childDone(Task c, boolean ok) { if (!ok && !c.name.equals("mine") && !c.name.equals("goto")) err = c.note; }
        /** On to the next of the list. False when there is none. */
        boolean advance() {
            if (then.isEmpty()) return false;
            m = then.remove(0); also++; note = m.item; crafted = 0; start = b.bag.count(m.item); want = (int) (m.runs * m.makes);
            return true;
        }
        boolean uses(String id) { if (m.pick.contains(id)) return true; for (Recipes.Make q : then) if (q.pick.contains(id) || q.item.equals(id)) return true; return false; }
        private Map<String, Integer> needs() {
            Map<String, Integer> l = new LinkedHashMap<>(); int runs = (int) Math.ceil((want - made()) / (double) m.makes);
            for (String q : m.pick) if (!q.isEmpty()) l.merge(q, runs, Integer::sum);
            return l;
        }
        int crafted; private boolean dragged, nodrag; private int drags;
        /** Bread is eaten while more of it is baked: what came out counts, not what is left. */
        int made() { return Math.max(b.bag.count(m.item) - start, Work.meal(m.item) ? crafted : 0); }
        /** The terminal is of no use: it is left alone for a good while, and I work at a table as ever. */
        private void byHand(String why) { b.log("not at the terminal: " + why); if (box == Chests.PACK) b.gridFails++; else b.avoid.put(box, b.tick + 6000); noTerminal = true; grid = null; }
        R inside(MenuView v, Out out) {
            if (grid != null) {
                brisk = true;
                if (grid.step(v) == R.RUN) return R.RUN;
                b.chests.record(b.me.dimension(), box, box == Chests.PACK ? Chests.WORN : b.mem.info(P.x(box), P.y(box), P.z(box)).id, v); if (box == Chests.PACK && grid.why.isEmpty()) b.gridFails = 0;
                ending = true;
                return R.DONE;
            }
            if (b.tick < next) return R.RUN;
            next = b.tick + 2 + b.rnd.nextInt(3);
            boolean table = v.kind.equals("crafting");
            if (!table && !(v.kind.equals("inventory") && m.grid.small())) { err = "that is not a crafting table"; return R.DONE; }
            int side = table ? 3 : 2;
            if (++stall > 900) { err = "crafting got stuck"; return R.DONE; }
            if (made() >= want) {
                // leave nothing behind in the grid or on the cursor
                if (!putBack(b, v)) return R.RUN;
                for (int s = 1; s <= side * side; s++) if (!v.slots.get(s).empty()) { b.me.click(s, 0, Avatar.Click.QUICK); return R.RUN; }
                return R.DONE;
            }
            int batch = Math.min(64, (int) Math.ceil((want - made()) / m.makes));
            for (String p : m.pick) if (!p.isEmpty()) batch = Math.min(batch, Math.max(1, maxStack(p)));
            // all of one thing: a stack dragged across the squares, not piece by piece
            if (phase == 0) {
                String one = ""; List<Integer> on = new ArrayList<>(); boolean same = true, bare = true;
                for (int gy = 0; gy < side; gy++) for (int gx = 0; gx < side; gx++) {
                    int s = 1 + gy * side + gx; String id = gx < m.grid.w() && gy < m.grid.h() ? m.pick.get(gy * m.grid.w() + gx) : "";
                    bare &= v.slots.get(s).empty();
                    if (id.isEmpty()) continue;
                    if (one.isEmpty()) one = id; same &= id.equals(one); on.add(s);
                }
                int runs = (int) Math.ceil((want - made()) / (double) m.makes), k = on.size();
                if (same && bare && k > 1 && !nodrag) {
                    if (v.carried.id.equals(one) && !v.carried.empty() && v.carried.count / k >= 1 && v.carried.count / k <= runs) {
                        if (++drags > 2 + want / m.makes / 3) nodrag = true; // it does not stay there: piece by piece as before
                        else if (b.me.spread(on)) { dragged = true; next = b.tick + 3; return R.RUN; }
                        nodrag = true;
                    } else if (v.carried.empty()) {
                        int best = -1; for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (i.id.equals(one) && i.count / k >= 2 && i.count / k <= runs && (best < 0 || i.count > b.me.bag().get(best).count)) best = s; }
                        if (best >= 0 && v.mine[best] >= 0) { b.me.click(v.mine[best], 0, Avatar.Click.PICKUP); return R.RUN; }
                    }
                } else if (dragged && same && !bare) { dragged = false; phase = 1; }
            }
            boolean ready = true;
            for (int gy = 0; gy < side; gy++) for (int gx = 0; gx < side; gx++) {
                int s = 1 + gy * side + gx;
                String id = gx < m.grid.w() && gy < m.grid.h() ? m.pick.get(gy * m.grid.w() + gx) : "";
                if (id.isEmpty()) { if (!v.slots.get(s).empty()) { b.me.click(s, 0, Avatar.Click.QUICK); return R.RUN; } continue; }
                if (phase == 0) {
                    if (v.slots.get(s).empty() && !v.carried.id.equals(id) && b.bag.count(id) == 0) { if (lacks++ < 6) { next = b.tick + 6; return R.RUN; } StringBuilder g = new StringBuilder(); for (int q = 0; q <= side * side; q++) g.append(v.slots.get(q).empty() ? "-" : Names.path(v.slots.get(q).id) + v.slots.get(q).count).append(' '); b.log("craft: short of " + id + ", batch " + batch + ", made " + made() + " of " + want + ", grid " + g); err = "ran out of " + id; return R.DONE; }
                    if (!fill(b, v, s, id, batch)) return R.RUN;
                    if (v.slots.get(s).empty()) { err = "ran out of " + id; return R.DONE; }
                } else ready &= !v.slots.get(s).empty();
            }
            if (!putBack(b, v)) return R.RUN;
            if (phase == 0) { phase = 1; next = b.tick + 4; return R.RUN; }
            if (!ready) { phase = 0; return R.RUN; }
            ItemView r = v.slots.get(0);
            if (r.empty()) { if (++waits > (b.lagging() ? 80 : 12)) { err = "the game does not accept recipe " + m.recipe; waits = 0; return R.DONE; } return R.RUN; }
            if (!r.id.equals(m.item) && ++waits < 8) return R.RUN; // the last pieces are still on their way out: a button for a moment, not bricks
            if (!r.id.equals(m.item)) { waits = 0; if (b.recipes.pack != null) b.recipes.pack.unfit(m.recipe, m.item, m.pick); err = "that made " + r.id + " instead of " + m.item; return R.DONE; }
            waits = 0;
            { int least = 64; for (int gs = 1; gs <= side * side; gs++) if (!v.slots.get(gs).empty()) least = Math.min(least, v.slots.get(gs).count); crafted += (int) (least * m.makes); }
            b.me.click(0, 0, Avatar.Click.QUICK);
            phase = 0;
            next = b.tick + 5;
            return R.RUN;
        }
        private int waits, moves, tops, lacks;
        private boolean madeTable, toppedUp, searched;
        private int maxStack(String id) { for (ItemView i : b.me.bag()) if (i.id.equals(id)) return i.max; return 64; }
        private boolean ending;
        void unreachable(String why) { if (grid != null) { byHand(why); return; } b.avoid.put(box, b.tick + 1200); err = "table: " + why; }
        public void pause() { if (grid != null) { grid.leave(b.me.menu()); grid = null; box = Long.MIN_VALUE; } super.pause(); phase = 0; looked = ending = false; }
        public R tick(Out out) {
            if (made() >= want && b.clearView()) {
                if (placed != Long.MIN_VALUE && b.home != null && b.nearHome(P.x(placed), P.z(placed))) placed = Long.MIN_VALUE; // at home it stays where it is
                // it stays where it is as long as there is more to make; taken along once I go on (Survival)
                if (placed != Long.MIN_VALUE) { b.leftTable = placed; b.leftTableAt = b.tick; placed = Long.MIN_VALUE; }
                else if (b.leftTable != Long.MIN_VALUE) b.leftTableAt = b.tick;
                return done("made " + made() + " " + m.item);
            }
            if (!err.isEmpty()) return fail(err);
            if (grid != null) {
                if (!run(out)) return R.RUN;
                if (ending && grid.broken) byHand(grid.why); else if (ending) err = grid.why;
                box = Long.MIN_VALUE; grid = null; ending = looked = false;
                return R.RUN;
            }
            if (!looked && !noTerminal && placed == Long.MIN_VALUE && box == Long.MIN_VALUE && b.clearView()) {
                looked = true;
                long t = Terminal.pick(b, needs(), m.grid.small());
                if (t != Long.MIN_VALUE) { b.log("crafting " + m.item + (t == Chests.PACK ? " in my backpack" : " in the terminal at " + P.str(t))); begin(t); grid = new Terminal.Grid(b, this); return R.RUN; }
            }
            // it was left in the terminal to be laid out there, and that came to nothing: into the bag with it after all
            if (!fetched && box == Long.MIN_VALUE && b.clearView() && Terminal.known(b)) {
                fetched = true;
                Map<String, Integer> l = Terminal.lack(b, needs()); l.replaceAll((k, v) -> Math.min(v, b.chests.total(k, b.me.dimension()))); l.values().removeIf(v -> v <= 0);
                if (!l.isEmpty()) { b.push(new Fetch(b, l).keep(needs().keySet()), "for crafting " + m.item); return R.RUN; }
            }
            if (b.keptOpen != Long.MIN_VALUE && box == Long.MIN_VALUE) { b.shutKept("next is " + m.item + ", not at the terminal"); return R.RUN; }
            if (m.grid.small()) {
                MenuView v = b.me.menu();
                if (v == null) {
                    if (openedAt > 0 && b.tick - openedAt < 30) return R.RUN;
                    if (openedAt > 0 && ++waits > 3) return fail("the inventory will not open");
                    openedAt = b.tick;
                    next = b.tick + 8;
                    b.me.openInventory();
                    return R.RUN;
                }
                if (inside(v, out) == R.DONE) { b.me.closeMenu(); openedAt = 0; }
                return R.RUN;
            }
            if (box != Long.MIN_VALUE) { if (run(out)) box = Long.MIN_VALUE; return R.RUN; }
            if (madeTable && !toppedUp) {
                toppedUp = true;
                Map<String, Integer> need = new LinkedHashMap<>();
                int runs = (int) Math.ceil((want - made()) / (double) m.makes);
                for (String q : m.pick) if (!q.isEmpty()) need.merge(q, runs, Integer::sum);
                for (var e : need.entrySet()) { int d = e.getValue() - b.bag.count(e.getKey()); if (d > 0) { toppedUp = false; if (++tops > 6) return fail("ran out of " + e.getKey()); b.push(Work.obtain(b, e.getKey(), d), "the table took some of it"); return R.RUN; } }
            }
            long t = placed != Long.MIN_VALUE ? placed : station(b, Cells.WORKBENCH, 48);
            if (t != Long.MIN_VALUE) { begin(t); return R.RUN; }
            if (!searched) { searched = true; if (!Tables.known(b).isEmpty()) return R.RUN; }
            if (b.bag.count("minecraft:crafting_table") == 0) {
                if (depth > 2) return fail("no crafting table");
                madeTable = true;
                StringBuilder q = new StringBuilder();
                for (var e : b.mem.notable.long2IntEntrySet()) { long p = e.getLongKey(); if (b.mem.cells.info(e.getIntValue()).is(Cells.WORKBENCH) && P.dist(p, b.me.x(), b.me.y(), b.me.z()) < 48) q.append(P.str(p)).append(b.avoid.getOrDefault(p, 0L) > b.tick ? " avoided" : b.foreign(p) ? " foreign" : b.zoned(p) ? " zoned" : open(b, p) ? " free" : " buried").append("; "); }
                b.log("no table to use, making one. Tables I know: " + (q.length() == 0 ? "none" : q));
                b.push(Work.obtain(b, "minecraft:crafting_table", 1), "need a table");
                return R.RUN;
            }
            int[] s = spot(b);
            if (s == null) { if (++waits > (b.me.openSky() ? 25 : 80)) { waits = 0; if (++moves > 4) return fail("no room for a crafting table"); b.push(stepAside(b), "looking for room"); return R.RUN; } b.sweep(out, 200, 60, 30); return R.RUN; }
            placed = P.pack(s[0], s[1], s[2]);
            b.push(new Place(b, "minecraft:crafting_table", s[0], s[1], s[2], true), "for crafting");
            return R.RUN;
        }
    }

    public static final class Smelt extends AtBox {
        private final String in, outItem;
        private final int n, start, depth;
        private int loaded;
        private Split split;
        private long next, since;
        private String err = "";
        public Smelt(Brain b, String in, String outItem, int n, int depth) {
            super(b, "smelt"); this.in = in; this.outItem = outItem; this.n = Math.min(64, n); this.depth = depth; start = b.bag.count(outItem); note = n + " " + outItem; since = b.tick;
        }
        public void childDone(Task c, boolean ok) { if (!ok && !c.name.equals("goto")) err = c.note; }
        private static double burn(ItemView i) {
            String p = Names.path(i.id);
            return p.equals("coal") || p.equals("charcoal") ? 8 : p.endsWith("_planks") || Names.isLog(i.id) || p.equals("crafting_table") ? 1.5 : p.equals("coal_block") ? 80 : p.equals("stick") ? 0.5 : 0;
        }
        R inside(MenuView m, Out out) {
            brisk = split != null;
            if (split != null) { if (split.step(b)) { split = null; next = b.tick + 3; } return R.RUN; }
            if (b.tick < next) return R.RUN;
            next = b.tick + 4 + b.rnd.nextInt(3);
            if (!m.kind.equals("furnace")) { err = "that is not a furnace"; return R.DONE; }
            if (!m.slots.get(2).empty()) { b.me.click(2, 0, Avatar.Click.QUICK); since = b.tick; return R.RUN; }
            int got = b.bag.count(outItem) - start;
            if (got >= n) return putBack(b, m) ? R.DONE : R.RUN;
            if (loaded < n) {
                if (!m.slots.get(0).empty() && !m.slots.get(0).id.equals(in)) { b.me.click(0, 0, Avatar.Click.QUICK); return R.RUN; }
                if (!fill(b, m, 0, in, n - got)) return R.RUN;
                if (m.slots.get(0).empty()) { err = "no " + in + " to smelt"; return R.DONE; }
                if (!putBack(b, m)) return R.RUN;
                loaded = n;
                since = b.tick;
            }
            if (m.slots.get(1).empty() && !m.slots.get(0).empty() && b.tick - since > 6) {
                ItemView f = null;
                for (int s = 0; s < 36; s++) { ItemView i = b.me.bag().get(s); if (!i.empty() && burn(i) > 0 && !i.id.equals(in) && (f == null || burn(i) > burn(f))) f = i; }
                if (!m.carried.empty()) { b.me.click(1, 0, Avatar.Click.PICKUP); return R.RUN; }
                if (f != null) {
                    int c = (int) Math.min(f.count, Math.ceil(m.slots.get(0).count / burn(f)));
                    split = new Split(m.mine[f.slot], 1, c);
                    return R.RUN;
                }
                if (b.tick - since > 400) { err = "no fuel for the furnace"; return R.DONE; }
            }
            if (b.tick - since > 900) { err = "the furnace is not cooking"; return R.DONE; }
            return R.RUN;
        }
        void unreachable(String why) { b.avoid.put(box, b.tick + 6000); err = "furnace: " + why; }
        public void pause() { super.pause(); split = null; loaded = 0; }
        public R tick(Out out) {
            if (b.bag.count(outItem) - start >= n && b.me.menu() == null) return done("smelted " + n + " " + outItem);
            if (!err.isEmpty()) return fail(err);
            if (box != Long.MIN_VALUE) { if (run(out)) { box = Long.MIN_VALUE; loaded = 0; } return R.RUN; }
            long t = station(b, Cells.FURNACE, 48);
            if (t != Long.MIN_VALUE) { begin(t); return R.RUN; }
            if (b.bag.count("minecraft:furnace") == 0) {
                if (depth > 2) return fail("no furnace");
                b.push(new Craft(b, "minecraft:furnace", 1, depth + 1), "need a furnace");
                return R.RUN;
            }
            int[] s = spot(b);
            if (s == null) { if (++looks > 25) { looks = 0; if (++moves > 4) return fail("no room for a furnace"); b.push(stepAside(b), "looking for room"); return R.RUN; } b.sweep(out, 200, 60, 30); return R.RUN; }
            b.push(new Place(b, "minecraft:furnace", s[0], s[1], s[2], true), "for smelting");
            return R.RUN;
        }
        private int looks, moves;
    }

    // ---------------------------------------------------------------- night and light

    public static final class Torch extends Task {
        public Torch(Brain b) { super(b, "torch"); }
        /** Floor beside or behind us, never in the way we are heading. */
        private int[] beside() {
            int[] f = Nav.feet(b.me, b.mem), best = null;
            double bs = 1e9;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 1; dy >= -1; dy--) {
                if (dx == 0 && dz == 0) continue;
                int x = f[0] + dx, y = f[1] + dy, z = f[2] + dz;
                Cells.Info i = b.mem.info(x, y, z);
                if (!b.mem.known(x, y, z) || !i.is(Cells.AIR | Cells.REPLACEABLE) || i.is(Cells.WATER) || !b.mem.info(x, y - 1, z).is(Cells.FULL)) continue;
                double turn = Math.abs(Head.wrap(Math.toDegrees(Math.atan2(-dx, dz)) - b.me.yaw()));
                if (turn < 60 || b.hands.support(x, y, z, true) == null) continue;
                double s = turn + Math.hypot(dx, dz) * 10;
                if (s < bs) { bs = s; best = new int[] {x, y, z}; }
            }
            return best;
        }
        private int[] spot;
        public R tick(Out out) {
            if (spot == null) spot = beside();
            if (spot == null || b.tick - startTick > 34) return done("");
            return b.hands.place(out, spot[0], spot[1], spot[2], i -> i.kind.equals("torch"), true) ? done("lit") : R.RUN;
        }
    }

    public static final class Sleep extends Task {
        public boolean patient() { return true; }
        private int clicks;
        private long wait;
        private boolean slept;
        private long bed = Long.MIN_VALUE;
        private int laid;
        private String carried = "", leaving = "";
        private long guard;
        private boolean clear(int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).is(Cells.AIR | Cells.REPLACEABLE) && !b.mem.info(x, y, z).is(Cells.WATER) && b.mem.info(x, y + 1, z).height <= 0 && b.mem.info(x, y - 1, z).is(Cells.FULL); }
        public Sleep(Brain b) { super(b, "sleep"); }
        private boolean local;
        /** Only with the bed we carry, right here in the tunnel. */
        Sleep here() { local = true; return this; }
        public R tick(Out out) {
            if (b.me.sleeping()) { slept = true; note = "asleep"; return R.RUN; }
            if (!leaving.isEmpty()) return fail(leaving);
            long t = b.me.dayTime();
            if (slept && (t < 12500 || t > 22900)) {
                // a bed we carry comes along, one at home stays
                if (!carried.isEmpty() && bed != Long.MIN_VALUE && !b.nearHome(P.x(bed), P.z(bed))) { long q = bed; carried = ""; b.bedStale = true; b.push(new Collect(b, i -> i.endsWith("_bed"), 6, 8).at_(q), "my bed"); b.push(new Mine(b, P.x(q), P.y(q), P.z(q)), "taking my bed along"); return R.RUN; }
                return done("slept");
            }
            if (t < 12542 || t > 23000) return done("it is not night");
            if (bed == Long.MIN_VALUE && Surface.deep(b) && P.y(b.skyPos) - b.me.y() > 14) { b.bedFail = b.tick + 1200; return done("no bed down here: this is where I would wake up after dying"); }
            if (bed == Long.MIN_VALUE) {
                bed = station(b, Cells.BED, local ? 8 : 64);
                if (bed == Long.MIN_VALUE && !local && b.bag.count(q -> q.id.endsWith("_bed")) == 0 && b.bedHere() && clicks == 0 && b.avoid.getOrDefault(b.bedAt, 0L) <= b.tick && P.dist(b.bedAt, b.me.x(), b.me.y(), b.me.z()) < 130) bed = b.bedAt;
                if (bed == Long.MIN_VALUE) {
                    String mine = "";
                    for (int s = 0; s < 36; s++) if (b.me.bag().get(s).id.endsWith("_bed") && !b.me.bag().get(s).empty()) mine = b.me.bag().get(s).id;
                    if (mine.isEmpty() && !local) for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && P.dist(r.pos, b.me.x(), b.me.y(), b.me.z()) < 90) for (String q : r.items.keySet()) if (q.endsWith("_bed") && laid < 3) { laid++; b.push(new Withdraw(b, q, 1, null), "my bed"); return R.RUN; }
                    if (!mine.isEmpty() && laid < 6) {
                        laid++;
                        int[] f = Nav.feet(b.me, b.mem);
                        for (int[] d : Avatar.FACE) {
                            if (d[1] != 0 || !clear(f[0] + d[0] * 2, f[1], f[2] + d[2] * 2) || !clear(f[0] + d[0] * 3, f[1], f[2] + d[2] * 3) || !clear(f[0] + d[0], f[1], f[2] + d[2])) continue;
                            carried = mine; b.campBed = P.pack(f[0] + d[0] * 2, f[1], f[2] + d[2] * 2);
                            b.push(new Place(b, mine, f[0] + d[0] * 2, f[1], f[2] + d[2] * 2, true), "a place to sleep");
                            return R.RUN;
                        }
                        b.push(stepAside(b), "room for the bed");
                        return R.RUN;
                    }
                    if (local) { b.bedFail = b.tick + 2500; return fail("no room for my bed here"); }
                    b.bedFail = b.tick + 2500; // or the shelter sends me straight back to bed
                    if (b.hasOther(this, "shelter")) return fail("no bed near");
                    b.replace(this, b.nearHome(P.floor(b.me.x()), P.floor(b.me.z())) && !b.me.openSky() ? new Idle(b, 1) : new Shelter(b), "no bed near");
                    return R.RUN;
                }
                at(bed);
                // the one I put down here earlier tonight comes along as well
                if (carried.isEmpty() && b.campBed != Long.MIN_VALUE && P.dist(b.campBed, P.x(bed), P.y(bed), P.z(bed)) < 2.5) carried = b.mem.info(P.x(bed), P.y(bed), P.z(bed)).id;
            }
            if (b.tick < wait) return R.RUN;
            int x = P.x(bed), y = P.y(bed), z = P.z(bed);
            // nobody can sleep with a monster within eight blocks of the bed: deal with it first, or sleep somewhere else
            Sighting foe = null;
            for (Sighting q : b.vision.sightings.values()) if (q.hostile && !Threats.kind(q).neutral() && b.tick - q.seenTick < 200 && Math.abs(q.x - x) < 9 && Math.abs(q.z - z) < 9 && Math.abs(q.y - y) < 6 && (foe == null || q.dist(b.me.x(), b.me.y(), b.me.z()) < foe.dist(b.me.x(), b.me.y(), b.me.z()))) foe = q;
            if (foe != null || clicks >= 2) {
                note = foe != null ? "no sleep with a " + Names.path(foe.type).replace('_', ' ') + " so close" : "something is too close to sleep";
                if (guard == 0) guard = b.tick;
                if (b.tick - guard < 400 && clicks < 2) { b.nav.stop(); if (foe != null) { out.lookAt(b.me, foe.x, foe.y + 1, foe.z); if (b.armed()) b.bag.hold(i -> i.kind.equals("sword"), i -> -i.attack); } return R.RUN; }
                // it will not go away: the bed comes along and I try again further off
                b.bedFail = b.tick + 900;
                if (!carried.isEmpty() && !b.nearHome(x, z)) { long q = bed; String w = note; carried = ""; leaving = w; b.push(new Collect(b, i -> i.endsWith("_bed"), 6, 8).at_(q), "my bed"); b.push(new Mine(b, x, y, z), "taking my bed along"); return R.RUN; }
                return fail(note);
            }
            if (Goal.canReach(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), x, y, z, 2.9) && b.me.onGround()) {
                b.nav.stop();
                if (b.hands.click(out, x, y, z)) { wait = b.tick + 40; if (++clicks > 4) { b.bedFail = b.tick + 1500; return fail("the bed will not let me sleep"); } }
                return R.RUN;
            }
            Nav.State s = walk(b, out, new Goal.Reach(x, y, z, 2.8, b.mem), travel(b));
            if (s == Nav.State.FAILED) { b.avoid.put(bed, b.tick + 6000); bed = Long.MIN_VALUE; b.nav.stop(); }
            return R.RUN;
        }
    }

    /** Firm natural ground to stand on and to dig into: no water, ice or lava within a few blocks down. */
    public static boolean firm(Remembered w, int x, int y, int z) {
        if (Double.isNaN(PathSearch.floorY(w, x, y, z)) || PathSearch.wet(w.info(x, y, z))) return false;
        for (int d = 1; d <= 4; d++) {
            if (d > 1 && !w.known(x, y - d, z)) break;
            Cells.Info i = w.info(x, y - d, z);
            if (i.is(Cells.LAVA | Cells.WATER) || Names.ice(i.id) || d < 3 && (!i.is(Cells.FULL) || !Names.natural(i.id) || i.is(Cells.LEAVES | Cells.LOG))) return false;
        }
        for (int[] d : Avatar.FACE) if (d[1] == 0) { Cells.Info i = w.info(x + d[0], y - 1, z + d[2]); if (!i.is(Cells.FULL) || Names.ice(i.id)) return false; }
        return true;
    }
    /** A ledge or a cave roof: open air known of well below this ground and close by. Digging down here can end in a long fall. */
    static boolean hollow(Remembered w, int x, int y, int z) {
        int open = 0;
        for (int dx = -7; dx <= 7; dx++) for (int dz = -7; dz <= 7; dz++) for (int d = 6; d <= 26; d += 2) {
            if (!w.known(x + dx, y - d, z + dz)) continue;
            Cells.Info i = w.info(x + dx, y - d, z + dz);
            if (i.height <= 0 && !i.is(Cells.WATER) && ++open >= 3) return true;
        }
        return false;
    }
    /** The nearest firm ground, seen from here, at least so far from a point. Null when none is in sight. */
    static int[] ground(Brain b, int r, double[] off) {
        int[] f = Nav.feet(b.me, b.mem), best = null;
        double bd = 1e9;
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (off != null && Math.hypot(f[0] + dx - off[0], f[2] + dz - off[1]) < off[2]) continue;
            double flat = Math.hypot(dx, dz);
            if (flat >= bd) continue;
            for (int dy = 5; dy >= -7; dy--) {
                int x = f[0] + dx, y = f[1] + dy, z = f[2] + dz;
                if (b.mem.info(x, y - 1, z).height <= 0 || b.mem.info(x, y, z).height > 0.3) continue;
                double d = flat + Math.abs(dy) * 1.5;
                if (d < bd && !b.shut(P.pack(x, y, z)) && firm(b.mem, x, y, z)) { bd = d; best = new int[] {x, y, z}; }
                break;
            }
        }
        return best;
    }

    /**
     * The night without a bed. With a pickaxe it is a night in the mine, the same one every time. Without: a small hole
     * with a lid. Where the ground is no good, two blocks of wall all round and one on top.
     */
    public static final class Shelter extends Task {
        public boolean patient() { return true; }
        private int leave, phase, x, y, z, tries, lidWork, fill, holes, moves, cell, cellWork, peek;
        private boolean mined, back, went, direct;
        private long since, from = 12500;
        private int naps;
        private final List<Long> walls = new ArrayList<>();
        public Shelter(Brain b) { super(b, "shelter"); }
        private boolean heal, under, away, perched, walled;
        public void childDone(Task c, boolean ok) { if (c.name.equals("perch") && !ok) moves = 0; }
        private float best;
        private long healing;
        /** In my own hole, about to shut it or behind the lid already: running about would only undo that. */
        boolean dugIn() { return (phase == 1 || phase == 2) && b.me.y() < y - 0.9 || phase == 3 && !b.me.openSky(); }
        private int lidWait;
        /** Fresh and armed I need not wait for ever, except for a creeper or in the night. */
        private int patience() { Sighting q = lurker(); Avatar a = b.me; return b.armed() && a.health() >= a.maxHealth() - 3 && !(a.hasSky() && a.dayTime() > 12700 && a.dayTime() < 23000) && (q == null || !Threats.kind(q).explodes()) ? 500 : 3000; }
        /** The nearest thing that means harm within six blocks of my way out, seen or heard, or null. */
        private Sighting lurker() {
            Sighting best = null; double bd = 6.5;
            for (Sighting s : b.vision.sightings.values()) {
                if (!s.hostile || b.tick - s.seenTick > 120 || Threats.kind(s).neutral() && !s.targetingMe || Math.abs(s.y - b.me.y()) > 9) continue;
                double d = Math.hypot(s.x - b.me.x(), s.z - b.me.z());
                if (d < bd) { bd = d; best = s; }
            }
            return best;
        }
        private void burrowFrom(Sighting foe) {
            Avatar a = b.me;
            double an = foe == null ? b.rnd.nextInt(4) * Math.PI / 2 : Math.round(Math.atan2(a.z() - foe.z, a.x() - foe.x) / (Math.PI / 2)) * Math.PI / 2;
            b.push(new Burrow(b, (int) Math.round(Math.cos(an)), (int) Math.round(Math.sin(an)), 14).within(25), "it still waits up there");
        }
        /** The hole is begun. */
        boolean digging() { return phase == 1 || phase == 2; }
        /** Only until I am well again, then on with the job, day or night. */
        Shelter heal() { heal = true; went = true; mined = true; healing = b.tick; best = b.me.health(); return this; }
        /** Behind walls I put up myself, in a tunnel: straight on to getting better, and out on the other side. */
        Shelter walled() { heal(); int[] f = Nav.feet(b.me, b.mem); x = f[0]; y = f[1]; z = f[2]; phase = 3; since = b.tick; walled = true; return this; }
        private boolean well() {
            Avatar a = b.me;
            if (a.health() > best + 0.4f) { best = a.health(); healing = b.tick; }
            // healing takes a full stomach. Without anything to eat waiting is no use
            if (!b.hands.canHeal()) {
                // no use sitting here with an empty stomach: by day I look for something to eat, at night with next to no health I wait for the light
                long t = a.dayTime();
                boolean night = a.hasSky() && t > 12700 && t < 23000;
                if (night && a.health() <= 8) { note = "too weak and hungry for the night, off to find food at first light"; return false; }
                // nothing heals in here, but walking back into them with three hearts is the end: until they have lost me
                if (a.health() <= 10 && b.tick - startTick < 1600) for (Sighting q : b.vision.sightings.values()) if (q.hostile && !Threats.kind(q).neutral() && b.tick - q.seenTick < 400 && q.dist(a.x(), a.y(), a.z()) < 18) { note = "out of sight until they have gone"; return false; }
                return true;
            }
            return a.health() >= a.maxHealth() - 2 || b.tick - healing > 900;
        }
        /** From late afternoon on: too late in the day to start something out of doors. */
        Shelter early() { from = 11000; return this; }
        private boolean canMine() { return canMine(b); }
        static boolean canMine(Brain b) {
            Avatar a = b.me;
            return b.cfg.nightMine && a.hasSky() && a.dayTime() < 20500 && a.y() > 24 && b.bag.free() > 3 && a.health() > 8 && (a.food() > 6 || b.hands.hasFood(false))
                    && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 30) > 0;
        }
        private R mine() {
            mined = true;
            Gather g = Gather.night(b);
            g.deadline = b.tick + (22000 - b.me.dayTime());
            note = "using the night to mine";
            b.push(g, "using the night");
            return R.RUN;
        }
        private static int[] cells() { return new int[] {1, 0, 0, 1, 1, 0, -1, 0, 0, -1, 1, 0, 0, 0, 1, 0, 1, 1, 0, 0, -1, 0, 1, -1, 1, 2, 0, 0, 2, 0}; }
        public R tick(Out out) {
            Avatar a = b.me;
            long t = a.dayTime();
            boolean day = heal ? well() && (phase == 0 || phase >= 3) : t < from || t > 23200;
            if (heal && phase == 3 && b.hands.canHeal()) note = "getting better in here";
            switch (phase) {
                case 0 -> {
                    int[] f = Nav.feet(a, b.mem);
                    x = f[0]; y = f[1]; z = f[2];
                    if (day) return done("it is day");
                    // a bed at hand: no hole, only the last light to wait for
                    if (!heal && naps < 3 && b.bedNear() && Perch.quiet(b) && !b.hasTask("sleep") && t < 22000) {
                        if (t > 12560) { naps++; b.push(new Sleep(b).within(140), "to bed"); return R.RUN; }
                        if (t > 11800) { note = "waiting for bedtime"; b.rest(out); return R.RUN; }
                    }
                    if (moves == 0 && !b.armed() && a.openSky() && Perch.shore(b, x, y, z, 8)) { int[] g = ground(b, 30, null); if (g != null && !Perch.shore(b, g[0], g[1], g[2], 8)) { moves++; b.push(new Goto(b, g[0], g[1], g[2], 0.5).within(25), "away from the water"); return R.RUN; } }
                    double far = b.home != null && b.home.dim().equals(a.dimension()) ? Math.hypot(P.x(b.home.pos()) - a.x(), P.z(b.home.pos()) - a.z()) : 1e9;
                    boolean dig = !mined && canMine();
                    if (!went && a.openSky() && (b.armed() || far < 40) && far > 24 && far <= 150 && (t < 14500 || far < 60) && !(dig && b.mineNear(150))) {
                        went = true;
                        b.push(new Goto(b, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos()), 6).within(110), "home before dark");
                        return R.RUN;
                    }
                    if (dig) { direct = true; phase = 3; return mine(); }
                    if (!heal && b.nearHome(x, z) && !a.openSky() && b.tick > b.stayUp && b.threats.nearest() > 18) return done("home already");
                    if (peek < 40 && a.onGround()) {
                        // what am I standing on, and next to?
                        boolean dim = false;
                        for (int[] d : Avatar.FACE) if (d[1] == 0 && !b.mem.known(x + d[0], y - 1, z + d[2])) { dim = true; out.lookAt(a, x + 0.5 + d[0], y, z + 0.5 + d[2]); break; }
                        if (dim) { peek++; return R.RUN; }
                    }
                    if (b.foreign(x, z) && leave < 3) {
                        // no digging and no walls on land of others: off it first
                        leave++;
                        int[] to = null; double bd = 1e9;
                        for (int i = -7; i <= 7; i++) for (int k = -7; k <= 7; k++) { int qx = ((x >> 4) + i) * 16 + 8, qz = ((z >> 4) + k) * 16 + 8; double d = Math.hypot(qx - x, qz - z); if (d < bd && !b.foreign(qx, qz)) { bd = d; to = new int[] {qx, qz}; } }
                        if (to != null) { b.push(new Goto(b, to[0], null, to[1], 3).within(60), "off this claimed land"); return R.RUN; }
                    }
                    if (!firm(b.mem, x, y, z) || hollow(b.mem, x, y, z)) {
                        int[] g = moves++ < 1 ? ground(b, 14, null) : null;
                        if (g != null) { b.push(new Goto(b, g[0], g[1], g[2], 0.5).within(25), "better ground"); return R.RUN; }
                        if (b.bag.countBuilding() < 9 && !perched) { perched = true; b.push(new Perch(b), "no good ground for a hole here"); return R.RUN; }
                        phase = 10; since = b.tick;
                        return R.RUN;
                    }
                    phase = 1; since = b.tick;
                }
                case 10 -> { // walls
                    note = "putting up walls for the night";
                    double dx = x + 0.5 - a.x(), dz = z + 0.5 - a.z();
                    if (Math.hypot(dx, dz) > 0.15) { out.move(a, dx, dz); out.sneak = true; }
                    Cells.Info feet = b.mem.info(x, y, z);
                    if (cell == 0 && feet.height > 0 && feet.height < 0.9 && feet.breakable() && cellWork++ < 80) { if (a.onGround()) b.hands.mine(out, x, y, z); return R.RUN; } // on top of snow the head is in the way of the roof
                    int[] c = cells();
                    if (cell * 3 >= c.length) { phase = 11; since = b.tick; return R.RUN; }
                    int cx = x + c[cell * 3], cy = y + c[cell * 3 + 1], cz = z + c[cell * 3 + 2];
                    Cells.Info i = b.mem.info(cx, cy, cz);
                    if (i.height >= 0.95) { if (cellWork > 0) walls.add(P.pack(cx, cy, cz)); cell++; cellWork = 0; return R.RUN; }
                    if (b.bag.countBuilding() == 0) { if (cell < 8) return fail("no good ground and no blocks for a wall"); phase = 11; return R.RUN; }
                    if (++cellWork > 160) { b.avoid.put(P.pack(x, y, z), b.tick + 6000); cell++; cellWork = 0; return R.RUN; }
                    b.hands.place(out, cx, cy, cz, q -> q.building, false);
                    if (cell != 8 && !out.look) { out.lookAt(a, cx + 0.5, cy + (cy > y + 1 ? 0.5 : 0), cz + 0.5); out.precise = true; } // see what is there first
                    if (cell == 8 && b.hands.support(cx, cy, cz, false) == null) {
                        // the top of the wall is out of sight from the ground: look where it will be and jump
                        out.look = true; out.precise = true; out.pitch = 28;
                        out.yaw = Math.toDegrees(Math.atan2(-(cx + 0.5 - a.x()), cz + 0.5 - a.z()));
                        if (a.onGround() && Math.abs(a.pitch() - 28) < 6 && Math.abs(Head.wrap(a.yaw() - out.yaw)) < 6) out.jump = true;
                    }
                }
                case 11 -> {
                    note = "waiting for morning";
                    if (day) { phase = 12; since = b.tick; return R.RUN; }
                    if (b.tick % 200 < 60) b.lookAround(out);
                }
                case 12 -> {
                    note = "taking the walls down";
                    if (walls.isEmpty() || b.tick - since > 1200) { b.push(new Collect(b, q -> true, 5, 8), "my blocks"); phase = 13; return R.RUN; }
                    long w = walls.get(walls.size() - 1);
                    if (b.mem.info(P.x(w), P.y(w), P.z(w)).height <= 0) { walls.remove(walls.size() - 1); return R.RUN; }
                    b.hands.mine(out, P.x(w), P.y(w), P.z(w));
                    if (b.hands.idle() > 60 && b.tick - since > 100) walls.remove(walls.size() - 1);
                }
                case 13 -> { return done("night is over"); }
                case 1 -> {
                    note = "digging in";
                    double dx = x + 0.5 - a.x(), dz = z + 0.5 - a.z();
                    if (Math.hypot(dx, dz) > 0.2) { out.move(a, dx, dz); out.sneak = true; }
                    int fy = a.footY();
                    if (fy <= y - 3) { phase = 2; since = b.tick; return R.RUN; }
                    Cells.Info under = b.mem.info(x, fy - 1, z);
                    // stop early rather than fall into something we have not seen
                    if (under.is(Cells.LAVA | Cells.WATER) || b.tick - since > 900) { phase = fy <= y - 2 ? 2 : 4; since = b.tick; return R.RUN; }
                    if (a.onGround() && under.height > 0) b.hands.mine(out, x, fy - 1, z);
                }
                case 2 -> {
                    note = "closing the lid";
                    int ly = a.footY() + 2;
                    if (b.mem.info(x, ly, z).is(Cells.FULL) || b.tick - since > 200) { phase = 3; return R.RUN; }
                    b.hands.place(out, x, ly, z, i -> i.building, false);
                }
                case 3 -> {
                    note = "waiting for morning";
                    // working nights: when the digging is over there is other work
                    if (heal && day && t > 12700 && t < 22000 && b.tick - b.foeTick < 1800 && !under) {
                        // well again, but something waits up there: use the time down here
                        if (canMine()) { under = true; return mine(); }
                        if (b.tick - since < 6000) { b.rest(out); return R.RUN; }
                    }
                    if (heal && day && !away && b.tick - b.foeTick < 1800 && b.bag.count(i -> i.kind.equals("pickaxe") || i.kind.equals("shovel")) > 0) {
                        // not up through the lid into its arms: a burrow to the other side and out there
                        away = true; phase = 7;
                        Sighting foe = lurker();
                        burrowFrom(foe != null ? foe : b.threats.target);
                        return R.RUN;
                    }
                    if (direct && !day && b.nightWork()) return done("back to work");
                    if (day || !heal && t > 22300 && mined) {
                        // back to the bottom of our own stairs first
                        if (direct) { if (!day) { b.rest(out); return R.RUN; } phase = 5; return R.RUN; }
                        if (mined && !back && Math.hypot(a.x() - x - 0.5, a.z() - z - 0.5) + Math.abs(a.y() - y + 3) > 4) { back = true; b.push(new Goto(b, x, y - 3, z, 1.5), "back up"); return R.RUN; }
                        if (!day) { b.rest(out); return R.RUN; }
                        phase = Math.hypot(a.x() - x - 0.5, a.z() - z - 0.5) > 6 ? 5 : 4;
                        return R.RUN;
                    }
                    // the night is long: dig for ore instead of staring at the wall
                    if (!mined && canMine()) return mine();
                    // the dig ended somewhere that is not shut: a new hole
                    if (mined && (a.openSky() || a.inWater()) && holes < 3) { holes++; phase = 0; tries = 0; mined = direct || t > 19000; direct = false; went = true; return R.RUN; }
                    if (b.tick % 200 < 60) b.lookAround(out);
                }
                case 7 -> { if (walled && (lurker() == null || lidWait > 400)) return done("on from here"); if (!a.openSky() && lurker() != null && lidWait++ < patience()) { note = "something waits up there"; b.nav.stop(); b.rest(out); return R.RUN; } phase = 6; if (!a.openSky()) b.push(new Goto(b, P.floor(a.x()), Math.max(y, P.floor(a.y())) + 1, P.floor(a.z()) , 2.5).within(60), "out again here"); }
                case 5 -> { // the way back is lost: straight up from here
                    phase = 6;
                    b.push(new Surface(b), "out of the mine");
                }
                case 6 -> { return a.openSky() || !Surface.deep(b) ? done("night is over") : fail("I am still down in the mine"); }
                default -> {
                    Sighting near = a.openSky() ? null : lurker();
                    if (near != null && lidWait++ < patience()) {
                        // steps above the lid: out somewhere else, or not yet
                        note = "something waits above the lid";
                        if (!away && b.bag.count(i -> i.kind.equals("pickaxe") || i.kind.equals("shovel")) > 0) { away = true; phase = 7; burrowFrom(near); return R.RUN; }
                        b.nav.stop(); b.rest(out);
                        return R.RUN;
                    }
                    note = "climbing out";
                    int fy = a.footY();
                    // open the lid, then build up under our feet: that gets us out and fills the hole again
                    if (fy < y && P.floor(a.x()) == x && P.floor(a.z()) == z && b.bag.countBuilding() > 0 && tries < 3) {
                        for (int h = fy + 2; h <= y + 1; h++) if (b.mem.info(x, h, z).height > 0) { b.hands.mine(out, x, h, z); if (++lidWork > 400) { tries = 3; } return R.RUN; }
                        Nav.State s = walk(b, out, new Goal.At(x, y, z), new Nav.Style().place(true));
                        if (s == Nav.State.FAILED) { tries++; b.nav.stop(); }
                        return R.RUN;
                    }
                    List<Goal.At> rim = new ArrayList<>();
                    for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) if ((dx != 0 || dz != 0) && !Double.isNaN(PathSearch.floorY(b.mem, x + dx, y, z + dz))) rim.add(new Goal.At(x + dx, y, z + dz));
                    if (b.mem.info(x, y - 1, z).is(Cells.FULL)) rim.add(new Goal.At(x, y, z));
                    Nav.State s = walk(b, out, rim.isEmpty() ? new Goal.Near(x, y + 1, z, 1.5) : new Goal.Any(rim), new Nav.Style().dig(true).place(true));
                    if (s == Nav.State.ARRIVED) {
                        // still open? put something over it so nobody falls in
                        if (b.mem.info(x, y - 1, z).height <= 0 && b.bag.countBuilding() > 0 && fill++ < 80) { b.nav.stop(); if (!b.hands.place(out, x, y - 1, z, i -> i.building, false)) return R.RUN; }
                        b.scaffold.clear();
                        return done("night is over");
                    }
                    if (s == Nav.State.FAILED) { if (++tries > 9) return fail("cannot climb out: " + b.nav.why); b.nav.stop(); }
                }
            }
            return R.RUN;
        }
    }
}
