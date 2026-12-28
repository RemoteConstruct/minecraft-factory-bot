package factorybot.core;

import java.util.List;

/** The claim map of the land claiming mod, as its own map screen shows it to the player. */
public interface Claims {
    enum Owner { FREE, OURS, OTHER, UNKNOWN }
    /** Ask the server for the chunks around the player, the way the claim map does when it opens. */
    void look();
    /** How many chunks to each side of the player the claim map shows. */
    default int view() { return 7; }
    Owner owner(int cx, int cz);
    /** The same without asking first: what the map in this client says already. */
    default Owner peek(int cx, int cz) { return owner(cx, cz); }
    /** The name of the team a chunk belongs to. */
    default String team(int cx, int cz) { return "another team"; }
    /** Chunks claimed and allowed, or null when not known yet. */
    int[] limit();
    /** Claim these free chunks. There is no way to unclaim from here. */
    void claim(List<int[]> chunks);
}
