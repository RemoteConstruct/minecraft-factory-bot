package factorybot.core;

import com.google.gson.*;
import java.util.*;

/**
 * One level of the mine, laid out once and kept for good: the room at the foot of the stairs, a hall that runs off to one side,
 * and from the hall branches forwards and backwards. Ore is chased wherever it leads, but the digging goes on where it left off,
 * at the same height and in the same direction.
 *
 * The distances are not guesses. With vein shapes and heights as the game makes them, holes every four blocks see about as much
 * as holes every three and cost a quarter less digging, and branches twelve apart leave no rock looked at twice.
 */
final class Pit {
    static final int FIRST = 8, APART = 12, LONG = 48, HALL = 5, POKE = 4;
    final String dim;
    final int x, y, z, hx, hz;
    /** How far each branch has got: 1, 2, 3 ... forwards, -1, -2, -3 ... backwards. */
    final Map<Integer, Integer> dug = new TreeMap<>();
    /** How far the hall reaches. */
    int hall;
    /** The one being worked on, 0 for none. */
    int at;
    Pit(String dim, int x, int y, int z, int hx, int hz) { this.dim = dim; this.x = x; this.y = y; this.z = z; this.hx = hx; this.hz = hz; }

    /** Which way a branch runs: across the hall. */
    int dx(int b) { return b == 0 ? hx : b > 0 ? hz : -hz; }
    int dz(int b) { return b == 0 ? hz : b > 0 ? -hx : hx; }
    int off(int b) { return FIRST + APART * (Math.abs(b) - 1); }
    /** A place in a branch, so many blocks in from the hall. */
    int[] spot(int b, int in) { if (b == 0) return new int[] {x + hx * in, y, z + hz * in}; return new int[] {x + hx * off(b) + dx(b) * in, y, z + hz * off(b) + dz(b) * in}; }
    int got(int b) { return dug.getOrDefault(b, 0); }
    boolean over(int b) { return got(b) >= LONG; }
    /** The next one to work on: the one I am in, then in order from the stairs outwards. 0 when the level is worked out. */
    int next() {
        if (at != 0 && !over(at)) return at;
        for (int k = 1; k <= HALL; k++) for (int s = 1; s >= -1; s -= 2) if (!over(k * s)) return at = k * s;
        return at = 0;
    }
    void close(int b) { dug.put(b, LONG); }
    /** How far along its line this place is, or -1 when it is not on it. */
    int along(int b, int px, int py, int pz) {
        int[] o = spot(b, 0); int in = (px - o[0]) * dx(b) + (pz - o[2]) * dz(b), side = Math.abs((px - o[0]) * dz(b)) + Math.abs((pz - o[2]) * dx(b));
        return Math.abs(py - y) <= 1 && side == 0 && in >= 0 ? in : -1;
    }
    JsonObject json() {
        JsonObject o = new JsonObject(); o.addProperty("dimension", dim); for (Object[] q : new Object[][] {{"x", x}, {"y", y}, {"z", z}, {"hx", hx}, {"hz", hz}, {"at", at}, {"hall", hall}}) o.addProperty((String) q[0], (Integer) q[1]);
        JsonObject d = new JsonObject(); dug.forEach((k, v) -> d.addProperty("" + k, v)); o.add("dug", d); return o;
    }
    static Pit from(JsonObject o) {
        Pit p = new Pit(o.get("dimension").getAsString(), o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt(), o.get("hx").getAsInt(), o.get("hz").getAsInt());
        p.at = o.get("at").getAsInt(); p.hall = o.get("hall").getAsInt(); for (var e : o.getAsJsonObject("dug").entrySet()) p.dug.put(Integer.parseInt(e.getKey()), e.getValue().getAsInt()); return p;
    }
    public String toString() { return "mine at " + x + " " + y + " " + z + ", hall to the " + (hx > 0 ? "east" : hx < 0 ? "west" : hz > 0 ? "south" : "north") + ", branches " + dug; }
}
