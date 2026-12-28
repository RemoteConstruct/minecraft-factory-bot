package factorybot.bench;

import com.mojang.logging.LogUtils;
import factorybot.core.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/** The bot on a server without a screen, one decision for every tick, as fast as the processor goes. For testing on a private machine only. */
@Mod(value = "factorybench", dist = Dist.DEDICATED_SERVER)
public final class Bench {
    static final Logger LOG = LogUtils.getLogger();
    private final Config cfg = new Config();
    private final Out out = new Out();
    private final Head head = new Head(new Random(7));
    private final Me me = new Me();
    private Eyes eyes; private Body body; private Brain brain;
    private FileLink link;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "bench-io"); t.setDaemon(true); return t; });
    private String key = "", world = "bench";
    private long ticks, since, sinceTicks, brainNanos; private int errors, deadFor;
    private boolean started; private int traced, lastCount, frozen; private Film film; private long base;

    public Bench(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> { try { begin(e.getServer()); } catch (Throwable t) { LOG.error("bench", t); } });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Pre e) -> { if (started) try { tick(); } catch (Throwable t) { if (errors++ < 20) LOG.error("bench tick", t); if (brain != null) brain.hiccup("tick", t); } });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> { if (brain != null) { started = false; brain.leave(); io.shutdown(); try { io.awaitTermination(5, TimeUnit.SECONDS); } catch (InterruptedException x) { /* leaving */ } } });
    }
    private Recipes book; private Arena arena;
    private void make() {
        Cells cells = new Cells();
        eyes = new Eyes(me, cells); body = new Body(me, eyes, cells);
        brain = new Brain(body, eyes, cells, cfg, Runnable::run, io, new Random(11));
        brain.say = t -> LOG.info("[say] {}", t);
        brain.logger = t -> { LOG.info("[bot] {}", t); if (film != null && (t.startsWith("plan_step") || t.startsWith("death") || t.startsWith("barren") || t.startsWith("respawned") || t.startsWith("done build"))) film.event(me.level() == null ? 0 : me.level().getGameTime(), t); };
        try { brain.cannon = (Cannon) Class.forName("factorybot.bench.BenchCannon").getDeclaredConstructor(Config.class, Me.class).newInstance(cfg, me); } catch (Throwable t) { LOG.warn("no cannon: {}", t.toString()); }
        if (book != null) brain.recipes = book;
    }
    private void begin(net.minecraft.server.MinecraftServer s) throws Exception {
        List<String> bad = cfg.load(Path.of("factorybot.cfg").toAbsolutePath()); for (String b : bad) LOG.warn("cfg: {}", b);
        me.join(s, "FactoryBot");
        make();
        link = new FileLink(Path.of(cfg.linkDir)); brain.link = link;
        Path home = Path.of(cfg.routesFile);
        Recipes r = Recipes.load(home); r.pack = Pack.load(home.resolveSibling("recipes_all.json"), home.resolveSibling("sources.json"));
        r.book = new Book(s.getRecipeManager(), s.registryAccess());
        brain.recipes = book = r;
        if (Integer.getInteger("arena", 0) > 0) { arena = new Arena(); started = true; if (Boolean.getBoolean("list")) Arena.list(s.overworld()); var g = s.getGameRules(); g.getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, s); g.getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, s); g.getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE).set(false, s); s.overworld().setDayTime(18000); return; }
        brain.stations.load(Path.of(cfg.modulesFile));
        brain.plan.load(Path.of(cfg.planFile));
        film = new Film(Path.of("film.jsonl").toAbsolutePath());
        started = true; since = System.nanoTime();
        LOG.info("bench ready: {} steps, {} modules", brain.plan.steps.size(), brain.stations.modules.size());
    }
    private final Stage stage = new Stage();
    private String start() { try { return brain.order(Orders.fromChat("plan start")); } catch (Orders.Bad e) { return e.getMessage(); } }
    private boolean fighting; private String fight = "";
    private void arenaTick() {
        if (arena.done()) return;
        if (ticks++ == 0) { for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) me.level().setChunkForced(x, z, true); me.player().teleportTo(0.5, 101, 0.5); me.player().setInvulnerable(true); }
        if (ticks < 200) return;
        if (ticks == 200) me.player().setInvulnerable(false);
        if (!fighting) {
            if (!arena.next(me)) { LOG.info("[arena] {}", arena.report()); return; }
            fighting = true; fight = arena.name(); make(); key = ""; body.forget(); eyes.blink(); body.newTick();
            brain.enter(Path.of("memory").toAbsolutePath(), "arena" + System.nanoTime(), eyes.dimension());
            head.sync(body.yaw(), body.pitch()); head.release();
            try { brain.order(Orders.fromChat("goto 7 100 0")); } catch (Orders.Bad e) { LOG.warn("{}", e.getMessage()); }
        }
        if (!body.dead()) step();
        if (arena.watch(me)) { fighting = false; brain.leave(); }
    }
    private void step() {
        eyes.blink(); body.newTick();
        brain.perceive(102, 70, 128);
        out.clear(); brain.act(out);
        if (!body.containerOpen()) {
            if (Math.abs(Head.wrap(head.yaw - body.yaw())) > 0.05 || Math.abs(head.pitch - body.pitch()) > 0.05) head.sync(body.yaw(), body.pitch());
            if (out.look) head.aim(out.yaw, out.pitch, out.urgent, out.precise, out.follow, out.planned);
            for (int i = 0; i < 3; i++) head.step(0.05 / 3);
            me.player().setYRot((float) head.yaw); me.player().setXRot((float) Math.max(-90, Math.min(90, head.pitch))); me.player().setYHeadRot((float) head.yaw);
        }
        head.sync(body.yaw(), body.pitch());
        body.apply(out);
    }
    private void tick() {
        if (arena != null) { arenaTick(); return; }
        long t0 = System.nanoTime();
        ticks++;
        eyes.blink(); body.newTick();
        String k = eyes.dimension();
        if (!k.equals(key)) { body.release(); brain.enter(Path.of("memory").toAbsolutePath(), world, k); key = k; }
        if (body.dead()) {
            if (brain.run != Brain.Run.DEAD) { out.clear(); body.release(); body.forget(); var d = me.player().getLastDamageSource(); brain.died(d == null ? "unknown" : d.getMsgId() + (d.getEntity() == null ? "" : " by " + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(d.getEntity().getType()))); deadFor = 0; }
            brain.listen(null);
            if (++deadFor > 60) me.player().live();
            return;
        }
        if (brain.run == Brain.Run.DEAD) brain.respawned();
        // nobody may stand here frozen without anyone noticing
        if (me.player().tickCount != lastCount) { lastCount = me.player().tickCount; frozen = 0; }
        else if (++frozen % 100 == 0) { LOG.warn("[bench] FROZEN: the player has not been ticked for {} ticks at {}, putting it back", frozen, me.player().blockPosition()); me.player().put(me.level(), me.player().position(), me.player().getYRot()); }
        brain.perceive(102, 70, 128);
        brain.listen(null);
        if (ticks == 100) { LOG.info("plan: {}", start()); }
        if (ticks > 100 && ticks % 20 == 0) stage.tick(brain, me, LOG);
        if (brain.run != Brain.Run.RUNNING) { out.clear(); body.release(); }
        else {
            out.clear();
            brain.act(out);
            if (!body.containerOpen()) {
                if (Math.abs(Head.wrap(head.yaw - body.yaw())) > 0.05 || Math.abs(head.pitch - body.pitch()) > 0.05) head.sync(body.yaw(), body.pitch());
                if (out.look) head.aim(out.yaw, out.pitch, out.urgent, out.precise, out.follow, out.planned);
                for (int i = 0; i < 3; i++) head.step(0.05 / 3);
                me.player().setYRot((float) head.yaw); me.player().setXRot((float) Math.max(-90, Math.min(90, head.pitch))); me.player().setYHeadRot((float) head.yaw);
                head.sync(body.yaw(), body.pitch());
            } else head.sync(body.yaw(), body.pitch());
            body.apply(out);
            if (ticks % 100 == 0 && Files.exists(Path.of("trace"))) { traced = 100; try { Files.delete(Path.of("trace")); } catch (java.io.IOException e) { /* again then */ } }
            if (traced > 0) { traced--; var p = me.player(); var c = body.cross(); LOG.info(String.format(Locale.ROOT, "[trace] %.2f %.2f %.2f v%.2f %.2f %.2f g%b w%b y%.0f p%.0f %s%s%s%s%s%s%s%s%s at %s %s slot %d in %s on %s", p.getX(), p.getY(), p.getZ(), p.getDeltaMovement().x, p.getDeltaMovement().y, p.getDeltaMovement().z, p.onGround(), p.isInWater(), p.getYRot(), p.getXRot(), out.fwd ? "W" : "", out.back ? "S" : "", out.left ? "A" : "", out.right ? "D" : "", out.jump ? "J" : "", out.sneak ? "c" : "", out.attackHold ? "L" : "", out.useHold || out.useTap ? "R" : "", out.attackTap ? "l" : "", c, body.dug(), body.selected(), eyes.name(p.blockPosition()), eyes.name(p.blockPosition().below()))); }
        }
        if (ticks % 40 == 0) film.frame(me.level().getGameTime(), me, brain);
        brainNanos += System.nanoTime() - t0;
        if (ticks - sinceTicks >= 12000) {
            double s = (System.nanoTime() - since) / 1e9; long n = ticks - sinceTicks;
            LOG.info(String.format(Locale.ROOT, "[bench] %.1f game hours, %.0fx, bot %.2f ms a tick, all %.2f ms, at %.0f %.0f %.0f %s, hp %.0f food %d armor %d, %s", ticks / 72000.0, n / s / 20, brainNanos / 1e6 / n, s * 1000 / n, body.x(), body.y(), body.z(), key, body.health(), body.food(), body.armor(), brain.status()));
            since = System.nanoTime(); sinceTicks = ticks; brainNanos = 0;
        }
    }
}
