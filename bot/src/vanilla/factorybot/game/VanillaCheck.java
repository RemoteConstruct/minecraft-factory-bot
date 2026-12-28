package factorybot.game;

import factorybot.core.*;
import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Boots the real vanilla registries (no window, no world) and checks how blocks and items are understood. Tags are not loaded here. */
public final class VanillaCheck {
    static void set(Class<?> c, String f, Object v) throws Exception { Field x = c.getDeclaredField(f); x.setAccessible(true); x.set(null, v); }
    public static void main(String[] a) throws Throwable {
        set(net.neoforged.fml.loading.FMLLoader.class, "gamePath", Path.of("/tmp/boot"));
        set(net.neoforged.fml.loading.FMLLoader.class, "dist", net.neoforged.api.distmarker.Dist.CLIENT);
        net.neoforged.fml.loading.LoadingModList l = net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        set(net.neoforged.fml.loading.FMLLoader.class, "loadingModList", l);
        net.neoforged.fml.ModList.of(List.of(), List.of());
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        Map<String, Cells.Info> m = new TreeMap<>();
        int n = 0, walls = 0;
        for (var b : BuiltInRegistries.BLOCK) for (BlockState s : b.getStateDefinition().getPossibleStates()) {
            Cells.Info i = Eyes.describe(s, EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            n++;
            if (i.hardness == -1 && i.is(Cells.MACHINE) && i.needsTool && !i.id.contains("command") && !i.id.contains("structure") && !i.id.contains("jigsaw")) { walls++; System.out.println("fallback: " + i.state); }
            m.putIfAbsent(i.id, i);
            m.put(i.state, i);
        }
        System.out.println(n + " block states understood, " + walls + " fell back to wall");
        for (String k : a) { Cells.Info i = m.get(k); System.out.println(i == null ? k + " ?" : i.state + " h=" + i.height + " hard=" + i.hardness + " flags=" + names(i.flags)); }
        for (String it : new String[] {"diamond_sword", "stone_pickaxe", "bread", "rotten_flesh", "chicken", "golden_apple", "shield", "cobblestone", "torch", "sand"}) {
            ItemView v = Body.view(new ItemStack(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(it))), 0);
            System.out.println(it + " attack=" + v.attack + "/" + v.attackSpeed + " food=" + v.nutrition + " risky=" + v.riskyFood + " build=" + v.building + " kind=" + v.kind + " dur=" + v.maxDamage);
        }
    }
    static String names(int f) throws Exception { StringBuilder s = new StringBuilder(); for (Field x : Cells.class.getFields()) if (x.getType() == int.class && !x.getName().equals("NOTABLE") && (f & x.getInt(null)) != 0) s.append(x.getName()).append(' '); return s.toString(); }
}
