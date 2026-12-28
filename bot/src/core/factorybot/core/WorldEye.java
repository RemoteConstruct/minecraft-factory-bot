package factorybot.core;

import java.util.List;

/** The light reaching the bot's eyes. Implemented once in the game layer; used only by {@link Vision}. */
public interface WorldEye {
    /** Palette index of the block there, or -1 when the chunk is not loaded. */
    int blockAt(int x, int y, int z);
    int lightAt(int x, int y, int z);
    /** For slabs, stairs and other odd shapes: does this ray really touch the shape? */
    boolean shapeHit(int x, int y, int z, double ox, double oy, double oz, double dx, double dy, double dz);
    /** How fast a wheel, shaft or belt turns, as anyone sees who looks at it. Not a number for things that do not turn. */
    default double spin(int x, int y, int z) { return Double.NaN; }
    /** Too much hangs on it: the smoke that comes out then. */
    default boolean strained(int x, int y, int z) { return false; }
    /** 1 when it is seen working on something, a press going down or a belt with things on it, 0 when it is not, -1 for anything else. */
    default int busy(int x, int y, int z) { return -1; }
    /** How much liquid stands in an open drain or basin, in thousandths of a bucket. -1 when that cannot be seen. */
    default int level(int x, int y, int z) { return -1; }
    /** Height and palette index of the topmost block there, what a map shows from above. Null when not loaded. Used only by {@link Chart}. */
    default int[] surface(int x, int z) { return null; }
    /** Raw entity list for this moment. Vision filters it down to what can be seen or heard. */
    List<Sighting> entities(double range);
}
