package factorybot.bench;

import factorybot.core.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Writes down what a person needs to watch the run afterwards: a map from above and where the bot was. The bot itself never sees this. */
final class Film {
    private final BufferedWriter w; private final Set<Long> had = new HashSet<>(); private String lastDo = "", dim = "";
    Film(Path f) throws IOException { w = Files.newBufferedWriter(f, StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
    private static String q(String s) { return "\"" + s.replace("\\", "").replace("\"", "'").replace("\n", " ") + "\""; }
    void line(String s) { try { w.write(s); w.newLine(); w.flush(); } catch (IOException e) { /* only a film */ } }
    void event(long t, String s) { line("{\"e\":" + q(s) + ",\"t\":" + t + "}"); }
    void frame(long t, Me me, Brain b) {
        var p = me.player(); var l = me.level();
        if (!dim.equals(l.dimension().location().getPath())) { dim = l.dimension().location().getPath(); had.clear(); line("{\"dim\":" + q(dim) + ",\"t\":" + t + "}"); }
        var ts = b.tasks(); StringBuilder d = new StringBuilder();
        for (Task k : ts) if (d.length() < 160) d.append(d.isEmpty() ? "" : " < ").append(k.name).append(k.note.isEmpty() ? "" : ": " + k.note.replace("minecraft:", ""));
        String s = d.toString();
        line(String.format(Locale.ROOT, "{\"t\":%d,\"p\":[%.1f,%.1f,%.1f,%.0f],\"s\":[%.0f,%d,%d],\"d\":%d%s}", t, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getHealth(), p.getFoodData().getFoodLevel(), p.getArmorValue(), Math.floorMod(l.getDayTime(), 24000L), s.equals(lastDo) ? "" : ",\"w\":" + q(s)));
        lastDo = s;
        int cx = p.blockPosition().getX() >> 4, cz = p.blockPosition().getZ() >> 4, n = 0;
        for (int r = 0; r <= 4 && n < 3; r++) for (int x = -r; x <= r && n < 3; x++) for (int z = -r; z <= r && n < 3; z++) {
            if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
            long k = (long) (cx + x) << 32 ^ (cz + z) & 0xffffffffL;
            if (had.contains(k)) continue;
            LevelChunk c = l.getChunkSource().getChunkNow(cx + x, cz + z);
            if (c == null) continue;
            had.add(k); n++;
            byte[] a = new byte[256];
            for (int i = 0; i < 256; i++) {
                int bx = i & 15, bz = i >> 4, y = c.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
                BlockPos q = new BlockPos((cx + x) * 16 + bx, y, (cz + z) * 16 + bz);
                int m = c.getBlockState(q).getMapColor(l, q).id, shade = Math.floorMod(y, 6) < 3 ? 0 : 64;
                a[i] = (byte) (m | shade);
            }
            line("{\"c\":[" + (cx + x) + "," + (cz + z) + "],\"m\":\"" + Base64.getEncoder().encodeToString(a) + "\"}");
        }
    }
}
