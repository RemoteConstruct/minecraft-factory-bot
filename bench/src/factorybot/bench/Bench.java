package factorybot.bench;

import com.mojang.logging.LogUtils;
import factorybot.core.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/** The bot on a server without a screen, one decision for every tick, as fast as the processor goes. For testing on a private machine only. */
@Mod(value = "factorybench", dist = Dist.DEDICATED_SERVER)
public final class Bench {
    static final Logger LOG = LogUtils.getLogger();
    private final Config cfg = new Config();
    private final Out out = new Out();
    private final Head head = new Head(new Random(7));
    private final Me me = new Me();
    private Eyes eyes; private Body body; private Brain brain;
    private FileLink link;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "bench-io"); t.setDaemon(true); return t; });
    private String key = "", world = "bench";
    private long ticks, since, sinceTicks, brainNanos; private int errors, deadFor;
    private boolean started; private int traced, lastCount, frozen; private Film film; private long base;

    public Bench(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> { try { begin(e.getServer()); } catch (Throwable t) { LOG.error("bench", t); } });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Pre e) -> { if (started) try { tick(); } catch (Throwable t) { if (errors++ < 20) LOG.error("bench tick", t); if (brain != null) brain.hiccup("tick", t); } });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> { if (brain != null) { started = false; brain.leave(); io.shutdown(); try { io.awaitTermination(5, TimeUnit.SECONDS); } catch (InterruptedException x) { /* leaving */ } } });
    }
    private Recipes book; private Arena arena;
    private void make() {
        Cells cells = new Cells();
        eyes = new Eyes(me, cells); body = new Body(me, eyes, cells);
        brain = new Brain(body, eyes, cells, cfg, Runnable::run, io, new Random(11));
        brain.say = t -> LOG.info("[say] {}", t);
        brain.logger = t -> { LOG.info("[bot] {}", t); if (film != null && (t.startsWith("plan_step") || t.startsWith("death") || t.startsWith("barren") || t.startsWith("respawned") || t.startsWith("done build"))) film.event(me.level() == null ? 0 : me.level().getGameTime(), t); };
        try { brain.cannon = (Cannon) Class.forName("factorybot.bench.BenchCannon").getDeclaredConstructor(Config.class, Me.class).newInstance(cfg, me); } catch (Throwable t) { LOG.warn("no cannon: {}", t.toString()); }
        if (book != null) brain.recipes = book;
    }
    private void begin(net.minecraft.server.MinecraftServer s) throws Exception {
        List<String> bad = cfg.load(Path.of("factorybot.cfg").toAbsolutePath()); for (String b : bad) LOG.warn("cfg: {}", b);
        me.join(s, "FactoryBot");
        make();
        link = new FileLink(Path.of(cfg.linkDir)); brain.link = link;
        Path home = Path.of(cfg.routesFile);
        Recipes r = Recipes.load(home); r.pack = Pack.load(home.resolveSibling("recipes_all.json"), home.resolveSibling("sources.json"));
        r.book = new Book(s.getRecipeManager(), s.registryAccess());
        brain.recipes = book = r;
        if (Integer.getInteger("arena", 0) > 0) { arena = new Arena(); started = true; if (Boolean.getBoolean("list")) Arena.list(s.overworld()); var g = s.getGameRules(); g.getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, s); g.getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, s); g.getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE).set(false, s); s.overworld().setDayTime(18000); return; }
        brain.stations.load(Path.of(cfg.modulesFile));
        brain.plan.load(Path.of(cfg.planFile));
        film = new Film(Path.of("film.jsonl").toAbsolutePath());
        started = true; since = System.nanoTime();
        LOG.info("bench ready: {} steps, {} modules", brain.plan.steps.size(), brain.stations.modules.size());
    }
    private final Stage stage = new Stage();
    private String start() { try { return brain.order(Orders.fromChat("plan start")); } catch (Orders.Bad e) { return e.getMessage(); } }
    private boolean fighting; private String fight = "";
    private void arenaTick() {
        if (arena.done()) return;
        if (ticks++ == 0) { for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) me.level().setChunkForced(x, z, true); me.player().teleportTo(0.5, 101, 0.5); me.player().setInvulnerable(true); }
        if (ticks < 200) return;
        if (ticks == 200) me.player().setInvulnerable(false);
        if (!fighting) {
            if (!arena.next(me)) { LOG.info("[arena] {}", arena.report()); return; }
            fighting = true; fight = arena.name(); make(); key = ""; body.forget(); eyes.blink(); body.newTick();
            brain.enter(Path.of("memory").toAbsolutePath(), "arena" + System.nanoTime(), eyes.dimension());
            head.sync(body.yaw(), body.pitch()); head.release();
            try { brain.order(Orders.fromChat("goto 7 100 0")); } catch (Orders.Bad e) { LOG.warn("{}", e.getMessage()); }
        }
        if (!body.dead()) step();
        if (arena.watch(me)) { fighting = false; brain.leave(); }
    }
    private void step() {
        eyes.blink(); body.newTick();
        brain.perceive(102, 70, 128);
        out.clear(); brain.act(out);
        if (!body.containerOpen()) {
            if (Math.abs(Head.wrap(head.yaw - body.yaw())) > 0.05 || Math.abs(head.pitch - body.pitch()) > 0.05) head.sync(body.yaw(), body.pitch());
            if (out.look) head.aim(out.yaw, out.pitch, out.urgent, out.precise, out.follow, out.planned);
            for (int i = 0; i < 3; i++) head.step(0.05 / 3);
            me.player().setYRot((float) head.yaw); me.player().setXRot((float) Math.max(-90, Math.min(90, head.pitch))); me.player().setYHeadRot((float) head.yaw);
        }
        head.sync(body.yaw(), body.pitch());
        body.apply(out);
    }
    private final int copyAt = Integer.getInteger("copyat", 0); private Rebuild rebuild; private int stood;
    /** What it has seen of its own place by then, written, read again, and put up 3000 blocks further on: does it come out the same, also after a while? */
    private void copyTest() {
        if (copyAt == 0 || ticks < copyAt) return;
        try {
            if (ticks == copyAt) {
                // things a player would have there, put in and looked at
                String[] l = {"minecraft:chest", "create:mechanical_press[facing=north]", "create:basin", "create:shaft[axis=x]", "create:item_vault", "create:deployer[facing=down]", "minecraft:crafting_table", "minecraft:white_bed[part=head]", "minecraft:oak_door[half=lower]"};
                int bx = me.player().getBlockX() + 2, by = me.player().getBlockY() + 12, bz = me.player().getBlockZ();
                for (int i = 0; i < l.length; i++) {
                    me.level().setBlock(new net.minecraft.core.BlockPos(bx + 2 * i, by, bz), net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(me.level().holderLookup(net.minecraft.core.registries.Registries.BLOCK), l[i], false).blockState(), 18);
                    brain.mem.see(bx + 2 * i, by, bz, eyes.blockAt(bx + 2 * i, by, bz), 15, me.level().getGameTime());
                }
                for (int q = 0; q < 18; q++) { int vx = bx - 6 + q % 3, vy = by + 4 + q / 3 % 3, vz = bz + q / 9; me.level().setBlock(new net.minecraft.core.BlockPos(vx, vy, vz), net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(me.level().holderLookup(net.minecraft.core.registries.Registries.BLOCK), "create:item_vault[axis=z,large=true]", false).blockState(), 18); brain.mem.see(vx, vy, vz, eyes.blockAt(vx, vy, vz), 15, me.level().getGameTime()); }
                for (int x = 185; x < 200; x++) for (int z = -5; z < 5; z++) me.level().setChunkForced(x + (bx >> 4) - 190 + 187, z + (bz >> 4), true);
                Copy c = Copy.of(brain, world); c.boxes.add(new Copy.Box(P.pack(bx, by, bz), "minecraft:chest", Map.of("minecraft:iron_ingot", 76, "minecraft:diamond_pickaxe", 2, "create:andesite_alloy", 104)));
                c.stock.putAll(Map.of("minecraft:cobblestone", 20000, "minecraft:iron_ingot", 176, "minecraft:diamond", 25)); Path f = Path.of("copies/place.copy.gz").toAbsolutePath(); c.save(f); Copy d = Copy.load(f);
                LOG.info("[bench] copy: {} blocks, {} kinds, {} chests, {} things carried, {} bytes; read again {} blocks", c.blocks, c.palette.size(), c.boxes.size(), c.bag.size(), Files.size(f), d.blocks);
                rebuild = new Rebuild(d, me.level(), 3000);
            } else if (rebuild != null && stood == 0) { if (rebuild.step(20)) { stood = (int) ticks; LOG.info("[bench] rebuilt: {} set, {} unknown {}, {} things in chests, {} lost. {}", rebuild.put, rebuild.odd, rebuild.strange, rebuild.filled, rebuild.lost, rebuild.check()); } }
            else if (rebuild != null && ticks == stood + 1200) LOG.info("[bench] rebuilt, a minute later: {}", rebuild.check());
        } catch (Exception e) { LOG.error("[bench] copy", e); rebuild = null; }
    }
    private int hurtT; private boolean behind, gone;
    /** Through the portal with two blazes and a wither skeleton in front of it. Does it stay in there until the wall stands, and does the game leave it there? */
    private void frontTest() {
        try {
            int y = 70, x = 200, z = 200; var n = me.level().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            if (ticks == 100) {
                for (int i = 11; i <= 14; i++) for (int k = 11; k <= 14; k++) n.setChunkForced(i, k, true);
                me.player().teleportTo(n, x + 0.5, y, z + 0.5, 0, 0); me.player().setInvulnerable(true); me.player().setNoGravity(true);
            }
            if (ticks == 200) {
                for (int a = -16; a <= 16; a++) for (int c = -16; c <= 16; c++) for (int b = -1; b <= 12; b++) put(x + a, y + b, z + c, b == -1 ? "minecraft:netherrack" : "minecraft:air");
                for (int a = -1; a <= 2; a++) for (int b = -1; b <= 3; b++) if (a == -1 || a == 2 || b == -1 || b == 3) put(x + a, y + b, z, "minecraft:obsidian");
                for (int a = 0; a <= 1; a++) for (int b = 0; b <= 2; b++) me.level().setBlock(new net.minecraft.core.BlockPos(x + a, y + b, z), net.minecraft.world.level.block.Blocks.NETHER_PORTAL.defaultBlockState(), 18);
                for (String i : "cobblestone 64,oak_door 1,torch 16,bread 32,iron_sword 1,iron_pickaxe 1,shield 1".split(",")) { String[] w = i.split(" "); me.player().getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("minecraft:" + w[0])), Integer.parseInt(w[1]))); }
                var it = net.minecraft.world.item.Items.IRON_CHESTPLATE; me.player().setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(it)); me.player().setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_HELMET)); me.player().setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_LEGGINGS));
            }
            if (ticks == 220) {
                me.player().setNoGravity(false); me.player().setPortalCooldown(); me.player().teleportTo(n, x + 0.5, y, z + 0.5, 0, 0); me.player().setPortalCooldown(); me.player().setHealth(14); me.player().setInvulnerable(false);
                var bl = net.minecraft.world.entity.EntityType.BLAZE; if (!Boolean.getBoolean("calm")) for (int[] q : new int[][] {{0, 10}, {3, -11}}) bl.spawn(n, new net.minecraft.core.BlockPos(x + q[0], y + 1, z + q[1]), net.minecraft.world.entity.MobSpawnType.COMMAND);
                if (!Boolean.getBoolean("calm")) net.minecraft.world.entity.EntityType.WITHER_SKELETON.spawn(n, new net.minecraft.core.BlockPos(x + 5, y, z + 12), net.minecraft.world.entity.MobSpawnType.COMMAND);
                brain.order(Orders.fromChat("idle 1")); brain.push(new Gate.Go(brain, "minecraft:the_nether"), "test");
            }
            if (ticks > 220 && !gone) {
                int w = 0; for (int u = 0; u < 2; u++) for (int v = 0; v < 2; v++) for (int k = -1; k <= 1; k += 2) if (me.level().getBlockState(new net.minecraft.core.BlockPos(x + u, y + v, z + k)).is(net.minecraft.world.level.block.Blocks.COBBLESTONE)) w++;
                if (w == 8 && !behind) { behind = true; LOG.info("[bench] front: closed after {} ticks, health {}", ticks - 220, me.player().getHealth()); }
                if (ticks % 20 == 0) LOG.info("[bench] front: {} stones {} health {} food {} at {} {} dead {} {}", ticks - 220, w, me.player().getHealth(), body.food(), me.player().position(), me.level().dimension().location(), body.dead(), brain.status());
                if (body.dead() || ticks > 2600) { gone = true; LOG.info("[bench] front: over, dead {}", body.dead()); }
            }
        } catch (Exception e) { LOG.error("[bench] front", e); }
    }
    private String was = "";
    private void put(int x, int y, int z, String st) throws Exception { me.level().setBlock(new net.minecraft.core.BlockPos(x, y, z), net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(me.level().holderLookup(net.minecraft.core.registries.Registries.BLOCK), st, false).blockState(), 3); }
    /** Machines a player would have built: does the bot use them instead of its own? */
    private void ownTest() {
        try {
            int y = 200;
            if (ticks == 100) {
                for (int x = -12; x <= 14; x++) for (int z = -8; z <= 8; z++) put(x, y, z, "minecraft:stone");
                put(-6, y + 1, 0, "create:depot"); put(-6, y + 3, 0, "create:mechanical_press[facing=north]"); put(-6, y + 3, -1, "create:creative_motor[facing=south]");
                put(0, y + 1, 0, "create:basin"); put(0, y + 3, 0, "create:mechanical_press[facing=north]"); put(0, y + 3, -1, "create:creative_motor[facing=south]");
                put(6, y + 1, 0, "create:blaze_burner[blaze=smouldering]"); put(6, y + 2, 0, "create:basin"); put(6, y + 4, 0, "create:mechanical_mixer"); put(7, y + 4, 0, "create:cogwheel[axis=y]"); put(7, y + 3, 0, "create:creative_motor[facing=up]");
                for (int[] q : new int[][] {{-6, y + 3, -1}, {0, y + 3, -1}, {7, y + 3, 0}}) { var e = me.level().getBlockEntity(new net.minecraft.core.BlockPos(q[0], q[1], q[2])); var f = e.getClass().getDeclaredField("generatedSpeed"); f.setAccessible(true); Object v = f.get(e); v.getClass().getMethod("setValue", int.class).invoke(v, 64); }
                me.player().teleportTo(3.5, y + 1, 5.5); me.level().setDayTime(1000);
                for (String i : "iron_ingot 64,andesite 32,iron_nugget 32,copper_ingot 32,charcoal 16,cobblestone 32,cooked_beef 16,sand 64".split(",")) { String[] w = i.split(" "); me.player().getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("minecraft:" + w[0])), Integer.parseInt(w[1]))); }
                me.player().getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("create:zinc_ingot")), 32));
            }
            if (ticks == 160) { brain.setHome(); brain.order(Orders.fromChat("idle 1")); }
            if (ticks == 220) for (String i : List.of("MIX_HOT_1", "PACK_1", "MIX_1", "PRESS_1")) brain.push(new Work.MakeModule(brain, brain.stations.modules.get(i), null, null, null, 0), "test");
            if (ticks % 200 == 0 && ticks > 220) { String l = brain.status() + " | " + brain.stations.toJson(); if (!l.equals(was)) LOG.info("[bench] own: {}", was = l); }
        } catch (Exception e) { LOG.error("[bench] own", e); }
    }
    private int packStep; private String packTold = "";
    /** A backpack with a stack upgrade in the back slot: read, take, put, and stow by itself with a full bag. */
    private void packTest() {
        try {
            int y = 200; var I = net.minecraft.core.registries.BuiltInRegistries.ITEM; var P0 = me.player();
            java.util.function.BiFunction<String, Integer, net.minecraft.world.item.ItemStack> st = (id, n) -> new net.minecraft.world.item.ItemStack(I.get(net.minecraft.resources.ResourceLocation.parse(id)), n);
            if (ticks == 100) {
                for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) put(x, y, z, "minecraft:stone");
                P0.teleportTo(0.5, y + 1, 0.5); me.level().setDayTime(1000); me.level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, me.level().getServer());
                var bp = st.apply("sophisticatedbackpacks:iron_backpack", 1);
                var w = net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper.fromStack(bp);
                w.getContentsUuid(); w.getInventoryHandler();
                if (w.getUpgradeHandler().getSlots() > 0) w.getUpgradeHandler().setStackInSlot(0, st.apply("sophisticatedbackpacks:stack_upgrade_tier_1", 1));
                w.getInventoryHandler().setStackInSlot(0, st.apply("minecraft:iron_ingot", 120)); w.getInventoryHandler().setStackInSlot(1, st.apply("minecraft:andesite", 40));
                String how = System.getProperty("pack");
                if (how.equals("chest")) P0.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, bp); else if (how.equals("bag")) P0.getInventory().setItem(20, bp); else top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(P0).get().setEquippedCurio("back", 0, bp);
                P0.getInventory().add(st.apply("minecraft:cobblestone", 50)); P0.getInventory().add(st.apply("minecraft:gold_ingot", 9));
                LOG.info("[shop] backpack worn as {}: seen {}, slots {}, upgrades {}", how, body.hasPack(), w.getInventoryHandler().getSlots(), w.getUpgradeHandler().getSlots());
            }
            String[] orders = {"scan 8", "withdraw iron_ingot 100", "withdraw andesite 10", "deposit gold_ingot 5"};
            if (ticks < 180 || brain.hasWork() || ticks % 5 != 0) return;
            if (packStep > 0 && packTold.isEmpty()) { packTold = "x"; StringBuilder b = new StringBuilder(); for (String i : List.of("iron_ingot", "andesite", "gold_ingot", "cobblestone")) { int n = 0; for (var q : P0.getInventory().items) if (I.getKey(q.getItem()).getPath().equals(i)) n += q.getCount(); b.append(i).append(" bag ").append(n).append(" known in pack ").append(brain.chests.pack() == null ? -1 : brain.chests.pack().items.getOrDefault("minecraft:" + i, 0)).append("; "); } LOG.info("[shop] after {}: {}", packStep <= orders.length ? orders[packStep - 1] : "full bag", b); }
            if (packStep < orders.length) { packTold = ""; LOG.info("[shop] {} -> {}", orders[packStep], brain.order(Orders.fromChat(orders[packStep]))); packStep++; }
            else if (packStep == orders.length) { packStep++; for (int i = 0; i < 36; i++) if (P0.getInventory().getItem(i).isEmpty()) P0.getInventory().setItem(i, st.apply(i % 2 == 0 ? "minecraft:lapis_lazuli" : "minecraft:redstone", 64)); brain.order(Orders.fromChat("idle 20")); packTold = ""; }
            else if (packStep == orders.length + 1) { packStep++; int e = 0; for (var q : P0.getInventory().items) if (q.isEmpty()) e++; LOG.info("[shop] empty slots after the full bag: {}, pack {}", e, brain.chests.pack() == null ? "?" : brain.chests.pack().items); LOG.info("[shop] OVER"); }
        } catch (Exception e) { LOG.error("[shop]", e); }
    }
    /** A vault and two chests behind Tom's storage terminal: read it, take from it, put into it. */
    private int shopStep; private String shopDid = "";
    private long inVault(String id) { var h = me.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, new net.minecraft.core.BlockPos(0, 202, -4), null); long n = 0; if (h != null) for (int i = 0; i < h.getSlots(); i++) if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(h.getStackInSlot(i).getItem()).toString().equals(id)) n += h.getStackInSlot(i).getCount(); return n; }
    private void shopTest() {
        try {
            int y = 200;
            if (ticks == 100) {
                for (int x = -12; x <= 14; x++) for (int z = -8; z <= 8; z++) { put(x, y, z, "minecraft:stone"); }
                put(0, y + 2, -4, "create:item_vault"); put(0, y + 2, -3, "toms_storage:inventory_connector"); put(0, y + 2, -2, System.getProperty("terminal", "toms_storage:storage_terminal") + "[facing=north]"); put(0, y + 1, -3, "minecraft:stone"); put(0, y + 1, -4, "minecraft:stone");
                me.player().teleportTo(6.5, y + 1, 5.5); me.level().setDayTime(1000);
                for (String i : "cobblestone 50,diamond_pickaxe 1,cooked_beef 16,dirt 64,oak_log 20".split(",")) { String[] w = i.split(" "); me.player().getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(w[0])), Integer.parseInt(w[1]))); }
            }
            if (ticks == 130) {
                var h = me.level().getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, new net.minecraft.core.BlockPos(0, y + 2, -4), null);
                for (String i : "iron_ingot 640,andesite 100,coal 64,gold_ingot 7,iron_sword 2".split(",")) { String[] w = i.split(" "); int n = Integer.parseInt(w[1]); var it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(w[0])); while (n > 0) { int k = Math.min(n, it.getDefaultMaxStackSize()); net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(h, new net.minecraft.world.item.ItemStack(it, k), false); n -= k; } }
                LOG.info("[shop] vault has iron {}, andesite {}", inVault("minecraft:iron_ingot"), inVault("minecraft:andesite"));
            }
            if (ticks > 130 && ticks < 180 && ticks % 10 == 0) { var te = me.level().getBlockEntity(new net.minecraft.core.BlockPos(0, y + 2, -2)); var c = me.level().getBlockEntity(new net.minecraft.core.BlockPos(0, y + 2, -3)); LOG.info("[shop] {} terminal {} lists {} free {} connector {} {}", ticks, te, te.getClass().getMethod("getStacks").invoke(te), te.getClass().getMethod("getFreeCount").invoke(te), c, me.level().getBlockState(new net.minecraft.core.BlockPos(0, y + 2, -2))); }
            if (Boolean.getBoolean("iface")) {
                var L = me.level(); var cp = new net.minecraft.core.BlockPos(8, y + 1, -4); var ip = new net.minecraft.core.BlockPos(7, y + 1, -4);
                if (ticks == 135) {
                    // terminal's connector - cables - interface - cannon
                    for (int x = 1; x <= 6; x++) put(x, y + 2, -3, "toms_storage:inventory_cable"); put(7, y + 2, -3, "toms_storage:inventory_cable"); put(7, y + 1, -3, "toms_storage:inventory_cable"); put(7, y + 1, -4, "toms_storage:inventory_interface"); put(8, y + 1, -4, "create:schematicannon");
                    for (int x = 1; x <= 7; x++) for (int q = 1; q <= 2; q++) { var bp = new net.minecraft.core.BlockPos(x, y + q, -3); var st = L.getBlockState(bp); if (st.isAir()) continue; var up = net.minecraft.world.level.block.Block.updateFromNeighbourShapes(st, L, bp); L.setBlock(bp, up, 3); }
                    var up2 = net.minecraft.world.level.block.Block.updateFromNeighbourShapes(L.getBlockState(ip), L, ip); L.setBlock(ip, up2, 3); L.updateNeighborsAt(ip, L.getBlockState(ip).getBlock());
                }
                if (ticks > 180 && ticks % 40 == 0 && ticks < 500) {
                    var h = L.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, ip, net.minecraft.core.Direction.EAST); long n = 0; int first = -1; if (h != null) for (int i = 0; i < h.getSlots(); i++) if (h.getStackInSlot(i).is(net.minecraft.world.item.Items.IRON_INGOT)) { n += h.getStackInSlot(i).getCount(); if (first < 0) first = i; }
                    var c = (com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity) L.getBlockEntity(cp); if (c != null) c.findInventories();
                    LOG.info("[iface] {} handler {} slots {} iron {} takes {} | cannon sees {} inventories | {} | cable {}", ticks, h == null ? "none" : h.getClass().getSimpleName(), h == null ? 0 : h.getSlots(), n, first < 0 ? "-" : h.extractItem(first, 5, true), c == null ? -1 : c.attachedInventories.size(), L.getBlockState(ip), L.getBlockState(new net.minecraft.core.BlockPos(3, y + 2, -3)));
                }
                if (ticks == 520) LOG.info("[shop] OVER"); return;
            }
            String[] orders = {"scan 40", "withdraw iron_ingot 100", "withdraw andesite 10", "deposit cobblestone 20", "deposit oak_log 20", "craft iron_block 3", "deposit junk", "withdraw gold_ingot 9"};
            if (ticks >= 180 && !brain.hasWork()) {
                if (shopStep > 0 && shopDid.isEmpty()) { shopDid = "x"; StringBuilder b = new StringBuilder(); for (String i : List.of("iron_ingot", "andesite", "cobblestone", "oak_log", "iron_block", "gold_ingot", "dirt")) { int n = 0; for (var q : me.player().getInventory().items) if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(q.getItem()).getPath().equals(i)) n += q.getCount(); b.append(i).append(" bag ").append(n).append(" vault ").append(inVault("minecraft:" + i)).append(" known ").append(brain.chests.total("minecraft:" + i, "minecraft:overworld")).append("; "); } LOG.info("[shop] after {}: {}", orders[shopStep - 1], b); }
                if (shopStep < orders.length) { shopDid = ""; LOG.info("[shop] {} -> {}", orders[shopStep], brain.order(Orders.fromChat(orders[shopStep]))); shopStep++; }
                else if (shopStep == orders.length) { shopStep++; LOG.info("[shop] OVER"); }
            }
        } catch (Exception e) { LOG.error("[shop]", e); }
    }
    /** A real schematic from a real cannon that has nothing but Tom's inventory interface beside it. */
    private net.minecraft.core.BlockPos gun; private int lastPlaced = -1;
    private void printTest() {
        try {
            int y = 200; String f = System.getProperty("print"); var L = me.level(); int oz = 10;
            if (ticks == 100) {
                for (int x = -2; x <= 14; x++) for (int z = -8; z <= 6; z++) put(x, y, z, "minecraft:stone");
                for (int x = -1; x <= 7; x++) for (int z = -1; z <= 5; z++) L.setChunkForced(x, z, true);
                me.player().teleportTo(3.5, y + 1, 3.5); me.player().setInvulnerable(true);
                Map<String, Integer> m = new TreeMap<>(Schem.read(Files.readAllBytes(Path.of("/tmp/parts/" + f + ".nbt"))).materials(brain.cannon::cost)); m.put("minecraft:gunpowder", 40);
                LOG.info("[print] Create says it takes {}", m);
                int n = 0; List<net.minecraft.world.item.ItemStack> all = new ArrayList<>();
                for (var e : m.entrySet()) for (int k = e.getValue(); k > 0; k -= 64) all.add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(e.getKey())), Math.min(64, k)));
                for (int b = 0; b * 27 < all.size(); b++) { var bp = new net.minecraft.core.BlockPos(b, y + 1, -4); put(b, y + 1, -4, "minecraft:barrel[facing=up]"); var c = (net.minecraft.world.Container) L.getBlockEntity(bp); for (int i = 0; i < 27 && b * 27 + i < all.size(); i++) c.setItem(i, all.get(b * 27 + i)); n++; }
                LOG.info("[print] {} stacks in {} barrels", all.size(), n);
                put(0, y + 1, -3, "toms_storage:inventory_connector"); for (int x = 1; x <= 9; x++) put(x, y + 1, -3, "toms_storage:inventory_cable"); put(9, y + 1, -2, "toms_storage:inventory_interface"); put(9, y + 1, -1, "create:schematicannon"); gun = new net.minecraft.core.BlockPos(9, y + 1, -1);
                for (int x = 1; x <= 9; x++) { var bp = new net.minecraft.core.BlockPos(x, y + 1, -3); L.setBlock(bp, net.minecraft.world.level.block.Block.updateFromNeighbourShapes(L.getBlockState(bp), L, bp), 3); }
            }
            if (ticks == 160) {
                Path up = com.simibubi.create.foundation.utility.CreatePaths.UPLOADED_SCHEMATICS_DIR.resolve("Bench"); Files.createDirectories(up); Files.copy(Path.of("/tmp/parts/" + f + ".nbt"), up.resolve(f + ".nbt"), StandardCopyOption.REPLACE_EXISTING);
                var it = com.simibubi.create.content.schematics.SchematicItem.create(L, f + ".nbt", "Bench");
                it.set(com.simibubi.create.AllDataComponents.SCHEMATIC_ANCHOR, new net.minecraft.core.BlockPos(0, y, oz)); it.set(com.simibubi.create.AllDataComponents.SCHEMATIC_DEPLOYED, true);
                var c = (com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity) L.getBlockEntity(gun); c.inventory.setStackInSlot(0, it); c.replaceMode = 2;
                c.state = com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity.State.RUNNING; c.statusMsg = "running"; if (f.contains("_2_")) for (int x = 0; x < 96; x++) for (int z = 0; z < 64; z++) put(x, y - 1, oz + z, "minecraft:stone"); LOG.info("[print] started");
            }
            if (ticks > 160 && ticks % 200 == 0) {
                var c = (com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity) L.getBlockEntity(gun);
                if (c.state == com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity.State.PAUSED && c.missingItem == null && !"noGunpowder".equals(c.statusMsg) || ticks == 400 && c.blocksPlaced == 0) c.state = com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity.State.RUNNING;
                if (ticks % 4000 == 0 || ticks < 1000 || c.statusMsg.equals("finished")) LOG.info("[print] {} ticks: {} {} placed {}/{} fuel {} missing {} next to it {}", ticks, c.state, c.statusMsg, c.blocksPlaced, c.blocksToPlace, c.remainingFuel, c.missingItem, c.attachedInventories.size());
                if (c.statusMsg.equals("finished") || ticks > 160000) {
                    Schem s = Schem.read(Files.readAllBytes(Path.of("/tmp/parts/" + f + ".nbt"))); int ok = 0; Map<String, Integer> bad = new TreeMap<>();
                    for (int[] b : s.blocks) { String want = s.palette.get(b[3]); var st = L.getBlockState(new net.minecraft.core.BlockPos(b[0], y + b[1], oz + b[2])); String is = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).toString(); if (want.startsWith(is)) ok++; else bad.merge(want + " is " + is, 1, Integer::sum); }
                    LOG.info("[print] RESULT {} right, wrong {}", ok, bad); LOG.info("[shop] OVER"); gun = null;
                }
            }
        } catch (Exception e) { LOG.error("[print]", e); }
    }
    private int fixStep;
    /** His cannon, his chest, his schematic in it, but in the wrong place: does the bot see it and put it right? */
    private void fixTest() {
        try {
            int y = 200; String f = "evil_castle_1_floor"; var L = me.level(); var cp = new net.minecraft.core.BlockPos(-10, y + 1, 30);
            if (ticks == 100) {
                for (int x = -24; x <= 10; x++) for (int z = 16; z <= 44; z++) put(x, y, z, "minecraft:stone");
                me.player().teleportTo(-14.5, y + 1, 28.5); me.level().setDayTime(1000); L.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, L.getServer());
                Files.createDirectories(com.simibubi.create.foundation.utility.CreatePaths.SCHEMATICS_DIR); Files.copy(Path.of("/tmp/parts/" + f + ".nbt"), com.simibubi.create.foundation.utility.CreatePaths.SCHEMATICS_DIR.resolve(f + ".nbt"), StandardCopyOption.REPLACE_EXISTING);
                Path up = com.simibubi.create.foundation.utility.CreatePaths.UPLOADED_SCHEMATICS_DIR.resolve("Bench"); Files.createDirectories(up); Files.copy(Path.of("/tmp/parts/" + f + ".nbt"), up.resolve(f + ".nbt"), StandardCopyOption.REPLACE_EXISTING);
                Files.copy(Path.of("/tmp/parts/evil_castle_2_ground_walls.nbt"), com.simibubi.create.foundation.utility.CreatePaths.SCHEMATICS_DIR.resolve("evil_castle_2_ground_walls.nbt"), StandardCopyOption.REPLACE_EXISTING); put(-14, y + 1, 24, "create:schematic_table"); me.player().getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("create:empty_schematic")), 1));
                put(-10, y + 1, 30, "create:schematicannon"); put(-10, y + 1, 29, "minecraft:chest"); ((net.minecraft.world.Container) L.getBlockEntity(cp.north())).setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 64));
                var it = com.simibubi.create.content.schematics.SchematicItem.create(L, f + ".nbt", "Bench");
                it.set(com.simibubi.create.AllDataComponents.SCHEMATIC_ANCHOR, new net.minecraft.core.BlockPos(3, y + 2, 7)); it.set(com.simibubi.create.AllDataComponents.SCHEMATIC_DEPLOYED, true); it.set(com.simibubi.create.AllDataComponents.SCHEMATIC_ROTATION, net.minecraft.world.level.block.Rotation.CLOCKWISE_90);
                ((com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity) L.getBlockEntity(cp)).inventory.setStackInSlot(0, it);
            }
            String[] o = {"build " + f + " 0 " + y + " 10", "cannon check", "cannon fix", "cannon check", "cannon load 0 " + (y + 1) + " 10 evil_castle_2_ground_walls"};
            if (ticks < 180 || ticks % 5 != 0 || brain.hasWork()) { if (fixStep == 1 && ticks > 200 && ticks % 40 == 0) brain.order(Orders.fromChat("stop")); return; }
            cfg.autoGather = false;
            if (fixStep < o.length) { LOG.info("[shop] {} -> {}", o[fixStep], brain.order(Orders.fromChat(o[fixStep]))); fixStep++; }
            else if (fixStep == o.length) { fixStep++; var c = (com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity) L.getBlockEntity(cp); var it = c.inventory.getStackInSlot(0); LOG.info("[shop] file {}", it.get(com.simibubi.create.AllDataComponents.SCHEMATIC_FILE)); LOG.info("[shop] in the cannon {} at {} turned {}, state {}, chest {}", it, it.get(com.simibubi.create.AllDataComponents.SCHEMATIC_ANCHOR), it.get(com.simibubi.create.AllDataComponents.SCHEMATIC_ROTATION), c.state, ((net.minecraft.world.Container) L.getBlockEntity(cp.north())).getItem(0)); LOG.info("[shop] OVER"); }
        } catch (Exception e) { LOG.error("[shop]", e); }
    }
    /** "/bot build" with everything in the stores behind a terminal: does the whole job run? */
    private int castleStep;
    private void castleTest() {
        try {
            int y = 200; String f = System.getProperty("castle"); var L = me.level();
            if (ticks == 100) {
                for (int x = -40; x <= 100; x++) for (int z = -8; z <= 80; z++) for (int q = -3; q <= 0; q++) put(x, y + q, z, "minecraft:stone");
                for (int x = -4; x <= 7; x++) for (int z = -2; z <= 6; z++) L.setChunkForced(x, z, true);
                me.player().teleportTo(-24.5, y + 1, 6.5); me.level().setDayTime(1000); L.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, L.getServer());
                Files.createDirectories(com.simibubi.create.foundation.utility.CreatePaths.SCHEMATICS_DIR); Files.copy(Path.of("/tmp/parts/" + f + ".nbt"), com.simibubi.create.foundation.utility.CreatePaths.SCHEMATICS_DIR.resolve(f + ".nbt"), StandardCopyOption.REPLACE_EXISTING);
                Map<String, Integer> m = new TreeMap<>(Schem.read(Files.readAllBytes(Path.of("/tmp/parts/" + f + ".nbt"))).materials(brain.cannon::cost)); m.put("minecraft:gunpowder", 40); m.put("minecraft:chest", 3); m.put("minecraft:iron_ingot", 30);
                if (Boolean.getBoolean("raw")) { m.remove("minecraft:polished_basalt"); m.remove("minecraft:polished_deepslate"); m.put("minecraft:basalt", 2584); m.put("minecraft:cobbled_deepslate", 4096); m.merge("minecraft:cobblestone", 1400, Integer::sum); m.put("minecraft:spruce_log", 60); }
                m.put("create:schematicannon", 1); m.put("create:schematic_table", 1); m.put("create:empty_schematic", 1); if (Boolean.getBoolean("short")) m.merge("minecraft:polished_basalt", -500, Integer::sum);
                List<net.minecraft.world.item.ItemStack> all = new ArrayList<>();
                for (var e : m.entrySet()) for (int k = e.getValue(); k > 0; k -= 64) all.add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(e.getKey())), Math.min(64, k)));
                for (int b = 0; b * 27 < all.size(); b++) { put(-30 + b, y + 2, -4, "minecraft:barrel[facing=up]"); var c = (net.minecraft.world.Container) L.getBlockEntity(new net.minecraft.core.BlockPos(-30 + b, y + 2, -4)); for (int i = 0; i < 27 && b * 27 + i < all.size(); i++) c.setItem(i, all.get(b * 27 + i)); }
                put(-30, y + 2, -3, "toms_storage:inventory_connector"); put(-30, y + 2, -2, "toms_storage:storage_terminal[facing=north]"); put(-30, y + 1, -3, "minecraft:stone");
                for (String i : "diamond_pickaxe 1,diamond_sword 1,cooked_beef 32,dirt 20".split(",")) { String[] w = i.split(" "); me.player().getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(w[0])), Integer.parseInt(w[1]))); }
            }
            if (ticks == 180) { cfg.autoGather = false; LOG.info("[castle] {}", brain.order(Orders.fromChat("scan 48"))); castleStep = 1; }
            if (Boolean.getBoolean("raw") && ticks > 200 && castleStep >= 1 && castleStep < 10 && !brain.hasWork()) {
                LOG.info("[castle] raw step {} at {} ticks: polished basalt {} deepslate {}", castleStep, ticks, brain.owned(true).getOrDefault("minecraft:polished_basalt", 0), brain.owned(true).getOrDefault("minecraft:polished_deepslate", 0));
                if (castleStep == 1) { castleStep = 5; LOG.info("[castle] {}", brain.order(Orders.fromChat("get polished_basalt 2372"))); }
                else if (castleStep == 5) { castleStep = 6; LOG.info("[castle] {}", brain.order(Orders.fromChat("get polished_deepslate 2012"))); }
                else { castleStep = 11; LOG.info("[shop] OVER"); }
            } else if (ticks > 200 && castleStep == 1 && !brain.hasWork()) { castleStep = 2; LOG.info("[castle] {}", brain.order(Orders.fromChat("build " + f + " 0 " + y + " 10"))); }
            else if (castleStep == 2 && ticks % 40 == 0 && (!brain.hasWork() || ticks > 160000)) {
                castleStep = 3; Schem s = Schem.read(Files.readAllBytes(Path.of("/tmp/parts/" + f + ".nbt"))); int ok = 0; Map<String, Integer> bad = new TreeMap<>();
                for (int[] b : s.blocks) { String want = s.palette.get(b[3]); String is = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(L.getBlockState(new net.minecraft.core.BlockPos(b[0], y + b[1], 10 + b[2])).getBlock()).toString(); if (want.startsWith(is)) ok++; else bad.merge(want + " is " + is, 1, Integer::sum); }
                LOG.info("[castle] RESULT after {} ticks: {} right, wrong {}", ticks, ok, bad); LOG.info("[shop] OVER");
            }
        } catch (Exception e) { LOG.error("[castle]", e); }
    }
    private void tick() {
        if (arena != null) { arenaTick(); return; }
        long t0 = System.nanoTime();
        ticks++;
        eyes.blink(); body.newTick();
        String k = eyes.dimension();
        if (!k.equals(key)) { body.release(); brain.enter(Path.of("memory").toAbsolutePath(), world, k); key = k; }
        if (body.dead()) {
            if (brain.run != Brain.Run.DEAD) { out.clear(); body.release(); body.forget(); var d = me.player().getLastDamageSource(); brain.died(d == null ? "unknown" : d.getMsgId() + (d.getEntity() == null ? "" : " by " + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(d.getEntity().getType()))); deadFor = 0; }
            brain.listen(null);
            if (++deadFor > 60) me.player().live();
            return;
        }
        if (brain.run == Brain.Run.DEAD) brain.respawned();
        // nobody may stand here frozen without anyone noticing
        if (me.player().tickCount != lastCount) { lastCount = me.player().tickCount; frozen = 0; }
        else if (++frozen % 100 == 0) { LOG.warn("[bench] FROZEN: the player has not been ticked for {} ticks at {}, putting it back", frozen, me.player().blockPosition()); me.player().put(me.level(), me.player().position(), me.player().getYRot()); }
        brain.perceive(102, 70, 128);
        brain.listen(null);
        if (ticks == 60) Stage.before(me, LOG);
        if (ticks == 100 && System.getProperty("print") == null && System.getProperty("castle") == null && !Boolean.getBoolean("shop") && System.getProperty("pack") == null && !Boolean.getBoolean("fix") && !Boolean.getBoolean("own") && !Boolean.getBoolean("front")) { LOG.info("plan: {}", start()); }
        if (Boolean.getBoolean("own")) ownTest();
        if (Boolean.getBoolean("shop")) shopTest();
        if (System.getProperty("pack") != null) packTest();
        if (Boolean.getBoolean("fix")) fixTest();
        if (System.getProperty("castle") != null) castleTest();
        if (System.getProperty("print") != null && (gun != null || ticks <= 100)) printTest();
        if (Boolean.getBoolean("front")) frontTest();
        if (ticks > 100 && ticks % 20 == 0) stage.tick(brain, me, LOG);
        copyTest();
        if (brain.run != Brain.Run.RUNNING) { out.clear(); body.release(); }
        else {
            out.clear();
            brain.act(out);
            if (!body.containerOpen()) {
                if (Math.abs(Head.wrap(head.yaw - body.yaw())) > 0.05 || Math.abs(head.pitch - body.pitch()) > 0.05) head.sync(body.yaw(), body.pitch());
                if (out.look) head.aim(out.yaw, out.pitch, out.urgent, out.precise, out.follow, out.planned);
                for (int i = 0; i < 3; i++) head.step(0.05 / 3);
                me.player().setYRot((float) head.yaw); me.player().setXRot((float) Math.max(-90, Math.min(90, head.pitch))); me.player().setYHeadRot((float) head.yaw);
                head.sync(body.yaw(), body.pitch());
            } else head.sync(body.yaw(), body.pitch());
            body.apply(out);
            if (ticks % 100 == 0 && Files.exists(Path.of("trace"))) { traced = 100; try { Files.delete(Path.of("trace")); } catch (java.io.IOException e) { /* again then */ } }
            if (traced > 0) { traced--; var p = me.player(); var c = body.cross(); LOG.info(String.format(Locale.ROOT, "[trace] %.2f %.2f %.2f v%.2f %.2f %.2f g%b w%b y%.0f p%.0f %s%s%s%s%s%s%s%s%s at %s %s slot %d in %s on %s", p.getX(), p.getY(), p.getZ(), p.getDeltaMovement().x, p.getDeltaMovement().y, p.getDeltaMovement().z, p.onGround(), p.isInWater(), p.getYRot(), p.getXRot(), out.fwd ? "W" : "", out.back ? "S" : "", out.left ? "A" : "", out.right ? "D" : "", out.jump ? "J" : "", out.sneak ? "c" : "", out.attackHold ? "L" : "", out.useHold || out.useTap ? "R" : "", out.attackTap ? "l" : "", c, body.dug(), body.selected(), eyes.name(p.blockPosition()), eyes.name(p.blockPosition().below()))); }
        }
        if (ticks % 40 == 0) film.frame(me.level().getGameTime(), me, brain);
        brainNanos += System.nanoTime() - t0;
        if (ticks - sinceTicks >= 12000) {
            double s = (System.nanoTime() - since) / 1e9; long n = ticks - sinceTicks;
            LOG.info(String.format(Locale.ROOT, "[bench] %.1f game hours, %.0fx, bot %.2f ms a tick, all %.2f ms, at %.0f %.0f %.0f %s, hp %.0f food %d armor %d, %s", ticks / 72000.0, n / s / 20, brainNanos / 1e6 / n, s * 1000 / n, body.x(), body.y(), body.z(), key, body.health(), body.food(), body.armor(), brain.status()));
            since = System.nanoTime(); sinceTicks = ticks; brainNanos = 0;
        }
    }
}
