package factorybot.core;

import com.google.gson.JsonArray;
import it.unimi.dsi.fastutil.longs.*;

/**
 * The tunnels I dug in the Nether. The rock right beside them is worth keeping: whoever digs the next tunnel next to the last one
 * ends up with one big hole and no floor. It is a price and no rule, so lava in the way still means going round it.
 */
public final class Burrow {
    static final double WALL = 55;
    private static final int MOST = 6000;
    private final LongLinkedOpenHashSet cells = new LongLinkedOpenHashSet();
    private LongOpenHashSet walls = new LongOpenHashSet();
    public void dug(long p) {
        if (!cells.add(p)) return;
        near(p, walls); still = null;
        if (cells.size() > MOST) { while (cells.size() > MOST * 3 / 4) cells.removeFirstLong(); LongOpenHashSet w = new LongOpenHashSet(); for (long q : cells) near(q, w); walls = w; }
    }
    private static void near(long p, LongOpenHashSet w) { for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = -2; y <= 2; y++) w.add(P.pack(P.x(p) + x, P.y(p) + y, P.z(p) + z)); }
    /** The same for a search on another thread. */
    LongSet walls() { if (still == null) still = new LongOpenHashSet(walls); return still; }
    private LongOpenHashSet still;
    void clear() { cells.clear(); walls.clear(); still = null; }
    int size() { return cells.size(); }
    JsonArray json() { JsonArray a = new JsonArray(); for (long p : cells) a.add(p); return a; }
    void read(JsonArray a) { clear(); for (var e : a) dug(e.getAsLong()); }
}
