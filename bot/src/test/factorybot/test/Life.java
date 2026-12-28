package factorybot.test;

import factorybot.core.*;
import java.nio.file.*;
import java.util.*;

/** The real plan in a pretend world with everything the first phase needs. Prints the diary. Args: ticks seed */
public final class Life {
    static void dump(Sim s) { int cx = (int) Math.floor(s.x), cy = (int) Math.floor(s.y), cz = (int) Math.floor(s.z); System.out.println("DUMP sky " + s.openSky() + " blocks " + s.brain.bag.countBuilding() + " free " + s.brain.bag.free() + " water " + s.inWater() + " nav " + s.brain.nav.why + " health " + s.health); System.out.println("DUMP at " + s.x + " " + s.y + " " + s.z + " crumbs " + s.brain.owned(false)); for (int y = 4; y >= -2; y--) for (int z = -3; z <= 3; z++) { StringBuilder u = new StringBuilder("y" + (cy + y) + " z" + (cz + z) + ": "); for (int x = -4; x <= 4; x++) { String a1 = s.cells.info(s.get(cx + x, cy + y, cz + z)).id.replace("minecraft:", ""), b1 = s.brain.mem.known(cx + x, cy + y, cz + z) ? s.brain.mem.info(cx + x, cy + y, cz + z).id.replace("minecraft:", "") : "?"; u.append(String.format("%-14s", a1.equals(b1) ? a1 : a1 + "/" + b1)); } System.out.println(u); } }
    static ItemView[] box(Sim s, Stations.Built q, Stations.Port p) { int[] c = s.brain.stations.at(q, p.x, p.y, p.z); if (s.get(c[0], c[1], c[2]) != s.CHEST) return null; return s.boxes.computeIfAbsent(P.pack(c[0], c[1], c[2]), k -> { ItemView[] a = new ItemView[27]; Arrays.fill(a, ItemView.EMPTY); return a; }); }
    static int has(List<ItemView[]> l, String id) { int n = 0; for (ItemView[] a : l) for (ItemView i : a) if (!i.empty() && i.id.equals(id)) n += i.count; return n; }
    /** Any machine: takes what a recipe of its kind needs out of the input chests, puts what comes of it in the output chest. */
    static void machine(Sim s, Stations.Built q, Map<String, List<Resolver.Way>> by, String stone, Random r) {
        Stations.Module m = s.brain.stations.modules.get(q.id); if (m == null || m.gridded()) return;
        ItemView[] out = box(s, q, m.output.get(0)); if (out == null) return;
        AllTests.Boxes b = new AllTests.Boxes(); b.out = out;
        if (m.station.contains("STONE")) { if (!stone.isEmpty()) for (int i = 0; i < 100; i++) b.put(stone); return; }
        for (var p : m.input) { ItemView[] a = box(s, q, p); if (a != null) b.in.add(a); }
        if (b.in.isEmpty()) return;
        String done = null;
        for (String st : m.station) for (var y : by.getOrDefault(st, List.of())) {
            if (done != null) { if (y.recipe.equals(done)) out(b, y, r); continue; }
            List<String> pick = new ArrayList<>(); boolean ok = y.fluids.isEmpty();
            for (var i : y.in) { if (i.n() < 0.5) continue; String f = null; for (String c : i.any()) if (has(b.in, c) >= Math.ceil(i.n())) { f = c; break; } if (f == null) { ok = false; break; } for (int k = 0; k < Math.ceil(i.n()); k++) pick.add(f); }
            if (!ok || pick.isEmpty()) continue;
            Map<String, Integer> n = new HashMap<>(); for (String c : pick) n.merge(c, 1, Integer::sum); for (var e : n.entrySet()) if (has(b.in, e.getKey()) < e.getValue()) ok = false; if (!ok) continue;
            for (String c : pick) for (int k = 0; k < b.in.size(); k++) if (b.in(k, c)) { b.take(k, c); break; }
            done = y.recipe; out(b, y, r);
        }
    }
    static final Map<Long, Integer> top = new HashMap<>();
    static int ground(double x, double z) { return top.getOrDefault(P.pack((int) Math.floor(x), 0, (int) Math.floor(z)), 64); }
    static void out(AllTests.Boxes b, Resolver.Way y, Random r) { int n = (int) y.makes + (r.nextDouble() < y.makes - (int) y.makes ? 1 : 0); for (int k = 0; k < n; k++) b.put(y.out); }
    public static void main(String[] a) throws Exception {
        int ticks = Integer.parseInt(a[0]); Random r = new Random(Long.parseLong(a[1]));
        Sim s = new Sim(); s.rich = true; int F = Cells.FULL | Cells.OPAQUE;
        String[] ores = {"iron", "coal", "copper", "gold", "redstone", "diamond", "zinc", "lapis"}; int[] ore = new int[8];
        for (int i = 0; i < 8; i++) { String id = (i == 6 ? "create:" : "minecraft:") + ores[i] + "_ore"; ore[i] = i == 0 ? s.IRON : i == 1 ? s.COAL : s.reg(id, F | Cells.ORE, 1, 3, "pickaxe", true); String d = switch (ores[i]) { case "coal", "redstone", "diamond" -> "minecraft:" + ores[i]; case "lapis" -> "minecraft:lapis_lazuli"; case "zinc" -> "create:raw_zinc"; default -> "minecraft:raw_" + ores[i]; }; s.drops.put(ore[i], d); }
        int kelp = s.reg("minecraft:kelp_plant", Cells.WATER, 0, 0, "", false), tip = s.reg("minecraft:kelp", Cells.WATER, 0, 0, "", false), sand = s.reg("minecraft:sand", F, 1, 0.5, "shovel", false), gravel = s.reg("minecraft:gravel", F, 1, 0.6, "shovel", false); s.drops.put(kelp, "minecraft:kelp"); s.drops.put(gravel, "minecraft:flint");
        s.loot.put("minecraft:cow", new String[] {"minecraft:beef", "minecraft:leather"}); s.loot.put("minecraft:pig", new String[] {"minecraft:porkchop"}); s.loot.put("minecraft:sheep", new String[] {"minecraft:mutton", "minecraft:white_wool"}); s.loot.put("minecraft:chicken", new String[] {"minecraft:chicken", "minecraft:feather"}); s.loot.put("minecraft:creeper", new String[] {"minecraft:gunpowder"}); s.loot.put("minecraft:spider", new String[] {"minecraft:string"});
        for (int i = 0; i < 60; i++) Rhythm.oak(s, -25 - r.nextInt(90), r.nextInt(160) - 80, 5 + i % 2, i);
        s.box(30, 64, -40, 80, 76, 40, s.STONE); s.box(30, 64, -40, 44, 70, -20, s.ANDESITE); for (int i = 0; i < 260; i++) { int x = 30 + r.nextInt(4), y = 64 + r.nextInt(6), z = r.nextInt(60) - 19; s.set(x, y, z, ore[i % 7 == 5 ? 0 : i % 7]); }
        int dens = System.getenv("RICH") == null ? 1 : Integer.parseInt(System.getenv("RICH")); for (int i = 0; i < 66000 * dens; i++) { int x = r.nextInt(500) - 250, y = 4 + r.nextInt(52), z = r.nextInt(500) - 250, k = i % 8 == 5 && y > 16 ? 0 : i % 8; s.box(x, y, z, x + 1, y + 1, z, ore[k]); }
        s.box(-30, 58, 50, 60, 63, 100, s.WATER); s.box(-30, 57, 50, 60, 57, 100, sand); s.box(-34, 63, 46, 64, 63, 49, sand); s.box(20, 63, 20, 26, 63, 26, gravel);
        for (int i = 0; i < 160; i++) { int x = -28 + r.nextInt(86), z = 52 + r.nextInt(46), h = 3 + r.nextInt(3); for (int k = 0; k < h; k++) s.set(x, 58 + k, z, k == h - 1 ? tip : kelp); }
        for (int i = 0; i < 260; i++) { int x = r.nextInt(500) - 250, z = r.nextInt(500) - 250, y = -50 + r.nextInt(4); s.box(x - 5, y, z - 4, x + 5, y + 3, z + 4, s.AIR); s.box(x - 5, y - 2, z - 4, x + 5, y - 1, z + 4, s.LAVA); }
        int cane = s.reg("minecraft:sugar_cane[age=0]", 0, 0, 0, "", false); s.drops.put(cane, "minecraft:sugar_cane"); for (int i = 0; i < 14; i++) { int x = r.nextInt(90) - 32; for (int k = 0; k < 2 + i % 2; k++) s.set(x, 64 + k, 49, cane); }
        final boolean beach = System.getenv("BEACH") != null; final int wide = 11;
        if (beach) { // a beach with a hole in it, down to a cave with a pool, and the sea on the other side
            s.box(-24, 58, -30, 24, 63, 48, sand); s.drops.put(sand, "minecraft:sand");
            for (int x = -40; x <= 40; x++) for (int z = -40; z <= 48; z++) for (int y = 19; y <= 63; y++) { double d = Math.hypot(x - 2, z + 22); double w = wide - (63 - y) * 0.08 + Math.sin(x * 0.7 + y * 0.45) * 1.6 + Math.cos(z * 0.6 - y * 0.3) * 1.6; if (d < w) s.set(x, y, z, s.AIR); }
            s.box(2, 19, -26, 40, 22, -20, s.AIR); s.box(-3, 18, -26, 4, 18, -19, s.WATER); s.box(-24, 56, 8, 24, 63, 50, s.WATER); s.box(-24, 55, 8, 24, 55, 50, sand);
            for (int i = 0; i < 5; i++) s.set(24 + i, 20, -27, s.IRON);
        }
        if (System.getenv("CLIFF") != null) { // mountains round the plain, in terraces of up to twelve blocks, with chasms and trees
            double p1 = r.nextDouble() * 6, p2 = r.nextDouble() * 6; s.box(-120, 64, -80, -24, 76, 80, s.AIR);
            for (int x = -130; x <= 130; x++) for (int z = -130; z <= 45; z++) { if (x > -22 && z > -46 && x < 84) continue; double edge = Math.min(1, Math.max(x <= -22 ? (-22 - x) / 12.0 : 0, Math.max(z <= -46 ? (-46 - z) / 12.0 : 0, x >= 84 ? (x - 84) / 12.0 : 0))), h = edge * (20 + 16 * Math.sin(x * 0.09 + p1) * Math.cos(z * 0.08 + p2) + 9 * Math.sin(x * 0.05 - z * 0.06 + p2)), cc = Math.floor(h / 12) * 12, e = h - cc; int y = Math.max(63, 63 + (int) (cc + (e < 7 ? e * 0.7 : 5 + (e - 7) * 1.4))); if (y > 63) { s.box(x, 63, z, x, y - 1, z, s.STONE); s.set(x, y, z, s.GRASS); } top.put(P.pack(x, 0, z), y + 1); }
            for (int i = 0; i < 60; i++) { int x = r.nextInt(240) - 120, z = r.nextInt(170) - 128, w = r.nextInt(3), l = 3 + r.nextInt(12); if (x > -24 && z > -48 && x < 86) continue; boolean al = r.nextBoolean(); for (int a1 = 0; a1 <= l; a1++) for (int b1 = 0; b1 <= w; b1++) { int cx = al ? x + a1 : x + b1, cz = al ? z + b1 : z + a1; if (cx > -24 && cz > -48 && cx < 86) continue; s.box(cx, 40, cz, cx, 110, cz, s.AIR); top.remove(P.pack(cx, 0, cz)); } }
            for (int i = 0; i < 130; i++) { int x = r.nextInt(240) - 120, z = r.nextInt(170) - 128; Integer y = top.get(P.pack(x, 0, z)); if (y == null) continue; int h = 4 + r.nextInt(3); for (int k = 0; k < h; k++) s.set(x, y + k, z, s.LOG); for (int a1 = -2; a1 <= 2; a1++) for (int b1 = -2; b1 <= 2; b1++) for (int k = h - 2; k <= h; k++) if (s.get(x + a1, y + k, z + b1) == s.AIR) s.set(x + a1, y + k, z + b1, s.LEAVES); }
        }
        if (System.getenv("TIME0") != null) s.time = Integer.parseInt(System.getenv("TIME0"));
        s.wild = AllTests.full(); s.recipes = AllTests.grids(s.wild); for (var y : s.wild.pack.ways) if (y.kind == Resolver.Kind.SMELT) for (String i : y.in.get(0).any()) s.ovens.putIfAbsent(i, y.out);
        for (var g : s.recipes) { String o = g.out(); }
        Config c = AllTests.cfg(); c.night = System.getenv("NIGHT") == null ? "work" : System.getenv("NIGHT"); c.oreSearch = "ask"; s.start(c); s.brain.recipes = s.wild; FakeCannon f = new FakeCannon(s); s.brain.cannon = f;
        Path B = Path.of("/mnt/user-data/uploads/Games/Minecraft Factory Bot"); for (Path p : Files.list(B.resolve("schematics")).toList()) f.files.put(p.getFileName().toString().replace(".nbt", ""), Files.readAllBytes(p));
        s.brain.stations.load(B.resolve("modules/modules.json")); s.brain.plan.load(System.getenv("PLAN") == null ? B.resolve("plan.json") : Path.of(System.getenv("PLAN")));
        boolean loud = a.length > 2; int[] t = {0}; boolean[] dump = {false}; Set<String> where2 = new HashSet<>(); int[] dumps = {0}; s.brain.logger = l -> { if (l.startsWith("stuck: ") && where2.add((int) s.x / 3 + "," + (int) s.y + "," + (int) s.z / 3)) dump[0] = true; if (loud || l.contains("broke:")) System.out.println(t[0] + "    " + l); };
        s.brain.link = new Link() { public void state(com.google.gson.JsonObject q) {} public void event(com.google.gson.JsonObject q) {} public void result(com.google.gson.JsonObject q) {} public void chests(com.google.gson.JsonObject q) {} public void question(com.google.gson.JsonObject q) {} public List<String> orders() { return List.of(); } public String answer() { return null; } public void diary(String q) { System.out.println(t[0] + "  " + q); } };
        String[] stone = {""}; s.clicked = (cell, id) -> { if (cell.contains("generator") && !id.isEmpty()) stone[0] = id; };
        Map<String, List<Resolver.Way>> by = new HashMap<>(); for (var y : s.wild.pack.ways) if (y.kind == Resolver.Kind.STATION && y.chain.isEmpty()) by.computeIfAbsent(y.station, k -> new ArrayList<>()).add(y);
        for (var y : s.wild.pack.ways) if (y.kind == Resolver.Kind.CRAFT && y.grid != null && y.in.size() == 1 && (y.in.get(0).n() == 9 || y.in.get(0).n() == 4)) by.computeIfAbsent("PACK", k -> new ArrayList<>()).add(y);
        s.machine = () -> { if (s.game % 100 != 0) return; for (var q : new ArrayList<>(s.brain.stations.built)) machine(s, q, by, stone[0], r); };
        s.brain.order(Orders.fromChat("plan start"));
        Map<String, Integer> prof = new HashMap<>(); float[] hp = {20}; ArrayDeque<String> ring = new ArrayDeque<>();
        String[] kinds = {"minecraft:cow", "minecraft:pig", "minecraft:sheep", "minecraft:chicken"}; String last = "";
        for (t[0] = 0; t[0] < ticks; t[0]++) {
            if (t[0] % 400 == 0) s.mobs.removeIf(m -> Math.hypot(m.x - s.x, m.z - s.z) > 130);
            if (t[0] % 400 == 0 && s.mobs.stream().filter(m -> m.item.isEmpty() && !m.type.matches(".*(zombie|creeper|spider)")).count() < 16) { double an = r.nextDouble() * 7, d = 30 + r.nextInt(25); s.mob(kinds[r.nextInt(4)], s.x + Math.cos(an) * d, ground(s.x + Math.cos(an) * d, s.z + Math.sin(an) * d), s.z + Math.sin(an) * d); }
            if (t[0] % 300 == 0) { long h = s.dayTime(); boolean dark = h > 13000 && h < 23000; long bad = s.mobs.stream().filter(m -> m.type.matches(".*(zombie|creeper|spider)")).count();
                if (!dark && h > 300 && h < 12000) s.mobs.removeIf(m -> m.type.endsWith("zombie") || h > 5000 && m.type.endsWith("creeper"));
                if (dark && bad < 7) { double an = r.nextDouble() * 7, d = 26 + r.nextInt(30); AllTests.monster(s, new String[] {"minecraft:zombie", "minecraft:zombie", "minecraft:spider", "minecraft:creeper"}[r.nextInt(4)], s.x + Math.cos(an) * d, ground(s.x + Math.cos(an) * d, s.z + Math.sin(an) * d), s.z + Math.sin(an) * d); } }
            s.time = 1000 + s.time % 24000 < 12000 ? s.time : s.time; s.step(); { List<Task> q = s.brain.tasks(); String k = ""; for (int i = 0; i < Math.min(3, q.size()); i++) k += (i > 0 ? " < " : "") + q.get(i).name + (i == 0 && q.get(0).name.equals("gather") ? (q.get(0).note.contains("tunnel") ? " T" : q.get(0).note.contains("down") ? " D" : "") : ""); prof.merge(k, 1, Integer::sum); }
            if (t[0] % (loud ? 400 : 6000) == 0) System.out.println(t[0] + "    [" + (int) s.x + " " + (int) s.y + " " + (int) s.z + " hp " + (int) s.health + " food " + s.food + "] " + s.brain.status().substring(0, Math.min(150, s.brain.status().length())) + (loud ? " W " + s.brain.bag.weapon().id + " A " + s.armor() + " KNOWN iron " + s.seen("iron_ore") : ""));
            if (t[0] % 24000 == 23999) { StringBuilder u = new StringBuilder("        time:"); prof.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(9).forEach(e -> u.append("  ").append(e.getValue() / 20).append("s ").append(e.getKey()).append(";")); System.out.println(u); prof.clear(); }
            if (System.getenv("TRACE") != null) { String[] w = System.getenv("TRACE").split("-"); if (t[0] >= Integer.parseInt(w[0]) && t[0] < Integer.parseInt(w[1])) if (t[0] >= Integer.parseInt(w[0]) && t[0] < Integer.parseInt(w[1]) && t[0] % 40 == 0) { StringBuilder u = new StringBuilder("   up:"); for (int k = 0; k < 7; k++) { int ax = (int) Math.floor(s.x), ay = (int) Math.floor(s.y) + k, az = (int) Math.floor(s.z); u.append(" ").append(s.cells.info(s.get(ax, ay, az)).id.replace("minecraft:", "")).append("/").append(s.brain.mem.known(ax, ay, az) ? s.brain.mem.info(ax, ay, az).id.replace("minecraft:", "") : "?"); } System.out.println(u); } if (t[0] >= Integer.parseInt(w[0]) && t[0] < Integer.parseInt(w[1])) System.out.printf("%d T %.2f %.2f %.2f yaw %.0f menu %s jump " + s.out.jump + " sneak " + s.out.sneak + " fwd " + s.out.fwd + " bump " + s.bump + " nav %s %d/%d %s | %s%n", t[0], s.x, s.y, s.z, s.yaw, s.menu == null ? "-" : s.menu.kind, s.brain.nav.state, s.brain.nav.at, s.brain.nav.path.size(), s.brain.nav.at < s.brain.nav.path.size() ? s.brain.nav.path.get(s.brain.nav.at) : "", s.brain.status().substring(0, Math.min(50, s.brain.status().length()))); }
            if (dump[0]) { dump[0] = false; dump(s); }
            ring.add(String.format("%.2f %.2f %.2f g%b J%b S%b F%b B%b yaw %.0f %s nav %s %s %s", s.x, s.y, s.z, s.ground, s.out.jump, s.out.sneak, s.out.fwd, s.out.back, s.yaw, s.brain.survival.doing, s.brain.nav.state, s.brain.nav.path.isEmpty() ? "" : s.brain.nav.path.get(Math.min(s.brain.nav.at, s.brain.nav.path.size() - 1)), s.brain.tasks().isEmpty() ? "" : s.brain.tasks().get(0).name)); if (ring.size() > 70) ring.poll();
            if (hp[0] - s.health > 3.5 && s.last.equals("no mob")) { int q = 0; for (String z : ring) if (q++ % 2 == 0) System.out.println("   fall " + z); }
            if (hp[0] - s.health > 3.5 && s.last.equals("no mob")) System.out.println(t[0] + "    FELL " + (hp[0] - s.health) + " at " + (int) s.x + " " + (int) s.y + " " + (int) s.z + " " + s.brain.survival.doing + " | " + s.brain.status());
            hp[0] = s.health;
            if (s.dead) { System.out.println(t[0] + "    DIED by " + s.last + " at " + (int) s.x + " " + (int) s.y + " " + (int) s.z + " food " + s.food + " air " + s.air() + " doing " + s.brain.status()); break; }
        }
        System.out.println("finished " + s.brain.plan.finished + "\nowned " + s.brain.owned(true));
        System.exit(0);
    }
}
