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
    public boolean hostile, animal, baby, player, item, named, tame, moving, swelling, targetingMe, silent, arrow;
    /** Has its bow or crossbow drawn: the arrow comes any moment. */
    public boolean drawing;
    /** Set when only heard: position is a guess. */
    public boolean heard;
    public long seenTick;
    public double dist(double px, double py, double pz) {
        double a = x - px, b = y - py, c = z - pz;
        return Math.sqrt(a * a + b * b + c * c);
    }
}
