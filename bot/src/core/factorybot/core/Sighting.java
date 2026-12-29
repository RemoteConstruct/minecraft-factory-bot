package factorybot.core;

/** One mob, player or dropped item the bot noticed. */
public final class Sighting {
    public int id;
    /** Entity type id, for example minecraft:zombie. */
    public String type = "";
    /** Item id for dropped items, name for players. */
    public String detail = "";
    public double x, y, z, vx, vz, width = 0.6, height = 1.8;
    public float health = 20;
    /** What it wears, as the bar over the health shows it, and how much it had when it was well. */
    public double armor; public float most = 20;
    /** Wears a backpack: more health, armour and a potion or two, and the thing itself is worth having. */
    public boolean pack;
    public boolean hostile, animal, baby, player, item, named, tame, moving, swelling, targetingMe, silent, arrow;
    /** Has its bow or crossbow drawn: the arrow comes any moment. */
    public boolean drawing;
    /** Holds a trident: a drowned like that hits from ten blocks off, three times as hard as the others. */
    public boolean thrower;
    /** Set when only heard: position is a guess. */
    public boolean heard;
    public long seenTick;
    public double dist(double px, double py, double pz) {
        double a = x - px, b = y - py, c = z - pz;
        return Math.sqrt(a * a + b * b + c * c);
    }
}
