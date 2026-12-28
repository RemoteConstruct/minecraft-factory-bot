package factorybot.core;

import java.util.*;

/** Torches round the house: where it is light no monsters come up at night, and that is where I wake up after dying. */
public final class Lamps extends Task {
    static final int WIDE = 27;
    private int put, bad;
    private final Set<Long> no = new HashSet<>();
    private boolean asked;
    private long last = Long.MIN_VALUE;
    public Lamps(Brain b) { super(b, "lamps"); note = "torches round the house"; }
    public void childDone(Task c, boolean good) { if (c instanceof Tasks.Place) { if (good) put++; else { bad++; if (last != Long.MIN_VALUE) no.add(last); } } }
    private static boolean lit(Remembered w, int x, int y, int z) { String p = Names.path(w.info(x, y, z).id); return p.contains("torch") || p.contains("lantern") || p.equals("campfire") || p.equals("glowstone") || p.equals("shroomlight"); }
    /** Dark dry ground near home, seven steps from the next lamp: the one closest to me. */
    static long dark(Brain b, Set<Long> no) {
        if (b.home == null || !b.home.dim().equals(b.me.dimension())) return Long.MIN_VALUE;
        int hx = P.x(b.home.pos()), hy = P.y(b.home.pos()), hz = P.z(b.home.pos());
        List<long[]> lamps = new ArrayList<>();
        for (int x = hx - WIDE - 6; x <= hx + WIDE + 6; x++) for (int z = hz - WIDE - 6; z <= hz + WIDE + 6; z++) for (int y = hy - 7; y <= hy + 9; y++) if (lit(b.mem, x, y, z)) lamps.add(new long[] {x, y, z});
        long best = Long.MIN_VALUE; double bd = 1e9;
        for (int x = hx - WIDE; x <= hx + WIDE; x += 2) for (int z = hz - WIDE; z <= hz + WIDE; z += 2) {
            double off = Math.hypot(x - hx, z - hz);
            if (off > WIDE || b.foreign(x, z)) continue;
            for (int y = hy + 6; y >= hy - 5; y--) {
                if (!b.mem.known(x, y, z) || !b.mem.known(x, y - 1, z)) continue;
                Cells.Info at = b.mem.info(x, y, z), f = b.mem.info(x, y - 1, z);
                if (at.height > 0 || !f.is(Cells.FULL) || f.is(Cells.LEAVES | Cells.INTERACT | Cells.MACHINE | Cells.CONTAINER)) continue;
                if (!at.is(Cells.AIR) || b.stations.inside(b.me.dimension(), x, y, z) || b.stations.inside(b.me.dimension(), x, y - 1, z) || b.room != null && b.room.has(b.me.dimension(), P.pack(x, y - 1, z)) || b.farm != Long.MIN_VALUE && Math.abs(P.x(b.farm) - x) < 5 && Math.abs(P.z(b.farm) - z) < 5) break;
                long p = P.pack(x, y, z);
                if (no.contains(p)) break;
                boolean near = false;
                for (long[] l : lamps) if (Math.abs(l[0] - x) + Math.abs(l[2] - z) + Math.abs(l[1] - y) < 9) { near = true; break; }
                if (near) break;
                double d = P.dist(p, b.me.x(), b.me.y(), b.me.z()) + off * 0.3;
                if (d < bd) { bd = d; best = p; }
                break;
            }
        }
        return best;
    }
    public R tick(Out out) {
        if (bad > 6 || put >= 24) return done(put + " torches round the house");
        long p = dark(b, no);
        if (p == Long.MIN_VALUE) return put > 0 ? done(put + " torches round the house") : done("light enough round the house");
        if (b.bag.count("minecraft:torch") == 0) {
            if (asked) return done(put + " torches round the house");
            asked = true;
            int have = b.owned(true).getOrDefault("minecraft:torch", 0);
            b.push(have >= 8 ? new Tasks.Withdraw(b, "minecraft:torch", Math.min(24, have), null).within(120) : Work.obtain(b, "minecraft:torch", 24).within(200), "for the house");
            return R.RUN;
        }
        last = p;
        b.push(new Tasks.Place(b, "minecraft:torch", P.x(p), P.y(p), P.z(p), true).within(20), "a light here");
        return R.RUN;
    }
}
