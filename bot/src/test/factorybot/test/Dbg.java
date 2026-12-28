package factorybot.test;
import factorybot.core.*;
import java.nio.file.*;
import java.util.*;
public class Dbg { public static void main(String[] a) throws Exception {
  Path B = Path.of("/mnt/user-data/uploads/Games/Minecraft Factory Bot"); Recipes r = AllTests.db(); long t0=System.nanoTime(); r.pack = Pack.load(B.resolve("recipes_all.json"), B.resolve("sources.json")); System.out.println("load "+(System.nanoTime()-t0)/1000000+" ms, ways "+r.pack.ways.size());
  Resolver.World w = new Resolver.World(); w.seen = Set.of("minecraft:birch_log","minecraft:iron_ore");
  Resolver s = null; for (int i=0;i<3;i++){ long t=System.nanoTime(); s = new Resolver(r,w,Map.of()); System.out.println((System.nanoTime()-t)/1000000+" ms"); }
  Set<String> outs = new TreeSet<>(); for (var y : r.pack.ways) outs.add(y.out); int ok=0; for (String o : outs) if (s.cost(o)<1e9) ok++; System.out.println(ok+" of "+outs.size()+" by hand");
  for (String id : new String[]{"minecraft:iron_pickaxe","create:schematicannon","create:schematic_table","create:empty_schematic","create:andesite_casing","create:mechanical_press","create:mechanical_mixer","create:water_wheel","minecraft:gunpowder","create:brass_ingot","create:precision_mechanism","minecraft:blaze_rod","minecraft:bread","minecraft:torch","minecraft:diamond_pickaxe","create:millstone","create:deployer","create:encased_fan","create:depot","minecraft:quartz","create:polished_rose_quartz","minecraft:shield"}) { var p=s.plan(Map.of(id,1),Map.of()); System.out.println(id+" cost "+Math.round(s.cost(id))+"\n    "+p.acts+"\n    "+p.impossible); }
}}
