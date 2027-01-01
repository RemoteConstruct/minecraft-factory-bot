package factorybot.game;

import net.minecraft.world.level.EmptyBlockGetter;
import factorybot.core.*;
import java.util.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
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

/** The real player: senses come from the player entity, actions go through key mappings and normal inventory clicks. */
final class Body implements Avatar {
    private final Minecraft mc = Minecraft.getInstance();
    private final Eyes eyes;
    private final Cells cells;
    private final Set<KeyMapping> held = new HashSet<>();

    Body(Eyes eyes, Cells cells) { this.eyes = eyes; this.cells = cells; }
    private LocalPlayer pl() { return mc.player; }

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
    public Cross cross() {
        HitResult h = mc.hitResult;
        if (h instanceof EntityHitResult e) return new Cross(false, 0, 0, 0, 0, e.getEntity().getId());
        if (h instanceof BlockHitResult b && h.getType() == HitResult.Type.BLOCK) {
            var p = b.getBlockPos();
            return new Cross(true, p.getX(), p.getY(), p.getZ(), b.getDirection().get3DDataValue(), 0);
        }
        return null;
    }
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
    private static java.lang.reflect.Field progressField, posField;
    private static boolean noProgress;
    public double progress(int x, int y, int z) {
        if (mc.gameMode == null || noProgress) return -1;
        if (!mc.gameMode.isDestroying()) return 0;
        try {
            if (progressField == null) {
                java.lang.reflect.Field f = net.minecraft.client.multiplayer.MultiPlayerGameMode.class.getDeclaredField("destroyBlockPos");
                f.setAccessible(true); posField = f;
                f = net.minecraft.client.multiplayer.MultiPlayerGameMode.class.getDeclaredField("destroyProgress");
                f.setAccessible(true); progressField = f;
            }
            var p = (net.minecraft.core.BlockPos) posField.get(mc.gameMode);
            return p != null && p.getX() == x && p.getY() == y && p.getZ() == z ? Math.max(0, progressField.getFloat(mc.gameMode)) : 0;
        } catch (ReflectiveOperationException | RuntimeException e) { noProgress = true; FactoryBot.LOG.warn("Factory Bot cannot read how far a block is mined, going by the cracks", e); return -1; }
    }
    public int cracks() { return mc.gameMode == null || !mc.gameMode.isDestroying() ? -1 : mc.gameMode.getDestroyStage(); }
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

    // --- screens
    boolean containerOpen() { return mc.screen instanceof AbstractContainerScreen<?>; }
    public MenuView menu() {
        if (pl() == null || !containerOpen()) return null;
        AbstractContainerMenu m = pl().containerMenu;
        if (shown != null && shown.id == m.containerId) return shown;
        MenuView v = new MenuView();
        v.id = m.containerId;
        v.kind = m instanceof InventoryMenu ? "inventory" : m instanceof CraftingMenu ? "crafting" : m instanceof AbstractFurnaceMenu ? "furnace" : m instanceof ChestMenu || m instanceof ShulkerBoxMenu ? "chest" : m instanceof net.minecraft.world.inventory.StonecutterMenu ? "stonecutter" : m instanceof net.minecraft.world.inventory.SmithingMenu ? "smithing" : Chipped.is(m) ? "chipped" : "other";
        v.title = mc.screen.getTitle().getString();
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
    public void openInventory() { if (mc.screen == null) mc.setScreen(new InventoryScreen(pl())); }
    private KeyMapping packKey;
    /** The backpack's own key, whatever it is bound to. */
    public void openPack() {
        if (mc.screen != null) return;
        if (packKey == null) for (KeyMapping k : mc.options.keyMappings) if (k.getName().contains("sophisticatedbackpacks") && k.getName().contains("open")) packKey = k;
        if (packKey == null) { FactoryBot.LOG.warn("[bot] no key opens a backpack"); return; }
        try { var f = KeyMapping.class.getDeclaredField("clickCount"); f.setAccessible(true); f.setInt(packKey, 1); }
        catch (ReflectiveOperationException | RuntimeException e) { KeyMapping.click(packKey.getKey()); }
    }
    public void closeMenu() { if (containerOpen()) pl().closeContainer(); }
    public void click(int slot, int button, Click type) {
        if (!containerOpen()) return;
        AbstractContainerMenu m = pl().containerMenu;
        Toms q = shop();
        if (q != null && slot >= 0) { if (slot < q.size()) { q.click(slot, button, type); newTick(); return; } slot -= q.size(); }
        MenuView w = slot >= m.slots.size() ? menu() : null; boolean cutter = w != null && w.pack && w.cutIn >= 0 && (slot == w.cutIn || slot == w.cutOut);
        if (cutter) { Packs.tab(m); slot -= Packs.FAR; }
        boolean square = w != null && !cutter && w.at != null && slot >= w.grid && slot < w.grid + 10;
        if (square) { if (!Packs.gridTab(m)) return; slot = w.at[slot - w.grid]; }
        if (slot != -999 && !cutter && !square && (slot < 0 || slot >= m.slots.size())) return;
        ClickType t = type == Click.QUICK ? ClickType.QUICK_MOVE : type == Click.THROW ? ClickType.THROW : ClickType.PICKUP;
        mc.gameMode.handleInventoryMouseClick(m.containerId, slot, button, t, pl());
        newTick();
    }
    @Override public boolean spread(java.util.List<Integer> slots) {
        if (!containerOpen() || slots.size() < 2) return false;
        AbstractContainerMenu m = pl().containerMenu;
        if (m.getCarried().getCount() < slots.size()) return false;
        Toms q = shop();
        if (q != null) { if (!q.crafting()) return false; int n = q.size(); slots = slots.stream().map(s -> s - n).toList(); if (slots.stream().anyMatch(s -> s < 1 || s > 9)) return false; }
        else if (slots.stream().anyMatch(s -> s >= m.slots.size())) return false;
        // what the game sends when the button is let go after dragging
        mc.gameMode.handleInventoryMouseClick(m.containerId, -999, AbstractContainerMenu.getQuickcraftMask(0, 0), ClickType.QUICK_CRAFT, pl());
        for (int s : slots) mc.gameMode.handleInventoryMouseClick(m.containerId, s, AbstractContainerMenu.getQuickcraftMask(1, 0), ClickType.QUICK_CRAFT, pl());
        mc.gameMode.handleInventoryMouseClick(m.containerId, -999, AbstractContainerMenu.getQuickcraftMask(2, 0), ClickType.QUICK_CRAFT, pl());
        newTick();
        return true;
    }
    /** The small button beside the grid of a crafting terminal. */
    @Override public boolean clearGrid() {
        Toms q = shop();
        if (q == null || !q.crafting()) return false;
        mc.gameMode.handleInventoryButtonClick(pl().containerMenu.containerId, 0);
        newTick();
        return true;
    }
    @Override public boolean cut(String result) {
        if (containerOpen() && pl().containerMenu.getClass().getName().startsWith("net.p3pp3rf1y.sophisticatedbackpacks.")) { boolean r = Packs.cut(pl().containerMenu, result, pl().registryAccess()); newTick(); return r; }
        if (!containerOpen() || !(pl().containerMenu instanceof net.minecraft.world.inventory.StonecutterMenu m)) return false;
        var l = m.getRecipes();
        for (int i = 0; i < l.size(); i++) if (BuiltInRegistries.ITEM.getKey(l.get(i).value().getResultItem(pl().registryAccess()).getItem()).toString().equals(result)) {
            // what the list button does
            if (m.clickMenuButton(pl(), i)) mc.gameMode.handleInventoryButtonClick(m.containerId, i);
            newTick();
            return true;
        }
        return false;
    }
    @Override public boolean chisel(String result) { boolean r = containerOpen() && Chipped.craft(mc.screen, pl().containerMenu, result); if (r) newTick(); return r; }
    public void swap(int slot, int hotbar) {
        if (!containerOpen() || slot < 0 || hotbar < 0 || hotbar > 8 && hotbar != 40) return; // 40 is the off hand, the F key
        Toms q = shop(); if (q != null) { slot -= q.size(); if (slot < 0) return; }
        mc.gameMode.handleInventoryMouseClick(pl().containerMenu.containerId, slot, hotbar, ClickType.SWAP, pl());
        newTick();
    }

    // --- hands
    private void key(KeyMapping k, boolean want) {
        if (k.isDown() != want) {
            k.setDown(want);
            // toggle style sneak and sprint only flip on a press
            if (!want && k.isDown()) k.setDown(true);
        }
        if (want) held.add(k); else held.remove(k);
    }
    void apply(Out o) {
        var op = mc.options;
        key(op.keyUp, o.fwd); key(op.keyDown, o.back); key(op.keyLeft, o.left); key(op.keyRight, o.right);
        key(op.keyJump, o.jump); key(op.keyShift, o.sneak); key(op.keySprint, o.sprint);
        key(op.keyAttack, o.attackHold); key(op.keyUse, o.useHold);
        if (o.attackTap) KeyMapping.click(op.keyAttack.getKey());
        if (o.useTap) KeyMapping.click(op.keyUse.getKey());
    }
    /** Let go of everything the bot was holding. Safe to call at any time. */
    void release() {
        if (held.isEmpty()) return;
        for (KeyMapping k : new ArrayList<>(held)) {
            k.setDown(false);
            if (k.isDown()) k.setDown(true);
        }
        held.clear();
    }
}
