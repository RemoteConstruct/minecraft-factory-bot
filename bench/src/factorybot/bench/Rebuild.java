package factorybot.bench;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import factorybot.core.*;
import java.util.*;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;

/** Puts a copied place up again, on the server side of a world of one's own. Never used on somebody else's server: there is no server side to reach there. */
public final class Rebuild {
    private final Copy c; private final ServerLevel w; private final int dx;
    private final BlockState[] states;
    private int part, phase;
    public int put, odd, filled, lost; public final Set<String> strange = new TreeSet<>();
    private final BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
    public Rebuild(Copy c, ServerLevel w, int dx) {
        this.c = c; this.w = w; this.dx = dx; states = new BlockState[c.palette.size()];
        var blocks = w.holderLookup(Registries.BLOCK);
        for (int i = 1; i < states.length; i++) {
            try { states[i] = BlockStateParser.parseForBlock(blocks, c.palette.get(i), false).blockState(); }
            catch (CommandSyntaxException | RuntimeException e) { strange.add(c.palette.get(i)); }
        }
    }
    public boolean main() { return c.main(); }
    public String progress() { return phase > 0 ? "chests" : 100 * part / Math.max(1, c.parts.size()) + "%"; }
    /** A few pieces of it, called once a tick. True when all of it stands. */
    public boolean step(int parts) {
        if (phase == 0) {
            for (int n = 0; n < parts && part < c.parts.size(); n++) section(c.parts.get(part++));
            if (part < c.parts.size()) return false;
            phase = 1; return false;
        }
        // vaults of several blocks find each other in the first ticks
        if (phase < 60) { phase++; return false; }
        if (phase == 60) { for (Copy.Box q : c.boxes) fill(q); vaults(); phase = 61; return false; }
        return true;
    }
    private void section(Copy.Part s) {
        w.getChunk((s.x() + dx) >> 4, s.z() >> 4);
        // from below, without telling the neighbours: nothing falls, flows or pops off while half of it stands
        for (int i = 0; i < 4096; i++) {
            char k = s.cells()[i]; if (k == 0) continue;
            BlockState to = states[k]; if (to == null) { odd++; continue; }
            p.set(s.x() + dx + (i & 15), s.y() + (i >> 8), s.z() + (i >> 4 & 15));
            if (w.isOutsideBuildHeight(p) || w.getBlockState(p) == to) continue;
            w.setBlock(p, to, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS); put++;
        }
    }
    private static ItemStack stack(String id, int n, int damage) {
        var i = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElse(null);
        if (i == null) return ItemStack.EMPTY;
        ItemStack s = new ItemStack(i, n); if (damage > 0 && s.isDamageableItem()) s.setDamageValue(Math.min(damage, s.getMaxDamage() - 1)); return s;
    }
    private void fill(Copy.Box q) {
        BlockPos at = new BlockPos(P.x(q.pos()) + dx, P.y(q.pos()), P.z(q.pos()));
        var h = w.getCapability(Capabilities.ItemHandler.BLOCK, at, null);
        for (var e : q.items().entrySet()) {
            int left = e.getValue(); ItemStack one = stack(e.getKey(), 1, 0);
            if (h == null || one.isEmpty()) { lost += left; continue; }
            while (left > 0) {
                ItemStack s = one.copyWithCount(Math.min(left, one.getMaxStackSize())); int had = s.getCount();
                for (int i = 0; i < h.getSlots() && !s.isEmpty(); i++) s = h.insertItem(i, s, false);
                int in = had - s.getCount(); left -= in; filled += in;
                if (in == 0) { lost += left; break; }
            }
        }
    }
    /** What only the terminal showed goes into the vaults, and what is over into the chests. */
    private void vaults() {
        Map<String, Integer> r = c.rest(); if (r.isEmpty()) return;
        List<Long> at = new ArrayList<>(), chests = new ArrayList<>();
        for (Copy.Part s : c.parts) for (int i = 0; i < 4096; i++) {
            char k = s.cells()[i]; if (k == 0 || !c.palette.get(k).contains("vault")) continue;
            at.add(P.pack(s.x() + (i & 15), s.y() + (i >> 8), s.z() + (i >> 4 & 15)));
        }
        for (Copy.Box q : c.boxes) chests.add(q.pos());
        at.addAll(chests);
        for (long p : at) {
            if (r.isEmpty()) return;
            int was = lost; Map<String, Integer> left = new TreeMap<>();
            for (var e : r.entrySet()) { lost = 0; fill(new Copy.Box(p, "", Map.of(e.getKey(), e.getValue()))); if (lost > 0) left.put(e.getKey(), lost); }
            lost = was; r = left;
        }
        for (int n : r.values()) lost += n;
    }
    /** To where the other one stood, with what they had on them. */
    public void player(ServerPlayer pl) {
        var inv = pl.getInventory(); inv.clearContent();
        for (Copy.Item i : c.bag) { ItemStack s = stack(i.id(), i.count(), i.damage()); if (!s.isEmpty() && i.slot() < inv.getContainerSize()) inv.setItem(i.slot(), s); }
        pl.teleportTo(w, c.x + dx, c.y + 0.1, c.z, (float) c.yaw, 0);
    }
    /** For trying it out: how much of it stands as it should. */
    public String check() {
        int same = 0, other = 0; Map<String, Integer> l = new TreeMap<>();
        for (Copy.Part s : c.parts) for (int i = 0; i < 4096; i++) {
            char k = s.cells()[i]; if (k == 0 || states[k] == null) continue;
            BlockState is = w.getBlockState(p.set(s.x() + dx + (i & 15), s.y() + (i >> 8), s.z() + (i >> 4 & 15)));
            if (is == states[k]) same++; else { other++; l.merge(BuiltInRegistries.BLOCK.getKey(states[k].getBlock()) + " is " + BuiltInRegistries.BLOCK.getKey(is.getBlock()), 1, Integer::sum); }
        }
        StringBuilder b = new StringBuilder(same + " as they should be, " + other + " not");
        l.entrySet().stream().sorted((a, d) -> d.getValue() - a.getValue()).limit(12).forEach(e -> b.append("; ").append(e.getKey()).append(' ').append(e.getValue()));
        return b.toString();
    }
}
