package factorybot.core;

/** Walks every block a ray passes through, in order (Amanatides and Woo). */
public final class VoxelRay {
    private VoxelRay() {}
    public interface Visitor {
        /** @param t distance along the ray where it enters the block. Return false to stop. */
        boolean visit(int x, int y, int z, double t);
    }
    /** Direction must be a unit vector. */
    public static void cast(double ox, double oy, double oz, double dx, double dy, double dz, double max, Visitor v) {
        int x = P.floor(ox), y = P.floor(oy), z = P.floor(oz);
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double inf = Double.POSITIVE_INFINITY;
        double ix = dx == 0 ? inf : Math.abs(1 / dx), iy = dy == 0 ? inf : Math.abs(1 / dy), iz = dz == 0 ? inf : Math.abs(1 / dz);
        double tx = dx == 0 ? inf : (dx > 0 ? x + 1 - ox : ox - x) * ix;
        double ty = dy == 0 ? inf : (dy > 0 ? y + 1 - oy : oy - y) * iy;
        double tz = dz == 0 ? inf : (dz > 0 ? z + 1 - oz : oz - z) * iz;
        double t = 0;
        while (t <= max) {
            if (!v.visit(x, y, z, t)) return;
            if (tx <= ty && tx <= tz) { x += sx; t = tx; tx += ix; }
            else if (ty <= tz) { y += sy; t = ty; ty += iy; }
            else { z += sz; t = tz; tz += iz; }
        }
    }
}
