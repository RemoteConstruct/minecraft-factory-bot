package factorybot.core;

import java.util.*;

/**
 * A wall of Create's mechanical crafters that stands here, whoever built it: found by sight, a full rectangle that looks one way, with a button
 * beside it. It counts as a machine for the big recipes. Nothing of it is saved: what stands is looked at each time.
 */
final class Wall {
    static final String ID = "CRAFTER_WALL", CRAFTER = "create:mechanical_crafter";
    private Wall() { }
    private static int[] look(String face) { return switch (face) { case "north" -> new int[] {0, -1}; case "south" -> new int[] {0, 1}; case "west" -> new int[] {-1, 0}; case "east" -> new int[] {1, 0}; default -> null; }; }
    /** Puts the nearest one into the list of machines, or takes the old one out. */
    static void find(Brain b) {
        Stations st = b.stations; Stations.Built was = null; for (Stations.Built q : st.built) if (q.id.equals(ID)) was = q;
        if (b.me == null) return;
        Map<Long, String> all = new HashMap<>();
        b.scanNear(i -> i.id.equals(CRAFTER), 48, (p, d) -> { if (!b.foreign(p) && !module(st, b.me.dimension(), p)) all.put(p, b.mem.info(P.x(p), P.y(p), P.z(p)).prop("facing")); });
        Stations.Module m = null; int[] at = null; double best = 1e9;
        while (!all.isEmpty()) {
            long first = all.keySet().iterator().next(); String face = all.get(first); int[] f = look(face); Deque<Long> q = new ArrayDeque<>(List.of(first)); Set<Long> set = new HashSet<>(q); all.remove(first);
            if (f == null) continue;
            while (!q.isEmpty()) { long p = q.poll(); for (int[] d : Avatar.FACE) { if (d[0] * f[0] + d[2] * f[1] != 0) continue; long n = P.add(p, d[0], d[1], d[2]); if (face.equals(all.get(n))) { all.remove(n); set.add(n); q.add(n); } } }
            int[] lo = {1 << 30, 1 << 30, 1 << 30}, hi = {-(1 << 30), -(1 << 30), -(1 << 30)};
            for (long p : set) { int[] c = {P.x(p), P.y(p), P.z(p)}; for (int k = 0; k < 3; k++) { lo[k] = Math.min(lo[k], c[k]); hi[k] = Math.max(hi[k], c[k]); } }
            int w = f[0] == 0 ? hi[0] - lo[0] + 1 : hi[2] - lo[2] + 1, h = hi[1] - lo[1] + 1;
            if (w * h != set.size() || w < 3 || h < 3 || w > 9 || h > 9) continue;
            int[] start = null;
            for (long p : set) for (int[] d : Avatar.FACE) { int x = P.x(p) + d[0], y = P.y(p) + d[1], z = P.z(p) + d[2]; if (b.mem.info(x, y, z).id.endsWith("_button")) start = new int[] {x - lo[0], y - lo[1], z - lo[2]}; }
            double d = P.dist(P.pack(lo[0], lo[1], lo[2]), b.me.x(), b.me.y(), b.me.z()); if (start == null || d >= best) continue;
            best = d; at = lo; m = new Stations.Module(); m.id = ID; m.station = List.of("BIGCRAFT"); m.sx = hi[0] - lo[0] + 1; m.sy = h; m.sz = hi[2] - lo[2] + 1; m.start = start; m.face = face; m.cols = w; m.rows = h; m.seconds = 40; m.wall = true;
            // the left as he sees it who stands before it
            int lx = -f[0], lz = -f[1], ax = lz, az = -lx;
            for (long p : set) { Stations.Port o = new Stations.Port(); o.x = P.x(p) - lo[0]; o.y = P.y(p) - lo[1]; o.z = P.z(p) - lo[2]; o.kind = "use_block"; o.row = h - 1 - o.y; int k = f[0] == 0 ? o.x : o.z, left = f[0] == 0 ? ax : az; o.col = left > 0 ? w - 1 - k : k; m.input.add(o); }
        }
        if (m == null) { if (was != null) { st.built.remove(was); st.modules.remove(ID); } return; }
        st.modules.put(ID, m);
        if (was != null && was.x == at[0] && was.y == at[1] && was.z == at[2] && was.dim.equals(b.me.dimension())) { was.trouble = ""; return; }
        st.built.remove(was); Stations.Built n = new Stations.Built(); n.id = ID; n.dim = b.me.dimension(); n.x = at[0]; n.y = at[1]; n.z = at[2]; n.tested = true; st.built.add(n);
        b.log("a wall of " + m.cols + " by " + m.rows + " crafters stands at " + at[0] + " " + at[1] + " " + at[2] + ": I use it for the big recipes");
    }
    private static boolean module(Stations st, String dim, long p) { for (Stations.Built q : st.built) if (!q.id.equals(ID) && q.dim.equals(dim) && st.modules.containsKey(q.id)) { int[] w = st.box(q); if (P.x(p) >= w[0] && P.x(p) <= w[3] && P.y(p) >= w[1] && P.y(p) <= w[4] && P.z(p) >= w[2] && P.z(p) <= w[5]) return true; } return false; }
    /** Where what it makes may turn up: the store's terminal, and any chest close to the wall. */
    static Set<Long> ends(Brain b, Stations.Built s) {
        Set<Long> l = new LinkedHashSet<>(); int[] w = b.stations.box(s); long t = Long.MIN_VALUE; double bd = 64;
        for (Chests.Rec r : b.chests.all.values()) {
            if (r.pos == Chests.PACK || !r.dim.equals(s.dim)) continue;
            double d = P.dist(r.pos, (w[0] + w[3]) / 2.0, (w[1] + w[4]) / 2.0, (w[2] + w[5]) / 2.0);
            if (Chests.terminal(r)) { if (d < bd) { bd = d; t = r.pos; } } else if (P.x(r.pos) >= w[0] - 3 && P.x(r.pos) <= w[3] + 3 && P.y(r.pos) >= w[1] - 3 && P.y(r.pos) <= w[4] + 2 && P.z(r.pos) >= w[2] - 3 && P.z(r.pos) <= w[5] + 3) l.add(r.pos);
        }
        if (t != Long.MIN_VALUE) l.add(t);
        return l;
    }
}
