package factorybot.test;
import java.util.*;
/** How often the view turns back on itself: swings per second of more than a quarter degree, up or down or sideways. */
public class Wiggle {
    static double[] rate(Sim s, int need) {
        int n = 0, turns = 0; double travel = 0;
        for (int axis = 0; axis < 2; axis++) {
            double ext = Double.NaN; int dir = 0;
            for (float[] g : s.gaze) {
                if (g[need] == 0) { ext = Double.NaN; dir = 0; continue; }
                if (axis == 0) n++;
                double v = g[axis];
                if (Double.isNaN(ext)) { ext = v; continue; }
                if (dir == 0) { if (Math.abs(v - ext) > 0.25) { dir = v > ext ? 1 : -1; ext = v; } }
                else if ((v - ext) * dir > 0) ext = v;
                else if ((ext - v) * dir > 0.25) { turns++; travel += Math.abs(v - ext); dir = -dir; ext = v; }
            }
        }
        return new double[] {turns / Math.max(1, n / 20.0), n / 20.0};
    }
    static String all() throws Exception {
        StringBuilder o = new StringBuilder();
        double worst = 0;
        String[] names = {"flat walk", "hill walk", "stone", "logs", "vein"};
        for (int k = 0; k < 5; k++) {
            double sum = 0;
            for (int r = 1; r <= 2; r++) {
                Sim s = k == 1 ? AllTests.hills(4 + r) : AllTests.sim();
                String job = switch (k) { case 0, 1 -> "goto 80 " + (10 * r); case 2 -> "gather stone 20"; case 3 -> "gather logs 8"; default -> "gather iron_ore 8"; };
                if (k == 2 || k == 4) { s.box(8, 64, -6, 16, 70, 6, s.STONE); s.give("minecraft:stone_pickaxe", 1); }
                if (k == 4) for (int i = 0; i < 9; i++) s.set(8 + i % 2, 64 + i % 3, i / 3 - 1, s.IRON);
                if (k == 3) { Rhythm.oak(s, 9, r, 5, r); Rhythm.oak(s, 14, r - 5, 6, r + 3); s.give("minecraft:iron_axe", 1); }
                AllTests.go(s, AllTests.cfg(), job); s.finish(2500);
                sum += rate(s, k < 2 ? 3 : 2)[0] / 2;
            }
            worst = Math.max(worst, sum);
            o.append(String.format("%s %.2f/s  ", names[k], sum));
        }
        last = worst;
        return o.toString();
    }
    static double last;
    public static void main(String[] a) throws Exception { AllTests.define(); System.out.println(all()); }
}
