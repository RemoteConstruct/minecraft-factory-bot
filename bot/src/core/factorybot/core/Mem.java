package factorybot.core;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** What the bot remembers of one dimension. Written on the client thread; path searches use {@link #snapshot()}. */
public final class Mem implements Remembered {
    public static final class Section {
        char[] cells = new char[4096];
        byte[] light = new byte[4096];
        final char[] seen = new char[4096];
        final java.util.BitSet kinds = new java.util.BitSet();
        boolean shared;
        boolean dirty;
    }
    /** Frozen copy for other threads. Sections are copy-on-write so this is cheap. */
    static final class Snap implements Remembered {
        final Long2ObjectOpenHashMap<Object[]> map;
        final Cells cells;
        private long lastKey = Long.MIN_VALUE;
        private Object[] last;
        Snap(Long2ObjectOpenHashMap<Object[]> m, Cells c) { map = m; cells = c; }
        private Object[] sec(int x, int y, int z) {
            long k = P.pack(x >> 4, y >> 4, z >> 4);
            if (k != lastKey) { last = map.get(k); lastKey = k; }
            return last;
        }
        public int cell(int x, int y, int z) {
            Object[] s = sec(x, y, z);
            return s == null ? 0 : ((char[]) s[0])[idx(x, y, z)];
        }
        public int light(int x, int y, int z) {
            Object[] s = sec(x, y, z);
            if (s == null || ((char[]) s[0])[idx(x, y, z)] == 0) return -1;
            return ((byte[]) s[1])[idx(x, y, z)];
        }
        public Cells cells() { return cells; }
    }

    final Cells cells;
    final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
    /** Notable block position to palette index, kept for the whole dimension. */
    public final Long2IntOpenHashMap notable = new Long2IntOpenHashMap();
    /** Notables seen for the first time since last drained, for events. */
    public final LongOpenHashSet fresh = new LongOpenHashSet();
    public boolean notableDirty;
    private long lastKey = Long.MIN_VALUE;
    private Section last;

    public Mem(Cells cells) { this.cells = cells; }

    static int idx(int x, int y, int z) { return (y & 15) << 8 | (z & 15) << 4 | (x & 15); }
    static long key(int x, int y, int z) { return P.pack(x >> 4, y >> 4, z >> 4); }

    private Section sec(int x, int y, int z) {
        long k = key(x, y, z);
        if (k != lastKey) { last = sections.get(k); lastKey = k; }
        return last;
    }
    void forgetCache() { lastKey = Long.MIN_VALUE; last = null; }

    public int cell(int x, int y, int z) {
        Section s = sec(x, y, z);
        return s == null ? 0 : s.cells[idx(x, y, z)];
    }
    public int light(int x, int y, int z) {
        Section s = sec(x, y, z);
        int i = idx(x, y, z);
        return s == null || s.cells[i] == 0 ? -1 : s.light[i];
    }
    public Cells cells() { return cells; }

    /** Game time in units of 10 seconds. */
    static char stamp(long gameTime) { return (char) (gameTime / 200 % 65535 + 1); } // round and round, a turn is a week: on an old server it stood still at the top and everything counted as just seen
    /** Seconds since this spot was last looked at, or -1 if never. */
    public long ageSeconds(int x, int y, int z, long gameTime) {
        Section s = sec(x, y, z);
        int i = idx(x, y, z);
        return s == null || s.cells[i] == 0 ? -1 : Math.floorMod(stamp(gameTime) - s.seen[i], 65535) * 10L;
    }

    /** Not sure of this one any more: it has to be looked at again. */
    void doubt(int x, int y, int z) {
        Section s = sec(x, y, z);
        int i = idx(x, y, z);
        if (s == null || s.cells[i] == 0) return;
        if (s.shared) { s.cells = s.cells.clone(); s.light = s.light.clone(); s.shared = false; }
        s.cells[i] = 0; s.dirty = true;
        if (notable.remove(P.pack(x, y, z)) != notable.defaultReturnValue()) notableDirty = true;
    }
    /** Record one seen block. */
    public void see(int x, int y, int z, int cell, int light, long gameTime) {
        if (cell <= 0) return;
        Section s = sec(x, y, z);
        if (s == null) {
            s = new Section();
            sections.put(key(x, y, z), s);
            last = s;
        }
        int i = idx(x, y, z);
        int old = s.cells[i];
        s.seen[i] = stamp(gameTime);
        if (old == cell && s.light[i] == (byte) light) {
            // seen before I knew what it is good for
            if (cells.info(cell).is(Cells.NOTABLE) && !notable.containsKey(P.pack(x, y, z))) { notable.put(P.pack(x, y, z), cell); fresh.add(P.pack(x, y, z)); notableDirty = true; }
            return;
        }
        if (s.shared) {
            s.cells = s.cells.clone();
            s.light = s.light.clone();
            s.shared = false;
        }
        s.cells[i] = (char) cell;
        s.kinds.set(cell);
        s.light[i] = (byte) light;
        s.dirty = true;
        if (old != cell) {
            boolean was = old != 0 && cells.info(old).is(Cells.NOTABLE), now = cells.info(cell).is(Cells.NOTABLE);
            long p = P.pack(x, y, z);
            if (now) {
                notable.put(p, cell);
                if (!was) fresh.add(p);
                notableDirty = true;
            } else if (was) {
                notable.remove(p);
                fresh.remove(p);
                notableDirty = true;
            }
        }
    }

    public Remembered snapshot() {
        Long2ObjectOpenHashMap<Object[]> m = new Long2ObjectOpenHashMap<>(sections.size());
        var it = sections.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var e = it.next();
            Section s = e.getValue();
            s.shared = true;
            m.put(e.getLongKey(), new Object[] {s.cells, s.light});
        }
        return new Snap(m, cells);
    }
    public int sectionCount() { return sections.size(); }
}
