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
    /** A window into a whole store: what I click there comes from the server, so everything takes a moment. Loading: the list is not here yet. */
    public boolean terminal, loading;
    /** The backpack I carry, not something that stands somewhere. */
    public boolean pack;
    /** How many ordinary stacks each of its slots takes: more than one with a stack upgrade in it. */
    public int deep = 1;
    /** A stonecutter built into it: the slot to put things in and the one where they come out, -1 without one. They are not in the list of slots. */
    public int cutIn = -1, cutOut = -1;
    public ItemView cutItem = ItemView.EMPTY, cutResult = ItemView.EMPTY;
    /** A tank built into the backpack: what is in it ("lava", empty for nothing), how much and how much at most, in thousandths of a bucket, and its number. */
    public record Tank(String fluid, int mb, int cap, int index) {}
    public final List<Tank> tanks = new ArrayList<>();
    /** Where the result of the crafting grid of a terminal is, the nine squares come right after it; -1 without one. */
    public int grid = -1;
    /** Where these ten really are, when they are not in the list of the game: the backpack has them behind its tabs. */
    public int[] at;
    public ItemView carried = ItemView.EMPTY;
}
