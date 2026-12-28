package factorybot.core;

import java.util.ArrayList;
import java.util.List;

/** An open container screen. */
public final class MenuView {
    public int id;
    /** chest, crafting, inventory, furnace, stonecutter, smithing, chipped or other. */
    public String kind = "other";
    public String title = "";
    /** All slots by menu index. Slots below {@link #own} belong to the container. */
    public final List<ItemView> slots = new ArrayList<>();
    /** Menu index of each player inventory slot 0..35, or -1. */
    public final int[] mine = new int[36];
    public int own;
    public ItemView carried = ItemView.EMPTY;
}
