package factorybot.core;

import java.util.List;

/** The bot's body. Everything here is something a player at the keyboard could sense or do. */
public interface Avatar {
    enum Click { PICKUP, QUICK, THROW }
    record Cross(boolean block, int x, int y, int z, int face, int entity) {}
    /** Faces: 0 down, 1 up, 2 north -z, 3 south +z, 4 west -x, 5 east +x. */
    int[][] FACE = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    double x(); double y(); double z();
    double eyeY();
    double vy();
    float yaw(); float pitch();
    /** Flat in the water and really swimming, not treading it. */
    default boolean swimming() { return false; }
    boolean onGround(); boolean inWater(); boolean eyesInWater(); boolean inLava(); boolean onFire(); /** Inside powder snow, or still freezing from it. */ default boolean freezing() { return false; } /** The head is inside a block: sand or gravel came down. */ default boolean buried() { return false; } boolean bumped(); boolean climbing();
    /** The cell the feet are in. On a farmland path or a modded shape the feet rest a little below the edge of the cell they count for. */
    default int footY() { return P.floor(y() + (onGround() ? 0.4374 : 0.2)); }
    float health(); float maxHealth();
    /** What burns before the food bar does: with a full bar and some of this, health comes back ten times as fast. */
    default float saturation() { return 5; }
    int food(); int air(); int maxAir(); int armor();
    boolean dead(); boolean sleeping(); boolean usingItem(); boolean riding();
    /** Which way the boat points that I sit in. */
    default float boatYaw() { return yaw(); }
    /** Attack cooldown 0..1. */
    float charge();
    double reach();
    int selected();
    /** Slots 0..8 hotbar, 9..35 bag, 40 off hand. Index equals slot; 41 entries. */
    List<ItemView> bag();
    Cross cross();
    /** The outline of a block as it is drawn when one looks at it, in boxes {x0, y0, z0, x1, y1, z1} in the world; null when that cannot be told. */
    default double[][] boxes(int x, int y, int z) { return null; }
    /** What the crosshair would be on if I looked from where my eyes are now to that point. */
    default Cross trace(double px, double py, double pz) { return null; }
    /** Ticks to break a block with the item in a slot (slot -1 = bare hand). */
    double digTicks(int cell, int slot);
    /** How much of this block is already broken through, 0 to 1: the cracks everybody sees, only finer. Below 0 when that cannot be told. */
    default double progress(int x, int y, int z) { return -1; }
    /** Cracks on the block being mined, 0..9, or -1. Anyone can see these. */
    int cracks();
    /** Would breaking it with this slot drop anything? */
    boolean harvests(int cell, int slot);
    /** Would a new tool of this kind get the drop? */
    boolean harvestsWith(int cell, String itemId);
    /** Id of whoever last hurt the bot in the last few seconds, or -1. */
    int attacker();
    boolean blinded();
    /** Names of what works on me at the moment, for the log. */
    default String effects() { return ""; }
    /** Nothing overhead, the way anyone can tell they are outdoors. */
    boolean openSky();

    /** The line: -1 when nobody can tell, 0 not out, 1 out but not in the water, 2 in the water, 3 something bites. */
    default int fishing() { return -1; }
    void select(int hotbar);
    /** Hardly anything comes from the server at the moment. */
    default boolean silent() { return false; }
    MenuView menu();
    void openInventory();
    void closeMenu();
    /** A backpack on my back or in the bag, that opens with a key wherever I stand. */
    default boolean hasPack() { return false; }
    /** A click on that tank of the open backpack, with the one bucket on the mouse: an empty one comes back full, a full one empty. */
    default void tank(int index) { }
    /** Press that key. */
    default void openPack() { }
    void click(int slot, int button, Click type);
    /** What a level emitter that is open is set to: the number, and 1 when it goes on with less than that. Null when none is open. */
    default int[] emitter() { return null; }
    /** Type the number into it and press its button, as long as that differs. */
    default boolean setEmitter(int count, boolean less) { return false; }
    /** Drag what is on the cursor over these slots with the left button held: the same number into each, the rest stays on the cursor. False when that does not work here. */
    default boolean spread(java.util.List<Integer> slots) { return false; }
    /** At an open crafting terminal: the button that puts what lies in its grid back into the store. False where there is none. */
    default boolean clearGrid() { return false; }
    /** Swap a bag slot with a hotbar slot inside the open inventory, the way number keys do. */
    void swap(int menuSlot, int hotbar);
    /** At an open stonecutter: pick this result from the list. False while it is not offered. */
    default boolean cut(String result) { return false; }
    /** At an open Chipped table with a stack chosen: pick this result and press craft. */
    default boolean chisel(String result) { return false; }

    /** Time of day 0..23999 and total game time. */
    long dayTime(); long gameTime();
    String dimension(); boolean hasSky(); boolean raining();
}
