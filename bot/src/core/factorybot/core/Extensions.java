package factorybot.core;

import java.util.List;

/**
 * Places where later milestones plug in. Nothing implements these yet.
 * Anything that adds blocks to memory from outside the bot's eyes must be something a player could also look at,
 * such as the world map, never raw level data.
 */
public final class Extensions {
    private Extensions() {}
    /** FTB Chunks. */
    public interface Claims { boolean canUse(int chunkX, int chunkZ); boolean claim(int chunkX, int chunkZ); }
    /** Xaero world map: surface height and colour per column that the player has already explored. */
    public interface ExploredMap { boolean explored(int x, int z); int surfaceY(int x, int z); }
    /** Create schematics: what a build needs and loading a schematicannon. */
    public interface Schematics { List<String> available(); java.util.Map<String, Integer> materials(String file); }
    /** Placing and wiring machines from base_layout.json. */
    public interface MachineBuilder { Task build(Brain b, String phase); }
}
