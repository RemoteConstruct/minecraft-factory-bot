package factorybot.core;

import java.util.*;

/** "/bot build check": walks over a finished building and compares what I see with the schematic. What lies under snow or behind walls I cannot see, and say so. */
public final class Inspect extends Task {
    private final String file; private final int x, y, z, turns;
    private volatile Schem loaded; private volatile String bad; private boolean loading;
    private long from; private Deque<int[]> way; private int all;
    Inspect(Brain b, String file, int x, int y, int z, int turns) { super(b, "inspect"); this.file = file; this.x = x; this.y = y; this.z = z; this.turns = turns; note = "checking " + file; }
    /** Only to know what still has to be laid: no report. What a good look round cannot see has something in front of it, and where nothing is laid sight goes through. */
    private boolean quiet; Inspect quiet() { quiet = true; note = "looking at what stands of " + file; return this; }
    static Task make(Brain b, Orders.Order o) {
        String f = o.s("file"); Build.Job j = b.job; boolean here = o.i("x") != null && o.i("y") != null && o.i("z") != null;
        if (f == null && j != null) f = j.file;
        if (f == null || !here && (j == null || !j.file.equalsIgnoreCase(f))) return new Tasks.Say(b, "say which building and where: /bot cannon verify x y z name");
        return new Inspect(b, f, here ? o.i("x") : j.x, here ? o.i("y") : j.y, here ? o.i("z") : j.z, j != null && j.file.equalsIgnoreCase(f) ? j.turns : 0);
    }
    private boolean fresh(int a, int h, int c) { return b.mem.known(a, h, c) && b.mem.ageSeconds(a, h, c, b.me.gameTime()) * 20 + 200 <= b.me.gameTime() - from + (anew ? 190 : 400); }
    /** What I saw a moment before the cannon laid it does not count: only what I see from now on. */
    private boolean anew; Inspect anew() { anew = true; return this; }
    public R tick(Out out) {
        if (!loading) { loading = true; b.pool.execute(() -> { try { loaded = Schem.read(b.cannon.read(file)); } catch (Exception e) { bad = "I cannot read " + file + ": " + e.getMessage(); } }); }
        if (bad != null) return fail(bad);
        Schem s = loaded; if (s == null) return R.RUN;
        int sx = turns % 2 == 0 ? s.sx : s.sz, sz = turns % 2 == 0 ? s.sz : s.sx;
        if (way == null) {
            from = b.me.gameTime(); way = new ArrayDeque<>(); boolean flip = b.me.x() > x + sx / 2.0;
            // to and fro over it, in strips
            int step = 14, rows = Math.max(1, (sz + step - 1) / step), cols = Math.max(1, (sx + step - 1) / step); boolean up = b.me.z() > z + sz / 2.0;
            for (int i = 0; i < rows; i++) { int r = up ? rows - 1 - i : i; for (int k = 0; k < cols; k++) { int c = (i % 2 == 0) == flip ? cols - 1 - k : k; way.add(new int[] {x + (int) ((c + 0.5) * sx / cols), z + (int) ((r + 0.5) * sz / rows)}); } }
            all = way.size(); b.grant(all * 200);
        }
        note = "checking " + file + ", " + (all - way.size()) + "/" + all;
        int[] t = way.poll();
        if (t != null) {
            List<Long> pts = new ArrayList<>(); Set<Long> had = new HashSet<>();
            for (int[] q : s.blocks) { if (Schem.air(s.palette.get(q[3]))) continue; int[] w = s.world(q, x, y, z, turns); if (Math.abs(w[0] - t[0]) < 10 && Math.abs(w[2] - t[1]) < 10 && !fresh(w[0], w[1], w[2]) && had.add(P.pack(w[0] / 3, w[1] / 3, w[2] / 3))) pts.add(P.pack(w[0], w[1], w[2])); }
            if (pts.isEmpty()) return R.RUN;
            b.push(new Tasks.Study(b, pts, p -> fresh(P.x(p), P.y(p), P.z(p)), new Goal.Near(t[0], y + 1, t[1], 4), 50).within(40), "checking the building");
            return R.RUN;
        }
        Schem.Seen r = s.compare(b.mem, x, y, z, turns, this::fresh);
        if (quiet) {
            Set<Long> h = new HashSet<>(); for (int[] q : s.blocks) { if (Schem.air(s.palette.get(q[3]))) continue; int[] w = s.world(q, x, y, z, turns); if (!fresh(w[0], w[1], w[2]) && !b.mem.info(w[0], w[1], w[2]).id.equals(Schem.id(s.palette.get(q[3])))) h.add(P.pack(w[0], w[1], w[2])); }
            b.hidden = h; return done(r.text() + ", " + h.size() + " hidden");
        }
        int snow = 0; for (int[] q : s.blocks) { int[] w = s.world(q, x, y, z, turns); if (!fresh(w[0], w[1], w[2]) && b.mem.known(w[0], w[1] + 1, w[2]) && b.mem.info(w[0], w[1] + 1, w[2]).id.startsWith("minecraft:snow")) snow++; }
        String text = r.text() + (r.unseen() > 0 ? ", " + r.unseen() + " I cannot see" + (snow > 0 ? " (" + snow + " of them lie under snow)" : "") : "");
        b.event("build_checked", file + ": " + text, "gaps", String.join("; ", r.gaps()));
        if (!r.gaps().isEmpty()) b.say.accept("Look at: " + String.join("; ", r.gaps().subList(0, Math.min(4, r.gaps().size()))));
        return done(file + ": " + text);
    }
}
