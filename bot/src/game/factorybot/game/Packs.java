package factorybot.game;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Sophisticated Backpacks: is one on me, and is the open screen that one. By name, since the mods may not be there. */
final class Packs {
    private static Method curios, equipped; private static boolean none;
    private static int at = -100; private static boolean last;
    static boolean is(ItemStack s) { var k = BuiltInRegistries.ITEM.getKey(s.getItem()); return k.getNamespace().equals("sophisticatedbackpacks") && k.getPath().endsWith("backpack"); }
    /** On the back, in a slot for such things, or in the bag. */
    static boolean on(Player p) {
        if (at >= 0 && p.tickCount >= at && p.tickCount - at < 10) return last;
        at = p.tickCount;
        for (int i = 0; i < 41; i++) if (is(p.getInventory().getItem(i))) return last = true;
        return last = slot(p);
    }
    private static boolean slot(Player p) {
        if (none) return false;
        try {
            if (curios == null) {
                curios = Class.forName("top.theillusivec4.curios.api.CuriosApi").getMethod("getCuriosInventory", LivingEntity.class);
                equipped = Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler").getMethod("isEquipped", Predicate.class);
            }
            Object h = ((Optional<?>) curios.invoke(null, p)).orElse(null);
            return h != null && (Boolean) equipped.invoke(h, (Predicate<ItemStack>) Packs::is);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { none = true; return false; }
    }
    /** The stonecutter built into the open backpack, or null: its container, the number of its tab. By name, all of it. */
    private static Object[] cutter(Object menu) throws ReflectiveOperationException {
        for (var e : ((java.util.Map<?, ?>) menu.getClass().getMethod("getUpgradeContainers").invoke(menu)).entrySet()) if (e.getValue().getClass().getSimpleName().equals("StonecutterUpgradeContainer")) return new Object[] {e.getValue(), e.getKey()};
        return null;
    }
    /** Added to the number of a slot behind a tab, so that it is never taken for one of the list. */
    static final int FAR = 100000;
    private static boolean ungrid;
    private static Object[] table(Object menu) throws ReflectiveOperationException {
        for (var e : ((java.util.Map<?, ?>) menu.getClass().getMethod("getUpgradeContainers").invoke(menu)).entrySet()) if (e.getValue().getClass().getSimpleName().equals("CraftingUpgradeContainer")) return new Object[] {e.getValue(), e.getKey()};
        return null;
    }
    /** The crafting table built into the open backpack: its result and nine squares are put at the end of the list. */
    static void grid(Object menu, factorybot.core.MenuView v, java.util.function.BiFunction<ItemStack, Integer, factorybot.core.ItemView> view) {
        if (ungrid) return;
        try {
            Object[] c = table(menu); if (c == null) return;
            var l = (java.util.List<?>) c[0].getClass().getMethod("getSlots").invoke(c[0]); if (l.size() < 10) return;
            int[] at = new int[10]; int first = v.slots.size();
            for (int i = 0; i < 10; i++) { var s = (net.minecraft.world.inventory.Slot) l.get(i == 0 ? 9 : i - 1); at[i] = s.index; v.slots.add(view.apply(s.getItem(), first + i)); }
            v.grid = first; v.at = at;
        } catch (ReflectiveOperationException | RuntimeException e) { ungrid = true; FactoryBot.LOG.warn("[bot] I cannot work the crafting table in the backpack", e); }
    }
    /** Its tab open, the squares fill themselves up again, and what is made comes to me: the two small buttons beside the grid. */
    static boolean gridTab(Object menu) {
        try {
            Object[] c = table(menu); if (c == null) return false;
            tab(menu, c); Class<?> k = c[0].getClass();
            if (!(Boolean) k.getMethod("shouldRefillCraftingGrid").invoke(c[0])) k.getMethod("setRefillCraftingGrid", boolean.class).invoke(c[0], true);
            if ((Boolean) k.getMethod("shouldShiftClickIntoStorage").invoke(c[0])) k.getMethod("setShiftClickIntoStorage", boolean.class).invoke(c[0], false);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) { ungrid = true; FactoryBot.LOG.warn("[bot] I cannot work the crafting table in the backpack", e); return false; }
    }
    private static boolean untank;
    /** The tanks built into the open backpack. */
    static void tanks(Object menu, factorybot.core.MenuView v) {
        if (untank) return;
        try {
            for (var e : ((java.util.Map<?, ?>) menu.getClass().getMethod("getUpgradeContainers").invoke(menu)).entrySet()) if (e.getValue().getClass().getSimpleName().equals("TankUpgradeContainer")) {
                Object c = e.getValue(); var f = (net.neoforged.neoforge.fluids.FluidStack) c.getClass().getMethod("getContents").invoke(c);
                v.tanks.add(new factorybot.core.MenuView.Tank(f.isEmpty() ? "" : BuiltInRegistries.FLUID.getKey(f.getFluid()).getPath(), f.getAmount(), (Integer) c.getClass().getMethod("getTankCapacity").invoke(c), (Integer) e.getKey()));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { untank = true; FactoryBot.LOG.warn("[bot] I cannot read the tank in the backpack", e); }
    }
    /** What the screen sends when the tank is clicked; the game answers only with one bucket, or none, on the mouse. */
    static void tank(net.minecraft.world.inventory.AbstractContainerMenu menu, int index, net.minecraft.client.multiplayer.ClientPacketListener to) {
        if (untank || menu.getCarried().getCount() != 1) return;
        try { to.send((net.minecraft.network.protocol.common.custom.CustomPacketPayload) Class.forName("net.p3pp3rf1y.sophisticatedcore.upgrades.tank.TankClickPayload").getConstructor(int.class).newInstance(index)); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) { untank = true; FactoryBot.LOG.warn("[bot] I cannot work the tank in the backpack", e); }
    }
    private static boolean uncut;
    static void cutter(Object menu, factorybot.core.MenuView v, java.util.function.BiFunction<ItemStack, Integer, factorybot.core.ItemView> view) {
        if (uncut) return;
        try {
            Object[] c = cutter(menu); if (c == null) return;
            Object r = c[0].getClass().getMethod("getRecipeContainer").invoke(c[0]);
            var in = (net.minecraft.world.inventory.Slot) r.getClass().getMethod("getInputSlot").invoke(r); var out = (net.minecraft.world.inventory.Slot) r.getClass().getMethod("getOutputSlot").invoke(r);
            v.cutIn = FAR + in.index; v.cutOut = FAR + out.index; v.cutItem = view.apply(in.getItem(), -1); v.cutResult = view.apply(out.getItem(), -1);
        } catch (ReflectiveOperationException | RuntimeException e) { uncut = true; FactoryBot.LOG.warn("[bot] I cannot work the stonecutter in the backpack", e); }
    }
    /** Its tab open, as with a click on it, and the button of this result pressed. */
    static boolean cut(Object menu, String result, net.minecraft.core.HolderLookup.Provider reg) {
        try {
            Object[] c = cutter(menu); if (c == null) return false;
            tab(menu, c);
            Object r = c[0].getClass().getMethod("getRecipeContainer").invoke(c[0]);
            var l = (java.util.List<?>) r.getClass().getMethod("getRecipeList").invoke(r);
            for (int i = 0; i < l.size(); i++) {
                var h = (net.minecraft.world.item.crafting.RecipeHolder<?>) l.get(i);
                if (BuiltInRegistries.ITEM.getKey(h.value().getResultItem(reg).getItem()).toString().equals(result)) { r.getClass().getMethod("selectRecipe", int.class).invoke(r, i); return true; }
            }
        } catch (ReflectiveOperationException | RuntimeException e) { uncut = true; FactoryBot.LOG.warn("[bot] I cannot work the stonecutter in the backpack", e); }
        return false;
    }
    /** The slots of a tab take nothing while it is shut. */
    static void tab(Object menu) { try { Object[] c = cutter(menu); if (c != null) tab(menu, c); } catch (ReflectiveOperationException | RuntimeException e) { uncut = true; } }
    private static void tab(Object menu, Object[] c) throws ReflectiveOperationException {
        var open = (Optional<?>) menu.getClass().getMethod("getOpenContainer").invoke(menu);
        if (open.isEmpty() || open.get() != c[0]) menu.getClass().getMethod("setOpenTabId", int.class).invoke(menu, (Integer) c[1]);
    }
    /** The open backpack is one I carry, not one that stands on the ground. */
    static boolean mine(Object menu) {
        try {
            Object c = menu.getClass().getMethod("getBackpackContext").invoke(menu);
            Method m = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext").getMethod("getType");
            return m.invoke(c).toString().startsWith("ITEM");
        } catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }
}
