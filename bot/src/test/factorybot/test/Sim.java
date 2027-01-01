package factorybot.test;

import factorybot.core.*;
import java.util.*;

/** Small stand-in for the game: blocks, vanilla-like walking physics, digging, placing, chests, crafting, simple mobs. */
final class Sim implements WorldEye, Avatar {
    final Cells cells = new Cells();
    final Map<String, Integer> ids = new HashMap<>();
    final Map<Long, Integer> blocks = new HashMap<>();
    int BARREL, CTERM;
    int groundTop = 63; // stone up to here unless told otherwise
    int AIR, STONE, DIRT, GRASS, LOG, LEAVES, IRON, COAL, WATER, LAVA, CHEST, TABLE, FURNACE, SLAB, DOOR, DOOR_OPEN, GLASS, STRIPPED, CASING, ANDESITE, SCTABLE, CANNON, LADDER, SAPLING, PLANKS, COBBLE, TORCH, BED, WHEAT, FARMLAND, OBSIDIAN;
    boolean flat = true;

    int POWDER; double x = 0.5, y = 64, z = 0.5, vx, vy, vz;
    float yaw, pitch, health = 20;
    int food = 20, air = 300, armor, sel;
    boolean ground = true, bump, dead, using, sleeping, sneak, sprint;
    double charge = 20, fall;
    int attacker = -1, attackerT;
    long time = 1000, game;
    final ItemView[] inv = new ItemView[41];
    MenuView menu;
    final Map<Long, ItemView[]> boxes = new HashMap<>();
    ItemView[] open; ItemView[] grid; ItemView carried = ItemView.EMPTY;
    long openPos;
    final List<Mob> mobs = new ArrayList<>();
    int nextId = 1;
    double dig; long digAt = Long.MIN_VALUE;
    int useT;
    final Head head = new Head(new Random(5));
    final Out out = new Out();
    Brain brain;
    FakeCannon fake;
    Recipes wild;
    final Random rnd = new Random(7);
    List<Recipes.Grid> recipes = new ArrayList<>();
    double mineDist; int delay, leavesDug, startT; long lastBreak = -1; final List<Integer> gaps = new ArrayList<>(); final List<String> gapLog = new ArrayList<>();
    int mineN; int dug, placed, itemsLost;
    double maxHeadSpeed;
    final java.util.List<float[]> gaze = new java.util.ArrayList<>();
    long poolNanos, worstPool, brainNanos, maxNanos; int ticks;
    int cookT; static long seed = 11;
    float minHealth = 20;

    static final class Mob { double power = 8; int id, hp = 20, cd, fuse, hurt; double x, y, z, kx, kz; String type; String item = ""; int count; boolean dead, draw, trident; int age, delay = 10; double wx, wz, vx, vy, vz; final ArrayDeque<double[]> hist = new ArrayDeque<>(); double[] old(long t) { if (LAG == 0) return new double[] {t, x, y, z, fuse}; if (hist.isEmpty() || hist.peekLast()[0] != t) hist.add(new double[] {t, x, y, z, fuse}); while (hist.size() > LAG + 1) hist.poll(); return hist.peek(); } }
    /** Ticks by which what I see of others is old, as in a real game. */
    static final int LAG = Integer.getInteger("LAG", 0);

    int reg(String s, int f, double h, double hard, String tool, boolean need) { int i = cells.register(new Cells.Info(s, f, (float) h, (float) hard, tool, need)); ids.put(s, i); return i; }

    Sim() {
        int F = Cells.FULL | Cells.OPAQUE;
        AIR = reg("minecraft:air", Cells.AIR | Cells.REPLACEABLE, 0, 0, "", false);
        STONE = reg("minecraft:stone", F, 1, 1.5, "pickaxe", true);
        COBBLE = reg("minecraft:cobblestone", F, 1, 2, "pickaxe", true);
        DIRT = reg("minecraft:dirt", F, 1, 0.5, "shovel", false);
        GRASS = reg("minecraft:grass_block", F, 1, 0.6, "shovel", false);
        LOG = reg("minecraft:oak_log[axis=y]", F | Cells.LOG, 1, 2, "axe", false);
        LEAVES = reg("minecraft:oak_leaves", Cells.FULL | Cells.SEMI | Cells.LEAVES, 1, 0.2, "hoe", false);
        IRON = reg("minecraft:iron_ore", F | Cells.ORE, 1, 3, "pickaxe", true);
        COAL = reg("minecraft:coal_ore", F | Cells.ORE, 1, 3, "pickaxe", true);
        for (String q : new String[] {"minecraft:stonecutter", "minecraft:smithing_table", "chipped:mason_table"}) reg(q, F | Cells.INTERACT, 1, 2, "axe", false);
        reg("minecraft:peony", 0, 0, 0, "", false);
        PORTAL = reg("minecraft:nether_portal", Cells.PORTAL, 0, 100, "", false);
        reg("farmersdelight:cutting_board", Cells.PARTIAL | Cells.INTERACT, 0.07, 1, "axe", false);
        POWDER = reg("minecraft:powder_snow", Cells.HURT | Cells.OPAQUE, 0, 0.25, "", false);
        WATER = reg("minecraft:water", Cells.WATER | Cells.REPLACEABLE, 0, 100, "", false);
        LAVA = reg("minecraft:lava", Cells.LAVA | Cells.LIGHT | Cells.REPLACEABLE, 0, 100, "", false);
        CHEST = reg("minecraft:chest[facing=north,type=single]", Cells.PARTIAL | Cells.CONTAINER | Cells.INTERACT, 0.875, 2.5, "axe", false);
        BARREL = reg("minecraft:barrel", F | Cells.CONTAINER | Cells.INTERACT, 1, 2.5, "axe", false);
        reg("toms_storage:inventory_connector", Cells.FULL, 1, 2, "", false);
        CTERM = reg("toms_storage:crafting_terminal[facing=north]", Cells.PARTIAL | Cells.CONTAINER | Cells.INTERACT, 1, 2, "", false);
        TABLE = reg("minecraft:crafting_table", F | Cells.WORKBENCH | Cells.INTERACT, 1, 2.5, "axe", false);
        FURNACE = reg("minecraft:furnace", F | Cells.FURNACE | Cells.INTERACT, 1, 3.5, "pickaxe", true);
        SLAB = reg("minecraft:stone_slab[type=bottom]", Cells.PARTIAL, 0.5, 2, "pickaxe", true);
        DOOR = reg("minecraft:oak_door[open=false]", Cells.PARTIAL | Cells.DOOR | Cells.INTERACT, 1, 3, "axe", false);
        DOOR_OPEN = reg("minecraft:oak_door[open=true]", Cells.PARTIAL | Cells.DOOR | Cells.INTERACT, 1, 3, "axe", false);
        GLASS = reg("minecraft:glass", Cells.FULL, 1, 0.3, "", false);
        PLANKS = reg("minecraft:oak_planks", F, 1, 2, "axe", false);
        LADDER = reg("minecraft:ladder[facing=north]", Cells.CLIMB | Cells.PARTIAL, 0, 0.4, "axe", false);
        SAPLING = reg("minecraft:oak_sapling[stage=0]", 0, 0, 0, "", false);
        STRIPPED = reg("minecraft:stripped_oak_log[axis=y]", F | Cells.LOG, 1, 2, "axe", false);
        CASING = reg("create:andesite_casing", F, 1, 2, "axe", false);
        ANDESITE = reg("minecraft:andesite", F, 1, 1.5, "pickaxe", true);
        TORCH = reg("minecraft:torch", Cells.LIGHT, 0, 0, "", false);
        BED = reg("minecraft:red_bed[part=foot]", Cells.PARTIAL | Cells.BED | Cells.INTERACT, 0.5625, 0.2, "", false);
        WHEAT = reg("minecraft:wheat[age=7]", Cells.CROP | Cells.RIPE, 0, 0, "", false);
        ids.put("minecraft:white_bed", BED); ids.put("minecraft:oak_door", DOOR);
        FARMLAND = reg("minecraft:farmland", Cells.PARTIAL, 0.9375, 0.6, "shovel", false);
        SCTABLE = reg("create:schematic_table", Cells.PARTIAL | Cells.INTERACT | Cells.MACHINE, 1, 1, "", false);
        CANNON = reg("create:schematicannon", Cells.PARTIAL | Cells.INTERACT | Cells.MACHINE, 1, 1, "pickaxe", true);
        OBSIDIAN = reg("minecraft:obsidian", F, 1, 50, "pickaxe", true);
        Arrays.fill(inv, ItemView.EMPTY);
    }
    void start(Config c) {
        java.util.concurrent.Executor now = r -> { long t = System.nanoTime(); r.run(); t = System.nanoTime() - t; poolNanos += t; worstPool = Math.max(worstPool, t); };
        brain = new Brain(this, this, cells, c, now, now, new Random(seed));
        brain.enter(null, "sim", "minecraft:overworld");
        head.sync(yaw, pitch);
    }

    // --- blocks
    int get(int x, int y, int z) { Integer b = blocks.get(P.pack(x, y, z)); return b != null ? b : y < groundTop ? STONE : y == groundTop ? GRASS : AIR; }
    final Set<Long> torches = new HashSet<>();
    /** Sand and gravel as in the game: two ticks after its support is gone it lets go, falls, and breaks on anything that is no room for a block. */
    final Map<Long, Long> slip = new HashMap<>(); final List<double[]> sand = new ArrayList<>(); int sandBroke;
    private boolean room(int x, int y, int z) { int b = get(x, y, z); return b == AIR || b == WATER || b == LAVA || cells.info(b).is(Cells.REPLACEABLE); }
    void slide() {
        for (long p : new ArrayList<>(slip.keySet())) if (slip.get(p) <= game) {
            slip.remove(p); int a = P.x(p), b = P.y(p), c = P.z(p), k = get(a, b, c);
            if (!cells.info(k).is(Cells.GRAVITY) || !room(a, b - 1, c)) continue;
            set(a, b, c, AIR); sand.add(new double[] {a, b, c, 0, k});
        }
        for (double[] s : new ArrayList<>(sand)) {
            s[3] = (s[3] - 0.04) * 0.98; double to = s[1] + s[3]; int a = (int) s[0], c = (int) s[2], f = P.floor(to);
            if (in(a, f, c).height > 0) { to = f + 1; int at = f + 1; sand.remove(s); if (room(a, at, c)) set(a, at, c, (int) s[4]); else { sandBroke++; drop(a, at, c, cells.info((int) s[4]).id, 1); } }
            s[1] = to;
        }
    }
    void set(int x, int y, int z, int b) { long p = P.pack(x, y, z); blocks.put(p, b); if (cells.info(b).height <= 0) { int up = blocks.getOrDefault(P.pack(x, y + 1, z), AIR); if (cells.info(up).is(Cells.GRAVITY)) slip.putIfAbsent(P.pack(x, y + 1, z), game + 2); } if (b == TORCH) torches.add(p); else if (!torches.isEmpty()) torches.remove(p); }
    void box(int x0, int y0, int z0, int x1, int y1, int z1, int b) { for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) set(x, y, z, b); }
    Cells.Info in(int x, int y, int z) { return cells.info(get(x, y, z)); }
    double top(int x, int y, int z) { int b = get(x, y, z); return b == DOOR_OPEN ? 0 : cells.info(b).height; }

    // --- machines that turn, land with an owner
    java.util.function.ToDoubleFunction<Long> spinner; java.util.function.ToIntFunction<Long> busier;
    public double spin(int x, int y, int z) { return spinner == null || !in(x, y, z).is(Cells.MACHINE) ? Double.NaN : spinner.applyAsDouble(P.pack(x, y, z)); }
    public int busy(int x, int y, int z) { return busier == null ? -1 : busier.applyAsInt(P.pack(x, y, z)); }
    final Map<Long, Integer> opens = new HashMap<>();
    /** Chunk x where a guarded strip begins: whatever is broken or placed at or past it comes back a moment later. */
    java.util.function.BiPredicate<Integer, Integer> guarded; final Map<Long, Integer> undo = new HashMap<>(); int touched;
    void guard() { for (var e : new HashMap<>(undo).entrySet()) { set(P.x(e.getKey()), P.y(e.getKey()), P.z(e.getKey()), e.getValue()); touched++; if (System.getenv("DBG") != null) System.out.println("undo " + P.str(e.getKey()) + " " + cells.info(e.getValue()).id + " t" + ticks); } undo.clear(); }
    // --- WorldEye
    boolean dark; // nothing lit below ground unless a torch is near
    public int blockAt(int x, int y, int z) { return get(x, y, z); }
    public int[] surface(int px, int pz) { if (Math.hypot(px - x, pz - z) > 128) return null; for (int h = groundTop + 40; h > groundTop - 60; h--) { Cells.Info i = in(px, h, pz); if (i.height > 0 || i.is(Cells.WATER | Cells.LAVA)) return new int[] {h, get(px, h, pz)}; } return null; }
    public int lightAt(int x, int y, int z) {
        if (!dark) return 15;
        for (int h = y; h < groundTop + 30; h++) if (cells.info(get(x, h, z)).is(Cells.OPAQUE)) {
            for (long p : torches) { int a = Math.abs(P.x(p) - x), b = Math.abs(P.y(p) - y), c = Math.abs(P.z(p) - z); if (a <= 5 && b <= 3 && c <= 5) return 14 - a - b - c; }
            return 0;
        }
        return 15;
    }
    public boolean shapeHit(int x, int y, int z, double ox, double oy, double oz, double dx, double dy, double dz) { return get(x, y, z) != DOOR_OPEN && get(x, y, z) != LADDER && hitBox(x, y, z, x + 1, y + Math.max(0.05, cells.info(get(x, y, z)).height), z + 1, ox, oy, oz, dx, dy, dz) != null; }
    static double[] hitBox(double x0, double y0, double z0, double x1, double y1, double z1, double ox, double oy, double oz, double dx, double dy, double dz) {
        double t0 = 0, t1 = 1e9; int face = -1;
        double[] o = {ox, oy, oz}, d = {dx, dy, dz}, lo = {x0, y0, z0}, hi = {x1, y1, z1};
        int[][] fs = {{4, 5}, {0, 1}, {2, 3}};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-9) { if (o[i] < lo[i] || o[i] > hi[i]) return null; continue; }
            double a = (lo[i] - o[i]) / d[i], b = (hi[i] - o[i]) / d[i];
            int f = fs[i][0];
            if (a > b) { double q = a; a = b; b = q; f = fs[i][1]; }
            if (a > t0) { t0 = a; face = f; }
            t1 = Math.min(t1, b);
            if (t0 > t1) return null;
        }
        return new double[] {t0, face};
    }
    public List<Sighting> entities(double range) {
        List<Sighting> l = new ArrayList<>();
        for (Mob m : mobs) {
            Sighting s = new Sighting();
            double[] was = m.old(game); s.id = m.id; s.type = m.type; s.x = was[1]; s.y = was[2]; s.z = was[3]; s.health = m.hp; s.moving = true;
            s.item = !m.item.isEmpty(); s.detail = m.item;
            if (m == ride) continue;
            if (m.type.equals("minecraft:boat")) { s.width = 1.375; s.height = 0.56; }
            if (s.item) { s.width = 0.25; s.height = 0.25; }
            if (s.type.equals("corpse:corpse")) { s.tame = true; s.height = 0.5; s.moving = false; }
            if (m.type.contains("wither_skeleton")) { s.height = 2.4; s.width = 0.7; s.pack = m.power > 10; s.armor = m.power > 10 ? 10 : 0; }
            s.hostile = m.type.matches("minecraft:(husk|drowned|zombie|creeper|skeleton|slime|spider|blaze|wither_skeleton)") || m.type.startsWith("mod:");
            s.animal = m.type.equals("minecraft:cow") || loot.containsKey(m.type) && !m.type.contains("creeper") && !m.type.contains("spider");
            if (s.animal) { s.height = 1.4; s.width = 0.9; }
            if (m.trident) try { Sighting.class.getField("thrower").setBoolean(s, true); } catch (ReflectiveOperationException e) { /* older core */ }
            s.swelling = was[4] > 0; try { Sighting.class.getField("drawing").setBoolean(s, m.draw); } catch (ReflectiveOperationException e) { /* older core */ }
            s.targetingMe = s.hostile && !(m.type.contains("spider") && (dayTime() < 13000 || dayTime() > 23000) && m.hp >= 16);
            l.add(s);
        }
        return l;
    }

    // --- Avatar
    public double x() { return x; } public double y() { return y; } public double z() { return z; }
    boolean swim; public boolean swimming() { return swim; }
    public double eyeY() { return y + (swim ? 0.4 : sneak ? 1.27 : 1.62); }
    public double vy() { return vy; }
    public float yaw() { return yaw; } public float pitch() { return pitch; }
    public boolean onGround() { return ground; } public boolean inWater() { return in(P.floor(x), P.floor(y + 0.2), P.floor(z)).is(Cells.WATER); }
    public boolean eyesInWater() { return in(P.floor(x), P.floor(eyeY()), P.floor(z)).is(Cells.WATER); }
    public boolean inLava() { return in(P.floor(x), P.floor(y + 0.1), P.floor(z)).is(Cells.LAVA); }
    public boolean onFire() { return false; } public boolean bumped() { return bump; } public boolean climbing() { return in(P.floor(x), P.floor(y), P.floor(z)).is(Cells.CLIMB); }
    public float health() { return health; } public float maxHealth() { return 20; }
    public int food() { return food; } public int air() { return air; } public int maxAir() { return 300; } public int armor() { if (!rich) return armor; int n = armor; for (int i = 36; i < 40 && i < inv.length; i++) { String d = inv[i].id; int v = d.endsWith("chestplate") ? 6 : d.endsWith("leggings") ? 5 : d.endsWith("helmet") || d.endsWith("boots") ? 2 : 0; n += v; } return n; }
    public boolean dead() { return dead; } public boolean sleeping() { return sleeping; } boolean rub; public boolean usingItem() { return using || rub; } public boolean riding() { return ride != null; } public float boatYaw() { return ride == null ? yaw : (float) rideYaw; }
    public float charge() { double as = Math.min(4, inv[sel].empty() ? 4 : inv[sel].attackSpeed); return (float) Math.min(1, charge / (20 / as)); }
    public double reach() { return 4.5; }
    public int selected() { return sel; }
    public List<ItemView> bag() { for (int i = 0; i < 41; i++) inv[i] = i < 41 ? copy(inv[i], i) : inv[i]; return Arrays.asList(inv); }
    static ItemView copy(ItemView a, int slot) {
        if (a.empty()) return ItemView.EMPTY;
        if (a.slot == slot) return a;
        ItemView b = new ItemView();
        b.slot = slot; b.count = a.count; b.max = a.max; b.damage = a.damage; b.maxDamage = a.maxDamage; b.id = a.id; b.nutrition = a.nutrition; b.saturation = a.saturation;
        b.riskyFood = a.riskyFood; b.kind = a.kind; b.attack = a.attack; b.attackSpeed = a.attackSpeed; b.building = a.building; b.isBlock = a.isBlock;
        return b;
    }
    static ItemView item(String id, int n) {
        ItemView i = new ItemView();
        i.id = id; i.count = n;
        switch (Names.path(id)) {
            case "stone_axe", "wooden_axe" -> { i.kind = "axe"; i.max = 1; i.maxDamage = 60; i.attack = 7; i.attackSpeed = 0.9; }
            case "stone_pickaxe", "iron_pickaxe", "wooden_pickaxe" -> { i.kind = "pickaxe"; i.max = 1; i.maxDamage = 200; i.attack = 3; i.attackSpeed = 1.2; }
            case "stone_hammer", "diamond_hammer" -> { i.kind = "hammer"; i.max = 1; i.maxDamage = 527; i.attack = 4; i.attackSpeed = 1; }
            case "iron_axe" -> { i.kind = "axe"; i.max = 1; i.maxDamage = 200; i.attack = 9; i.attackSpeed = 0.9; }
            case "stone_sword", "iron_sword" -> { i.kind = "sword"; i.max = 1; i.maxDamage = 200; i.attack = 6; i.attackSpeed = 1.6; }
            case "water_bucket", "lava_bucket" -> i.max = 1;
            case "shield" -> { i.kind = "shield"; i.max = 1; i.maxDamage = 300; }
            case "bread", "cooked_beef" -> { i.nutrition = 5; i.saturation = 6; }
            case "beef" -> { i.nutrition = 3; }
            case "sweet_berries" -> { i.nutrition = 2; }
            case "torch" -> { i.kind = "torch"; i.isBlock = true; }
            case "cobblestone", "dirt", "oak_planks" -> { i.building = true; i.isBlock = true; }
            case "gravel", "oak_door" -> i.isBlock = true;
            case "glass", "pointed_dripstone", "inventory_cable", "basic_inventory_hopper", "deployer", "mechanical_saw", "depot", "mechanical_press", "encased_chain_drive", "water_wheel", "barrel", "inventory_connector", "storage_terminal", "basin", "spout", "obsidian", "composter", "millstone", "cogwheel", "hand_crank", "stripped_oak_wood", "oak_wood", "netherrack", "smithing_table", "stonecutter", "mason_table", "stripped_oak_log", "andesite_casing", "stone", "andesite", "schematicannon", "schematic_table", "cutting_board", "crafting_table", "furnace", "chest", "oak_log", "oak_sapling" -> i.isBlock = true;
            default -> { String p = Names.path(id); for (String k : new String[] {"pickaxe", "axe", "shovel", "sword", "hoe"}) if (p.endsWith("_" + k)) { i.kind = k; i.max = 1; i.maxDamage = p.startsWith("diamond") ? 1500 : p.startsWith("iron") ? 250 : p.startsWith("stone") ? 130 : 60; i.attack = k.equals("sword") ? 6 : 3; i.attackSpeed = 1.4; break; } if (p.matches(".*_(helmet|chestplate|leggings|boots)")) { i.max = 1; i.maxDamage = 200; } if (p.startsWith("cooked_")) { i.nutrition = 7; i.saturation = 10; } if (p.endsWith("_ore") || p.endsWith("_planks") || p.endsWith("_log") || p.endsWith("_bed") || p.contains("andesite") && !p.contains("alloy")) i.isBlock = true; }
        }
        return i;
    }
    void give(String id, int n) { while (n > 0) { int k = Math.min(n, item(id, 1).max); add(item(id, k)); n -= k; } }
    boolean add(ItemView v) {
        for (int i = 0; i < 36; i++) if (!inv[i].empty() && inv[i].id.equals(v.id) && inv[i].count + v.count <= v.max) { inv[i].count += v.count; return true; }
        for (int i = 0; i < 36; i++) if (inv[i].empty()) { inv[i] = copy(v, i); return true; }
        return false;
    }
    int count(String id) { int n = 0; for (ItemView i : inv) if (i.id.equals(id)) n += i.count; return n; }

    /** Kinds that are no full block: their boxes inside the cell. */
    final Map<Long, Integer> eggs = new HashMap<>();
    final Map<Integer, double[][]> shapes = new HashMap<>();
    private double[] shapeBox(int cell, int a, int b, int c, double dx, double dy, double dz) {
        double[] best = null;
        for (double[] q : shapes.get(cell)) { double[] h = hitBox(a + q[0], b + q[1], c + q[2], a + q[3], b + q[4], c + q[5], x, eyeY(), z, dx, dy, dz); if (h != null && (best == null || h[0] < best[0])) best = h; }
        return best;
    }
    @Override public double[][] boxes(int bx, int by, int bz) {
        int cell = get(bx, by, bz); Cells.Info i = cells.info(cell);
        if (shapes.containsKey(cell)) { double[][] r = shapes.get(cell).clone(); for (int k = 0; k < r.length; k++) r[k] = new double[] {bx + r[k][0], by + r[k][1], bz + r[k][2], bx + r[k][3], by + r[k][4], bz + r[k][5]}; return r; }
        if (i.height <= 0 && !i.is(Cells.CROP | Cells.LIGHT)) return null;
        return new double[][] {{bx, by, bz, bx + 1, by + (i.height > 0 ? Math.min(1, i.height) : 0.9), bz + 1}};
    }
    @Override public Cross trace(double px, double py, double pz) { double l = Math.sqrt((px - x) * (px - x) + (py - eyeY()) * (py - eyeY()) + (pz - z) * (pz - z)); return cross((px - x) / l, (py - eyeY()) / l, (pz - z) / l); }
    public Cross cross() { double[] d = Vision.dir(yaw, pitch); return cross(d[0], d[1], d[2]); }
    private Cross cross(double d0, double d1, double d2) {
        double[] d = {d0, d1, d2};
        Cross[] r = {null}; double[] bt = {4.5};
        VoxelRay.cast(x, eyeY(), z, d[0], d[1], d[2], 4.5, (a, b, c, t) -> {
            Cells.Info i = in(a, b, c);
            if (i.is(Cells.PORTAL) && i.id.endsWith("nether_portal")) { // the sheet of it is in the way of the crosshair
                boolean ax = in(a + 1, b, c).is(Cells.PORTAL) || in(a - 1, b, c).is(Cells.PORTAL);
                double[] q = hitBox(ax ? a : a + 0.375, b, ax ? c + 0.375 : c, ax ? a + 1 : a + 0.625, b + 1, ax ? c + 0.625 : c + 1, x, eyeY(), z, d[0], d[1], d[2]);
                double tx = ax ? z - c : x - a; if (P.floor(x) == a && P.floor(eyeY()) == b && P.floor(z) == c && tx > 0.375 && tx < 0.625) q = new double[] {0, 1};
                if (q == null || q[0] > 4.5) return true;
                r[0] = new Cross(true, a, b, c, (int) q[1], 0); bt[0] = q[0]; return false;
            }
            if (i.height <= 0 && !shapes.containsKey(get(a, b, c)) && !i.is(Cells.CROP | Cells.LIGHT) && !i.id.contains("kelp") && !i.id.contains("peony") && !i.id.contains("sugar_cane") && !i.id.contains("short_grass") && !i.id.contains("snow") && !i.id.contains("berry") || i.is(Cells.LAVA)) return true;
            double[] h = shapes.containsKey(get(a, b, c)) ? shapeBox(get(a, b, c), a, b, c, d[0], d[1], d[2]) : hitBox(a, b, c, a + 1, b + (i.id.endsWith(":snow") ? Integer.parseInt(i.state.replaceAll("\\D", "")) / 8.0 : i.height > 0 ? i.height : 0.9), c + 1, x, eyeY(), z, d[0], d[1], d[2]);
            if (h == null || h[0] > 4.5) return true;
            r[0] = new Cross(true, a, b, c, (int) h[1], 0); bt[0] = h[0];
            return false;
        });
        for (Mob m : mobs) if (m.item.isEmpty() && m != ride) {
            double[] h = m.type.equals("minecraft:boat") ? hitBox(m.x - 0.69, m.y, m.z - 0.69, m.x + 0.69, m.y + 0.56, m.z + 0.69, x, eyeY(), z, d[0], d[1], d[2]) : hitBox(m.x - 0.3, m.y, m.z - 0.3, m.x + 0.3, m.y + (m.type.contains("cow") || loot.containsKey(m.type) ? 1.4 : 1.8), m.z + 0.3, x, eyeY(), z, d[0], d[1], d[2]);
            if (h != null && h[0] < Math.min(3, bt[0])) { bt[0] = h[0]; r[0] = new Cross(false, 0, 0, 0, 0, m.id); }
        }
        return r[0];
    }
    double speedOf(ItemView t, Cells.Info i) { return !t.empty() && (t.kind.equals(i.tool) || t.kind.equals("hammer") && i.tool.equals("pickaxe")) ? t.id.contains("diamond") ? 8 : t.id.contains("iron") ? 6 : t.id.contains("stone") ? 4 : 2 : 1; }
    int nined, spoilt;
    final Map<Long, Integer> tapped = new HashMap<>();
    int taps(int a, int b, int c) { return tapped.getOrDefault(P.pack(a, b, c), 0); }
    public double digTicks(int cell, int slot) {
        Cells.Info i = cells.info(cell);
        ItemView t = slot < 0 ? ItemView.EMPTY : inv[slot];
        if (i.hardness < 0) return 1e9;
        return Math.max(1, i.hardness * (!i.needsTool || harvests(cell, slot) ? 30 : 100) / speedOf(t, i));
    }
    java.util.function.LongPredicate unbreakable = p -> false;
    public double progress(int x, int y, int z) { return digAt != P.pack(x, y, z) || dig <= 0 ? 0 : dig / digTicks(get(x, y, z), sel); }
    public int cracks() { return digAt == Long.MIN_VALUE || dig <= 0 ? -1 : (int) (dig / digTicks(get(P.x(digAt), P.y(digAt), P.z(digAt)), sel) * 10); }
    public boolean harvests(int cell, int slot) { return !cells.info(cell).needsTool || slot >= 0 && (inv[slot].kind.equals(cells.info(cell).tool) || inv[slot].kind.equals("hammer") && cells.info(cell).tool.equals("pickaxe") && !cells.info(cell).id.contains("diamond")); }
    public boolean harvestsWith(int cell, String id) { return !cells.info(cell).needsTool || id.endsWith(cells.info(cell).tool) && !(cell == IRON && id.contains("wooden")); }
    public int attacker() { return attackerT > 0 ? attacker : -1; }
    public boolean blinded() { return false; }
    public boolean openSky() { for (int h = P.floor(eyeY()); h < groundTop + 40; h++) if (in(P.floor(x), h, P.floor(z)).is(Cells.OPAQUE)) return false; return true; }
    public void select(int h) { sel = h; }
    public long dayTime() { return time % 24000; } public long gameTime() { return game; }
    String dim = "minecraft:overworld"; int inPortal, PORTAL;
    /** Swap the world for a flat one of another kind, as a portal does. */
    final Map<String, Map<Long, Integer>> worlds = new HashMap<>();
    void cross(String to) { worlds.put(dim, new HashMap<>(blocks)); blocks.clear(); if (worlds.containsKey(to)) blocks.putAll(worlds.get(to)); dim = to; mobs.clear(); x = P.floor(x) + 0.5; z = P.floor(z) + 0.5; box(P.floor(x), P.floor(y), P.floor(z), P.floor(x), P.floor(y) + 2, P.floor(z), PORTAL); set(P.floor(x), P.floor(y) - 1, P.floor(z), OBSIDIAN); brain.enter(null, "sim", to); }
    public String dimension() { return dim; } public boolean hasSky() { return true; } public boolean raining() { return false; }

    // --- menus. Player slots come after the container's own slots: bag 9..35 then hotbar, as in the game.
    /** Chests here list their things like a storage terminal: no gaps, two free rows, and one row less as soon as a stack is out. */
    boolean rows;
    /**
     * Tom's crafting terminal as its classes do it: a list without gaps and `room` free rows, then the result, the nine squares and my bag. What touches the
     * store happens on the server and shows `termLag` ticks later; the squares keep what is in them when the screen closes and are filled up out of the store.
     */
    final Map<Long, ItemView[]> squares = new HashMap<>(); long term = Long.MIN_VALUE; int termLag = 3, termRoom = 54, termOpens, spilt; boolean termDeaf, termPlain;
    final ArrayDeque<Object[]> post = new ArrayDeque<>(); private boolean stale; private int netTick = -1, netMade;
    void later(Runnable r) { post.add(new Object[] {game + termLag, r}); }
    void postman() { while (!post.isEmpty() && (Long) post.peek()[0] <= game) ((Runnable) post.poll()[1]).run(); }
    private int listed() { int n = 0; for (ItemView i : open) if (!i.empty()) n++; return n; }
    private void close(ItemView[] a) { int n = 0; for (int i = 0; i < a.length; i++) if (!a[i].empty()) { ItemView v = a[i]; a[i] = ItemView.EMPTY; a[n] = copy(v, n); n++; } }
    /** Into the store; what does not fit is given back. */
    static ItemView push(ItemView[] a, ItemView v, int cap) {
        for (int i = 0; i < a.length && !v.empty(); i++) if (!a[i].empty() && a[i].id.equals(v.id) && a[i].count < a[i].max && v.max > 1) { int n = Math.min(v.count, a[i].max - a[i].count); a[i] = copy(with(a[i], a[i].count + n), i); v = with(v, v.count - n); }
        int used = 0; for (ItemView i : a) if (!i.empty()) used++;
        for (int i = 0; i < a.length && !v.empty() && used < cap; i++) if (a[i].empty()) { a[i] = copy(with(v, v.count), i); v = ItemView.EMPTY; }
        return v;
    }
    private void made() { // craft(): one of each off the squares, an empty one filled from the store
        for (int i = 0; i < 9; i++) if (!grid[i].empty()) { String id = grid[i].id; grid[i] = with(grid[i], grid[i].count - 1); if (grid[i].empty()) for (int k = open.length - 1; k >= 0; k--) if (open[k].id.equals(id) && !open[k].empty()) { grid[i] = copy(with(open[k], 1), i + 1); open[k] = with(open[k], open[k].count - 1); break; } }
        close(open);
    }
    int termCap = 200;
    private MenuView terminal() {
        MenuView m = new MenuView(); int n = listed(), free = Math.max(0, Math.min(termRoom, termCap - n));
        m.kind = "chest"; m.title = menu.title; m.carried = carried; m.terminal = true; m.own = n + free; if (!termPlain) m.grid = m.own;
        for (int i = 0; i < n; i++) m.slots.add(copy(open[i], i)); for (int i = 0; i < free; i++) m.slots.add(ItemView.EMPTY);
        m.slots.add(stale ? ItemView.EMPTY : copy(result(), m.own)); for (int i = 0; i < 9; i++) m.slots.add(copy(grid[i], m.own + 1 + i));
        for (int s = 0; s < 36; s++) { int inS = s < 27 ? s + 9 : s - 27; m.mine[inS] = m.own + 10 + s; m.slots.add(copy(inv[inS], m.own + 10 + s)); }
        menu.own = m.own; return m;
    }
    private void termClick(int slot, int button, Click type) {
        ItemView[] a = open, g = grid; int own = menu.own; MenuView at = menu; long here = term;
        if (termDeaf) return;
        if (slot < 0) { itemsLost += carried.count; carried = ItemView.EMPTY; return; }
        if (slot < own) { String id = slot < listed() ? a[slot].id : ""; int cnt = slot < listed() ? a[slot].count : 0; boolean had = !carried.empty();
            later(() -> { if (menu != at) return;
                if (type == Click.QUICK) { if (had || id.isEmpty()) return; for (int i = 0; i < a.length; i++) if (a[i].id.equals(id) && a[i].count == cnt) { if (add(with(a[i], a[i].count))) a[i] = ItemView.EMPTY; break; } }
                else if (!carried.empty()) carried = push(a, carried, termCap); // whatever was under the mouse
                else if (!had) for (int i = 0; i < a.length; i++) if (a[i].id.equals(id) && !a[i].empty()) { int take = Math.min(cnt, a[i].count); carried = with(a[i], take); a[i] = with(a[i], a[i].count - take); break; }
                close(a); });
            return; }
        int s = slot - own;
        if (s == 0) {
            if (stale || result().empty()) return;
            if (type == Click.QUICK) { later(() -> { if (menu != at) return; int n = 0; ItemView f = result(); while (true) { ItemView r = result(); if (r.empty() || !r.id.equals(f.id) || n + r.count > r.max) break; int place = 0; for (int i = 0; i < 36; i++) place += inv[i].empty() ? r.max : inv[i].id.equals(r.id) && r.max > 1 ? r.max - inv[i].count : 0; if (place < r.count) { spilt += r.count - place; if (place == 0) break; } n += r.count; tuck(r); made(); } }); return; }
            ItemView r = result(); if (!carried.empty() && (!carried.id.equals(r.id) || carried.count + r.count > r.max)) return;
            carried = with(r, r.count + (carried.empty() ? 0 : carried.count)); stale = true; later(() -> { stale = false; if (menu == at) made(); else { ItemView[] o = open, q = grid; open = a; grid = g; made(); open = o; grid = q; } }); return;
        }
        ItemView v = s < 10 ? g[s - 1] : inv[bagAt(s)];
        if (type == Click.QUICK) { later(() -> { ItemView w = s < 10 ? g[s - 1] : inv[bagAt(s)]; if (w.empty()) return; w = push(a, w, termCap); if (s < 10) g[s - 1] = copy(w, s); else inv[bagAt(s)] = copy(w, bagAt(s)); close(a); }); return; }
        ItemView c = carried, set = v;
        if (button == 1) { if (c.empty()) return; if (v.empty()) { set = with(c, 1); carried = with(c, c.count - 1); } else if (v.id.equals(c.id) && v.count < v.max) { set = with(v, v.count + 1); carried = with(c, c.count - 1); } else if (!v.id.equals(c.id)) { set = with(c, c.count); carried = with(v, v.count); swapped++; } }
        else if (c.empty()) { carried = with(v, v.count); set = ItemView.EMPTY; }
        else if (v.empty()) { set = with(c, c.count); carried = ItemView.EMPTY; }
        else if (v.id.equals(c.id) && v.max > 1) { int n = Math.min(c.count, v.max - v.count); set = with(v, v.count + n); carried = with(c, c.count - n); }
        else { set = with(c, c.count); carried = with(v, v.count); swapped++; }
        if (s < 10) g[s - 1] = copy(set, s); else inv[bagAt(s)] = copy(set, bagAt(s));
    }
    int swapped;
    private static int bagAt(int s) { return s < 37 ? s - 1 : s - 37; }
    private void tuck(ItemView r) { int n = r.count; for (int i = 0; i < 36 && n > 0; i++) if (!inv[i].empty() && inv[i].id.equals(r.id) && r.max > 1) { int k = Math.min(n, r.max - inv[i].count); inv[i] = with(inv[i], inv[i].count + k); n -= k; } for (int i = 35; i >= 0 && n > 0; i--) if (inv[i].empty()) { inv[i] = copy(with(r, n), i); n = 0; } }
    @Override public boolean clearGrid() {
        if (term == Long.MIN_VALUE || menu == null || termPlain) return false; if (termDeaf) return true;
        ItemView[] a = open, g = grid; later(() -> { for (int i = 0; i < 9; i++) { ItemView w = push(a, g[i], termCap); g[i] = ItemView.EMPTY; if (!w.empty()) { if (!add(w)) spilt += w.count; } } close(a); });
        return true;
    }
    private void rows() {
        if (!rows || menu == null || !menu.kind.equals("chest") || open == null) return;
        int n = 0; for (int i = 0; i < open.length; i++) if (!open[i].empty()) { ItemView v = open[i]; open[i] = ItemView.EMPTY; open[n] = copy(v, n); n++; }
        menu.own = Math.min(open.length, n + 2);
    }
    public MenuView menu() {
        if (menu == null) return null;
        if (term != Long.MIN_VALUE) return terminal();
        rows(); MenuView m = new MenuView();
        m.kind = menu.kind; m.own = menu.own; m.title = menu.title; m.carried = carried; m.terminal = rows && menu.kind.equals("chest"); m.pack = inPack && open == worn; if (m.pack && tankCap > 0) m.tanks.add(new MenuView.Tank(tankMb > 0 ? tankOf : "", tankMb, tankCap, 3)); if (m.pack) m.deep = deep; if (m.pack && cutter) { m.cutIn = 900; m.cutOut = 901; m.cutItem = cutItem; m.cutResult = cutResult(); }
        for (int i = 0; i < m.own; i++) m.slots.add(copy(raw(i), i));
        for (int s = 0; s < 36; s++) { int inS = s < 27 ? s + 9 : s - 27; m.mine[inS] = m.own + s; m.slots.add(copy(inv[inS], m.own + s)); }
        if (m.pack && crafter) { m.grid = m.slots.size(); m.at = new int[10]; ItemView[] g = grid; grid = nine; m.slots.add(copy(result(), m.grid)); grid = g; for (int i = 0; i < 9; i++) m.slots.add(copy(nine[i], m.grid + 1 + i)); }
        return m;
    }
    /** The crafting table in the backpack; its squares fill up out of the backpack and then out of my bag. */
    boolean crafter; final ItemView[] nine = new ItemView[9]; { Arrays.fill(nine, ItemView.EMPTY); }
    private ItemView nineOut() { ItemView[] g = grid; grid = nine; ItemView r = result(); grid = g; return r; }
    private void nineUsed() { for (int i = 0; i < 9; i++) if (!nine[i].empty()) { String id = nine[i].id; nine[i] = with(nine[i], nine[i].count - 1); if (nine[i].empty()) for (ItemView[] a : new ItemView[][] {worn, inv}) { if (!nine[i].empty()) break; for (int k = 0; k < Math.min(a.length, a == inv ? 36 : 999); k++) if (!a[k].empty() && a[k].id.equals(id)) { nine[i] = with(a[k], 1); a[k] = with(a[k], a[k].count - 1); break; } } } }
    private void nineClick(int s, int button, Click type) {
        if (s == 0) {
            ItemView r = nineOut(); if (r.empty()) return;
            if (type == Click.QUICK) { int n = 0; String id = r.id; while (!r.empty() && r.id.equals(id) && n + r.count <= r.max && add(r)) { n += r.count; nineUsed(); r = nineOut(); } return; }
            if (!carried.empty() && (!carried.id.equals(r.id) || carried.count + r.count > r.max)) return;
            carried = with(r, r.count + (carried.empty() ? 0 : carried.count)); nineUsed(); return;
        }
        ItemView v = nine[s - 1], c = carried;
        if (type == Click.QUICK) { if (!v.empty() && toPack(v)) nine[s - 1] = ItemView.EMPTY; return; }
        if (button == 1) { if (c.empty()) return; if (v.empty()) nine[s - 1] = with(c, 1); else if (v.id.equals(c.id) && v.count < v.max) nine[s - 1] = with(v, v.count + 1); else return; carried = with(c, c.count - 1); return; }
        if (c.empty()) { carried = v; nine[s - 1] = ItemView.EMPTY; } else if (v.empty()) { nine[s - 1] = c; carried = ItemView.EMPTY; } else if (v.id.equals(c.id)) { int n = Math.min(c.count, v.max - v.count); nine[s - 1] = with(v, v.count + n); carried = with(c, c.count - n); } else { nine[s - 1] = c; carried = v; swapped++; }
    }
    ItemView raw(int i) { return grid != null ? i == 0 ? result() : i <= grid.length ? grid[i - 1] : ItemView.EMPTY : open[i]; }
    int sinv(int slot) { int s = slot - menu.own; return s < 27 ? s + 9 : s - 27; }
    /** Until then the server answers nothing. */ long hangs; int lost; public boolean silent() { return game < hangs; }
    void openMenu(String kind, int own) { menu = new MenuView(); menu.kind = kind; menu.own = own; menu.title = kind; }
    public void openInventory() { openMenu("inventory", 9); grid = new ItemView[4]; Arrays.fill(grid, ItemView.EMPTY); }
    int deep = 1; /** The backpack picks up what lies about. */ boolean swallow;
    /** The stonecutter in the backpack; cutInto: what comes out goes back into the backpack, and the slot fills itself. */
    boolean cutter, cutInto; ItemView cutItem = ItemView.EMPTY; String cutTo = "";
    private ItemView cutResult() { var y = cutItem.empty() || cutTo.isEmpty() ? null : bench("minecraft:stonecutter", cutItem.id, null, null, cutTo); return y == null ? ItemView.EMPTY : item(cutTo, (int) y.makes); }
    private boolean toPack(ItemView v) { for (int i = 0; i < worn.length; i++) if (worn[i].id.equals(v.id) && !worn[i].empty() && worn[i].count + v.count <= worn[i].max * deep) { worn[i] = copy(with(worn[i], worn[i].count + v.count), i); return true; } for (int i = 0; i < worn.length; i++) if (worn[i].empty()) { worn[i] = copy(v, i); return true; } return false; }
    private void cutClick(int slot, Click type) {
        if (slot == 900) { if (type == Click.QUICK) { if (!cutItem.empty() && toPack(cutItem)) cutItem = ItemView.EMPTY; } else if (carried.empty()) { carried = cutItem; cutItem = ItemView.EMPTY; } else if (cutItem.empty()) { cutItem = carried; carried = ItemView.EMPTY; } else { ItemView t = carried; carried = cutItem; cutItem = t; } return; }
        for (int n = 0; n < 64; n++) { ItemView r = cutResult(); if (r.empty() || !(cutInto ? toPack(r) : add(r))) break; String id = cutItem.id; cutItem = with(cutItem, cutItem.count - 1); if (cutItem.empty() && cutInto) for (int i = 0; i < worn.length; i++) if (worn[i].id.equals(id) && !worn[i].empty()) { int k = Math.min(64, worn[i].count); cutItem = with(worn[i], k); worn[i] = with(worn[i], worn[i].count - k); break; } }
    }
    private boolean join(int slot, ItemView v) { for (int i = 0; i < worn.length; i++) if (!worn[i].empty() && worn[i].id.equals(v.id) && worn[i].count + v.count <= worn[i].max * deep) { worn[i] = copy(with(worn[i], worn[i].count + v.count), i); inv[sinv(slot)] = ItemView.EMPTY; return true; } return false; }
    ItemView[] worn; int packs; private boolean inPack;
    /** The tank in the backpack, as the mod does it: one bucket on the mouse, filled if it can be, else emptied. */
    String tankOf = "lava"; int tankMb, tankCap, tankClicks;
    public void tank(int i) {
        if (menu == null || !inPack || i != 3 || carried.count != 1) return;
        tankClicks++;
        if (carried.id.equals("minecraft:bucket") && tankMb >= 1000) { tankMb -= 1000; carried = item("minecraft:" + tankOf + "_bucket", 1); }
        else if (carried.id.matches("minecraft:(lava|water)_bucket") && tankCap - tankMb >= 1000 && (tankMb == 0 || carried.id.equals("minecraft:" + tankOf + "_bucket"))) { tankOf = carried.id.contains("lava") ? "lava" : "water"; tankMb += 1000; carried = item("minecraft:bucket", 1); }
    }
    public boolean hasPack() { return worn != null; }
    public void openPack() { if (worn == null || menu != null) return; packs++; open = worn; openMenu("chest", worn.length); inPack = true; }
    public void closeMenu() {
        if (menu == null) return;
        if (term != Long.MIN_VALUE) { while (!post.isEmpty()) ((Runnable) post.poll()[1]).run(); grid = null; term = Long.MIN_VALUE; }
        if (grid != null) for (ItemView g : grid) if (!g.empty() && !add(g)) itemsLost += g.count;
        if (!carried.empty() && !add(carried)) itemsLost += carried.count;
        carried = ItemView.EMPTY; menu = null; grid = null; open = null;
    }
    /** A recipe the bot's file does not know: eight blackstone make a furnace of their own. */
    boolean odd;
    ItemView result() {
        if (odd && grid != null && grid.length == 9) { int n = 0; for (int i = 0; i < 9; i++) if (i != 4 && grid[i].id.equals("minecraft:blackstone") && !grid[i].empty()) n++; if (n == 8 && grid[4].empty()) return item("quark:blackstone_furnace", 1); }
        int side = grid.length == 4 ? 2 : 3;
        { ItemView a = null, c = null; int n = 0; for (ItemView g : grid) if (!g.empty()) { n++; if (a == null) a = g; else c = g; } if (n == 2 && a.maxDamage > 0 && a.id.equals(c.id)) { ItemView r = item(a.id, 1); r.damage = Math.max(0, r.maxDamage - (a.left() + c.left() + r.maxDamage / 20)); return r; } }
        for (Recipes.Grid g : recipes) {
            boolean ok = true;
            for (int gy = 0; gy < 3 && ok; gy++) for (int gx = 0; gx < 3 && ok; gx++) {
                List<String> want = gx < g.w() && gy < g.h() ? g.slots().get(gy * g.w() + gx) : List.of();
                ItemView have = gx < side && gy < side ? grid[gy * side + gx] : ItemView.EMPTY;
                ok = want.isEmpty() ? have.empty() : !have.empty() && want.contains(have.id);
            }
            if (ok) return item(g.out(), g.count());
        }
        return ItemView.EMPTY;
    }
    void put(int slot, ItemView v) { if (slot >= menu.own) inv[sinv(slot)] = copy(v, sinv(slot)); else if (grid != null) { if (slot > 0) grid[slot - 1] = copy(v, slot); } else open[slot] = copy(v, slot); }
    static ItemView with(ItemView v, int n) { if (v.empty()) return ItemView.EMPTY; int o = v.slot; v.slot = -8; ItemView c = copy(v, -7); v.slot = o; c.count = n; return n <= 0 ? ItemView.EMPTY : c; }
    String chosen = ""; int chipSlot = -1;
    private Resolver.Way bench(String station, String a, String b, String c, String out) { if (wild == null || wild.pack == null) return null; for (var y : wild.pack.ways) if (y.kind == Resolver.Kind.BENCH && y.station.equals(station) && (out == null || y.out.equals(out)) && y.in.get(0).any().contains(a) && (b == null || y.in.get(1).any().contains(b) && y.in.get(2).any().contains(c))) return y; return null; }
    public boolean cut(String result) { if (menu != null && inPack && cutter) { if (cutItem.empty() || bench("minecraft:stonecutter", cutItem.id, null, null, result) == null) return false; cutTo = result; return true; } if (menu == null || !menu.kind.equals("stonecutter") || open[0].empty() || bench("minecraft:stonecutter", open[0].id, null, null, result) == null) return false; chosen = result; benchResult(); return true; }
    public boolean chisel(String result) { if (menu == null || !menu.kind.equals("chipped") || chipSlot < 0 || inv[chipSlot].empty()) return false; for (var g : wild.book.chipped()) if (g.contains(inv[chipSlot].id) && g.contains(result)) { inv[chipSlot] = copy(item(result, inv[chipSlot].count), chipSlot); chipSlot = -1; return true; } return false; }
    private void benchResult() {
        if (menu == null || open == null) return;
        if (menu.kind.equals("stonecutter")) { var y = open[0].empty() || chosen.isEmpty() ? null : bench("minecraft:stonecutter", open[0].id, null, null, chosen); open[1] = y == null ? ItemView.EMPTY : copy(item(chosen, (int) y.makes), 1); }
        if (menu.kind.equals("smithing")) { var y = open[0].empty() || open[1].empty() || open[2].empty() ? null : bench("minecraft:smithing_table", open[1].id, open[2].id, open[0].id, null); open[3] = y == null ? ItemView.EMPTY : copy(item(y.out, 1), 3); }
    }
    @Override public boolean spread(List<Integer> slots) {
        if (menu == null || grid == null || carried.empty() || carried.count < slots.size()) return false;
        if (term != Long.MIN_VALUE) { int o = menu.own; slots = slots.stream().map(q -> q - o).toList(); }
        int each = carried.count / slots.size(), left = carried.count;
        for (int s : slots) { ItemView g = grid[s - 1]; if (!g.empty() && !g.id.equals(carried.id)) continue; int n = Math.min(each, carried.max - g.count); grid[s - 1] = copy(with(carried, g.count + n), s); left -= n; }
        carried = with(carried, left); benchResult();
        return true;
    }
    ItemView emitItem = ItemView.EMPTY; int emitCount = 1; boolean emitLess; public int[] emitter() { return menu != null && menu.kind.equals("emitter") ? new int[] {emitCount, emitLess ? 1 : 0} : null; } public boolean setEmitter(int n, boolean l) { emitCount = n; emitLess = l; return true; }
    public void click(int slot, int button, Click type) {
        if (menu != null && menu.kind.equals("chipped")) { chipSlot = slot >= 0 ? sinv(slot) : -1; return; }
        if (menu != null && term != Long.MIN_VALUE) { termClick(slot, button, type); return; }
        if (menu != null && menu.kind.equals("emitter") && slot == 0) { emitItem = open[0] = carried.empty() ? ItemView.EMPTY : copy(with(carried, 1), 0); return; }
        benchResult();
        if (menu != null && type == Click.QUICK && (menu.kind.equals("stonecutter") && slot == 1 || menu.kind.equals("smithing") && slot == 3)) {
            while (!open[slot].empty() && add(with(open[slot], open[slot].count))) { for (int i = 0; i < slot; i++) open[i] = with(open[i], open[i].count - 1); benchResult(); }
            return;
        }
        click0(slot, button, type); benchResult();
    }
    private void click0(int slot, int button, Click type) {
        if (inPack && cutter && menu != null && (slot == 900 || slot == 901)) { cutClick(slot, type); return; }
        if (inPack && crafter && menu != null && open == worn && slot >= menu.own + 36) { nineClick(slot - menu.own - 36, button, type); return; }
        if (menu == null) throw new IllegalStateException("click with no menu");
        if (slot == -999) { itemsLost += carried.count; carried = ItemView.EMPTY; return; }
        ItemView v = slot >= menu.own ? inv[sinv(slot)] : raw(slot);
        if (grid != null && slot == 0) {
            if (v.empty()) return;
            while (true) { ItemView r = result(); if (r.empty() || !r.id.equals(v.id) || !add(r)) break; for (int i = 0; i < grid.length; i++) if (!grid[i].empty()) grid[i] = with(grid[i], grid[i].count - 1); if (type != Click.QUICK) break; }
            return;
        }
        if (type == Click.THROW && button == 0 && slot >= menu.own && !v.empty()) { // one, forward: onto a millstone if we look at one
            Cross q0 = cross(); String one = v.id; inv[sinv(slot)] = with(v, v.count - 1);
            if (q0 != null && q0.block() && cells.info(get(q0.x(), q0.y(), q0.z())).id.equals("create:millstone") && Math.hypot(q0.x() + 0.5 - x, q0.z() + 0.5 - z) < 1.6) milled.merge(one, 1, Integer::sum); else { double q = Math.toRadians(yaw), pt = Math.toRadians(pitch); Mob m = mob("item", x, y + 1.32, z); m.vx = -Math.sin(q) * Math.cos(pt) * 0.3; m.vz = Math.cos(q) * Math.cos(pt) * 0.3; m.vy = 0.1 - Math.sin(pt) * 0.3; m.delay = 40; m.item = one; m.count = 1; }
            return;
        }
        if (type == Click.THROW) { if (slot >= menu.own && !v.empty()) { double q = Math.toRadians(yaw), pt = Math.toRadians(pitch); Mob m = mob("item", x, y + 1.32, z); m.vx = -Math.sin(q) * Math.cos(pt) * 0.3; m.vz = Math.cos(q) * Math.cos(pt) * 0.3; m.vy = 0.1 - Math.sin(pt) * 0.3; m.delay = 40; m.item = v.id; m.count = v.count; tossed += v.count; inv[sinv(slot)] = ItemView.EMPTY; } return; }
        if (type == Click.QUICK) {
            if (v.empty()) return;
            if (menu.kind.equals("inventory") && slot >= 5 && slot <= 8) { int a = 36 + 8 - slot; if (!inv[a].empty() && add(inv[a])) inv[a] = ItemView.EMPTY; return; }
            if (menu.kind.equals("inventory")) { int a = v.id.endsWith("_boots") ? 36 : v.id.endsWith("_leggings") ? 37 : v.id.endsWith("_chestplate") ? 38 : v.id.endsWith("_helmet") ? 39 : -1; if (a > 0 && inv[a].empty()) { inv[a] = copy(v, a); inv[sinv(slot)] = ItemView.EMPTY; return; } int from = sinv(slot); for (int q = from < 9 ? 9 : 0; q < (from < 9 ? 36 : 9); q++) if (inv[q].empty()) { inv[q] = copy(v, q); inv[from] = ItemView.EMPTY; break; } return; }
            if (slot < menu.own && v.count > v.max) { if (add(with(v, v.max))) put(slot, with(v, v.count - v.max)); }
            else if (slot < menu.own) { if (add(with(v, v.count))) put(slot, ItemView.EMPTY); }
            else if (open == worn && worn != null && deep > 1 && v.max > 1 && join(slot, v)) { }
            else if (open != null && menu.kind.equals("cannon")) { int to = v.id.equals("create:schematic") ? 0 : v.id.equals("minecraft:gunpowder") ? 4 : -1; if (to >= 0 && open[to].empty()) { open[to] = copy(v, to); inv[sinv(slot)] = ItemView.EMPTY; } }
            else if (open != null && menu.kind.equals("table")) { if (v.id.equals("create:empty_schematic") && open[0].empty()) { open[0] = copy(v, 0); inv[sinv(slot)] = ItemView.EMPTY; } }
            else if (open != null) for (int i = 0; i < open.length; i++) if (open[i].empty()) { open[i] = copy(v, i); inv[sinv(slot)] = ItemView.EMPTY; break; }
            return;
        }
        if (button == 1) {
            if (carried.empty() || noParts) return;
            if (v.empty()) { put(slot, with(carried, 1)); carried = with(carried, carried.count - 1); }
            else if (v.id.equals(carried.id) && v.count < v.max) { put(slot, with(v, v.count + 1)); carried = with(carried, carried.count - 1); }
            else if (!v.id.equals(carried.id)) { ItemView c = with(carried, carried.count); carried = with(v, v.count); put(slot, c); } // as in the game: the two change places
            return;
        }
        if (rows && open != null && slot < menu.own && menu.kind.equals("chest") && !carried.empty()) { for (int i = 0; i < open.length; i++) if (open[i].empty()) { open[i] = copy(with(carried, carried.count), i); carried = ItemView.EMPTY; break; } return; }
        if (carried.empty()) { carried = with(v, v.count); put(slot, ItemView.EMPTY); }
        else if (v.empty()) { put(slot, with(carried, carried.count)); carried = ItemView.EMPTY; }
        else if (v.id.equals(carried.id)) { int n = Math.min(carried.count, v.max - v.count); put(slot, with(v, v.count + n)); carried = with(carried, carried.count - n); }
        else { ItemView c = with(carried, carried.count); carried = with(v, v.count); put(slot, c); }
    }
    public void swap(int ms, int hot) { int s = sinv(ms); ItemView a = inv[s]; inv[s] = copy(inv[hot], s); inv[hot] = copy(a, hot); }

    // --- running
    void run(int n) { for (int i = 0; i < n && !dead; i++) step(); }
    /** Runs until the bot stops working or the limit. */
    /** Known blocks with this in the name, and the nearest of them. */
    String seen(String k) { int n = 0; double bd = 1e9; long w = 0; for (var e : brain.mem.notable.long2IntEntrySet()) if (brain.mem.cells().info(e.getIntValue()).id.contains(k)) { n++; double d = Math.hypot(Math.hypot(P.x(e.getLongKey()) - x, P.y(e.getLongKey()) - y), P.z(e.getLongKey()) - z); if (d < bd) { bd = d; w = e.getLongKey(); } } return n + (n > 0 ? " nearest " + P.str(w) : ""); }
    int block(String id) { if (id.equals("create:hand_crank") || id.equals("create:cogwheel")) return ids.containsKey(id) ? ids.get(id) : reg(id, Cells.PARTIAL | Cells.MACHINE, id.contains("crank") ? 0.8 : 1, 1, "axe", false);  return ids.containsKey(id) ? ids.get(id) : reg(id, Cells.FULL | Cells.OPAQUE | (id.contains("_wood") || id.contains("_log") ? Cells.LOG : 0), 1, 1.5, id.contains("wood") || id.contains("log") ? "axe" : "pickaxe", false); }
    final Random luck = new Random(5);
    /** What turns is laid along the way I look, as in the game. */ int logsLaid; boolean looked; int laidWays, crooked = -1;
    Map<String, Integer> milled = new HashMap<>(); int cranked;
    int composter(int lv) { return ids.computeIfAbsent("minecraft:composter[level=" + lv + "]", k -> cells.register(new Cells.Info(k, Cells.PARTIAL | Cells.INTERACT, 1, 0.6f, "axe", false))); }
    boolean finish(int max) { for (int i = 0; i < max && !dead; i++) { step(); if (brain.run == Brain.Run.STOPPED || !brain.hasWork()) return true; } return false; }
    void step() {
        postman();
        if (get(P.floor(x), P.floor(y + 0.1), P.floor(z)) == PORTAL) { if (inPortal >= 0 && ++inPortal > 80) { cross(dim.equals("minecraft:overworld") ? "minecraft:the_nether" : "minecraft:overworld"); inPortal = -1; } } else inPortal = 0;
        long t0 = System.nanoTime(), pool0 = poolNanos;
        brain.perceive(90, 70, 160);
        brain.listen(null);
        out.clear();
        brain.act(out);
        long dt = System.nanoTime() - t0 - (poolNanos - pool0);
        brainNanos += dt; ticks++;
        if (ticks > 200) maxNanos = Math.max(maxNanos, dt);
        if (out.look) head.aim(out.yaw, out.pitch, out.urgent, out.precise, out.follow, out.planned);
        double py = yaw;
        for (int i = 0; i < 3; i++) head.step(0.05 / 3);
        yaw = (float) head.yaw; pitch = (float) head.pitch;
        maxHeadSpeed = Math.max(maxHeadSpeed, Math.abs(Head.wrap(yaw - py)));
        gaze.add(new float[] {(float) (gaze.isEmpty() ? yaw : gaze.get(gaze.size() - 1)[0] + Head.wrap(yaw - py)), pitch, out.attackHold ? 1 : 0, out.fwd ? 1 : 0});
        if (menu != null) out.clear();
        hands();
        if (!slip.isEmpty() || !sand.isEmpty()) slide();
        move(); gateways();
        mobs();
        if (fake != null) fake.step();
        if (game % 4 == 0) guard();
        if (flows && game % 5 == 0) flow();
        if (hotFlows > 0 && game % hotFlows == 0) hotFlow();
        game++; time++;
        charge++;
        if (attackerT > 0) attackerT--;
        if (eyesInWater()) { if (--air < 0 && game % 20 == 0) hurt(2, -1); } else air = Math.min(300, air + 4);
        if (inLava() && game % 10 == 0) hurt(armor >= 15 ? 2 : 4, -1);
        if (sleeping && time % 24000 < 12500) sleeping = false;
        if (sleeping) time += 200;
        cookAll();
        if (machine != null) machine.run();
        minHealth = Math.min(minHealth, health);
    }
    Runnable machine;
    static final Map<String, String> COOK = Map.of("minecraft:raw_iron", "minecraft:iron_ingot", "minecraft:cobblestone", "minecraft:stone", "minecraft:stone", "minecraft:smooth_stone", "minecraft:oak_log", "minecraft:charcoal", "minecraft:sand", "minecraft:glass", "minecraft:raw_copper", "minecraft:copper_ingot");
    final Map<Long, double[]> heat = new HashMap<>(); // burn left, progress
    int blast; final Map<String, Integer> cookFor = new HashMap<>();
    void cookAll() {
        for (var e : boxes.entrySet()) {
            int oven = get(P.x(e.getKey()), P.y(e.getKey()), P.z(e.getKey())); if (oven != FURNACE && (blast == 0 || oven != blast)) continue; int quick = oven == FURNACE ? 1 : 2;
            ItemView[] o = e.getValue(); double[] h = heat.computeIfAbsent(e.getKey(), k -> new double[2]);
            String out = o[0].empty() ? null : ovens.getOrDefault(o[0].id, COOK.get(o[0].id));
            boolean can = out != null && (o[2].empty() || o[2].id.equals(out) && o[2].count < 64);
            if (h[0] > 0) h[0]--;
            if (!can) { h[1] = 0; continue; }
            if (h[0] <= 0) { double b = burnTicks(o[1].id); if (o[1].empty() || b <= 0) { h[1] = 0; continue; } h[0] = b / quick; o[1] = with(o[1], o[1].count - 1); }
            if (++h[1] >= cookFor.getOrDefault(o[0].id, 200) / quick) { h[1] = 0; o[0] = with(o[0], o[0].count - 1); o[2] = o[2].empty() ? item(out, 1) : with(o[2], o[2].count + 1); }
        }
    }
    static double burnTicks(String id) { String p = Names.path(id); return p.equals("coal") || p.equals("charcoal") ? 1600 : p.endsWith("_log") || p.endsWith("_planks") ? 300 : p.equals("stick") ? 100 : 0; }
    void cook() {
        if (!open[0].empty() && open[0].id.equals("minecraft:raw_iron") && (!open[1].empty() || cookT > 0)) {
            if (cookT <= 0) { cookT = 1600; open[1] = with(open[1], open[1].count - 1); }
            cookT--;
            if (cookT % 200 == 0) { open[0] = with(open[0], open[0].count - 1); open[2] = open[2].empty() ? item("minecraft:iron_ingot", 1) : with(open[2], open[2].count + 1); }
        }
    }
    String last = ""; int guardT, blocked;
    void hurt(float d, int by) { if (by >= 0 && game < safeTill) return; if (by >= 0 && guardT >= 5) for (Mob m : mobs) if (m.id == by) { double w = Math.toDegrees(Math.atan2(-(m.x - x), m.z - z)); if (Math.abs(Head.wrap(w - yaw)) < 88) { blocked++; return; } } if (by >= 0) safeTill = game + 10; { float ar = armor(); health -= d * (1 - Math.max(ar / 5, ar - d / 2) / 25f); } last = by < 0 ? "no mob" : mobs.stream().filter(m -> m.id == by).map(m -> m.type).findFirst().orElse("?") + " for " + d; if (by >= 0) { attacker = by; attackerT = 100; } if (health <= 0) dead = true; }
    void drop(int bx, int by, int bz, String id, int n) { Mob m = new Mob(); m.id = nextId++; m.type = "minecraft:item"; m.item = id; m.count = n; m.x = bx + 0.5; m.y = by + 0.2; m.z = bz + 0.5; mobs.add(m); }
    void hands() {
        Cross c = cross();
        // attack
        if (out.attackTap && guardT == 0 && c != null && !c.block()) for (Mob m : new ArrayList<>(mobs)) if (m.id == c.entity() && m.hurt <= 0) {
            double as = charge();
            m.hp -= (inv[sel].empty() ? 1 : inv[sel].attack) * (0.2 + as * as * 0.8) * (as > 0.9 && !ground && vy < 0 && !sprint && !inWater() ? 1.5 : 1); m.hurt = 10; charge = 0;
            double l = Math.hypot(m.x - x, m.z - z); m.kx = (m.x - x) / l * 0.4; m.kz = (m.z - z) / l * 0.4;
            if (m.hp <= 0 && m.type.equals("minecraft:boat")) { m.dead = true; drop(P.floor(m.x), P.floor(m.y) + 1, P.floor(m.z), "minecraft:oak_boat", 1); } else if (m.hp <= 0 && loot.containsKey(m.type)) { m.dead = true; for (String lo : loot.get(m.type)) drop(P.floor(m.x), P.floor(m.y), P.floor(m.z), lo, 2); } else if (m.hp <= 0) { m.dead = true; if (m.type.contains("cow")) drop(P.floor(m.x), P.floor(m.y), P.floor(m.z), "minecraft:beef", 2); }
        }
        if (out.attackHold && c != null && c.block() && !unbreakable.test(P.pack(c.x(), c.y(), c.z()))) {
            long p = P.pack(c.x(), c.y(), c.z());
            if (p != digAt) { digAt = p; dig = 0; }
            // vanilla: five ticks of rest after each broken block
            boolean first = false;
            if (delay > 0) { delay--; dig = 0; } else { first = dig == 0; dig += (eyesInWater() ? 0.2 : 1) * (ground ? 1 : 0.2); }
            if (first && lastBreak >= 0) { gaps.add((int) (game - lastBreak)); gapLog.add(game + ": " + (game - lastBreak) + " " + cells.info(get(c.x(), c.y(), c.z())).id + " " + P.str(p)); lastBreak = -1; }
            int cell = get(c.x(), c.y(), c.z());
            if (dig > 0 && dig >= digTicks(cell, sel)) {
                Cells.Info i = cells.info(cell);
                boolean harvest = harvests(cell, sel);
                if (guarded != null && guarded.test(c.x(), c.z())) undo.put(p, cell);
                { String broken = cells.info(get(c.x(), c.y(), c.z())).id;                 set(c.x(), c.y(), c.z(), broken.contains("kelp") || !flows && flood(c.x(), c.y(), c.z()) ? WATER : AIR); if (flows) opened.add(p); if (broken.endsWith("obsidian") && get(c.x(), c.y() - 1, c.z()) == LAVA) for (int lx = -6; lx <= 6; lx++) for (int lz = -6; lz <= 6; lz++) for (int ly = 0; ly <= 2; ly++) if (get(c.x() + lx, c.y() + ly, c.z() + lz) == WATER) set(c.x(), c.y() - 1, c.z(), OBSIDIAN); }
                dug++;
                if (inv[sel].kind.equals("hammer")) {
                    // the eight round it, square to the way I look
                    double[] look = Vision.dir(yaw, pitch); double ax = Math.abs(look[0]), ay = Math.abs(look[1]), az = Math.abs(look[2]);
                    boolean flat = ay > ax && ay > az; boolean alongX = !flat && ax > az;
                    for (int p1 = -1; p1 <= 1; p1++) for (int p2 = -1; p2 <= 1; p2++) if (p1 != 0 || p2 != 0) {
                        int hx = c.x() + (flat ? p1 : alongX ? 0 : p1), hy = c.y() + (flat ? 0 : p2), hz = c.z() + (flat ? p2 : alongX ? p1 : 0), hc = get(hx, hy, hz); Cells.Info hi = cells.info(hc);
                        if (hi.height <= 0 || hi.hardness < 0 || !hi.tool.equals("pickaxe")) continue;
                        set(hx, hy, hz, AIR); nined++;
                        if (hi.is(Cells.CONTAINER | Cells.MACHINE)) spoilt++;
                        if (harvests(hc, sel)) drop(hx, hy, hz, drops.containsKey(hc) ? drops.get(hc) : hc == STONE ? "minecraft:cobblestone" : hc == IRON ? "minecraft:raw_iron" : hc == COAL ? "minecraft:coal" : hi.id, 1); else spoilt++;
                    }
                }
                delay = 5; lastBreak = game;
                if (cell == LEAVES) leavesDug++;
                if (cell == LOG || cell == STONE || cell == IRON) { mineDist += Math.hypot(Math.max(0, Math.abs(c.x() + 0.5 - x) - 0.5), Math.max(0, Math.abs(c.z() + 0.5 - z) - 0.5)); mineN++; }
                dig = 0;
                if (!inv[sel].empty() && inv[sel].maxDamage > 0 && ++inv[sel].damage >= inv[sel].maxDamage) inv[sel] = ItemView.EMPTY;
                String d = cell == BED ? "minecraft:white_bed" : drops.containsKey(cell) ? drops.get(cell) : cell == STONE ? "minecraft:cobblestone" : cell == GRASS ? "minecraft:dirt" : cell == IRON ? "minecraft:raw_iron" : cell == COAL ? "minecraft:coal" : cell == LEAVES || cell == GLASS ? "" : i.id;
                if (harvest && !d.isEmpty()) drop(c.x(), c.y(), c.z(), d, 1);
                if (cell == WHEAT) drop(c.x(), c.y(), c.z(), "minecraft:wheat_seeds", 2);
                for (Mob m : mobs) if (!m.item.isEmpty()) m.age = 0;
            }
        } else { digAt = Long.MIN_VALUE; dig = 0; }
        // use
        // as in Create: the paper takes the piece out of the off hand for as long as it is rubbed, and gives it back when let go too soon
        if (out.useHold && menu == null && inv[sel].id.endsWith("sand_paper") && inv.length > 40 && (polish > 0 || inv[40].id.equals("create:rose_quartz"))) { if (polish == 0) inv[40] = with(inv[40], inv[40].count - 1); rub = true; if (++polish >= 32) { polish = 0; rub = false; if (inv[sel].maxDamage > 0) { ItemView w = copy(inv[sel], sel); w.damage++; inv[sel] = w.damage >= w.maxDamage ? ItemView.EMPTY : w; } add(item("create:polished_rose_quartz", 1)); } } else if (polish > 0) { polish = 0; rub = false; add(item("create:rose_quartz", 1)); }
        boolean arm = out.useHold && inv[40] != null && inv[40].kind.equals("shield") && !(inv[sel].nutrition > 0 && food < 20); guardT = arm ? guardT + 1 : 0;
        using = out.useHold && inv[sel].nutrition > 0 && food < 20;
        if (using) { if (++useT >= 32) { useT = 0; food = Math.min(20, food + inv[sel].nutrition); inv[sel] = with(inv[sel], inv[sel].count - 1); } } else useT = 0;
        if (food >= 18 && health < 20 && game % 60 == 0) health = Math.min(20, health + 1);
        if (line > 0) { if (!inv[sel].id.equals("minecraft:fishing_rod")) line = 0; else if (line == 1 && ++lineT > 12) { line = 2; lineT = 0; lineBite = 80 + shots.nextInt(300); } else if (line == 2 && ++lineT > lineBite) { line = 3; lineT = 0; } else if (line == 3 && ++lineT > 30) { line = 2; lineT = 0; } }
        if (out.useTap && c != null && !c.block() && inv[sel].id.equals("create:empty_blaze_burner")) for (Mob m : mobs) if (m.id == c.entity() && m.type.equals("minecraft:blaze") && !m.dead) { inv[sel] = with(inv[sel], inv[sel].count - 1); give("create:blaze_burner", 1); m.dead = true; m.hp = 0; return; }
        if (out.useTap && ride == null && c != null && !c.block()) for (Mob m : mobs) if (m.id == c.entity() && m.type.equals("minecraft:boat")) { ride = m; rideYaw = yaw; rideTurn = rideX = rideZ = 0; return; }
        if (out.useTap && inv[sel].id.endsWith("_boat")) {
            double[] d = Vision.dir(yaw, pitch); double[] at = {Double.NaN, 0, 0};
            VoxelRay.cast(x, eyeY(), z, d[0], d[1], d[2], 4.5, (a, b, q, t) -> { if (get(a, b, q) == WATER || in(a, b, q).height > 0) { at[0] = x + d[0] * t; at[1] = get(a, b, q) == WATER ? b + 0.5 : b + 1; at[2] = z + d[2] * t; return false; } return true; });
            if (!Double.isNaN(at[0]) && floatable(at[0], at[1], at[2])) { mob("minecraft:boat", at[0], at[1], at[2]).hp = 5; inv[sel] = with(inv[sel], inv[sel].count - 1); boats++; }
            return;
        }
        if (out.useTap && silent()) { lost++; return; }
        if (out.useTap && inv[sel].id.equals("minecraft:egg") && (c == null || !c.block() || !in(c.x(), c.y(), c.z()).is(Cells.INTERACT))) {
            inv[sel] = with(inv[sel], inv[sel].count - 1); double[] v = Vision.dir(yaw, pitch); VoxelRay.cast(x, eyeY(), z, v[0], v[1], v[2], 5, (ax, ay, az, q) -> { if (in(ax, ay, az).height > 0) return false; eggs.merge(P.pack(ax, ay, az), 1, Integer::sum); return true; }); return;
        }
        if (out.useTap && inv[sel].id.equals("minecraft:fishing_rod")) {
            if (line > 0) { if (line == 3) { add(item("minecraft:cod", 1)); caught++; } line = 0; }
            else { double[] d = Vision.dir(yaw, pitch); boolean[] hit = {false}; VoxelRay.cast(x, eyeY(), z, d[0], d[1], d[2], 9, (a, b, q, t) -> { if (get(a, b, q) == WATER) { hit[0] = true; return false; } return in(a, b, q).height <= 0; }); line = 1; lineT = hit[0] ? 0 : -9999; }
            return;
        }
        if (out.useTap && inv[sel].id.equals("minecraft:bucket")) {
            double[] d = Vision.dir(yaw, pitch); boolean[] hit = {false}, hot = {false};
            VoxelRay.cast(x, eyeY(), z, d[0], d[1], d[2], 4.5, (a, b, q, t) -> { Cells.Info i = in(a, b, q); if (get(a, b, q) == LAVA) { hot[0] = true; set(a, b, q, AIR); return false; } if (get(a, b, q) == WATER) { hit[0] = true; return false; } return i.height <= 0; });
            if (hot[0]) { inv[sel] = copy(item("minecraft:lava_bucket", 1), sel); return; }
            if (hit[0]) { if (inv[sel].count > 1) { inv[sel] = with(inv[sel], inv[sel].count - 1); give("minecraft:water_bucket", 1); } else inv[sel] = copy(item("minecraft:water_bucket", 1), sel); return; }
        }
        if (out.useTap && inv[sel].id.equals("minecraft:water_bucket") && c != null && c.block()) {
            int[] f = FACE[c.face()];
            if (!drinks(c) && in(c.x() + f[0], c.y() + f[1], c.z() + f[2]).is(Cells.REPLACEABLE)) { set(c.x() + f[0], c.y() + f[1], c.z() + f[2], WATER); for (int lx = -5; lx <= 5; lx++) for (int lz = -5; lz <= 5; lz++) if (get(c.x() + f[0] + lx, c.y() + f[1] - 1, c.z() + f[2] + lz) == LAVA) set(c.x() + f[0] + lx, c.y() + f[1] - 1, c.z() + f[2] + lz, OBSIDIAN); inv[sel] = copy(item("minecraft:bucket", 1), sel); return; }
        }
        if (out.useTap && inv[sel].id.equals("minecraft:lava_bucket") && c != null && c.block() && !drinks(c)) { int[] f = FACE[c.face()]; if (in(c.x() + f[0], c.y() + f[1], c.z() + f[2]).is(Cells.REPLACEABLE)) { set(c.x() + f[0], c.y() + f[1], c.z() + f[2], LAVA); inv[sel] = copy(item("minecraft:bucket", 1), sel); return; } }
        if (out.useTap && c != null && !c.block()) for (Mob m : mobs) if (m.id == c.entity() && m.type.equals("corpse:corpse")) { open = grave; openMenu("container", 54); return; }
        if (out.useTap && c != null && c.block()) tapped.merge(P.pack(c.x(), c.y(), c.z()), 1, Integer::sum);
        if (out.useTap && c != null && c.block()) {
            if (in(c.x(), c.y(), c.z()).id.equals("minecraft:sweet_berry_bush") && in(c.x(), c.y(), c.z()).is(Cells.RIPE)) { set(c.x(), c.y(), c.z(), bush(false)); drop(c.x(), c.y(), c.z(), "minecraft:sweet_berries", 3); return; }
            if (inv[sel].id.equals("minecraft:flint_and_steel") && get(c.x(), c.y(), c.z()) == OBSIDIAN && c.face() == 1) { for (int ox = -1; ox <= 0; ox++) if (get(c.x() + ox, c.y(), c.z()) == OBSIDIAN && get(c.x() + ox + 1, c.y(), c.z()) == OBSIDIAN && get(c.x() + ox, c.y() + 4, c.z()) == OBSIDIAN && get(c.x() + ox + 1, c.y() + 4, c.z()) == OBSIDIAN && get(c.x() + ox - 1, c.y() + 2, c.z()) == OBSIDIAN && get(c.x() + ox + 2, c.y() + 2, c.z()) == OBSIDIAN) box(c.x() + ox, c.y() + 1, c.z(), c.x() + ox + 1, c.y() + 3, c.z(), PORTAL); return; }
            int cell = get(c.x(), c.y(), c.z());
            if (at != null) { String ci = cells.info(cell).id; at.hit(ci, inv[sel].empty() ? "" : inv[sel].id, P.pack(c.x(), c.y(), c.z())); if (ci.contains("crafter") || ci.contains("button")) return; }
            if (clicked != null) { String ci = cells.info(cell).id; clicked.accept(ci, inv[sel].empty() ? "" : inv[sel].id); if ((ci.endsWith("item_drain") || ci.endsWith("create:basin")) && (inv[sel].id.equals("minecraft:water_bucket") || inv[sel].id.equals("minecraft:lava_bucket"))) { inv[sel] = copy(item("minecraft:bucket", 1), sel); return; } if (ci.contains("crafter") && !inv[sel].empty()) { inv[sel] = with(inv[sel], inv[sel].count - 1); return; } }
            if (cells.info(cell).id.equals("create:hand_crank")) { if (cells.info(get(c.x(), c.y() - 1, c.z())).id.equals("create:cogwheel")) cranked += 6; return; }
            if (cells.info(cell).id.equals("create:millstone") && inv[sel].empty()) {
                Map<String, Integer> l = milled; milled = new HashMap<>();
                for (var e : l.entrySet()) for (int i = 0; i < e.getValue(); i++) { String o = e.getKey(); if (cranked >= 60) { cranked -= 60; for (var y0 : wild.pack.ways) if (y0.kind == Resolver.Kind.HANDMILL && y0.in.get(0).any().contains(o)) { o = y0.out; break; } } add(item(o, 1)); }
                return;
            }
            if (cells.info(cell).id.equals("minecraft:composter")) {
                int lv = Integer.parseInt(cells.info(cell).state.replaceAll("\\D", ""));
                if (lv >= 7) { set(c.x(), c.y(), c.z(), composter(0)); drop(c.x(), c.y() + 1, c.z(), "minecraft:bone_meal", 1); }
                else if (inv[sel].id.matches(".*(kelp|cane|seeds|sapling|wheat)")) { inv[sel] = with(inv[sel], inv[sel].count - 1); if (luck.nextInt(10) < 4) set(c.x(), c.y(), c.z(), composter(lv + 1 == 7 ? 8 : lv + 1)); }
                return;
            }
            if (inv[sel].kind.equals("hoe") && (cell == GRASS || cell == DIRT) && in(c.x(), c.y() + 1, c.z()).is(Cells.AIR) && c.face() != 0) { set(c.x(), c.y(), c.z(), FARMLAND); return; }
            if (cell == LOG && inv[sel].kind.equals("axe")) { set(c.x(), c.y(), c.z(), STRIPPED); return; }
            if (cells.info(cell).id.equals("farmersdelight:cutting_board")) {
                if (onBoard.isEmpty()) { onBoard = inv[sel].id; inv[sel] = with(inv[sel], inv[sel].count - 1); }
                else if (inv[sel].id.contains("knife") && onBoard.equals("minecraft:cornflower")) { onBoard = ""; Mob m = mob("item", c.x() + 0.5, c.y() + 0.2, c.z() + 0.5); m.item = "minecraft:blue_dye"; m.count = 2; }
                return;
            }
            if (cell == STRIPPED && inv[sel].id.equals("create:brass_ingot")) { set(c.x(), c.y(), c.z(), block("create:brass_casing")); inv[sel] = with(inv[sel], inv[sel].count - 1); return; }
            if (cell == STRIPPED && inv[sel].id.equals("create:andesite_alloy")) { set(c.x(), c.y(), c.z(), CASING); inv[sel] = with(inv[sel], inv[sel].count - 1); return; }
            if (cells.info(cell).is(Cells.INTERACT) && !sneak) {
                if (cell == DOOR || cell == DOOR_OPEN) { int n = cell == DOOR ? DOOR_OPEN : DOOR; for (int d = -1; d <= 1; d++) if (get(c.x(), c.y() + d, c.z()) == cell) set(c.x(), c.y() + d, c.z(), n); }
                else if (cell == CHEST && cells.info(get(c.x(), c.y() + 1, c.z())).is(Cells.OPAQUE)) { /* a stone on the lid: it does not open */ }
                else if ((cell == CHEST || cell == BARREL || cells.info(cell).id.startsWith("lootr:"))) { long bp = P.pack(c.x(), c.y(), c.z()); opens.merge(bp, 1, Integer::sum); if (boxes.containsKey(bp) && boxes.get(bp).length != 27) boxes.remove(bp); open = boxes.computeIfAbsent(P.pack(c.x(), c.y(), c.z()), k -> { ItemView[] a = new ItemView[27]; Arrays.fill(a, ItemView.EMPTY); return a; }); openMenu("chest", 27); }
                else if (cell == CTERM) { long bp = P.pack(c.x(), c.y(), c.z()); opens.merge(bp, 1, Integer::sum); termOpens++; openMenu("chest", 0); term = bp; stale = false; open = boxes.computeIfAbsent(bp, k -> new ItemView[400]); for (int i = 0; i < open.length; i++) if (open[i] == null) open[i] = ItemView.EMPTY; close(open); grid = squares.computeIfAbsent(bp, k -> { ItemView[] a = new ItemView[9]; Arrays.fill(a, ItemView.EMPTY); return a; }); }
                else if (cell == SCTABLE) { open = fake.slots(P.pack(c.x(), c.y(), c.z())); openMenu("table", 2); }
                else if (cell == CANNON) { open = fake.slots(P.pack(c.x(), c.y(), c.z())); openMenu("cannon", 5); }
                else if (cells.info(cell).id.equals("minecraft:stonecutter")) { open = new ItemView[] {ItemView.EMPTY, ItemView.EMPTY}; chosen = ""; openMenu("stonecutter", 2); }
                else if (cells.info(cell).id.equals("minecraft:smithing_table")) { open = new ItemView[] {ItemView.EMPTY, ItemView.EMPTY, ItemView.EMPTY, ItemView.EMPTY}; openMenu("smithing", 4); }
                else if (cells.info(cell).id.equals("chipped:mason_table")) { chosen = ""; openMenu("chipped", 0); }
                else if (cells.info(cell).id.equals("toms_storage:level_emitter")) { open = new ItemView[] {emitItem}; openMenu("emitter", 1); }
                else if (cell == TABLE) { openMenu("crafting", 10); grid = new ItemView[9]; Arrays.fill(grid, ItemView.EMPTY); }
                else if (cell == FURNACE || blast != 0 && cell == blast) { long fp = P.pack(c.x(), c.y(), c.z()); if (boxes.containsKey(fp) && boxes.get(fp).length != 3) boxes.remove(fp); open = boxes.computeIfAbsent(P.pack(c.x(), c.y(), c.z()), k -> { ItemView[] a = new ItemView[3]; Arrays.fill(a, ItemView.EMPTY); return a; }); openMenu("furnace", 3); }
                else if (cell == BED && dayTime() > 12542) sleeping = true;
            } else if (inv[sel].isBlock || inv[sel].id.equals("minecraft:wheat_seeds")) {
                int[] f = FACE[c.face()];
                if (in(c.x(), c.y(), c.z()).is(Cells.REPLACEABLE) && in(c.x(), c.y(), c.z()).height <= 0) f = new int[] {0, 0, 0};
                int bx = c.x() + f[0], by = c.y() + f[1], bz = c.z() + f[2];
                // over a depot it hangs two above and looks down
                boolean hung = inv[sel].id.equals("create:deployer") && c.face() == 1 && in(c.x(), c.y(), c.z()).id.equals("create:depot"); if (hung) by = c.y() + 2;
                Cells.Info at = in(bx, by, bz);
                String id = inv[sel].id;
                int b = id.equals("minecraft:composter") ? composter(0) : id.equals("minecraft:wheat_seeds") ? reg("minecraft:wheat[age=0]", Cells.CROP, 0, 0, "", false) : id.equals("minecraft:oak_log") ? LOG : id.matches("minecraft:stripped_oak_(log|wood)") ? STRIPPED : id.equals("minecraft:oak_sapling") ? SAPLING : block(id.equals("minecraft:chest") ? "minecraft:chest[facing=north,type=single]" : id);
                if (looked && id.matches("toms_storage:.*hopper|create:(deployer|mechanical_saw)")) { double[] v = Vision.dir(yaw, pitch); int g = c.face() ^ 1; if (hung) g = 0; else if (id.startsWith("create:")) { double best = -1; for (int k = 0; k < 6; k++) { double q = -(FACE[k][0] * v[0] + FACE[k][1] * v[1] + FACE[k][2] * v[2]); if (q > best) { best = q; g = k; } } if (out.sneak) g ^= 1; } String w = id + "[facing=" + List.of("down", "up", "north", "south", "west", "east").get(g) + "]"; b = ids.containsKey(w) ? ids.get(w) : reg(w, Cells.FULL | Cells.MACHINE, 1, 1, "axe", false); }
                if (looked && id.matches("create:(mechanical_press|encased_chain_drive|water_wheel)")) { boolean ew = Math.abs(Math.sin(Math.toRadians(yaw))) > 0.7071 ^ laidWays == crooked; String w = id + (id.endsWith("drive") ? "[axis=" + (ew ? "x" : "z") + "]" : "[facing=" + (ew ? "east" : "south") + "]"); laidWays++; b = ids.containsKey(w) ? ids.get(w) : reg(w, id.endsWith("drive") ? Cells.FULL | Cells.OPAQUE | Cells.MACHINE : Cells.PARTIAL | Cells.MACHINE, 1, 1, "axe", false); }
                if (b == LOG || b == STRIPPED || b == CASING) logsLaid++;
                boolean solid = cells.info(b).height > 0;
                boolean hitsMe = solid && bx < x + 0.3 && bx + 1 > x - 0.3 && bz < z + 0.3 && bz + 1 > z - 0.3 && by < y + 1.8 && by + 1 > y + 1e-6;
                if (at.is(Cells.REPLACEABLE) && !hitsMe) { if (guarded != null && guarded.test(bx, bz)) undo.put(P.pack(bx, by, bz), get(bx, by, bz)); set(bx, by, bz, b); if (b == DOOR) set(bx, by + 1, bz, b); placed++; inv[sel] = with(inv[sel], inv[sel].count - 1); }
            }
        }
    }
    /** Drains take a bucket when they are empty; a tank takes none from a player's hand. */
    boolean drinks(Cross c) { return in(c.x(), c.y(), c.z()).id.equals("create:basin") || in(c.x(), c.y(), c.z()).id.equals("create:item_drain") && drain.getAsInt() <= 0; }
    java.util.function.IntSupplier drain = () -> 0;
    public int level(int x, int y, int z) { return in(x, y, z).id.equals("create:item_drain") ? drain.getAsInt() : -1; }
    /** Water that runs: out of a source into every opened cell, down first, then up to seven to the side. It dries up when it is cut off. */
    /** Lava runs: every so many ticks one block on, up to seven away in the Nether, and dries up when what feeds it is shut off. */
    int hotFlows; final Map<Long, Integer> hot = new HashMap<>(); private int[] HOT;
    private void hotFlow() {
        if (HOT == null) { HOT = new int[8]; for (int i = 1; i < 8; i++) HOT[i] = reg("minecraft:lava[level=" + i + "]", Cells.LAVA | Cells.LIGHT | Cells.REPLACEABLE, 0, 100, "", false); }
        hot.keySet().removeIf(p -> { int c = get(P.x(p), P.y(p), P.z(p)); for (int i = 1; i < 8; i++) if (c == HOT[i]) return false; return true; });
        int px = P.floor(x), py = P.floor(y), pz = P.floor(z); Map<Long, Integer> next = new HashMap<>();
        for (int a = px - 14; a <= px + 14; a++) for (int c = pz - 14; c <= pz + 14; c++) for (int b = py + 8; b >= py - 5; b--) {
            int cell = get(a, b, c); Integer lv = cell == LAVA ? Integer.valueOf(0) : hot.get(P.pack(a, b, c)); if (lv == null) continue;
            if (get(a, b - 1, c) == AIR || hot.containsKey(P.pack(a, b - 1, c))) { next.merge(P.pack(a, b - 1, c), 1, Math::min); if (lv > 0 || get(a, b - 1, c) != LAVA) { if (lv > 0) continue; } }
            if (lv >= 7) continue;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) { int q = get(a + d[0], b, c + d[1]); if (q == AIR || hot.containsKey(P.pack(a + d[0], b, c + d[1]))) next.merge(P.pack(a + d[0], b, c + d[1]), lv + 1, Math::min); }
        }
        for (long p : new ArrayList<>(hot.keySet())) if (!next.containsKey(p)) { hot.remove(p); set(P.x(p), P.y(p), P.z(p), AIR); }
        next.forEach((p, l) -> { hot.put(p, l); set(P.x(p), P.y(p), P.z(p), HOT[l]); });
    }
    Mob ride; double rideYaw, rideTurn, rideX, rideZ, sailed; int boats;
    private boolean floatable(double a, double b, double c) { for (double i : new double[] {-0.68, 0, 0.68}) for (double k : new double[] {-0.68, 0, 0.68}) if (top(P.floor(a + i), P.floor(b + 0.3), P.floor(c + k)) > 0) return false; return true; }
    private void sail() {
        if (out.sneak) { Mob m = ride; ride = null; x = m.x; z = m.z; y = m.y + 0.6; vx = vz = vy = 0; for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) for (int h = 1; h >= 0; h--) if (top(P.floor(m.x + d[0] * 1.4), P.floor(m.y) + h - 1, P.floor(m.z + d[1] * 1.4)) > 0.9 && free(m.x + d[0] * 1.4, P.floor(m.y) + h, m.z + d[1] * 1.4)) { x = m.x + d[0] * 1.4; z = m.z + d[1] * 1.4; y = P.floor(m.y) + h; return; } return; }
        double f = 0;
        if (out.left) rideTurn -= 1; if (out.right) rideTurn += 1;
        if (out.right != out.left && !out.fwd && !out.back) f += 0.005;
        rideYaw += rideTurn; rideTurn *= 0.9; if (out.fwd) f += 0.04; if (out.back) f -= 0.005;
        rideX = rideX * 0.9 - Math.sin(Math.toRadians(rideYaw)) * f; rideZ = rideZ * 0.9 + Math.cos(Math.toRadians(rideYaw)) * f;
        double ox = ride.x, oz = ride.z;
        if (floatable(ride.x + rideX, ride.y, ride.z)) ride.x += rideX; else rideX = 0;
        if (floatable(ride.x, ride.y, ride.z + rideZ)) ride.z += rideZ; else rideZ = 0;
        sailed += Math.hypot(ride.x - ox, ride.z - oz);
        x = ride.x; z = ride.z; y = ride.y + 0.1; ground = false; fall = 0; vy = 0;
    }
    boolean flows; final Map<Long, Integer> wet = new HashMap<>(); final int[] FLOW = new int[9];
    int depth(int a, int b, int c) { int k = get(a, b, c); if (k == WATER) return 0; Integer l = wet.get(P.pack(a, b, c)); return l == null || k != FLOW[l] ? 99 : l; }
    void flow() {
        if (FLOW[1] == 0) for (int i = 1; i <= 8; i++) FLOW[i] = reg("minecraft:water[level=" + i + "]", Cells.WATER | Cells.REPLACEABLE, 0, 100, "", false);
        Map<Long, Integer> next = new HashMap<>();
        Set<Long> look = new HashSet<>();
        for (long p : opened) look.add(p);
        for (long p : wet.keySet()) { look.add(p); for (int[] d : FACE) if (d[1] <= 0) look.add(P.add(p, d[0], d[1], d[2])); }
        for (long p : look) {
            int a = P.x(p), b = P.y(p), c = P.z(p), k = get(a, b, c);
            if (k != AIR && !wet.containsKey(p) || wet.containsKey(p) && k != AIR && k != FLOW[wet.get(p)]) continue;
            int best = 99;
            if (depth(a, b + 1, c) < 99) best = 8;
            for (int f = 2; f < 6; f++) { int x1 = a + FACE[f][0], z1 = c + FACE[f][2], l = depth(x1, b, z1); if (l == 99) continue; if (l == 8) l = 0; boolean falls = !in(x1, b - 1, z1).is(Cells.FULL) && get(x1, b, z1) != WATER; if (l < 7 && !falls && best != 8) best = Math.min(best, l + 1); }
            if (best < 99) next.put(p, best);
        }
        for (long p : wet.keySet()) if (!next.containsKey(p) && get(P.x(p), P.y(p), P.z(p)) == FLOW[wet.get(p)]) set(P.x(p), P.y(p), P.z(p), AIR);
        for (var e : next.entrySet()) set(P.x(e.getKey()), P.y(e.getKey()), P.z(e.getKey()), FLOW[e.getValue()]);
        wet.clear(); wet.putAll(next);
    }
    final Set<Long> opened = new HashSet<>();
    /** Where the water pushes, from high to low. */
    void push() {
        int a = P.floor(x), b = P.floor(y + 0.2), c = P.floor(z), me = depth(a, b, c);
        if (me == 99) return;
        double px = 0, pz = 0; int m = me == 8 ? 0 : me;
        for (int f = 2; f < 6; f++) { int l = depth(a + FACE[f][0], b, c + FACE[f][2]); if (l == 8) l = 0; int d = l == 99 ? get(a + FACE[f][0], b, c + FACE[f][2]) == AIR ? 1 : 0 : l - m; px += FACE[f][0] * d; pz += FACE[f][2] * d; }
        double q = Math.hypot(px, pz);
        if (q > 0) { vx += px / q * 0.014; vz += pz / q * 0.014; }
    }
    java.util.function.BiConsumer<String, String> clicked; interface Hit { void hit(String cell, String held, long p); } Hit at;
    final ItemView[] grave = new ItemView[54]; { Arrays.fill(grave, ItemView.EMPTY); }
    /** Water runs into a hole beside or under it. */
    private boolean flood(int a, int b, int c) { return get(a, b + 1, c) == WATER || get(a + 1, b, c) == WATER || get(a - 1, b, c) == WATER || get(a, b, c + 1) == WATER || get(a, b, c - 1) == WATER; }
    int bush(boolean ripe) { return reg("minecraft:sweet_berry_bush[age=" + (ripe ? 3 : 1) + "]", Cells.HURT | Cells.SLOW | (ripe ? Cells.RIPE : 0), 0, 0, "", false); }
    /** For richer worlds: what blocks give, what animals give, what an oven does. */
    final Map<Integer, String> drops = new HashMap<>(); final Map<String, String[]> loot = new HashMap<>(); final Map<String, String> ovens = new HashMap<>(); boolean rich;
    int tossed; int polish; String onBoard = "";
    /** Blocks that stand higher in the way than they look. */ final Map<Integer, Double> tall = new HashMap<>();
    /** A terminal that lets nobody part a stack. */ boolean noParts;
    boolean free(double px, double py, double pz) {
        for (int bx = P.floor(px - 0.3); bx <= P.floor(px + 0.2999999); bx++) for (int bz = P.floor(pz - 0.3); bz <= P.floor(pz + 0.2999999); bz++)
            for (int by = P.floor(py) - 1; by <= P.floor(py + 1.7999); by++) { double t = tall.containsKey(get(bx, by, bz)) ? tall.get(get(bx, by, bz)) : top(bx, by, bz); if (t > 0 && by < py + 1.8 - 1e-7 && by + t > py + 1e-7) return false; }
        return true;
    }
    /** One ring of Oldworld Gateways as its classes do it: the pull, the glass tunnel, and where it throws one out. */
    static final class Gateway { int x, y, z, tunnel; boolean alongX, open; Gateway other; double was; }
    final List<Gateway> rings = new ArrayList<>(); int coolGate, rides; private int lampId, riftId;
    /** @param y the middle of it, five above its lowest block */
    Gateway gateway(int x, int y, int z, boolean alongX, int tunnel) {
        if (lampId == 0) { lampId = reg("minecraft:redstone_lamp[lit=false]", Cells.FULL | Cells.OPAQUE, 1, 0.3, "", false); riftId = reg("oldworld_gateways:blue_rift_glass[flow_phase=0]", Cells.FULL, 1, -1, "", false); }
        Gateway g = new Gateway(); g.x = x; g.y = y; g.z = z; g.alongX = alongX; g.tunnel = tunnel; rings.add(g);
        String[] rows = {"....###....", "..##...##..", ".#.......#.", ".#.......#.", "#.........#", "#.........#", "#.........#", ".#.......#.", ".#.......#.", "..##...##..", "....###...."};
        for (int v = -5; v <= 5; v++) for (int u = -5; u <= 5; u++) if (rows[v + 5].charAt(u + 5) == '#') put(g, u, v, 0, u == 0 || v == 0 ? lampId : OBSIDIAN);
        return g;
    }
    private void put(Gateway g, int u, int v, int d, int b) { set(g.x + (g.alongX ? d * g.tunnel : u), g.y + v, g.z + (g.alongX ? u : d * g.tunnel), b); }
    void open(Gateway g, boolean on) {
        g.open = on;
        for (int d = 1; d <= 9; d++) { double r = Math.max(2, 4.45 - 0.27 * d); int drop = (int) Math.round(0.24 * d);
            for (int u = -5; u <= 5; u++) for (int v = -5; v <= 5; v++) {
                double y = v + drop, q = Math.hypot(u, y < 0 ? y * r / (5 - drop) : y);
                boolean shell = v == -5 && q <= r + 0.52 || d == 9 && q <= r + 0.1 || d == 7 && v == 1 && Math.abs(u) <= 1 || Math.abs(q - r) <= 0.52;
                if (shell) put(g, u, v, d, on ? riftId : AIR); else if (q <= r + 0.65) put(g, u, v, d, AIR);
            } }
    }
    void link(Gateway a, Gateway b) { a.other = b; b.other = a; open(a, true); open(b, true); }
    void gateways() {
        if (coolGate > 0) { coolGate--; for (Gateway g : rings) g.was = -99; return; }
        for (Gateway g : rings) if (g.open) {
            double d = (g.alongX ? x - g.x - 0.5 : z - g.z - 0.5) * g.tunnel, u = g.alongX ? z - g.z - 0.5 : x - g.x - 0.5, mid = y + 0.9 - g.y - 0.5;
            double a = Math.max(0, Math.abs(u) - 0.3), c = Math.max(0, Math.abs(mid) - 0.9); boolean fits = a * a + c * c <= 4.45 * 4.45;
            if (d < -3 || d > 9.75 || !fits) continue;
            if (d >= 2.5) {
                Gateway o = g.other; int f = -o.tunnel; x = o.x + 0.5 + (o.alongX ? f * 1.95 : 0); z = o.z + 0.5 + (o.alongX ? 0 : f * 1.95); y = o.y + 0.5 - 3.4;
                vx = o.alongX ? f * 1.55 : 0; vz = o.alongX ? 0 : f * 1.55; vy = 0.16; yaw = o.alongX ? f > 0 ? -90 : 90 : f > 0 ? 0 : 180; head.sync(yaw, pitch); fall = 0; ground = false; coolGate = 60; rides++; return;
            }
            // nobody walks out of that: it is set anew every tick
            if (g.alongX) { vx = Math.abs(vx) * 0.94 > 0.62 ? vx * 0.94 : 0.62 * g.tunnel; vz = vz * 0.94 - u * 0.1; } else { vz = Math.abs(vz) * 0.94 > 0.62 ? vz * 0.94 : 0.62 * g.tunnel; vx = vx * 0.94 - u * 0.1; }
            vy *= 0.94; fall = 0;
        }
    }
    void move() {
        if (sleeping) return;
        if (ride != null) { sail(); return; }
        sneak = out.sneak; boolean water = inWater() || inLava();
        double f = (out.fwd ? 1 : 0) - (out.back ? 1 : 0), s = (out.left ? 1 : 0) - (out.right ? 1 : 0);
        boolean keys = out.sprint && f > 0 && food > 6 && !sneak;
        // as in the game: in water a run only begins with the eyes under, and goes on for as long as there is water
        if (water && inWater()) { swim = keys && (swim || sprint && eyesInWater() || eyesInWater()) || swim && f > 0 && !sneak && food > 6; sprint = swim; if (!swim) sprint = false; } else { swim = false; sprint = keys; }
        if (sneak) { f *= 0.3; s *= 0.3; }
        if (using || guardT > 0) { f *= 0.2; s *= 0.2; }
        String lv = in(P.floor(x), P.floor(y + 0.1), P.floor(z)).prop("level"); boolean ankle = water && ground && !lv.isEmpty() && Integer.parseInt(lv) >= 5 && Integer.parseInt(lv) < 8 && !eyesInWater(); // the game lets one jump as on land in water below 0.4
        if (out.jump && ground && (!water || ankle)) { vy = 0.42; if (sprint) { vx -= Math.sin(Math.toRadians(yaw)) * 0.2; vz += Math.cos(Math.toRadians(yaw)) * 0.2; } }
        if (water && out.jump && !ankle) vy += 0.04;
        if (water && sneak) vy -= 0.04;
        if (in(P.floor(x), P.floor(y), P.floor(z)).id.endsWith("bubble_column")) vy = Math.max(-0.3, vy - 0.03);
        if (ground && !sneak && ticks % 10 == 0 && in(P.floor(x), P.floor(y - 0.06), P.floor(z)).id.endsWith("magma_block")) hurt(1, -1);
        double sp = water ? 0.02 : ground ? 0.1 * (sprint ? 1.3 : 1) : sprint ? 0.026 : 0.02, l = Math.hypot(f, s);
        if (l > 1) { f /= l; s /= l; }
        double sy = Math.sin(Math.toRadians(yaw)), cy = Math.cos(Math.toRadians(yaw));
        vx += (s * cy - f * sy) * sp * 0.98; vz += (f * cy + s * sy) * sp * 0.98;
        boolean cl = climbing();
        if (cl) { vx = Math.max(-0.15, Math.min(0.15, vx)); vz = Math.max(-0.15, Math.min(0.15, vz)); vy = Math.max(vy, sneak ? 0 : -0.15); fall = 0; }
        if (in(P.floor(x), P.floor(y + 0.1), P.floor(z)).state.contains("level=3")) vx += 0.014; // a current
        if (flows) push();
        boolean deep = snowed(); if (deep) { vx *= 0.9; vz *= 0.9; vy *= 1.5; fall = 0; if (++frost > 140 && ticks % 40 == 0) hurt(1, -1); } else frost = Math.max(0, frost - 2);
        double dx = vx, dz = vz;
        boolean was = ground;
        if (sneak && was) { /* as in the game: back in steps of a twentieth until there is ground */ while (dx != 0 && free(x + dx, y - 0.61, z)) dx = Math.abs(dx) < 0.05 ? 0 : dx - Math.signum(dx) * 0.05; while (dz != 0 && free(x, y - 0.61, z + dz)) dz = Math.abs(dz) < 0.05 ? 0 : dz - Math.signum(dz) * 0.05; while (dx != 0 && dz != 0 && free(x + dx, y - 0.61, z + dz)) { dx = Math.abs(dx) < 0.05 ? 0 : dx - Math.signum(dx) * 0.05; dz = Math.abs(dz) < 0.05 ? 0 : dz - Math.signum(dz) * 0.05; } }
        double oy = y;
        // vertical
        double wantY = vy; double step = wantY;
        if (free(x, y + step, z)) y += step; else { double lo = 0; for (int i = 0; i < 24; i++) { double mid = (lo + 1) / 2; if (false) break; double h = 1.0 / (1 << (i + 1)); if (free(x, y + step * (lo + h), z)) lo += h; } y += step * lo; if (step < 0) { double r = Math.round(y * 16) / 16.0; if (Math.abs(r - y) < 1e-4 && free(x, r, z)) y = r; } }
        ground = wantY < 0 && y > oy + wantY + 1e-9;
        if (ground) { if (fall > 3) hurt((float) Math.ceil(fall - 3), -1); fall = 0; vy = 0; } else if (y < oy) fall += oy - y; else if (wantY > 0 && y < oy + wantY - 1e-9) vy = 0;
        if (water) fall = 0;
        // horizontal with 0.6 step
        bump = false;
        double nx = x + dx, nz = z + dz;
        if (free(nx, y, z)) x = nx; else if ((ground || was) && stepUp(nx, z)) x = nx; else { bump = true; vx = 0; }
        if (free(x, y, nz)) z = nz; else if ((ground || was) && stepUp(x, nz)) z = nz; else { bump = true; vz = 0; }
        if (swim) { double ly = -Math.sin(Math.toRadians(pitch)); if (ly <= 0 || out.jump || in(P.floor(x), P.floor(y + 0.9), P.floor(z)).is(Cells.WATER)) vy += (ly - vy) * (ly < -0.2 ? 0.085 : 0.06); }
        if (swim) { vx *= 0.9; vz *= 0.9; vy = vy * 0.8 - 0.005; if (bump && free(x + dx, y + 0.6, z + dz)) vy = 0.3; }
        else if (water) { vx *= 0.8; vz *= 0.8; vy = vy * 0.8 - 0.005 * 4; if (bump && free(x + dx, y + 0.6, z + dz)) vy = 0.3; }
        else { if (cl && (bump || out.jump)) vy = 0.2; double fr = was ? 0.546 : 0.91; vx *= fr; vz *= fr; vy = (vy - 0.08) * 0.98; }
        if (deep) { vx = vz = 0; vy = -0.0784; }
    }
    int frost;
    /** As in the game: whatever of the body touches powder snow holds the whole of it. */
    boolean snowed() { for (int bx = P.floor(x - 0.29); bx <= P.floor(x + 0.29); bx++) for (int bz = P.floor(z - 0.29); bz <= P.floor(z + 0.29); bz++) for (int by = P.floor(y); by <= P.floor(y + 1.79); by++) if (in(bx, by, bz).id.equals("minecraft:powder_snow")) return true; return false; }
    public boolean freezing() { return snowed(); }
    boolean stepUp(double nx, double nz) { for (double h : new double[] {0.5, 0.0625, 0.125, 0.4375, 0.5625, 0.6}) if (free(x, y + h, z) && free(nx, y + h, nz) && !free(nx, y + h - 0.07, nz)) { y += h; return true; } return false; }

    Mob mob(String type, double mx, double my, double mz) { Mob m = new Mob(); m.id = nextId++; m.type = type; m.x = mx; m.y = my; m.z = mz; mobs.add(m); if (type.contains("cow") || loot.containsKey(type)) m.hp = 10; return m; }
    private boolean hollow(double mx, double my, double mz) { return cells.info(get(P.floor(mx), P.floor(my), P.floor(mz))).height <= 0; }
    private final Random shots = new Random(5); private double px0, pz0;
    long safeTill;
    int line, lineT, lineBite, caught;
    public int fishing() { return line; }
    /** Bodies push each other apart: no two in one place. */
    boolean room(Mob m, double a, double c, double l) { for (Mob q : mobs) if (q != m && q.item.isEmpty() && !q.dead && Math.abs(q.y - m.y) < 1.8 && Math.hypot(q.x - a, q.z - c) < 0.5 && Math.hypot(q.x - a, q.z - c) < Math.hypot(q.x - m.x, q.z - m.z)) return false; return true; }
    void mobs() {
        for (Mob m : new ArrayList<>(mobs)) {
            if (!m.item.isEmpty()) {
                if (m.vx != 0 || m.vz != 0 || m.vy != 0) {
                    // thrown: flies as in the game, stops at walls, slides out on the floor
                    m.vy -= 0.04;
                    if (hollow(m.x + m.vx + Math.signum(m.vx) * 0.125, m.y, m.z)) m.x += m.vx; else m.vx = 0;
                    if (hollow(m.x, m.y, m.z + m.vz + Math.signum(m.vz) * 0.125)) m.z += m.vz; else m.vz = 0;
                    boolean floor = m.vy <= 0 && !hollow(m.x, m.y + m.vy, m.z);
                    if (floor) { m.y = Math.floor(m.y + 1e-6); m.vy = 0; m.vx *= 0.588; m.vz *= 0.588; if (Math.abs(m.vx) + Math.abs(m.vz) < 0.003) m.vx = m.vz = 0; }
                    else if (hollow(m.x, m.y + m.vy + (m.vy > 0 ? 0.25 : 0), m.z)) { m.y += m.vy; m.vx *= 0.98; m.vz *= 0.98; m.vy *= 0.98; } else m.vy = 0;
                } else if (cells.info(get(P.floor(m.x), P.floor(m.y), P.floor(m.z))).is(Cells.WATER)) { /* things float up, as in the game */ if (cells.info(get(P.floor(m.x), P.floor(m.y + 0.3), P.floor(m.z))).is(Cells.WATER)) m.y += 0.06; }
                else if (cells.info(get(P.floor(m.x), P.floor(m.y - 0.05), P.floor(m.z))).height <= 0) m.y -= 0.2;
                if (++m.age > m.delay && Math.abs(m.x - x) < 1.4 && Math.abs(m.z - z) < 1.4 && m.y > y - 0.8 && m.y < y + 2.31 && (swallow && worn != null ? toPack(item(m.item, m.count)) : add(item(m.item, m.count)))) m.dead = true;
                continue;
            }
            m.hurt--; m.cd--;
            if (m.type.equals("minecraft:boat")) continue;
            double dx = x - m.x, dz = z - m.z, l = Math.max(0.01, Math.hypot(dx, dz)), sp = 0;
            if (m.trident) { // throws every two seconds from up to ten blocks, and swims after me
                boolean see = l < 10 && sees(m); m.draw = see && m.cd <= 20; sp = l > 9 && l < 24 ? 0.1 : 0;
                if (see && m.cd <= 0) { m.cd = 40; double side = Math.abs((x - px0) * dz - (z - pz0) * dx) / l; if (shots.nextDouble() < Math.max(0.12, 0.95 - l * 0.035 - side * 2.6)) hurt((float) (9 * (1 - Math.min(20, armor) / 25.0 * 0.8)), m.id); }
            }
            else if (m.type.contains("slime")) { sp = m.age++ % 40 < 12 && l > 0.8 ? 0.16 : 0; if (l < 1.2 && m.cd <= 0) { hurt(2, m.id); m.cd = 20; } } else if (m.type.contains("zombie") || m.type.contains("husk") || m.type.contains("spider") && (dayTime() > 13000 && dayTime() < 23000 || m.hp < 16) || m.type.contains("drowned") || m.type.startsWith("mod:")) { sp = l < (m.type.contains("spider") ? 16 : 24) && l > 0.9 ? m.type.contains("spider") ? 0.15 : 0.115 : 0; if (l < 1.5 && Math.abs(y - m.y) < 2 && m.cd <= 0 && sees(m)) { hurt(m.type.startsWith("mod:") ? 9 : 3, m.id); m.cd = 20; } }
            else if (m.type.contains("wither_skeleton")) {
                // walks, and hits what stands on its level, as the game has it
                sp = l < 22 && l > 0.6 ? m.power > 10 ? 0.21 : 0.15 : 0;
                if (l < (m.power > 10 ? 1.7 : 1.45) && y < m.y + 2.4 && y + 1.8 > m.y && m.cd <= 0) { hurt((float) (m.power * (1 - Math.min(20, armor) / 25.0 * 0.8)), m.id); m.cd = 20; }
            }
            else if (m.type.contains("skeleton")) {
                // keeps its distance, shoots every two seconds at what it sees; a target that moves sideways is harder to hit
                boolean see = l < 15 && sees(m);
                sp = l < 4 ? -0.1 : l > 10 && l < 16 || !see && l < 16 ? 0.115 : 0;
                m.draw = see && m.cd <= 20;
                if (see && m.cd <= 0) { m.cd = 40; double side = Math.abs((x - px0) * dz - (z - pz0) * dx) / l; if (shots.nextDouble() < Math.max(0.12, 0.95 - l * 0.035 - side * 2.6)) hurt(3, m.id); }
            }
            else if (m.type.contains("creeper")) {
                double far = Math.sqrt(l * l + (y - m.y) * (y - m.y)); boolean lit = far < (m.fuse > 0 ? 7 : 3) && sees(m); /* as in the game: it calms down seven blocks off, or when it loses sight */
                sp = lit || l > 16 ? 0 : 0.115;
                m.fuse = lit ? m.fuse + 1 : Math.max(0, m.fuse - 1);
                if (m.fuse >= 30) { double im = Math.max(0, 1 - far / 6); if (sees(m) || far < 2) hurt((float) ((im * im + im) * 21 + 1), m.id); m.dead = true; }
            } else if (m.type.contains("cow")) { if (m.hurt > -60 && m.hp < 10) { sp = -0.12; } }
            double mx = m.x + dx / l * sp + m.kx, mz = m.z + dz / l * sp + m.kz;
            m.kx *= 0.6; m.kz *= 0.6;
            if (!room(m, mx, mz, l)) { mx = m.x; mz = m.z; }
            if (clear(mx, m.y, m.z)) m.x = mx; else if (clear(mx, m.y + 1, m.z)) { m.x = mx; m.y += 1; }
            if (clear(m.x, m.y, mz)) m.z = mz; else if (clear(m.x, m.y + 1, mz)) { m.z = mz; m.y += 1; }
            if (clear(m.x, m.y - 0.3, m.z)) m.y -= 0.3; else m.y = Math.floor(m.y + 0.31);
        }
        px0 = x; pz0 = z;
        mobs.removeIf(m -> m.dead);
    }
    boolean sees(Mob m) { double dx = x - m.x, dy = eyeY() - m.y - 1.45, dz = z - m.z, l = Math.sqrt(dx * dx + dy * dy + dz * dz); boolean[] ok = {true}; if (l > 0.01) VoxelRay.cast(m.x, m.y + 1.45, m.z, dx / l, dy / l, dz / l, l, (a, b, c, t) -> { if (in(a, b, c).height > 0) ok[0] = false; return ok[0]; }); return ok[0]; }
    boolean clear(double a, double b, double c) { return top(P.floor(a), P.floor(b), P.floor(c)) <= 0 && top(P.floor(a), P.floor(b + 1), P.floor(c)) <= 0; }
}
