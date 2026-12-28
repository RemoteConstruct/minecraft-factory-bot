package factorybot.game;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.client.gui.screens.Screen;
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

    /** The stack has been clicked already: choose the result in the list and press the craft button without shift. */
    static boolean craft(Screen screen, AbstractContainerMenu m, String result) {
        if (!is(m) || Screen.hasShiftDown()) return false; // shift would turn over every stack of that kind
        try {
            Method results = m.getClass().getMethod("results"), choose = m.getClass().getMethod("setChosenStack", ItemStack.class), press = screen.getClass().getMethod("craft");
            for (Object o : (List<?>) results.invoke(m)) if (o instanceof ItemStack s && id(s).equals(result)) { choose.invoke(m, s); press.invoke(screen); return true; }
        } catch (ReflectiveOperationException e) { FactoryBot.LOG.warn("Factory Bot: Chipped table", e); }
        return false;
    }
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
            } catch (ReflectiveOperationException | RuntimeException e) { FactoryBot.LOG.warn("Factory Bot: Chipped recipes", e); }
        }
        return l;
    }
}
