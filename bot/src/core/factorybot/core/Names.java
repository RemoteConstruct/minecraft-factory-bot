package factorybot.core;

import java.util.*;
import java.util.function.Predicate;

/** What item and block names mean to a player. Works on registry ids, so modded blocks are covered by their names. */
public final class Names {
    private Names() {}
    public static String path(String id) { int c = id.indexOf(':'); return c < 0 ? id : id.substring(c + 1); }

    private static final String[] NAT = {"stone", "dirt", "grass_block", "sand", "gravel", "deepslate", "leaves", "andesite", "diorite", "granite", "tuff",
        "netherrack", "basalt", "clay", "snow", "ice", "calcite", "_ore", "moss", "mud", "terracotta", "podzol", "mycelium", "roots", "mushroom_block",
        "limestone", "scoria", "scorchia", "asurine", "crimsite", "ochrum", "veridium", "nylium", "soul_soil", "soul_sand", "quicksoil", "aercloud", "magma", "log", "stem", "wart_block"};
    private static final String[] MADE = {"brick", "plank", "stairs", "slab", "wall", "polished", "smooth", "chiseled", "tile", "casing", "glass", "fence", "copycat",
        "cut_", "pillar", "glazed", "layered", "lamp", "button", "pressure", "stonecutter", "grindstone", "lodestone", "redstone_block", "stripped", "sign", "door", "chest"};
    /** Ground a player would dig through without thinking somebody built it. */
    static boolean ice(String id) { return id.endsWith(":ice") || id.endsWith("_ice"); }
    public static boolean natural(String id) {
        String p = path(id);
        for (String m : MADE) if (p.contains(m)) return false;
        for (String n : NAT) if (p.contains(n)) return true;
        return false;
    }

    /** What to break and what to count for a gather order. */
    public static final class Want {
        public String word;
        public Predicate<Cells.Info> block;
        public Predicate<String> item;
        public boolean tree, ore, crop, common;
        public int bestY = 9999;
    }
    static boolean fromOre(String i) { return i.startsWith("minecraft:raw_") || i.endsWith(":raw_zinc") || Set.of("minecraft:coal", "minecraft:redstone", "minecraft:diamond", "minecraft:lapis_lazuli", "minecraft:emerald").contains(i); }
    /** Pickaxe an ore needs: 0 wood, 1 stone, 2 iron. */
    static int tier(String id) { String p = path(id); if (id.equals("create:zinc_ore") || id.equals("create:deepslate_zinc_ore")) return 2; return p.matches(".*(redstone|gold|diamond|emerald).*") ? 2 : p.matches(".*(iron|copper|zinc|lapis|lead|tin|nickel).*") ? 1 : p.contains("coal") ? 0 : 2; }
    private static final Map<String, Integer> ORE_Y = Map.ofEntries(Map.entry("coal", 44), Map.entry("iron", 16), Map.entry("copper", 46), Map.entry("zinc", 20),
            Map.entry("gold", -16), Map.entry("lapis", 0), Map.entry("redstone", -57), Map.entry("diamond", -57), Map.entry("lead", 0), Map.entry("nickel", 0),
            Map.entry("uranium", -30), Map.entry("lithium", 0), Map.entry("silver", -16), Map.entry("tin", 30));

    /** Exactly this block (and its deepslate form) for exactly this item. */
    public static Want want(String block, String item) {
        Want w = want(block);
        String deep = block.replace(":", ":deepslate_"), ground = block.equals("minecraft:grass_block") ? "minecraft:dirt" : block;
        boolean crop = w.crop || Set.of("potatoes", "carrots", "beetroots").contains(path(block));
        w.block = i -> (i.id.equals(block) || i.id.equals(deep) || i.id.equals(ground)) && (!crop || i.is(Cells.RIPE));
        if (crop) { w.crop = true; w.common = false; }
        w.item = i -> i.equals(item);
        w.word = item;
        return w;
    }
    public static Want want(String raw) {
        String word = raw.toLowerCase(Locale.ROOT).trim();
        Want w = new Want();
        w.word = word;
        String p = path(word);
        boolean named = word.contains(":");
        if (!named && (p.equals("log") || p.equals("logs") || p.equals("wood") || p.equals("tree") || p.equals("trees"))) {
            w.tree = true;
            w.block = i -> i.is(Cells.LOG);
            w.item = Names::isLog;
            return w;
        }
        if (!named && (p.equals("ores") || p.equals("ore"))) {
            w.ore = true;
            w.bestY = 16;
            w.block = i -> i.is(Cells.ORE);
            w.item = i -> { String q = path(i); return q.startsWith("raw_") && !q.endsWith("_block") || q.endsWith("_ore") || Set.of("coal", "diamond", "emerald", "redstone", "lapis_lazuli", "quartz").contains(q); };
            return w;
        }
        if (p.endsWith("_log") || p.endsWith("_stem") && !p.contains("melon") && !p.contains("pumpkin")) {
            w.tree = true;
            w.block = i -> path(i.id).equals(p) && (!named || i.id.equals(word));
            w.item = i -> path(i).equals(p);
            return w;
        }
        if (!named && (p.equals("crops") || p.equals("crop"))) {
            w.crop = true;
            w.block = i -> i.is(Cells.RIPE);
            w.item = i -> List.of("wheat", "carrot", "potato", "beetroot", "tomato", "onion", "cabbage", "rice", "rice_panicle").contains(path(i));
            return w;
        }
        for (String c : new String[] {"wheat", "carrot", "potato", "beetroot", "onion", "cabbage", "tomato", "flax", "nether_wart"}) if (p.equals(c) || p.equals(c + "s") || p.equals(c + "es")) {
            w.crop = true;
            w.block = i -> i.is(Cells.RIPE) && path(i.id).contains(c);
            w.item = i -> path(i).equals(c) || c.equals("flax") && path(i).equals("flax");
            return w;
        }
        String m = p.replace("deepslate_", "").replace("nether_", "");
        if (m.startsWith("raw_")) m = m.substring(4); else if (m.endsWith("_ore")) m = m.substring(0, m.length() - 4); else if (m.endsWith("_lazuli")) m = "lapis"; else if (!ORE_Y.containsKey(m) && !m.equals("emerald") && !m.equals("quartz")) m = "";
        if (!m.isEmpty() && !p.endsWith("_block")) {
            String metal = m;
            w.ore = true;
            w.block = i -> i.is(Cells.ORE) && oreMetal(i.id).equals(metal);
            w.item = i -> { String q = path(i); return q.equals(metal) || q.equals("raw_" + metal) || q.startsWith(metal + "_lazuli") || q.equals("crushed_raw_" + metal) || q.endsWith(metal + "_ore"); };
            w.bestY = ORE_Y.getOrDefault(metal, 16);
            return w;
        }
        w.common = true;
        if (p.equals("stone") || p.equals("cobblestone") || p.equals("cobble")) {
            w.block = i -> path(i.id).equals("stone") || path(i.id).equals("cobblestone");
            w.item = i -> path(i).equals("cobblestone") || path(i).equals("stone");
        } else if (p.equals("dirt")) {
            w.block = i -> path(i.id).equals("dirt") || path(i.id).equals("grass_block");
            w.item = i -> path(i).equals("dirt");
        } else if (p.equals("cobbled_deepslate") || p.equals("deepslate")) {
            w.block = i -> path(i.id).equals("deepslate");
            w.item = i -> path(i).endsWith("deepslate");
            w.bestY = -10;
        } else if (p.equals("obsidian")) {
            w.block = i -> i.id.equals("minecraft:obsidian");
            w.item = i -> i.equals("minecraft:obsidian");
            w.bestY = -52;
        } else if (p.equals("flint")) {
            w.block = i -> path(i.id).equals("gravel");
            w.item = i -> path(i).equals("flint");
        } else if (p.equals("clay_ball") || p.equals("clay")) {
            w.block = i -> path(i.id).equals("clay");
            w.item = i -> path(i).equals("clay_ball");
        } else {
            w.block = i -> named ? i.id.equals(word) : path(i.id).equals(p);
            w.item = i -> named ? i.equals(word) : path(i).equals(p);
        }
        return w;
    }
    /** Words want() understands that are not ids. */
    public static boolean isGroup(String w) { Want x = w.contains(":") ? null : want(w); return x != null && (x.tree && !w.endsWith("_log") && !w.endsWith("_stem") || x.crop || x.ore && ORE_Y.containsKey(w)); }
    public static boolean isLog(String id) {
        String p = path(id);
        return (p.endsWith("_log") || p.endsWith("_wood") || p.equals("crimson_stem") || p.equals("warped_stem")) && !p.startsWith("stripped_");
    }
    public static String oreMetal(String id) {
        String p = path(id);
        if (!p.endsWith("_ore")) return "";
        p = p.substring(0, p.length() - 4);
        for (String s : new String[] {"deepslate_", "nether_", "end_", "holystone_"}) if (p.startsWith(s)) p = p.substring(s.length());
        return p;
    }
    /** minecraft:oak_log to minecraft:oak_sapling, or "" when that guess makes no sense. */
    public static String saplingFor(String log) {
        if (!log.endsWith("_log")) return "";
        return log.equals("minecraft:mangrove_log") ? "minecraft:mangrove_propagule" : log.substring(0, log.length() - 4) + "_sapling";
    }
    public static String seedFor(String cropBlock) {
        return switch (path(cropBlock)) {
            case "wheat" -> "minecraft:wheat_seeds";
            case "carrots" -> "minecraft:carrot";
            case "potatoes" -> "minecraft:potato";
            case "beetroots" -> "minecraft:beetroot_seeds";
            case "nether_wart" -> "minecraft:nether_wart";
            default -> "";
        };
    }
}
