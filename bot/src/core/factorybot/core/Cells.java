package factorybot.core;

import java.util.HashMap;
import java.util.Map;

/** Palette of block states the bot has learned. Index 0 = never seen. Append only, safe to read from any thread. */
public final class Cells {
    public static final int FULL = 1, OPAQUE = 1 << 1, WATER = 1 << 2, LAVA = 1 << 3, CLIMB = 1 << 4, DOOR = 1 << 5,
            LOCKED = 1 << 6, HURT = 1 << 7, SEMI = 1 << 8, PARTIAL = 1 << 9, GRAVITY = 1 << 10, CONTAINER = 1 << 11,
            LOG = 1 << 12, LEAVES = 1 << 13, ORE = 1 << 14, RIPE = 1 << 15, BED = 1 << 16, WORKBENCH = 1 << 17,
            REPLACEABLE = 1 << 18, LIGHT = 1 << 19, INTERACT = 1 << 20, STAIR = 1 << 21, SPAWNER = 1 << 22,
            SLOW = 1 << 23, CROP = 1 << 24, MACHINE = 1 << 25, AIR = 1 << 26, FURNACE = 1 << 27, PORTAL = 1 << 28, /** Urns and hay bales. */ TREASURE = 1 << 29;
    /** Worth keeping in the long term index and telling Claude about. */
    public static final int NOTABLE = CONTAINER | LOG | ORE | RIPE | BED | WORKBENCH | SPAWNER | FURNACE | PORTAL | TREASURE;

    public static final class Info {
        public final String state, id, tool;
        public final int flags;
        /** Top of the collision box, 0 = nothing to bump into. */
        public final float height, hardness;
        public final boolean needsTool;
        public Info(String state, int flags, float height, float hardness, String tool, boolean needsTool) {
            this.state = state;
            int b = state.indexOf('[');
            this.id = b < 0 ? state : state.substring(0, b);
            this.flags = id.endsWith(":urn") || id.equals("minecraft:hay_block") ? flags | TREASURE : flags;
            this.height = height;
            this.hardness = hardness;
            this.tool = tool == null ? "" : tool;
            this.needsTool = needsTool;
        }
        public boolean is(int f) { return (flags & f) != 0; }
        /** Value of a block state property such as "open", or "". */
        public String prop(String name) {
            int b = state.indexOf('[');
            if (b < 0) return "";
            for (String kv : state.substring(b + 1, state.length() - 1).split(",")) {
                int e = kv.indexOf('=');
                if (e > 0 && kv.substring(0, e).equals(name)) return kv.substring(e + 1);
            }
            return "";
        }
        public boolean breakable() { return hardness >= 0; }
        /** Something to dig away before I go there: rock, and powder snow, which nobody can stand on and which holds whoever goes in. */
        public boolean filled() { return height > 0 || is(HURT) && id.equals("minecraft:powder_snow"); }
    }

    private final Map<String, Integer> byState = new HashMap<>();
    private volatile Info[] infos = new Info[256];
    private volatile int size = 1;

    public Cells() { infos[0] = new Info("unknown", 0, 0, -1, "", false); }

    public synchronized int register(Info i) {
        Integer old = byState.get(i.state);
        if (old != null) {
            infos[old] = i;
            infos = infos;
            return old;
        }
        if (size >= 65535) return 0;
        Info[] a = infos;
        if (size == a.length) a = java.util.Arrays.copyOf(a, a.length * 2);
        a[size] = i;
        byState.put(i.state, size);
        infos = a;
        return size++;
    }
    public synchronized int find(String state) { return byState.getOrDefault(state, 0); }
    public Info info(int idx) { return infos[idx]; }
    public int size() { return size; }
}
