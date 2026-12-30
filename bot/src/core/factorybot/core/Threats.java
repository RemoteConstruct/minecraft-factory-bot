package factorybot.core;

import java.util.*;

/** How dangerous is what we can see and hear, and can we win? */
public final class Threats {
    /** dps on an unarmoured player, hit points, how far it can hurt from, speed in blocks per second. */
    public record Kind(double dps, double hp, double range, double speed, boolean explodes, boolean neutral, boolean never) {}
    static final Map<String, Kind> KNOWN = new java.util.concurrent.ConcurrentHashMap<>();
    private static void k(String id, double dps, double hp, double range, double speed, String f) {
        KNOWN.put("minecraft:" + id, new Kind(dps, hp, range, speed, f.contains("x"), f.contains("n"), f.contains("!")));
    }
    static {
        k("zombie", 3, 20, 1.6, 2.6, ""); k("husk", 3, 20, 1.6, 2.6, ""); k("drowned", 3.5, 20, 8, 2.6, "");
        k("zombie_villager", 3, 20, 1.6, 2.6, ""); k("skeleton", 2.5, 20, 15, 2.6, ""); k("stray", 2.8, 20, 15, 2.6, "");
        k("bogged", 2.2, 16, 15, 2.6, ""); k("spider", 2, 16, 2, 3.4, ""); k("cave_spider", 3, 12, 2, 3.4, "");
        k("creeper", 20, 20, 4, 2.6, "x"); k("witch", 4, 26, 10, 2.6, ""); k("slime", 2, 16, 1.6, 2, "");
        k("magma_cube", 4, 16, 1.6, 2.5, ""); k("silverfish", 1, 8, 1.2, 2.8, ""); k("phantom", 2, 20, 2, 6, "");
        k("pillager", 4, 24, 15, 3, ""); k("vindicator", 10, 24, 1.8, 3.4, ""); k("evoker", 9, 24, 12, 3, "!");
        k("ravager", 11, 100, 2.6, 3.4, "!"); k("vex", 6, 14, 1.5, 5, ""); k("warden", 30, 500, 15, 4.5, "!");
        k("blaze", 5, 20, 20, 3, ""); k("ghast", 10, 10, 40, 3, "!"); k("wither_skeleton", 7, 20, 2, 3, "");
        k("hoglin", 6, 40, 2.2, 3.6, "!"); k("zoglin", 6, 40, 2.2, 3.6, "!"); k("piglin_brute", 11, 50, 1.8, 3.4, "!");
        k("piglin", 6, 16, 8, 3.2, "n"); k("zombified_piglin", 6, 20, 1.8, 3.6, "n"); k("enderman", 6, 40, 2.6, 6, "n");
        k("endermite", 2, 8, 1.2, 2.8, ""); k("guardian", 5, 30, 14, 3, ""); k("elder_guardian", 8, 80, 14, 2, "!");
        k("shulker", 3, 30, 15, 0, ""); k("breeze", 3, 30, 15, 5, ""); k("wither", 30, 300, 30, 6, "!"); k("ender_dragon", 20, 200, 20, 10, "!");
        k("wolf", 4, 8, 1.6, 3.6, "n"); k("bee", 2, 10, 1.4, 4, "n"); k("iron_golem", 14, 100, 2.4, 3, "n!"); k("polar_bear", 6, 30, 2.2, 3.4, "n");
        k("llama", 1, 20, 8, 3, "n"); k("goat", 2, 10, 2, 3, "n"); k("panda", 6, 20, 2, 2, "n"); k("dolphin", 3, 10, 2, 5, "n");
    }
    static final boolean LEARN = Boolean.getBoolean("LEARN"); // no better in the arena yet: 19 deaths against 13
    /** Kinds of any mod that hurt from afar. */
    static final Set<String> ARCHERS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Set<String> LEARNT = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static { Foes.tell(KNOWN); }
    /**
     * Any monster of any mod, by what the game itself says about its kind: the numbers a player reads in a wiki or on the tooltip.
     * A zombie has 3 damage and a speed of 0.23, and everything else is measured against that.
     */
    public static void learn(String id, double damage, double hp, double speed, boolean shoots) {
        if (shoots) ARCHERS.add(id);
        if (!LEARN || LEARNT.contains(id) || !LEARNT.add(id) || KNOWN.containsKey(id)) return;
        double dps = damage <= 0 ? 4 : Math.max(shoots ? 3 : 1.5, Math.min(8, damage)); // no number: its harm comes some other way
        boolean never = hp > 150; // the bosses. Running from anything smaller in a cave cost more lives in the arena than fighting it
        KNOWN.put(id, new Kind(dps, Math.max(4, hp), shoots ? 15 : 2.4, Math.max(2, Math.min(4.5, 2.6 * (speed <= 0 ? 1 : Math.sqrt(speed / 0.23)))), false, false, never));
    }
    /** Modded hostile we know nothing about: assume tougher than it looks. */
    static final Kind UNKNOWN = new Kind(6, 40, 8, 3.4, false, false, false);

    /** A drowned with a trident: nine damage every two seconds from up to ten blocks. An archer, not a zombie. */
    static final Kind TRIDENT = new Kind(5, 20, 14, 2.6, false, false, false);

    public enum Mode { NONE, WATCH, FIGHT, FLEE }
    public static Kind kind(Sighting s) {
        Kind k = KNOWN.get(s.type);
        if (k == null) k = UNKNOWN;
        if (s.thrower && s.type.endsWith(":drowned")) return TRIDENT;
        double f = Foes.fury(s);
        return f == 1 ? k : new Kind(k.dps * f, k.hp, k.range, k.speed * 1.15, k.explodes, false, k.never);
    }

    private final Brain b;
    public Mode mode = Mode.NONE;
    public Sighting target;
    public String reason = "";
    public final List<Sighting> hostile = new ArrayList<>();
    private double nearest = 99;

    Threats(Brain b) { this.b = b; }
    public boolean near() { return nearest < 14; }
    public double nearest() { return nearest; }

    static double armorFactor(int armor) { return 1 - Math.min(20, armor) / 25.0 * 0.85; }

    /** Health we expect to lose fighting these one after another. */
    public static double expectedLoss(Collection<Sighting> mobs, double hitDamage, double hitsPerSecond, int armor, boolean shield) {
        List<Sighting> l = new ArrayList<>(mobs);
        l.sort(Comparator.comparingDouble(s -> kind(s).hp));
        double loss = 0, time = 0;
        for (Sighting s : l) {
            Kind k = kind(s);
            double hp = Math.max(1, s.heard ? k.hp : Foes.life(s));
            time += Math.ceil(hp / Math.max(1, hitDamage)) / Math.max(0.5, hitsPerSecond) + 0.8;
            if (s.width < 0.7 && s.type.endsWith("slime")) continue; // the small ones cannot hurt
            double land = k.range > 5 ? 0.55 : 0.4; // hits that connect while we trade blows and step back
            if (shield) land *= 0.6;
            loss += (k.explodes ? 3 : k.dps * land * time) * armorFactor(armor);
        }
        return loss;
    }

    private long drownedAt = -9999;
    /** A drowned was about in the last half minute: stay out of the water and off the beach. */
    boolean waters() { return b.tick - drownedAt < 600; }
    private String ignored = "";
    private long ignoreUntil;
    private double ignoreAbove;
    /** For a job that has to get close to this kind: keep going past them while healthy. */
    void ignore(String kind, int ticks, double above) { ignored = kind; ignoreUntil = b.tick + ticks; ignoreAbove = above; }
    /** Something from the list of monsters, with or without a mod's name in front. */
    static boolean monster(String kind) { return KNOWN.containsKey("minecraft:" + kind) || KNOWN.containsKey(kind); }
    private final Map<Integer, Long> swell = new HashMap<>();
    private int quarry = -1;
    private long quarryUntil;
    /** What we are out to kill just now: worth a little more risk than one that only walked by. */
    void quarry(int id) { quarry = id; quarryUntil = b.tick + 100; }
    /** Since when each archer has been drawing, and when it last let go. */
    private final Map<Integer, Long> drawn = new HashMap<>(), loosed = new HashMap<>();
    static boolean shoots(Sighting s) { return shoots(kind(s)); }
    static int UP = Integer.getInteger("UP", 11);
    /** The archer whose arrow is on the way or will be in a moment, or null. */
    Sighting archer() {
        Avatar a = b.me;
        Sighting best = null; double bs = 1e9;
        for (Sighting s : b.vision.sightings.values()) {
            Long d = drawn.get(s.id), l = loosed.get(s.id);
            if (d == null && l == null || s.heard || b.tick - s.seenTick > 12) continue;
            double q = s.dist(a.x(), a.y(), a.z());
            if (q > 20 || !(d != null && b.tick - d >= UP || l != null && b.tick - l <= q / 1.6 + 3) || veiled(s)) continue;
            double v = q - (d != null ? b.tick - d : 30);
            if (v < bs) { bs = v; best = s; }
        }
        return best;
    }
    private void bows() {
        for (Sighting s : b.vision.sightings.values()) {
            if (!s.hostile && !shoots(s)) continue;
            if (s.drawing) drawn.putIfAbsent(s.id, b.tick);
            else if (drawn.remove(s.id) != null) loosed.put(s.id, b.tick);
        }
        if (b.tick % 200 == 0) { loosed.values().removeIf(v -> b.tick - v > 100); drawn.keySet().removeIf(k -> !b.vision.sightings.containsKey(k)); }
    }
    /** How far down its fuse is, of thirty. */
    int burnt(Sighting s) { return fuse.getOrDefault(s.id, 0); }
    boolean shielded() { return b.me.bag().size() > 40 && b.me.bag().get(40).kind.equals("shield"); }
    private final Map<Integer, double[]> gaps = new HashMap<>();
    /** The distance grows, or stays, while I walk: it does not get at me. */
    private boolean leaving(Sighting s) {
        double d = s.dist(b.me.x(), b.me.y(), b.me.z());
        double[] g = gaps.get(s.id);
        if (g == null || b.tick - g[1] > 30) { gaps.put(s.id, g = new double[] {d, b.tick, 0}); }
        else if (b.tick - g[1] >= 10) { g[2] = d >= g[0] - 0.15 ? 1 : 0; g[0] = d; g[1] = b.tick; }
        if (gaps.size() > 80) gaps.clear();
        return g[2] > 0;
    }
    public void update() {
        Avatar a = b.me;
        bows();
        hostile.clear();
        nearest = 99;
        int attacker = a.attacker();
        for (Sighting s : b.vision.sightings.values()) {
            if (s.item || s.player && s.id != attacker || s.tame && s.id != attacker) continue;
            Kind k = KNOWN.get(s.type);
            boolean neutral = k != null && k.neutral;
            boolean bad = s.id == attacker || s.hostile && !neutral || neutral && s.targetingMe;
            if (!bad || b.tick - s.seenTick > 200) continue;
            if (b.tick < ignoreUntil && a.health() > ignoreAbove && Names.path(s.type).equals(ignored)) continue;
            if (shunned.getOrDefault(s.id, 0L) > b.tick && s.id != attacker && (s.dist(a.x(), a.y(), a.z()) > 7 || veiled(s) || walled.getOrDefault(s.id, 0L) > b.tick && s.dist(a.x(), a.y(), a.z()) > (left.getOrDefault(s.id, 0) >= 3 ? 1.3 : 2.5)) && !s.swelling && !(k != null && k.explodes && b.tick - s.seenTick < 10 && s.dist(a.x(), a.y(), a.z()) < 7)) continue;
            // whatever can only hurt me up close matters when it comes closer. One that falls behind, stands in its water or behind a wall does not
            if (k != null && !k.explodes && !k.never && !shoots(s) && s.id != attacker && !struck(100) && s.dist(a.x(), a.y(), a.z()) > 4.5 && leaving(s)) { if (Names.path(s.type).equals("drowned")) drownedAt = b.tick; if (s.dist(a.x(), a.y(), a.z()) < 9) nearest = Math.min(nearest, s.dist(a.x(), a.y(), a.z())); continue; }
            hostile.add(s);
            if (Names.path(s.type).equals("drowned") && s.dist(a.x(), a.y(), a.z()) < 28) drownedAt = b.tick;
            nearest = Math.min(nearest, s.dist(a.x(), a.y(), a.z()));
        }
        if (!hostile.isEmpty()) {
            StringBuilder t = new StringBuilder(String.format(Locale.ROOT, "%d me %.1f %.1f %.1f y%d hp%.0f ch%.1f %s", b.tick % 10000, a.x(), a.y(), a.z(), Math.round(Head.wrap(a.yaw())), a.health(), a.charge(), b.survival == null ? "" : b.survival.did));
            for (Sighting s : hostile) if (s.dist(a.x(), a.y(), a.z()) < 9) t.append(String.format(Locale.ROOT, " [%s %.1f %.1f %.1f%s%s]", Names.path(s.type), s.x, s.y, s.z, s.swelling ? " HISS" + fuse.getOrDefault(s.id, 0) : "", b.tick - s.seenTick > 3 ? " old" + (b.tick - s.seenTick) : ""));
            box.addLast(t.toString()); while (box.size() > 70) box.removeFirst();
        }
        hostile.sort(Comparator.comparingDouble(s -> s.dist(a.x(), a.y(), a.z())));
        decide();
        pressed();
        // nobody gets a hit in: it cannot reach us or we cannot reach it, so get on with the work
        double sum = a.health() + (mode == Mode.FIGHT ? target.health * 100 : 0);
        if (mode != Mode.FIGHT) { if (mode != Mode.FLEE && b.tick - lastFight > 60) fightSince = b.tick; }
        else {
            lastFight = b.tick;
            if (Math.abs(sum - fightSum) > 0.4 && target.id == fighting && !(a.health() > fightHealth && target.health == fightTarget)) fightSince = b.tick;
            fighting = target.id; fightSum = sum; fightHealth = a.health(); fightTarget = target.health;
            if (b.tick - fightSince > (veiled(target) ? 90 : kind(target).range < 4 && Math.abs(target.y - a.y()) > 2.4 ? 60 : 400)) {
                b.log("leaving " + target.type + " alone, neither of us can reach the other");
                shunned.put(target.id, b.tick + 1200);
                // the third time round: as good as a wall between us, and work goes on beside it
                if (left.merge(target.id, 1, Integer::sum) >= 3) walled.put(target.id, b.tick + 2400);
                if (left.size() > 200) left.clear();
                for (Sighting q : hostile) if (q != target && !kind(q).explodes && veiled(q) && Math.abs(q.x - target.x) + Math.abs(q.y - target.y) + Math.abs(q.z - target.z) < 8) shunned.put(q.id, b.tick + 1200); // its friends stand behind the same wall
                hostile.remove(target);
                mode = Mode.NONE; target = null; fightSince = b.tick;
            }
        }
        if (b.tick % 1200 == 0) shunned.values().removeIf(v -> v < b.tick);
    }
    private final Map<Integer, Integer> left = new HashMap<>();
    private final Map<Integer, Long> shunned = new HashMap<>(), walled = new HashMap<>();
    /** No way leads to it. */
    void hopeless(Sighting s) { walled.put(s.id, b.tick + 600); shunned.put(s.id, b.tick + 600); b.log("no way leads to that " + s.type); }
    private long fightSince, lastFight;
    private double fightSum, fightHealth, fightTarget;
    private int fighting = -1;

    private double holdX, holdZ;
    private long holdAt, holdLast, standUntil = -999;
    private final ArrayDeque<String> box = new ArrayDeque<>();
    /** What the last seconds were like, for the log. */
    void last() { int k = 0; for (String q : box) if (k++ % 3 == 0 || k > box.size() - 4) b.log("last: " + q); box.clear(); }
    private final ArrayDeque<long[]> hits = new ArrayDeque<>();
    /** Somebody hurt me just now. */
    /** Hurt by somebody within the last few seconds: whatever I sit in is not shut. */
    boolean struck(int ticks) { return !hits.isEmpty() && b.tick - hits.peekLast()[0] < ticks; }
    void hit(int id) { hits.addLast(new long[] {b.tick, id}); while (hits.size() > 12) hits.removeFirst(); }
    static int V1 = Integer.getInteger("V1", 16); static boolean V2 = !"false".equals(System.getProperty("V2"));
    static final boolean PRESS = !Boolean.getBoolean("NOPRESS");
    /** Running from something that lands every blow in my back is the worst of all: turn round and hit it. */
    private void pressed() {
        if (!PRESS || mode != Mode.FLEE || reason.contains("blow") || reason.contains("fuse") || b.me.eyesInWater()) return;
        // in a corner and shot at: whoever stands there does better to go for them, whatever the sums say
        if (Math.hypot(b.me.x() - holdX, b.me.z() - holdZ) > 2.2 || b.tick - holdLast > 30) { holdX = b.me.x(); holdZ = b.me.z(); holdAt = b.tick; }
        holdLast = b.tick;
        if (b.tick - holdAt > 60 && struck(60) && b.tick > standUntil + 100 && hostile.stream().filter(s -> s.dist(b.me.x(), b.me.y(), b.me.z()) < 9 && b.tick - s.seenTick < 60).count() <= 3) standUntil = b.tick + 160;
        if (b.tick < standUntil) {
            Sighting q = null;
            for (Sighting s : hostile) { double d = s.dist(b.me.x(), b.me.y(), b.me.z()); Kind k = kind(s); if (k.explodes && d < 6 || k.never && d < 12) { q = null; break; } if (d < 7.5 && b.tick - s.seenTick < 30 && Math.abs(s.y - b.me.y()) < 2 && (q == null || d < q.dist(b.me.x(), b.me.y(), b.me.z()))) q = s; }
            if (q != null) { mode = Mode.FIGHT; target = q; reason = "cornered, so at them"; hide = false; return; }
        }
        Map<Integer, Integer> n = new HashMap<>();
        for (long[] h : hits) if (b.tick - h[0] < 110) n.merge((int) h[1], 1, Integer::sum);
        Sighting best = null; double bd = 3.6;
        for (Sighting s : hostile) {
            Kind k = kind(s);
            double d = s.dist(b.me.x(), b.me.y(), b.me.z());
            if (k.explodes && d < 6) return;
            if (k.never || n.getOrDefault(s.id, 0) < 2 || shoots(k) && b.me.health() < 9 || b.tick - s.seenTick > 20 || Math.abs(s.y - b.me.y()) > 1.6) continue;
            if (d < bd + (shoots(k) ? 1.5 : 0)) { bd = d; best = s; }
        }
        if (best == null) return;
        mode = Mode.FIGHT; target = best; reason = "it keeps up with me"; hide = false; decided = b.tick;
    }

    /** Since when the present way of dealing with them holds. */
    private long decided = -999, ranAt = -999, ranFrom;
    private int fleeing;
    /** Busy with them, not only keeping an eye on them. */
    public boolean busy() { return mode == Mode.FIGHT || mode == Mode.FLEE; }
    /** Too many, or no way to win: running alone is no answer, out of sight is. */
    public boolean hide;
    /** Nothing near but such as shoot from afar: a hole here and now is the best cover. */
    boolean archersOnly() {
        boolean any = false;
        for (Sighting s : hostile) { double d = s.dist(b.me.x(), b.me.y(), b.me.z()); if (d > 18 || b.tick - s.seenTick > 60) continue; if (!shoots(kind(s)) || d < 5) return false; any = true; }
        return any;
    }
    /** Distance to the nearest one that could walk up to me: not those at the top of the hole I am in. */
    double level() {
        double n = 99;
        for (Sighting s : hostile) if (Math.abs(s.y - b.me.y()) < 2.6 && b.tick - s.seenTick < 100) n = Math.min(n, s.dist(b.me.x(), b.me.y(), b.me.z()));
        return n;
    }
    private static boolean shoots(Kind k) { return k.range >= 12; }
    /** Health lost on the way out of their reach: the ones that shoot keep shooting, the fast ones keep up. */
    private static double fleeLoss(List<Sighting> l, double armor) {
        double loss = 0;
        for (Sighting s : l) {
            Kind k = kind(s);
            double run = Math.max(0, k.range + 3 - Math.sqrt(0));
            if (shoots(k)) loss += k.dps * 0.45 * run / 5.6;
            else if (k.speed > 5) loss += k.dps * 4;
            else loss += 0.5;
        }
        return loss * armor;
    }
    /** What the fight costs the way I fight: walking backwards in front of the slow ones, up close to the ones that shoot. */
    private static double toll(List<Sighting> l, double dmg, double speed, double armor, boolean shield) {
        double loss = 0, time = 0, shot = 0;
        for (Sighting s : l) {
            Kind k = kind(s);
            if (s.width < 0.7 && s.type.endsWith("slime")) continue;
            double t = Math.ceil(Math.max(1, s.heard ? k.hp : Foes.life(s)) / Math.max(1, dmg)) / Math.max(0.5, speed) + (shoots(k) ? 1.5 : 0.8);
            time += t;
            if (k.explodes) loss += 3;
            else if (shoots(k)) shot += k.dps * (!shield ? 0.5 : l.stream().filter(q -> shoots(kind(q))).count() > 1 ? 0.4 : 0.12); // it covers one side only
            else loss += k.dps * t * (k.speed > 2.8 ? 0.4 : dmg >= 4 ? 0.12 : 0.3);
        }
        return (loss + shot * time * 0.7) * armor;
    }
    private void decide() {
        Avatar a = b.me;
        Mode was = mode;
        Sighting old = target;
        boolean hid = hide;
        mode = Mode.NONE;
        target = null;
        String why = reason;
        reason = "";
        hide = false;
        if (hostile.isEmpty()) return;
        mode = Mode.WATCH;
        ItemView w = b.bag.weapon();
        double dmg = w.empty() ? 1 : w.attack, speed = w.empty() ? 2 : Math.min(2, w.attackSpeed), health = a.health();
        boolean shield = a.bag().size() > 40 && a.bag().get(40).kind.equals("shield");
        // --- what allows no thinking: a burning fuse, and what nobody can fight
        for (Sighting s : hostile) {
            Kind k = kind(s);
            double d = s.dist(a.x(), a.y(), a.z());
            if (!s.swelling) swell.remove(s.id); else swell.putIfAbsent(s.id, b.tick);
            // the fuse burns back as slowly as it burned down, and lights again at seven blocks as long as it has not
            if (k.explodes) { int f = fuse.getOrDefault(s.id, s.swelling ? 2 : 0) + (s.swelling ? 1 : -1); if (f <= 0) fuse.remove(s.id); else fuse.put(s.id, Math.min(f, 40)); }
            // it takes a second and a half to go off: time for one good hit, then away
            boolean oneHit = s.id == quarry && b.tick < quarryUntil && b.tick - swell.getOrDefault(s.id, 0L) < 13 && a.charge() > 0.85f && d < 4 && health >= 14 && dmg >= 6;
            if (oneHit) { mode = Mode.FIGHT; target = s; reason = "one hit, then away"; return; }
            if (k.explodes && s.swelling && d < 7.6) { /* it only calms down when I am seven blocks off or out of its sight */ flee(s, "creeper about to blow"); return; }
            if (k.explodes && fuse.getOrDefault(s.id, 0) > 0 && d < 9.5 && b.tick - s.seenTick < 10 && !veiled(s)) { flee(s, "its fuse is still warm"); return; }
            if (k.range >= 8 && d < 17 && b.tick - s.seenTick < 100 && !s.type.matches(".*(skeleton|stray|bogged).*") && b.feared(s.type) && d > (dmg >= 4 ? 7 : 3) && !(a.effects().contains("slowness") && d < 9)) { flee(s, "that one has killed me twice"); return; }
            if (k.never && d < 20 && b.tick - s.seenTick < 100) { flee(s, "far too strong: " + s.type); return; }
        }
        // --- who counts
        List<Sighting> close = new ArrayList<>();
        int near = 0;
        for (Sighting s : hostile) {
            double d = s.dist(a.x(), a.y(), a.z());
            // on the far side of a wall or a cliff: keep an eye on it only
            if (b.tick - s.seenTick >= 60 || Math.abs(s.y - a.y()) >= 6) continue;
            if (Math.abs(s.y - a.y()) > 1.5 && veiled(s)) continue; // walks about over my head
            boolean small = s.width < 0.7 && s.type.endsWith("slime");
            if (d < 16) close.add(s);
            if (d < 9 && !small) near++;
        }
        Sighting n = null;
        for (Sighting s : close) if (n == null || s.dist(a.x(), a.y(), a.z()) < n.dist(a.x(), a.y(), a.z())) n = s;
        if (n == null) { if (was == Mode.FLEE && b.tick - decided < 40) { mode = was; target = old; reason = why; hide = hid; } return; }
        double d = n.dist(a.x(), a.y(), a.z());
        boolean creeper = close.stream().anyMatch(s -> kind(s).explodes && s.dist(b.me.x(), b.me.y(), b.me.z()) < 10);
        // two of them at once, or one while I stand in water and cannot step back: that is no fight, whatever was decided before
        long hissers = hostile.stream().filter(s -> kind(s).explodes && b.tick - s.seenTick < 60 && s.dist(b.me.x(), b.me.y(), b.me.z()) < 14 && Math.abs(s.y - b.me.y()) < 5).count();
        boolean bad = hissers > 1 && !(shield && a.armor() >= 10 && hissers < 3) || hissers > 0 && a.inWater();
        // --- what was decided holds for two seconds, and a fight until that one is dead or gone
        // badly hurt it holds shorter, but it holds: to and fro is the one thing that never helps
        boolean fresh = b.tick - decided < (health > 6 ? 40 : V1);
        Sighting on = null;
        if (old != null) for (Sighting s : close) if (s.id == old.id) on = s;
        boolean spears = false; if (a.inWater()) for (Sighting s : close) spears |= s.thrower && s.dist(a.x(), a.y(), a.z()) > 3.2;
        if (was == Mode.FIGHT && on != null && fresh && !(bad && creeper) && !spears) {
            for (Sighting s : close) if (kind(s).explodes && s.dist(a.x(), a.y(), a.z()) < 5) on = n = s;
            if (n.id != on.id && d < on.dist(a.x(), a.y(), a.z()) - 2) on = n; // that one is at my throat
            mode = Mode.FIGHT; target = on; reason = why;
            return;
        }
        if (was == Mode.FLEE && fresh) { mode = was; target = on != null ? on : n; reason = why; hide = hid; return; }
        // --- a new decision
        double loss = toll(close, dmg, speed, armorFactor(a.armor()), shield), away = fleeLoss(close, armorFactor(a.armor()));
        double hp = 0;
        for (Sighting s : close) hp += s.heard ? kind(s).hp : Foes.life(s);
        boolean armed = dmg >= 4, night = a.hasSky() && a.dayTime() > 12700 && a.dayTime() < 23000;
        int hard = 0;
        for (Sighting s : close) { Kind k = kind(s); if (shoots(k) && !shield || k.speed > 2.8 || k.explodes || k.dps > 3.2) hard++; }
        boolean many = near >= MANY && hard > 0 && a.armor() < 12 || near >= MANY + 3 || close.stream().filter(s -> shoots(kind(s))).count() >= 3 && a.armor() < 12 || loss > health - KEEP;
        // slow ones without a bow: they catch who runs in a cave, and with a good blade each costs less than running does
        boolean blunt = V2 && armed && near <= 2 && close.stream().allMatch(s -> !shoots(kind(s)) && !kind(s).explodes && kind(s).speed <= 3.5 && kind(s).dps <= 3.5);
        boolean win = !many && (health > 6 || blunt && health > 2) && (armed || hp <= 22 && !creeper && health > 11 && !night);
        // a creeper is worth it alone: hit from arm's length, step back, hit again. With company only in armour
        if (win && creeper) win = !bad && close.size() == 1 && dmg >= 5 && health >= 12 || close.size() == 2 && dmg >= 5 && (a.armor() >= 10 || health >= 17);
        // in the water against a trident: he hits me from ten blocks, I him from three, and I swim no faster than he does. Out of there while I am well, not when I am half dead
        Sighting spear = null; if (a.inWater()) for (Sighting s : close) if (s.thrower && s.dist(a.x(), a.y(), a.z()) > 3.2 && (spear == null || s.dist(a.x(), a.y(), a.z()) < spear.dist(a.x(), a.y(), a.z()))) spear = s;
        if (spear != null && spear.dist(a.x(), a.y(), a.z()) < 15) { if (was != Mode.FLEE || b.tick - decided >= 40) decided = b.tick; hide = false; flee(spear, "a trident, out of the water"); return; }
        double care = kind(n).explodes ? 9 : 6.5;
        boolean coming = d < care || n.targetingMe && d < 9 || n.id == a.attacker();
        if (win) {
            // the one to deal with first: whoever is upon me, else a shooter within reach
            Sighting t = coming ? n : was == Mode.FIGHT && on != null && on.dist(a.x(), a.y(), a.z()) < 12 ? on : null; // begun is begun
            if (was == Mode.FLEE && d > 6 && !coming) t = null;
            if (t == null && was != Mode.FLEE || d > 3.5) for (Sighting s : close) if (shoots(kind(s)) && !s.heard && s.dist(a.x(), a.y(), a.z()) < (s.id == a.attacker() || close.size() == 1 ? CHARGE : 8)) { t = s; break; }
            // a creeper that gets this close comes before all others
            for (Sighting s : close) if (kind(s).explodes && s.dist(a.x(), a.y(), a.z()) < 5) t = s;
            if (t != null && (loss <= away + 8 || coming)) {
                if (was != Mode.FIGHT || old == null || old.id != t.id) decided = b.tick;
                if (was == Mode.FIGHT && on != null && t.id != on.id && t.dist(a.x(), a.y(), a.z()) > on.dist(a.x(), a.y(), a.z()) - 2) t = on; else if (was == Mode.FIGHT) decided = b.tick;
                mode = Mode.FIGHT; target = t;
                reason = "can win, losing about " + Math.round(loss);
            }
            return;
        }
        boolean danger = was == Mode.FLEE && d < 14.5; // once running, run until there is some distance
        for (Sighting s : close) { double q = s.dist(a.x(), a.y(), a.z()); danger |= q < (kind(s).explodes ? 10 : s.targetingMe || health <= 8 ? 9 : 7) || shoots(kind(s)) && q < 13; }
        if (danger) {
            if (was != Mode.FLEE) decided = b.tick; else if (b.tick - decided >= 40) decided = b.tick;
            // running for ever leads out of the country with all of them in tow: into the ground after a while, and if that cannot be done, turn round
            if (b.tick - ranAt > 200) ranFrom = b.tick;
            long ran = b.tick - ranFrom;
            hide = many || health <= 8 || !armed && night || ran > 140;
            if (ran > 500 && armed && health > 8 && !many) { mode = Mode.FIGHT; target = n; decided = b.tick; reason = "enough running"; if (ran > 900) ranAt = -999; return; }
            flee(n, health <= 6 ? "badly hurt" : near >= 3 ? near + " of them" : String.format(Locale.ROOT, "would lose about %.0f health", loss));
        }
    }
    static double CHARGE = Double.parseDouble(System.getProperty("CHARGE", "14")); static int MANY = Integer.getInteger("MANY", 3); static double KEEP = Double.parseDouble(System.getProperty("KEEP", "3"));
    private final Map<Integer, Integer> fuse = new HashMap<>();
    /** Something at head height is between us, though its legs may show. */
    boolean veiled(Sighting s) {
        Avatar a = b.me;
        return !Goal.open(b.mem, a.x(), a.eyeY(), a.z(), s.x, s.y + 1.45, s.z, Integer.MIN_VALUE, 0, 0);
    }
    private void flee(Sighting s, String why) { if (b.tick - ranAt > 200) ranFrom = b.tick; ranAt = b.tick; if (b.tick - ranFrom > 140) hide = true; mode = Mode.FLEE; target = s; reason = why; }

    /** Circles the path search should walk around. */
    public List<PathSearch.Danger> dangers() {
        List<PathSearch.Danger> l = new ArrayList<>();
        for (Sighting s : hostile) {
            Kind k = kind(s);
            double r = k.explodes ? 9 : k.never ? 18 : k.range > 6 ? 14 : 8, w = k.explodes ? 60 : k.never ? 120 : 8 + k.dps * 5;
            l.add(new PathSearch.Danger(s.x, s.y, s.z, r, s.heard ? w * 0.5 : w));
        }
        // those behind a wall: left alone, but nobody digs his way back in among them
        for (Sighting s : b.vision.sightings.values()) if (shunned.getOrDefault(s.id, 0L) > b.tick && !hostile.contains(s) && !kind(s).neutral && b.tick - s.seenTick < 1200) l.add(new PathSearch.Danger(s.x, s.y, s.z, 6, 70));
        for (Sighting s : b.vision.sightings.values())
            if (s.type.equals("minecraft:enderman") && !hostile.contains(s)) l.add(new PathSearch.Danger(s.x, s.y, s.z, 5, 12));
        Places.add(b, l);
        return l;
    }
}
