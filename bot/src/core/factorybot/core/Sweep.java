package factorybot.core;

import java.util.Random;

/**
 * Looking round the way people do it: one flowing move that speeds up and slows down but does not stop in between,
 * towards the side that has not been seen yet, and no further than needed.
 */
final class Sweep {
    private static final int N = 24;
    private final Brain b;
    private final double pace, dip, p1, p2;
    private double dir, left, gone, v, yaw;
    /** @param arc most degrees to turn. @param pace about how many degrees a second. */
    Sweep(Brain b, double arc, double pace, double dip) {
        // the corner of the eye does most of it
        if (Vision.WIDE > 0) { arc = Math.max(40, arc * 0.5); pace *= 0.75; }
        this.b = b; this.pace = pace; this.dip = dip;
        Random r = b.rnd;
        p1 = r.nextDouble() * 6.28; p2 = r.nextDouble() * 6.28;
        yaw = b.me.yaw();
        double[] need = {0, 0};
        boolean any = false;
        for (int s = 0; s < N; s++) {
            double off = s * 360.0 / N;
            if (seen(yaw + off)) continue;
            any = true;
            // what is within 40 degrees of the middle of the view counts as looked at
            need[0] = Math.max(need[0], off - 65);
            need[1] = Math.max(need[1], (360 - off) % 360 - 65);
        }
        int k = !any || Math.abs(need[0] - need[1]) < 20 ? r.nextInt(2) : need[0] < need[1] ? 0 : 1;
        // never round and round like a lighthouse
        if (k == 0 && b.turned > 45) k = 1; else if (k == 1 && b.turned < -45) k = 0;
        dir = k == 0 ? 1 : -1;
        left = any ? Math.max(30, Math.min(arc, need[k] + 15)) : Math.min(arc, 30 + r.nextInt(30));
        left = Math.max(28, Math.min(left, 330 - dir * b.turned));
    }
    /** Is the ground that way known already? */
    private boolean seen(double deg) {
        double a = Math.toRadians(deg), sx = -Math.sin(a), sz = Math.cos(a);
        int y = b.me.footY(), known = 0, n = 0;
        for (int d = 6; d <= 24; d += 6) {
            n++;
            int x = P.floor(b.me.x() + sx * d), z = P.floor(b.me.z() + sz * d);
            for (int dy = 3; dy >= -3; dy--) if (b.mem.known(x, y + dy, z) && !b.mem.info(x, y + dy, z).is(Cells.AIR)) { known++; break; }
        }
        return known >= n - 1;
    }
    /** True when it is over. */
    boolean tick(Out out) {
        double t = b.tick;
        // slow in, slow out, and never quite the same speed
        double ramp = Math.min(1, Math.min(0.3 + gone / 25, 0.25 + Math.max(0, left) / 30));
        double want = pace * (1 + 0.3 * Math.sin(t * 0.09 + p1) + 0.14 * Math.sin(t * 0.21 + p2)) * ramp;
        v += (want - v) * 0.22;
        double step = v / 20;
        yaw += dir * step; left -= step; gone += step;
        out.look = true; out.follow = true;
        out.yaw = yaw;
        out.pitch = dip + 5 * Math.sin(t * 0.045 + p2) + 2 * Math.sin(t * 0.13 + p1);
        return left <= 0;
    }
}
