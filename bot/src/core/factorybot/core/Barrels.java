package factorybot.core;

import com.google.gson.*;
import java.util.*;

/** A room of barrels at home: standing on one spot in the middle, every one of them can be opened. Five by five inside, four high, a doorway in the south wall. */
public final class Barrels {
    static final int WALLS = 4, HIGH = 4, EACH = 20;
    private static final String[] SIDE = {"north", "west", "east", "south"};
    public String dim = "";
    /** The spot in the middle, feet. */
    public int x, y, z;
    /** Walls that stand. */
    public int walls;
    /** The storage terminal hangs over the door. */
    public boolean screen;
    /** Shut all round, with a door, and my bed stands in it. */
    public boolean bed;

    /** The cells of a wall from below, left to right as seen from the middle. The south wall leaves out the doorway, the gap above it (for the storage terminal) and the hand-out barrel. */
    List<int[]> wall(int w) {
        List<int[]> l = new ArrayList<>();
        for (int h = 0; h < HIGH; h++) for (int k = -2; k <= 2; k++) {
            if (w == 3 && h < 3 && k == 0 || w == 3 && h == 0 && k == DESK) continue;
            l.add(cell(w, k, h));
        }
        return l;
    }
    private static final int DESK = 1;
    private int[] cell(int w, int k, int h) {
        return switch (w) { case 0 -> new int[] {x + k, y + h, z - 3}; case 1 -> new int[] {x - 3, y + h, z - k}; case 2 -> new int[] {x + 3, y + h, z + k}; default -> new int[] {x + k, y + h, z + 3}; };
    }
    /** The barrel beside the door where things for people go. */
    public long desk() { return P.pack(x + DESK, y, z + 3); }
    boolean isDesk(String d, long p) { return d.equals(dim) && p == desk(); }
    /** One of the barrels of the walls. */
    public boolean has(String d, long p) {
        if (!d.equals(dim) || isDesk(d, p)) return false;
        int dx = P.x(p) - x, dy = P.y(p) - y, dz = P.z(p) - z;
        if (dy < 0 || dy >= HIGH) return false;
        return Math.abs(dz) == 3 && Math.abs(dx) <= 2 || Math.abs(dx) == 3 && Math.abs(dz) <= 2;
    }
    boolean inside(int px, int pz, int more) { return Math.abs(px - x) <= 3 + more && Math.abs(pz - z) <= 3 + more; }
    /** Free slots in the walls. */
    public int free(Chests c) { int n = 0; for (Chests.Rec r : c.all.values()) if (has(r.dim, r.pos)) n += r.free; return n; }
    /** "north wall, row 2, barrel 3". */
    String name(long p) {
        for (int w = 0; w < WALLS; w++) for (int h = 0; h < HIGH; h++) for (int k = -2; k <= 2; k++) { int[] c = cell(w, k, h); if (P.pack(c[0], c[1], c[2]) == p) return SIDE[w] + " wall, row " + (h + 1) + " from below, barrel " + ((w == 3 ? -k : k) + 3) + " from the left"; }
        return P.str(p);
    }

    JsonObject toJson() { JsonObject o = new JsonObject(); o.addProperty("dimension", dim); o.addProperty("x", x); o.addProperty("y", y); o.addProperty("z", z); o.addProperty("walls", walls); o.addProperty("screen", screen); o.addProperty("bed", bed); return o; }
    static Barrels fromJson(JsonObject o) { Barrels r = new Barrels(); r.dim = o.get("dimension").getAsString(); r.x = o.get("x").getAsInt(); r.y = o.get("y").getAsInt(); r.z = o.get("z").getAsInt(); r.walls = o.get("walls").getAsInt(); r.screen = o.has("screen") && o.get("screen").getAsBoolean(); r.bed = o.has("bed") && o.get("bed").getAsBoolean(); return r; }

    // ---------------------------------------------------------------- names

    /** What people call a thing: "iron ingot", "Iron Ingots", "create:shaft". Null when nothing fits. */
    public static String find(Brain b, String said) {
        String w = said.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        Map<String, Integer> own = b.owned(true);
        Set<String> ids = new HashSet<>(own.keySet());
        if (b.recipes != null) { ids.addAll(b.recipes.routes.keySet()); if (b.recipes.pack != null) for (Resolver.Way y : b.recipes.pack.ways) ids.add(y.out); }
        ids.removeIf(i -> i.startsWith("fluid:") || i.startsWith("vein:"));
        if (w.contains(":")) return ids.contains(w) ? w : null;
        Comparator<String> best = Comparator.comparing((String i) -> own.getOrDefault(i, 0) == 0).thenComparing(i -> !i.startsWith("minecraft:")).thenComparing(i -> !i.startsWith("create:")).thenComparing(Comparator.naturalOrder());
        List<String> words = new ArrayList<>(List.of(w));
        if (w.endsWith("s")) words.add(w.substring(0, w.length() - 1));
        if (w.endsWith("es")) words.add(w.substring(0, w.length() - 2));
        if (w.endsWith("ies")) words.add(w.substring(0, w.length() - 3) + "y");
        // the plain game's own thing before one of the same name from elsewhere, unless only that lies here
        for (String t : words) { Optional<String> h = ids.stream().filter(i -> Names.path(i).equals(t)).min(best); if (h.isPresent()) return h.get(); }
        // all the words somewhere in the name: what we have of it, else the shortest name
        for (String t : words) {
            Set<String> parts = new HashSet<>(Arrays.asList(t.split("_")));
            Optional<String> h = ids.stream().filter(i -> Arrays.asList(Names.path(i).split("[_/]")).containsAll(parts)).min(Comparator.comparing((String i) -> -Math.min(1, own.getOrDefault(i, 0))).thenComparing(i -> own.getOrDefault(i, 0) > 0 ? -own.get(i) : 0).thenComparing(i -> i.length()).thenComparing(best));
            if (h.isPresent()) return h.get();
        }
        return null;
    }
    /** Where a thing lies, in words. */
    public static String where(Brain b, String said) {
        String id = find(b, said);
        if (id == null) return "I know nothing called \"" + said.replace('_', ' ') + "\"";
        List<Chests.Rec> l = new ArrayList<>();
        for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && r.items.getOrDefault(id, 0) > 0) l.add(r);
        l.sort(Comparator.comparing((Chests.Rec r) -> b.room == null || !b.room.has(r.dim, r.pos)).thenComparing(r -> -r.items.get(id)));
        int bag = b.bag.count(id);
        if (l.isEmpty()) return bag > 0 ? "I carry " + bag + " " + id + ", there is none in the chests" : "there is no " + id + " here. /bot deliver " + id + " makes some";
        StringJoiner j = new StringJoiner("; ");
        for (Chests.Rec r : l.subList(0, Math.min(3, l.size()))) j.add(r.items.get(id) + (b.room != null && b.room.has(r.dim, r.pos) ? ", " + b.room.name(r.pos) : b.room != null && b.room.isDesk(r.dim, r.pos) ? ", hand-out barrel by the door" : ", chest at " + P.str(r.pos)));
        return id + ": " + j + (l.size() > 3 ? "; and " + (l.size() - 3) + " more places" : "") + (bag > 0 ? "; I carry " + bag : "");
    }

    // ---------------------------------------------------------------- building it

    /** Wood at hand, in logs: here at home and in the bag. */
    public static int wood(Brain b) {
        double n = 0;
        Map<String, Integer> own = new TreeMap<>(b.owned(false));
        if (b.home != null) for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(b.me.dimension()) && !b.chests.machine.test(r) && !b.chests.closed.test(r) && P.dist(r.pos, P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 48) r.items.forEach((k, v) -> own.merge(k, v, Integer::sum));
        for (var e : own.entrySet()) n += barrel(e.getKey()) ? e.getValue() * 1.75 : Names.isLog(e.getKey()) ? e.getValue() : e.getKey().endsWith("_planks") ? e.getValue() / 4.0 : 0;
        return (int) n;
    }
    static boolean barrel(String id) { return Names.path(id).equals("barrel") || id.matches("(betterend|betternether|quark|aether):.*_barrel"); }
    /** The spot for the middle, or null. Bumps, trees, holes and shallow water are no obstacle, only work. */
    public static int[] site(Brain b) {
        if (b.home == null) return null;
        int hx = P.x(b.home.pos()), hy = P.y(b.home.pos()), hz = P.z(b.home.pos());
        int[] best = null; double bs = 130;
        for (int r = 6; r <= 34; r += 2) for (int dx = -r; dx <= r; dx += 2) for (int dz = -r; dz <= r; dz += 2) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
            double way = Math.hypot(dx, dz) * 1.2;
            if (way >= bs) continue;
            for (int dy = 0; dy <= 4; dy++) for (int s = -1; s <= (dy == 0 ? -1 : 1); s += 2) {
                double c = cost(b, hx + dx, hy + dy * s, hz + dz, bs - way - dy) + way + dy;
                if (c < bs) { bs = c; best = new int[] {hx + dx, hy + dy * s, hz + dz}; }
            }
        }
        return best;
    }
    private static double cost(Brain b, int x, int y, int z, double most) {
        double n = 0; int seen = 0;
        if (!b.care().taken(x - 3, z - 3, x + 3, z + 4, 2).isEmpty()) return 9999;
        for (Stations.Built q : b.stations.built) { if (!b.stations.modules.containsKey(q.id) || !q.dim.equals(b.me.dimension())) continue; int[] w = b.stations.box(q); if (x + 5 >= w[0] && x - 5 <= w[3] && z + 6 >= w[2] && z - 5 <= w[5]) return 9999; }
        for (int dz = -3; dz <= 4; dz++) for (int dx = -3; dx <= 3; dx++) {
            if (dz == 4 && Math.abs(dx) > 1) continue;
            if (b.foreign(x + dx, z + dz)) return 9999;
            for (int h = 0; h < HIGH; h++) {
                if (!b.mem.known(x + dx, y + h, z + dz)) { n += h < 2 ? 0.6 : 0.2; continue; }
                Cells.Info i = b.mem.info(x + dx, y + h, z + dz);
                if (i.is(Cells.LAVA | Cells.WATER | Cells.CONTAINER | Cells.MACHINE | Cells.CROP | Cells.BED)) return 9999;
                if (i.height > 0) { if (!Flatten.mayGo(i)) return 9999; n += i.is(Cells.LOG) ? 2.5 : 1; }
            }
            if (!b.mem.known(x + dx, y - 1, z + dz)) { n += 1; } else {
                seen++;
                Cells.Info f = b.mem.info(x + dx, y - 1, z + dz);
                if (f.is(Cells.LAVA | Cells.CONTAINER | Cells.MACHINE | Cells.CROP) || f.id.endsWith("farmland")) return 9999;
                if (!floor(f)) { n += 1.5; if (f.height > 0 && !Flatten.mayGo(f)) return 9999; if (!floor(b.mem.info(x + dx, y - 2, z + dz))) n += 0.7; }
            }
            if (n > most) return 9999;
        }
        return seen < 34 ? 9999 : n;
    }
    private static boolean floor(Cells.Info i) { return i.is(Cells.FULL) && !i.is(Cells.LEAVES); }

    /** Put up the next wall, or as much of it as there is wood for. */
    public static final class Build extends Task {
        private int fails, looks, spins, up, wait;
        private String err = "";
        private long since;
        private final Map<Long, Integer> tried = new HashMap<>();
        private int put;
        private boolean over;
        public Build(Brain b) { super(b, "barrels"); note = "a wall of barrels"; }
        public void childDone(Task c, boolean good) { if (!good) { fails++; err = c.note; } }
        private boolean once(int[] c, int most) { return tried.merge(P.pack(c[0], c[1], c[2]), 1, Integer::sum) <= most; }
        private R stop(String why) { b.save(); return put > 0 ? done("put up " + put + " barrels: " + why) : fail(why); }
        public R tick(Out out) {
            if (b.home == null || !b.home.dim().equals(b.me.dimension())) return fail("not at home");
            if (over) return done("a wall of barrels");
            if (fails > 12) return stop("the barrel room does not get on: " + err);
            Barrels s = b.room;
            if (s == null) {
                int[] q = site(b);
                if (q == null) { if (++looks > 1) return fail("I see no place for a barrel room near home"); b.push(new Tasks.Survey(b, null, 4), "a place for the barrels"); return R.RUN; }
                s = b.room = new Barrels(); s.dim = b.me.dimension(); s.x = q[0]; s.y = q[1]; s.z = q[2];
                b.event("note", "the barrel room goes to " + s.x + " " + s.y + " " + s.z);
                b.save();
            }
            if (s.walls >= WALLS) return done("the barrel room is full size");
            at(P.pack(s.x, s.y, s.z));
            if (Math.hypot(s.x + 0.5 - b.me.x(), s.z + 0.5 - b.me.z()) > 14) { b.push(new Tasks.Goto(b, s.x, s.y, s.z, 5), "to the barrel room"); if (++spins > 6) return stop("no way to the barrel room"); return R.RUN; }
            List<int[]> cells = new ArrayList<>(s.wall(s.walls)), want = new ArrayList<>();
            if (s.walls == 0) cells.add(0, new int[] {s.x + DESK, s.y, s.z + 3});
            // room to stand and to see: what grows or lies there goes away
            for (int h = HIGH; h >= 0; h--) for (int dz = -2; dz <= 4; dz++) for (int dx = -2; dx <= 2; dx++) {
                if (dz > 2 && (Math.abs(dx) > 0 || h > 1) || h == HIGH && (dx != 0 || dz != 0)) continue;
                int[] c = {s.x + dx, s.y + h, s.z + dz};
                if (block(c) && once(c, 3)) { b.push(new Tasks.Mine(b, c[0], c[1], c[2]).within(25), "room for the barrels"); return R.RUN; }
            }
            for (int[] c : cells) if (block(c) && once(c, 3)) { b.push(new Tasks.Mine(b, c[0], c[1], c[2]).within(25), "room for the barrels"); return R.RUN; }
            // solid ground: from what is firm outwards, so that every block has something to hold on to
            List<int[]> low = new ArrayList<>();
            for (int dz = -2; dz <= 4; dz++) for (int dx = -2; dx <= 2; dx++) if (dz <= 2 || dx == 0) low.add(new int[] {s.x + dx, s.y - 1, s.z + dz});
            for (int[] c : cells) if (c[1] == s.y) low.add(new int[] {c[0], s.y - 1, c[2]});
            int holes = 0; int[] next = null;
            for (int[] c : low) if (!floor(b.mem.info(c[0], c[1], c[2])) && b.mem.known(c[0], c[1], c[2])) {
                if (tried.getOrDefault(P.pack(c[0], c[1], c[2]), 0) >= 4) continue;
                holes++;
                boolean firm = floor(b.mem.info(c[0], c[1] - 1, c[2]));
                for (int[] d : Avatar.FACE) if (d[1] == 0) firm |= floor(b.mem.info(c[0] + d[0], c[1], c[2] + d[2]));
                if (firm && (next == null || P.dist(P.pack(c[0], c[1], c[2]), b.me.x(), b.me.y(), b.me.z()) < P.dist(P.pack(next[0], next[1], next[2]), b.me.x(), b.me.y(), b.me.z()))) next = c;
            }
            if (next != null) {
                String brick = null; int most = 0;
                for (int k = 0; k < 36; k++) { ItemView i = b.me.bag().get(k); if (!i.empty() && i.building && !i.id.endsWith("_planks") && !Names.isLog(i.id) && b.bag.count(i.id) > most) { most = b.bag.count(i.id); brick = i.id; } }
                if (brick == null) { if (++looks > 4) return stop("nothing to fill the ground with"); if (!Work.bring(b, Map.of("minecraft:cobblestone", holes), "solid ground")) b.push(Work.obtain(b, "minecraft:cobblestone", Math.min(64, holes)), "solid ground for the barrels"); return R.RUN; }
                once(next, 9);
                b.push(new Tasks.Place(b, brick, next[0], next[1], next[2], false).within(25), "solid ground");
                return R.RUN;
            }
            // where wheat grows no barrel goes: that corner stays open
            for (int[] c : cells) if (!stands(c) && b.care().inTheWay(c[0], s.y, c[2]) <= 0) want.add(c);
            if (want.isEmpty()) {
                if (b.me.footY() > s.y || !b.scaffold.isEmpty() && wait++ < 2) { up = 0; b.push(new Work.StepsDown(b, s.x, s.y, s.z, null).within(40), "taking my steps down"); return R.RUN; }
                s.walls++;
                b.save();
                b.event("barrels", s.walls + " of 4 walls stand, " + s.free(b.chests) + " free slots");
                over = true;
                if (s.walls == 1 && b.bag.count("minecraft:torch") > 0) b.push(new Tasks.Place(b, "minecraft:torch", s.x, s.y, s.z + 4, true).within(20), "light in the barrel room");
                return R.RUN;
            }
            String have = null;
            for (int k = 0; k < 36; k++) { ItemView i = b.me.bag().get(k); if (!i.empty() && barrel(i.id)) have = i.id; }
            if (have == null) {
                if (up > 0) { up = 0; b.push(new Work.StepsDown(b, s.x, s.y, s.z, null).within(40), "taking my steps down"); return R.RUN; }
                if (++looks > 9) return stop("no more wood for barrels");
                int n = Math.min(want.size(), 21);
                if (!Work.bring(b, Map.of("minecraft:barrel", n), "barrels")) b.push(Work.obtain(b, "minecraft:barrel", n), "barrels for the wall");
                return R.RUN;
            }
            // the lowest first; the third and fourth row from a step or two of cobblestone in the middle
            int[] c = want.get(0);
            for (int[] q : want) if (q[1] < c[1] || q[1] == c[1] && b.hands.support(q[0], q[1], q[2], false) != null && b.hands.support(c[0], c[1], c[2], false) == null) c = q;
            int need = Math.max(0, c[1] - s.y - 1);
            boolean middle = Math.hypot(s.x + 0.5 - b.me.x(), s.z + 0.5 - b.me.z()) < 0.45 && b.me.onGround();
            int stand = b.me.footY() - s.y;
            if (!middle || stand < need) {
                if (need > 0 && b.bag.countBuilding() < need - Math.max(0, stand)) { if (++looks > 9) return stop("no blocks for a step"); b.push(Work.obtain(b, "minecraft:cobblestone", 4), "a step"); return R.RUN; }
                Nav.State q = Tasks.walk(b, out, new Goal.Near(s.x, s.y + Math.max(need, Math.max(0, middle ? stand : 0)), s.z, 0), new Nav.Style().place(true));
                if (q == Nav.State.FAILED) { b.nav.stop(); if (++fails > 6) return stop("I cannot stand in the middle: " + b.nav.why); }
                if (q == Nav.State.ARRIVED) { b.nav.stop(); double mx = s.x + 0.5 - b.me.x(), mz = s.z + 0.5 - b.me.z(); if (Math.hypot(mx, mz) > 0.3) { out.move(b.me, mx, mz); out.sneak = true; } if (++spins > 400) return stop("I cannot stand in the middle"); }
                up = Math.max(up, need); since = b.tick;
                return R.RUN;
            }
            b.nav.stop();
            if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
            final int[] t = c;
            if (b.tick - since > 140) { since = b.tick; fails++; err = "a barrel will not go to " + t[0] + " " + t[1] + " " + t[2] + ", there is " + Names.path(b.mem.info(t[0], t[1], t[2]).id) + ", holding " + Names.path(b.bag.held().id); if (!once(t, 3)) return stop(err); }
            b.hands.place(out, t[0], t[1], t[2], i -> barrel(i.id), false);
            out.sneak = true; // or the barrel below opens
            stands(t);
            return R.RUN;
        }
        private boolean stands(int[] c) {
            Cells.Info i = b.mem.info(c[0], c[1], c[2]);
            if (!barrel(i.id)) return false;
            long p = P.pack(c[0], c[1], c[2]);
            if (b.chests.get(b.me.dimension(), p) == null) { b.chests.fresh(b.me.dimension(), p, i.id, 27); put++; since = b.tick; }
            return true;
        }
        /** Something solid that does not belong there and may go. */
        private boolean block(int[] c) {
            if (!b.mem.known(c[0], c[1], c[2]) || b.scaffold.contains(P.pack(c[0], c[1], c[2]))) return false;
            Cells.Info i = b.mem.info(c[0], c[1], c[2]);
            if (b.room != null && b.room.bed && Flatten.lamp(i)) return false; // the light in there is mine
            return !barrel(i.id) && (i.height > 0 || Flatten.lamp(i) || i.is(Cells.LEAVES)) && Flatten.mayGo(i);
        }
    }

    // ---------------------------------------------------------------- filling it, and handing out

    static final String TERMINAL = "toms_storage:storage_terminal", CONNECTOR = "toms_storage:inventory_connector";
    /** Tom's storage terminal over the door: a barrel in three corners so that all walls touch, the connector over the doorway, the screen on its inside. */
    public static final class Screen extends Task {
        private int fails, spins;
        private String err = "";
        private long since;
        private String trying = "";
        public Screen(Brain b) { super(b, "terminal"); note = "the storage terminal"; since = b.tick; }
        public void childDone(Task c, boolean good) { if (!good) { fails++; err = c.note; } }
        public R tick(Out out) {
            Barrels s = b.room;
            if (s == null || s.walls < WALLS) return fail("all four walls first");
            if (fails > 5) return fail("the terminal does not go up: " + err);
            Map<String, Integer> need = new LinkedHashMap<>();
            List<Object[]> todo = new ArrayList<>();
            for (int[] c : new int[][] {{-3, 0, 3}, {-3, 0, -3}, {3, 0, -3}}) { int[] q = {s.x + c[0], s.y, s.z + c[2]}; if (!barrel(b.mem.info(q[0], q[1], q[2]).id)) { need.merge("minecraft:barrel", 1, Integer::sum); todo.add(new Object[] {q, "minecraft:barrel"}); } }
            int[] over = {s.x, s.y + 2, s.z + 3}, screen = {s.x, s.y + 2, s.z + 2};
            if (!b.mem.info(over[0], over[1], over[2]).id.equals(CONNECTOR)) { need.put(CONNECTOR, 1); todo.add(new Object[] {over, CONNECTOR}); }
            if (!b.mem.info(screen[0], screen[1], screen[2]).id.equals(TERMINAL)) { need.put(TERMINAL, 1); todo.add(new Object[] {screen, TERMINAL}); }
            if (todo.isEmpty()) { s.screen = true; b.save(); b.event("terminal", "the storage terminal hangs over the door of the barrel room and shows every barrel"); return done("the terminal is up"); }
            if (Work.bring(b, need, "for the terminal")) { if (++spins > 8) return fail("cannot fetch the parts"); return R.RUN; }
            for (var e : need.entrySet()) if (b.bag.count(e.getKey()) < e.getValue()) { if (++spins > 8) return fail("I have no " + e.getKey()); b.push(Work.obtain(b, e.getKey(), e.getValue()), "for the terminal"); return R.RUN; }
            int[] c = (int[]) todo.get(0)[0]; String id = (String) todo.get(0)[1];
            if (id.equals("minecraft:barrel")) { // from outside: solid ground first
                if (!floor(b.mem.info(c[0], c[1] - 1, c[2]))) { b.push(new Tasks.Place(b, "minecraft:cobblestone", c[0], c[1] - 1, c[2], false).within(40), "solid ground"); if (b.bag.count("minecraft:cobblestone") == 0) b.push(Work.obtain(b, "minecraft:cobblestone", 4), "solid ground"); return R.RUN; }
                b.push(new Tasks.Place(b, id, c[0], c[1], c[2], false).within(60), "a corner"); return R.RUN;
            }
            if (Math.hypot(s.x + 0.5 - b.me.x(), s.z + 0.5 - b.me.z()) > 0.6) { b.push(new Tasks.Goto(b, s.x, s.y, s.z, 0).within(60), "into the middle"); if (++spins > 8) return fail("no way into the barrel room"); since = b.tick; return R.RUN; }
            if (!id.equals(trying)) { trying = id; since = b.tick; }
            if (b.tick - since > 200) return fail("the " + id + " will not go to " + c[0] + " " + c[1] + " " + c[2]);
            b.hands.place(out, c[0], c[1], c[2], i -> i.id.equals(id), false);
            out.sneak = true; // the connector has a menu of its own: a plain click would open it
            return R.RUN;
        }
    }
    /** Bags of things from the loose chests at home into the barrels. */
    public static final class MoveIn extends Task {
        private final Map<Long, Integer> did = new HashMap<>();
        private int moved, trips, fails;
        private boolean loaded;
        private long step;
        public MoveIn(Brain b) { super(b, "move_in"); note = "loose chests into the barrels"; }
        public void childDone(Task c, boolean good) { if (!good) fails++; }
        /** A chest at home with something in it that should be in the barrels. */
        static Chests.Rec loose(Brain b, Set<Long> skip) {
            Chests.Rec best = null; double bd = 1e9;
            if (b.room == null || b.home == null) return null;
            for (Chests.Rec r : b.chests.all.values()) {
                if (!r.dim.equals(b.me.dimension()) || skip.contains(r.pos) || b.room.has(r.dim, r.pos) || b.room.isDesk(r.dim, r.pos) || b.chests.machine.test(r) || b.chests.closed.test(r) || b.chests.buried.test(r) || r.block != null && r.block.startsWith("lootr:")) continue;
                double d = P.dist(r.pos, b.room.x, b.room.y, b.room.z);
                if (d > 48 || d >= bd || r.items.keySet().stream().noneMatch(i -> wanted(b, i))) continue;
                bd = d; best = r;
            }
            return best;
        }
        /** Plain stone and earth by the chest load may stay where it is. */
        private static boolean wanted(Brain b, String id) {
            if (!Names.path(id).matches("cobblestone|cobbled_deepslate|dirt|gravel|sand|netherrack|mud|tuff|granite|diorite")) return true;
            int n = 0;
            for (Chests.Rec r : b.chests.all.values()) if (b.room.has(r.dim, r.pos)) n += r.items.getOrDefault(id, 0);
            return n < 256;
        }
        public R tick(Out out) {
            if (b.room == null) return fail("there is no barrel room");
            if (fails > 5 || trips > 40) return done("moved " + moved + " stacks in");
            if (loaded || b.bag.free() < 6) { loaded = false; trips++; b.push(new Tasks.Deposit(b, "junk", 0, null), "into the barrels"); return R.RUN; }
            Set<Long> skip = new HashSet<>(); did.forEach((k, v) -> { if (v > 2) skip.add(k); });
            Chests.Rec r = b.room.free(b.chests) < 6 ? null : loose(b, skip);
            if (r == null) return done("moved " + moved + " stacks into the barrels");
            did.merge(r.pos, 1, Integer::sum);
            loaded = true;
            b.push(new Work.Visit(b, "emptying a loose chest", r.pos, 900, (v, o) -> {
                if (b.tick < step) return R.RUN;
                step = b.tick + 3 + b.rnd.nextInt(3);
                if (b.bag.free() > 2) for (int i = 0; i < v.own; i++) { ItemView k = v.slots.get(i); if (k.empty() || !wanted(b, k.id)) continue; b.me.click(i, 0, Avatar.Click.QUICK); moved++; return R.RUN; }
                b.chests.record(b.me.dimension(), r.pos, r.block, b.me.menu() != null ? b.me.menu() : v);
                return R.DONE;
            }), "moving in");
            return R.RUN;
        }
    }

    /**
     * The room closed and my bed in it. Where I wake up after dying I have nothing on me: with walls round it and a door that is shut,
     * nobody waits beside it. Walls that no barrels stand in yet get plain stone for now, the barrels take its place later.
     */
    public static final class Bedroom extends Task {
        private int tries, looks, clicks, shuts; private String err = "";
        private long wait; private boolean carry;
        private final Map<Long, Integer> tried = new HashMap<>();
        public Bedroom(Brain b) { super(b, "bedroom"); note = "my bed goes behind the barrels"; }
        public void childDone(Task c, boolean good) { if (!good) { tries++; err = c.note; } }
        private boolean solid(int x, int y, int z) { Cells.Info i = b.mem.info(x, y, z); return i.height >= 0.9 && !i.is(Cells.DOOR); }
        /** Where somebody could still walk in, from below. The doorway is not one of them. */
        static List<int[]> gaps(Brain b, Barrels s) {
            List<int[]> l = new ArrayList<>();
            for (int h = 0; h < 3; h++) for (int w = 0; w < WALLS; w++) for (int k = -2; k <= 2; k++) {
                if (w == 3 && k == 0) continue;
                int[] c = s.cell(w, k, h);
                Cells.Info i = b.mem.info(c[0], c[1], c[2]);
                if (b.mem.known(c[0], c[1], c[2]) && i.height >= 0.9) continue;
                // over the wheat no stone: one step further in then
                if (b.care().inTheWay(c[0], c[1], c[2]) > 0) {
                    int[] q = {c[0] - Integer.signum(c[0] - s.x) * (Math.abs(c[0] - s.x) == 3 ? 1 : 0), c[1], c[2] - Integer.signum(c[2] - s.z) * (Math.abs(c[2] - s.z) == 3 ? 1 : 0)};
                    if (h > 1 || b.mem.info(q[0], q[1], q[2]).height >= 0.9) continue;
                    c = q;
                }
                l.add(c);
            }
            return l;
        }
        private static String door(Brain b) {
            for (int k = 0; k < 36; k++) { ItemView i = b.me.bag().get(k); if (!i.empty() && i.id.endsWith("_door") && !i.id.contains("iron") && !i.id.contains("trap")) return i.id; }
            Map<String, Integer> own = b.owned(true); String best = "minecraft:oak_door"; int most = 0;
            for (var e : own.entrySet()) { String q = e.getKey(); boolean log = Names.isLog(q); if (!q.startsWith("minecraft:") || !log && !q.endsWith("_planks")) continue; int n = e.getValue() * (log ? 4 : 1); String d = q.replace("stripped_", "").replaceAll("_(log|wood|stem|hyphae|planks)$", "") + "_door"; if (n > most) { most = n; best = d; } }
            return best;
        }
        /** The long side of the bed along the east wall: from two steps south of it, looking north. */
        private int[] foot(Barrels s) { return new int[] {s.x + 2, s.y, s.z - 1}; }
        private boolean at(double x, double z, Out out) {
            double dx = x + 0.5 - b.me.x(), dz = z + 0.5 - b.me.z();
            if (Math.hypot(dx, dz) < 0.3) { b.nav.stop(); return true; }
            if (Math.hypot(dx, dz) < 1.2 && b.me.onGround()) { b.nav.stop(); out.move(b.me, dx, dz); out.sneak = true; return false; }
            Nav.State q = Tasks.walk(b, out, new Goal.Near(P.floor(x), b.room.y, P.floor(z), 0), new Nav.Style());
            if (q == Nav.State.FAILED) { b.nav.stop(); tries++; }
            return false;
        }
        public R tick(Out out) {
            Barrels s = b.room;
            if (s == null || s.walls == 0 || !s.dim.equals(b.me.dimension())) return fail("there is no barrel room here");
            if (tries > 9) return fail("the bedroom does not get on: " + err);
            if (b.tick < wait) return R.RUN;
            at(P.pack(s.x, s.y, s.z));
            if (Math.hypot(s.x + 0.5 - b.me.x(), s.z + 0.5 - b.me.z()) > 9) { if (++looks > 9) return fail("no way to the barrel room"); b.push(new Tasks.Goto(b, s.x, s.y, s.z, 1), "to the barrel room"); return R.RUN; }
            if (b.me.menu() != null) { b.me.closeMenu(); return R.RUN; }
            // 1. the walls, the lowest first
            List<int[]> open = gaps(b, s); open.removeIf(c -> tried.getOrDefault(P.pack(c[0], c[1], c[2]), 0) > 2);
            if (!open.isEmpty()) {
                note = "shutting the barrel room, " + open.size() + " holes";
                if (b.bag.count("minecraft:cobblestone") < Math.min(open.size(), 8)) { if (++looks > 9) return fail("no stone for the walls"); int n = Math.min(64, open.size()); if (!Work.bring(b, Map.of("minecraft:cobblestone", n), "walls")) b.push(Work.obtain(b, "minecraft:cobblestone", n), "walls"); return R.RUN; }
                int[] c = open.get(0); double cd = 1e9;
                for (int[] q : open) { double d = P.dist(P.pack(q[0], q[1], q[2]), b.me.x(), b.me.y(), b.me.z()) + (q[1] - s.y) * 40; if (d < cd) { cd = d; c = q; } }
                tried.merge(P.pack(c[0], c[1], c[2]), 1, Integer::sum);
                b.push(new Tasks.Place(b, "minecraft:cobblestone", c[0], c[1], c[2], false).within(25), "a wall for now");
                return R.RUN;
            }
            for (int[] c : gaps(b, s)) if (c[1] < s.y + 2) return fail("a hole at " + P.str(P.pack(c[0], c[1], c[2])) + " stays open: " + err);
            // my own steps from the upper rows are not furniture
            for (int h = 3; h >= 0; h--) for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 3; dy++) {
                if (dy > 1 && dx != 0) continue;
                Cells.Info i = b.mem.info(s.x + dx, s.y + h, s.z + dy); long q = P.pack(s.x + dx, s.y + h, s.z + dy);
                if (i.height > 0 && !i.is(Cells.DOOR) && Flatten.mayGo(i) && !(dy == 3 && h > 1) && tried.merge(-q, 1, Integer::sum) < 4) { b.push(new Tasks.Mine(b, s.x + dx, s.y + h, s.z + dy).within(20), "my step"); return R.RUN; }
            }
            // 2. the door, from the middle and looking south, so that it stands across the way
            int dz = s.z + 3;
            if (!b.mem.info(s.x, s.y, dz).is(Cells.DOOR)) {
                String d = door(b);
                if (b.bag.count(d) == 0) { if (++looks > 9) return fail("no door"); if (!Work.bring(b, Map.of(d, 1), "a door")) b.push(Work.obtain(b, d, 1), "a door"); return R.RUN; }
                note = "a door for the barrel room";
                if (!at(s.x, s.z, out)) return R.RUN;
                if (tried.merge(1L, 1, Integer::sum) > 4) return fail("the door will not stand: " + err);
                b.push(new Tasks.Place(b, d, s.x, s.y, dz, true).within(20), "a door");
                return R.RUN;
            }
            if ("true".equals(b.mem.info(s.x, s.y, dz).prop("open")) && shuts < 6) { if (!at(s.x, s.z + 1, out)) return R.RUN; if (b.hands.click(out, s.x, s.y, dz)) { shuts++; wait = b.tick + 15; } return R.RUN; }
            // 3. light, or something hatches in here
            if (b.bag.count("minecraft:torch") > 0 && b.mem.info(s.x - 2, s.y, s.z + 2).is(Cells.AIR) && tried.merge(2L, 1, Integer::sum) < 3) { b.push(new Tasks.Place(b, "minecraft:torch", s.x - 2, s.y, s.z + 2, true).within(20), "light in here"); return R.RUN; }
            // 4. the bed
            int[] f = foot(s);
            if (!b.mem.info(f[0], f[1], f[2]).is(Cells.BED)) {
                String have = Farm.HomeBed.item(b);
                if (have.isEmpty()) {
                    if (++looks > 9) return fail("I have no bed");
                    for (var e : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(e.getIntValue()).is(Cells.BED) && b.home != null && P.dist(e.getLongKey(), P.x(b.home.pos()), P.y(b.home.pos()), P.z(b.home.pos())) < 30 && !b.shut(e.getLongKey())) {
                        long q = e.getLongKey();
                        b.push(new Tasks.Collect(b, i -> i.endsWith("_bed"), 6, 8).at_(q), "my bed"); b.push(new Tasks.Mine(b, P.x(q), P.y(q), P.z(q)).within(40), "taking my bed along"); return R.RUN;
                    }
                    for (String q : b.chests.totals(b.me.dimension()).keySet()) if (q.endsWith("_bed")) { b.push(new Tasks.Withdraw(b, q, 1, null).within(120), "my bed"); return R.RUN; }
                    b.push(Work.obtain(b, "minecraft:white_bed", 1).within(240), "a bed"); return R.RUN;
                }
                note = "my bed goes in here";
                for (int k = 0; k < 2; k++) if (b.mem.info(f[0], f[1], f[2] - k).height > 0) { if (tried.merge(3L, 1, Integer::sum) > 4) return fail("no room for the bed"); b.push(new Tasks.Mine(b, f[0], f[1], f[2] - k).within(20), "room for the bed"); return R.RUN; }
                if (!at(f[0], f[2] + 2, out)) return R.RUN;
                if (tried.merge(4L, 1, Integer::sum) > 4) return fail("the bed will not stand: " + err);
                b.push(new Tasks.Place(b, have, f[0], f[1], f[2], true).within(20), "my bed");
                return R.RUN;
            }
            // 5. touched once, so that this is where I wake up
            long q = P.pack(f[0], f[1], f[2]);
            if (clicks > 0) { b.bedStale = false; b.bedAt = q; s.bed = true; b.save(); b.event("bed_set", "I wake up behind the barrels from now on, at " + P.str(q)); return done("my bed stands behind walls and a door"); }
            if (!at(f[0], f[2] + 2, out)) return R.RUN;
            if (b.hands.click(out, f[0], f[1], f[2])) { clicks++; wait = b.tick + 30; }
            else if (++looks > 400) return fail("I cannot touch the bed");
            return R.RUN;
        }
    }

    private static final Set<String> MINE = Set.of("minecraft:cobblestone", "minecraft:dirt", "minecraft:cobbled_deepslate", "minecraft:netherrack", "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:stone");
    /** What I stood on while building and left there: outside before the door, and on top of the walls. */
    List<Long> litter(Brain b) {
        List<Long> l = new ArrayList<>();
        for (int h = 7; h >= HIGH; h--) for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) if (Math.max(Math.abs(dx), Math.abs(dz)) == 3 && b.mem.known(x + dx, y + h, z + dz) && MINE.contains(b.mem.info(x + dx, y + h, z + dz).id)) l.add(P.pack(x + dx, y + h, z + dz));
        if (b.mem.info(x, y, z + 3).is(Cells.DOOR)) for (int h = 2; h >= 0; h--) for (int dz = 4; dz <= 5; dz++) if (b.mem.known(x, y + h, z + dz) && b.mem.info(x, y + h, z + dz).height > 0 && (h < 2 || MINE.contains(b.mem.info(x, y + h, z + dz).id)) && Flatten.mayGo(b.mem.info(x, y + h, z + dz))) l.add(P.pack(x, y + h, z + dz));
        l.removeIf(p -> b.avoid.getOrDefault(p, 0L) > b.tick);
        return l;
    }
    /** The way to the door free, and nothing left lying on the walls. */
    public static final class Clean extends Task {
        private int done; private long now = Long.MIN_VALUE;
        Clean(Brain b) { super(b, "clean_room"); note = "my old steps round the barrel room"; }
        public void childDone(Task c, boolean good) { if (now == Long.MIN_VALUE) return; if (good) done++; else b.avoid.put(now, b.tick + 24000); now = Long.MIN_VALUE; }
        public R tick(Out out) {
            Barrels s = b.room; if (s == null || !s.dim.equals(b.me.dimension())) return fail("there is no barrel room here");
            List<Long> l = s.litter(b);
            if (l.isEmpty()) { if (!b.scaffold.isEmpty() && steps++ < 2) { b.push(new Work.StepsDown(b, s.x, s.y, s.z + 6, null).within(60), "taking my steps down"); return R.RUN; } return done("took " + done + " old steps away"); }
            // the way to the door comes first
            now = l.get(l.size() - 1); for (long p : l) if (P.y(p) < s.y + HIGH) { now = p; break; }
            if (b.me.menu() == null) b.push(new Tasks.Mine(b, P.x(now), P.y(now), P.z(now)).within(40), "my old step"); else { b.me.closeMenu(); now = Long.MIN_VALUE; }
            return R.RUN;
        }
        private int steps;
    }

    /** Something for a person: into the hand-out barrel, made first when there is none. */
    public static final class Deliver extends Task {
        private final String id;
        private final int n, keep;
        private int gets;
        private boolean putting;
        private String err = "";
        Deliver(Brain b, String id, int n) { super(b, "deliver"); this.id = id; this.n = n; keep = b.bag.count(i -> i.id.equals(id) && i.maxDamage > 0) > 0 ? 1 : 0; note = n + " " + id; }
        public void childDone(Task c, boolean good) { if (!good) err = c.note; else if (putting) putting = false; }
        private boolean sent;
        public R tick(Out out) {
            boolean desk = b.room != null && b.room.walls > 0 && b.room.dim.equals(b.me.dimension());
            if (sent) {
                if (putting) { if (desk) { b.event("note", "the hand-out barrel is full, take something out"); return fail("the hand-out barrel takes no more: " + err); } return fail(err); }
                String at = desk ? "the hand-out barrel by the door of the barrel room, " + P.str(b.room.desk()) : "a chest at home";
                b.event("delivered", n + " " + id + ": in " + at);
                return done(n + " " + id + " in " + at);
            }
            int have = b.bag.count(id);
            if (have < n + keep) {
                if (++gets > 4) return fail("I cannot get " + n + " " + id + (err.isEmpty() ? "" : ": " + err));
                int miss = n + keep - have, lies = b.chests.total(id, b.me.dimension());
                if (lies > 0) { b.push(new Tasks.Withdraw(b, id, Math.min(miss, lies), null), "for you"); return R.RUN; }
                b.push(new Work.Get(b, Map.of(id, b.owned(true).getOrDefault(id, 0) + miss), true).just(id, n + keep), "for you");
                return R.RUN;
            }
            sent = putting = true; err = "";
            b.push(new Tasks.Deposit(b, id, n, desk ? b.room.desk() : null), "for you");
            return R.RUN;
        }
    }

    /** Whatever the stock list wants more of than there is, a good few things at a time. */
    public static final class Restock extends Task {
        private final List<String[]> rows = new ArrayList<>();
        private final int most;
        private int at, got, bad, ironGo;
        private String now = "", problem = "";
        /** @param most stop after this many things */
        public Restock(Brain b, int most) {
            super(b, "restock"); this.most = most + 9; note = "filling up the stock";
            try {
                List<String> l = java.nio.file.Files.readAllLines(b.plan.folder.resolve("stock_plan.csv"));
                List<String> head = cut(l.get(0));
                int id = head.indexOf("item_id"), min = head.indexOf("min_stock"), first = head.indexOf("first_stock"), after = head.indexOf("available_after_step");
                if (id < 0 || min < 0) throw new IllegalArgumentException("no item_id or min_stock in the first line");
                for (String s : l.subList(1, l.size())) { List<String> c = cut(s); if (c.size() <= Math.max(id, min) || num(c, min) <= 0) continue; rows.add(new String[] {c.get(id), "" + num(c, min), "" + Math.max(num(c, min), num(c, first)), after < 0 || after >= c.size() ? "" : c.get(after)}); }
                // a second outfit in the chest: after a death it takes one visit and not a quarter of an hour
                String[][] kit = {{"iron_sword", "2"}, {"iron_pickaxe", "2"}, {"shield", "1"}, {"iron_chestplate", "1"}, {"iron_leggings", "1"}, {"iron_helmet", "1"}, {"iron_boots", "1"}, {"torch", "32"}, {"bread", "24"}};
                for (int k = 0; k < kit.length; k++) rows.add(k, new String[] {"minecraft:" + kit[k][0], kit[k][1], kit[k][1], ""});
            } catch (Exception e) { problem = "cannot read stock_plan.csv: " + e.getMessage(); }
        }
        private static int num(List<String> c, int i) { try { return i < 0 || i >= c.size() ? 0 : (int) Double.parseDouble(c.get(i).trim()); } catch (NumberFormatException e) { return 0; } }
        /** One line of the file; a name in quotes may hold a comma. */
        static List<String> cut(String s) {
            List<String> l = new ArrayList<>(); StringBuilder t = new StringBuilder(); boolean q = false;
            for (char c : s.replace("\uFEFF", "").toCharArray()) if (c == '"') q = !q; else if (c == ',' && !q) { l.add(t.toString()); t.setLength(0); } else t.append(c);
            l.add(t.toString());
            return l;
        }
        public void childDone(Task c, boolean good) { if (now.isEmpty()) return; if (good) got++; else { bad++; b.plan.misses.merge(now, 1, Integer::sum); } now = ""; }
        public R tick(Out out) {
            if (!problem.isEmpty()) return fail(problem);
            Map<String, Integer> own = b.owned(true);
            int iron = own.getOrDefault("minecraft:raw_iron", 0) + own.getOrDefault("minecraft:iron_ingot", 0);
            // never down to the last bit of iron: tools and armour come out of it
            if (iron < 40 && ironGo < 2) { ironGo++; note = "iron in reserve"; b.push(Work.obtain(b, "minecraft:raw_iron", 48).within(900), "iron in reserve"); return R.RUN; }
            for (; at < rows.size() && got + bad < most; at++) {
                String[] r = rows.get(at);
                int have = own.getOrDefault(r[0], 0);
                if (have >= Integer.parseInt(r[1]) || b.plan.misses.getOrDefault(r[0], 0) > 1 || !r[3].isEmpty() && !r[3].equals("today") && !b.plan.finished.contains(r[3])) continue;
                now = r[0]; at++;
                note = "stock: " + r[2] + " " + now;
                b.push(new Work.Get(b, Map.of(now, Integer.parseInt(r[2])), false).within(600), "the stock list");
                return R.RUN;
            }
            return done(got + " things filled up" + (bad > 0 ? ", " + bad + " did not work" : ""));
        }
    }

    // ---------------------------------------------------------------- when

    /** Between two jobs, at home, by day: the next thing to do for the barrel room, or null. */
    static Task due(Brain b, boolean easy) {
        if (b.home == null || !b.home.dim().equals(b.me.dimension()) || b.me.dayTime() > 11000 || b.recipes == null || !b.cfg.barrelRoom) return null;
        if (b.tick < b.roomAt) return null;
        // the home has moved: those barrels are chests like any others now
        if (b.room != null && Math.hypot(b.room.x - P.x(b.home.pos()), b.room.z - P.z(b.home.pos())) > 90) { b.room = null; b.wallAt = 0; }
        b.roomAt = b.tick + 200;
        int stands = b.room == null ? 0 : b.room.walls;
        boolean short_ = stands == 0 || stands < WALLS && b.room.free(b.chests) < 60;
        if (short_ && b.tick >= b.wallAt && (wood(b) >= 40 || easy && b.nearestKnown("logs") < 60)) {
            b.wallAt = b.tick + 14000;
            return new Build(b).within(700);
        }
        if (stands == WALLS && !b.room.screen && b.tick >= b.moveAt) { Map<String, Integer> own = b.owned(true); if (own.getOrDefault(TERMINAL, 0) > 0 && own.getOrDefault(CONNECTOR, 0) > 0) { b.moveAt = b.tick + 4000; return new Screen(b).within(200); } }
        if (stands > 0 && b.room.bed && b.bedAt != Long.MIN_VALUE && b.mem.known(P.x(b.bedAt), P.y(b.bedAt), P.z(b.bedAt)) && !b.mem.info(P.x(b.bedAt), P.y(b.bedAt), P.z(b.bedAt)).is(Cells.BED)) b.room.bed = false;
        if (stands > 0 && b.tick >= b.cleanAt && b.home != null && b.me.dayTime() < 11000 && Math.hypot(b.me.x() - b.room.x, b.me.z() - b.room.z) < 40) { b.cleanAt = b.tick + 600; if (!b.room.litter(b).isEmpty()) return new Clean(b).within(200); }
        if (stands > 0 && !b.room.bed && b.tick >= b.bedAtRoom && b.bedHere() && b.me.dayTime() < 9000) { b.bedAtRoom = b.tick + 12000; return new Bedroom(b).within(400); }
        if (stands > 0 && b.tick >= b.moveAt && b.room.free(b.chests) > 12 && MoveIn.loose(b, Set.of()) != null) { b.moveAt = b.tick + 4000; return new MoveIn(b).within(300); }
        return null;
    }
}
