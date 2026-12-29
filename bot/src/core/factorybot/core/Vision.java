package factorybot.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Turns looking around into memory. Nothing behind an opaque block is ever recorded. */
public final class Vision {
    static final int MAX_SEMI = 6, MAX_WATER = 14;
    private final WorldEye eye;
    private final Random rnd;
    private double seq = 0.5;
    private int far;
    public final Map<Integer, Sighting> sightings = new HashMap<>();
    /** Extra spots worth a direct look (path ahead, block being mined). Only used when inside the view cone. */
    public final List<double[]> attention = new ArrayList<>();
    static final int AROUND = Integer.getInteger("AROUND", 0);
    /** Sight lines each tick to all sides, level and a little up and down: what I walked past stays in mind, as with a wide screen and a map in the corner. Rock stops them like every other look. */
    static final int WIDE = Integer.getInteger("WIDE", 100);
    static final double WIDTH = 32;
    private long wide;
    private long near;
    public long raysCast;
    /** Where the eye met nothing but darkness: a black hole in a hillside looks like this. */
    final it.unimi.dsi.fastutil.longs.LongOpenHashSet gloom = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    public Vision(WorldEye eye, Random rnd) { this.eye = eye; this.rnd = rnd; }

    public static double[] dir(double yaw, double pitch) {
        double a = Math.toRadians(yaw), b = Math.toRadians(pitch), c = Math.cos(b);
        return new double[] {-Math.sin(a) * c, -Math.sin(b), Math.cos(a) * c};
    }

    /** How far a block can be made out at this light level. Full range from light 4 up. */
    static double lightRange(int light, double range) {
        return light >= 4 ? range : Math.min(range, 5 + light * 5);
    }

    public void look(Mem mem, double ox, double oy, double oz, double yaw, double pitch, double fovH, double fovV,
                     double range, long gameTime, int maxRays, long budgetNanos) {
        long end = System.nanoTime() + budgetNanos;
        double[] f = dir(yaw, pitch), r = {-Math.cos(Math.toRadians(yaw)), 0, -Math.sin(Math.toRadians(yaw))};
        double[] u = {r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]};
        double tanH = Math.tan(Math.toRadians(fovH / 2)), tanV = Math.tan(Math.toRadians(fovV / 2));
        for (double[] a : attention) {
            double dx = a[0] - ox, dy = a[1] - oy, dz = a[2] - oz, l = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (l < 0.01 || l > range) continue;
            dx /= l; dy /= l; dz /= l;
            if (inCone(dx, dy, dz, f, r, u, tanH, tanV)) ray(mem, ox, oy, oz, dx, dy, dz, Math.min(range, l + 1.5), range, gameTime);
        }
        // what is within a few steps a person knows without looking: they came past it, or fill it in from the corner of the eye. Open faces only, like every other look
        for (int i = 0; i < AROUND; i++) {
            near += 1;
            double z = near * 0.6180339887498949 % 1 * 2 - 1, a = near * 0.7548776662466927 % 1 * Math.PI * 2, c = Math.sqrt(1 - z * z);
            ray(mem, ox, oy, oz, Math.cos(a) * c, z, Math.sin(a) * c, 5.5, range, gameTime);
        }
        for (int i = 0; i < WIDE; i++) {
            wide += 1;
            double a = wide * 0.6180339887498949 % 1 * Math.PI * 2, t = wide * 0.7548776662466927 % 1 * 2 - 1, e = Math.toRadians(t * Math.abs(t) * (t > 0 ? 85 : 60) - 4), c = Math.cos(e);
            ray(mem, ox, oy, oz, Math.cos(a) * c, Math.sin(e), Math.sin(a) * c, WIDTH, range, gameTime);
        }
        for (int i = 0; i < maxRays; i++) {
            if ((i & 7) == 7 && System.nanoTime() > end) break;
            // R2 low discrepancy sequence covers the view evenly without a grid pattern
            seq += 1;
            double a = seq * 0.7548776662466927 % 1 * 2 - 1, b = seq * 0.5698402909980532 % 1 * 2 - 1;
            if ((i & 3) == 0) { a *= 0.3; b *= 0.3; }
            double dx = f[0] + r[0] * a * tanH + u[0] * b * tanV, dy = f[1] + r[1] * a * tanH + u[1] * b * tanV,
                    dz = f[2] + r[2] * a * tanH + u[2] * b * tanV;
            double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double reach = (far++ & 3) == 0 ? range : Math.min(range, 40);
            ray(mem, ox, oy, oz, dx / l, dy / l, dz / l, reach, range, gameTime);
        }
    }

    private static boolean inCone(double dx, double dy, double dz, double[] f, double[] r, double[] u, double tanH, double tanV) {
        double d = dx * f[0] + dy * f[1] + dz * f[2];
        return d > 0.05 && Math.abs(dx * r[0] + dy * r[1] + dz * r[2]) <= d * tanH && Math.abs(dx * u[0] + dy * u[1] + dz * u[2]) <= d * tanV;
    }

    private void ray(Mem mem, double ox, double oy, double oz, double dx, double dy, double dz, double max, double range, long time) {
        raysCast++;
        int[] st = {0, 0, 15};
        VoxelRay.cast(ox, oy, oz, dx, dy, dz, max, (x, y, z, t) -> {
            int c = eye.blockAt(x, y, z);
            if (c < 0) return false;
            Cells.Info in = mem.cells.info(c);
            boolean opaque = in.is(Cells.OPAQUE);
            // a solid face is lit by the space in front of it
            int light = opaque ? st[2] : eye.lightAt(x, y, z);
            if (in.is(Cells.LIGHT)) light = 15;
            st[2] = light;
            if (t > lightRange(light, range)) { if (!opaque && t < 48 && gloom.size() < 3000) gloom.add(P.pack(x, y, z)); return !opaque && t < range; }
            mem.see(x, y, z, c, light, time);
            if (opaque) return false;
            if (in.is(Cells.SEMI) && ++st[0] > MAX_SEMI) return false;
            if (in.is(Cells.WATER) && ++st[1] > MAX_WATER) return false;
            return !in.is(Cells.PARTIAL) || !eye.shapeHit(x, y, z, ox, oy, oz, dx, dy, dz);
        });
    }

    /** Things touching the body: the space it fills and the block it stands on. */
    public void feel(Mem mem, double x, double y, double z, long time) {
        for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) {
            int bx = P.floor(x + dx * 0.29), bz = P.floor(z + dz * 0.29);
            for (double h : new double[] {-0.06, 0.1, 1.1, 1.75}) {
                int by = P.floor(y + h), c = eye.blockAt(bx, by, bz);
                if (c > 0) mem.see(bx, by, bz, c, h < 0 ? eye.lightAt(bx, by + 1, bz) : eye.lightAt(bx, by, bz), time);
            }
        }
    }

    /** True when nothing opaque is between the two points, going by the live view. */
    private boolean clear(Mem mem, double ox, double oy, double oz, double tx, double ty, double tz) {
        double dx = tx - ox, dy = ty - oy, dz = tz - oz, l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < 0.3) return true;
        boolean[] ok = {true};
        int[] semi = {0};
        double ux = dx / l, uy = dy / l, uz = dz / l;
        VoxelRay.cast(ox, oy, oz, ux, uy, uz, l - 0.1, (x, y, z, t) -> {
            int c = eye.blockAt(x, y, z);
            if (c < 0) return ok[0] = false;
            Cells.Info in = mem.cells.info(c);
            if (in.is(Cells.OPAQUE) || in.is(Cells.SEMI) && ++semi[0] > 1
                    || in.is(Cells.PARTIAL) && eye.shapeHit(x, y, z, ox, oy, oz, ux, uy, uz)) return ok[0] = false;
            return true;
        });
        return ok[0];
    }

    /** Animals the minimap shows as dots. Only in the open and only animals: ores, monsters and people stay a matter of eyes and ears. */
    public double radar;
    public void lookForEntities(Mem mem, double ox, double oy, double oz, double yaw, double pitch, double fovH, double fovV,
                                double range, double hearing, long tick) {
        double[] f = dir(yaw, pitch), r = {-Math.cos(Math.toRadians(yaw)), 0, -Math.sin(Math.toRadians(yaw))};
        double[] u = {r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]};
        double tanH = Math.tan(Math.toRadians(fovH / 2)), tanV = Math.tan(Math.toRadians(fovV / 2));
        for (Sighting s : eye.entities(range)) {
            double my = s.y + s.height * 0.5, dx = s.x - ox, dy = my - oy, dz = s.z - oz, l = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (l > range) continue;
            // anything touching us is noticed whichever way we face
            boolean touching = Math.hypot(dx, dz) < s.width / 2 + 0.9 && s.y < oy + 0.5 && s.y + s.height > oy - 1.9;
            boolean seen = touching && !s.item || l < 0.5 || (inCone(dx / l, dy / l, dz / l, f, r, u, tanH, tanV) || WIDE > 0 && s.item && l < 10)
                    && l <= lightRange(eye.lightAt(P.floor(s.x), P.floor(my), P.floor(s.z)), range) + (s.hostile ? 6 : 0)
                    && (clear(mem, ox, oy, oz, s.x, s.y + s.height * 0.85, s.z) || clear(mem, ox, oy, oz, s.x, my, s.z));
            Sighting old = sightings.get(s.id);
            if (seen) {
                s.seenTick = tick;
                sightings.put(s.id, s);
            } else if (!s.item && !s.silent && s.moving && l <= hearing) {
                // heard: rough position only, refreshed about once a second so it does not track perfectly
                if (old != null && tick - old.seenTick < 20) continue;
                s.heard = true;
                s.x += rnd.nextGaussian() * 1.3;
                s.z += rnd.nextGaussian() * 1.3;
                s.swelling = false;
                s.seenTick = tick;
                sightings.put(s.id, s);
            }
        }
        if (radar > 0 && tick % 20 == 0) for (Sighting s : eye.entities(radar)) {
            if (!s.animal || s.item || s.y < oy - 16) continue;
            Sighting old = sightings.get(s.id);
            if (old != null && !old.heard && tick - old.seenTick < 40) continue;
            s.seenTick = tick;
            sightings.put(s.id, s);
        }
        Iterator<Sighting> it = sightings.values().iterator();
        while (it.hasNext()) {
            Sighting s = it.next();
            long age = tick - s.seenTick;
            if (age > (s.item ? 1200 : s.hostile ? 200 : 600)) { it.remove(); continue; }
            // looked straight at the spot and it is not there any more
            double dx = s.x - ox, dy = s.y + s.height * 0.5 - oy, dz = s.z - oz, l = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (age > 4 && l > 0.5 && l < 24 && inCone(dx / l, dy / l, dz / l, f, r, u, tanH * 0.8, tanV * 0.8)
                    && clear(mem, ox, oy, oz, s.x, s.y + s.height * 0.5, s.z)) it.remove();
        }
    }
}
