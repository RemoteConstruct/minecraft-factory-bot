package factorybot.core;
import java.nio.file.*;
import java.util.*;
/** Walks half ways through a remembered place: java factorybot.core.Replay dir sx sy sz gx gy gz blocks maxNodes ends(0/1). */
public final class Replay {
    public static void main(String[] a) throws Exception {
        Cells c = new Cells(); Mem m = new Mem(c); MemStore s = new MemStore(Path.of(a[0]), m, Runnable::run);
        int[] v = new int[9]; double greed = a.length > 10 ? Double.parseDouble(a[10]) : 1.05; for (int i = 1; i < 10; i++) v[i - 1] = Integer.parseInt(a[i]);
        s.around(v[0], v[2]); s.around(v[0], v[2]);
        int x = v[0], y = v[1], z = v[2]; Goal g = new Goal.Near(v[3], v[4], v[5], 1.8);
        List<double[]> ends = new ArrayList<>(); int think = 1;
        for (int k = 0; k < 14; k++) {
            PathSearch.Opts o = new PathSearch.Opts(); o.dig = true; o.place = v[6] > 0; o.blocks = v[6]; o.lavaSea = true; o.ledge = 4; o.wetCost = 4; o.maxNodes = v[7] * think; o.maxMillis = 60000; o.greed = greed; long t0 = System.nanoTime();
            boolean pick = v[6] >= 0;
            o.digCost = i -> !i.breakable() || i.height <= 0 || !Names.natural(i.id) ? -1 : i.tool.equals("pickaxe") && !pick ? -1 : Math.max(2, i.hardness * 12);
            if (v[8] > 0) o.ends = ends;
            PathSearch.Result r = new PathSearch(m, o).find(x, y, z, g);
            if (r.steps.isEmpty()) { System.out.println("nothing better than " + x + " " + y + " " + z + " after " + r.visited); if (think > 1 || v[8] == 0) break; think = 4; continue; }
            PathSearch.Step e = r.steps.get(r.steps.size() - 1);
            Map<String, Integer> kinds = new TreeMap<>(); int digs = 0; for (PathSearch.Step t : r.steps) { kinds.merge(t.kind.toString(), 1, Integer::sum); digs += t.dig.length; }
            System.out.println((System.nanoTime() - t0) / 1000000 + " ms " + k + ": " + r.steps.size() + " steps to " + e + " reached " + r.reached + " cost " + (int) r.cost + " nodes " + r.visited + " digs " + digs + " " + kinds + " still " + (int) g.h(e.x, e.y, e.z));
            if (r.reached) break;
            x = e.x; y = e.y; z = e.z; boolean old = false; for (double[] q : ends) if (Math.abs(q[0] - x) + Math.abs(q[1] - y) + Math.abs(q[2] - z) < 5) { q[4]++; q[3] = Math.min(400, 30 * q[4]); old = true; if (q[4] >= 3) think = 4; }
            if (!old) ends.add(new double[] {x, y, z, 30, 1});
        }
    }
}
