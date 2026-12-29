package factorybot.core;

import java.util.*;

/**
 * How everything that lives in this pack fights, told beforehand and not found out by dying. Health, damage and size are what the
 * game itself gives for each kind; the ways are from the code of the mods. One line each, and the tactics follow from the ways,
 * so that a new creature needs a line here and nothing else.
 */
public final class Foes {
    /** S shoots, C climbs, F flies or goes through walls, T teleports, L leaps, B carries a shield, X blows up, K throws me far, E a bad effect with every hit, W only in water, A lies in wait, N only when I start it, ! not for me. */
    public record Way(String id, double hp, double damage, double height, String ways, String advice) { boolean is(char c) { return ways.indexOf(c) >= 0; } }
    private static final Map<String, Way> ALL = new HashMap<>();
    private static void w(String id, double hp, double damage, double height, String ways, String advice) { ALL.put(id.indexOf(':') < 0 ? "minecraft:" + id : id, new Way(id, hp, damage, height, ways, advice)); }
    static {
        w("zombie", 20, 3, 1.95, "", "walks straight at me"); w("husk", 20, 3, 1.95, "E", "as a zombie, makes hungry"); w("drowned", 20, 3, 1.95, "S", "some throw a trident; out of the water");
        w("zombie_villager", 20, 3, 1.95, "", "as a zombie"); w("zombified_piglin", 20, 8, 1.95, "N", "never the first hit: all of them come"); w("piglin", 16, 5, 1.95, "NS", "wear gold");
        w("piglin_brute", 50, 13, 1.95, "!", "from above only"); w("hoglin", 40, 6, 1.4, "K", "throws me up"); w("zoglin", 40, 6, 1.4, "K", "as a hoglin");
        w("skeleton", 20, 4, 1.99, "S", "shoots every one to two seconds: shield up while it draws, in after the arrow"); w("stray", 20, 4, 1.99, "SE", "as a skeleton, slows"); w("bogged", 16, 3, 1.99, "SE", "as a skeleton, poison");
        w("spider", 16, 2, 0.9, "CL", "climbs after me"); w("cave_spider", 12, 2, 0.5, "CLE", "poison"); w("creeper", 20, 20, 1.7, "X", "one hit, seven blocks off");
        w("witch", 26, 4, 1.95, "SE", "throws every three seconds, drinks when hurt: close in fast"); w("slime", 16, 3, 2, "", "jumps"); w("magma_cube", 16, 5, 2, "", "jumps"); w("silverfish", 8, 1, 0.3, "", "calls others from the stone");
        w("phantom", 20, 3, 0.5, "F", "dives: hit it when it comes down"); w("pillager", 24, 4, 1.95, "S", "crossbow, three seconds to load"); w("vindicator", 24, 13, 1.95, "", "axe, from above"); w("evoker", 24, 12, 1.95, "S!", "fangs in a line and vexes");
        w("illusioner", 32, 4, 1.95, "S", "only one of them is real"); w("ravager", 100, 12, 2.2, "K!", "runs me over"); w("vex", 14, 6, 0.8, "F", "through walls, gone after half a minute"); w("warden", 500, 30, 2.9, "S!", "creep away");
        w("blaze", 20, 6, 1.8, "SF", "three balls, then five seconds nothing: go in then"); w("ghast", 10, 17, 4, "SF!", "hit the ball back or get under a roof"); w("wither_skeleton", 20, 8, 2.4, "E", "does not fit under two and a half blocks, withers");
        w("enderman", 40, 7, 2.9, "TN", "do not look at it; under a roof two high"); w("endermite", 8, 2, 0.3, "", ""); w("guardian", 30, 6, 0.85, "SW", "break the line of sight"); w("elder_guardian", 80, 8, 2, "SW!", "");
        w("shulker", 30, 4, 1, "SE", "hits only count while it is open"); w("breeze", 30, 6, 1.77, "SK", "throws arrows back: blade only"); w("wither", 300, 15, 3.5, "SF!", ""); w("ender_dragon", 200, 15, 8, "F!", "");
        // Eternal Nether: the fortress is full of these
        w("eternalnether:wither_skeleton_knight", 60, 10, 2.4, "BE", "shield up in front until an axe breaks it, then slow and heavy: from above or round its back"); w("eternalnether:corpor", 60, 10, 2.4, "E", "slow and strong with an axe: hit and step back, or from above");
        w("eternalnether:wraither", 24, 8, 2.4, "E", "faster than a wither skeleton"); w("eternalnether:wex", 14, 6, 0.8, "FE", "a vex that withers"); w("eternalnether:warped_enderman", 55, 8.5, 2.9, "TE", "as an enderman, but it starts");
        w("eternalnether:piglin_hunter", 50, 12, 1.95, "BS!", "crossbow and axe, blocks"); w("eternalnether:piglin_prisoner", 24, 6, 1.95, "NS", "a friend when freed: leave it alone");
        // Better Nether and End
        w("betternether:naga", 10, 5, 2.75, "SE", "spits wither from afar, has little life: straight in"); w("betternether:skull", 4, 3, 0.63, "F", "burns, one hit"); w("betternether:jungle_skeleton", 20, 6, 1.99, "", "a skeleton with a blade and no bow"); w("betternether:hydrogen_jellyfish", 1, 20, 5, "XF!", "blows up when hit: never touch");
        w("betternether:flying_pig", 6, 3, 1.25, "FN", ""); w("betterend:shadow_walker", 20, 4.5, 1.95, "E", "blinds"); w("betterend:end_slime", 16, 3, 2, "", "jumps");
        // Quark
        w("quark:forgotten", 60, 8, 2.4, "SE", "bow from afar, blade close by, blinds: round a corner and then in"); w("quark:foxhound", 8, 4, 0.8, "L", "sets me on fire, small and quick"); w("quark:wraith", 20, 3, 1.95, "FE", "through walls, slows"); w("quark:stoneling", 8, 0, 1, "N", "harmless");
        // Friends and Foes
        w("friendsandfoes:iceologer", 24, 6, 1.95, "SE", "drops ice from above: never stand still, straight in"); w("friendsandfoes:illusioner", 24, 4, 1.95, "ST", "copies vanish with one hit"); w("friendsandfoes:mauler", 20, 8, 0.56, "LN", "leave it alone");
        w("friendsandfoes:wildfire", 120, 8, 2.81, "SFBK!", "four shields to break first"); w("friendsandfoes:barnacle", 40, 4, 0.9, "W", "pulls me down: out of the water"); w("friendsandfoes:crab", 12, 2, 0.56, "CN", "harmless");
        // Aether
        w("aether:aechor_plant", 15, 4, 1, "SE", "does not move: out of its sight"); w("aether:cockatrice", 20, 5, 2.15, "SE", "poison needles"); w("aether:zephyr", 5, 3, 1.75, "SFK", "blows me off the island: away from the edge"); w("aether:whirlwind", 10, 1, 1.8, "K", "carries me off"); w("aether:evil_whirlwind", 10, 1, 1.8, "K", "as a whirlwind");
        w("aether:blue_swet", 12, 3, 1.5, "L", "swallows me: hit it from inside"); w("aether:golden_swet", 12, 3, 1.5, "L", "as a blue one"); w("aether:mimic", 40, 5, 2, "A", "was a chest"); w("aether:sentry", 10, 5, 0.9, "XA", "blows up beside me: one hit from the side");
        w("aether:valkyrie", 50, 10, 1.95, "TN!", "only fights who hits it"); w("aether:valkyrie_queen", 500, 13.5, 1.95, "TS!N", ""); w("aether:fire_minion", 40, 15, 1.95, "E!", "burns"); w("aether:slider", 400, 14, 2, "K!N", "only a pickaxe hurts it"); w("aether:sun_spirit", 500, 15, 3.4, "SF!N", "only ice hurts it");
        w("artifacts:mimic", 60, 5, 0.88, "AL", "was a chest: three hits after each jump, worth it for what it holds"); w("supplementaries:plunderer", 24, 8, 1.95, "S", "a pirate, blade and cannon"); w("createnuclear:irradiated_wolf", 8, 4, 0.85, "LN", ""); w("createnuclear:irradiated_cat", 10, 3, 0.7, "N", "");
    }
    public static Way of(String type) { return ALL.get(type); }
    public static int known() { return ALL.size(); }
    /** The numbers for the reckoning in Threats, for whatever has none there yet. */
    static void tell(Map<String, Threats.Kind> kinds) {
        for (var e : ALL.entrySet()) {
            Way w = e.getValue(); if (kinds.containsKey(e.getKey())) continue;
            kinds.put(e.getKey(), new Threats.Kind(Math.max(1, w.damage * 0.75), w.hp, w.is('S') ? 14 : w.is('L') ? 3 : 2.2, w.is('F') ? 4.5 : 3, w.is('X'), w.is('N'), w.is('!')));
            if (w.is('S')) Threats.ARCHERS.add(e.getKey());
        }
    }
    /** How much harder than the plain ones of its kind: a mob with a backpack hits three times as hard, that is measured. */
    static double fury(Sighting s) { return s.pack ? 3 : 1; }
    /** What it takes to bring it down, armour counted in. */
    static double life(Sighting s) { return Math.max(1, s.health) / (1 - Math.min(20, s.armor) * 0.032); }
    /**
     * It has to walk up to me and only reaches what stands on its own level: from a block higher than its head I hit it and it never hits me.
     * What shoots, climbs, flies, leaps, teleports or blows up is another matter.
     */
    static boolean grounded(Sighting s) {
        Way w = of(s.type); if (s.drawing) return false;
        if (w == null) return false;
        return "SCFTLXW".chars().noneMatch(c -> w.is((char) c)) && !s.type.contains("slime") && !s.type.contains("cube");
    }
    /** So many blocks up that is. */
    static int above(Sighting s) { return Math.max(2, (int) Math.ceil(s.height - 0.05)); }
}
