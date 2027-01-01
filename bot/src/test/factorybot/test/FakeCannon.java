package factorybot.test;

import factorybot.core.*;
import java.io.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Behaves like Create's table and cannon as far as a client can tell: same slots, same messages, same pausing rules. */
class FakeCannon implements Cannon {
    final Sim s;
    final Map<String, byte[]> files = new LinkedHashMap<>();
    String state = "STOPPED", msg = "idle", missing = "";
    int placed, total, fuel, uploading = -1, delay, shotsPer = 400, plays, stops;
    List<int[]> sites = List.of(); public List<int[]> sites() { return sites; }
    int waited; int[] anchor; int turns; int jam = -1; boolean deaf, dead, dies; boolean deployed, unloaded, stuck; // stuck: once it stands still only the play button helps
    Set<String> options = new TreeSet<>();
    List<int[]> todo; Schem schem;
    FakeCannon(Sim s) { this.s = s; s.fake = this; }

    public List<String> names() { return new ArrayList<>(files.keySet()); }
    public byte[] read(String n) throws IOException { if (!files.containsKey(n)) throw new IOException("file not found"); return files.get(n); }
    final Set<String> renewed = new HashSet<>(); public boolean renewed(String n) { return renewed.contains(n); }
    public String tooBig(long b) { return b > 256000 ? "too big" : null; }
    /** Belts are laid with connectors and shafts, as in the game. */
    public Map<String, Integer> cost(String st) { if (st.contains("_wall_sign")) return Map.of(st.replaceAll("\\[.*", "").replace("_wall_sign", "_sign"), 1); if (st.contains("_belt_funnel")) return Map.of(st.replaceAll("\\[.*", "").replace("_belt_funnel", "_funnel"), 1); return !st.startsWith("create:belt") ? null : st.contains("part=start") ? Map.of("create:belt_connector", 1, "create:shaft", 1) : st.contains("part=middle") ? Map.of() : Map.of("create:shaft", 1); }
    public boolean upload(String n) { if (s.menu == null || !s.menu.kind.equals("table") || s.open[0].empty() || !files.containsKey(n)) return false; uploading = Math.max(40, files.get(n).length / 1024 * 10); written = n; renewed.remove(n); return true; }
    /** Like his server: stop, or taking the schematic out, does not make it forget the plan it has read. Only finishing or breaking it does. */
    boolean keeps; String read;
    /** Leaves this one out without a word, as his did with a cable. */ int skips = -1;
    long shotAt = -1; public long silence() { return shotAt < 0 ? -1 : s.game - shotAt; }
    String written; public String written(int i) { return s.inv[i].id.equals("create:schematic") ? written : null; }
    public int position(String n, int x, int y, int z, int t) {
        if (!s.inv[s.sel].id.equals("create:schematic")) return 0; cur = n;
        try { Schem q = Schem.read(files.get(n)); int[] a = Schem.anchor(q.sx, q.sz, x, y, z, t); if (deployed && Arrays.equals(a, anchor) && turns == t) return s.game > at ? 1 : 0; anchor = a; turns = t; deployed = true; if (state.equals("STOPPED") && !(keeps && todo != null)) { placed = 0; total = 0; msg = "idle"; todo = null; } at = s.game + 12; ox = x; oy = y; oz = z; return 0; } catch (IOException e) { return -1; }
    }
    String cur; long was = Long.MIN_VALUE;
    long at; int ox, oy, oz;
    public Status status() { return s.menu != null && s.menu.kind.equals("cannon") ? new Status(state, msg, placed, total, missing, missing.isEmpty() ? 0 : 1, fuel) : null; }
    public Print print() { return s.menu == null || !s.menu.kind.equals("cannon") || s.open[0].empty() ? null : new Print(cur, anchor == null ? new int[3] : anchor, turns, deployed); }
    public void press(String o, boolean on) {
        if (s.menu == null || !s.menu.kind.equals("cannon")) return;
        switch (o) { case "PLAY" -> { if (todo == null && !dead) { placed = 0; total = 0; missing = ""; } state = "RUNNING"; msg = "running"; plays++; } case "STOP" -> { if (jam >= 0 && !deaf && !dead) { jam = -1; todo = null; missing = ""; } if (!keeps && !dead && jam < 0) { todo = null; placed = total = 0; } state = "STOPPED"; msg = "stopped"; stops++; } default -> { if (on) options.add(o); else options.remove(o); } }
    }
    ItemView[] slots(long p) { if (s.boxes.containsKey(p) && s.boxes.get(p).length != 5) s.boxes.remove(p); return s.boxes.computeIfAbsent(p, k -> { ItemView[] a = new ItemView[5]; Arrays.fill(a, ItemView.EMPTY); return a; }); }
    long cannonAt() { if (was != Long.MIN_VALUE && s.cells.info(s.get(P.x(was), P.y(was), P.z(was))).id.equals("create:schematicannon")) return was; for (var e : s.blocks.entrySet()) if (s.cells.info(e.getValue()).id.equals("create:schematicannon")) return was = e.getKey(); return Long.MIN_VALUE; }
    boolean take(long c, String id) {
        for (int[] f : Avatar.FACE) if (s.cells.info(s.get(P.x(c) + f[0], P.y(c) + f[1], P.z(c) + f[2])).id.endsWith(":inventory_connector")) for (var e : s.boxes.entrySet()) if (s.get(P.x(e.getKey()), P.y(e.getKey()), P.z(e.getKey())) == s.CTERM) { ItemView[] b = e.getValue(); for (int i = 0; i < b.length; i++) if (b[i] != null && b[i].id.equals(id) && !b[i].empty()) { b[i] = Sim.with(b[i], b[i].count - 1); return true; } }
        for (int[] f : Avatar.FACE) { ItemView[] b = s.get(P.x(c) + f[0], P.y(c) + f[1], P.z(c) + f[2]) == s.CHEST ? s.boxes.get(P.add(c, f[0], f[1], f[2])) : null; if (b != null) for (int i = 0; i < b.length; i++) if (b[i].id.equals(id) && !b[i].empty()) { b[i] = Sim.with(b[i], b[i].count - 1); return true; } }
        return false;
    }
    void step() {
        if (uploading > 0 && --uploading == 0 && s.open != null && s.menu.kind.equals("table")) { s.open[0] = Sim.with(s.open[0], s.open[0].count - 1); s.open[1] = Sim.item("create:schematic", 1); }
        if (cannonAt() == Long.MIN_VALUE) { dead = false; jam = -1; todo = null; missing = ""; state = "STOPPED"; msg = "idle"; fuel = 0; placed = total = 0; return; } // broken: a new one knows nothing
        if (dead) return; // the server does not turn it: buttons change what is written on it, nothing else happens
        long c0 = todo == null ? Long.MIN_VALUE : cannonAt();
        if (keeps && state.equals("STOPPED") && todo != null) return;
        if (c0 != Long.MIN_VALUE && slots(c0)[0].empty()) { if (keeps) { state = "STOPPED"; msg = "idle"; return; } jam = -1; todo = null; missing = ""; placed = total = 0; state = "STOPPED"; msg = "idle"; } // the schematic is out: it forgets all
        // put in, it is read at once, without a press of play
        if (state.equals("STOPPED") && todo == null && total == 0 && placed == 0 && Set.of("idle", "stopped", "finished").contains(msg) && deployed && cannonAt() != Long.MIN_VALUE && !slots(cannonAt())[0].empty()) { state = "RUNNING"; }
        if (state.equals("STOPPED")) return;
        long c = cannonAt();
        if (c == Long.MIN_VALUE || state.equals("STOPPED")) return;
        ItemView[] sl = slots(c);
        try {
            if (todo == null) {
                if (sl[0].empty()) { state = "STOPPED"; msg = "idle"; return; }
                if (!deployed) { state = "STOPPED"; msg = "schematicNotPlaced"; return; }
                schem = Schem.read(cur == null ? files.values().iterator().next() : files.get(cur));
                todo = new ArrayList<>();
                for (int[] b : schem.blocks) if (!schem.palette.get(b[3]).endsWith(":air") && !schem.palette.get(b[3]).endsWith("structure_void")) todo.add(b);
                read = cur; todo.sort(Comparator.comparingInt(b -> b[1]));
                total = todo.size();
                state = "PAUSED"; msg = "ready"; return;
            }
        } catch (IOException e) { state = "STOPPED"; msg = "schematicErrored"; return; }
        if (state.equals("PAUSED") && stuck) return;
        if (state.equals("PAUSED") && missing.isEmpty() && !msg.equals("noGunpowder") && !unloaded) return;
        if (msg.equals("missingBlock")) waited++;
        if (delay-- > 0) return;
        if (jam >= 0 && placed >= jam) { dead = dies; state = "RUNNING"; msg = "searching"; missing = "minecraft:cobblestone"; return; }
        if (fuel <= 0) { if (!sl[4].empty()) { sl[4] = Sim.with(sl[4], sl[4].count - 1); fuel = shotsPer; } else if (take(c, "minecraft:gunpowder")) fuel = shotsPer; else { state = "PAUSED"; msg = "noGunpowder"; return; } }
        if (placed >= total) { state = "STOPPED"; msg = "finished"; sl[1] = Sim.item("create:empty_schematic", 1); sl[0] = ItemView.EMPTY; todo = null; return; }
        if (placed == skips) { skips = -1; todo.remove(placed); total--; return; }
        { int[] n = schem.world(todo.get(placed), ox, oy, oz, turns); if (Math.hypot(Math.hypot(n[0] - P.x(c), n[1] - P.y(c)), n[2] - P.z(c)) < 2) { todo.remove(placed); total--; return; } } // never right beside itself
        int[] b = todo.get(placed);
        String st = schem.palette.get(b[3]), id = st.contains("[") ? st.substring(0, st.indexOf('[')) : st;
        Map<String, Integer> co = cost(st);
        for (String q : co == null ? Set.of(id) : co.keySet()) if (!take(c, q)) { state = "PAUSED"; msg = "missingBlock"; missing = q; return; }
        missing = ""; state = "RUNNING"; msg = "placing"; fuel--; placed++; delay = 1; shotAt = s.game;
        int[] w = schem.world(b, ox, oy, oz, turns);
        if (!s.ids.containsKey(id) && id.contains("sign")) s.reg(id, 0, 0, 1, "axe", false);
        if (!s.ids.containsKey(id)) { boolean full = id.contains("andesite") && !id.contains("funnel") || id.contains("gearbox") || id.contains("chain_drive"); s.reg(id, full ? Cells.FULL | Cells.OPAQUE : Cells.PARTIAL | Cells.MACHINE, id.contains("shaft") || id.contains("cogwheel") ? 0.8 : 1, 1, "pickaxe", true); }
        s.set(w[0], w[1], w[2], id.equals("minecraft:chest") ? s.CHEST : s.ids.get(id));
    }

    // --- making test schematics
    static byte[] nbt(int sx, int sy, int sz, List<String> pal, List<int[]> blocks) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(new GZIPOutputStream(bo))) {
            o.writeByte(10); o.writeUTF("");
            o.writeByte(9); o.writeUTF("size"); o.writeByte(3); o.writeInt(3); o.writeInt(sx); o.writeInt(sy); o.writeInt(sz);
            o.writeByte(9); o.writeUTF("palette"); o.writeByte(10); o.writeInt(pal.size()); for (String p : pal) { o.writeByte(8); o.writeUTF("Name"); o.writeUTF(p); o.writeByte(0); }
            o.writeByte(9); o.writeUTF("blocks"); o.writeByte(10); o.writeInt(blocks.size());
            for (int[] b : blocks) { o.writeByte(9); o.writeUTF("pos"); o.writeByte(3); o.writeInt(3); o.writeInt(b[0]); o.writeInt(b[1]); o.writeInt(b[2]); o.writeByte(3); o.writeUTF("state"); o.writeInt(b[3]); o.writeByte(0); }
            o.writeByte(0);
        }
        return bo.toByteArray();
    }
    /** Cobblestone walls on a plank floor, open top. */
    static byte[] hut(int sx, int sy, int sz) throws IOException {
        List<int[]> l = new ArrayList<>();
        for (int x = 0; x < sx; x++) for (int y = 0; y < sy; y++) for (int z = 0; z < sz; z++) l.add(new int[] {x, y, z, y == 0 ? 1 : x == 0 || z == 0 || x == sx - 1 || z == sz - 1 ? 0 : 2});
        return nbt(sx, sy, sz, List.of("minecraft:cobblestone", "minecraft:oak_planks", "minecraft:air"), l);
    }
}
