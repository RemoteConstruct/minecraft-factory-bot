package factorybot.core;

/**
 * The ONLY view of the world that planning code gets. It holds what the bot has seen, never the live level.
 * The core package is compiled without Minecraft on the classpath, so nothing here can reach the level.
 */
public interface Remembered {
    /** Palette index, 0 when the bot has never seen that spot. */
    int cell(int x, int y, int z);
    /** Light level 0..15 when last seen, or -1. */
    int light(int x, int y, int z);
    Cells cells();
    default Cells.Info info(int x, int y, int z) { return cells().info(cell(x, y, z)); }
    default boolean known(int x, int y, int z) { return cell(x, y, z) != 0; }
}
