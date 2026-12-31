package factorybot.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * A place as it was seen, written to a file so that it can be put up again in a test world: every block I remember there with its state,
 * what lay in the chests that were opened, and where the player stood with what. Only what somebody looked at is in it, nothing from inside the rock.
 */
public final class Copy {
    public static final int AROUND = 160;
    public String world = "", dim = "minecraft:overworld";
    public double x, y, z, yaw;
    public final List<String> palette = new ArrayList<>();
    /** Sixteen by sixteen by sixteen blocks each: its corner, and 4096 numbers into the palette, 0 for never seen. */
    public record Part(int x, int y, int z, char[] cells) {}
    public final List<Part> parts = new ArrayList<>();
    public record Box(long pos, String block, Map<String, Integer> items) {}
    public final List<Box> boxes = new ArrayList<>();
    /** slot, id, count, damage */
    public record Item(int slot, String id, int count, int damage) {}
    public final List<Item> bag = new ArrayList<>();
    /** What a storage terminal showed: everything on its network, some of it perhaps also in chests that were opened. */
    public final Map<String, Integer> stock = new TreeMap<>();
    /** What of that is in no chest I know: it was in something that has no window, a vault. */
    public Map<String, Integer> rest() {
        Map<String, Integer> r = new TreeMap<>(stock);
        for (Box q : boxes) q.items.forEach((k, v) -> r.computeIfPresent(k, (i, n) -> n > v ? n - v : null));
        return r;
    }
    public boolean main() { return dim.equals("minecraft:overworld"); }
    /** The world and the time, for the file name: "overworld-..." */
    public String called(String time) { return dim.substring(dim.indexOf(':') + 1).replaceAll("[^A-Za-z0-9_]", "_") + "-" + time + ".copy.gz"; }
    public final Map<String, Long> portals = new TreeMap<>();
    public long blocks;

    /** What I remember round here. */
    public static Copy of(Brain b, String world) {
        Copy c = new Copy();
        c.world = world; c.dim = b.dimension(); c.x = b.me.x(); c.y = b.me.y(); c.z = b.me.z(); c.yaw = b.me.yaw();
        c.palette.add("unknown");
        Map<Integer, Character> no = new HashMap<>();
        for (var e : b.mem.sections.long2ObjectEntrySet()) {
            int sx = P.x(e.getLongKey()) << 4, sy = P.y(e.getLongKey()) << 4, sz = P.z(e.getLongKey()) << 4;
            if (Math.max(Math.abs(sx + 8 - c.x), Math.abs(sz + 8 - c.z)) > AROUND) continue;
            char[] a = new char[4096]; boolean any = false;
            char[] from = e.getValue().cells;
            for (int i = 0; i < 4096; i++) if (from[i] != 0) {
                Character k = no.get((int) from[i]);
                if (k == null) { String s = b.mem.cells.info(from[i]).state; k = s.equals("unknown") ? (char) 0 : (char) c.palette.size(); if (k != 0) c.palette.add(s); no.put((int) from[i], k); }
                a[i] = k; if (k != 0) { any = true; c.blocks++; }
            }
            if (any) c.parts.add(new Part(sx, sy, sz, a));
        }
        c.parts.sort(Comparator.comparingInt(Part::y).thenComparingInt(Part::x).thenComparingInt(Part::z));
        for (Chests.Rec r : b.chests.all.values()) if (r.dim.equals(c.dim) && !Chests.terminal(r) && Math.max(Math.abs(P.x(r.pos) - c.x), Math.abs(P.z(r.pos) - c.z)) < AROUND) c.boxes.add(new Box(r.pos, r.block == null ? "" : r.block, new TreeMap<>(r.items)));
        for (int s = 0; s < b.me.bag().size(); s++) { ItemView i = b.me.bag().get(s); if (!i.empty()) c.bag.add(new Item(s, i.id, i.count, i.damage)); }
        for (var e : b.portals.entrySet()) if (e.getKey().equals(c.dim)) c.portals.put(e.getKey(), e.getValue());
        return c;
    }
    public void save(Path f) throws IOException {
        Files.createDirectories(f.getParent());
        try (Writer w = new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(f)), StandardCharsets.UTF_8)) {
            w.write("factorybot-copy 1\nW " + world.replace('\n', ' ') + "\nD " + dim + "\nA " + x + " " + y + " " + z + " " + yaw + "\n");
            for (int i = 1; i < palette.size(); i++) w.write("P " + palette.get(i) + "\n");
            for (Item i : bag) w.write("I " + i.slot + " " + i.id + " " + i.count + " " + i.damage + "\n");
            if (!stock.isEmpty()) { StringBuilder l = new StringBuilder("T 0"); stock.forEach((k, v) -> l.append(' ').append(k).append('*').append(v)); w.write(l.append('\n').toString()); }
            for (var e : portals.entrySet()) w.write("G " + e.getKey() + " " + e.getValue() + "\n");
            for (Box q : boxes) { StringBuilder l = new StringBuilder("C " + q.pos + " " + (q.block.isEmpty() ? "-" : q.block)); q.items.forEach((k, v) -> l.append(' ').append(k).append('*').append(v)); w.write(l.append('\n').toString()); }
            for (Part p : parts) {
                StringBuilder l = new StringBuilder("S " + p.x + " " + p.y + " " + p.z);
                for (int i = 0; i < 4096; ) { int n = i; while (n < 4096 && p.cells[n] == p.cells[i]) n++; l.append(' ').append((int) p.cells[i]); if (n - i > 1) l.append('*').append(n - i); i = n; }
                w.write(l.append('\n').toString());
            }
        }
    }
    public static Copy load(Path f) throws IOException {
        Copy c = new Copy(); c.palette.add("unknown");
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(f)), StandardCharsets.UTF_8))) {
            String l = r.readLine();
            if (l == null || !l.equals("factorybot-copy 1")) throw new IOException("that is not a copy of a place");
            while ((l = r.readLine()) != null) {
                if (l.length() < 2) continue;
                String t = l.substring(2); String[] q = t.split(" ");
                switch (l.charAt(0)) {
                    case 'W' -> c.world = t; case 'D' -> c.dim = t; case 'P' -> c.palette.add(t);
                    case 'A' -> { c.x = Double.parseDouble(q[0]); c.y = Double.parseDouble(q[1]); c.z = Double.parseDouble(q[2]); c.yaw = Double.parseDouble(q[3]); }
                    case 'I' -> c.bag.add(new Item(Integer.parseInt(q[0]), q[1], Integer.parseInt(q[2]), Integer.parseInt(q[3])));
                    case 'G' -> c.portals.put(q[0], Long.parseLong(q[1]));
                    case 'T' -> { for (int i = 1; i < q.length; i++) { int k = q[i].lastIndexOf('*'); c.stock.put(q[i].substring(0, k), Integer.parseInt(q[i].substring(k + 1))); } }
                    case 'C' -> { Map<String, Integer> m = new TreeMap<>(); for (int i = 2; i < q.length; i++) { int s = q[i].lastIndexOf('*'); m.put(q[i].substring(0, s), Integer.parseInt(q[i].substring(s + 1))); } c.boxes.add(new Box(Long.parseLong(q[0]), q[1].equals("-") ? "" : q[1], m)); }
                    case 'S' -> {
                        char[] a = new char[4096]; int n = 0;
                        for (int i = 3; i < q.length; i++) { int s = q[i].indexOf('*'), k = Integer.parseInt(s < 0 ? q[i] : q[i].substring(0, s)), m = s < 0 ? 1 : Integer.parseInt(q[i].substring(s + 1)); if (k >= c.palette.size() || n + m > 4096) throw new IOException("damaged at " + q[0] + " " + q[1] + " " + q[2]); if (k != 0) c.blocks += m; while (m-- > 0) a[n++] = (char) k; }
                        c.parts.add(new Part(Integer.parseInt(q[0]), Integer.parseInt(q[1]), Integer.parseInt(q[2]), a));
                    }
                    default -> { }
                }
            }
        }
        return c;
    }
    /** The newest one in that folder, or the one with this in its name. */
    public static Path find(Path dir, String name) throws IOException {
        if (!Files.isDirectory(dir)) return null;
        try (var s = Files.list(dir)) { return s.filter(p -> p.getFileName().toString().endsWith(".copy.gz") && p.getFileName().toString().contains(name)).max(Comparator.comparingLong(p -> p.toFile().lastModified())).orElse(null); }
    }
    /** The bot in the new world knows what the player knew: the chests, the portal, and that this is home. */
    public void tell(Brain b, int dx) {
        for (Box q : boxes) { Chests.Rec r = new Chests.Rec(); r.dim = dim; r.pos = P.add(q.pos, dx, 0, 0); r.block = q.block; r.slots = 27; r.items.putAll(q.items); r.free = Math.max(0, 27 - q.items.size()); r.when = "copied"; b.chests.all.put(Chests.key(dim, r.pos), r); }
        portals.forEach((k, v) -> b.portals.put(k, P.add(v, dx, 0, 0)));
        if (main()) b.homeAt(dim, P.pack(P.floor(x) + dx, P.floor(y), P.floor(z)));
        b.chests.dirty = true; b.save();
    }
}
