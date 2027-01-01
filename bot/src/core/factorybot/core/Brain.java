package factorybot.core;

import com.google.gson.*;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.*;

/** Ties everything together. One call to {@link #tick} per game tick, on the client thread. */
public final class Brain {
    public enum Run { STOPPED, RUNNING, PAUSED, DEAD }
    public record Home(String dim, long pos) {}
    public record Question(String id, String text, List<String> options, String def, long deadline, Consumer<String> then, boolean human) {}

    public final Avatar me;
    public final Config cfg;
    final WorldEye eye;
    final Chart chart = new Chart(this);
    public final Vision vision;
    public final Executor pool, io;
    public final Random rnd;
    public final Cells cells;
    public Mem mem;
    MemStore store;
    public final Threats threats;
    public final Bag bag;
    public final Hands hands;
    public final Nav nav;
    public final Survival survival;
    public final Chests chests = new Chests();
    public volatile Recipes recipes;
    public volatile boolean recipesLoading;
    public volatile String recipeProblem = "";
    public Link link = Link.NONE;
    public Home home;
    /** Null when Create is not installed. */
    public Cannon cannon;
    public final Stations stations = new Stations();
    /** The build in progress, kept across restarts. */
    Build.Job job;
    /** Cannon, table and chest left standing after a build. */
    JsonObject oldGear;
    /** Last place where I stood under the open sky. */
    /** Open sky at the bottom of a hole is not the surface. */
    boolean inPit() {
        int x = P.floor(me.x()), y = me.footY(), z = P.floor(me.z()), walls = 0;
        for (int i = 0; i < 4; i++) if (mem.info(x + (i == 0 ? 1 : i == 1 ? -1 : 0), y + 1, z + (i == 2 ? 1 : i == 3 ? -1 : 0)).height > 0.5) walls++;
        return walls >= 3;
    }
    /** The way we came in from the open sky, a spot every few steps, side trips cut out. */
    final List<Long> crumbs = new ArrayList<>();
    long noClimb;
    private int openFor;
    private long openHash;
    /** Raw things we went looking for and did not find, with how many: what a player could hand over. */
    final Map<String, Integer> wishes = new LinkedHashMap<>();
    /** One of the running jobs is about this very thing. */
    private final Map<String, Boolean> oreNeed = new HashMap<>();
    private long oreNeedAt = -99;
    /** Is an ore that nobody asked for worth the wear on the pickaxe? Iron, gold and gems always, the rest only until there is a sensible store of it. */
    boolean worthTaking(String ore) {
        if (tick - oreNeedAt > 40 || tick < oreNeedAt) { oreNeedAt = tick; oreNeed.clear(); }
        return oreNeed.computeIfAbsent(ore, k -> {
            String m = Names.path(k).replace("deepslate_", "").replace("nether_", "").replace("_ore", "");
            if (m.equals("iron") || m.equals("diamond") || m.equals("emerald")) return true;
            int life = 0; for (ItemView i : me.bag()) if (i.kind.equals("pickaxe") && !i.spent()) life += i.left();
            int have = 0; for (var e : owned(true).entrySet()) { String p = Names.path(e.getKey()); if (p.equals(m) || p.equals("raw_" + m) || p.equals(m + "_ingot") || p.equals(m + "_lazuli")) have += e.getValue(); }
            int most = switch (m) { case "coal" -> 64; case "copper", "zinc" -> 32; case "redstone" -> 64; case "gold" -> 48; case "lapis", "quartz" -> 16; default -> 0; };
            for (var w : wishes.entrySet()) { String p = Names.path(w.getKey()); if (p.equals(m) || p.equals("raw_" + m) || p.equals(m + "_ingot")) most = Math.max(most, w.getValue()); }
            most = (int) Math.max(most, Math.min(128, worths.needOre(m) * 1.2)); // the next steps of the plan ask for it
            if (life < 60 && have >= 8) return false; // the last of the pickaxe is for what I came for
            return have < most;
        });
    }
    /** Recipes that did not work in the machine for them, and until when to leave them alone. */
    final Map<String, Long> badWays = new HashMap<>();
    boolean wanted(String id) { for (Task t : stack) if (t instanceof Work.Get g && g.using.contains(id) || t.note.contains(id) || id.equals("minecraft:bucket") && (t.name.equals("fill") || t.name.equals("pour") || t.name.equals("farm"))) return true; return wishes.containsKey(id); }
    /** In plain words, or empty. */
    String wishList() {
        Map<String, Integer> own = owned(true);
        StringJoiner j = new StringJoiner(", ");
        List<String> l = new ArrayList<>(wishes.keySet());
        for (int i = l.size() - 1; i >= 0 && j.length() < 160; i--) if (own.getOrDefault(l.get(i), 0) < wishes.get(l.get(i))) j.add(wishes.get(l.get(i)) + " " + Names.path(l.get(i)).replace('_', ' '));
        return j.toString();
    }
    /** Blocks we put in our own stairs to keep monsters out. */
    final Set<Long> plugs = new LinkedHashSet<>();
    /** No bed until this tick: we want to be out at dawn. */
    long stayUp;
    /** Failed jobs at a stonecutter, smithing or Chipped table since the start. */
    int benchFails;
    /** The way down into the last mine, from the top. */
    public List<Long> mine;
    public String mineDim = "";
    /** I woke up in the middle of my old mine: the way up is the one I came down by. */
    void crumbsOfMine() {
        if (crumbs.size() > 3 || mine == null || !dim.equals(mineDim)) return;
        int k = -1; double bd = 9;
        for (int i = 0; i < mine.size(); i++) { double d = P.dist(mine.get(i), me.x(), me.y(), me.z()); if (d <= bd) { bd = d; k = i; } }
        if (k > 3) { crumbs.clear(); crumbs.addAll(mine.subList(0, k + 1)); log("this is my old mine, " + k + " steps below the top"); }
    }
    /** Is there a way down already, close enough to use again? One hole in the ground is enough. */
    boolean mineNear(double r) { return mine != null && mine.size() > 1 && me.dimension().equals(mineDim) && Math.hypot(P.x(mine.get(0)) - me.x(), P.z(mine.get(0)) - me.z()) < r; }
    /** Every way down I dug or walked, oldest first: stairs do not go away because I mined somewhere else since. */
    record Way(String dim, List<Long> at) {}
    final List<Way> ways = new ArrayList<>();
    private void keepWay() {
        if (P.y(crumbs.get(0)) - P.y(crumbs.get(crumbs.size() - 1)) < 8) return;
        for (int i = 0; i < ways.size(); i++) { Way w = ways.get(i); if (!w.dim.equals(dim) || far(w.at.get(0), crumbs.get(0)) > 5) continue; if (P.y(w.at.get(w.at.size() - 1)) > P.y(crumbs.get(crumbs.size() - 1))) ways.set(i, new Way(dim, new ArrayList<>(crumbs))); return; }
        ways.add(new Way(dim, new ArrayList<>(crumbs)));
        while (ways.size() > 12) ways.remove(0);
    }
    /** The closest of my old ways that goes down at least this far, from up here. Not one that leads to where I died. */
    List<Long> wayDown(int toY, double r) {
        List<Long> best = null; double bd = r;
        for (Way w : ways) {
            long in = w.at.get(0), end = w.at.get(w.at.size() - 1);
            double d = Math.hypot(P.x(in) - me.x(), P.z(in) - me.z());
            if (d >= bd || !w.dim.equals(dim) || P.y(end) > toY || Math.abs(P.y(in) - me.y()) > 12 || grim(end) || w.at.stream().anyMatch(p -> zoned(p) || avoid.getOrDefault(p, 0L) > tick) || !match(end)) continue;
            bd = d; best = w.at;
        }
        return best;
    }
    private final Set<Long> steps = new HashSet<>(); private long stepsAt = -999; private String stepsDim = "";
    /** What my stairs and the way to my mines stand on: the only way in and out of everything down there, so nobody digs into it. */
    Set<Long> steps() {
        if (tick - stepsAt < 60 && tick >= stepsAt && stepsDim.equals(dim)) return steps;
        stepsAt = tick; stepsDim = dim; steps.clear();
        List<List<Long>> l = new ArrayList<>(); for (Way w : ways) if (w.dim.equals(dim)) l.add(w.at); if (mine != null && mineDim.equals(dim)) l.add(mine);
        for (List<Long> w : l) for (int i = 0; i + 1 < w.size(); i++) {
            long p = w.get(i), q = w.get(i + 1); int n = Math.max(Math.abs(P.x(p) - P.x(q)), Math.abs(P.z(p) - P.z(q)));
            if (n > 8) continue;
            for (int k = 0; k <= Math.max(1, n); k++) {
                double t = n == 0 ? k : (double) k / n; int x = (int) Math.round(P.x(p) + (P.x(q) - P.x(p)) * t), z = (int) Math.round(P.z(p) + (P.z(q) - P.z(p)) * t);
                // the floor under it as I remember it, not only as the line between two marks has it
                int y = (int) Math.round(P.y(p) + (P.y(q) - P.y(p)) * t);
                for (int h = 1; h >= -2; h--) if (mem.known(x, y + h, z) && mem.info(x, y + h, z).height <= 0 && mem.info(x, y + h - 1, z).height > 0) { steps.add(P.pack(x, y + h - 1, z)); break; }
            }
        }
        return steps;
    }
    /** Where the monsters stood that I backed off from, and when. */
    public double[] hot;
    /** The way I came when they drove me off: they stand there and look down it. For a while every other way in is the better one, a little digging included. */
    List<double[]> burntWay = List.of(); long burntTill;
    final Burrow burrow = new Burrow();
    /** The levels of my mines, laid out for good. */
    final List<Pit> pits = new ArrayList<>();
    /** The one for this depth that I can walk to and that still has rock in it, or null. */
    Pit pit(int depth, int[] f) {
        Pit best = null; double bd = 130;
        for (Pit p : pits) { double d = Math.hypot(p.x - f[0], p.z - f[2]); if (p.dim.equals(dim) && Math.abs(p.y - depth) <= 4 && d < bd && p.next() != 0) { bd = d; best = p; } }
        return best;
    }
    public String sees(int x, int y, int z) { return mem.info(x, y, z).id + (shut(P.pack(x, y, z)) ? " shut " : " ") + (avoid.getOrDefault(P.pack(x, y, z), 0L) > tick ? "avoided " : ""); }
    public String told() { return new ArrayList<>(nav.told).toString(); }
    /** What the player looked into while I only watched. */
    public void noteChest(long at, MenuView m) { if (m.pack) { chests.record(dim, Chests.PACK, Chests.WORN, m); return; } /* he opened his backpack while he looked at a chest */ long p = Chests.canonical(mem, at); if (mem.info(P.x(p), P.y(p), P.z(p)).is(Cells.CONTAINER)) chests.record(dim, p, mem.info(P.x(p), P.y(p), P.z(p)).id, m); }
    /** For the tests: what the mines look like. */
    public String mines() { return pits.toString(); }
    public boolean onLine() { int[] f = Nav.feet(me, mem); for (Pit p : pits) if (p.y == f[1]) return true; return false; }
    void lostWay(List<Long> way) { ways.removeIf(w -> w.at.get(0).equals(way.get(0))); }
    void keepMine() {
        if (crumbs.size() > 3) keepWay();
        if (crumbs.size() < 6 || P.y(crumbs.get(0)) - P.y(crumbs.get(crumbs.size() - 1)) < 6) return;
        if (mine != null && mineDim.equals(me.dimension()) && far(mine.get(0), crumbs.get(0)) > 12 && far(mine.get(0), home == null ? mine.get(0) : home.pos) < 150) return;
        mine = new ArrayList<>(crumbs); mineDim = me.dimension();
    }
    private final List<Long> route = new ArrayList<>(); private String routeDim = "";
    List<Long> route() { return routeDim.equals(dim) ? new ArrayList<>(route) : new ArrayList<>(); }
    /** The way I came since I left home or stepped out of the portal, without the detours: whoever goes back for my things takes it again. */
    private void mark() {
        if (!routeDim.equals(dim)) { route.clear(); routeDim = dim; }
        if (!me.onGround() && !me.inWater()) return;
        if (home != null && home.dim.equals(dim) && me.openSky() && Math.hypot(P.x(home.pos) - me.x(), P.z(home.pos) - me.z()) < 16) route.clear();
        long p = P.pack(P.floor(me.x()), me.footY(), P.floor(me.z()));
        if (route.isEmpty()) { route.add(p); return; }
        double last = far(route.get(route.size() - 1), p);
        if (last > 24) { route.clear(); route.add(p); return; }
        if (last < 3) return;
        for (int i = 0; i < route.size(); i++) if (far(route.get(i), p) < 2.5) { route.subList(i + 1, route.size()).clear(); return; }
        if (route.size() < 1200) route.add(p);
    }
    private void crumb() {
        if (!me.hasSky()) { crumbs.clear(); return; }
        if (!me.onGround()) return;
        long p = P.pack(P.floor(me.x()), me.footY(), P.floor(me.z()));
        if (me.openSky() && !inPit()) { crumbs.clear(); crumbs.add(p); return; }
        if (crumbs.isEmpty()) return;
        double last = far(crumbs.get(crumbs.size() - 1), p);
        if (last > 24) { crumbs.clear(); return; } // carried off somewhere
        if (last < 2) return;
        for (int i = 0; i < crumbs.size(); i++) if (far(crumbs.get(i), p) < 2) { crumbs.subList(i + 1, crumbs.size()).clear(); return; }
        if (last >= 3 && crumbs.size() < 3000) { crumbs.add(p); if (crumbs.size() % 5 == 0) keepMine(); }
    }
    private static double far(long a, long b) { return Math.sqrt(Math.pow(P.x(a) - P.x(b), 2) + Math.pow(P.y(a) - P.y(b), 2) + Math.pow(P.z(a) - P.z(b), 2)); }
    /** Deep down, with something to do up top: worth walking back along the tunnel. */
    boolean wayBack(Goal g) {
        if (tick < noClimb || crumbs.size() < 4 || !me.hasSky() || me.openSky() || P.y(crumbs.get(0)) - me.y() < 7 || hasTask("way_back")) return false;
        double[] c = g.mid();
        return c != null && (Double.isNaN(c[1]) ? Math.hypot(c[0] - me.x(), c[2] - me.z()) > 12 : c[1] > P.y(crumbs.get(0)) - 5);
    }
    public long skyPos = Long.MIN_VALUE;
    public void sky(long p) { skyPos = p; }
    public final Plan plan = new Plan();
    /** Where the portal stands in each dimension. */
    public final Map<String, Long> portals = new HashMap<>();
    /** Big rings that take me from one place to another. */
    public final Rift rift = new Rift(this);
    /** Set when the claim mod is there. */
    public Claims claims;
    void diary(String s) { link.diary(s); }
    final JobLog jobs = new JobLog(this);
    // --- land of others. Walking over it is fine, everything else is not ours to do
    /** Chunks the claim map shows as somebody else's, and those where the server took back what we did: chunk to name. */
    final Map<Long, String> foreign = new HashMap<>(), barred = new HashMap<>();
    private final Map<String, Map<Long, String>> barredIn = new HashMap<>();
    private final Set<String> told = new HashSet<>();
    private int lookX, lookZ;
    private long looked = -99999;
    /** Only on a server can land belong to somebody without the claim map saying so. */
    public boolean multiplayer;
    static long chunk(int x, int z) { return P.pack(x >> 4, 0, z >> 4); }
    boolean foreign(int x, int z) { return !(foreign.isEmpty() && barred.isEmpty()) && whose(x, z) != null; }
    boolean foreign(long p) { return !(foreign.isEmpty() && barred.isEmpty()) && whose(P.x(p), P.z(p)) != null; }
    /** The team whose land this is, or null when we may work here. */
    String whose(int x, int z) { long k = chunk(x, z); String t = foreign.get(k); return t != null || !multiplayer ? t : barred.get(k); }
    /**
     * What I built and live off comes before anything that lies about: the field with its water, and every machine with what belongs to it.
     * Nothing is taken from there for something else.
     */
    /** How much every block matters where it is, worked out afresh every second. */
    private Care care; private long careAt = -999; private String careDim = "";
    public Care care() { if (care == null || tick - careAt > 20 || tick < careAt || !careDim.equals(dim)) { care = Care.of(this); careAt = tick; careDim = dim; } return care; }
    /** More than a common stone is worth, whatever the reason. */
    boolean kept(int x, int y, int z) { return care().at(x, y, z, mem.info(x, y, z)) >= 300; }
    boolean kept(long p) { return kept(P.x(p), P.y(p), P.z(p)); }
    /** Comes from over there and from nowhere else: losing it means going again. */
    boolean recipesOnly(String id) { return id.equals("create:blaze_burner") || id.equals("minecraft:blaze_rod") || id.equals("minecraft:ancient_debris") || id.equals("minecraft:netherite_scrap"); }
    private static final java.util.regex.Pattern PLANTED = java.util.regex.Pattern.compile("minecraft:(sugar_cane|bamboo|cactus|kelp|kelp_plant|nether_wart|sweet_berry_bush|cocoa)");
    /** What grows in a farm within his walls: the machine reaps that. */
    boolean planted(int x, int y, int z) { return PLANTED.matcher(mem.info(x, y, z).id).matches() && site(P.pack(x, y, z)); }
    /** I stand in his building or right at it, and no big plan sends me out. */
    boolean athis() { if (plan.on || cannon == null || me == null || !dim.equals("minecraft:overworld")) return false; for (int[] q : cannon.sites()) if (me.x() >= q[0] - 24 && me.x() <= q[3] + 24 && me.z() >= q[2] - 24 && me.z() <= q[5] + 24) return true; return false; }
    /** Not now, or not ours. */
    boolean shut(long p) { return avoid.getOrDefault(p, 0L) > tick || planted(P.x(p), P.y(p), P.z(p)) || foreign(p) || zoned(p) || grim(p); }
    private void mention(String team) { if (told.add(dim + team)) { diary("claimed by " + team + ", going around"); log("claimed by " + team + ", going around"); } }
    /** What we did here was undone, or a door stayed shut: this land has an owner, whatever the map says. */
    void refused(int x, int z) {
        if (!multiplayer || claims != null && claims.peek(x >> 4, z >> 4) == Claims.Owner.UNKNOWN) return;
        long k = chunk(x, z);
        if (foreign.containsKey(k) || barred.containsKey(k) || claims != null && claims.peek(x >> 4, z >> 4) == Claims.Owner.OURS) return;
        // at home and around our own machines it is something else that takes blocks away
        if (nearHome(x, z, 32)) return;
        for (Stations.Built s : stations.built) if (s.dim.equals(dim) && Math.hypot(s.x - x, s.z - z) < 24) return;
        String t = claims == null ? "somebody" : claims.team(x >> 4, z >> 4);
        barred.put(k, t.isEmpty() ? "somebody" : t);
        event("protected", "the land at " + x + " " + z + " is protected");
        mention(barred.get(k));
        save();
    }
    private void borders() {
        if (claims == null || me.dead()) return;
        int cx = P.floor(me.x()) >> 4, cz = P.floor(me.z()) >> 4, v = claims.view();
        // like opening the claim map now and then on the way
        if (run == Run.RUNNING && tick - looked > 400 && (Math.max(Math.abs(cx - lookX), Math.abs(cz - lookZ)) >= 4 || tick - looked > 6000)) { looked = tick; lookX = cx; lookZ = cz; claims.look(); }
        for (int x = cx - v; x <= cx + v; x++) for (int z = cz - v; z <= cz + v; z++) {
            Claims.Owner o = claims.peek(x, z);
            long k = P.pack(x, 0, z);
            if (o == Claims.Owner.OTHER) { String t = claims.team(x, z); foreign.put(k, t); if (Math.max(Math.abs(x - cx), Math.abs(z - cz)) <= 2 && run == Run.RUNNING) mention(t); }
            else if (o != Claims.Owner.UNKNOWN) { foreign.remove(k); if (o == Claims.Owner.OURS) barred.remove(k); }
        }
    }
    /** The last word before the hands move: nothing on land of others, whatever job wants it. */
    private void respect(Out out) {
        // Carry On: crouching with an empty hand and a right click picks up the whole chest, the furnace or the cow
        if (out.useTap && out.sneak && bag.held().empty()) out.sneak = false;
        if (foreign.isEmpty() && barred.isEmpty() || !(out.attackHold || out.attackTap || out.useTap)) return;
        Avatar.Cross c = me.cross();
        if (c == null) return;
        if (!c.block()) {
            Sighting s = vision.sightings.get(c.entity());
            if (s != null && !s.hostile && foreign(P.floor(s.x), P.floor(s.z)) && !s.type.equals("corpse:corpse")) { out.attackTap = false; out.useTap = false; }
            return;
        }
        int[] d = Avatar.FACE[c.face()];
        if (foreign(c.x(), c.z())) { out.attackHold = false; if (!mem.info(c.x(), c.y(), c.z()).is(Cells.DOOR)) out.useTap = false; }
        else if (foreign(c.x() + d[0], c.z() + d[2]) && (bag.held().isBlock || bag.held().id.endsWith("bucket"))) out.useTap = false;
    }
    public long tick = 1000;
    double heading;
    /** Game time of the last look after the field: wheat grows on while the game is closed for the bot, so its own clock will not do. */
    long reapedAt = -100000;
    final List<int[]> dryWater = new ArrayList<>(), lowGround = new ArrayList<>();
    final LongOpenHashSet been = new LongOpenHashSet();
    /** Where we died and left our things, newest last. */
    public static final class Grave { /** What I had on me there. */ public Map<String, Integer> holds = Map.of(); public final long at; final String dim; final boolean worth; int tries, goes; boolean moved; public double value = -1; String by = ""; List<Long> route = List.of(); public long when = -1000000; public Grave(long at, String dim, boolean worth, int tries) { this.at = at; this.dim = dim; this.worth = worth; this.tries = tries; } }
    public final List<Grave> graves = new ArrayList<>();
    /** Where I died, the best trip first: what lies there against how far it is. The newest body is often the one with a stone pickaxe on it. */
    List<Grave> byWorth() {
        List<Grave> l = new ArrayList<>(graves); Collections.reverse(l);
        Map<Grave, Double> s = new IdentityHashMap<>();
        for (Grave g : l) s.put(g, (g.value >= 0 ? g.value + 0.5 : g.worth ? 30 : 0.5) / (60 + P.dist(g.at, me.x(), me.y(), me.z())) / (1 + g.goes));
        l.sort((p, q) -> Double.compare(s.get(q), s.get(p)));
        return l;
    }
    /** What dying now would cost me: a diamond pickaxe weighs as much as two iron ones, sticks and stones nothing. */
    double carried() { double v = 0; for (ItemView i : me.bag()) if (!i.empty()) { double p = Haul.price(i) - 50; if (p > 0) v += p * p / 100; } return v; }
    private double lastCarried;
    private Map<String, Integer> lastBag = new HashMap<>();
    /** How many of these lie with my bodies, those I would still go back to. */
    public int onBodies(String id) { int n = 0; for (Grave g : graves) if (!g.moved && g.goes < 3) n += g.holds.getOrDefault(id, 0); return n; }
    /** Into bad ground for my own things: well dressed always, and with sword and shield twice, for a whole set of iron is worth more than a morning in the mine. */
    boolean dares(Grave g) { return me.armor() >= 10 || g != null && g.worth && g.goes < 3 && armed() && threats.shielded() && me.health() >= 16; }
    /** Killed by something not long ago and still with nothing on: no caves now, only my own tunnels with the end shut behind me. */
    boolean bare() { return me.armor() < 2 && !threats.shielded() && recentDeaths() > 0; }
    int recentDeaths() { long now = me.gameTime(); fell.removeIf(t -> now - t > 48000 || t > now + 100); return fell.size(); }
    /** Dead again within a minute of waking up, so many times running. */
    private int siege; private long wokeAt = -9999;
    private final Map<String, List<Long>> killers = new HashMap<>();
    /** It has killed me twice of late and I am no better dressed than before: that one is given a wide berth. */
    boolean feared(String type) { List<Long> l = killers.get(type); return l != null && l.size() >= 2 && me.armor() < 10; }
    /** Game time of every death that was not meant. */
    private final List<Long> fell = new ArrayList<>();
    /** How often I died round there within two days, whatever the depth: mostly the same cave full of them, seen from another side. */
    int deadly(long p) { long now = me.gameTime(); int n = 0; for (Zone q : deaths) if (q.until > now && q.dim.equals(dim) && Math.hypot(q.x - P.x(p), q.z - P.z(p)) < 42) n++; return n; }
    /** Somebody keeps this animal: it stands on our land, at the old base, or behind a fence. Those are for breeding, never for the pot. */
    boolean kept(Sighting s) {
        int x = P.floor(s.x), y = P.floor(s.y + 0.2), z = P.floor(s.z);
        if (dim.equals("minecraft:overworld") && Unbuild.inside(this, s.x, s.z) || claims != null && claims.owner(x >> 4, z >> 4) == Claims.Owner.OURS) return true;
        int n = 0;
        for (int[] d : Avatar.FACE) if (d[1] == 0) for (int k = 1; k <= 12; k++) { String id = Names.path(mem.info(x + d[0] * k, y, z + d[2] * k).id); if (id.endsWith("_fence") || id.endsWith("_fence_gate") || id.endsWith("_wall")) { n++; break; } if (mem.info(x + d[0] * k, y, z + d[2] * k).is(Cells.FULL)) break; }
        return n >= 3;
    }
    /** Down there I died twice of late and I wear next to nothing: no furnace, no ore and no chest is worth going back in like that. What stands on the surface does not count. */
    boolean grim(long p) {
        if (deaths.size() < 2 || me.armor() >= 10) return false;
        int x = P.x(p), y = P.y(p), z = P.z(p), n = 0;
        int up = home != null && home.dim.equals(dim) ? P.y(home.pos) : 63, h = chart.height(x, z); if (h != Integer.MIN_VALUE) up = h;
        if (me.hasSky() && up - y < 9) return false;
        long now = me.gameTime();
        for (Zone q : deaths) if (q.until - 24000 > now && q.dim.equals(dim) && Math.abs(q.y - y) < 24 && Math.hypot(q.x - x, q.z - z) < 28) n++;
        return n >= 2;
    }
    /** Not worth another walk: there is ore and there are caves elsewhere. The ground at my own door does not count, there is no way round that. */
    boolean cursed(long p) { return deaths.size() >= 3 && deadly(p) >= 3 && !(home != null && home.dim.equals(dim) && Math.hypot(P.x(home.pos) - P.x(p), P.z(home.pos) - P.z(p)) < 45); }
    /** Died there, went back for my things and died there again: what lies there stays there, whatever I wear. The third body would only be one more. */
    boolean trap(long p) {
        if (home != null && home.dim.equals(dim) && Math.hypot(P.x(home.pos) - P.x(p), P.z(home.pos) - P.z(p)) < 24) return false;
        long now = me.gameTime(); int n = 0;
        for (Grave g : graves) if (!g.moved && g.dim.equals(dim) && now - g.when < 72000 && Math.hypot(P.x(g.at) - P.x(p), P.z(g.at) - P.z(p)) < 32 && Math.abs(P.y(g.at) - P.y(p)) < 32) n++;
        return n >= 2;
    }
    /** A place that killed me asks for better clothes than I wore then, more so each time. Going back the same way ends the same way. */
    public boolean match(long p) {
        if (trap(p)) return false;
        long now = me.gameTime(); int n = 0;
        // the one that has killed me twice lives there: not before I wear something, or it has had time to go away
        for (Grave g : graves) if (!g.by.isEmpty() && g.dim.equals(dim) && now - g.when < 24000 && P.dist(g.at, P.x(p), P.y(p), P.z(p)) < 30 && feared(g.by)) return false;
        if (cursed(p) && (deadly(p) >= 5 || me.armor() < 15)) return false;
        int old = 0; for (Grave g : graves) if (g.dim.equals(dim) && P.dist(g.at, P.x(p), P.y(p), P.z(p)) < 30) { if (now - g.when < 48000) n++; else old++; }
        n += old / 3;
        // killed twice within a day, wherever it was: first something to wear, then the old things
        if (recentDeaths() >= 2 && !(armed() && (me.armor() >= 8 || me.armor() >= 2 && threats.shielded()))) return false;
        int m = 0;
        for (Zone q : deaths) if (q.dim.equals(dim) && q.until > now && P.dist(p, q.x, q.y, q.z) < 30) m++;
        n = Math.max(n, m);
        return n < 2 || armed() && me.armor() >= Math.min(15, 4 * n) && me.health() >= 14;
    }
    /** Ground that killed me: kept away from by every job. A flooded place for good, any other for two days once it has happened twice. */
    public record Zone(int x, int y, int z, String dim, boolean water, long until) {
        boolean has(int a, int b, int c) {
            if (water) return b <= y && (long) (a - x) * (a - x) + (long) (c - z) * (c - z) <= 18 * 18;
            return P.dist(P.pack(x, y, z), a, b, c) <= 10;
        }
    }
    public final List<Zone> zones = new ArrayList<>();
    /** Every death that was not by water: place, dimension, game time. */
    private final List<Zone> deaths = new ArrayList<>();
    public boolean zoned(int x, int y, int z) {
        for (Zone q : zones) if (q.dim.equals(dim) && q.has(x, y, z) && q.until > me.gameTime()) return true;
        return false;
    }
    boolean zoned(long p) { return !zones.isEmpty() && zoned(P.x(p), P.y(p), P.z(p)); }
    /** The zones that count now, for the path search. */
    List<Zone> live() { List<Zone> l = new ArrayList<>(); for (Zone q : zones) if (q.dim.equals(dim) && q.until > me.gameTime()) l.add(q); return l; }
    /** @param y the place itself; a zone of water reaches from the bottom of the world to twenty above it, near home only just over it */
    void drownedAt(int x, int y, int z) {
        boolean close = home != null && home.dim.equals(dim) && Math.hypot(P.x(home.pos) - x, P.z(home.pos) - z) < 18 + cfg.homeRadius;
        int top = close ? Math.min(y + 3, P.y(home.pos) - 2) : y + 20;
        zones.removeIf(q -> q.water && q.dim.equals(dim) && Math.hypot(q.x - x, q.z - z) < 4);
        zones.add(new Zone(x, top, z, dim, true, Long.MAX_VALUE));
        while (zones.size() > 60) zones.remove(0);
        caves.keySet().removeIf(this::zoned);
        if (mine != null && mineDim.equals(dim) && mine.stream().anyMatch(this::zoned)) mine = null;
        log("keeping away from " + x + " " + z + " below y " + top + ", 18 blocks round: people drown there");
    }
    private final List<long[]> hotSpots = new ArrayList<>();
    /** Lava came in here. The third time within a few steps the rock is full of it: not one more block out of it, there is other rock. */
    void lavaNear(int x, int y, int z) {
        long now = me.gameTime();
        hotSpots.removeIf(q -> now - q[1] > 24000 || q[1] > now);
        hotSpots.add(new long[] {P.pack(x, y, z), now, dim.hashCode()});
        int n = 0; for (long[] q : hotSpots) if (q[2] == dim.hashCode() && P.dist(q[0], x, y, z) < 9) n++;
        if (n < 3 || zoned(x, y, z)) return;
        zones.add(new Zone(x, y, z, dim, false, now + 240000));
        event("note", "lava behind every other block round " + x + " " + y + " " + z + ": I go on somewhere else");
        if (mine != null && mineDim.equals(dim) && mine.stream().anyMatch(this::zoned)) mine = null;
        ways.removeIf(w -> w.dim.equals(dim) && w.at.stream().anyMatch(this::zoned));
        nav.stop();
    }
    private void killedAt(int x, int y, int z) {
        long now = me.gameTime();
        if (lavaDeath) {
            // died of lava within a few steps of where that happened before: for good, and what lies there stays there
            boolean again = false; for (Zone q : zones) again |= !q.water && q.dim.equals(dim) && P.dist(P.pack(q.x, q.y, q.z), x, y, z) < 20;
            zones.add(new Zone(x, y, z, dim, false, Long.MAX_VALUE));
            if (again) {
                for (int[] o : new int[][] {{9, 0}, {-9, 0}, {0, 9}, {0, -9}}) zones.add(new Zone(x + o[0], y, z + o[1], dim, false, Long.MAX_VALUE));
                graves.removeIf(g -> g.dim.equals(dim) && P.dist(g.at, x, y, z) < 14); fetching = false; worth = false;
                log("lava killed me here twice: never again round " + x + " " + y + " " + z);
            }
            ways.removeIf(w -> w.dim.equals(dim) && w.at.stream().anyMatch(this::zoned));
            if (mine != null && mineDim.equals(dim) && mine.stream().anyMatch(this::zoned)) mine = null;
        }
        deaths.removeIf(q -> q.until < now);
        boolean twice = false; int often = 0;
        for (Zone q : deaths) if (q.dim.equals(dim) && P.dist(P.pack(q.x, q.y, q.z), x, y, z) < 17) { twice = true; often++; }
        deaths.add(new Zone(x, y, z, dim, false, now + 48000));
        long at = P.pack(x, y, z);
        if (cursed(at)) { log("died " + deadly(at) + " times round " + x + " " + z + ": I look for ore somewhere else"); if (mine != null && mineDim.equals(dim) && mine.stream().anyMatch(this::cursed)) mine = null; ways.removeIf(w -> w.dim.equals(dim) && w.at.stream().anyMatch(this::cursed)); }
        if (mine != null && mineDim.equals(dim) && grim(mine.get(mine.size() - 1))) mine = null;
        if (twice && !nearHome(x, z) || often >= 2 && home != null && Math.hypot(P.x(home.pos()) - x, P.z(home.pos()) - z) > 20) zones.add(new Zone(x, y, z, dim, false, now + 48000));
    }
    private static JsonArray zonesJson(List<Zone> l) { JsonArray w = new JsonArray(); for (Zone z : l) { JsonObject q = new JsonObject(); q.addProperty("x", z.x); q.addProperty("y", z.y); q.addProperty("z", z.z); q.addProperty("dimension", z.dim); q.addProperty("water", z.water); q.addProperty("until", z.until); w.add(q); } return w; }
    private static void readZones(JsonObject o, String key, List<Zone> to) { if (o.has(key)) for (JsonElement e : o.getAsJsonArray(key)) { JsonObject q = e.getAsJsonObject(); to.add(new Zone(q.get("x").getAsInt(), q.get("y").getAsInt(), q.get("z").getAsInt(), q.get("dimension").getAsString(), q.get("water").getAsBoolean(), q.get("until").getAsLong())); } }
    /** Where we walked in the last ten minutes: x, z, tick. */
    final ArrayDeque<int[]> trail = new ArrayDeque<>();
    /** Places we chose to go and look, the last few: x, z, tick. */
    final ArrayDeque<int[]> picks = new ArrayDeque<>();
    private void tread() {
        int x = P.floor(me.x()), z = P.floor(me.z());
        while (!trail.isEmpty() && tick - trail.peek()[2] > 12000) trail.poll();
        int[] l = trail.peekLast();
        if (l == null || Math.hypot(l[0] - x, l[1] - z) >= 8) trail.add(new int[] {x, z, (int) tick});
    }
    /** Something useful came in between: the jobs that are waiting get that much more time. */
    void grant(int ticks) { for (Task t : stack) if (t.deadline != Long.MAX_VALUE) t.deadline += ticks; }
    long anyWood, noShort;
    /** The cell over the water in the middle of our wheat field, and when it was last looked after. */
    public long farm = Long.MIN_VALUE, farmed;
    /** How many blocks of its ground have to be changed for earth. */
    int farmEarth;
    long noField = -1, noFish = -1;
    public String farmDim = "";
    /** The bed that is set as the place to wake up. */
    long bedAt = Long.MIN_VALUE, bedAtRoom, cleanAt;
    public final Worth worths = new Worth(this);
    /** What I carry and what lies in the chests at home: things that cost no journey. */
    Map<String, Integer> atHand() {
        Map<String, Integer> m = new TreeMap<>(owned(false));
        if (home != null) for (var r : chests.all.values()) if (r.dim.equals(dim) && far(r.pos, home.pos()) < 40 && !chests.closed.test(r) && !chests.buried.test(r)) r.items.forEach((k, v) -> m.merge(k, v, Integer::sum));
        return m;
    }
    /** Where the time goes: ticks by kind of work. Told once a day, so that nobody has to guess. */
    private final Map<String, Integer> spent = new TreeMap<>();
    private int spentAll;
    private long beatAt; private double beat = 50;
    /** Milliseconds from one tick to the next, smoothed: 50 in a world that runs as usual. */
    double pace() { return beat; }
    void beat() { long t = System.nanoTime(); if (beatAt != 0) { double ms = (t - beatAt) / 1e6; if (ms < 400) beat += (Math.min(ms, 60) - beat) * 0.02; } beatAt = t; }
    private double paceX, paceZ, paceFar;
    private int paceThink, paceAll, paceRun, paceSlow, paceOdd, paceStill;
    public boolean goes, runs;
    private void clock() {
        if (run != Run.RUNNING) return;
        String k;
        if (me.sleeping()) k = "sleeping";
        else if (me.menu() != null) k = "in chests and machines";
        else if (hands.busy()) k = "digging";
        else if (nav.state == Nav.State.MOVING) {
            String t = "";
            for (Task q : stack) if (Set.of("withdraw", "fetch", "deposit", "haul", "way_back", "way_down", "go_home", "visit", "gather", "explore", "hunt", "forage", "recover_items", "loot").contains(q.name)) { t = q.name; break; }
            k = Set.of("withdraw", "fetch", "deposit", "haul", "go_home", "visit").contains(t) ? "walking to chests" : Set.of("way_back", "way_down").contains(t) ? "walking in and out of the mine" : t.isEmpty() ? "walking, other" : t.equals("recover_items") ? "walking to my body" : "walking to look for things";
        }
        else if (threats.nearest() < 8) k = "fighting";
        else k = "standing at " + (stack.isEmpty() ? "nothing" : stack.peek().name);
        spent.merge(k, 1, Integer::sum);
        if (k.startsWith("walking")) {
            double d = Math.hypot(me.x() - paceX, me.z() - paceZ);
            if (d < 2) paceFar += d;
            paceAll++; if (!goes) { paceStill++; if (nav.thinking()) paceThink++; } else if (runs) paceRun++;
            if (goes && nav.at < nav.path.size() && nav.path.get(nav.at).kind != PathSearch.Kind.WALK) paceOdd++;
            if (goes && !runs && nav.at < nav.path.size() && nav.path.get(nav.at).kind == PathSearch.Kind.WALK) paceSlow++;
        }
        paceX = me.x(); paceZ = me.z();
        if (++spentAll < 24000) return;
        StringJoiner j = new StringJoiner(", ");
        spent.entrySet().stream().sorted((a, c) -> c.getValue() - a.getValue()).forEach(e -> { int p = Math.round(e.getValue() * 100f / spentAll); if (p > 0) j.add(p + "% " + e.getKey()); });
        if (paceAll > 0) j.add(String.format(java.util.Locale.ROOT, "on foot %.1f blocks a second, %d%% running, %d%% slow on level ground, %d%% steps, %d%% standing (%d%% thinking)", paceFar / paceAll * 20, paceRun * 100 / paceAll, paceSlow * 100 / paceAll, paceOdd * 100 / paceAll, paceStill * 100 / paceAll, paceThink * 100 / paceAll)); paceThink = 0;
        paceFar = 0; paceAll = paceRun = paceSlow = paceOdd = paceStill = 0;
        event("time_use", j.toString());
        diary("Last day: " + j);
        spent.clear(); spentAll = 0;
    }
    /** Chests I could not get to just now: what is in them does not count until then. */
    final Map<Long, Long> chestOff = new HashMap<>();
    int unworn; long packAt, /** When I last looked into my backpack. */ packSeen = -100000; /** Tries at the cutter in the backpack that brought nothing, one after the other. */ int cutFails; /** The same for the crafting table in it. */ int gridFails;
    /** I was there and did not get it open. The next time it is left alone for longer, or I walk there for nothing every few minutes. */
    void missed(long box) {
        chestOff.put(box, tick + 4000);
        if (box == Chests.PACK) return;
        Chests.Rec r = chests.get(me.dimension(), box);
        // his store is never written off: something stood in the way, in a few seconds I try again
        if (r != null && Chests.terminal(r)) { chestOff.put(box, tick + 160); log("I do not get at the terminal at " + P.str(box) + " just now, once more in a moment"); return; }
        if (r != null) { r.missed++; r.missAt = me.gameTime(); chests.dirty = true; log("no way into the chest at " + P.str(box) + ", time " + r.missed + ": leaving it alone for a good while"); }
    }
    /** I slept in another bed and took it along: the one at home has to be clicked once more. */
    boolean bedStale;
    long bedFail;
    /** A bed in the bag, one standing near, or mine at home when that is not far. */
    /** With others on the server one sleeper does not end the night. */
    boolean maySleep() { return !multiplayer || cfg.serverSleep; }
    boolean bedNear() {
        if (tick < bedFail || tick < stayUp || !maySleep()) return false;
        if (bag.count(q -> q.id.endsWith("_bed")) > 0 || Tasks.station(this, Cells.BED, 48) != Long.MIN_VALUE) return true;
        return bedHere() && home != null && home.dim().equals(me.dimension()) && P.dist(bedAt, me.x(), me.y(), me.z()) < 110;
    }
    /** A bed counts only where I live now. The one at the old place wakes me up at the other end of the map. */
    /** For trying things out. */
    public void bedIs(long p) { bedAt = p; bedStale = false; }
    boolean bedHere() { return bedAt != Long.MIN_VALUE && (home == null || far(bedAt, home.pos()) < 48); }
    /** Starting afresh: the one time a long drop is what we want. */
    boolean leap;
    long freshStart = -99999;
    /** One life only. */
    public boolean hardcore;
    /** Blocks I dug away in the last seconds, and the holes that had to be shut again because water or lava came in. */
    final Map<Long, Long> opened = new LinkedHashMap<>();
    /** The walls of the safe room at the portal, as far as they stand. */
    final Set<Long> walling = new HashSet<>();
    /** Blocks I stood on with nothing or lava below: not to be dug away under me, until that tick. The way has to go round them. */
    final Map<Long, Long> brink = new HashMap<>();
    public final Set<Long> leaks = new HashSet<>();
    /** Where this shaft is under water: x, highest y I came up to, z. Null when all is well. */
    int[] flooded;
    private final ArrayDeque<int[]> rises = new ArrayDeque<>();
    private int headDown;
    /** The same block dug out again and again, and put back in between. */
    final Map<Long, int[]> churn = new HashMap<>();
    void churned(long p) {
        if (churn.size() > 200) churn.clear();
        int[] c = churn.get(p);
        if (c == null || tick - c[1] > 1200) churn.put(p, c = new int[] {0, (int) tick});
        if (++c[0] >= 3 && wetAround(p) && me.hasSky() && !me.openSky()) { flooded = new int[] {P.x(p), Math.max(P.y(p), P.floor(me.y())), P.z(p)}; c[0] = 0; }
    }
    private boolean wetAround(long p) { if (me.inWater()) return true; for (int[] d : Avatar.FACE) if (mem.info(P.x(p) + d[0], P.y(p) + d[1], P.z(p) + d[2]).is(Cells.WATER)) return true; return false; }
    /** Three times up for air in the same shaft within a minute: that one is flooded. */
    private void floods() {
        if (me.eyesInWater()) { headDown++; return; }
        if (headDown >= 25 && me.hasSky() && !me.openSky()) {
            int x = P.floor(me.x()), y = P.floor(me.y()), z = P.floor(me.z());
            rises.removeIf(r -> tick - r[3] > 1200);
            rises.add(new int[] {x, y, z, (int) tick});
            int n = 0, top = y;
            for (int[] r : rises) if (Math.hypot(r[0] - x, r[2] - z) <= 12 && Math.abs(r[1] - y) <= 12) { n++; top = Math.max(top, r[1]); }
            if (n >= 3) { flooded = new int[] {x, top, z}; rises.clear(); }
        }
        headDown = 0;
    }
    long leakTick = -99999, foeTick = -99999;
    /** Last time the air ran short, and where. */
    long gaspTick = -99999;
    final Map<Long, Integer> gasps = new HashMap<>();
    /** The crafting table I put down out here and still have to take along, and when it was last used. */
    long leftTable = Long.MIN_VALUE, leftTableAt;
    /** Where I threw rubbish away last: that is not picked up again. */
    long litterAt = Long.MIN_VALUE, litterTick;
    /** Where I last stood, and the edges I went over to my death, by world: nobody walks along there twice. */
    private long stoodAt = Long.MIN_VALUE;
    final Map<Long, String> slips = new LinkedHashMap<>();
    /** Ore that was dug out of the way and may still lie there. */
    long oreGone = Long.MIN_VALUE;
    /** No cooking until then: it did not work here. */
    long noCook;
    private double scanX, scanZ;
    private long scanTick = Long.MIN_VALUE;
    boolean neverScanned() { return scanTick == Long.MIN_VALUE; }
    void scanned() { scanX = me.x(); scanZ = me.z(); scanTick = tick; }
    /** Standing still to look round is only worth it some way on from the last time, and where the ground or trees hide things. On open ground the view on the way is enough. */
    boolean worthScan(boolean first) {
        if (first && scanTick == Long.MIN_VALUE) return true;
        if (scanTick != Long.MIN_VALUE && Math.hypot(me.x() - scanX, me.z() - scanZ) < 48) return false;
        int hid = 0, eye = P.floor(me.eyeY());
        for (int k = 0; k < 16; k++) {
            double c = Math.cos(k * Math.PI / 8), s = Math.sin(k * Math.PI / 8);
            boolean wall = false;
            for (int d = 4; d <= 24 && !wall; d += 2) { int x = P.floor(me.x() + c * d), z = P.floor(me.z() + s * d); for (int dy = 0; dy <= 6 && !wall; dy += 2) wall = mem.info(x, eye + dy, z).height > 0 && mem.known(x, eye + dy, z); }
            if (wall) hid++;
        }
        return hid >= 4;
    }
    /** Cave mouths seen on the way: place to when it may be tried (again). */
    final Map<Long, Long> caves = new LinkedHashMap<>();
    /** Mouth to the dark behind it. */
    final Map<Long, Long> caveDark = new HashMap<>();
    private volatile List<int[]> mouths;
    private boolean peering;
    private double mouthX = 1e9, mouthZ;
    private void caves() {
        List<int[]> l = mouths;
        if (l != null) { mouths = null; peering = false; }
        // black spots, seen in daylight from outside: walk up to where I can stand in front of them
        if (!vision.gloom.isEmpty()) {
            if (me.openSky() && me.hasSky() && me.dayTime() < 12000 && !me.raining()) {
                Map<Long, int[]> heaps = new HashMap<>();
                for (long p : vision.gloom) { int[] h = heaps.computeIfAbsent(P.pack(P.x(p) >> 3, P.y(p) >> 3, P.z(p) >> 3), k -> new int[4]); h[0]++; h[1] += P.x(p); h[2] += P.y(p); h[3] += P.z(p); }
                l = l == null ? new ArrayList<>() : new ArrayList<>(l);
                for (int[] h : heaps.values()) {
                    if (h[0] < 5) continue;
                    int x = Math.floorDiv(h[1], h[0]), y = Math.floorDiv(h[2], h[0]), z = Math.floorDiv(h[3], h[0]);
                    int[] at = null;
                    double bd = 11;
                    for (int dx = -9; dx <= 9; dx++) for (int dz = -9; dz <= 9; dz++) for (int dy = 4; dy >= -5; dy--) { double d = Math.sqrt(dx * dx + dy * dy * 2 + dz * dz); if (d < bd && mem.known(x + dx, y + dy, z + dz) && mem.known(x + dx, y + dy - 1, z + dz) && !Double.isNaN(PathSearch.floorY(mem, x + dx, y + dy, z + dz)) && !PathSearch.wet(mem.info(x + dx, y + dy, z + dz))) { bd = d; at = new int[] {x + dx, y + dy, z + dz}; } }
                    if (at != null) l.add(new int[] {at[0], at[1], at[2], x, y, z});
                }
            }
            vision.gloom.clear();
        }
        if (l != null) {
            for (int[] q : l) {
                boolean had = false;
                for (long p : caves.keySet()) had |= P.dist(p, q[0], q[1], q[2]) < 16;
                // our own diggings are no caves
                for (long p : crumbs) had |= P.dist(p, q[0], q[1], q[2]) < 8;
                if (mine != null && mineDim.equals(dim)) for (long p : mine) had |= P.dist(p, q[0], q[1], q[2]) < 8;
                if (had || foreign(q[0], q[2]) || caves.size() > 200 || zoned(q[0], q[1], q[2]) || flooded(P.pack(q[0], q[1], q[2]))) continue;
                caves.put(P.pack(q[0], q[1], q[2]), 0L);
                if (q.length > 3) caveDark.put(P.pack(q[0], q[1], q[2]), P.pack(q[3], q[4], q[5]));
                event("found_cave", "a way into the rock at " + q[0] + " " + q[1] + " " + q[2]);
            }
        }
        if (peering || !me.openSky() || !me.hasSky() || !me.dimension().equals("minecraft:overworld") || Math.hypot(me.x() - mouthX, me.z() - mouthZ) < 10) return;
        mouthX = me.x(); mouthZ = me.z(); peering = true;
        Remembered snap = mem.snapshot();
        int x = P.floor(me.x()), y = P.floor(me.y()), z = P.floor(me.z());
        pool.execute(() -> { try { mouths = Frontier.entrances(snap, x, y, z, 36); } catch (Throwable t) { mouths = List.of(); } });
    }
    /** The way in is water, as far as I have seen it: that is a lake, not a cave. */
    boolean flooded(long p) {
        int x = P.x(p), y = P.y(p), z = P.z(p), wet = 0, dry = 0;
        Long in = caveDark.get(p);
        for (int k = 0; k < (in == null ? 1 : 2); k++) {
            if (k == 1) { x = P.x(in); y = P.y(in); z = P.z(in); }
            for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) for (int dy = 1; dy >= -5; dy--) {
                Cells.Info i = mem.info(x + dx, y + dy, z + dz);
                if (!mem.known(x + dx, y + dy, z + dz)) continue;
                if (PathSearch.wet(i)) { if (!PathSearch.wet(mem.info(x + dx, y + dy + 1, z + dz))) wet++; }
                else if (i.height <= 0 && !Double.isNaN(PathSearch.floorY(mem, x + dx, y + dy, z + dz))) dry++;
            }
        }
        return wet >= 6 && wet * 2 > dry;
    }
    /** The nearest cave worth going to, or MIN_VALUE. */
    long cave(double r) {
        long best = Long.MIN_VALUE;
        for (var e : caves.entrySet()) { double d = P.dist(e.getKey(), me.x(), me.y(), me.z()); if (e.getValue() <= tick && d < r && !foreign(e.getKey()) && !zoned(e.getKey()) && !flooded(e.getKey())) { r = d; best = e.getKey(); } }
        return best;
    }
    /** Where animals worth hunting were seen, one spot for every 24 blocks or so, and when. */
    /** How often a whole round of hunting found nothing alive, and when I may walk off for good again. */
    int barrenLand; long trekAt;
    final Map<Long, Long> herds = new HashMap<>();
    private int puzzles; private long puzzledAt = -99999;
    /** What I know of the place where nothing worked, put on file for whoever looks into it: the last six of them. */
    int puzzle(String why) {
        Path f = link.folder();
        if (f == null || store == null || !why.equals("asked for") && tick - puzzledAt < 2400) return 0;
        puzzledAt = tick; Path d = f.resolve("map").resolve(String.valueOf(puzzles++ % 6));
        String t = why + "\n" + me.dimension() + " " + P.floor(me.x()) + " " + me.footY() + " " + P.floor(me.z()) + "\nblocks " + bag.countBuilding() + ", think " + nav.goal() + "\n" + status() + "\n" + String.join("\n", nav.told) + "\n";
        io.execute(() -> { try { java.nio.file.Files.createDirectories(d); java.nio.file.Files.writeString(d.resolve("about.txt"), t.replaceAll("snap=.*?[,\\]]", "")); } catch (java.io.IOException ignored) { } });
        return store.copy(d, me.x(), me.z());
    }
    /** Where I stood when I saw monsters that live in one place only, by kind: the closest I have been to them. Survives a restart. */
    private void lairs() {
        if (!me.onGround()) return;
        for (Sighting s : vision.sightings.values()) {
            if (s.item || s.heard || !Set.of("blaze", "shulker", "evoker", "guardian").contains(Names.path(s.type)) || tick - s.seenTick > 20) continue;
            double d = s.dist(me.x(), me.y(), me.z()); String k = "lair " + Names.path(s.type);
            Double was = lair.get(k);
            if (was == null || d < was || !portals.containsKey(k)) { lair.put(k, d); portals.put(k, P.pack(P.floor(me.x()), me.footY(), P.floor(me.z()))); log("they live here: " + Names.path(s.type) + " " + Math.round(d) + " blocks off"); }
        }
    }
    /** Where I stood in the fortress already: the next search goes on from there. */
    final List<double[]> fortSeen = new ArrayList<>();
    /** Been to where they live and met none: not back there before this. */
    long lairNext;
    /** Something with a body stands or lies in that cell: no block goes in there. */
    Sighting occupied(int x, int y, int z) {
        for (Sighting s : vision.sightings.values()) {
            if (s.item || s.arrow || s.heard || tick - s.seenTick > (s.moving || s.hostile ? 30 : 600)) continue;
            double w = s.width / 2;
            if (s.x + w > x + 0.02 && s.x - w < x + 0.98 && s.z + w > z + 0.02 && s.z - w < z + 0.98 && s.y + s.height > y + 0.02 && s.y < y + 0.98) return s;
        }
        return null;
    }
    private final Map<String, Double> lair = new HashMap<>();
    long lair(String kind) { return portals.getOrDefault("lair " + kind, Long.MIN_VALUE); }
    private void herds() {
        for (Sighting s : vision.sightings.values()) if (s.animal && !s.baby && !s.named && !s.tame && !kept(s) && !s.heard && Tasks.Hunt.GAME.contains(Names.path(s.type)) && !(cfg.spareHomeAnimals && nearHome(P.floor(s.x), P.floor(s.z))))
            herds.put(P.pack(Math.floorDiv(P.floor(s.x), 24) * 24 + 12, 0, Math.floorDiv(P.floor(s.z), 24) * 24 + 12), tick);
        herds.values().removeIf(t -> tick - t > 48000);
    }
    void pick(int x, int z) { picks.add(new int[] {x, z, (int) tick}); while (picks.size() > 8) picks.poll(); }
    /** How unwelcome a place is for looking round, because we have just been there. */
    static double stale(Collection<int[]> trail, Collection<int[]> picks, int x, int z, long now) {
        double c = 0;
        for (int[] t : trail) { double d = Math.hypot(t[0] - x, t[1] - z); if (d < 20) c = Math.max(c, 30 * (1 - (now - t[2]) / 14000.0) * (1 - d / 28)); }
        for (int[] t : picks) if (now - t[2] < 12000 && Math.hypot(t[0] - x, t[1] - z) < 8) return 1000;
        return c;
    }
    final Map<Long, Long> avoid = new HashMap<>();
    /** When the castle's land was last more than I may claim. */ long partClaim; /** What was tried against ice, for each cell of water. */ final Map<Long, Integer> frost = new HashMap<>(); /** The bed I put down on the way. */ long campBed = Long.MIN_VALUE;
    final List<Long> freshSeen = new ArrayList<>();
    /** Blocks placed only to stand on, in order. */
    /** A block of his building: it stays, whatever I am after. My own steps, a table I put down, snow and what has no body may go, and what he himself told me to dig. */
    boolean sited(int x, int y, int z) {
        if (cannon == null || !dim.equals("minecraft:overworld")) return false;
        boolean in = false; for (int[] q : cannon.sites()) in |= x >= q[0] && x <= q[3] && y >= q[1] && y <= q[4] && z >= q[2] && z <= q[5];
        if (!in || scaffold.contains(P.pack(x, y, z)) || tick - laid.getOrDefault(P.pack(x, y, z), -99999L) < 6000) return false;
        Cells.Info i = mem.info(x, y, z); if (planted(x, y, z)) return stack.isEmpty() || !stack.peekLast().name.equals("mine");
        if (i.height <= 0 || i.id.equals("minecraft:snow") || i.is(Cells.WORKBENCH | Cells.LEAVES)) return false;
        return stack.isEmpty() || !Set.of("mine", "strip", "build_module", "build").contains(stack.peekLast().name);
    }
    /** Inside the box of his building. */
    boolean site(long p) { if (cannon == null || !dim.equals("minecraft:overworld")) return false; int x = P.x(p), y = P.y(p), z = P.z(p); for (int[] q : cannon.sites()) if (x >= q[0] && x <= q[3] && y >= q[1] && y <= q[4] && z >= q[2] && z <= q[5]) return true; return false; }
    /** What I put down myself a moment ago, to work on it: that I take up again wherever it stands. */
    final Map<Long, Long> laid = new HashMap<>();
    /** The last thing a cannon of his has printed, and what I have set by hand since and cannot see. */
    public final Prints prints = new Prints(this);
    /** Where the schematicannon stood last: should it be lost I know where another one belongs. */
    long cannonAt = Long.MIN_VALUE;
    public final Leave leaving = new Leave(this);
    public String printed = ""; final Set<String> setByHand = new HashSet<>();
    void laid(int x, int y, int z) { if (laid.size() > 400) laid.values().removeIf(t -> tick - t > 6000); laid.put(P.pack(x, y, z), tick); }
    private static final java.util.regex.Pattern WORKS = java.util.regex.Pattern.compile("[a-z_]*(create|tfmg|mekanism|toms_storage|minecraft)[a-z_]*:([a-z_]*_)?(belt|depot|press|mixer|basin|millstone|crushing_wheel|funnel|chute|hopper|deployer|encased_fan|spout|item_drain|saw|drill|harvester|ejector|mechanical_arm|mechanical_crafter)");
    /** Something that works on things stands within that many blocks. */
    boolean machineBy(int x, int y, int z, int r) { for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) for (int dz = -r; dz <= r; dz++) if (mem.known(x + dx, y + dy, z + dz) && !mem.info(x + dx, y + dy, z + dz).is(Cells.AIR) && WORKS.matcher(mem.info(x + dx, y + dy, z + dz).id).matches()) return true; return stations.inside(dim, x, y, z); }
    /** It fell out of a machine, or it is on the way into one: not mine to take along. */
    /** Where I threw something in, and how long that is to lie there. */ final Map<Long, Long> thrown = new HashMap<>();
    boolean fromMachine(Sighting s) { for (var e : thrown.entrySet()) if (e.getValue() > tick && P.dist(e.getKey(), s.x, s.y, s.z) < 2) return true; return machineBy(P.floor(s.x), P.floor(s.y + 0.1), P.floor(s.z), 3); }
    /** The terminal I have left open, because the next thing is most likely done there too. */
    long keptOpen = Long.MIN_VALUE, keptAt;
    /** For trying out a slow computer: ticks a plan takes at least. */
    public int planDelay;
    /** Ticks it has been open with nobody thinking or reaching for it. */ int keptIdle;
    void shutKept(String why) { if (keptOpen == Long.MIN_VALUE) return; log("terminal shut: " + why); keptOpen = Long.MIN_VALUE; if (me.menu() != null) me.closeMenu(); }
    /** No window in my way: none at all, or the terminal I keep open. */
    boolean clearView() { return me.menu() == null || keptOpen != Long.MIN_VALUE; }
    boolean onSite(int x, int z) { if (cannon == null || !dim.equals("minecraft:overworld")) return false; for (int[] q : cannon.sites()) if (x >= q[0] - 2 && x <= q[3] + 2 && z >= q[2] - 2 && z <= q[5] + 2) return true; return false; }
    public final LinkedHashSet<Long> scaffold = new LinkedHashSet<>();
    /** The barrel room, once there is one. */
    public Barrels room;
    long roomAt, wallAt, moveAt;
    public long deathPos = Long.MIN_VALUE;
    public String deathDim = "";
    private boolean fetching, topDeath, upTop, lavaDeath;
    /** Tools, food, metal and wood in the bag: what it takes a while to get again. */
    private int useful, usefulNow;
    private final Deque<Task> stack = new ArrayDeque<>(); // first = on top
    private final Deque<Orders.Order> queue = new ArrayDeque<>();
    public Run run = Run.STOPPED;
    public String pauseWhy = "";
    public Question question;
    private int questionNo;
    public Consumer<String> say = s -> {}, logger = s -> {};
    private Path worldDir;
    private String world = "", dim = "";
    /** What the job that just ended wants done straight after it. */
    Task after;
    /** Driven out of the other world: everything above this job belongs over there. */
    String dropTo;
    private boolean taken, risky, worth, valuables;
    /** Good things still lie where I died. */
    boolean later;

    public Brain(Avatar me, WorldEye eye, Cells cells, Config cfg, Executor pool, Executor io, Random rnd) {
        this.me = me; this.eye = eye; stations.care = this::care; this.cells = cells; this.cfg = cfg; this.pool = pool; this.io = io; this.rnd = rnd;
        mem = new Mem(cells);
        vision = new Vision(eye, rnd);
        threats = new Threats(this);
        bag = new Bag(this);
        hands = new Hands(this);
        nav = new Nav(this, pool, rnd);
        survival = new Survival(this);
    }

    // ---------------------------------------------------------------- worlds

    /** Switch memory to a world and dimension. dir may be null to keep nothing on disk. */
    public void enter(Path dir, String worldName, String dimension) {
        boolean newWorld = !worldName.equals(world);
        if (store != null) store.saveAll();
        stations.dim = dimension;
        stations.barred = (x, z) -> foreign(x, z) || room != null && room.dim.equals(dim) && room.inside(x, z, 2);
        chests.roomy = r -> room != null && room.has(r.dim, r.pos);
        chests.first = p -> { for (Task t : stack) if (t instanceof Feeder f && f.draws(p)) return true; return false; };
        chests.closed = r -> r.supply && !chests.showAll && !hasTask("cannon") && !hasTask("build") && !hasTask("inspect") && !forTheBuilding() || (r.pos == Chests.PACK ? chestOff.getOrDefault(r.pos, 0L) > tick : r.dim.equals(dim) && (room != null && (room.isDesk(r.dim, r.pos) || Chests.terminal(r) && room.dim.equals(r.dim) && room.inside(P.x(r.pos), P.z(r.pos), 1)) || foreign(r.pos) || me != null && grim(r.pos) || chestOff.getOrDefault(r.pos, 0L) > tick || me != null && r.missed > 0 && r.shut(me.gameTime(), chests.athome.test(r))));
        chests.way = r -> !r.dim.equals(dim) || me == null ? 0 : Math.hypot(P.dist(r.pos, me.x(), P.y(r.pos), me.z()), 2.2 * (P.y(r.pos) - me.y())) + (me.y() - P.y(r.pos) > 14 && !chests.athome.test(r) ? 3 * (me.y() - P.y(r.pos)) : 0); // down a mine is further than it looks
        chests.sawPack = () -> packSeen = tick;
        chests.value = worths::value;
        chests.ordered = () -> !plan.on && (hasTask("build") || hasTask("cannon"));
        chests.asked = this::asked;
        chests.mineOnly = () -> cfg.myStore && !plan.on;
        chests.athome = r -> home == null || far(r.pos, home.pos()) < 48;
        chests.buried = r -> r.pos != Chests.PACK && (!plan.on && (hasTask("cannon") || hasTask("build")) && me != null && (me.y() - P.y(r.pos) > 24 && !chests.athome.test(r) || r.block != null && r.block.startsWith("lootr:")) || me != null && (me.armor() < 6 || bag.weapon().empty()) && home != null && P.y(home.pos()) - P.y(r.pos) > 20 && me.y() - P.y(r.pos) > 14 || bag.count(i -> i.kind.equals("pickaxe") && !i.id.contains("wooden") && !i.id.contains("golden") && i.left() > 5) == 0 && chests.deep.test(r));
        chests.deep = r -> {
            if (r.pos == Chests.PACK || !r.dim.equals(dim) || !me.hasSky() || P.dist(r.pos, me.x(), me.y(), me.z()) < 14) return false;
            int up = chart.height(P.x(r.pos), P.z(r.pos));
            if (up == Integer.MIN_VALUE) up = home != null && home.dim().equals(dim) ? P.y(home.pos()) - 8 : 60;
            return up - P.y(r.pos) > 12;
        };
        chests.machine = r -> stations.inside(r.dim, P.x(r.pos), P.y(r.pos), P.z(r.pos));
        world = worldName; dim = dimension; worldDir = dir;
        mem = new Mem(cells);
        store = dir == null ? null : new MemStore(dir.resolve(dimension.replaceAll("[^A-Za-z0-9_.-]", "_")), mem, io);
        if (store != null) store.loadNotable();
        vision.sightings.clear();
        skyPos = Long.MIN_VALUE; crumbs.clear(); plugs.clear(); dryWater.clear(); lowGround.clear(); pits.clear(); burrow.clear(); hot = null; mine = null; mineDim = ""; scanTick = Long.MIN_VALUE; trail.clear(); picks.clear();
        been.clear(); avoid.clear(); freshSeen.clear(); foreign.clear(); leaks.clear(); walling.clear(); brink.clear(); opened.clear(); gasps.clear(); stoodAt = Long.MIN_VALUE; herds.clear(); caves.clear(); peering = false; mouths = null; mouthX = 1e9; looked = -99999;
        barred.clear(); rift.anew();
        nav.stop();
        survival.reset();
        if (newWorld) {
            stack.clear();
            barredIn.clear(); told.clear();
            // these know which dimension they belong to and stay with me through a portal
            ways.clear(); fell.clear(); graves.clear(); slips.clear(); zones.clear(); deaths.clear();
            home = null;
            room = null; roomAt = wallAt = moveAt = 0;
            job = null;
            farm = Long.MIN_VALUE; farmed = 0; farmDim = ""; bedAt = Long.MIN_VALUE; freshStart = -99999;
            stations.built.clear();
            oldGear = null;
            plan.reset(); portals.clear(); rift.rings.clear();
            chests.all.clear();
            if (dir != null) {
                try {
                    Path f = dir.resolve("world.json");
                    if (Files.exists(f)) {
                        JsonObject o;
                        try { o = JsonParser.parseString(Files.readString(f)).getAsJsonObject(); }
                        catch (RuntimeException e) {
                            // cut short by a crash: the one before it is at most a few minutes older
                            log("world.json is damaged, using the copy before it: " + e);
                            o = JsonParser.parseString(Files.readString(dir.resolve("world.prev.json"))).getAsJsonObject();
                        }
                        if (o.has("home")) { JsonObject h = o.getAsJsonObject("home"); home = new Home(h.get("dimension").getAsString(), P.pack(h.get("x").getAsInt(), h.get("y").getAsInt(), h.get("z").getAsInt())); }
                        if (o.has("chests")) chests.fromJson(o.getAsJsonObject("chests"));
                        if (o.has("barrel_room")) try { room = Barrels.fromJson(o.getAsJsonObject("barrel_room")); } catch (RuntimeException e) { log("saved barrel room was not readable: " + e); }
                        if (o.has("plan")) try { plan.fromJson(o.getAsJsonObject("plan")); } catch (RuntimeException e) { log("saved plan was not readable: " + e); }
                        if (o.has("route") && route.isEmpty()) { JsonObject q = o.getAsJsonObject("route"); routeDim = q.get("dimension").getAsString(); for (JsonElement r : q.getAsJsonArray("at")) route.add(r.getAsLong()); }
                        if (o.has("portals")) for (var e : o.getAsJsonObject("portals").entrySet()) portals.put(e.getKey(), e.getValue().getAsLong());
                        if (o.has("gateways")) rift.read(o.getAsJsonArray("gateways"));
                        if (o.has("cannon_at")) cannonAt = o.get("cannon_at").getAsLong();
                        if (o.has("printed")) for (JsonElement e : o.getAsJsonArray("printed")) prints.finished.add(e.getAsString());
                        if (o.has("old_gear")) oldGear = o.getAsJsonObject("old_gear");
                        if (o.has("burrow")) burrow.read(o.getAsJsonArray("burrow"));
                        if (o.has("pits")) for (JsonElement e : o.getAsJsonArray("pits")) pits.add(Pit.from(e.getAsJsonObject()));
                        if (o.has("mine")) { JsonObject q = o.getAsJsonObject("mine"); mineDim = q.get("dimension").getAsString(); mine = new ArrayList<>(); for (JsonElement e : q.getAsJsonArray("way")) mine.add(e.getAsLong()); if (mine.size() < 2) mine = null; }
                        if (o.has("fell")) for (JsonElement e : o.getAsJsonArray("fell")) fell.add(e.getAsLong());
                        if (o.has("ways")) for (JsonElement e : o.getAsJsonArray("ways")) { JsonObject q = e.getAsJsonObject(); List<Long> l = new ArrayList<>(); for (JsonElement x : q.getAsJsonArray("way")) l.add(x.getAsLong()); if (l.size() > 1) ways.add(new Way(q.get("dimension").getAsString(), l)); }
                        if (o.has("caves") && o.getAsJsonObject("caves").get("dimension").getAsString().equals(dim)) for (JsonElement e : o.getAsJsonObject("caves").getAsJsonArray("at")) caves.put(e.getAsLong(), 0L);
                        readZones(o, "zones", zones); readZones(o, "deaths", deaths);
                        if (o.has("farm")) { JsonObject q = o.getAsJsonObject("farm"); farm = q.get("at").getAsLong(); farmDim = q.get("dimension").getAsString(); farmed = tick; if (q.has("when")) reapedAt = q.get("when").getAsLong(); }
                        if (o.has("bed")) bedAt = o.get("bed").getAsLong();
                        if (o.has("graves")) for (JsonElement e : o.getAsJsonArray("graves")) { JsonObject q = e.getAsJsonObject(); Grave g = new Grave(q.get("at").getAsLong(), q.get("dimension").getAsString(), q.get("worth").getAsBoolean(), q.get("tries").getAsInt()); if (!q.has("mine") && multiplayer) continue; if (q.has("when")) g.when = q.get("when").getAsLong(); if (q.has("value")) g.value = q.get("value").getAsDouble(); if (q.has("holds")) { Map<String, Integer> h = new HashMap<>(); q.getAsJsonObject("holds").entrySet().forEach(x -> h.put(x.getKey(), x.getValue().getAsInt())); g.holds = h; } if (q.has("route")) { g.route = new ArrayList<>(); for (JsonElement r : q.getAsJsonArray("route")) g.route.add(r.getAsLong()); } graves.add(g); }
                        if (o.has("protected")) for (var e : o.getAsJsonObject("protected").entrySet()) { Map<Long, String> q = new HashMap<>(); for (var x : e.getValue().getAsJsonObject().entrySet()) q.put(Long.parseLong(x.getKey()), x.getValue().getAsString()); barredIn.put(e.getKey(), q); }
                        if (o.has("stations")) try { stations.fromJson(o.getAsJsonArray("stations")); } catch (RuntimeException e) { log("saved stations were not readable: " + e); }
                        if (o.has("build")) try { job = Build.Job.fromJson(o.getAsJsonObject("build")); } catch (RuntimeException e) { log("saved build was not readable: " + e); }
                    }
                } catch (IOException | RuntimeException e) { log("could not read world.json: " + e); }
            }
            link.chests(chests.toJson());
        }
        barred.putAll(barredIn.getOrDefault(dim, Map.of()));
        event("entered_world", worldName + " / " + dimension);
        leaving.load(dir);
    }
    private final ArrayDeque<Long> hiccups = new ArrayDeque<>();
    /** Something in the bot threw outside of a job. One slip is no reason to end a long run: drop the work, let the plan start its step again. False when it keeps happening. */
    public boolean hiccup(String what, Throwable t) {
        long now = System.currentTimeMillis();
        hiccups.add(now);
        while (now - hiccups.peek() > 120_000) hiccups.poll();
        if (hiccups.size() > 5 || run != Run.RUNNING || !plan.on || t instanceof OutOfMemoryError) return false;
        StackTraceElement[] st = t.getStackTrace();
        log("internal error in " + what + ", starting the step again: " + t + " at " + (st.length > 0 ? st[0] : "?"));
        while (!stack.isEmpty()) { Task q = stack.pop(); try { q.pause(); } catch (RuntimeException e) { /* it is being dropped anyway */ } }
        nav.stop(); survival.reset(); bag.reset();
        return true;
    }
    public void leave() {
        stop("left the world");
        save();
        world = ""; dim = ""; store = null; worldDir = null;
        vision.sightings.clear();
    }
    public String dimension() { return dim; }
    public void save() {
        if (store != null) store.saveAll();
        if (worldDir == null) return;
        JsonObject o = new JsonObject();
        if (room != null) o.add("barrel_room", room.toJson());
        if (home != null) { JsonObject h = new JsonObject(); h.addProperty("dimension", home.dim); h.addProperty("x", P.x(home.pos)); h.addProperty("y", P.y(home.pos)); h.addProperty("z", P.z(home.pos)); o.add("home", h); }
        if (job != null) o.add("build", job.toJson());
        o.add("stations", stations.toJson());
        o.add("plan", plan.toJson());
        if (route.size() > 5 && route.size() < 800) { JsonObject q = new JsonObject(); q.addProperty("dimension", routeDim); JsonArray r = new JsonArray(); route.forEach(r::add); q.add("at", r); o.add("route", q); }
        if (!portals.isEmpty()) { JsonObject q = new JsonObject(); portals.forEach(q::addProperty); o.add("portals", q); }
        if (!rift.rings.isEmpty()) o.add("gateways", rift.json());
        if (cannonAt != Long.MIN_VALUE) o.addProperty("cannon_at", cannonAt);
        if (!prints.finished.isEmpty()) { JsonArray k = new JsonArray(); prints.finished.forEach(k::add); o.add("printed", k); }
        if (oldGear != null) o.add("old_gear", oldGear);
        if (burrow.size() > 0) o.add("burrow", burrow.json());
        if (!pits.isEmpty()) { JsonArray q = new JsonArray(); for (Pit p : pits) q.add(p.json()); o.add("pits", q); }
        if (mine != null) { JsonObject q = new JsonObject(); q.addProperty("dimension", mineDim); JsonArray w = new JsonArray(); for (long p : mine) w.add(p); q.add("way", w); o.add("mine", q); }
        if (!ways.isEmpty()) { JsonArray l = new JsonArray(); for (Way v : ways) { JsonObject q = new JsonObject(); q.addProperty("dimension", v.dim); JsonArray w = new JsonArray(); for (long p : v.at) w.add(p); q.add("way", w); l.add(q); } o.add("ways", l); }
        if (!fell.isEmpty()) { JsonArray w = new JsonArray(); for (long t : fell) w.add(t); o.add("fell", w); }
        if (!zones.isEmpty()) o.add("zones", zonesJson(zones));
        if (!deaths.isEmpty()) o.add("deaths", zonesJson(deaths));
        if (farm != Long.MIN_VALUE) { JsonObject q = new JsonObject(); q.addProperty("at", farm); q.addProperty("dimension", farmDim); q.addProperty("when", reapedAt); o.add("farm", q); }
        if (bedAt != Long.MIN_VALUE) o.addProperty("bed", bedAt);
        if (!caves.isEmpty()) { JsonArray w = new JsonArray(); caves.forEach((p, v) -> { if (v <= tick) w.add(p); }); JsonObject q = new JsonObject(); q.addProperty("dimension", dim); q.add("at", w); o.add("caves", q); }
        if (!graves.isEmpty()) { JsonArray w = new JsonArray(); for (Grave g : graves) { JsonObject q = new JsonObject(); q.addProperty("at", g.at); q.addProperty("dimension", g.dim); q.addProperty("worth", g.worth); q.addProperty("tries", g.tries); q.addProperty("mine", true); q.addProperty("when", g.when); q.addProperty("value", g.value); if (!g.holds.isEmpty()) { JsonObject h = new JsonObject(); g.holds.forEach(h::addProperty); q.add("holds", h); } if (!g.route.isEmpty() && g.route.size() < 500) { JsonArray r = new JsonArray(); g.route.forEach(r::add); q.add("route", r); } w.add(q); } o.add("graves", w); }
        barredIn.put(dim, new HashMap<>(barred));
        JsonObject pr = new JsonObject();
        barredIn.forEach((k, v) -> { if (v.isEmpty()) return; JsonObject q = new JsonObject(); v.forEach((x, y) -> q.addProperty("" + x, y)); pr.add(k, q); });
        if (pr.size() > 0) o.add("protected", pr);
        o.add("chests", chests.toJson());
        String s = o.toString();
        Path d = worldDir;
        io.execute(() -> {
            try {
                Files.createDirectories(d);
                Files.writeString(d.resolve("world.tmp"), s);
                if (Files.exists(d.resolve("world.json"))) Files.copy(d.resolve("world.json"), d.resolve("world.prev.json"), StandardCopyOption.REPLACE_EXISTING);
                Files.move(d.resolve("world.tmp"), d.resolve("world.json"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) { log("could not save world.json: " + e); }
        });
    }
    /** The saved build as text, "null" when there is none. */
    public String jobJson() { return job == null ? "null" : job.toJson().toString(); }
    public void jobFrom(String json) { job = Build.Job.fromJson(JsonParser.parseString(json).getAsJsonObject()); }
    public void setHome() {
        int[] f = Nav.feet(me, mem);
        home = new Home(dim, P.pack(f[0], f[1], f[2]));
        save();
        event("home_set", P.str(home.pos));
    }

    void homeAt(String where, long at) { home = new Home(where, at); event("home_set", P.str(at)); }

    // ---------------------------------------------------------------- control

    private boolean pushSide;
    /** Right now it is the instincts that move, not a job. */
    boolean minding() { return pushSide; }
    public void push(Task t, String because) {
        t.side = pushSide;
        Task top = stack.peek();
        if (top == null) { news = tick; paced = 0; gainAt = tick; aliveAt = tick; } // the time I stood about is not the fault of what comes now
        if (top != null) top.pause();
        if (stack.size() > 40) {
            StringJoiner j = new StringJoiner(" < ");
            for (Task q : stack) if (j.length() < 300) j.add(q.name);
            log("too many nested jobs: " + j);
            // with a plan running this must not be the end of it: drop the pile, the plan starts its step again
            if (plan.on) { event("tangled", "started over, jobs were nested too deep"); while (!stack.isEmpty()) stack.pop().pause(); nav.stop(); } else stop("jobs nested too deep");
            return;
        }
        t.because = because;
        nav.stop();
        if (top != null && t.orderId == null && !(top instanceof PlanRun)) {
            t.refused = jobs.tired(t);
            // to get a table I need a table: the same wish twice in one pile leads nowhere
            if (t.refused == null && stack.size() > 6 && Set.of("get", "craft", "craft_step", "stow").contains(t.name)) { String k = JobLog.key(t); int same = 0; for (Task q : stack) if (q.name.equals(t.name) && JobLog.key(q).equals(k)) same++; if (same >= 2) t.refused = "I am at that already, further down"; }
        }
        stack.push(t);
        if (t.refused == null) jobs.began(t, top); else log("not again: " + t.describe() + ": " + t.refused);
    }
    void replace(Task old, Task with, String because) {
        if (stack.peek() == old) stack.pop();
        with.orderId = old.orderId;
        push(with, because);
    }
    int stackDepth() { return stack.size(); }
    /** Is there another job of that name under or over this one? */
    boolean hasOther(Task me, String name) { for (Task t : stack) if (t != me && t.name.equals(name)) return true; return false; }
    public boolean hasTask(String name) { for (Task t : stack) if (t.name.equals(name)) return true; return false; }
    public boolean hasWork() { return !stack.isEmpty(); }
    public List<Task> tasks() { return new ArrayList<>(stack); }

    public void stop(String why) {
        boolean had = run != Run.STOPPED || !stack.isEmpty() || !queue.isEmpty();
        for (Task t : stack) if (t.orderId != null) result(t.orderId, "cancelled", why);
        for (Orders.Order o : queue) if (!o.id.isEmpty()) result(o.id, "cancelled", why);
        stack.clear(); queue.clear();
        quiet();
        run = Run.STOPPED;
        pauseWhy = "";
        if (question != null) { // nobody is waiting for the answer any more: say so in the file
            JsonObject j = base();
            j.addProperty("id", question.id); j.addProperty("text", question.text); j.addProperty("status", "cancelled");
            link.question(j);
            question = null;
        }
        if (had) event("stopped", why);
    }
    private void quiet() {
        nav.stop();
        survival.reset();
        bag.reset();
        if (!world.isEmpty() && me.menu() != null && taken) me.closeMenu();
        taken = false;
    }
    public void pause(String why) {
        if (run != Run.RUNNING) return;
        run = Run.PAUSED;
        pauseWhy = why;
        if (!stack.isEmpty()) stack.peek().pause();
        quiet();
        event("paused", why);
    }
    public void resume() {
        if (run != Run.PAUSED) return;
        run = Run.RUNNING; woken = true; aliveAt = news = gainAt = tick; // the time he had the controls is no time of mine
        waitSay = 0;
        pauseWhy = "";
        event("resumed", "");
    }

    /** Call when the player has died while the bot was in charge or paused. */
    public void died(String cause) {
        rift.anew();
        if (run == Run.DEAD) return;
        boolean ours = run == Run.RUNNING && (hasWork() || plan.on);
        fetching = ours && !hasTask("recover_items");
        risky = cause.contains(" by ") || cause.contains("mob") || cause.contains("drown") || cause.contains("lava");
        worth = valuables; // looked up while still alive: the bag is empty by now
        deathPos = P.pack(P.floor(me.x()), me.footY(), P.floor(me.z()));
        if (cause.startsWith("fall") && stoodAt != Long.MIN_VALUE && P.y(stoodAt) - P.y(deathPos) > 3) { slips.put(stoodAt, dim); log("I went over the edge at " + P.str(stoodAt) + ", never along there again"); if (slips.size() > 40) slips.remove(slips.keySet().iterator().next()); }
        deathDim = dim;
        topDeath = upTop; useful = usefulNow; lavaDeath = cause.contains("lava") || cause.contains("fire");
        keepMine();
        if (leap) fetching = false; // meant to: there is nothing to fetch
        // two bodies can lie side by side, so the older one stays on the list too
        if (!leap) { Grave g = new Grave(deathPos, dim, worth, 0); g.when = me.gameTime(); { int k = cause.indexOf(" by "); if (k > 0) g.by = cause.substring(k + 4).trim(); } g.holds = Map.copyOf(lastBag); g.value = cause.contains("lava") ? lastCarried * 0.2 : lastCarried; // the body itself does not burn, but it takes a bucket of water to get at it
            if (route.size() > 6) g.route = new ArrayList<>(route.subList(0, route.size() - (cause.contains("lava") || cause.contains("ire") ? 3 : 1)));
            route.clear();
            // it was the player who died: he fetches his things himself
            if (ours) graves.add(g); else log("that was not me playing: nothing to fetch"); }
        siege = !leap && tick - wokeAt < 1300 ? siege + 1 : 0;
        // who it was and where it stood: what freezes me from afar is not named in the message
        killer = ""; killX = me.x(); killZ = me.z();
        { int k = cause.indexOf(" by "); String named = k > 0 ? cause.substring(k + 4).trim() : ""; double bd = 40;
          for (Sighting o : vision.sightings.values()) { if (o.item || tick - o.seenTick > 900 || !(named.isEmpty() ? tough(o.type) : o.type.equals(named))) continue; double d = Math.hypot(o.x - me.x(), o.z - me.z()); if (d < bd) { bd = d; killer = o.type; killX = o.x; killZ = o.z; } }
          if (killer.isEmpty()) killer = named; }
        if (!leap) fell.add(me.gameTime());
        { int k = cause.indexOf(" by "); if (k > 0) { String w = cause.substring(k + 4).trim(); long g = me.gameTime(); killers.computeIfAbsent(w, q -> new ArrayList<>()).add(g); killers.get(w).removeIf(t -> g - t > 48000); } }
        boolean own = leap;
        leap = false;
        if (cause.contains("drown") && !cause.contains(" by ") || me.eyesInWater() && me.air() <= 0) {
            drownedAt(P.x(deathPos), P.y(deathPos), P.z(deathPos));
            fetching = false; worth = false; // what lies down there stays there
            if (!own && ours && !graves.isEmpty()) graves.remove(graves.size() - 1);
            save();
        } else if (cause.contains("radiation")) {
            // what glows there goes on glowing: nothing down there is worth it without the suit, my own things included
            int x = P.x(deathPos), y = P.y(deathPos), z = P.z(deathPos);
            for (int[] o : new int[][] {{0, 0}, {9, 0}, {-9, 0}, {0, 9}, {0, -9}}) zones.add(new Zone(x + o[0], y, z + o[1], dim, false, Long.MAX_VALUE));
            graves.removeIf(g -> g.dim.equals(dim) && P.dist(g.at, x, y, z) < 14); fetching = false; worth = false;
            mine = null; ways.removeIf(w -> w.dim.equals(dim) && w.at.stream().anyMatch(this::zoned));
        } else if (!own) killedAt(P.x(deathPos), P.y(deathPos), P.z(deathPos));
        while (graves.size() > 30) { int k = 0; for (int i = graves.size() - 1; i >= 0; i--) if (!graves.get(i).worth || !graves.get(i).dim.equals("minecraft:the_nether")) k = i; graves.remove(k); }
        save(); // I wake up in another dimension perhaps, and what I know is read again from the disk there
        if (cause.contains("drown")) {
            // that place is flooded: never down there again, neither for the ore nor for the old tunnel
            mine = null; crumbs.clear(); plugs.clear();
            for (long p : mem.notable.keySet()) if (P.dist(p, me.x(), me.y(), me.z()) < 16) avoid.put(p, tick + 720000);
        }
        String doing = status();
        for (Task t : stack) if (t.orderId != null) result(t.orderId, "failed", "died: " + cause);
        for (Task t : stack) t.orderId = null;
        diary("Died at " + P.str(deathPos) + " in " + dim + ": " + cause);
        event("death", "died at " + P.str(deathPos) + " in " + dim + ", cause: " + cause, "position", P.str(deathPos), "dimension", dim, "cause", cause, "was_doing", doing); threats.last();
        stop("died");
        vision.sightings.clear();
        run = Run.DEAD;
        pauseWhy = "";
        if (!ours) fetching = false;
    }
    /** The portal is near here and my things are near where it comes out. */
    private boolean raidable() {
        // twice within a few minutes over there: what did it still stands there, and I come back with less each time
        { long now = me.gameTime(); if (fell.stream().filter(t -> now - t < 7200).count() >= 3) { event("note", "that went wrong three times running: dressed properly first, then back there"); later = true; return false; } }
        Long p = portals.get("minecraft:overworld");
        if (p == null) p = Gate.find(this);
        if (p == null || p == Long.MIN_VALUE || !portals.containsKey("minecraft:the_nether")) return false;
        double d = Math.hypot(P.x(p) - me.x(), P.z(p) - me.z());
        boolean light = me.dayTime() < 12300 || me.dayTime() > 23000;
        Grave g = d < (light ? 260 : 90) ? Gate.Raid.next(this) : null;
        return g != null && (g.worth || g.value > 6);
    }
    /** Told to go on while the death screen is up: the game presses respawn. */
    public boolean wantLife;
    private String killer = ""; private double killX, killZ;
    /** Reaches me from afar. */
    private static boolean shooter(String t) { Foes.Way w = Foes.of(t); return w != null && w.is('S'); }
    /** Reaches me from afar and takes more than bare hands: nobody without armour gets near those. */
    public static boolean tough(String t) { Foes.Way w = Foes.of(t); return w != null && w.is('S') && !w.is('N') && !w.is('W') && w.hp() >= 24; }
    /** It still stands near where I wake up, and I wake up with nothing on. */
    private boolean waits() { return siege >= 2 || Math.hypot(me.x() - P.x(deathPos) - 0.5, me.z() - P.z(deathPos) - 0.5) < 48 && deathDim.equals(dim) && (tough(killer) || siege == 1 && shooter(killer)); }
    /** Call once the player is alive again. */
    public void respawned() {
        rift.anew();
        if (run != Run.DEAD) return;
        run = Run.STOPPED;
        if (plan.on) { run = Run.RUNNING; diary("Back alive."); }
        if (bedAt != Long.MIN_VALUE && !bedStale && P.dist(bedAt, me.x(), me.y(), me.z()) > 24) { log("that was not my bed: I need a new one at home"); bedAt = Long.MIN_VALUE; }
        wokeAt = tick;
        event("respawned", "back at " + Math.round(me.x()) + " " + Math.round(me.y()) + " " + Math.round(me.z()));
        if (dim.equals("minecraft:overworld") && waits() && (siege > 0 || plan.on)) {
            // something waits at my bed. Not a hand to anything there: off as far as my legs carry me, each time another way, and after a few times I would rather wake up somewhere else
            stack.clear(); fetching = false; run = Run.RUNNING;
            double way = siege * 2.4; int far = 150; // past 128 blocks the game takes away what waits there
            if (Math.hypot(me.x() - killX, me.z() - killZ) > 2) way = Math.atan2(me.z() - killZ, me.x() - killX) + siege * 0.9;
            event("note", (siege > 0 ? "killed " + (siege + 1) + " times where I wake up" : "what killed me still stands here: " + killer) + ": away from here first");
            push(new Tasks.Goto(this, P.floor(me.x() + Math.cos(way) * far), null, P.floor(me.z() + Math.sin(way) * far), 12).within(80), "away from what waits here");
            if (siege >= 4 && bedAt != Long.MIN_VALUE && P.dist(bedAt, me.x(), me.y(), me.z()) < 6) { log("breaking my bed, waking up here is no good"); push(new Tasks.Mine(this, P.x(bedAt), P.y(bedAt), P.z(bedAt)).within(8), "no more waking up here"); bedAt = Long.MIN_VALUE; }
            return;
        }
        // died at the portal over there: the body falls through it often enough, and this side of it is next to my bed
        Grave slipped = null;
        if (cfg.recoverAfterDeath && plan.on && graves.stream().anyMatch(o -> o.at == deathPos && o.dim.equals(deathDim)) && deathDim.equals("minecraft:the_nether") && dim.equals("minecraft:overworld") && !lavaDeath && (useful >= 3 || worth)) {
            Long p = portals.get("minecraft:overworld"), q = portals.get("minecraft:the_nether");
            if (p != null && q != null && P.dist(q, P.x(deathPos), P.y(deathPos), P.z(deathPos)) < 9 && Math.hypot(P.x(p) - me.x(), P.z(p) - me.z()) < 64) {
                slipped = new Grave(p, dim, worth, 0); slipped.moved = true;
                for (Grave o : graves) if (o.at == deathPos && o.dim.equals(deathDim)) { slipped.value = o.value; slipped.when = o.when; }
                graves.add(slipped); save();
                event("note", "I died at the portal: a look on this side of it first");
            }
        }
        // it lies a short way behind the portal: that is a walk of two minutes, everything else would take an hour to make again
        if (cfg.recoverAfterDeath && plan.on && deathDim.equals("minecraft:the_nether") && dim.equals("minecraft:overworld") && raidable()) {
            Grave g = Gate.Raid.next(this);
            event("note", "my things lie " + Math.round(P.dist(g.at, P.x(portals.get("minecraft:the_nether")), P.y(portals.get("minecraft:the_nether")), P.z(portals.get("minecraft:the_nether")))) + " blocks behind the portal: straight back" + (lavaDeath || !g.by.isEmpty() ? ", with a few things for the way" : ""));
            fetching = false; run = Run.RUNNING;
            push(new Gate.Raid(this).ready(lavaDeath || !g.by.isEmpty()).within(1500), "straight back for my things");
            if (slipped != null) push(new Tasks.Recover(this, slipped).peek().within(200), "it may lie on this side of the portal");
            return;
        }
        if (slipped != null) { fetching = false; run = Run.RUNNING; push(new Tasks.Recover(this, slipped).peek().within(200), "it may lie on this side of the portal"); return; }
        if (fetching && cfg.recoverAfterDeath) {
            boolean day = me.dayTime() < 12000;
            // my own tools a walk away are quicker than making new ones. Up on the land nearly always, down a hole when it was worth something and near
            double far = Math.hypot(P.x(deathPos) - me.x(), P.z(deathPos) - me.z());
            long now = me.dayTime();
            boolean light = now < 12300 || now > 23000;
            boolean fit = match(deathPos), first = fit && deathDim.equals(dim) && useful >= 3 && !lavaDeath && !zoned(P.x(deathPos), P.y(deathPos), P.z(deathPos)) && (topDeath ? far < (light ? 420 : 60) : light && far < 140 && (worth || useful >= 6));
            boolean bare = plan.on && plan.finished.contains("armor") && !topDeath && deathDim.equals(dim) && me.armor() < 6 && nearHome(P.floor(me.x()), P.floor(me.z()));
            boolean near = deathDim.equals(dim) && far < 64 && !lavaDeath && (useful >= 3 || worth);
            if (near && (!fit || bare)) { event("note", "my things lie only " + Math.round(far) + " blocks from here: a look first"); push(new Tasks.Recover(this).peek(), "died close by"); run = Run.RUNNING; }
            else if (!fit) { later = worth; event("note", "that place has killed me more than once: better armour first, then my things"); }
            else if (bare) { later = worth; event("note", worth ? "something to wear first, then my things" : "nothing I lost is worth another fight"); }
            else if (first) { event("note", "my things lie " + Math.round(far) + " blocks from here, fetching them first"); push(new Tasks.Recover(this), "died"); run = Run.RUNNING; }
            else if (risky && !(day && (worth || !bag.weapon().empty()))) { later = worth; event("note", worth ? "my things can wait until it is day and I have a weapon" : "nothing I lost is worth another fight"); }
            else if (deathDim.equals(dim)) { push(new Tasks.Recover(this), "died"); run = Run.RUNNING; }
            else event("note", "my things are in " + deathDim + ", " + graves.size() + " places to look, " + zones.size() + " to keep away from");
            // dark, bare hands, and what killed me may be standing right here: into the ground before anything else
            if (!light && dim.equals("minecraft:overworld") && bag.weapon().empty() && me.openSky()) { stack.clear(); push(new Tasks.Shelter(this), "dead once tonight is enough"); run = Run.RUNNING; }
            // whatever lies in the chests at the door goes on first
            else if (run == Run.RUNNING && !stack.isEmpty() && home != null && home.dim().equals(dim) && P.dist(home.pos(), me.x(), me.y(), me.z()) < 40) {
                Map<String, Integer> kit = new LinkedHashMap<>();
                for (String[] g : new String[][] {{"diamond_sword", "iron_sword", "stone_sword"}, {"shield"}, {"cobblestone"}, {"diamond_chestplate", "iron_chestplate", "chainmail_chestplate", "leather_chestplate"}, {"diamond_leggings", "iron_leggings", "chainmail_leggings", "leather_leggings"}, {"diamond_helmet", "iron_helmet", "chainmail_helmet", "golden_helmet"}, {"diamond_boots", "iron_boots", "chainmail_boots", "leather_boots"}, {"iron_pickaxe", "stone_pickaxe"}, {"bread", "cooked_cod", "cooked_beef"}})
                    for (String q : g) if (chests.all.values().stream().anyMatch(r -> r.dim.equals(dim) && P.dist(r.pos, me.x(), me.y(), me.z()) < 40 && r.items.getOrDefault("minecraft:" + q, 0) > 0)) { kit.put("minecraft:" + q, g[0].equals("bread") ? 6 : g[0].equals("cobblestone") ? 16 : 1); break; }
                if (kit.size() > (kit.containsKey("minecraft:bread") ? 1 : 0)) push(new Tasks.Fetch(this, kit).within(120), "something to put on first");
            }
        }
        fetching = false;
    }

    /** The pause screen is up, so an order from the link may take over; and whether one did. */
    public boolean away, woken;
    /** Something the player asked for himself: no game on the way, no ore, no loot, and no mine at night. */
    /** Something he asked for: out of his stores first, and only what is not in there gets chopped, dug or made. */
    /** What the cannon was short of at the last count. Making that is what the chests beside it are for. */
    public Map<String, Integer> gunMiss = Map.of();
    /** Places of the building that a look all over it did not show: something stands in front. */ Set<Long> hidden = Set.of();
    private boolean forTheBuilding() { for (Task t : stack) if (t instanceof Work.Get g && !plan.on && g.all().stream().allMatch(gunMiss::containsKey)) return true; return false; }
    boolean asked() { return !plan.on && (hasTask("move_store") || hasTask("get") || hasTask("cannon") || hasTask("build") || hasTask("finish")); }
    boolean errand() { return stocking && hasTask("plan") || hasTask("move_store") || hasTask("scan_chests") || hasTask("cannon") || hasTask("finish") || !plan.on && hasTask("build"); }
    /** The plan has just begun and I still look what is there already. */
    boolean stocking;
    /** No climbing down into caves before this tick. */
    long noCave;
    private final LongOpenHashSet newGround = new LongOpenHashSet();
    private long gainAt, gainSum, barrenAt = -99999; private int barrens;
    /**
     * The one question a person asks sooner or later whatever they are at: has this got me anything? New ground, a thing more or less in the bag,
     * a chest that changed or somewhere to wait for all count. Otherwise the job is given up, and what asked for it too when it happens again.
     */
    /** Ticks without new ground, new things or anything else that is different: whatever I am at, it is no use. */
    static final int BARREN = Integer.getInteger("BARREN", 2400);
    private final ArrayDeque<Long> bagsHad = new ArrayDeque<>(); private int busyFor;
    private int barren() {
        for (Task t : stack) if ((t != stack.peekLast() || !t.name.equals("plan")) && t.patient() || t.name.equals("idle") || t.name.equals("follow")) { gainAt = tick; return 0; }
        if (question != null || me.sleeping() || tick < gainAt) { gainAt = tick; return 0; }
        // a fight stops the clock and does not set it back: two who cannot reach each other would keep it at zero for ever
        if (threats.busy()) { if (busyFor < 600) { gainAt++; busyFor++; } } else if (tick % 4 == 0 && busyFor > 0) busyFor--;
        if (tick % 20 != 0) return 0;
        long sum = me.food() * 31L + me.armor();
        for (ItemView i : me.bag()) if (!i.empty()) sum += (i.id.hashCode() * 31L + 7) * i.count;
        // something in the bag that was not there a moment ago. The same two things to and fro are no gain
        if (sum != gainSum) { gainSum = sum; if (!bagsHad.contains(sum)) { bagsHad.addLast(sum); if (bagsHad.size() > 40) bagsHad.removeFirst(); gainAt = tick; newGround.clear(); } }
        if (me.menu() != null && stack.peek() instanceof Tasks.AtBox q && q.box != Long.MIN_VALUE && newGround.add(~q.box)) gainAt = tick;
        if (newGround.add(P.pack(P.floor(me.x()) >> 3, P.floor(me.y()) >> 2, P.floor(me.z()) >> 3)) && newGround.size() < 250) gainAt = tick;
        if (tick - gainAt < BARREN) return 0;
        gainAt = tick; newGround.clear(); bagsHad.clear();
        barrens = tick - barrenAt < 7200 ? barrens + 1 : 1; barrenAt = tick;
        return barrens;
    }
    /** Run an order. Returns what to tell whoever gave it. */
    public String order(Orders.Order o) {
        switch (o.task) {
            case "stop" -> { wasPlan = plan.on; if (plan.on) { plan.on = false; diary("Stopped by order."); save(); } stop("told to stop"); return "stopped"; }
            case "pause" -> { pause("told to pause"); return "paused"; }
            case "resume" -> {
                if (run == Run.PAUSED) { resume(); return "carrying on"; }
                // stopped, for a recording say: people mean the plan, but only when it was the plan I was stopped at
                if (wasPlan && !plan.steps.isEmpty() && !(plan.on && stack.stream().anyMatch(t -> t instanceof PlanRun))) return plan("start", null);
                return run == Run.RUNNING ? "I am at it already: " + status() : "there is nothing to go on with, I stand by";
            }
            case "leave", "quit" -> { return leaving.order(o); }
            case "status" -> { return status(); }
            case "grave" -> { long at = P.pack(o.i("x", 0), o.i("y", 0), o.i("z", 0)); if (graves.stream().noneMatch(g -> g.at == at)) graves.add(0, new Grave(at, String.valueOf(o.args.getOrDefault("dimension", dim)), true, 0)); save(); return graves.size() + " places where I lost things"; }
            case "map" -> { Path f = link.folder(); return f == null || store == null ? "nowhere to put it" : puzzle("asked for") + " pieces of what I remember"; }
            case "avoid" -> { drownedAt(o.i("x", 0), o.i("y", 0), o.i("z", 0)); save(); return "keeping away from there, 18 blocks round and up to 20 above"; }
            case "sethome" -> { setHome(); return "home is " + P.str(home.pos); }
            case "plan" -> { return plan(o.s("what") == null ? "status" : o.s("what"), o.s("step")); }
            case "claim" -> {
                if (claims == null) return "the claim mod is not here";
                String w = o.s("what") == null ? "here" : o.s("what");
                if (!Set.of("here", "castle").contains(w)) return "claim here [radius] or claim castle";
                if (w.equals("castle") && plan.castle == null) return "I do not know where the castle goes. Stand at its north west corner and type /bot plan castle";
            }
            case "need" -> {
                if (recipes == null) return "recipe file is not loaded: " + recipeProblem;
                Recipes.Plan p = recipes.solve(o.s("what"), o.i("count", 1), owned(true));
                return (p.complete() ? "I have everything" : "missing " + list(p.missing)) + ". Steps: " + p.steps;
            }
            case "where" -> { return Barrels.where(this, o.s("what")); }
            case "deliver" -> { if (recipes == null) return "recipe file is not loaded: " + recipeProblem; String id = Barrels.find(this, o.s("what")); if (id == null) return "I know nothing called \"" + o.s("what").replace('_', ' ') + "\""; o.args.put("what", id); }
            case "module" -> { boolean known = false; for (String k : stations.modules.keySet()) known |= k.equalsIgnoreCase(o.s("what")); if (!known) return "I know no module " + o.s("what") + (stations.modules.isEmpty() ? ". No modules file is loaded" : ". There is " + String.join(", ", stations.modules.keySet())) + (stations.problem.isEmpty() ? "" : " (problems: " + stations.problem + ")"); }
            case "build" -> { String r = Build.say(this, o); if (r != null) return r; }
            case "finish" -> { String r = Finish.say(this, o); if (r != null) return r; }
            case "next" -> {
                if (cannon == null) return "Create is not installed, so there is no schematicannon";
                Prints.Row r = prints.next(); if (r == null) return prints.rows().isEmpty() ? "there is no list: order.txt beside the schematics, a line for each" : "everything on the list is printed";
                if (cannon.spot(r.name()) == null) return r.name() + " comes next, but no spot is written down for it. Load it from the menu with its corner";
                String l = prints.lacks(r, owned(true)); say.accept("Next: " + r.name().replace('_', ' ') + (l.isEmpty() ? "" : " (" + l + ")")); o.args.put("what", r.name());
            }
            default -> { }
        }
        if (leaving.closing()) return "nothing new now, I leave in " + Leave.span(leaving.left()) + ". /bot leave off keeps me here";
        if (o.mode.equals("queue") && !stack.isEmpty()) { queue.add(o); return "queued"; }
        // while he plays, what comes in by the link lines up behind what waits already: one job does not wipe out the other
        if (o.mode.equals("replace") && run == Run.PAUSED && !o.id.isEmpty() && !away && !stack.isEmpty() && stack.peekLast().orderId != null && queue.size() < 8) { queue.add(o); if (waitSay >= 0) waitSay = tick + 40; return "waiting behind " + queue.size() + ", the player has the controls"; }
        if (o.mode.equals("replace")) {
            boolean paused = run == Run.PAUSED && !o.id.isEmpty() && !away;
            stop("replaced by " + o.task);
            if (paused) run = Run.PAUSED; // orders through the link never take the controls from the player
        }
        Task t = Orders.build(this, o);
        if (t == null) return "nothing to do";
        t.orderId = o.id.isEmpty() ? null : o.id;
        push(t, "ordered");
        if (away && run == Run.PAUSED) { run = Run.RUNNING; pauseWhy = ""; }
        if (run != Run.PAUSED) { run = Run.RUNNING; woken = true; return "started " + t.describe(); }
        if (!o.id.isEmpty() && waitSay >= 0) waitSay = tick + 40;
        return "waiting, the player has the controls";
    }
    /** When to tell him, once, that jobs wait for him to let go. -1: told. */
    private long waitSay;
    private long lagAt = -99999, clockAt;
    /** The server hangs or runs slow: it put the clock back, or is silent. */
    public boolean lagging() { return tick - lagAt < 200; }
    private void pulse() { long t = me.gameTime(); if (clockAt > 0 && t - clockAt <= -5 || me.silent()) lagAt = tick; clockAt = t; }
    void stillThere() { aliveAt = tick; }
    /** Where I stood when a box behind some machine opened at last. */
    final Map<Long, Long> goodSide = new HashMap<>();
    /** Every place for that one is shut in, so it has to do. */ Goal shutIn;
    /** Where I climbed up from for the last pour, while the next one is done from up here as well. */ int[] perch;

    /** It was the big plan that the last stop ended, and nothing else was asked of me since. */
    private boolean wasPlan;
    private PlanRun planRun() { for (Task t : stack) if (t instanceof PlanRun p) return p; return null; }
    /** /bot plan start, status, pause, skip, next, castle, reset. */
    /** For a new build put in while the old one was at work. */
    public String carryOn() { return plan("start", null); }
    private String plan(String what, String id) {
        PlanRun r = planRun();
        switch (what) {
            case "start", "resume" -> {
                if (plan.steps.isEmpty()) return "I have no plan. " + plan.problem;
                if (recipes == null) return "the recipe file is not loaded: " + recipeProblem;
                plan.on = true;
                // a home from an earlier try, with nothing in it, that is not where the player wants it
                if (home != null && cfg.homeSpot != null && home.dim().equals("minecraft:overworld") && Places.about(this, cfg.homeSpot[0], cfg.homeSpot[1]) && Math.hypot(P.x(home.pos()) - cfg.homeSpot[0], P.z(home.pos()) - cfg.homeSpot[1]) > 60
                        && stations.built.isEmpty() && chests.all.values().stream().noneMatch(cr -> cr.dim.equals("minecraft:overworld") && !cr.items.isEmpty() && Math.hypot(P.x(cr.pos) - P.x(home.pos()), P.z(cr.pos) - P.z(home.pos())) < 24)) { event("note", "home is not where it should be, I move it"); home = null; plan.finished.remove("home"); }
                if (plan.start == null) { plan.start = Nav.feet(me, mem); plan.startDim = dim; }
                if (plan.castle == null && cfg.castleSpot != null && Places.about(this, cfg.castleSpot[0], cfg.castleSpot[2])) plan.castle = cfg.castleSpot.clone();
                if (r != null) { r.now(null); return "already working on it: " + r.note; }
                stop("replaced by the plan");
                push(new PlanRun(this), "the big plan");
                run = Run.RUNNING; woken = true;
                diary("Plan started.");
                save();
                return "started the plan, " + (plan.finished.size() + plan.skipped.size()) + " of " + plan.steps.size() + " steps are behind us";
            }
            case "pause", "stop" -> { plan.on = false; if (r != null) stop("plan paused"); diary("Plan paused."); save(); return "the plan is paused, /bot plan start goes on where it was"; }
            case "status" -> { return (plan.on ? "" : "Paused. ") + plan.finished.size() + " of " + plan.steps.size() + " steps done" + (plan.skipped.isEmpty() ? "" : ", " + plan.skipped.size() + " skipped") + ". " + (r != null ? "Now: " + r.note : new PlanRun(this).open()); }
            case "skip" -> {
                String s = id != null ? id : r != null && r.current() != null ? r.current().id : null;
                if (s == null || plan.steps.stream().noneMatch(x -> x.id.equals(s))) return "which step? /bot plan skip <step>";
                boolean at = r != null && r.current() != null && r.current().id.equals(s);
                if (at) while (stack.peek() != r) stack.pop().pause();
                nav.stop();
                if (r != null) r.skip(s); else { plan.skipped.add(s); save(); }
                return "skipped " + s;
            }
            case "redo" -> {
                if (id == null || plan.steps.stream().noneMatch(x -> x.id.equals(id))) return "which step? /bot plan redo <step>";
                plan.finished.remove(id); plan.skipped.remove(id); plan.parts.removeIf(q -> q.startsWith(id + "/")); save();
                if (r != null) r.now(null);
                return "once more: " + id;
            }
            case "next" -> { if (r == null) return "the plan is not running"; while (stack.peek() != r) stack.pop().pause(); nav.stop(); r.next(); return "leaving this step for later"; }
            case "castle" -> {
                int[] f = Nav.feet(me, mem);
                plan.castle = new int[] {Math.floorDiv(f[0] + 8, 16) * 16, f[1] - 1, Math.floorDiv(f[2] + 8, 16) * 16};
                if (r != null) r.now(null);
                save();
                return "the castle's north west corner is " + plan.castle[0] + " " + plan.castle[1] + " " + plan.castle[2] + " (nearest chunk corner). It reaches 96 blocks east and 64 south";
            }
            case "reset" -> { boolean sure = "sure".equals(id); if (!sure) return "this forgets all progress of the plan: /bot plan reset sure"; if (r != null) stop("plan reset"); int[] c = plan.castle; plan.reset(); plan.castle = c; save(); return "the plan starts from the beginning. Things we own still count"; }
            default -> { return "plan start, status, pause, skip, next, castle or reset"; }
        }
    }
    /** A question only the player (or Claude in the chat they talk to) may answer; the API is never asked. */
    void askPlayer(String text, List<String> options, String def, int seconds, Consumer<String> then) { human = true; try { ask(text, options, def, seconds, then); } finally { human = false; } }
    private boolean human;
    /** Ask Claude. The default is used when nobody answers in time, so the bot never waits for ever. */
    public void ask(String text, List<String> options, String def, int seconds, Consumer<String> then) {
        if (question != null) { then.accept(def); return; }
        question = new Question("q" + System.currentTimeMillis() + "_" + ++questionNo, text, options, def, tick + seconds * 20L, then, human);
        JsonObject q = base();
        q.addProperty("id", question.id); q.addProperty("text", text);
        JsonArray a = new JsonArray(); options.forEach(a::add);
        q.add("options", a); q.addProperty("default", def); q.addProperty("timeout_seconds", seconds); q.addProperty("status", "open");
        link.question(q);
        event("question", text, "question_id", question.id);
        say.accept(text + " (" + String.join("/", options) + ", default " + def + ")");
    }
    public boolean answer(String id, String choice) {
        if (question == null || id != null && !question.id.equals(id) || !question.options.contains(choice)) return false;
        Question q = question;
        question = null;
        JsonObject j = base();
        j.addProperty("id", q.id); j.addProperty("text", q.text); j.addProperty("status", "answered"); j.addProperty("answer", choice);
        link.question(j);
        q.then.accept(choice);
        return true;
    }

    // ---------------------------------------------------------------- the tick

    /** Look and listen. Also runs while the player plays, if allowed, so the bot learns the place. */
    public void perceive(double fovH, double fovV, double renderBlocks) {
        tick++; pulse();
        // the player went there himself in between: whatever lay there he has seen, and taken or left
        if (tick % 20 == 0 && run != Run.RUNNING && run != Run.DEAD && !me.dead() && graves.removeIf(g -> !g.moved && g.dim.equals(dim) && P.dist(g.at, me.x(), me.y(), me.z()) < 6)) { log("the player was at the place where I died himself: nothing to fetch there any more"); save(); }
        rift.tick();
        if (me.onGround()) { stoodAt = P.pack(P.floor(me.x()), me.footY(), P.floor(me.z())); }
        long real = System.nanoTime();
        if (lastReal != 0 && real - lastReal > 1_500_000_000L) log("the game stood still for " + (real - lastReal) / 100_000_000L / 10.0 + " s at " + place());
        lastReal = real;
        if (!me.dead() && me.eyesInWater()) { if (under++ % 40 == 20) log("under water: air " + me.air() + " of " + me.maxAir() + ", health " + Math.round(me.health()) + ", at " + place() + ", " + run + ", " + (status().length() > 160 ? status().substring(0, 160) : status())); }
        else under = 0;
        double range = me.blinded() ? 5 : Math.min(cfg.viewBlocks, renderBlocks);
        long gt = me.gameTime();
        vision.feel(mem, me.x(), me.y(), me.z(), gt);
        chart.tick();
        vision.look(mem, me.x(), me.eyeY(), me.z(), me.yaw(), me.pitch(), Math.min(125, fovH), fovV, range, gt, cfg.raysPerTick, (long) (cfg.visionMillis * 1e6));
        vision.attention.clear();
        // after a restart down in the mine: home is the last place under the sky that I know of
        if (tick % 20 == 0 && crumbs.isEmpty() && mine != null && mine.size() > 3 && mineDim.equals(dim) && me.hasSky() && !me.openSky() && P.y(mine.get(0)) - me.y() > 8) {
            // or better the stairs of my own mine, when I am still on them
            int near = -1; double nd = 9;
            for (int k = 0; k < mine.size(); k++) { double d = P.dist(mine.get(k), me.x(), me.y(), me.z()); if (d < nd) { nd = d; near = k; } }
            if (near >= 0) { crumbs.addAll(mine.subList(0, near + 1)); skyPos = mine.get(0); }
        }
        if (skyPos == Long.MIN_VALUE && tick % 20 == 0 && me.hasSky() && !me.openSky() && home != null && home.dim().equals(me.dimension()) && P.y(home.pos()) - me.y() > 8) skyPos = home.pos();
        vision.radar = cfg.mapAnimals && !Tasks.Surface.deep(this) && (me.openSky() || !me.hasSky() || me.y() > 55) ? 64 : 0;
        if (tick % 2 == 0) vision.lookForEntities(mem, me.x(), me.eyeY(), me.z(), me.yaw(), me.pitch(), fovH, fovV, Math.min(range, 64), cfg.hearing, tick);
        been.add(P.pack(P.floor(me.x()) >> 4, 0, P.floor(me.z()) >> 4));
        floods();
        if (tick % 10 == 0) tread();
        freshSeen.clear();
        if (!mem.fresh.isEmpty()) {
            for (long p : mem.fresh) { freshSeen.add(p); if (freshSeen.size() >= 256) break; }
            mem.fresh.clear();
            report(freshSeen);
        }
        if (tick % 40 == 0 && !me.dead()) {
            upTop = me.hasSky() && me.openSky();
            usefulNow = 0;
            for (ItemView i : me.bag()) if (!i.empty()) usefulNow += i.maxDamage > 0 && !i.id.startsWith("minecraft:wooden_") ? 2 : i.nutrition > 3 && i.count > 2 || i.id.endsWith("_ingot") || i.id.startsWith("minecraft:raw_iron") || i.id.endsWith("torch") || Names.isLog(i.id) && i.count > 5 ? 1 : 0;
        }
        if (tick % 40 == 0 && !me.dead()) { lastBag = new HashMap<>(); for (ItemView i : me.bag()) if (!i.empty()) lastBag.merge(i.id, i.count, Integer::sum); lastCarried = carried(); valuables = false; for (ItemView i : me.bag()) if (!i.empty() && i.maxDamage > 0 && i.id.matches(".*(iron|diamond|netherite)_.*")) valuables = true; }
        if (tick % 10 == 0 && me.onGround() && me.hasSky() && me.openSky() && !inPit()) skyPos = P.pack(P.floor(me.x()), me.footY(), P.floor(me.z()));
        if (tick % 4 == 0) crumb();
        if (tick % 4 == 0) mark();
        if (tick % 40 == 0) borders();
        if (tick % 100 == 50 && !me.dead()) {
            List<Long> guns = new ArrayList<>(); scanNear(i -> i.id.equals(Build.CANNON), 40, (p, d) -> guns.add(p));
            for (Chests.Rec r : chests.all.values()) if (r.pos != Chests.PACK && r.dim.equals(dim) && P.dist(r.pos, me.x(), me.y(), me.z()) < 28 && !Chests.terminal(r)) { boolean q = false; for (long g : guns) q |= far(r.pos, g) < 9; if (q != r.supply) { r.supply = q; chests.dirty = true; } }
        }
        // a chest he has carried off is no store any more: what I see is gone I do not count on
        if (tick % 100 == 0) chests.all.values().removeIf(r -> r.pos != Chests.PACK && r.dim.equals(dim) && P.dist(r.pos, me.x(), me.y(), me.z()) < 28 && mem.known(P.x(r.pos), P.y(r.pos), P.z(r.pos)) && mem.info(P.x(r.pos), P.y(r.pos), P.z(r.pos)).is(Cells.AIR));
        // the two halves of a big chest are one: the half that was written down by itself goes
        if (tick % 100 == 0) chests.all.values().removeIf(r -> r.pos != Chests.PACK && r.dim.equals(dim) && mem.known(P.x(r.pos), P.y(r.pos), P.z(r.pos)) && mem.info(P.x(r.pos), P.y(r.pos), P.z(r.pos)).id.contains("chest") && Chests.canonical(mem, r.pos) != r.pos && chests.get(dim, Chests.canonical(mem, r.pos)) != null);
        if (tick % 20 == 0 && !me.dead()) {
            // the backpack goes where I go; without one there is nothing in it
            Chests.Rec pk = chests.pack();
            if (pk != null && !me.hasPack()) { if (++unworn > 3) { chests.forget(dim, Chests.PACK); packAt = 0; } }
            else { unworn = 0; if (pk != null) pk.dim = dim; }
        }
        if (tick % 20 == 0) { herds(); lairs(); }
        if (tick % 60 == 0) caves();
        hands.watch();
        if (!Double.isNaN(lastYaw)) turned = turned * 0.9992 + Head.wrap(me.yaw() - lastYaw);
        lastYaw = me.yaw();
        if (tick % 20 == 0 && store != null) store.around(me.x(), me.z());
        if (tick % 1200 == 0) { save(); avoid.values().removeIf(v -> v < tick); }
        if (chests.dirty && tick % 20 == 0) { chests.dirty = false; link.chests(chests.toJson()); }
    }
    private long lastReal;
    /** Ticks in a row with the eyes under water. */
    int under;
    private String place() { return P.floor(me.x()) + " " + P.floor(me.y()) + " " + P.floor(me.z()); }
    private final Map<String, Long> reported = new HashMap<>();
    private void report(List<Long> l) {
        for (long p : l) {
            Cells.Info i = mem.info(P.x(p), P.y(p), P.z(p));
            if (!i.is(Cells.ORE | Cells.CONTAINER | Cells.SPAWNER | Cells.PORTAL)) continue;
            String k = i.id + "@" + (P.x(p) >> 4) + "," + (P.z(p) >> 4); // one line per kind and chunk
            if (reported.size() > 5000) reported.clear();
            if (reported.putIfAbsent(k, tick) == null) event(i.is(Cells.ORE) ? "found_ore" : i.is(Cells.CONTAINER) ? "found_container" : "found_structure", i.id + " at " + P.str(p));
        }
    }

    /** Orders and questions. Runs even when paused or stopped. */
    public void listen(String blocked) {
        leaving.tick(blocked);
        if (waitSay > 0 && tick >= waitSay) { if (run == Run.PAUSED && !stack.isEmpty()) { int n = queue.size() + 1; say.accept((n == 1 ? "1 job waits" : n + " jobs wait") + " until you let go of the mouse and keys"); } waitSay = -1; }
        for (String line : link.orders()) {
            if (line.startsWith("#")) { event("note", "orders already in commands.jsonl when the game started were skipped"); continue; }
            try {
                Orders.Order o = Orders.fromJson(line);
                if (!cfg.linkCommands) { result(o.id, "rejected", "link_commands is off in the config"); continue; }
                if (blocked != null && !Set.of("stop", "need", "status", "where", "leave", "quit").contains(o.task)) { result(o.id, "rejected", blocked); continue; }
                if (run == Run.DEAD && o.task.equals("plan") && "start".equals(o.s("what"))) { plan.on = true; wantLife = true; result(o.id, "done", "getting up again first, then on with the plan"); continue; }
                if (run == Run.DEAD && !Set.of("need", "status", "where", "leave", "quit").contains(o.task)) { result(o.id, "rejected", "the player is dead"); continue; }
                String r;
                try { r = order(o); } catch (RuntimeException e) { result(o.id, "failed", e.toString()); continue; }
                boolean job = !Set.of("stop", "pause", "resume", "status", "sethome", "map", "need", "plan", "where", "leave", "quit").contains(o.task);
                result(o.id, job ? "accepted" : "done", r);
            } catch (Orders.Named e) { result(e.id, "rejected", e.getMessage()); }
            catch (Orders.Bad e) { event("bad_order", e.getMessage()); }
        }
        String a = link.answer();
        if (a != null && question != null) try {
            JsonObject j = JsonParser.parseString(a).getAsJsonObject();
            if (!answer(j.get("id").getAsString(), j.get("answer").getAsString())) event("note", "answer.json did not match the open question or its options");
        } catch (RuntimeException e) { event("note", "answer.json is not valid"); }
        if (oracle != null) oracle.poll();
        if (question != null && tick > question.deadline) {
            Question q = question;
            // before falling back on the default, see whether Claude has a better idea
            if (!q.human && !q.id.equals(askedApi) && oracle != null && oracle.problem() == null && blocked == null) {
                askedApi = q.id;
                question = new Question(q.id, q.text, q.options, q.def, tick + 1200, q.then, false);
                consult(q.text, q.options, r -> { if (question != null && question.id.equals(q.id)) answer(q.id, r.error.isEmpty() ? r.choice : q.def); });
            } else answer(q.id, q.def);
        }
        if (tick % 20 == 0) link.state(stateJson(blocked));
    }

    /** Set when the player gave the bot a key file. */
    public Oracle oracle;
    private String askedApi = "";
    /** Ask the API and write down what it cost. */
    void consult(String text, List<String> options, Consumer<Oracle.Reply> then) {
        diary("Asked Claude: " + text);
        oracle.ask(brief(), text, options, r -> {
            diary(r.error.isEmpty() ? "Claude: " + (r.choice.isEmpty() ? "" : r.choice + ". ") + r.text + (r.order == null ? "" : " First: " + r.order.task + " " + r.order.args) + " (" + r.in + " + " + r.out + " tokens, call " + oracle.used() + " of " + cfg.claudeCalls + " today)" : "Claude did not help: " + r.error);
            then.accept(r);
        });
    }
    /** /bot ask: free text typed by the player at this keyboard. */
    public String askClaude(String text) {
        if (oracle == null) return "Claude is not set up";
        String no = oracle.problem();
        if (no != null) return "I cannot ask Claude: " + no;
        if (text.isBlank() || text.length() > 400) return "ask something of 1 to 400 letters";
        consult(text, List.of(), r -> {
            if (!r.error.isEmpty()) { say.accept("Claude did not answer: " + r.error); return; }
            say.accept("Claude: " + r.text);
            if (r.order != null && run != Run.PAUSED && run != Run.DEAD) { r.order.mode = stack.isEmpty() ? "replace" : "push"; say.accept(order(r.order)); }
        });
        return "asking Claude";
    }
    /** The state in a few hundred words. Only ids and numbers: no names of players or worlds, no chat, no sign, book or chest titles. */
    JsonObject brief() {
        JsonObject o = new JsonObject();
        o.addProperty("dimension", dim); o.addProperty("position", P.floor(me.x()) + " " + P.floor(me.y()) + " " + P.floor(me.z()));
        if (home != null) o.addProperty("home", home.dim + " " + P.str(home.pos));
        o.addProperty("health", Math.round(me.health())); o.addProperty("food", me.food()); o.addProperty("armor", me.armor()); o.addProperty("daylight", me.dayTime() < 12700 || me.dayTime() > 23000); o.addProperty("free_slots", bag.free());
        JsonObject inv = new JsonObject();
        Map<String, Integer> m = new TreeMap<>();
        for (ItemView i : me.bag()) if (!i.empty()) m.merge(i.id, i.count, Integer::sum);
        m.forEach(inv::addProperty);
        o.add("bag", inv);
        JsonObject ch = new JsonObject();
        chests.totals(dim).entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(40).forEach(e -> ch.addProperty(e.getKey(), e.getValue()));
        o.add("chests", ch);
        JsonArray ms = new JsonArray();
        for (Stations.Built s : stations.built) ms.add(s.id + (s.trouble.isEmpty() ? s.tested ? " works" : " untested" : " broken"));
        o.add("machines", ms);
        JsonArray th = new JsonArray();
        for (Sighting s : threats.hostile) if (th.size() < 8) th.add(Names.path(s.type) + " " + Math.round(s.dist(me.x(), me.y(), me.z())));
        o.add("monsters", th);
        Set<String> seen = new TreeSet<>();
        for (int v : mem.notable.values()) if (seen.size() < 40) seen.add(mem.cells().info(v).id);
        JsonArray se = new JsonArray(); seen.forEach(se::add); o.add("blocks_seen", se);
        if (!plan.steps.isEmpty()) { JsonArray f = new JsonArray(); plan.finished.forEach(f::add); o.add("plan_finished", f); }
        return o;
    }
    /** Decide what to do with the hands. Only call when running and allowed. */
    private Trips trips;
    public void act(Out out) {
        decide(out);
        if (survival != null && run == Run.RUNNING) { if (trips == null) trips = new Trips(this); trips.tick(out); }
        // out of its depth with nothing to swim for: keep afloat rather than sink while thinking
        if (run == Run.RUNNING && me.inWater() && stack.stream().noneMatch(t -> t instanceof Tasks.Kelp || t.name.equals("mine") || t.name.equals("way_back")) && !hands.busy() && !out.sneak && !out.jump && !out.attackHold && me.menu() == null && (nav.state != Nav.State.MOVING || nav.path.isEmpty()) && me.y() - P.floor(me.y()) < 0.95 && PathSearch.wet(mem.info(P.floor(me.x()), P.floor(me.y() - 0.4), P.floor(me.z())))) out.jump = true;
        respect(out);
        if (me.riding()) { // in a boat there are no edges; crouching gets me out, so never by accident, and at once when nobody steers
            boolean steered = hasTask("sail") && run == Run.RUNNING;
            out.jump = false; out.sneak = tick - getOut < 3 || run == Run.RUNNING && !steered && tick - sailing > 40;
            peek = null; wasX = me.x(); wasY = me.y(); wasZ = me.z(); wasTick = tick; goes = false; runs = false; return;
        }
        if (tick - entering < 3) { peek = null; wasX = me.x(); wasY = me.y(); wasZ = me.z(); wasTick = tick; goes = out.fwd; runs = out.sprint; return; } // into a portal on purpose
        peek = null;
        if (run == Run.RUNNING && out.jump && !leap && me.onGround() && !me.inWater() && overEdge(out)) out.jump = false;
        if (run == Run.RUNNING && !leap && !me.inWater() && deadlyAhead(out) && peek != null && peeked < 40) {
            // too dark to see a floor there: stop at the edge and look down before the next step
            peeked++;
            out.still(); out.sneak = true; out.lookAt(me, peek[0] + 0.5, peek[1] + 0.9, peek[2] + 0.5); out.precise = true; out.attackHold = false;
            attend(peek[0] + 0.5, peek[1] + 0.9, peek[2] + 0.5);
        } else if (run == Run.RUNNING && !leap && deadlyAhead(out)) { out.still(); out.sneak = true; nav.danger(); }
        if (run == Run.RUNNING && !leap) undermine(out);
        if (run == Run.RUNNING && !leap) brake(out);
        wasX = me.x(); wasY = me.y(); wasZ = me.z(); wasTick = tick;
        goes = out.fwd || out.back || out.left || out.right; runs = out.sprint;
    }
    /** Whatever job or reflex is moving us: never walk into lava, fire or a deadly drop that is in plain sight. */
    private int[] peek;
    /** Stepping into a portal: the last tick of it. */
    long havenAt;
    long entering = -99, covering = -99, noSail, sailing = -99, getOut = -99;
    private int peeked;
    /** A running jump carries four blocks: is there ground to land on, or a cliff? */
    private boolean overEdge(Out out) {
        if (!out.fwd || nav.at < nav.path.size() && nav.path.get(nav.at).kind == PathSearch.Kind.GAP) return false;
        double a = Math.toRadians(me.yaw()), dx = -Math.sin(a), dz = Math.cos(a);
        int y = me.footY();
        for (double r = 1; r <= (out.sprint ? 4.6 : 2.2); r += 0.6) {
            int x = P.floor(me.x() + dx * r), z = P.floor(me.z() + dz * r), d = -1;
            if (mem.info(x, y + 1, z).height > 0) return false; // a wall stops me before that
            while (d <= 5 && mem.info(x, y - d, z).height <= 0 && !mem.info(x, y - d, z).is(Cells.WATER) && mem.known(x, y - d, z)) d++;
            if (d > 4 || d > 1 && !mem.known(x, y - d, z)) return true;
        }
        return false;
    }
    private double wasX, wasY, wasZ;
    private long wasTick;
    /** Something to stand on, or water, at most four blocks under a body at this place. */
    private boolean carried(double x, double y, double z) {
        for (int c = 0; c < 4; c++) {
            int cx = P.floor(x + (c < 2 ? -0.27 : 0.27)), cz = P.floor(z + (c % 2 == 0 ? -0.27 : 0.27)), fy = P.floor(y + 0.2);
            for (int d = 0; d <= 4; d++) {
                Cells.Info i = mem.info(cx, fy - d, cz);
                if (d == 0 && i.height >= 1) break; // a wall beside me carries nobody
                if (i.height > 0 || i.is(Cells.WATER | Cells.CLIMB)) return true;
                if (!mem.known(cx, fy - d, cz)) break;
            }
        }
        return false;
    }
    /** The next cell of the way, and its floor has been seen. */
    private boolean sound(double x, double y, double z) {
        if (nav.state != Nav.State.MOVING || nav.at >= nav.path.size()) return false;
        PathSearch.Step t = nav.path.get(nav.at);
        return P.floor(x) == t.x && P.floor(z) == t.z && t.kind != PathSearch.Kind.BRIDGE
                && (y - t.y < 4.5 && mem.known(t.x, t.y - 1, t.z) && !Double.isNaN(PathSearch.floorY(mem, t.x, t.y, t.z))
                 || t.kind == PathSearch.Kind.DROP && y - t.y < 15 && PathSearch.wet(mem.info(t.x, t.y, t.z)) && (y - t.y < 4.5 || PathSearch.lake(mem, t.x, t.y, t.z))); // a jump into deep water
    }
    private boolean floored(double x, double y, double z) {
        int cx = P.floor(x), cz = P.floor(z), fy = P.floor(y + 0.2);
        for (int d = 0; d <= 4 && mem.known(cx, fy - d, cz); d++) { Cells.Info i = mem.info(cx, fy - d, cz); if (i.height > 0 || i.is(Cells.WATER | Cells.CLIMB)) return true; }
        return false;
    }
    /** The swing of the last steps or of a jump goes on after the keys are let go. When it would carry me over a deadly edge: crouch, that holds on to the edge, and in the air steer back. */
    private void brake(Out out) {
        if (me.onGround() && !me.inWater() && !me.climbing() && !floored(me.x(), me.y(), me.z()) && !(nav.state == Nav.State.MOVING && nav.at < nav.path.size() && nav.path.get(nav.at).kind == PathSearch.Kind.GAP) && !sound(me.x(), me.y(), me.z())) { out.sneak = true; out.sprint = false; out.jump = false; } // hanging over the edge already
        if (tick - wasTick != 1 || me.inWater() || me.inLava() || me.climbing() || me.menu() != null && !me.onGround()) return;
        if (nav.state == Nav.State.MOVING && nav.at < nav.path.size() && nav.path.get(nav.at).kind == PathSearch.Kind.GAP) return;
        double vx = me.x() - wasX, vz = me.z() - wasZ, v = Math.hypot(vx, vz);
        double f = (out.fwd ? 1 : 0) - (out.back ? 1 : 0), s = (out.left ? 1 : 0) - (out.right ? 1 : 0), l = Math.hypot(f, s), ya = Math.toRadians(me.yaw());
        if (v > 1.2 || v < 0.02 && l == 0) return;
        if (l > 0 && me.onGround()) { vx += 0.13 * (s * Math.cos(ya) - f * Math.sin(ya)) / l; vz += 0.13 * (f * Math.cos(ya) + s * Math.sin(ya)) / l; }
        double x = me.x(), y = me.y(), z = me.z();
        if (sound(x + vx * 1.6, y, z + vz * 1.6)) return;
        if (me.onGround()) {
            if (carried(x + vx * 1.6, y, z + vz * 1.6)) return;
            out.sneak = true; out.sprint = false; out.jump = false;
            return;
        }
        if (carried(x + vx * 3, y, z + vz * 3)) return;
        // on the way to a floor that has been seen: that jump goes on
        if (nav.state == Nav.State.MOVING && nav.at < nav.path.size()) { PathSearch.Step t = nav.path.get(nav.at); if (t.y <= y + 1.1 && Math.hypot(t.x + 0.5 - x, t.z + 0.5 - z) < 1.7 && mem.known(t.x, t.y - 1, t.z) && !Double.isNaN(PathSearch.floorY(mem, t.x, t.y, t.z))) return; }
        double bd = 1.7; double[] to = null;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            double cx = P.floor(x) + dx + 0.5, cz = P.floor(z) + dz + 0.5, d = Math.hypot(cx - x, cz - z);
            if (d >= bd || !carried(cx, y, cz)) continue;
            bd = d; to = new double[] {cx, cz};
        }
        if (to == null) return;
        out.still(); out.sneak = true; out.move(me, to[0] - x, to[1] - z);
    }
    /** The block I stand on is the last one to dig when there is nothing below it: that is how one falls to death with a pickaxe in hand. */
    private void undermine(Out out) {
        if (!out.attackHold && !out.attackTap || !me.onGround() || me.inWater()) return;
        Avatar.Cross c = me.cross();
        int y = P.floor(me.y() - 0.05);
        if (c == null || !c.block() || c.y() != y) return;
        boolean mine = false, other = false;
        for (int k = 0; k < 4; k++) {
            int x = P.floor(me.x() + (k < 2 ? -0.29 : 0.29)), z = P.floor(me.z() + (k % 2 == 0 ? -0.29 : 0.29));
            if (x == c.x() && z == c.z()) mine = true; else if (mem.info(x, y, z).height > 0) other = true;
        }
        if (!mine || other) return;
        boolean hole = false;
        for (int d = 1; d <= 4; d++) {
            Cells.Info i = mem.info(c.x(), y - d, c.z());
            if (i.is(Cells.LAVA)) { hole = true; break; }
            if (!mem.known(c.x(), y - d, c.z())) { hole = d > 1 || !me.hasSky(); break; }
            if (i.height > 0 || i.is(Cells.WATER)) return;
            hole = d >= 3;
        }
        if (!hole) return;
        out.attackHold = out.attackTap = false;
        long p = P.pack(c.x(), c.y(), c.z());
        if (!me.hasSky() && !scaffold.contains(p) && brink.getOrDefault(p, 0L) <= tick) { brink.put(p, tick + 2400); care = null; nav.stop(); }
        if (avoid.getOrDefault(p, 0L) < tick) { avoid.put(p, tick + 12000); log("not that one: I stand on it and there is nothing below"); if (!stack.isEmpty() && stack.peek().name.equals("mine")) stack.peek().deadline = 0; nav.stop(); }
    }
    private boolean deadlyAhead(Out out) {
        double f = (out.fwd ? 1 : 0) - (out.back ? 1 : 0), s = (out.left ? 1 : 0) - (out.right ? 1 : 0), l = Math.hypot(f, s);
        if (l == 0 || !me.onGround() || me.inLava() || out.jump && nav.at < nav.path.size() && nav.path.get(nav.at).kind == PathSearch.Kind.GAP) return false;
        double a = Math.toRadians(me.yaw()), dx = (s * Math.cos(a) - f * Math.sin(a)) / l, dz = (f * Math.cos(a) + s * Math.sin(a)) / l;
        int y = me.footY(), hx = P.floor(me.x()), hz = P.floor(me.z());
        if (mem.info(hx, y, hz).is(Cells.HURT)) return false; // already in it, let the escape work
        boolean pit = nav.at < nav.path.size() && nav.path.get(nav.at).kind == PathSearch.Kind.GAP;
        if (tick % 20 == 0 && peeked > 0 && peek == null) peeked -= 5;
        for (double r = 0.35; r <= 0.95; r += 0.3) {
            int x = P.floor(me.x() + dx * r), z = P.floor(me.z() + dz * r);
            if (x == hx && z == hz) continue;
            for (int d = -1; d <= 24; d++) {
                Cells.Info i = mem.info(x, y - d, z);
                // crouching nobody goes over an edge, whatever lies below: that is how a bridge over lava is built
                if (d >= 1 && out.sneak && !out.jump && i.is(Cells.LAVA)) break;
                if (d >= 0 && i.is(Cells.LAVA) || d <= 1 && i.is(Cells.HURT) && (d > 0 || i.height <= 0) && !(d == 1 && i.height > 0.8 && mem.info(hx, y - 1, hz).is(Cells.HURT))) return !pit || d < 1;
                if (d >= 0 && i.is(Cells.WATER | Cells.CLIMB)) break;
                if (i.height > 0 && d >= 0) { if (d > 5 && r < 0.7 && !pit && !out.sneak) return true; break; }
                // the very floor I am about to step on has never been seen
                if (d == 1 && !mem.known(x, y - 1, z) && r < 0.7 && !pit && !out.sneak && me.hasSky() && !me.openSky() && mem.info(x, y, z).height <= 0) { if (peeked < 40) { peek = new int[] {x, y - 1, z}; return true; } return true; }
                // open air below and no bottom in sight: a cliff until proven otherwise
                if (d > 0 && !mem.known(x, y - d, z)) { if (d >= (survival.doing.isEmpty() ? 2 : 4) && r < 0.7 && !pit && !out.sneak) return true; break; }
            }
        }
        return false;
    }
    private void decide(Out out) {
        if (run != Run.RUNNING) return;
        beat();
        if (me.dead()) { died("unknown"); return; }
        taken = true;
        pushSide = true;
        boolean busy;
        try { busy = survival.tick(out); } finally { pushSide = false; }
        if (busy) {
            aliveAt = tick;
            shutKept(survival.doing.isEmpty() ? "something else comes first" : survival.doing);
            if (!stack.isEmpty() && !interrupted) { stack.peek().pause(); interrupted = true; }
            return;
        }
        interrupted = false;
        clock();
        if (bag.fetching()) { out.clear(); return; }
        // our own inventory left open by a job that was cut short: nothing else works while it is up
        MenuView w = me.menu();
        if (w == null || !w.kind.equals("inventory")) openFor = 0;
        else {
            long h = 7; for (ItemView i : me.bag()) h = h * 31 + (i.empty() ? 0 : i.id.hashCode() + i.count);
            // laying out a recipe one by one moves things from the hand to the grid, and nothing in the bag
            for (ItemView i : w.slots) h = h * 31 + (i.empty() ? 0 : i.id.hashCode() + i.count);
            h = h * 31 + (w.carried.empty() ? 0 : w.carried.id.hashCode() + w.carried.count);
            if (h != openHash) { openHash = h; openFor = 0; }
            if (++openFor > 80) { openFor = 0; log("closing the inventory, nobody is using it"); me.closeMenu(); return; }
        }
        if (stack.isEmpty()) {
            if (leaving.closing()) { push(new Leave.Wind(this), "it is soon time to leave"); return; }
            Orders.Order o = queue.poll();
            if (o == null && !plan.on) { Task n = leaving.next(); if (n != null) { push(n, "the next on his list"); return; } }
            if (o == null && plan.on && !plan.steps.isEmpty() && recipes != null) { push(new PlanRun(this), "the big plan"); return; }
            if (o == null) { // no job: stand by, still looking after ourselves
                aliveAt = tick; // standing about with nothing to do is not being stuck: the next order starts fresh
                rest(out);
                if (!idle) { idle = true; event("idle", "nothing left to do, standing by"); }
                return;
            }
            Task t = Orders.build(this, o);
            t.orderId = o.id.isEmpty() ? null : o.id;
            push(t, "queued order");
        }
        idle = false;
        // a job with a time limit takes everything it started down with it
        for (Task late : new ArrayList<>(stack)) if (tick > late.deadline && question == null) { while (stack.peek() != late) stack.pop().pause(); nav.stop(); break; }
        // what a job higher up waits for has just come into view: whatever it had started ends here
        for (Task q : stack) if (q.watch != null && q != stack.peek()) {
            boolean hit = false;
            for (long p : freshSeen) if (q.watch.test(p)) { hit = true; break; }
            if (hit) { q.watch = null; while (stack.peek() != q) stack.pop().pause(); nav.stop(); log("in view: what " + q.name + " needs"); }
            break;
        }
        if (dropTo != null && !stack.isEmpty() && !stack.peek().name.equals("travel")) {
            String keep = dropTo; dropTo = null;
            if (hasTask(keep) && !hasTask("raid")) { while (!stack.peek().name.equals(keep)) stack.pop().pause(); nav.stop(); log("out of there: what I was doing on the other side ends here"); }
        }
        int give = pacing(stack.peek());
        if (give > 0) {
            // the job itself, and when that was no help, whoever keeps asking for it as well
            puzzle("pacing"); event("pacing", "I walk up and down and get nowhere: " + stack.peek().describe());
            for (int i = 1; i < give && stack.size() > 2; i++) stack.pop().pause();
            stack.peek().deadline = 0;
        }
        if (tick % 200 == 7) stations.again(tick);
        jobs.tick(stack);
        int lost = barren();
        if (lost > 0) {
            Task q = stack.peek();
            puzzle("barren"); event("barren", "a minute and nothing new to show for it, whatever the reason: leaving " + q.describe() + " at " + P.floor(me.x()) + " " + P.floor(me.y()) + " " + P.floor(me.z()));
            for (Task u : stack) if (u.target != null) { long p = P.pack(P.floor(u.target[0]), P.floor(u.target[1]), P.floor(u.target[2])); for (int dy = -2; dy <= 2; dy++) avoid.put(P.pack(P.x(p), P.y(p) + dy, P.z(p)), tick + 24000); break; }
            for (int i = 1; i < lost && stack.size() > 2; i++) stack.pop().pause();
            nav.stop();
            stack.peek().deadline = 0;
        }
        if (tick < waitUntil) { aliveAt = tick; lookAround(out); return; }
        shutIn();
        Task t = stack.peek();
        if (keptOpen != Long.MIN_VALUE) {
            if (me.menu() == null) keptOpen = Long.MIN_VALUE;
            else {
                // working out what comes next may take a slow computer a second or two: that is no reason to shut it and open it again
                boolean thinks = t instanceof Work.Get g && g.thinks(), at = t instanceof Tasks.AtBox;
                if (!thinks && !at) keptIdle++;
                String why = !at && !Set.of("get", "cannon").contains(t.name) ? "next is " + t.name : tick - keptAt > 100 ? (thinks ? "planning" : t.name) + " took " + (tick - keptAt) + " ticks" : keptIdle > 12 ? "nothing to do there for " + keptIdle + " ticks, " + t.name : "";
                if (!why.isEmpty()) { shutKept(why); waitUntil = Math.max(waitUntil, tick + 4); return; }
            }
        }
        Task.R r;
        if (t.lost()) { t.note = "that was in " + t.born; nav.stop(); r = Task.R.FAIL; }
        else if (t.refused != null) { t.note = t.refused; r = Task.R.FAIL; }
        else if (tick > t.deadline) { if (t.name.equals("goto") || t.name.equals("travel") || t.name.equals("way_down")) puzzle("too long"); t.note = "it took too long: " + t.describe(); r = Task.R.FAIL; }
        else if (++t.active > 4800 && SMALL.contains(t.name)) { t.note = "it took too long: " + t.describe() + (nav.why.isEmpty() ? "" : " (" + nav.why + ")"); event("too_long", t.note + " at " + P.floor(me.x()) + " " + P.floor(me.y()) + " " + P.floor(me.z())); r = Task.R.FAIL; }
        else try { r = stuck(t) ? Task.R.FAIL : t.tick(out); }
        catch (RuntimeException | StackOverflowError | LinkageError e) { log("job " + t.name + " broke: " + e + " at " + (e.getStackTrace().length > 0 ? e.getStackTrace()[0] : "?")); t.note = "internal error: " + e; r = Task.R.FAIL; }
        if (r == Task.R.RUN) return;
        // walked for ages and still not there: what is in that chest does not count for a good while
        if (r == Task.R.FAIL && t.note.startsWith("it took too long") && t instanceof Tasks.AtBox q && q.box != Long.MIN_VALUE && q.box != Chests.PACK && P.dist(q.box, me.x(), me.y(), me.z()) > 12) { missed(q.box); if (chestOff.getOrDefault(q.box, 0L) - tick > 1000) chestOff.put(q.box, tick + 12000); }
        if (stack.peek() == t) stack.pop();
        if (after != null) { Task n = after; after = null; if (stack.size() < 12) push(n, "on the same trip"); }
        // anything that took long is written down with its reason: that is where time can be won
        if (tick - t.startTick > 900 && !t.name.equals("plan")) log("took " + (tick - t.startTick) / 20 + " s (" + t.active / 20 + " itself): " + t.describe() + (stack.isEmpty() ? "" : " < " + stack.peek().describe()));
        t.pause();
        nav.stop();
        boolean ok = r == Task.R.DONE; if (t instanceof Feeder f) f.over = true;
        jobs.ended(t, ok ? "done" : "failed");
        if (!ok && t.name.equals("way_back")) noClimb = Math.max(noClimb, tick + 2400);
        if (t.orderId != null) {
            result(t.orderId, ok ? "done" : "failed", t.note);
            event(ok ? "task_done" : "task_failed", t.describe());
        } else if (stack.isEmpty()) event(ok ? "task_done" : "task_failed", t.describe());
        else log((ok ? "done " : "failed ") + t.describe());
        // the same thing asked for over and over, each time over in an instant: a moment's rest before the caller goes on
        if (!stack.isEmpty() && t.active <= 5 && tick - quickAt < 8 && t.name.equals(quickName)) { if (++quicks >= 3) { quicks = 0; waitUntil = tick + 20; } }
        else quicks = t.active <= 5 ? 1 : 0;
        quickAt = tick; quickName = t.name;
        if (stack.isEmpty()) say.accept((ok ? "Done: " : "Could not finish: ") + t.describe());
        else if (!t.side) stack.peek().childDone(t, ok);
    }
    private long quickAt, waitUntil;
    private int quicks;
    private String quickName = "";
    private boolean interrupted;
    private boolean idle;
    // --- the watchdog: a job that neither moves, nor changes the bag, nor breaks or places anything is not working
    private Task watched;
    private long aliveAt, bagSum;
    private double wx, wy, wz;
    private int wcell;
    /** Jobs that are over in a minute when all goes well. Walking to and fro for ever looks like work to the watchdog, so these have a limit as well. */
    private static final Set<String> SMALL = Set.of("craft_step", "place", "mine", "visit", "withdraw", "deposit", "collect", "apply", "strip", "bench", "count_out", "fill", "pour", "use_on", "throw_away", "wear");
    /** Is what I am at right now something for the open, far from home? */
    /** A sword or an axe that still holds. */
    boolean armed() { return bag.count(i -> (i.kind.equals("sword") || i.kind.equals("axe")) && i.left() > 1) > 0; }
    /** Working through the night is for those who can defend themselves. */
    /** Out in the open at night only in armour. 32 of 51 deaths up there came at night, most of them with next to nothing on, on the way to a furnace or a chest. Under ground the night is as good as the day. */
    boolean nightWork() { return cfg.night.equals("work") && armed() && me.health() > 8; }
    /** Next to nothing on: whatever there is to do up there waits for the light, or is done from a hole in the ground. */
    boolean bareNight() { return BARE_NIGHT && nightWork() && me.armor() < BARE; }
    public static boolean BARE_NIGHT = Boolean.getBoolean("barenight");
    static final int BARE = Integer.getInteger("BARE", 8);
    /** Not ready for anything below the surface yet: no weapon, or nothing better than a wooden pickaxe. */
    boolean green() { return !armed() || bag.count(i -> i.kind.equals("pickaxe") && !i.id.contains("wooden") && !i.id.contains("golden") && i.left() > 1) == 0; }
    /** Down in a hole or a ravine, by the lie of the land around it. */
    boolean hollow(int x, int y, int z) {
        if (!me.hasSky()) return false;
        int[] h = new int[20];
        int n = 0;
        for (int r = 12; r <= 36; r += 12) for (int k = 0; k < 6; k++) { int v = chart.height(x + (int) (Math.cos(k * Math.PI / 3 + r) * r), z + (int) (Math.sin(k * Math.PI / 3 + r) * r)); if (v != Integer.MIN_VALUE) h[n++] = v; }
        if (n < 8) return skyPos != Long.MIN_VALUE && y < P.y(skyPos) - 8;
        Arrays.sort(h, 0, n);
        return y < h[n / 2] - 7;
    }
    private long thriftAt = -999;
    private boolean thrift = true;
    /** Less than a stack of iron to my name: stone tools do for plain rock. */
    boolean thrifty() {
        if (tick - thriftAt > 200) { thriftAt = tick; Map<String, Integer> o = owned(true); thrift = o.getOrDefault("minecraft:iron_ingot", 0) + o.getOrDefault("minecraft:raw_iron", 0) + 9 * o.getOrDefault("minecraft:iron_block", 0) < 64; }
        ItemView.rich = !thrift;
        return thrift;
    }
    boolean surfaceJob() {
        for (Task t : stack) {
            if (t instanceof Tasks.Gather g) return g.surface();
            if (Set.of("hunt", "kelp", "catch_blaze", "portal", "recover_items", "forage", "build", "station", "claim").contains(t.name)) return t.name.equals("hunt") && ((Tasks.Hunt) t).daylight();
        }
        return false;
    }
    // --- pacing: always on the move, but nowhere new and nothing gained
    private final Map<Long, Long> trod = new HashMap<>();
    private long news;
    private int paced; private long roundAt;
    private long pacedSum;
    /** How many jobs to give up because we only walk up and down. 0 when all is well. */
    private int pacing(Task t) {
        if (tick % 10 != 0) return 0;
        Long last = trod.put(P.pack(P.floor(me.x()) >> 2, me.footY() >> 2, P.floor(me.z()) >> 2), tick); // one block further to the side is nothing new
        if (tick % 1200 == 0) trod.values().removeIf(v -> tick - v > 7200);
        long sum = 0;
        for (ItemView i : me.bag()) sum = sum * 31 + (i.empty() ? 0 : i.id.hashCode() + i.count * 7L);
        if (last == null || sum != pacedSum || me.menu() != null || t.patient() || t instanceof Rise || question != null || hands.gaining() || news == 0) { if (last == null && tick - news > 200) paced = 0; news = tick; pacedSum = sum; return 0; }
        // between machines it may only look like a way: another one before I give the job up
        if (tick - news > 500 && tick > roundAt && nav.state == Nav.State.MOVING && onSite(P.floor(me.x()), P.floor(me.z())) && nav.roundMachines()) { roundAt = tick + 1200; news = tick; puzzle("round"); log("no way over these machines: round them"); return 0; }
        if (tick - news < 1200) return 0;
        news = tick;
        return ++paced;
    }
    private long outAt;
    /** Walled in, by my own blocks as often as not: every way fails, whatever the job is. */
    private void shutIn() {
        // up on a tree or on a pillar of my own, and no way down that the search can see: down through what I stand on
        if (nav.hopeless >= 4 && tick >= outAt && me.openSky() && me.onGround() && me.menu() == null && !stack.isEmpty() && !hasTask("climb_down") && !hasTask("pour") && !hasTask("build") && ClimbDown.high(this)) {
            outAt = tick + 600; nav.hopeless = 0; nav.stop();
            event("note", "up here there is no way on: down through what I stand on");
            push(new ClimbDown(this).within(90), "down from up here"); return;
        }
        if (nav.hopeless < 6 || tick < outAt || me.openSky() || hasTask("break_out") || hasTask("shelter") || hasTask("sleep") || hasTask("station") || me.menu() != null || stack.isEmpty() || !me.dimension().equals("minecraft:overworld")) return;
        outAt = tick + 2400; nav.hopeless = 0;
        event("note", "no way out of here, digging straight up");
        nav.stop();
        push(new BreakOut(this).within(3000), "shut in");
    }
    private boolean stuck(Task t) {
        if (t.patient() || question != null || hands.gaining()) { aliveAt = tick; return false; }
        if (tick % 10 == 0 || t != watched) {
            long sum = me.menu() == null ? 0 : 31;
            for (ItemView i : me.bag()) sum = sum * 31 + (i.empty() ? 0 : i.id.hashCode() + i.count * 7L + i.damage);
            Avatar.Cross c = me.cross();
            int cell = c != null && c.block() ? mem.cell(c.x(), c.y(), c.z()) : 0;
            boolean moved = Math.abs(me.x() - wx) + Math.abs(me.y() - wy) + Math.abs(me.z() - wz) > 1.2;
            // a parent that keeps starting the same hopeless child is as stuck as the child itself
            if (moved || sum != bagSum || cell != wcell && t == watched) { aliveAt = tick; wx = me.x(); wy = me.y(); wz = me.z(); }
            bagSum = sum; wcell = cell; watched = t;
        }
        if (tick - aliveAt < cfg.stuckSeconds * 20L) return false;
        aliveAt = tick;
        if (t instanceof Tasks.AtBox q && q.box != Long.MIN_VALUE && me.menu() == null) missed(q.box);
        t.note = "stuck: nothing happened for " + cfg.stuckSeconds + " seconds while " + t.describe() + (nav.why.isEmpty() ? "" : " (" + nav.why + ")");
        String g = "" + nav.goal();
        log("stuck details: target " + (t.target == null ? "none" : Math.round(t.target[0]) + " " + Math.round(t.target[1]) + " " + Math.round(t.target[2])) + ", walking " + nav.state + " to " + g.replaceAll(", w=[^,\\]]*", "").substring(0, Math.min(160, g.replaceAll(", w=[^,\\]]*", "").length())) + ", path " + nav.at + "/" + nav.path.size() + (nav.at < nav.path.size() ? " " + nav.path.get(nav.at) : "") + ", I am at " + String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f", me.x(), me.y(), me.z()) + (goes ? " pressing on" : " not walking") + ", window " + (me.menu() == null ? "none" : me.menu().kind) + (survival.doing.isEmpty() ? "" : ", " + survival.doing));
        event("stuck", t.note + " at " + P.floor(me.x()) + " " + P.floor(me.y()) + " " + P.floor(me.z()));
        return true;
    }

    // ---------------------------------------------------------------- small helpers

    /** Seen within the last quarter of a minute or so, from not too far off. */
    boolean seenNow(long p) { int x = P.x(p), y = P.y(p), z = P.z(p); long a = mem.ageSeconds(x, y, z, me.gameTime()); return a >= 0 && a <= 10 && P.dist(p, me.x(), me.eyeY(), me.z()) < 24; }
    double speedOf(long p) { return seenNow(p) ? eye.spin(P.x(p), P.y(p), P.z(p)) : Double.NaN; }
    int busyAt(long p) { return eye.busy(P.x(p), P.y(p), P.z(p)); }
    boolean stressed(List<Long> l) { for (long p : l) if (seenNow(p) && eye.strained(P.x(p), P.y(p), P.z(p))) return true; return false; }
    long watching = Long.MIN_VALUE, watchUntil;
    void attend(double x, double y, double z) { if (vision.attention.size() < 24) vision.attention.add(new double[] {x, y, z}); }
    /** Waiting for something short: let the eyes wander. */
    public void lookAround(Out out) { sweep(out, 120, 38, 6); }
    private Sweep sweeping;
    private long sweptAt;
    /** Degrees turned in the last minute, right is plus. */
    double turned;
    private double lastYaw = Double.NaN;
    /** Go on looking round, one arc after the other for as long as it is called. */
    void sweep(Out out, double arc, double pace, double dip) {
        if (sweeping == null || tick - sweptAt > 3) sweeping = new Sweep(this, arc, pace, dip);
        sweptAt = tick;
        if (sweeping.tick(out)) sweeping = null;
    }
    /** Standing about: long still moments, small turns, a bigger look now and then. */
    public void rest(Out out) {
        if (tick > restEnd) {
            restEnd = tick + 160 + rnd.nextInt(400);
            restYaw = me.yaw() + (rnd.nextInt(5) == 0 ? (rnd.nextDouble() - 0.5) * 170 : (rnd.nextDouble() - 0.5) * 44);
            restPitch = 1 + rnd.nextInt(11);
        }
        out.look = true; out.yaw = restYaw; out.pitch = restPitch; out.precise = true;
    }
    private long restEnd;
    private double restYaw, restPitch;
    public boolean outdoors() { return me.openSky(); }
    public boolean nearHome(int x, int z) {
        return nearHome(x, z, cfg.homeRadius);
    }
    /** The ground right around the house, where nothing is dug up. */
    boolean nearHome(int x, int z, int r) {
        return cfg.protectHome && home != null && home.dim.equals(dim) && Math.hypot(P.x(home.pos) - x, P.z(home.pos) - z) <= r;
    }
    /** Visit remembered blocks of a kind, nearest parts of the map first, stopping once there are plenty. */
    void scanNear(Predicate<Cells.Info> want, int r, BiConsumer<Long, Double> to) {
        int n = cells.size();
        BitSet hit = new BitSet(n);
        for (int i = 1; i < n; i++) if (want.test(cells.info(i))) hit.set(i);
        if (hit.isEmpty()) return;
        double x = me.x(), y = me.y(), z = me.z();
        List<Object[]> near = new ArrayList<>();
        for (var e : mem.sections.long2ObjectEntrySet()) {
            if (!e.getValue().kinds.intersects(hit)) continue;
            double dx = Math.max(0, Math.abs((P.x(e.getLongKey()) << 4) + 8 - x) - 8), dy = Math.max(0, Math.abs((P.y(e.getLongKey()) << 4) + 8 - y) - 8), dz = Math.max(0, Math.abs((P.z(e.getLongKey()) << 4) + 8 - z) - 8);
            double d = Math.hypot(dx, dz) + dy * 2;
            if (d <= r) near.add(new Object[] {e.getLongKey(), e.getValue(), d});
        }
        near.sort(Comparator.comparingDouble(a -> (double) a[2]));
        int count = 0;
        double enough = 1e9;
        for (Object[] a : near) {
            if ((double) a[2] > enough) break;
            long k = (long) a[0];
            int sx = P.x(k) << 4, sy = P.y(k) << 4, sz = P.z(k) << 4;
            char[] c = ((Mem.Section) a[1]).cells;
            for (int i = 0; i < 4096; i++) if (c[i] != 0 && hit.get(c[i])) {
                int bx = sx + (i & 15), by = sy + (i >> 8), bz = sz + (i >> 4 & 15);
                if (foreign(bx, bz)) continue;
                double d = Math.sqrt((bx - x) * (bx - x) + (bz - z) * (bz - z)) + Math.abs(by - y) * 2 + (by < y - 0.5 ? 1.5 : 0);
                if (d > r) continue;
                to.accept(P.pack(bx, by, bz), d);
                if (++count == 200) enough = (double) a[2] + 24;
            }
            if (count > 3000) break;
        }
    }
    /** What the resolver may count on right now. */
    public Resolver.World world(Set<String> banned) {
        if (!plan.on) Wall.find(this);
        Resolver.World w = new Resolver.World();
        Set<String> seen = new HashSet<>();
        Map<String, Double> near = new HashMap<>();
        for (var e : mem.notable.long2IntEntrySet()) if (!shut(e.getLongKey())) { String id = mem.cells().info(e.getIntValue()).id; seen.add(id); near.merge(id, P.dist(e.getLongKey(), me.x(), me.y(), me.z()), Math::min); }
        w.near = near;
        w.anyWood = tick < anyWood;
        // common ground that shows somewhere in memory
        BitSet kinds = new BitSet();
        for (Mem.Section s : mem.sections.values()) kinds.or(s.kinds);
        for (int i = kinds.nextSetBit(1); i >= 0; i = kinds.nextSetBit(i + 1)) if (!cells.info(i).is(Cells.NOTABLE)) seen.add(cells.info(i).id);
        w.seen = seen; w.banned = Set.copyOf(banned); w.dimension = dim; w.stations = stations.freeze();
        Map<String, Integer> own = owned(true);
        Set<String> makes = new HashSet<>();
        for (Stations.Module m : stations.modules.values()) for (String s : m.makes) if (!m.slow && own.getOrDefault(s, 0) > 0 && stations.maker(s) != null) makes.add(s);
        Set<String> slow = new HashSet<>();
        for (Stations.Module m : stations.modules.values()) if (m.slow && !m.harvest) for (String s : m.makes) if (stations.maker(s) != null) slow.add(s);
        w.slow = slow;
        w.makes = makes;
        w.benches = cfg.useBenches && benchFails < 2;
        return w;
    }
    /** Is one of these jobs anywhere under what I do now? */
    boolean doing(Set<String> names) { return stack.stream().anyMatch(t -> names.contains(t.name)); }
    /** Distance to the closest block that would do for a gather word, 999 when none is remembered. */
    double nearestKnown(String word) {
        Names.Want t = word.contains(">") ? Names.want(word.substring(0, word.indexOf('>')), word.substring(word.indexOf('>') + 1)) : Names.want(word);
        double[] best = {999};
        if (t.common) scanNear(t.block, 160, (p, d) -> best[0] = Math.min(best[0], d));
        else for (var e : mem.notable.long2IntEntrySet()) if (t.block.test(cells.info(e.getIntValue())) && !shut(e.getLongKey())) best[0] = Math.min(best[0], P.dist(e.getLongKey(), me.x(), me.y(), me.z()));
        return best[0];
    }
    public Map<String, Integer> owned(boolean withChests) {
        Map<String, Integer> m = withChests ? chests.totals(dim) : new TreeMap<>();
        for (ItemView i : me.bag()) if (!i.empty() && !i.worn()) m.merge(i.id, i.count, Integer::sum);
        return m;
    }
    static String list(Map<String, Double> m) {
        StringBuilder s = new StringBuilder();
        m.forEach((k, v) -> s.append(s.length() > 0 ? ", " : "").append(k.startsWith("vein:") ? "a drill site," : v == Math.rint(v) ? String.valueOf(v.longValue()) : String.format(Locale.ROOT, "%.2f", v)).append(' ').append(k));
        return s.toString();
    }
    public String status() {
        if (run == Run.STOPPED) return "stopped";
        if (run == Run.DEAD) return "dead";
        StringBuilder s = new StringBuilder(run == Run.PAUSED ? "paused (" + pauseWhy + "): " : "");
        if (!survival.doing.isEmpty()) s.append(survival.doing).append(" | ");
        for (Task t : stack) s.append(t.describe()).append(" < ");
        return stack.isEmpty() ? s + "idle" : s.substring(0, s.length() - 3);
    }
    public void log(String s) { logger.accept(s); }

    private JsonObject base() { JsonObject o = new JsonObject(); o.addProperty("time", java.time.Instant.now().toString()); return o; }
    /** Extra pairs are added as text fields. */
    public void event(String type, String text, String... more) {
        JsonObject o = base();
        o.addProperty("type", type); o.addProperty("text", text);
        for (int i = 0; i + 1 < more.length; i += 2) if (!more[i + 1].isEmpty()) o.addProperty(more[i], more[i + 1]);
        if (Set.of("module_ready", "module_trouble", "station_trouble", "build_done", "build_waiting", "left_standing", "home_set").contains(type)) diary(text);
        link.event(o);
        log(type + ": " + text);
    }
    private void result(String id, String status, String text) {
        JsonObject o = base();
        o.addProperty("id", id); o.addProperty("status", status); o.addProperty("text", text);
        link.result(o);
    }

    JsonObject stateJson(String blocked) {
        JsonObject o = base();
        o.addProperty("status", blocked != null ? "blocked" : run.name().toLowerCase(Locale.ROOT));
        if (blocked != null) o.addProperty("blocked_because", blocked);
        if (!pauseWhy.isEmpty()) o.addProperty("paused_because", pauseWhy);
        o.addProperty("world", world); o.addProperty("dimension", dim);
        if (world.isEmpty()) return o;
        JsonObject p = new JsonObject();
        p.addProperty("x", Math.round(me.x() * 10) / 10.0); p.addProperty("y", Math.round(me.y() * 10) / 10.0); p.addProperty("z", Math.round(me.z() * 10) / 10.0);
        p.addProperty("yaw", Math.round(Head.wrap(me.yaw())));
        o.add("position", p);
        o.addProperty("health", Math.round(me.health() * 10) / 10.0); o.addProperty("max_health", me.maxHealth());
        o.addProperty("food", me.food()); o.addProperty("armor", me.armor()); o.addProperty("air", me.air());
        long t = me.dayTime();
        o.addProperty("time_of_day", t); o.addProperty("daylight", t < 12700 || t > 23000); o.addProperty("raining", me.raining());
        if (home != null) o.addProperty("home", home.dim + " " + P.str(home.pos));
        o.addProperty("doing", status());
        if (job != null) o.add("build", job.toJson());
        JsonArray ts = new JsonArray();
        for (Task k : stack) {
            JsonObject j = new JsonObject();
            j.addProperty("task", k.name); j.addProperty("note", k.note); j.addProperty("because", k.because);
            if (k.orderId != null) j.addProperty("id", k.orderId);
            if (k.target != null) j.addProperty("target", Math.floor(k.target[0]) + " " + Math.floor(k.target[1]) + " " + Math.floor(k.target[2]));
            ts.add(j);
        }
        o.add("task_stack", ts);
        o.addProperty("queued", queue.size());
        JsonArray inv = new JsonArray();
        for (ItemView i : me.bag()) if (!i.empty()) {
            JsonObject j = new JsonObject();
            j.addProperty("slot", i.slot); j.addProperty("item", i.id); j.addProperty("count", i.count);
            if (i.maxDamage > 0) j.addProperty("durability_left", i.left());
            inv.add(j);
        }
        o.add("inventory", inv);
        if (me.hasPack() && chests.pack() != null && !chests.pack().tank.isEmpty()) { JsonObject k = new JsonObject(); chests.pack().tank.forEach((f, v) -> k.addProperty(f, v / 1000)); o.add("backpack_tank_buckets", k); }
        o.addProperty("free_slots", bag.free());
        JsonArray th = new JsonArray();
        for (Sighting s : vision.sightings.values()) {
            if (s.item || !(s.hostile || s.targetingMe || s.player)) continue;
            JsonObject j = new JsonObject();
            j.addProperty("type", s.type);
            if (s.player) j.addProperty("name", s.detail);
            j.addProperty("distance", Math.round(s.dist(me.x(), me.y(), me.z()))); j.addProperty("how", s.heard ? "heard" : "seen");
            j.addProperty("seconds_ago", (tick - s.seenTick) / 20);
            th.add(j);
        }
        o.add("threats", th);
        o.addProperty("danger", threats.mode.name().toLowerCase(Locale.ROOT) + (threats.reason.isEmpty() ? "" : ": " + threats.reason));
        // nearest notable blocks, a few of each kind
        List<long[]> near = new ArrayList<>();
        for (var e : mem.notable.long2IntEntrySet()) { double d = P.dist(e.getLongKey(), me.x(), me.y(), me.z()); if (d < 64) near.add(new long[] {e.getLongKey(), Math.round(d)}); }
        near.sort(Comparator.comparingLong(a -> a[1]));
        Map<String, Integer> count = new TreeMap<>();
        JsonArray nb = new JsonArray();
        for (long[] a : near) {
            String id = mem.cells.info(mem.notable.get(a[0])).id;
            if (count.merge(id, 1, Integer::sum) > 4 || nb.size() >= 60) continue;
            JsonObject j = new JsonObject();
            j.addProperty("block", id); j.addProperty("pos", P.str(a[0])); j.addProperty("distance", a[1]);
            nb.add(j);
        }
        o.add("nearby_seen", nb);
        JsonObject c = new JsonObject();
        count.forEach(c::addProperty);
        o.add("nearby_counts", c);
        return o;
    }
}
