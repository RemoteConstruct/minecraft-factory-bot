package factorybot.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.zip.*;

/**
 * Keeps memory on disk in regions of 8x8 chunks and only holds the regions near the bot in RAM.
 * File layout: version, local palette (strings and block facts), then the sections.
 */
public final class MemStore {
    static final int VERSION = 1, SHIFT = 7; // region = 128 blocks
    private final Path dir;
    private final Mem mem;
    private final Executor io;
    private final Set<Long> loaded = new HashSet<>();
    private final Map<Long, byte[]> arrived = new java.util.concurrent.ConcurrentHashMap<>();

    public MemStore(Path dir, Mem mem, Executor io) { this.dir = dir; this.mem = mem; this.io = io; }

    private static long rk(int rx, int rz) { return (long) rx << 32 | rz & 0xFFFFFFFFL; }
    private Path file(long k) { return dir.resolve("r." + (int) (k >> 32) + "." + (int) k + ".mem"); }

    /** Call every so often: brings in nearby regions, saves and drops far ones. */
    public void around(double x, double z) {
        int rx = P.floor(x) >> SHIFT, rz = P.floor(z) >> SHIFT;
        for (Map.Entry<Long, byte[]> e : new ArrayList<>(arrived.entrySet())) {
            arrived.remove(e.getKey());
            if (e.getValue().length > 0) try { decode(e.getValue(), true); } catch (IOException | RuntimeException ex) { /* damaged file: forget that region */ }
        }
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            long k = rk(rx + a, rz + b);
            if (loaded.add(k)) io.execute(() -> {
                byte[] d = new byte[0];
                try { if (Files.exists(file(k))) d = Files.readAllBytes(file(k)); } catch (IOException ignored) { }
                arrived.put(k, d);
            });
        }
        for (long k : new ArrayList<>(loaded)) {
            if (Math.max(Math.abs((int) (k >> 32) - rx), Math.abs((int) k - rz)) <= 2) continue;
            if (arrived.containsKey(k)) continue;
            save(k, true);
            loaded.remove(k);
        }
    }

    /** What I remember round a place, written somewhere else: to look at a place that went wrong without the game. */
    public int copy(Path to, double x, double z) {
        int rx = P.floor(x) >> SHIFT, rz = P.floor(z) >> SHIFT, n = 0;
        MemStore t = new MemStore(to, mem, io);
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            long k = rk(rx + a, rz + b); List<Object[]> out = new ArrayList<>();
            for (var e : mem.sections.long2ObjectEntrySet()) {
                long sk = e.getLongKey(); Mem.Section s = e.getValue();
                if (rk(P.x(sk) >> SHIFT - 4, P.z(sk) >> SHIFT - 4) != k) continue;
                s.shared = true; out.add(new Object[] {sk, s.cells, s.light, s.seen.clone()});
            }
            if (!out.isEmpty()) { n++; io.execute(() -> t.write(t.file(k), o -> t.encode(o, out))); }
        }
        return n;
    }
    /** Save everything that changed. */
    public void saveAll() {
        Set<Long> ks = new HashSet<>();
        for (var e : mem.sections.long2ObjectEntrySet())
            if (e.getValue().dirty) ks.add(rk(P.x(e.getLongKey()) >> SHIFT - 4, P.z(e.getLongKey()) >> SHIFT - 4));
        for (long k : ks) save(k, false);
        if (mem.notableDirty) {
            mem.notableDirty = false;
            Map<Long, String> m = new HashMap<>();
            for (var e : mem.notable.long2IntEntrySet()) m.put(e.getLongKey(), row(mem.cells.info(e.getIntValue())));
            io.execute(() -> write(dir.resolve("notable.mem"), o -> {
                o.writeInt(VERSION);
                o.writeInt(m.size());
                for (var e : m.entrySet()) { o.writeLong(e.getKey()); o.writeUTF(e.getValue()); }
            }));
        }
    }

    /** Load the long term index of ores, containers and so on. Called once, before use. */
    public void loadNotable() {
        Path f = dir.resolve("notable.mem");
        if (!Files.exists(f)) return;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(Files.newInputStream(f))))) {
            if (in.readInt() != VERSION) return;
            for (int n = in.readInt(); n > 0; n--) {
                long p = in.readLong();
                mem.notable.put(p, cell(in.readUTF()));
            }
        } catch (IOException | RuntimeException e) { /* start again with an empty index */ }
    }

    static String row(Cells.Info i) {
        return i.state + "\t" + i.flags + "\t" + i.height + "\t" + i.hardness + "\t" + i.tool + "\t" + i.needsTool;
    }
    private int cell(String row) {
        String[] a = row.split("\t", -1);
        int f = mem.cells.find(a[0]);
        return f != 0 ? f : mem.cells.register(new Cells.Info(a[0], Integer.parseInt(a[1]), Float.parseFloat(a[2]), Float.parseFloat(a[3]), a[4], Boolean.parseBoolean(a[5])));
    }

    private void save(long k, boolean drop) {
        List<Object[]> out = new ArrayList<>();
        boolean dirty = false;
        var it = mem.sections.long2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            long sk = e.getLongKey();
            if (rk(P.x(sk) >> SHIFT - 4, P.z(sk) >> SHIFT - 4) != k) continue;
            Mem.Section s = e.getValue();
            dirty |= s.dirty;
            s.dirty = false;
            s.shared = true; // writer thread reads the arrays
            out.add(new Object[] {sk, s.cells, s.light, drop ? s.seen : s.seen.clone()});
            if (drop) it.remove();
        }
        if (drop) mem.forgetCache();
        if (dirty) io.execute(() -> write(file(k), o -> encode(o, out)));
    }

    private void encode(DataOutputStream o, List<Object[]> secs) throws IOException {
        Map<Integer, Integer> local = new LinkedHashMap<>();
        local.put(0, 0);
        for (Object[] s : secs) for (char c : (char[]) s[1]) local.putIfAbsent((int) c, local.size());
        o.writeInt(VERSION);
        o.writeInt(local.size());
        for (int g : local.keySet()) o.writeUTF(row(mem.cells.info(g)));
        o.writeInt(secs.size());
        for (Object[] s : secs) {
            o.writeLong((Long) s[0]);
            for (char c : (char[]) s[1]) o.writeChar(local.get((int) c));
            o.write((byte[]) s[2]);
            for (char c : (char[]) s[3]) o.writeChar(c);
        }
    }

    /** Older memory never overwrites something seen since. */
    private void decode(byte[] d, boolean keepNewer) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(d))))) {
            if (in.readInt() != VERSION) return;
            int[] map = new int[in.readInt()];
            for (int i = 0; i < map.length; i++) { String r = in.readUTF(); map[i] = i == 0 ? 0 : cell(r); }
            for (int n = in.readInt(); n > 0; n--) {
                long k = in.readLong();
                Mem.Section s = new Mem.Section();
                for (int i = 0; i < 4096; i++) { s.cells[i] = (char) map[in.readChar()]; s.kinds.set(s.cells[i]); }
                in.readFully(s.light);
                for (int i = 0; i < 4096; i++) s.seen[i] = in.readChar();
                Mem.Section now = mem.sections.get(k);
                if (now != null && keepNewer) {
                    if (now.shared) { now.cells = now.cells.clone(); now.light = now.light.clone(); now.shared = false; }
                    for (int i = 0; i < 4096; i++) if (now.cells[i] == 0 && s.cells[i] != 0) {
                        now.cells[i] = s.cells[i]; now.kinds.set(s.cells[i]); now.light[i] = s.light[i]; now.seen[i] = s.seen[i];
                    }
                } else mem.sections.put(k, s);
            }
            mem.forgetCache();
        }
    }

    interface Body { void to(DataOutputStream o) throws IOException; }
    private void write(Path f, Body b) {
        try {
            Files.createDirectories(dir);
            Path t = f.resolveSibling(f.getFileName() + ".tmp");
            try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(Files.newOutputStream(t))))) { b.to(o); }
            Files.move(t, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { /* memory is a convenience; losing a save must not stop the game */ }
    }
}
