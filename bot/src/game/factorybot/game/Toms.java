package factorybot.game;

import factorybot.core.*;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.util.function.BiFunction;

/**
 * The screen of Tom's storage terminals, as one big chest: every kind of thing in stacks, with some free slots at the end. What the clicks
 * do is what the terminal's own screen does with them. By name, since the mod may not be there. Used on the client, and by the test bench on the server.
 */
final class Toms {
    /** No more stacks than that of one kind, and so many free slots: enough to work with. */
    private static final int STACKS = 64, FREE = 54;
    private final Object menu; private final Class<?> type; private final Object te, sync;
    /** What each slot stands for: null is a free one. */
    private List<Object> rows = List.of();
    private boolean holds; private int carried = -1;

    private Toms(Object menu, Class<?> type) throws ReflectiveOperationException {
        this.menu = menu; this.type = type;
        var f = type.getDeclaredField("te"); f.setAccessible(true); te = f.get(menu);
        sync = type.getField("sync").get(menu);
    }
    /** For this menu, or null when it is something else. Keeps the one it had for as long as the same screen is open. */
    static Toms of(Object menu, Toms had) {
        if (had != null && had.menu == menu) return had;
        for (Class<?> c = menu.getClass(); c != null; c = c.getSuperclass()) if (c.getName().endsWith(".StorageTerminalMenu")) try { return new Toms(menu, c); } catch (ReflectiveOperationException | RuntimeException e) { FactoryBot.LOG.warn("[bot] the storage terminal is not what I know: {}", e.toString()); return null; }
        return null;
    }
    private static Object call(Object o, String name) throws ReflectiveOperationException { return o.getClass().getMethod(name).invoke(o); }
    private Collection<?> list() throws ReflectiveOperationException { return te != null ? ((Map<?, ?>) call(te, "getStacks")).values() : (List<?>) type.getField("itemList").get(menu); }
    /** Puts the stacks and the free slots in front of the real slots. */
    void fill(MenuView v, BiFunction<ItemStack, Integer, ItemView> view) {
        List<Object> r = new ArrayList<>(); List<ItemView> l = new ArrayList<>();
        try {
            v.loading = te == null && !type.getField("itemsLoaded").getBoolean(menu);
            Collection<?> all = list();
            if (all != null) for (Object o : new ArrayList<>(all)) if (o != null) {
                ItemStack s = (ItemStack) call(o, "getStack"); long n = (Long) call(o, "getQuantity");
                if (s.isEmpty() || n <= 0) continue;
                int max = Math.max(1, s.getMaxStackSize());
                for (int k = 0; k < STACKS && n > 0; k++, n -= max) { ItemView i = view.apply(s, l.size()); i.count = (int) Math.min(max, n); l.add(i); r.add(o); }
            }
            int free = te != null ? (Integer) call(te, "getFreeCount") : type.getField("freeCount").getInt(menu);
            for (int k = free < 0 ? FREE : Math.min(free, FREE); k > 0; k--) { l.add(ItemView.EMPTY); r.add(null); }
        } catch (ReflectiveOperationException | RuntimeException e) { FactoryBot.LOG.warn("[bot] the storage terminal cannot be read: {}", e.toString()); }
        // the crafting one: result, nine squares row by row, then my bag
        if (crafting() && v.own == 10) v.grid = l.size();
        rows = r; v.slots.addAll(0, l); v.own = l.size(); v.terminal = true; v.kind = "chest";
        for (int i = 0; i < 36; i++) if (v.mine[i] >= 0) v.mine[i] += l.size();
        for (int i = l.size(); i < v.slots.size(); i++) if (!v.slots.get(i).empty()) v.slots.get(i).slot = i;
        if (v.carried.empty() != (carried <= 0)) holds = !v.carried.empty();
        carried = v.carried.count;
    }
    int size() { return rows.size(); }
    /** The one with nine squares. They keep what lies in them when the screen is closed, and are filled up from the store after each piece taken out. */
    boolean crafting() { for (Class<?> c = menu.getClass(); c != null; c = c.getSuperclass()) if (c.getName().endsWith(".CraftingTerminalMenu")) return true; return false; }
    /** A click on one of the stacks or a free slot. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    void click(int slot, int button, Avatar.Click how) {
        Object at = rows.get(slot); boolean put = holds;
        if (!put && at == null || how == Avatar.Click.THROW) return;
        try {
            Class<?> stored = Class.forName("com.tom.storagemod.inventory.StoredItemStack", false, type.getClassLoader()), act = Class.forName("com.tom.storagemod.util.TerminalSyncManager$SlotAction", false, type.getClassLoader());
            Object a = Enum.valueOf((Class) act, how == Avatar.Click.QUICK && !put ? "SHIFT_PULL" : button == 1 ? "GET_HALF" : "PULL_OR_PUSH_STACK");
            if (te != null) type.getMethod("onInteract", stored, act, boolean.class).invoke(menu, put ? null : at, a, false);
            else sync.getClass().getMethod("sendInteract", stored, act, boolean.class).invoke(sync, put ? null : at, a, false);
        } catch (ReflectiveOperationException | RuntimeException e) { FactoryBot.LOG.warn("[bot] the storage terminal takes no click: {}", e.toString()); }
    }
}
