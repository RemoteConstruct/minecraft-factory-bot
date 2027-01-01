package factorybot.bench;

import net.minecraft.world.level.EmptyBlockGetter;
import factorybot.core.*;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;

/** The fake player's hands and senses. The senses are the text of the real Body; the hands do what the keys do in the client. Made by derive.py. */
final class Body implements Avatar {
    private final Me me; private final Eyes eyes; private final Cells cells;
    Body(Me me, Eyes eyes, Cells cells) { this.me = me; this.eyes = eyes; this.cells = cells; }
    private Me.Fake pl() { return me.player(); }
    public double x() { return pl().getX(); } public double y() { return pl().getY(); } public double z() { return pl().getZ(); }
    public double eyeY() { return pl().getEyeY(); }
    public double vy() { return pl().getDeltaMovement().y; }
    public float yaw() { return pl().getYRot(); } public float pitch() { return pl().getXRot(); }
    private static java.lang.reflect.Field bites;
    private static boolean noField;
    private int hookIn;
    public int fishing() {
        var h = pl().fishing;
        if (h == null || h.isRemoved()) { hookIn = 0; return 0; }
        if (!h.isInWater()) { return hookIn > 20 ? 2 : 1; }
        hookIn++;
        if (!noField) try {
            if (bites == null) { bites = net.minecraft.world.entity.projectile.FishingHook.class.getDeclaredField("biting"); bites.setAccessible(true); }
            return bites.getBoolean(h) ? 3 : 2;
        } catch (ReflectiveOperationException | RuntimeException e) { noField = true; }
        return hookIn > 30 && h.getDeltaMovement().y < -0.12 ? 3 : 2; // the float goes under
    }
    public boolean onGround() { return pl().onGround(); }
    public boolean inWater() { return pl().isInWater(); }
    public boolean eyesInWater() { return pl().isEyeInFluid(FluidTags.WATER); }
    public boolean inLava() { return pl().isInLava(); }
    public boolean buried() { return pl().isInWall(); }
    public boolean freezing() { return pl().isInPowderSnow || pl().wasInPowderSnow; }
    public boolean onFire() { return pl().isOnFire(); }
    public boolean bumped() { return pl().horizontalCollision; }
    public boolean swimming() { return pl().isSwimming(); }
    public boolean climbing() { return pl().onClimbable(); }
    public float health() { return pl().getHealth(); } public float maxHealth() { return pl().getMaxHealth(); }
    public int food() { return pl().getFoodData().getFoodLevel(); }
    public float saturation() { return pl().getFoodData().getSaturationLevel(); }
    public int air() { return pl().getAirSupply(); } public int maxAir() { return pl().getMaxAirSupply(); }
    public int armor() { return pl().getArmorValue(); }
    public boolean dead() { return pl().isDeadOrDying(); }
    public boolean sleeping() { return pl().isSleeping(); }
    public boolean usingItem() { return pl().isUsingItem(); }
    public boolean riding() { return pl().isPassenger(); }
    @Override public float boatYaw() { var v = pl().getVehicle(); return v == null ? yaw() : v.getYRot(); }
    public float charge() { return pl().getAttackStrengthScale(0f); }
    public double reach() { return pl().blockInteractionRange(); }
    public int selected() { return pl().getInventory().selected; }
    public String effects() { StringJoiner j = new StringJoiner(" "); for (var e : pl().getActiveEffects()) j.add(e.getEffect().unwrapKey().map(k -> k.location().toString()).orElse("?") + ":" + e.getDuration()); return j.toString(); }
    public boolean blinded() { return pl().hasEffect(MobEffects.BLINDNESS) || pl().hasEffect(MobEffects.DARKNESS); }
    public boolean openSky() { return eyes.skyAboveMe(); }
    @Override public boolean silent() { var c = mc.hasSingleplayerServer() ? null : mc.getConnection(); return c != null && c.getConnection() != null && c.getConnection().getAverageReceivedPackets() < 1.5f; }
    public long dayTime() { return eyes.dayTime(); } public long gameTime() { return eyes.gameTime(); }
    public String dimension() { return eyes.dimension(); } public boolean hasSky() { return eyes.hasSky(); } public boolean raining() { return eyes.raining(); }
    public int attacker() {
        var d = pl().getLastDamageSource(); // cleared by the game after two seconds
        return d == null || d.getEntity() == null || d.getEntity() == pl() ? -1 : d.getEntity().getId();
    }

    public boolean hasPack() { return pl() != null && Packs.on(pl()); }

    // --- items
    private static final Set<String> SCRAP = Set.of("cobblestone", "cobbled_deepslate", "dirt", "netherrack", "diorite", "granite", "tuff", "blackstone", "end_stone", "stone", "deepslate");
    private record Known(ItemStack ref, int count, int damage, ItemView view) {}
    private final Known[] cache = new Known[41];
    private List<ItemView> bag = List.of();
    private long bagTick = -1;

    /** Rebuilt at most once a tick, and only stacks that changed. */
    void newTick() { bagTick = -1; shown = null; }
    /** What a storage terminal showed this tick: a big store is not counted over and over. */
    private MenuView shown;
    public List<ItemView> bag() {
        if (bagTick >= 0 && !bag.isEmpty()) return bag;
        List<ItemView> l = new ArrayList<>(41);
        Inventory inv = pl() == null ? null : pl().getInventory();
        for (int i = 0; i < 41; i++) {
            ItemStack s = inv == null ? ItemStack.EMPTY : inv.getItem(i);
            if (s.isEmpty()) { cache[i] = null; l.add(ItemView.EMPTY); continue; }
            Known k = cache[i];
            if (k == null || k.ref != s || k.count != s.getCount() || k.damage != s.getDamageValue()) cache[i] = k = new Known(s, s.getCount(), s.getDamageValue(), view(s, i));
            l.add(k.view);
        }
        bag = l;
        bagTick = 1;
        return l;
    }
    static ItemView view(ItemStack s, int slot) {
        if (s.isEmpty()) return ItemView.EMPTY;
        ItemView v = new ItemView();
        v.slot = slot; v.count = s.getCount(); v.max = s.getMaxStackSize(); v.damage = s.getDamageValue(); v.maxDamage = s.getMaxDamage(); v.enchanted = s.isEnchanted();
        var key = BuiltInRegistries.ITEM.getKey(s.getItem());
        v.id = key.toString();
        var food = s.get(DataComponents.FOOD);
        if (food != null) {
            v.nutrition = food.nutrition(); v.saturation = food.saturation();
            try { v.riskyFood = food.effects().stream().anyMatch(e -> e.effect().getEffect().value().getCategory() == MobEffectCategory.HARMFUL); } catch (RuntimeException e) { v.riskyFood = true; }
            String p = key.getPath();
            if (p.contains("chorus") || p.contains("suspicious") || p.contains("enchanted_golden") || key.getNamespace().equals("addictives")) v.riskyFood = true;
        }
        v.isBlock = s.getItem() instanceof BlockItem;
        v.kind = v.id.startsWith("justhammers:") ? "hammer" /* takes nine blocks at a time: never by accident */ : s.is(ItemTags.PICKAXES) ? "pickaxe" : s.is(ItemTags.AXES) ? "axe" : s.is(ItemTags.SHOVELS) ? "shovel" : s.is(ItemTags.HOES) ? "hoe" : s.is(ItemTags.SWORDS) ? "sword"
                : s.getItem() instanceof ShieldItem ? "shield" : s.is(ItemTags.BEDS) ? "bed" : key.getPath().equals("torch") ? "torch" : "";
        v.building = v.isBlock && (key.getNamespace().equals("minecraft") && SCRAP.contains(key.getPath()) || key.getPath().matches("coarse_dirt|soul_soil|basalt|(soul_)?sandstone|cobbled_(blackstone|basalt)")) && s.getItem() instanceof BlockItem q && q.getBlock().defaultBlockState().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO);
        double[] a = {1, 4};
        var mods = s.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        if (v.maxDamage > 0) mods.forEach(EquipmentSlot.MAINHAND, (attr, m) -> {
            if (attr.is(Attributes.ATTACK_DAMAGE)) a[0] += m.amount();
            if (attr.is(Attributes.ATTACK_SPEED)) a[1] += m.amount();
        });
        v.attack = a[0]; v.attackSpeed = Math.max(0.25, a[1]);
        return v;
    }

    @Override public double[][] boxes(int x, int y, int z) { return Math.abs(x + 0.5 - x()) > 7 || Math.abs(z + 0.5 - z()) > 7 || Math.abs(y + 0.5 - eyeY()) > 7 ? null : eyes.outline(x, y, z); }
    @Override public Cross trace(double px, double py, double pz) { return eyes.along(px, py, pz, reach()); }
    private ItemStack stack(int slot) { return slot < 0 ? ItemStack.EMPTY : pl().getInventory().getItem(slot); }
    public double digTicks(int cell, int slot) {
        Cells.Info i = cells.info(cell);
        if (i.hardness < 0) return 1e9;
        if (i.hardness == 0) return 1;
        BlockState s = eyes.state(cell);
        ItemStack t = stack(slot);
        double speed = s != null ? Math.max(1, t.getDestroySpeed(s)) : 1;
        double ticks = i.hardness * (harvests(cell, slot) ? 30 : 100) / speed;
        return Math.max(1, eyesInWater() ? ticks * 5 : ticks);
    }
    public boolean harvests(int cell, int slot) {
        BlockState s = eyes.state(cell);
        if (s == null) return !cells.info(cell).needsTool;
        return !s.requiresCorrectToolForDrops() || stack(slot).isCorrectToolForDrops(s);
    }

    public boolean harvestsWith(int cell, String itemId) {
        BlockState s = eyes.state(cell);
        var id = net.minecraft.resources.ResourceLocation.tryParse(itemId);
        if (s == null || id == null || !BuiltInRegistries.ITEM.containsKey(id)) return false;
        return !s.requiresCorrectToolForDrops() || new ItemStack(BuiltInRegistries.ITEM.get(id)).isCorrectToolForDrops(s);
    }

    public void select(int h) { if (h >= 0 && h < 9) pl().getInventory().selected = h; }

    public MenuView menu() {
        if (pl() == null || !containerOpen()) return null;
        AbstractContainerMenu m = pl().containerMenu;
        if (shown != null && shown.id == m.containerId) return shown;
        MenuView v = new MenuView();
        v.id = m.containerId;
        v.kind = m instanceof InventoryMenu ? "inventory" : m instanceof CraftingMenu ? "crafting" : m instanceof AbstractFurnaceMenu ? "furnace" : m instanceof ChestMenu || m instanceof ShulkerBoxMenu ? "chest" : m instanceof net.minecraft.world.inventory.StonecutterMenu ? "stonecutter" : m instanceof net.minecraft.world.inventory.SmithingMenu ? "smithing" : Chipped.is(m) ? "chipped" : "other";
        v.title = me.title;
        Arrays.fill(v.mine, -1);
        int own = m.slots.size();
        for (int i = 0; i < m.slots.size(); i++) {
            Slot s = m.slots.get(i);
            v.slots.add(view(s.getItem(), i));
            if (s.container instanceof Inventory && s.getContainerSlot() < 36) { v.mine[s.getContainerSlot()] = i; own = Math.min(own, i); }
        }
        v.own = own;
        v.carried = view(m.getCarried(), -1);
        if (m.getClass().getName().startsWith("net.p3pp3rf1y.sophisticatedbackpacks.")) { v.kind = "chest"; v.pack = Packs.mine(m); if (v.pack) { Packs.cutter(m, v, Body::view); Packs.grid(m, v, Body::view); Packs.tanks(m, v); } for (int i = 0; i < own; i++) { ItemStack t = m.slots.get(i).getItem(); if (t.getMaxStackSize() > 1 && !t.isEmpty()) v.deep = Math.max(v.deep, m.slots.get(i).getMaxStackSize(t) / t.getMaxStackSize()); } }
        toms = Toms.of(m, toms);
        if (toms != null) { toms.fill(v, Body::view); shown = v; }
        return v;
    }
    @Override public int[] emitter() {
        if (!containerOpen() || !pl().containerMenu.getClass().getName().endsWith(".LevelEmitterMenu")) return null;
        try { Object m = pl().containerMenu; return new int[] {m.getClass().getField("count").getInt(m), m.getClass().getField("lessThan").getBoolean(m) ? 1 : 0}; } catch (ReflectiveOperationException e) { FactoryBot.LOG.warn("Level emitter", e); return null; }
    }
    @Override public boolean setEmitter(int count, boolean less) {
        int[] is = emitter(); if (is == null || mc.screen == null) return false;
        boolean box = false, button = false;
        for (var w : List.copyOf(mc.screen.children())) {
            if (w instanceof net.minecraft.client.gui.components.EditBox e) { box = true; if (!e.getValue().equals("" + count)) { mc.screen.mouseClicked(e.getX() + 3, e.getY() + 3, 0); e.setValue("" + count); } }
            else if (w instanceof net.minecraft.client.gui.components.AbstractWidget a && w.getClass().getSimpleName().equals("ToggleButton")) try { button = true; if ((boolean) w.getClass().getMethod("getState").invoke(w) != less) mc.screen.mouseClicked(a.getX() + a.getWidth() / 2.0, a.getY() + a.getHeight() / 2.0, 0); } catch (ReflectiveOperationException x) { FactoryBot.LOG.warn("Level emitter", x); return false; }
        }
        return box && button;
    }
    @Override public void tank(int index) { if (containerOpen() && mc.getConnection() != null) { Packs.tank(pl().containerMenu, index, mc.getConnection()); newTick(); } }
    private Toms toms;
    /** The terminal that is open now, or null. */
    private Toms shop() { return toms = containerOpen() ? Toms.of(pl().containerMenu, toms) : null; }
    /** All that a storage terminal lists while it is open, or null. Read off the screen's own list; by name, since the mod may not be there. */
    java.util.Map<String, Integer> terminal() {
        if (!containerOpen()) return null;
        Object m = pl().containerMenu;
        for (Class<?> c = m.getClass(); c != null; c = c.getSuperclass()) if (c.getName().endsWith(".StorageTerminalMenu")) try {
            java.util.List<?> l = (java.util.List<?>) c.getField("itemListClient").get(m), k = (java.util.List<?>) c.getField("itemList").get(m);
            if (l == null || k != null && k.size() > l.size()) l = k;
            java.util.Map<String, Integer> r = new java.util.TreeMap<>();
            if (l != null) for (Object o : new java.util.ArrayList<>(l)) if (o != null) {
                ItemStack s = (ItemStack) o.getClass().getMethod("getStack").invoke(o); long n = (Long) o.getClass().getMethod("getQuantity").invoke(o);
                if (!s.isEmpty() && n > 0) r.merge(view(s, -1).id, (int) Math.min(1000000, n), Integer::sum);
            }
            return r;
        } catch (ReflectiveOperationException | RuntimeException e) { return null; }
        return null;
    }
    // --- screens, as the server sees them
    private boolean bagOpen;
    boolean containerOpen() { return bagOpen || pl() != null && pl().containerMenu != pl().inventoryMenu; }
    public void openInventory() { if (!containerOpen()) { bagOpen = true; me.title = "Crafting"; } }
    public void openPack() { if (!containerOpen()) try { var c = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.network.BackpackOpenPayload"); var m = c.getDeclaredMethod("findAndOpenFirstBackpack", net.minecraft.world.entity.player.Player.class); m.setAccessible(true); m.invoke(null, pl()); newTick(); } catch (ReflectiveOperationException e) { Bench.LOG.error("backpack", e); } }
    public void closeMenu() { if (!containerOpen()) return; bagOpen = false; pl().doCloseContainer(); newTick(); }
    public void click(int slot, int button, Click type) {
        if (!containerOpen()) return;
        AbstractContainerMenu m = pl().containerMenu;
        Toms q = shop();
        if (q != null && slot >= 0) { if (slot < q.size()) { q.click(slot, button, type); m.broadcastChanges(); newTick(); return; } slot -= q.size(); }
        if (slot != -999 && (slot < 0 || slot >= m.slots.size())) return;
        m.clicked(slot, button, type == Click.QUICK ? ClickType.QUICK_MOVE : type == Click.THROW ? ClickType.THROW : ClickType.PICKUP, pl());
        m.broadcastChanges();
        newTick();
    }
    @Override public boolean cut(String result) {
        if (!containerOpen() || !(pl().containerMenu instanceof net.minecraft.world.inventory.StonecutterMenu m)) return false;
        var l = m.getRecipes();
        for (int i = 0; i < l.size(); i++) if (BuiltInRegistries.ITEM.getKey(l.get(i).value().getResultItem(pl().registryAccess()).getItem()).toString().equals(result)) { m.clickMenuButton(pl(), i); m.broadcastChanges(); newTick(); return true; }
        return false;
    }
    public void swap(int slot, int hotbar) {
        if (!containerOpen() || slot < 0 || hotbar < 0 || hotbar > 8 && hotbar != 40) return;
        Toms q = shop(); if (q != null) { slot -= q.size(); if (slot < 0) return; }
        pl().containerMenu.clicked(slot, hotbar, ClickType.SWAP, pl()); pl().containerMenu.broadcastChanges(); newTick();
    }

    // --- looking
    private HitResult hit;
    /** The crosshair: the client's own pick. */
    private void pick() {
        double br = pl().blockInteractionRange(), er = pl().entityInteractionRange(), far = Math.max(br, er);
        Vec3 from = pl().getEyePosition(1f), dir = pl().getViewVector(1f), to = from.add(dir.scale(far));
        HitResult h = pl().pick(far, 1f, false);
        double d = h.getLocation().distanceToSqr(from), lim = h.getType() != HitResult.Type.MISS ? d : far * far, l = Math.sqrt(lim);
        EntityHitResult e = ProjectileUtil.getEntityHitResult(pl(), from, from.add(dir.scale(l)), pl().getBoundingBox().expandTowards(dir.scale(l)).inflate(1), x -> !x.isSpectator() && x.isPickable(), lim);
        if (e != null && e.getLocation().distanceToSqr(from) < lim) hit = e.getLocation().closerThan(from, er) ? e : null;
        else hit = h.getType() != HitResult.Type.MISS && h.getLocation().closerThan(from, br) ? h : null;
    }
    public Cross cross() {
        if (hit instanceof EntityHitResult e) return new Cross(false, 0, 0, 0, 0, e.getEntity().getId());
        if (hit instanceof BlockHitResult b) { var p = b.getBlockPos(); return new Cross(true, p.getX(), p.getY(), p.getZ(), b.getDirection().get3DDataValue(), 0); }
        return null;
    }

    // --- mining
    private BlockPos digging; private float done; private int rest, miss, useWait, seq;
    private ItemStack with = ItemStack.EMPTY;
    public double progress(int x, int y, int z) { return digging == null ? 0 : digging.getX() == x && digging.getY() == y && digging.getZ() == z ? done : 0; }
    String dug() { return digging == null ? "-" : digging.toShortString() + String.format(java.util.Locale.ROOT, " %.2f", done); }
    public int cracks() { return digging == null ? -1 : (int) (done * 10) - 1; }
    private void drop() { if (digging != null) act(Action.ABORT_DESTROY_BLOCK, digging, Direction.DOWN); digging = null; done = 0; }
    private void act(Action a, BlockPos p, Direction f) { pl().gameMode.handleBlockBreakAction(p, a, f, pl().serverLevel().getMaxBuildHeight(), ++seq); }
    private void begin(BlockPos p, Direction f) {
        drop();
        float one = eyes.speed(p);
        act(Action.START_DESTROY_BLOCK, p, f);
        if (one >= 1) { digging = null; return; }
        digging = p; done = 0; with = pl().getMainHandItem();
    }
    private void dig(BlockPos p, Direction f) {
        if (rest > 0) { rest--; return; }
        if (!p.equals(digging) || !ItemStack.isSameItem(with, pl().getMainHandItem())) { if (eyes.air(p)) return; begin(p, f); return; }
        if (eyes.air(p)) { digging = null; done = 0; return; }
        done += eyes.speed(p);
        if (done >= 1) { act(Action.STOP_DESTROY_BLOCK, p, f); digging = null; done = 0; rest = 5; }
    }

    // --- using
    private void use() {
        if (digging != null) return;
        useWait = 4;
        for (InteractionHand h : InteractionHand.values()) {
            ItemStack s = pl().getItemInHand(h);
            if (hit instanceof EntityHitResult e) {
                Entity t = e.getEntity();
                InteractionResult r = t.interactAt(pl(), e.getLocation().subtract(t.position()), h);
                if (!r.consumesAction()) r = pl().interactOn(t, h);
                if (r.consumesAction()) { if (r.shouldSwing()) pl().swing(h); newTick(); return; }
            } else if (hit instanceof BlockHitResult b) {
                InteractionResult r = pl().gameMode.useItemOn(pl(), pl().serverLevel(), s, h, b);
                newTick();
                if (r.consumesAction()) { if (r.shouldSwing()) pl().swing(h); return; }
                if (r == InteractionResult.FAIL) return;
            }
            if (!s.isEmpty() && pl().gameMode.useItem(pl(), pl().serverLevel(), s, h).consumesAction()) { newTick(); return; }
        }
    }

    /** One tick of keys, in the order the client looks at them. */
    void apply(Out o) {
        Me.Fake p = pl();
        pick();
        if (useWait > 0) useWait--;
        if (miss > 0) miss--;
        if (containerOpen()) { still(); return; }
        if (p.isUsingItem()) { if (!o.useHold) p.releaseUsingItem(); }
        else {
            if (o.attackTap && miss <= 0) {
                if (hit instanceof EntityHitResult e) { p.attack(e.getEntity()); p.swing(InteractionHand.MAIN_HAND); }
                else if (hit instanceof BlockHitResult b) { begin(b.getBlockPos(), b.getDirection()); p.swing(InteractionHand.MAIN_HAND); }
                else { miss = 10; p.resetAttackStrengthTicker(); p.swing(InteractionHand.MAIN_HAND); }
            }
            if (o.useTap || o.useHold && useWait == 0) use();
        }
        if (!o.attackHold) { miss = 0; drop(); rest = 0; }
        else if (miss <= 0 && !p.isUsingItem() && !containerOpen()) { if (hit instanceof BlockHitResult b) { dig(b.getBlockPos(), b.getDirection()); p.swing(InteractionHand.MAIN_HAND); } else drop(); }
        // legs: what LocalPlayer makes of the keys
        float f = (o.fwd ? 1 : 0) - (o.back ? 1 : 0), s = (o.left ? 1 : 0) - (o.right ? 1 : 0);
        p.setShiftKeyDown(o.sneak);
        if (p.isCrouching() || p.isVisuallyCrawling()) { double k = p.getAttributeValue(Attributes.SNEAKING_SPEED); f *= k; s *= k; }
        if (p.isUsingItem() && !p.isPassenger()) { f *= 0.2f; s *= 0.2f; }
        boolean fed = p.getFoodData().getFoodLevel() > 6, ahead = f > (p.isUnderWater() ? 1e-5 : 0.8f);
        if (o.sprint && !p.isSprinting() && ahead && fed && !p.isUsingItem() && !p.hasEffect(MobEffects.BLINDNESS) && !(p.isInWater() && !p.isUnderWater())) p.setSprinting(true);
        if (p.isSprinting()) { boolean stop = f <= 1e-5 || !fed; if (p.isSwimming()) { if (!p.onGround() && !o.sneak && stop || !p.isInWater()) p.setSprinting(false); } else if (stop || p.horizontalCollision && !p.minorHorizontalCollision || p.isInWater() && !p.isUnderWater()) p.setSprinting(false); }
        if (p.isInWater() && o.sneak) p.setDeltaMovement(p.getDeltaMovement().add(0, -0.04, 0));
        p.keys(s, f, o.jump);
    }
    private void still() { pl().keys(0, 0, false); pl().setSprinting(false); drop(); }
    void release() { if (pl() != null) { still(); if (pl().isUsingItem()) pl().releaseUsingItem(); } }
    void forget() { bagOpen = false; digging = null; done = 0; rest = 0; }
}
