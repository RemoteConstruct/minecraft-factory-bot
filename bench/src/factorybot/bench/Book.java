package factorybot.bench;

import factorybot.core.Recipes;
import factorybot.core.Resolver;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

/** Crafting recipes the game itself knows (the same list JEI shows), so any wood or stone that fits can be used. */
final class Book implements Recipes.Book {
    private final Map<String, List<Recipes.Grid>> byItem = new HashMap<>();

    private final List<List<String>> chipped;
    @Override public List<List<String>> chipped() { return chipped; }

    Book(RecipeManager rm, HolderLookup.Provider reg) {
        chipped = Chipped.groups(rm);
        for (var h : rm.getAllRecipesFor(RecipeType.SMELTING)) try {
            ItemStack out = h.value().getResultItem(reg);
            if (out.isEmpty() || h.value().getIngredients().isEmpty() || out.getCount() != 1) continue;
            List<String> in = new ArrayList<>();
            for (ItemStack s : h.value().getIngredients().get(0).getItems()) in.add(BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
            if (!in.isEmpty()) cook.add(new Resolver.Cook(in, BuiltInRegistries.ITEM.getKey(out.getItem()).toString()));
        } catch (RuntimeException | LinkageError e) { /* skip an odd one */ }
        times(rm.getAllRecipesFor(RecipeType.SMELTING), "furnace", reg); times(rm.getAllRecipesFor(RecipeType.BLASTING), "blast_furnace", reg); times(rm.getAllRecipesFor(RecipeType.SMOKING), "smoker", reg);
        for (RecipeHolder<CraftingRecipe> h : rm.getAllRecipesFor(RecipeType.CRAFTING)) {
            try {
                CraftingRecipe r = h.value();
                if (r.isSpecial()) continue;
                ItemStack out = r.getResultItem(reg);
                if (out.isEmpty()) continue;
                List<Ingredient> in = r.getIngredients();
                int w, ht;
                if (r instanceof ShapedRecipe s) { w = s.getWidth(); ht = s.getHeight(); }
                else {
                    if (!(r instanceof ShapelessRecipe) || in.isEmpty() || in.size() > 9) continue;
                    w = in.size() == 1 ? 1 : in.size() <= 4 ? 2 : 3;
                    ht = (in.size() + w - 1) / w;
                }
                if (w > 3 || ht > 3) continue;
                List<List<String>> slots = new ArrayList<>();
                boolean ok = true;
                for (int i = 0; i < w * ht; i++) {
                    Ingredient g = i < in.size() ? in.get(i) : Ingredient.EMPTY;
                    LinkedHashSet<String> ids = new LinkedHashSet<>();
                    if (!g.isEmpty()) {
                        for (ItemStack s : g.getItems()) if (!s.isEmpty() && s.getItem() != net.minecraft.world.item.Items.BARRIER) ids.add(BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
                        ok &= !ids.isEmpty();
                    }
                    slots.add(List.copyOf(ids));
                }
                if (!ok) continue;
                String id = BuiltInRegistries.ITEM.getKey(out.getItem()).toString();
                byItem.computeIfAbsent(id, k -> new ArrayList<>()).add(new Recipes.Grid(h.id().toString(), w, ht, slots, id, out.getCount()));
            } catch (RuntimeException | LinkageError e) { /* one odd recipe must not lose the rest */ }
        }
        Recipes.distinct(byItem);
    }
    @Override public List<Recipes.Grid> making(String item) { return byItem.getOrDefault(item, List.of()); }
    private final List<Resolver.Cook> cook = new ArrayList<>();
    @Override public Collection<Recipes.Grid> all() { List<Recipes.Grid> l = new ArrayList<>(); byItem.values().forEach(l::addAll); return l; }
    private final Map<String, Integer> ticks = new HashMap<>();
    private <T extends AbstractCookingRecipe> void times(List<RecipeHolder<T>> l, String oven, HolderLookup.Provider reg) {
        for (RecipeHolder<T> h : l) try {
            ItemStack out = h.value().getResultItem(reg);
            if (out.isEmpty() || h.value().getIngredients().isEmpty()) continue;
            String o = BuiltInRegistries.ITEM.getKey(out.getItem()).toString();
            for (ItemStack s : h.value().getIngredients().get(0).getItems()) ticks.putIfAbsent(oven + "|" + BuiltInRegistries.ITEM.getKey(s.getItem()) + "|" + o, Math.max(1, h.value().getCookingTime()));
        } catch (RuntimeException | LinkageError e) { /* skip an odd one */ }
    }
    @Override public int cookTicks(String in, String out, String oven) { return ticks.getOrDefault(oven + "|" + in + "|" + out, oven.equals("furnace") ? 200 : 0); }
    @Override public Collection<Resolver.Cook> smelting() { return cook; }
    Set<String> items() { return byItem.keySet(); }
    int size() { return byItem.size(); }
}
