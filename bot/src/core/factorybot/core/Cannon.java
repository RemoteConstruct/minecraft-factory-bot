package factorybot.core;

import java.io.IOException;
import java.util.*;

/** Everything Create-specific the build job needs. The game layer implements it only when Create is installed. */
public interface Cannon {
    /** What the cannon's own screen shows. */
    record Status(String state, String message, int placed, int total, String missing, int missingCount, int shotsLeft) {
        public int percent() { return total <= 0 ? 0 : Math.min(100, (int) (placed * 100L / total)); }
    }
    /** Schematic names without .nbt, lower or mixed case as on disk. */
    List<String> names();
    byte[] read(String name) throws IOException;
    /** The file was replaced by a newer one since it was last written onto a schematic: what lies in a cannon under this name is the old one. */
    default boolean renewed(String name) { return false; }
    /** The corner written down for it beside the file, x y z, or null. */
    default int[] spot(String name) { return null; }
    /** His buildings: lowest and highest corner of each, x0 y0 z0 x1 y1 z1. In there nothing is ever dug through. */
    default List<int[]> sites() { return List.of(); }
    /** The lines of order.txt: what is to be printed one after the other. */
    default List<String> order() { return List.of(); }
    /** Write them back. */
    default boolean order(List<String> lines) { return false; }
    /** What is still to be done by hand once it is printed, a line each, without the name. */
    default List<String> steps(String name) { return List.of(); }
    /** Null when a file of this size can be uploaded here, otherwise why not. */
    String tooBig(long bytes);
    /** Items for one block state, null when unknown. */
    Map<String, Integer> cost(String state);
    /** With the table screen open: pick the file and press the confirm button. False when that is not possible. */
    boolean upload(String name);
    /** The file written on the schematic in this slot of the bag, without .nbt, or null. */
    default String written(int slot) { return null; }
    /** Ticks the table needs at most to write this one: Create sends a kilobyte every ten ticks, so a big building takes minutes. */
    default int writing(String name) { try { return 600 + read(name).length / 1024 * 12; } catch (IOException e) { return 600; } }
    /** Ticks since I last heard a schematicannon shoot, or -1 when I have not heard one. Only what really sounds here, as loud and as near as anyone needs it. */
    default long silence() { return -1; }
    /** This build of me goes: nothing of it stays behind in the game. */
    default void leave() { }
    /** With the schematic in hand: move it into place with Create's own tool. 0 = not yet, 1 = confirmed on the item, -1 = failed. */
    int position(String name, int x, int y, int z, int turns);
    /** Null unless the cannon screen is open. */
    Status status();
    /** What lies in the cannon that is open: file name without .nbt, lowest corner of the building, quarter turns; placed is false when it was never put anywhere or is mirrored. */
    record Print(String file, int[] anchor, int turns, boolean placed) {}
    /** Null unless a cannon with a schematic in it is open. */
    default Print print() { return null; }
    /** Press one of the cannon's buttons: REPLACE_ANY, SKIP_MISSING, SKIP_BLOCK_ENTITIES, PLAY, PAUSE, STOP. */
    void press(String option, boolean on);
    /** How a schematic meets what stands there, by a line beside the schematics: "clear name" empties the ground for it, "fill name" only closes holes. */
    default String mode(String file) { return "REPLACE_ANY"; }

    enum Do { WAIT, PLAY, FEED, POWDER, CLOSER, DONE, BROKEN }
    /** What a status calls for. */
    static Do react(Status s, boolean started) {
        String m = s.message;
        if (m.equals("finished")) return Do.DONE;
        if (m.equals("schematicInvalid") || m.equals("schematicErrored") || m.equals("schematicExpired") || m.equals("schematicNotPlaced") || m.equals("targetOutsideRange")) return Do.BROKEN;
        if (m.equals("targetNotLoaded")) return Do.CLOSER;
        // stopped: what it once waited for says nothing any more, play shows what it really lacks
        if (s.state.equals("STOPPED") && !started) return Do.PLAY;
        if (m.equals("noGunpowder") || s.shotsLeft <= 0 && s.state.equals("PAUSED") && started) return Do.POWDER;
        if (m.equals("missingBlock") || !s.missing.isEmpty()) return Do.FEED;
        if (!s.state.equals("RUNNING")) return Do.PLAY;
        return Do.WAIT;
    }
    static String explain(String message) {
        return switch (message) {
            case "schematicInvalid" -> "the cannon says the schematic is not valid";
            case "schematicErrored" -> "the cannon could not read the schematic";
            case "schematicExpired" -> "the schematic file is gone from the server or has no blocks";
            case "schematicNotPlaced" -> "the schematic was not positioned";
            case "targetOutsideRange" -> "the site is more than " + Site.RANGE + " blocks from the cannon";
            default -> "the cannon says " + message;
        };
    }
}
