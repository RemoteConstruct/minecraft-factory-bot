package factorybot.bench;

import factorybot.core.*;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The only class that reads the client level. It answers single questions from {@link Vision}, which decides
 * what is really visible before anything is remembered. build.sh fails if any other game class touches the level.
 */
final class Eyes implements WorldEye {
    private final Me mc;
    private final Cells cells;
    private final IdentityHashMap<BlockState, Integer> index = new IdentityHashMap<>();
    private final Map<Integer, BlockState> states = new HashMap<>();
    private final BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
    private LevelChunk chunk;
    private int cx = Integer.MIN_VALUE, cz;
    private int skyDark;

    Eyes(Me mc, Cells cells) { this.mc = mc; this.cells = cells; }

    private final boolean sable = net.neoforged.fml.ModList.get().isLoaded("sable");
    private int shipErrors;
    private Ships ships;
    private final int[] shipCells = new int[32];
    /** A piece of something that moves as a whole stands in this cell just now: a wall nobody digs through, as high as it reaches in there. */
    private int ship(int x, int y, int z) {
        if (ships == null || shipErrors > 4 || ships.none()) return 0;
        try {
            int m = ships.cell(x, y, z);
            if (m == 0) return 0;
            if (shipCells[m] == 0) {
                int q = m & 15; boolean hangs = (q & 1) == 0; float h = hangs ? 1 : (32 - Integer.numberOfLeadingZeros(q)) / 4f;
                shipCells[m] = cells.register(new Cells.Info("factorybot:moving[fill=" + m + "]", q == 15 && m > 15 ? Cells.OPAQUE : Cells.PARTIAL, h, -1, "", false));
            }
            return shipCells[m];
        } catch (RuntimeException | LinkageError e) { if (shipErrors++ == 0) Bench.LOG.warn("Factory Bot cannot see moving blocks", e); return 0; }
    }
    private boolean shipHit(int x, int y, int z, double ox, double oy, double oz, double dx, double dy, double dz) {
        for (double t = Math.max(0, Math.sqrt((x + 0.5 - ox) * (x + 0.5 - ox) + (y + 0.5 - oy) * (y + 0.5 - oy) + (z + 0.5 - oz) * (z + 0.5 - oz)) - 0.9), e = t + 1.8; t < e; t += 0.12) {
            double px = ox + dx * t, py = oy + dy * t, pz = oz + dz * t;
            if (px >= x && px < x + 1 && py >= y && py < y + 1 && pz >= z && pz < z + 1 && ships.point(px, py, pz) > 0) return true;
        }
        return false;
    }

    /** How light the sky is drawn: the client's own sum. */
    private static float dark(ServerLevel l) {
        float f = l.getTimeOfDay(1f), g = 1f - (net.minecraft.util.Mth.cos(f * (float) (Math.PI * 2)) * 2f + 0.2f);
        g = 1f - net.minecraft.util.Mth.clamp(g, 0f, 1f);
        g *= 1f - l.getRainLevel(1f) * 5f / 16f; g *= 1f - l.getThunderLevel(1f) * 5f / 16f;
        return g * 0.8f + 0.2f;
    }
    /** Call at the start of each tick: chunks may have been swapped since. */
    void blink() {
        chunk = null;
        cx = Integer.MIN_VALUE;
        ServerLevel l = mc.level();
        // night: open sky gives less light, the same darkening the game draws
        skyDark = l == null ? 0 : Math.round((1 - dark(l)) * 11 / 0.8f);
        skyDark = Math.max(0, Math.min(11, skyDark));
        if (sable && shipErrors < 5 && l != null && mc.player() != null) try {
            if (ships == null) ships = new Ships(q -> mc.level().getBlockState(q).getCollisionShape(mc.level(), q), q -> mc.level().getBlockState(q).isSolidRender(mc.level(), q));
            ships.look(l, mc.player().getX(), mc.player().getEyeY(), mc.player().getZ());
        } catch (RuntimeException | LinkageError e) { if (shipErrors++ == 0) Bench.LOG.warn("Factory Bot cannot see moving blocks", e); }
    }

    boolean inWorld() { return mc.level() != null && mc.player() != null; }
    String dimension() { return mc.level() == null ? "" : mc.level().dimension().location().toString(); }
    long dayTime() { return mc.level() == null ? 0 : Math.floorMod(mc.level().getDayTime(), 24000L); }
    long gameTime() { return mc.level() == null ? 0 : mc.level().getGameTime(); }
    boolean hasSky() { return mc.level() != null && mc.level().dimensionType().hasSkyLight() && !mc.level().dimensionType().hasFixedTime(); }
    boolean hardcore() { return mc.level() != null && mc.level().getLevelData().isHardcore(); }
    boolean raining() { return mc.level() != null && mc.level().isRaining(); }
    /** Only ever asked about the spot the player is standing in. */
    boolean skyAboveMe() { return mc.level() != null && mc.player() != null && mc.level().canSeeSky(BlockPos.containing(mc.player().getX(), mc.player().getEyeY(), mc.player().getZ())); }
    BlockState state(int cell) { return states.get(cell); }

    private LevelChunk chunk(int x, int z) {
        if (chunk == null || x != cx || z != cz) {
            chunk = mc.level().getChunkSource().getChunkNow(x, z);
            cx = x; cz = z;
        }
        return chunk;
    }

    /** For the hands: about the block under the crosshair. */
    float speed(BlockPos b) { return mc.level().getBlockState(b).getDestroyProgress(mc.player(), mc.level(), b); }
    String name(BlockPos b) { return mc.level().getBlockState(b).toString(); }
    boolean air(BlockPos b) { return mc.level().getBlockState(b).isAir(); }

    @Override public int blockAt(int x, int y, int z) {
        if (mc.level() == null) return -1;
        if (y < mc.level().getMinBuildHeight() || y >= mc.level().getMaxBuildHeight()) return -1;
        LevelChunk c = chunk(x >> 4, z >> 4);
        if (c == null) return -1;
        BlockState s = c.getBlockState(p.set(x, y, z));
        if (ships != null && !ships.none() && s.getCollisionShape(mc.level(), p).isEmpty()) { int q = ship(x, y, z); if (q > 0) return q; p.set(x, y, z); }
        Integer i = index.get(s);
        if (i == null) {
            i = cells.register(describe(s, mc.level(), p.immutable()));
            index.put(s, i);
            states.put(i, s);
        }
        return i;
    }
    /** The map from above, as map mods draw it: the topmost block only. */
    @Override public int[] surface(int x, int z) {
        if (mc.level() == null) return null;
        LevelChunk c = chunk(x >> 4, z >> 4);
        if (c == null) return null;
        int y = c.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
        return y < mc.level().getMinBuildHeight() ? null : new int[] {y, blockAt(x, y, z)};
    }
    @Override public int lightAt(int x, int y, int z) {
        p.set(x, y, z);
        return Math.max(mc.level().getBrightness(LightLayer.BLOCK, p), mc.level().getBrightness(LightLayer.SKY, p) - skyDark);
    }
    @Override public boolean shapeHit(int x, int y, int z, double ox, double oy, double oz, double dx, double dy, double dz) {
        BlockPos b = new BlockPos(x, y, z);
        LevelChunk c = chunk(x >> 4, z >> 4);
        if (c == null) return true;
        try {
            VoxelShape s = c.getBlockState(b).getShape(mc.level(), b);
            if (ship(x, y, z) > 0 && shipHit(x, y, z, ox, oy, oz, dx, dy, dz)) return true;
            if (s.isEmpty()) return false;
            double cx0 = x + 0.5 - ox, cy0 = y + 0.5 - oy, cz0 = z + 0.5 - oz, l = Math.sqrt(cx0 * cx0 + cy0 * cy0 + cz0 * cz0) + 2;
            return s.clip(new Vec3(ox, oy, oz), new Vec3(ox + dx * l, oy + dy * l, oz + dz * l), b) != null;
        } catch (RuntimeException e) { return true; }
    }

    /** The frame the game draws round a block one looks at, for something within arm's reach. */
    double[][] outline(int x, int y, int z) {
        try {
            BlockPos p = new BlockPos(x, y, z);
            LevelChunk c = chunk(x >> 4, z >> 4);
            if (c == null) return null;
            VoxelShape s = c.getBlockState(p).getShape(mc.level(), p, CollisionContext.of(mc.player()));
            if (s.isEmpty()) return null;
            var l = s.toAabbs();
            double[][] r = new double[l.size()][];
            for (int i = 0; i < r.length; i++) { var q = l.get(i); r[i] = new double[] {x + q.minX, y + q.minY, z + q.minZ, x + q.maxX, y + q.maxY, z + q.maxZ}; }
            return r;
        } catch (RuntimeException e) { return null; }
    }
    /** What the crosshair would land on if I turned that way: the very ray the game itself uses, no further than the arm. */
    factorybot.core.Avatar.Cross along(double px, double py, double pz, double reach) {
        try {
            Vec3 eye = mc.player().getEyePosition(), d = new Vec3(px - eye.x, py - eye.y, pz - eye.z).normalize().scale(Math.min(reach, 6));
            var h = mc.level().clip(new net.minecraft.world.level.ClipContext(eye, eye.add(d), net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player()));
            if (h.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return null;
            BlockPos p = h.getBlockPos();
            return new factorybot.core.Avatar.Cross(true, p.getX(), p.getY(), p.getZ(), h.getDirection().get3DDataValue(), 0);
        } catch (RuntimeException e) { return null; }
    }

    private final boolean create = net.neoforged.fml.ModList.get().isLoaded("create");
    private int kineticErrors;
    /** Asked only about blocks that were just looked at: see Brain.seenNow. */
    private net.minecraft.world.level.block.entity.BlockEntity moving(int x, int y, int z) {
        if (!create || kineticErrors > 5 || mc.level() == null) return null;
        LevelChunk c = chunk(x >> 4, z >> 4);
        return c == null ? null : c.getBlockEntity(new BlockPos(x, y, z));
    }
    @Override public double spin(int x, int y, int z) {
        try { var e = moving(x, y, z); return e == null ? Double.NaN : Kinetics.speed(e); }
        catch (RuntimeException | LinkageError t) { if (kineticErrors++ == 0) Bench.LOG.warn("Factory Bot cannot see whether machines turn", t); return Double.NaN; }
    }
    @Override public boolean strained(int x, int y, int z) {
        try { var e = moving(x, y, z); return e != null && Kinetics.strained(e); }
        catch (RuntimeException | LinkageError t) { kineticErrors++; return false; }
    }
    @Override public int level(int x, int y, int z) {
        try { var e = moving(x, y, z); return e == null ? -1 : Kinetics.level(e); }
        catch (RuntimeException | LinkageError t) { kineticErrors++; return -1; }
    }
    @Override public int busy(int x, int y, int z) {
        try { var e = moving(x, y, z); return e == null ? -1 : Kinetics.busy(e); }
        catch (RuntimeException | LinkageError t) { kineticErrors++; return -1; }
    }

    private static final Set<String> HURT = Set.of("fire", "soul_fire", "cactus", "sweet_berry_bush", "wither_rose", "magma_block", "powder_snow", "crushing_wheel", "crushing_wheel_controller", "mechanical_saw", "mechanical_drill");
    private static final Set<String> SLOW = Set.of("cobweb", "soul_sand", "honey_block", "sweet_berry_bush");

    static Cells.Info describe(BlockState s, BlockGetter g, BlockPos at) {
        String text;
        try { text = BlockStateParser.serialize(s); } catch (RuntimeException e) { text = BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString(); }
        try { return describe(s, g, at, text); }
        catch (RuntimeException | LinkageError e) { return new Cells.Info(text, Cells.FULL | Cells.OPAQUE | Cells.MACHINE, 1, -1, "", true); } // odd modded block: treat as a wall
    }
    /** A picture with holes in it or one that light goes through: bars, doors with windows, plants, scaffolding. */
    @SuppressWarnings("deprecation")
    private static boolean holes(BlockState s) {
        try { return net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(s) != net.minecraft.client.renderer.RenderType.solid(); } catch (RuntimeException | LinkageError e) { return false; }
    }
    private static Cells.Info describe(BlockState s, BlockGetter g, BlockPos at, String text) {
        Block b = s.getBlock();
        var key = BuiltInRegistries.BLOCK.getKey(b);
        String id = key.getPath(), ns = key.getNamespace();
        VoxelShape col = s.getCollisionShape(g, at, CollisionContext.empty());
        float h = col.isEmpty() ? 0 : (float) col.max(Direction.Axis.Y);
        int f = 0;
        boolean opaque = s.isSolidRender(g, at), be = s.hasBlockEntity();
        if (s.isAir()) f |= Cells.AIR | Cells.REPLACEABLE;
        if (!col.isEmpty() && Block.isShapeFullBlock(col)) f |= Cells.FULL;
        if (opaque) f |= Cells.OPAQUE;
        boolean water = s.getFluidState().getType().isSame(Fluids.WATER), lava = s.getFluidState().getType().isSame(Fluids.LAVA);
        if (water) f |= Cells.WATER;
        if (lava) f |= Cells.LAVA;
        if (!s.getFluidState().isEmpty() && !water && !lava) f |= Cells.HURT; // oil, acid and other modded fluids: keep out
        // the plate of a ladder is thin: the cell itself is open to climb in
        if ((s.is(BlockTags.CLIMBABLE) || b instanceof LadderBlock) && !(b instanceof TrapDoorBlock) && !id.contains("vine")) { f |= Cells.CLIMB; h = 0; }
        if (id.contains("vine")) h = 0; // hangs in the way, no ladder: most of them end in the air
        if (b instanceof DoorBlock d) { f |= Cells.DOOR; if (!d.type().canOpenByHand()) f |= Cells.LOCKED; }
        if (b instanceof FenceGateBlock) f |= Cells.DOOR;
        if (HURT.contains(id) || (id.equals("campfire") || id.equals("soul_campfire")) && text.contains("lit=true")) f |= Cells.HURT;
        if (SLOW.contains(id)) f |= Cells.SLOW;
        boolean leaves = s.is(BlockTags.LEAVES), glassy = b instanceof HalfTransparentBlock || b instanceof IronBarsBlock || id.contains("glass") || holes(s);
        if (leaves) f |= Cells.LEAVES | Cells.SEMI;
        if (!opaque && !leaves && !glassy && !col.isEmpty()) f |= Cells.PARTIAL;
        if (b instanceof FallingBlock) f |= Cells.GRAVITY;
        if (be && !id.contains("ender_chest") && (id.contains("chest") || id.contains("barrel") || id.contains("shulker_box") || id.contains("crate") || id.contains("cabinet") || id.contains("basket"))) f |= Cells.CONTAINER;
        if (ns.equals("toms_storage") && (id.equals("storage_terminal") || id.equals("crafting_terminal"))) f |= Cells.CONTAINER; // a window into all the chests on its cables
        if (s.is(BlockTags.LOGS)) f |= Cells.LOG;
        if (ns.equals("sophisticatedbackpacks") && id.contains("backpack")) f |= Cells.CONTAINER; // one that stands on the ground
        if (id.endsWith("_ore") || id.equals("ancient_debris")) f |= Cells.ORE;
        if (b instanceof CropBlock c) { f |= Cells.CROP; if (c.isMaxAge(s)) f |= Cells.RIPE; }
        if (b instanceof NetherWartBlock) { f |= Cells.CROP; if (text.contains("age=3")) f |= Cells.RIPE; }
        if (b instanceof StemBlock || b instanceof AttachedStemBlock) f |= Cells.CROP;
        if (id.equals("sweet_berry_bush") && (text.contains("age=2") || text.contains("age=3"))) f |= Cells.RIPE;
        if (b instanceof BedBlock) f |= Cells.BED;
        // the Visual Workbench mod puts a block of its own in the place of every crafting table
        boolean visual = ns.equals("visualworkbench");
        if ((b instanceof CraftingTableBlock || visual) && id.endsWith("crafting_table")) f |= Cells.WORKBENCH;
        if (id.equals("furnace") && ns.equals("minecraft") || ns.equals("quark") && (id.equals("deepslate_furnace") || id.equals("blackstone_furnace"))) f |= Cells.FURNACE;
        if (s.canBeReplaced()) f |= Cells.REPLACEABLE;
        if (s.getLightEmission() > 0) f |= Cells.LIGHT;
        if (be || b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock || b instanceof ButtonBlock || b instanceof LeverBlock || b instanceof BedBlock
                || b instanceof CraftingTableBlock || b instanceof AnvilBlock || b instanceof StonecutterBlock || b instanceof GrindstoneBlock || b instanceof RepeaterBlock || b instanceof ComparatorBlock) f |= Cells.INTERACT;
        if (b instanceof StairBlock) f |= Cells.STAIR;
        if (id.contains("spawner")) f |= Cells.SPAWNER;
        if (id.equals("nether_portal") || id.equals("end_portal") || id.equals("end_portal_frame")) f |= Cells.PORTAL;
        // walking into a portal by accident would be a nasty surprise
        if (id.endsWith("_portal")) f |= Cells.HURT;
        if (id.endsWith("pointed_dripstone") && text.contains("vertical_direction=up")) f |= Cells.HURT; // every hop on a spike costs health
        if (be && !visual && (f & (Cells.CONTAINER | Cells.FURNACE | Cells.BED | Cells.SPAWNER)) == 0 || ns.startsWith("create") && !id.endsWith("_ore") && !Names.natural(key.toString())) f |= Cells.MACHINE;
        String tool = s.is(BlockTags.MINEABLE_WITH_PICKAXE) ? "pickaxe" : s.is(BlockTags.MINEABLE_WITH_AXE) ? "axe" : s.is(BlockTags.MINEABLE_WITH_SHOVEL) ? "shovel" : s.is(BlockTags.MINEABLE_WITH_HOE) ? "hoe" : "";
        return new Cells.Info(text, f, h, s.getDestroySpeed(g, at), tool, s.requiresCorrectToolForDrops());
    }

    private final Set<EntityType<?>> learnt = new HashSet<>();
    /** What the game says about each kind of creature in this pack, for the table of how they fight. */
    static String bestiary() {
        StringBuilder b = new StringBuilder("[");
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
            if (!net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(t)) continue;
            var a = net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) t);
            if (b.length() > 1) b.append(",\n");
            b.append(String.format(java.util.Locale.ROOT, "{\"id\":\"%s\",\"group\":\"%s\",\"hp\":%.1f,\"damage\":%.1f,\"armor\":%.1f,\"speed\":%.3f,\"w\":%.2f,\"h\":%.2f}", BuiltInRegistries.ENTITY_TYPE.getKey(t), t.getCategory().getName(),
                    stat(a, net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH), stat(a, net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE), stat(a, net.minecraft.world.entity.ai.attributes.Attributes.ARMOR), stat(a, net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED), t.getWidth(), t.getHeight()));
        }
        return b.append("]").toString();
    }
    private static double stat(net.minecraft.world.entity.ai.attributes.AttributeSupplier a, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> k) { return a.hasAttribute(k) ? a.getBaseValue(k) : 0; }
    @SuppressWarnings("unchecked")
    @Override public List<Sighting> entities(double range) {
        List<Sighting> out = new ArrayList<>();
        Player me = mc.player();
        if (mc.level() == null || me == null) return out;
        double r2 = range * range;
        for (Entity e : mc.level().getAllEntities()) {
            if (e == me || e.isRemoved() || e.isSpectator() || e.distanceToSqr(me) > r2 || e.isInvisibleTo(me) || e.isPassengerOfSameVehicle(me)) continue;
            Sighting s = new Sighting();
            if (e instanceof ItemEntity i) {
                s.item = true;
                s.detail = BuiltInRegistries.ITEM.getKey(i.getItem().getItem()).toString();
            } else if (e instanceof LivingEntity l && !(e instanceof ArmorStand)) {
                if (l.isDeadOrDying()) continue;
                s.health = l.getHealth(); s.most = l.getMaxHealth(); s.armor = l.getArmorValue();
                s.pack = BuiltInRegistries.ITEM.getKey(l.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).getItem()).getPath().contains("backpack");
                s.player = e instanceof Player;
                if (s.player) s.detail = e.getScoreboardName();
                s.hostile = !s.player && (e instanceof Enemy || e.getType().getCategory() == MobCategory.MONSTER);
                if (s.hostile && learnt.add(e.getType())) {
                    var a = net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(e.getType()) ? net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) e.getType()) : null;
                    if (a != null) Threats.learn(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), stat(a, net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE), stat(a, net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH), stat(a, net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED), e instanceof net.minecraft.world.entity.monster.RangedAttackMob);
                }
                s.animal = e instanceof Animal && !s.hostile;
                s.baby = l.isBaby();
                s.tame = e instanceof OwnableEntity o && o.getOwnerUUID() != null;
                s.targetingMe = e instanceof Mob m && m.isAggressive() && e.distanceToSqr(me) < 900 || e instanceof EnderMan en && en.isCreepy();
                s.thrower = l.getMainHandItem().getItem() instanceof net.minecraft.world.item.TridentItem;
                s.drawing = l.isUsingItem() && (s.thrower || l.getUseItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem)
                        || l.getMainHandItem().getItem() instanceof net.minecraft.world.item.CrossbowItem && net.minecraft.world.item.CrossbowItem.isCharged(l.getMainHandItem());
                s.swelling = e instanceof Creeper c && (c.getSwellDir() > 0 || c.getSwelling(1f) > 0.05f);
            } else if (BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals("corpse:corpse")) s.silent = true; // our own body, from the Corpse mod
            else if (e instanceof net.minecraft.world.entity.vehicle.Boat && e.getPassengers().isEmpty()) s.silent = true;
            else if (e.blocksBuilding) { s.silent = true; if (!e.getPassengers().isEmpty()) s.detail = "taken"; } // a stand, a cart, a crystal: harmless, but no block goes in where it is. The game itself says which ones
            else continue;
            boolean body = !s.item && !(e instanceof LivingEntity);
            s.id = e.getId();
            s.type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
            s.x = e.getX(); s.y = e.getY(); s.z = e.getZ();
            s.vx = e.getX() - e.xo; s.vz = e.getZ() - e.zo;
            s.width = e.getBbWidth(); s.height = e.getBbHeight();
            if (body) {
                // lies on its side: the middle is not where its feet are. Ours when it has our name on it
                var box = e.getBoundingBox();
                s.x = (box.minX + box.maxX) / 2; s.z = (box.minZ + box.maxZ) / 2; s.height = (float) (box.maxY - box.minY);
                s.tame = e.getDisplayName().getString().contains(me.getScoreboardName());
            }
            s.named = e.hasCustomName();
            s.silent = e.isSilent() || e.isCrouching();
            s.moving = s.vx * s.vx + s.vz * s.vz > 1e-4;
            out.add(s);
        }
        return out;
    }
}
