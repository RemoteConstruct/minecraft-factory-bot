package factorybot.game;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.*;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3d;

/**
 * Blocks that fly, roll or hang about as one piece (Sable, which Create Aeronautics is built on). They stand in no cell of the world, so they are
 * asked for here: how much of one cell such a thing fills right now. Loaded only when Sable is. {@link Eyes} asks along a line of sight, never beyond it.
 */
final class Ships {
    private final Function<BlockPos, VoxelShape> shape;
    private final Function<BlockPos, Boolean> solid;
    private final List<SubLevel> near = new ArrayList<>();
    private final Map<UUID, double[]> poses = new HashMap<>();
    private final Long2IntOpenHashMap known = new Long2IntOpenHashMap();
    private final Vector3d v = new Vector3d();
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private double ex, ey, ez;
    private int age;
    static final int NONE = 0, OPAQUE = 16;

    Ships(Function<BlockPos, VoxelShape> shape, Function<BlockPos, Boolean> solid) { this.shape = shape; this.solid = solid; known.defaultReturnValue(-1); }

    /** Once a tick: which of them are about, and has one moved. */
    void look(Level l, double x, double y, double z) {
        ex = x; ey = y; ez = z; near.clear();
        boolean moved = ++age > 40;
        SubLevelContainer c = SubLevelContainer.getContainer(l);
        if (c != null) for (SubLevel s : c.getAllSubLevels()) {
            if (s == null || s.isRemoved()) continue;
            var b = s.boundingBox();
            if (b.minX() > x + 64 || b.maxX() < x - 64 || b.minY() > y + 64 || b.maxY() < y - 64 || b.minZ() > z + 64 || b.maxZ() < z - 64) continue;
            near.add(s);
            var p = s.logicalPose(); double[] now = {p.position().x(), p.position().y(), p.position().z(), p.orientation().x(), p.orientation().y(), p.orientation().z(), p.orientation().w()}, old = poses.put(s.getUniqueId(), now);
            if (old == null) moved = true; else for (int i = 0; i < 7; i++) moved |= Math.abs(old[i] - now[i]) > 0.002;
        }
        if (poses.size() > near.size()) { Set<UUID> ids = new HashSet<>(); for (SubLevel s : near) ids.add(s.getUniqueId()); moved |= poses.keySet().retainAll(ids); }
        if (moved) { known.clear(); age = 0; }
    }
    boolean none() { return near.isEmpty(); }

    /** 0 nothing there, 1 something to bump into, 2 something nobody sees through. */
    int point(double x, double y, double z) {
        int r = 0;
        for (SubLevel s : near) {
            var b = s.boundingBox();
            if (x < b.minX() || x > b.maxX() || y < b.minY() || y > b.maxY() || z < b.minZ() || z > b.maxZ()) continue;
            s.logicalPose().transformPositionInverse(v.set(x, y, z));
            at.set(v.x, v.y, v.z);
            VoxelShape q = shape.apply(at);
            if (q == null || q.isEmpty()) continue;
            double lx = v.x - at.getX(), ly = v.y - at.getY(), lz = v.z - at.getZ();
            boolean in = false;
            for (var a : q.toAabbs()) if (lx >= a.minX && lx <= a.maxX && ly >= a.minY && ly <= a.maxY && lz >= a.minZ && lz <= a.maxZ) { in = true; break; }
            if (in) { if (solid.apply(at)) return 2; r = 1; }
        }
        return r;
    }
    private static final double[][] SPOTS = {{0.5, 0.5}, {0.2, 0.2}, {0.8, 0.2}, {0.2, 0.8}, {0.8, 0.8}};
    /** Which quarters of the cell are filled, lowest first as bits 1 2 4 8, and 16 when nobody sees through it. */
    int cell(int x, int y, int z) {
        if (near.isEmpty()) return NONE;
        boolean in = false;
        for (SubLevel s : near) { var b = s.boundingBox(); in |= x + 1 > b.minX() && x < b.maxX() && y + 1 > b.minY() && y < b.maxY() && z + 1 > b.minZ() && z < b.maxZ(); }
        if (!in) return NONE;
        long k = BlockPos.asLong(x, y, z); int r = known.get(k);
        if (r >= 0) return r;
        double dx = x + 0.5 - ex, dy = y + 0.5 - ey, dz = z + 0.5 - ez;
        if (dx * dx + dy * dy + dz * dz > 144) { int q = point(x + 0.5, y + 0.5, z + 0.5); r = q == 0 ? 0 : q == 2 ? 31 : 15; }
        else {
            r = 0; int dark = 0;
            for (int h = 0; h < 4; h++) { int hit = 0; for (double[] o : SPOTS) { int q = point(x + o[0], y + 0.125 + h * 0.25, z + o[1]); if (q > 0) hit++; if (q == 2) dark++; } if (hit >= 2) r |= 1 << h; }
            if (dark >= 18) r |= OPAQUE;
        }
        known.put(k, r);
        return r;
    }
}
