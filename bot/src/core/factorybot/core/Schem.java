package factorybot.core;

import java.io.IOException;
import java.util.*;

/** A Create schematic: size, blocks, and where each block lands in the world. */
public final class Schem {
    public static final int SHOTS_PER_GUNPOWDER = 400;
    public final int sx, sy, sz;
    public final List<String> palette = new ArrayList<>();
    /** x, y, z, palette index for every block in the file, air included. */
    public final List<int[]> blocks = new ArrayList<>();

    private Schem(int x, int y, int z) { sx = x; sy = y; sz = z; }

    @SuppressWarnings("unchecked")
    public static Schem read(byte[] file) throws IOException {
        try {
            Map<String, Object> r = Nbt.read(file);
            List<Object> size = (List<Object>) r.get("size"), pal = (List<Object>) r.get("palette"), bl = (List<Object>) r.get("blocks");
            if (pal == null && r.get("palettes") instanceof List<?> many && !many.isEmpty()) pal = (List<Object>) many.get(0);
            if (size == null || pal == null || bl == null) throw new IOException("not a structure file");
            Schem s = new Schem((Integer) size.get(0), (Integer) size.get(1), (Integer) size.get(2));
            for (Object o : pal) {
                Map<String, Object> m = (Map<String, Object>) o;
                StringBuilder b = new StringBuilder((String) m.get("Name"));
                if (m.get("Properties") instanceof Map<?, ?> p && !p.isEmpty()) { StringJoiner j = new StringJoiner(",", "[", "]"); new TreeMap<>((Map<String, Object>) p).forEach((k, v) -> j.add(k + "=" + v)); b.append(j); }
                s.palette.add(b.toString());
            }
            for (Object o : bl) {
                Map<String, Object> m = (Map<String, Object>) o;
                List<Object> p = (List<Object>) m.get("pos");
                int st = (Integer) m.get("state");
                if (st < 0 || st >= s.palette.size()) throw new IOException("bad block number in the file");
                s.blocks.add(new int[] {(Integer) p.get(0), (Integer) p.get(1), (Integer) p.get(2), st});
            }
            return s;
        } catch (ClassCastException | NullPointerException | IndexOutOfBoundsException e) { throw new IOException("damaged structure file: " + e); }
    }

    static String id(String state) { int b = state.indexOf('['); return b < 0 ? state : state.substring(0, b); }
    static boolean air(String state) { String p = Names.path(id(state)); return p.equals("air") || p.equals("cave_air") || p.equals("void_air") || p.equals("structure_void"); }
    /** How many blocks the cannon has to shoot. */
    public int solid() { int n = 0; for (int[] b : blocks) if (!air(palette.get(b[3]))) n++; return n; }
    public int gunpowder() { return solid() / SHOTS_PER_GUNPOWDER + 2; }

    /** What one block costs. Null from the first rule means "ask the plain rule". */
    public interface Cost { Map<String, Integer> of(String state); }
    /** Plain vanilla knowledge, used when Create cannot be asked. */
    public static Map<String, Integer> plainCost(String state) {
        String id = id(state), p = Names.path(id), ns = id.substring(0, id.length() - p.length());
        if (air(state) || p.equals("water") || p.equals("lava") || p.equals("piston_head") || p.equals("moving_piston") || p.equals("fire")) return Map.of();
        if (state.contains("half=upper") || state.contains("part=head")) return Map.of();
        int n = state.contains("type=double") && p.endsWith("_slab") ? 2 : 1;
        for (String k : new String[] {"candles=", "layers=", "pickles=", "eggs="}) { int i = state.indexOf(k); if (i >= 0) n = Character.digit(state.charAt(i + k.length()), 10); }
        if (!Names.seedFor(id).isEmpty()) return Map.of(Names.seedFor(id), 1);
        if (p.equals("redstone_wire")) p = "redstone"; else if (p.equals("farmland") || p.equals("dirt_path")) p = "dirt"; else if (p.equals("tripwire")) p = "string";
        else if (p.equals("wall_torch")) p = "torch"; else if (p.contains("_wall_")) p = p.replace("_wall_", "_");
        return Map.of(ns + p, Math.max(1, n));
    }
    public Map<String, Integer> materials(Cost first) { return materials(first, b -> true); }
    public Map<String, Integer> materials(Cost first, java.util.function.Predicate<int[]> only) {
        int[] n = new int[palette.size()];
        for (int[] b : blocks) if (only.test(b)) n[b[3]]++;
        Map<String, Integer> m = new TreeMap<>();
        for (int i = 0; i < n.length; i++) {
            if (n[i] == 0) continue;
            Map<String, Integer> c = first == null ? null : first.of(palette.get(i));
            if (c == null) c = plainCost(palette.get(i));
            int k = n[i];
            c.forEach((id, q) -> m.merge(id, q * k, Integer::sum));
        }
        return m;
    }

    /** World box for a lowest corner and quarter turns: x0 y0 z0 x1 y1 z1, inclusive. */
    public int[] box(int x, int y, int z, int turns) { boolean t = (turns & 1) == 1; return new int[] {x, y, z, x + (t ? sz : sx) - 1, y + sy - 1, z + (t ? sx : sz) - 1}; }
    /** Where a block of the file ends up, turning clockwise seen from above. */
    public int[] world(int[] b, int x, int y, int z, int turns) {
        return switch (turns & 3) {
            case 1 -> new int[] {x + sz - 1 - b[2], y + b[1], z + b[0]};
            case 2 -> new int[] {x + sx - 1 - b[0], y + b[1], z + sz - 1 - b[2]};
            case 3 -> new int[] {x + b[2], y + b[1], z + sx - 1 - b[0]};
            default -> new int[] {x + b[0], y + b[1], z + b[2]};
        };
    }
    /** The anchor Create needs so that the lowest corner of the turned schematic is at x y z. */
    public static int[] anchor(int sx, int sz, int x, int y, int z, int turns) {
        return switch (turns & 3) { case 1 -> new int[] {x + sz - 1, y, z}; case 2 -> new int[] {x + sx - 1, y, z + sz - 1}; case 3 -> new int[] {x, y, z + sx - 1}; default -> new int[] {x, y, z}; };
    }

    /** The other way round: the lowest corner for an anchor. */
    public static int[] corner(int sx, int sz, int[] a, int turns) {
        return switch (turns & 3) { case 1 -> new int[] {a[0] - sz + 1, a[1], a[2]}; case 2 -> new int[] {a[0] - sx + 1, a[1], a[2] - sz + 1}; case 3 -> new int[] {a[0], a[1], a[2] - sx + 1}; default -> a; };
    }

    public record Seen(int right, int wrong, int unseen, List<String> gaps, int missing) {
        /** In plain words: nothing there yet is another thing than the wrong block there. */
        public String text() { return right + " blocks are right, " + missing + " are not there yet, " + (wrong - missing) + " have another block in their place"; }
    }
    /** Compare with what the bot remembers seeing. Facing and other details are not checked, only the kind of block. */
    public interface Fresh { boolean at(int x, int y, int z); }
    /** @param fresh false for spots not looked at since the work ended: those count as unseen, not as wrong. */
    public Seen compare(Remembered w, int x, int y, int z, int turns, Fresh fresh) {
        int ok = 0, bad = 0, un = 0, none = 0;
        List<String> g = new ArrayList<>();
        for (int[] b : blocks) {
            String want = palette.get(b[3]);
            if (air(want)) continue;
            int[] p = world(b, x, y, z, turns);
            if (!w.known(p[0], p[1], p[2])) { un++; continue; }
            Cells.Info i = w.info(p[0], p[1], p[2]);
            if (i.id.equals(id(want))) ok++;
            else if (!fresh.at(p[0], p[1], p[2])) un++;
            else { bad++; if (i.is(Cells.AIR | Cells.REPLACEABLE)) none++; if (g.size() < 20) g.add(id(want) + " at " + p[0] + " " + p[1] + " " + p[2] + " (is " + i.id + ")"); }
        }
        return new Seen(ok, bad, un, g, none);
    }
}
