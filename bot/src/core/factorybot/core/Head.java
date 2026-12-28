package factorybot.core;

import java.util.Random;

/**
 * Head motion like a hand on a mouse: a short reaction delay before a new target, then one smooth move that speeds up
 * and slows down without swinging back, and still in between. Tiny target changes are left alone. This is for feel only.
 */
public final class Head {
    private final Random rnd;
    public double yaw, pitch;
    private double vy, vp, tYaw, tPitch, nextYaw, nextPitch, wait;
    private boolean quick, pending, active, urgent, precise, follow;
    public double minDelay = 0.15, maxDelay = 0.35, maxSpeed = 420;

    public Head(Random rnd) { this.rnd = rnd; }

    public static double wrap(double a) {
        a %= 360;
        return a >= 180 ? a - 360 : a < -180 ? a + 360 : a;
    }
    public void sync(double y, double p) { yaw = y; pitch = p; }
    public void release() { active = false; pending = false; vy = vp = 0; }

    /** @param follow the target glides along a path, so no pause at each change. */
    public void aim(double y, double p, boolean urgent, boolean precise, boolean follow) { aim(y, p, urgent, precise, follow, false); }
    /** @param planned we decided on this target a while ago, so there is nothing to react to. */
    public void aim(double y, double p, boolean urgent, boolean precise, boolean follow, boolean planned) {
        p = Math.max(-89, Math.min(89, p));
        this.urgent = urgent; this.precise = precise; this.follow = follow;
        double refY = pending ? nextYaw : active ? tYaw : yaw, refP = pending ? nextPitch : active ? tPitch : pitch;
        double jump = Math.hypot(wrap(y - refY), p - refP);
        // a hand does not chase a change this small
        if (active && !pending && jump < (precise ? 0.4 : follow ? 0.8 : 1.5)) return;
        if (planned) { pending = false; tYaw = y; tPitch = p; active = true; quick = true; return; }
        quick = false;
        if (jump > 14 && !follow) {
            if (!pending) wait = (minDelay + rnd.nextDouble() * (maxDelay - minDelay)) * (urgent ? 0.7 : 1);
            pending = true;
            nextYaw = y; nextPitch = p;
        } else if (pending) {
            nextYaw = y; nextPitch = p;
        } else {
            tYaw = y; tPitch = p; active = true;
        }
        if (!active) { tYaw = yaw; tPitch = pitch; active = true; }
    }

    public void step(double dt) {
        if (!active) return;
        while (dt > 0) {
            double h = Math.min(dt, 0.01);
            dt -= h;
            if (pending && (wait -= h) <= 0) { pending = false; tYaw = nextYaw; tPitch = nextPitch; }
            double w = urgent ? 19 : quick ? 17 : precise ? 15 : follow ? 5 : 11, z = 1; // no swinging past and back
            double ey = wrap(tYaw - yaw), ep = tPitch - pitch;
            vy += (w * w * ey - 2 * z * w * vy) * h;
            vp += (w * w * ep - 2 * z * w * vp) * h;
            double max = urgent ? maxSpeed * 1.6 : maxSpeed, s = Math.hypot(vy, vp);
            if (s > max) { vy *= max / s; vp *= max / s; }
            yaw += vy * h;
            pitch = Math.max(-90, Math.min(90, pitch + vp * h));
        }
    }
    /** Degrees away from the final target. */
    public double error() {
        return pending ? Math.hypot(wrap(nextYaw - yaw), nextPitch - pitch) : active ? Math.hypot(wrap(tYaw - yaw), tPitch - pitch) : 0;
    }
}
