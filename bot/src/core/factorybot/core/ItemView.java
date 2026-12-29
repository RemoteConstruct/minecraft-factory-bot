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
    /** Wooden and stone tools are used until they break, there is always more stone. Better ones keep their last bit, for a repair. */
    public boolean cheap() { return id.startsWith("minecraft:wooden_") || id.startsWith("minecraft:stone_"); }
    /** Iron in plenty: nobody saves the last bit of an iron tool for a repair then, it is used until it breaks. */
    static volatile boolean rich;
    boolean plain() { return cheap() || rich && !enchanted && id.startsWith("minecraft:iron_"); }
    public boolean spent() { return maxDamage > 0 && !plain() && left() <= 2; }
    /** So little left that it does not count as having one. */
    public boolean worn() { return maxDamage > 0 && left() < Math.min(20, maxDamage / 3 + 1); }
    public int left() { return maxDamage == 0 ? Integer.MAX_VALUE : maxDamage - damage; }
}
