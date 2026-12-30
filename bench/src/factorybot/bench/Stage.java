package factorybot.bench;

import factorybot.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;

/** Begins in the middle: the bot finds its own home, then gets what it would have by the wanted step, and the plan goes on from there. */
final class Stage {
    static final String STEP = System.getProperty("stage", "");
    private static final boolean RICH = STEP.startsWith("rich");
    private boolean done = STEP.isEmpty() || RICH;
    private static final String GEAR = "diamond_pickaxe 1,diamond_sword 1,diamond_axe 1,diamond_shovel 1,diamond_hammer=justhammers 1,cooked_beef 48,torch 32,crafting_table 1,oak_log 32,cobblestone 64,water_bucket 1,wheat_seeds 32";
    /** Begins at the first step, but dressed in diamonds as somebody who has played for a while; "rich_cold" somewhere in the snow. */
    static void before(Me me, org.slf4j.Logger log) {
        if (!RICH) return;
        var p = me.player(); var level = p.serverLevel();
        if (STEP.endsWith("cold")) {
            var f = level.findClosestBiome3d(h -> h.is(net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS), p.blockPosition(), 6400, 32, 64);
            if (f == null) log.warn("[stage] no snowy plains here");
            else {
                int x = f.getFirst().getX(), z = f.getFirst().getZ(); level.getChunk(x >> 4, z >> 4);
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                p.teleportTo(level, x + 0.5, y + 0.2, z + 0.5, 0, 0);
                p.setRespawnPosition(level.dimension(), new net.minecraft.core.BlockPos(x, y, z), 0, true, false);
                log.info("[stage] in the snow at {} {} {}", x, y, z);
            }
        }
        ServerGive(me, GEAR);
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET)); p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS)); p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS)); p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
    }
    private static final String BASE = "iron_pickaxe 1,iron_pickaxe 1,iron_sword 1,iron_axe 1,iron_shovel 1,cooked_beef 48,cobblestone 64,cobblestone 64,oak_log 64,torch 64,coal 32,white_bed 1,water_bucket 1,crafting_table 1,stick 16,iron_ingot 64,wheat_seeds 32";
    private static final String NETHER = "diamond_pickaxe 1,obsidian 14,flint_and_steel 1,golden_helmet 1,bow 1,arrow 64";
    private static final String CANNON = "iron_ingot 32,andesite 64,kelp 16,oak_log 32,gunpowder 8,redstone 16,flint 8,andesite_alloy=create 32,raw_zinc=create 16";
    private static final String HOT = "blaze_burner=create 2,blaze_rod 4,quartz 48,soul_sand 8,glowstone_dust 32,netherrack 64,andesite_alloy=create 64,raw_copper 64,raw_zinc=create 48,raw_gold 16,gunpowder 16,redstone 32";
    void tick(Brain b, Me me, org.slf4j.Logger log) {
        if (done || !b.plan.finished.contains("home")) return;
        done = true;
        int k = -1; for (int i = 0; i < b.plan.steps.size(); i++) if (b.plan.steps.get(i).id.equals(STEP)) k = i;
        if (k < 0) { log.warn("[stage] there is no step {}", STEP); return; }
        for (int i = 0; i < k; i++) b.plan.finished.add(b.plan.steps.get(i).id);
        boolean bare = STEP.equals("stock1"); // that step is about getting the iron
        ServerGive(me, bare ? BASE.replace(",iron_ingot 64", "") : BASE);
        ServerGive(me, k > at(b, "blaze") ? HOT + "," + NETHER : k > at(b, "food2") ? NETHER + ",empty_blaze_burner=create 2" : bare ? CANNON.replace("iron_ingot 32,", "") : CANNON);
        var p = me.player();
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET)); p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS)); p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS)); p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        try { b.order(Orders.fromChat("plan stop")); log.info("[stage] {} steps taken as done, on with {}: {}", k, STEP, b.order(Orders.fromChat("plan start"))); } catch (Orders.Bad e) { log.warn("[stage] {}", e.getMessage()); }
    }
    private static int at(Brain b, String id) { for (int i = 0; i < b.plan.steps.size(); i++) if (b.plan.steps.get(i).id.equals(id)) return i; return 999; }
    private static void ServerGive(Me me, String list) {
        for (String s : list.split(",")) {
            String[] w = s.split(" "), n = w[0].split("=");
            Item i = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(n.length > 1 ? n[1] : "minecraft", n[0]));
            ItemStack q = new ItemStack(i, Math.min(Integer.parseInt(w[1]), i.getDefaultMaxStackSize()));
            if (!me.player().getInventory().add(q)) me.player().drop(q, false);
        }
    }
}
