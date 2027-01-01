package factorybot.core;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.*;

/**
 * How much each block matters where it is, as one number: above zero it should stay, below zero that place should be empty,
 * and zero means nobody cares. In ticks, the time I would rather lose than touch it, so that it weighs against everything else.
 *
 * Nothing in here is written down for good. It is worked out again from what I have and what I am doing now, so a mine
 * that is given up or a machine that is taken down stops mattering by itself.
 */
public final class Care {
    /** From here on it is not to be had at any price on the way somewhere. */
    public static final double NEVER = 3000;
    public static final double STAIRS = 400, HOME = 250, DEEP = 120, LEAK = 600, FIELD = 3000, MACHINE = 5000, LITTER = -200, STEP = -15;
    private record Box(int x0, int y0, int z0, int x1, int y1, int z1, double v, String why) {
        boolean in(int x, int y, int z) { return x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1; }
    }
    private final Long2DoubleOpenHashMap points = new Long2DoubleOpenHashMap();
    private it.unimi.dsi.fastutil.longs.LongSet tunnels = it.unimi.dsi.fastutil.longs.LongSets.EMPTY_SET;
    /** For trying it out. */
    public Care beside(Burrow w) { tunnels = w.walls(); return this; }
    private final List<Box> boxes = new ArrayList<>();
    private final Set<Long> bodies = new HashSet<>();
    /** The field: soil, water and wheat matter, anything else that lies on it is in the way. */
    private int[] field;

    /** For trying it out: single blocks and what each is worth. */
    public static Care with(Map<Long, Double> m) { Care c = new Care(); c.points.putAll(m); return c; }
    static Care of(Brain b) {
        Care c = new Care();
        String dim = b.me.dimension();
        // whatever has a body and lies or stands still: no block of mine goes in there
        for (Sighting s : b.vision.sightings.values()) if (!s.item && !s.arrow && !s.heard && !s.moving && !s.hostile) {
            double w = s.width / 2;
            for (int x = P.floor(s.x - w + 0.02); x <= P.floor(s.x + w - 0.02); x++) for (int z = P.floor(s.z - w + 0.02); z <= P.floor(s.z + w - 0.02); z++) for (int y = P.floor(s.y + 0.02); y <= P.floor(s.y + s.height - 0.02); y++) c.bodies.add(P.pack(x, y, z));
        }
        if (dim.equals("minecraft:the_nether") && b.burrow.size() > 0) c.tunnels = b.burrow.walls();
        for (long p : b.steps()) c.points.merge(p, STAIRS, Math::max);
        for (long p : b.walling) c.points.merge(p, MACHINE, Math::max);
        b.brink.values().removeIf(t -> t <= b.tick); for (long p : b.brink.keySet()) c.points.merge(p, MACHINE, Math::max); // under it there is nothing: another way down
        // the finished room at the portal: out by the door, not through the wall
        if (dim.equals("minecraft:the_nether") && Haven.spot(b) != Long.MIN_VALUE) { long p = Haven.spot(b); c.boxes.add(new Box(P.x(p) - 4, P.y(p) - 1, P.z(p) - 4, P.x(p) + 4, P.y(p) + 4, P.z(p) + 4, STAIRS, "the room at the portal")); }
        if (b.cannon != null && dim.equals("minecraft:overworld")) for (int[] q : b.cannon.sites()) c.boxes.add(new Box(q[0], q[1], q[2], q[3], q[4], q[5], NEVER + 500, "his building"));
        for (long p : b.leaks) c.points.merge(p, LEAK, Math::max);
        for (long p : b.scaffold) c.points.merge(p, STEP, Double::sum);
        for (Stations.Built s : b.stations.built) if (s.dim.equals(dim) && b.stations.modules.containsKey(s.id)) {
            int[] q = b.stations.box(s);
            c.boxes.add(new Box(q[0], q[1], q[2], q[3], q[4], q[5], MACHINE, s.id));
        }
        // a broken ring is a hole in the world, and in front of an open one nobody works
        for (Rift.Ring r : b.rift.rings) if (r.dim.equals(dim)) {
            int[] p = r.cell(-5, -5, r.tunnel == 0 ? 0 : -(int) Rift.PULL), q = r.cell(5, 5, r.tunnel == 0 ? 0 : Rift.DEEP + 1);
            c.boxes.add(new Box(Math.min(p[0], q[0]), p[1], Math.min(p[2], q[2]), Math.max(p[0], q[0]), q[1], Math.max(p[2], q[2]), MACHINE, "a gateway"));
        }
        for (Pit p : b.pits) if (p.dim.equals(dim)) c.boxes.add(new Box(Math.min(p.x, p.x + p.hx * p.hall), p.y - 1, Math.min(p.z, p.z + p.hz * p.hall), Math.max(p.x, p.x + p.hx * p.hall), p.y - 1, Math.max(p.z, p.z + p.hz * p.hall), STAIRS, "the hall of my mine"));
        if (b.home != null && b.home.dim().equals(dim) && b.cfg.protectHome) {
            int x = P.x(b.home.pos()), y = P.y(b.home.pos()), z = P.z(b.home.pos()), r = Math.min(b.cfg.homeRadius, 14);
            c.boxes.add(new Box(x - r, y - 6, z - r, x + r, 400, z + r, HOME, "home"));
            c.boxes.add(new Box(x - r, -200, z - r, x + r, y - 7, z + r, DEEP, "home"));
        }
        if (b.farm != Long.MIN_VALUE && b.farmDim.equals(dim)) c.field = new int[] {P.x(b.farm) - Farm.HALF - 1, P.y(b.farm), P.z(b.farm) - Farm.HALF - 1, P.x(b.farm) + Farm.HALF + 1, P.z(b.farm) + Farm.HALF + 1};
        return c;
    }
    private double field(int x, int y, int z, Cells.Info i) {
        if (field == null || x < field[0] || x > field[3] || z < field[2] || z > field[4] || y < field[1] - 2 || y > field[1] + 3) return 0;
        // the soil and what grows on it, and what holds the water in
        if (y <= field[1] || i == null || i.is(Cells.CROP | Cells.WATER) || i.id.endsWith("farmland") || i.id.endsWith("torch")) return y <= field[1] + 1 ? FIELD : 0;
        return LITTER;
    }
    /** What it is worth that this block stays, below zero when it should go. */
    public double at(int x, int y, int z, Cells.Info i) {
        double v = points.get(P.pack(x, y, z));
        for (Box q : boxes) if (q.in(x, y, z)) v = Math.abs(q.v) > Math.abs(v) ? q.v : v;
        if (v == 0 && tunnels.contains(P.pack(x, y, z))) v = Burrow.WALL;
        double f = field(x, y, z, i);
        return Math.abs(f) > Math.abs(v) ? f : v;
    }
    /** What a block of mine would do harm here: a machine and a field have no room for one. Never below zero. */
    public double inTheWay(int x, int y, int z) {
        if (!bodies.isEmpty() && bodies.contains(P.pack(x, y, z))) return NEVER;
        for (Box q : boxes) if (q.v >= MACHINE && q.in(x, y, z)) return q.v;
        return field != null && x >= field[0] && x <= field[3] && z >= field[2] && z <= field[4] && y >= field[1] - 1 && y <= field[1] + 3 ? FIELD : 0;
    }
    /** What stands in the way of building on this ground: who it belongs to already, or "" when it is free. */
    public String taken(int x0, int z0, int x1, int z1, int gap) {
        for (Box q : boxes) if (q.v >= MACHINE && x0 - gap <= q.x1 && x1 + gap >= q.x0 && z0 - gap <= q.z1 && z1 + gap >= q.z0) return q.why;
        if (field != null && x0 - 1 <= field[3] && x1 + 1 >= field[0] && z0 - 1 <= field[4] && z1 + 1 >= field[2]) return "the wheat field";
        return "";
    }
    /** What one block is worth to me that I came for: more than my stairs only when it is something rare. */
    static double gain(Cells.Info i) { return i.id.contains("diamond") || i.id.contains("ancient_debris") || i.id.contains("emerald") ? STAIRS + 50 : 100; }
}
