package factorybot.bench;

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
    /** The open backpack is one I carry, not one that stands on the ground. */
    static boolean mine(Object menu) {
        try {
            Object c = menu.getClass().getMethod("getBackpackContext").invoke(menu);
            Method m = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext").getMethod("getType");
            return m.invoke(c).toString().startsWith("ITEM");
        } catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }
}
