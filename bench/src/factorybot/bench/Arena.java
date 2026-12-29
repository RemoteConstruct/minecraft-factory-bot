package factorybot.bench;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

/** Hundreds of fights in the real game, the same ones for every version of the bot. */
final class Arena {
    static String[] FOES = System.getProperty("foes") != null ? System.getProperty("foes").replace("+", " ").split(",") : new String[] {"zombie", "zombie zombie", "zombie zombie zombie", "skeleton", "skeleton zombie", "skeleton skeleton", "creeper", "creeper zombie", "spider"};
    static final String[] GEAR = System.getProperty("foes") != null ? new String[] {"stone", "helmet+shield", "iron"} : new String[] {"stone", "helmet+shield"};
    static final double[] HP = System.getProperty("foes") != null ? new double[] {20} : new double[] {20, 9};
    final int reps = Integer.getInteger("arena", 2);
    private int n = -1, t, k, total = FOES.length * GEAR.length * HP.length * 2 * reps; private final List<Mob> foes = new ArrayList<>();
    private double low; private boolean over = true, died; private int settle;
    final Map<String, double[]> sum = new TreeMap<>();
    private final StringBuilder bad = new StringBuilder();
    /** Everything that is out to hurt people, with what the game says about it. */
    static void list(ServerLevel l) {
        StringBuilder all = new StringBuilder();
        for (var type : BuiltInRegistries.ENTITY_TYPE) try {
            Entity e = type.create(l);
            if (!(e instanceof Mob m) || !(e instanceof net.minecraft.world.entity.monster.Enemy) && type.getCategory() != MobCategory.MONSTER) { if (e != null) e.discard(); continue; }
            var A = net.minecraft.world.entity.ai.attributes.Attributes.class;
            Bench.LOG.info(String.format(Locale.ROOT, "[mob] %s hp %.0f dmg %.1f speed %.2f armor %.0f sight %.0f ranged %b fly %b size %.1fx%.1f", BuiltInRegistries.ENTITY_TYPE.getKey(type), m.getMaxHealth(), at(m, net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE), at(m, net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED), at(m, net.minecraft.world.entity.ai.attributes.Attributes.ARMOR), at(m, net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE), m instanceof net.minecraft.world.entity.monster.RangedAttackMob, m instanceof FlyingMob || m.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.FlyingPathNavigation, m.getBbWidth(), m.getBbHeight()));
            m.discard();
        } catch (Throwable t) { Bench.LOG.info("[mob] {} cannot be made: {}", BuiltInRegistries.ENTITY_TYPE.getKey(type), t.toString()); }
    }
    private static double at(Mob m, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> a) { return m.getAttributes().hasAttribute(a) ? m.getAttributeValue(a) : 0; }
    boolean done() { return n >= total; }
    private int foe() { return n / (GEAR.length * HP.length * 2) % FOES.length; }
    private int hp() { return n / (GEAR.length * 2) % HP.length; }
    String name() { return (n % 2 == 0 ? "cave" : "tunnel") + " | " + GEAR[n / 2 % GEAR.length] + " | " + FOES[foe()] + " | hp " + (int) HP[hp()]; }

    private static ItemStack item(String id, int c) { return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(id)), c); }
    /** Sets up the next one. True when the bot may begin. */
    boolean next(Me me) {
        n++; if (done()) return false;
        Random r = new Random(1000 + n);
        ServerLevel l = me.level(); var p = me.player();
        List<Entity> old = new ArrayList<>(); for (Entity e : l.getAllEntities()) if (e != null && e != p) old.add(e); for (Entity e : old) e.discard();
        boolean cave = n % 2 == 0; int gear = n / 2 % GEAR.length;
        BlockState st = Blocks.STONE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int x = -26; x <= 26; x++) for (int z = -26; z <= 26; z++) for (int y = 94; y <= 112; y++) {
            boolean in = cave ? y >= 100 && y <= 103 && (Math.abs(x) <= 9 && Math.abs(z) <= 7 && !(Math.abs(x) == 4 && Math.abs(z) == 3) || Math.abs(z) <= 1 && y <= 102 && x < 0 && x > -24) : y >= 100 && y <= 101 && Math.abs(x) <= 22 && z == 0 || y >= 100 && y <= 102 && x >= -9 && x <= -7 && Math.abs(z) <= 1;
            l.setBlock(q.set(x, y, z), in ? air : st, 2 | 16);
        }
        if (cave) l.setBlock(new BlockPos(8, 100, 6), Blocks.TORCH.defaultBlockState(), 3);
        if (p.isDeadOrDying()) p.live();
        p.removeAllEffects(); p.clearFire(); p.setHealth((float) HP[hp()]); p.getFoodData().setFoodLevel(18); p.getFoodData().setSaturation(3); p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO); p.fallDistance = 0;
        p.teleportTo(l, -7.5, 100, 0.5, -90, 0);
        var inv = p.getInventory(); inv.clearContent();
        inv.setItem(0, item(gear == 2 ? "iron_sword" : "stone_sword", 1)); inv.setItem(1, item("stone_pickaxe", 1)); inv.setItem(2, item("cobblestone", 40)); inv.setItem(3, item("bread", 5)); inv.setItem(4, item("torch", 8));
        if (gear >= 1) { inv.offhand.set(0, item("shield", 1)); inv.armor.set(3, item("iron_helmet", 1)); }
        if (gear == 2) { inv.armor.set(2, item("iron_chestplate", 1)); inv.armor.set(1, item("iron_leggings", 1)); inv.armor.set(0, item("iron_boots", 1)); }
        foes.clear();
        for (String f : FOES[foe()].split(" ")) {
            Mob m = (Mob) BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(f)).create(l);
            if (cave) m.moveTo(4 + r.nextDouble() * 4, 100, r.nextInt(11) - 5 + 0.5, 90, 0); else m.moveTo(foes.size() % 2 == 1 ? -18.5 : 5.5 + foes.size() * 2, 100, 0.5, 90, 0);
            m.finalizeSpawn(l, l.getCurrentDifficultyAt(m.blockPosition()), MobSpawnType.COMMAND, null);
            if (m instanceof net.minecraft.world.entity.monster.Zombie z) z.setBaby(false);
            if (m.getVehicle() != null) m.stopRiding();
            m.setPersistenceRequired(); l.addFreshEntity(m); m.setTarget(p); foes.add(m);
        }
        t = 0; low = HP[hp()]; died = false; settle = 0;
        return true;
    }
    /** After each tick. True when this one is over. */
    boolean watch(Me me) {
        if (n < 4 && t % 3 == 0) for (Mob m : foes) Bench.LOG.info("[foe] {} {} {} hp {} removed {} {}", n, t, m.blockPosition(), m.getHealth(), m.getRemovalReason(), m.level().getDifficulty());
        t++; low = Math.min(low, me.player().getHealth()); died |= me.player().isDeadOrDying();
        int left = 0; for (Mob m : foes) if (m.isAlive()) left++;
        if (left == 0) settle++;
        if (!died && settle < 20 && t < 1200) return false;
        double[] s = sum.computeIfAbsent(name(), x -> new double[5]);
        s[0]++; if (died) s[1]++; else s[2] += HP[hp()] - low; s[3] += t; s[4] += foes.size() - left;
        if (died) bad.append(n).append(' ');
        return true;
    }
    String report() {
        StringBuilder b = new StringBuilder(); Map<String, double[]> g = new TreeMap<>(); double[] all = new double[5];
        for (var e : sum.entrySet()) {
            double[] s = e.getValue(); b.append(String.format(Locale.ROOT, "%n%-46s died %.0f/%.0f  lost %.1f  %.0f ticks  killed %.1f", e.getKey(), s[1], s[0], s[0] > s[1] ? s[2] / (s[0] - s[1]) : 0, s[3] / s[0], s[4] / s[0]));
            String[] k = e.getKey().split(" \\| "); for (double[] a : List.of(all, g.computeIfAbsent(k[0] + ", " + k[1] + ", " + k[3], x -> new double[5]))) for (int i = 0; i < 5; i++) a[i] += s[i];
        }
        for (var e : g.entrySet()) b.append(String.format(Locale.ROOT, "%nALL %s: died %.0f of %.0f, lost %.1f", e.getKey(), e.getValue()[1], e.getValue()[0], e.getValue()[2] / Math.max(1, e.getValue()[0] - e.getValue()[1])));
        return b + String.format(Locale.ROOT, "%nTOTAL died %.0f of %.0f, lost %.1f, %.0f ticks; dead in %s", all[1], all[0], all[2] / Math.max(1, all[0] - all[1]), all[3] / all[0], bad);
    }
}
