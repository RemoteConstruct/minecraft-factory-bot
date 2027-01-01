package factorybot.core;

/** One stack as the bot sees it in a slot. */
public final class ItemView {
    public static final ItemView EMPTY = new ItemView();
    public int slot = -1, count, max = 64, damage, maxDamage;
    public String id = "", name = "";
    public int nutrition;
    public float saturation;
    /** Food with a bad side effect (rotten flesh, raw chicken, poison). */
    public boolean riskyFood;
    /** pickaxe, axe, shovel, hoe, sword, shield, bed, torch or "". */
    public String kind = "";
    public double attack = 1, attackSpeed = 4;
    /** A plain full cube with no gravity that is fine to use as scaffolding. */
    public boolean building;
    public boolean isBlock, enchanted;
    public boolean empty() { return count <= 0; }
    /** Wood or stone: there is always more of it. */
    public boolean cheap() { return id.startsWith("minecraft:wooden_") || id.startsWith("minecraft:stone_"); }
    /** Iron in plenty: of two iron tools the worn one is finished first then. Short of it, two worn ones are joined instead. */
    static volatile boolean rich;
    boolean plain() { return cheap() || rich && !enchanted && id.startsWith("minecraft:iron_"); }
    /** An enchanted tool keeps its last bit for a repair, an iron one as long as iron is short: two of those are joined. Any other is used until it breaks and the slot is free. */
    public boolean spent() { return maxDamage > 0 && left() <= 2 && !plain() && (enchanted || id.startsWith("minecraft:iron_")); }
    /** So little left that it does not count as having one. */
    public boolean worn() { return !id.endsWith("sand_paper") && maxDamage > 0 && left() < Math.min(20, maxDamage / 3 + 1); }
    public int left() { return maxDamage == 0 ? Integer.MAX_VALUE : maxDamage - damage; }
}
