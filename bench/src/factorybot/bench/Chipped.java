package factorybot.bench;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

/** The Chipped tables, by name only so that nothing breaks when the mod is missing. Presses the buttons of its own screen. */
final class Chipped {
    private Chipped() {}
    private static final String MENU = "earth.terrarium.chipped.common.menus.WorkbenchMenu", RECIPE = "earth.terrarium.chipped.common.recipes.ChippedRecipe";
    static boolean is(AbstractContainerMenu m) { return m.getClass().getName().equals(MENU); }
    private static String id(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }

    /** What turns into what. */
    static List<List<String>> groups(RecipeManager rm) {
        List<List<String>> l = new ArrayList<>();
        for (RecipeHolder<?> h : rm.getRecipes()) {
            if (!h.value().getClass().getName().equals(RECIPE)) continue;
            try {
                for (Object o : (List<?>) h.value().getClass().getMethod("ingredients").invoke(h.value())) {
                    LinkedHashSet<String> g = new LinkedHashSet<>();
                    for (ItemStack s : ((Ingredient) o).getItems()) if (!s.isEmpty() && s.getItem() != net.minecraft.world.item.Items.BARRIER) g.add(id(s));
                    if (g.size() > 1) l.add(List.copyOf(g));
                }
            } catch (ReflectiveOperationException | RuntimeException e) { Bench.LOG.warn("Factory Bot: Chipped recipes", e); }
        }
        return l;
    }
}
