package factorybot.test;

import factorybot.core.*;
import java.nio.file.*;
import java.util.*;

/** Pictures of the menu: folder, a schematic file, jars with textures. */
final class Shots {
    public static void main(String[] a) throws Exception {
        Sim s = AllTests.builder(200, 90); String file = Path.of(a[1]).getFileName().toString().replace(".nbt", "");
        s.fake.files.put(file, Files.readAllBytes(Path.of(a[1])));
        for (int i = 2; i < a.length && a[i].endsWith(".nbt"); i++) s.fake.files.put(Path.of(a[i]).getFileName().toString().replace(".nbt", ""), Files.readAllBytes(Path.of(a[i])));
        s.start(AllTests.cfg()); s.step(); s.brain.cfg.castleSpot = new int[] {100, 70, -40}; s.brain.cfg.homeSpot = new int[] {12, 30};
        Chests.Rec r = new Chests.Rec(); r.dim = "minecraft:overworld"; r.block = "toms_storage:storage_terminal"; r.pos = P.pack(6, 64, 6); r.slots = 400; r.free = 40;
        String[] it = "polished_basalt 2432,polished_deepslate 1650,cobblestone 3085,cobbled_deepslate 4096,netherrack 2384,dirt 1664,quartz 840,tuff 727,granite 667,diorite 657,wheat_seeds 560,gold_nugget 529,iron_ingot 464,gravel 401,snowball 297,spruce_log 292,magma_block 279,raw_copper 258,diamond 216,flint 213,lapis_lazuli 208,calcite 205,amethyst_block 196,soul_sand 192,redstone 169,smooth_basalt 146,brick 123,stick 122,coal 105,iron_nugget 102,andesite 96,emerald 73,oak_log 64,sugar_cane 75,netherite_ingot 53,ender_pearl 16,blaze_rod 12,bread 30,apple 12,glass 90,oak_planks 128,arrow 200,string 44,bone 31,gunpowder 5,leather 20,book 9,obsidian 14,copper_ingot 180,clay_ball 90,white_wool 23,sand 340".split(",");
        for (String q : it) r.items.put("minecraft:" + q.split(" ")[0], Integer.parseInt(q.split(" ")[1]));
        s.brain.chests.all.put("x", r);
        s.brain.cannon = s.fake; if (file.length() > 0) { s.brain.order(AllTests.chat("build " + file + " 100 70 -40")); s.run(2); }
        factorybot.core.MenuShots.shoot(s.brain, a[0], Arrays.stream(a).filter(x -> x.endsWith(".jar")).toList(), file); System.exit(0);
    }
}
