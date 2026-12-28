package factorybot.core;

import java.util.*;

/** Where I walk and what for: one line for every stretch, so that detours and walks to and fro can be found afterwards. */
final class Trips {
    private final Brain b;
    private String why = "", full = "";
    private double lx, ly, lz, sx, sy, sz, walked, far;
    private long since; private int still;
    private final ArrayDeque<double[]> ends = new ArrayDeque<>();
    Trips(Brain b) { this.b = b; }
    /** The three jobs at the bottom, without the plan: that is the reason; what is on top of them are only the hands. */
    private String reason() {
        List<Task> l = b.tasks(); // the top one first
        StringBuilder q = new StringBuilder();
        int n = 0;
        for (int i = l.size() - 1; i >= 0 && n < 3; i--) { if (l.get(i).name.equals("plan")) continue; if (n++ > 0) q.append(" > "); q.append(l.get(i).name); }
        return q.toString();
    }
    // hands in the lap: no step, no blow, no window open. What for is what I want to know
    private int lap; private double ix, iz; private String idleFor = "";
    private final Map<String, int[]> idle = new HashMap<>();
    private long idleTold;
    private void idle(Out out) {
        Avatar a = b.me;
        boolean busy = out.moves() || out.jump || out.attackHold || out.useHold || out.attackTap || out.useTap || a.menu() != null || Math.hypot(a.x() - ix, a.z() - iz) > 0.04;
        ix = a.x(); iz = a.z();
        if (!busy) {
            if (lap++ % 20 == 10) {
                List<Task> l = b.tasks();
                Task t = l.isEmpty() ? null : l.get(0);
                idleFor = !b.survival.doing.isEmpty() ? "survival: " + b.survival.doing : t == null ? "nothing to do" : t.name + (t.note.isEmpty() ? "" : ": " + t.note) + (l.size() > 1 ? " < " + l.get(1).name : "") + (b.nav.state == Nav.State.MOVING ? ", way " + b.nav.state : "");
            }
            return;
        }
        if (lap >= 30 && !idleFor.isEmpty()) {
            String k = idleFor.replaceAll("-?[0-9]+(\\.[0-9]+)?", "#"); if (k.length() > 90) k = k.substring(0, 90);
            int[] q = idle.computeIfAbsent(k, z -> new int[2]); q[0] += lap; q[1]++;
            if (lap >= 100) b.log("idle " + lap / 20 + " s at " + P.floor(a.x()) + " " + P.floor(a.y()) + " " + P.floor(a.z()) + ": " + idleFor);
        }
        lap = 0; idleFor = "";
        if (b.tick - idleTold > 12000) {
            idleTold = b.tick;
            List<Map.Entry<String, int[]>> l = new ArrayList<>(idle.entrySet()); l.sort((p, q) -> q.getValue()[0] - p.getValue()[0]);
            StringBuilder s = new StringBuilder("idle in all: "); int n = 0; for (var e : l) { if (n++ == 8) break; s.append(e.getValue()[0] / 20).append(" s in ").append(e.getValue()[1]).append(", ").append(e.getKey()).append("; "); }
            if (n > 0) b.log(s.toString());
            if (idle.size() > 400) idle.values().removeIf(q -> q[0] < 200);
        }
    }
    void tick(Out out) {
        Avatar a = b.me;
        idle(out);
        String w = b.survival.doing.isEmpty() ? reason() : why.isEmpty() ? "survival" : why; // a fight on the way belongs to the way
        if (!w.equals(why) || b.tick - since > 2400) close(w);
        double d = Math.hypot(a.x() - lx, a.z() - lz) + Math.abs(a.y() - ly) * 0.7;
        if (d > 12) { why = ""; close(w); return; } // put somewhere else: died, or a portal
        walked += d; if (d < 0.01) still++;
        far = Math.max(far, Math.hypot(a.x() - sx, a.z() - sz));
        lx = a.x(); ly = a.y(); lz = a.z();
    }
    private void close(String next) {
        Avatar a = b.me;
        if (!why.isEmpty() && walked >= 14) {
            double line = Math.sqrt((lx - sx) * (lx - sx) + (ly - sy) * (ly - sy) + (lz - sz) * (lz - sz));
            // the same place again, a minute or five after I left it
            int again = 0;
            for (double[] e : ends) if (b.tick - e[3] < 9000 && Math.hypot(e[0] - lx, e[2] - lz) < 6 && Math.abs(e[1] - ly) < 6) again++;
            ends.addLast(new double[] {lx, ly, lz, b.tick}); while (ends.size() > 60) ends.removeFirst();
            b.log(String.format(Locale.ROOT, "trip: %.0f walked, %.0f straight, %d s, %d s still, %d %d %d to %d %d %d, back here %d, %s | %s", walked, line, (b.tick - since) / 20, still / 20, P.floor(sx), P.floor(sy), P.floor(sz), P.floor(lx), P.floor(ly), P.floor(lz), again, why, full));
        }
        why = next; walked = 0; far = 0; still = 0; since = b.tick;
        sx = lx = a.x(); sy = ly = a.y(); sz = lz = a.z();
        List<Task> l = b.tasks();
        StringBuilder q = new StringBuilder();
        for (Task t : l) if (!t.name.equals("plan")) { if (q.length() > 0) q.append(" < "); q.append(t.describe()); }
        full = q.length() > 260 ? q.substring(0, 260) : q.toString();
    }
}
