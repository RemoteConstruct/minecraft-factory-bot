package factorybot.game;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.logging.LogUtils;
import factorybot.core.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

/** Mod entry point: hooks the brain to the running client. */
public final class FactoryBot implements factorybot.shell.Live {
    static final Logger LOG = LogUtils.getLogger();
    private final KeyMapping killKey, resumeKey;
    private final factorybot.shell.Shell shell;

    private final Config cfg = new Config();
    private final Path cfgFile = FMLPaths.CONFIGDIR.get().resolve("factorybot.cfg");
    private final ExecutorService pool = workers("factorybot-path"), io = worker("factorybot-io");
    private final Out out = new Out();
    private final Head head = new Head(new Random());
    private Minecraft mc;
    private Eyes eyes;
    private Body body;
    private Brain brain;
    private FileLink link;
    private String linkedDir = "", worldKey = "", blocked = "not in a world";
    private Object bookFor;
    private boolean grabFaked, focusSaved, focusWas, headLive;
    private double budget, lastX = Double.NaN, lastY, moved;
    private long lastFrame, lastInput, ignoreInputUntil, movedAt, blockSaid;
    private int settle, errors;
    private double tickMs;
    private static Field grabbedField;

    /** Two for the searches, so that a long look round never keeps a path waiting. */
    private static ExecutorService workers(String name) {
        return Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, name); t.setDaemon(true); t.setPriority(Thread.NORM_PRIORITY - 1); return t; });
    }
    private static ExecutorService worker(String name) {
        return Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, name); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY + 1); return t; });
    }

    /** Kept, so that each can be taken down again when a newer build comes. */
    private final List<Object> hooks = new ArrayList<>();
    private <T extends net.neoforged.bus.api.Event> void on(EventPriority p, Class<T> k, java.util.function.Consumer<T> c) { hooks.add(c); NeoForge.EVENT_BUS.addListener(p, false, k, c); }
    private boolean closed;
    @Override public void command(String line) { guard("command", () -> chat(line)); }
    @Override public CompletableFuture<Suggestions> suggest(SuggestionsBuilder b) { return suggest(b, List.of("help", "look", "record start", "record stop", "speed", "panel", "bright", "phantoms", "debug", "reload", "answer", "ask", "link")); }
    @Override public void close() {
        if (closed) return;
        closed = true;
        for (Object h : hooks) NeoForge.EVENT_BUS.unregister(h);
        if (brain != null && !worldKey.isEmpty() && brain.run == Brain.Run.RUNNING && brain.plan.on) { System.setProperty("factorybot.carry", speed.wanted() + " " + control.holding()); if (mc.hasSingleplayerServer() && !body.dead()) { body.release(); mc.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true)); } }
        try { restoreGrab(); left(); lastRan = 0; focus(false); if (mc != null) control.release(mc); } catch (Throwable t) { LOG.warn("Factory Bot end", t); }
        try { if (link != null) link.close(); if (brain != null && brain.oracle != null) brain.oracle.close(); pool.shutdown(); io.shutdown(); io.awaitTermination(3, TimeUnit.SECONDS); } catch (Throwable t) { LOG.warn("Factory Bot end", t); }
    }

    public FactoryBot(factorybot.shell.Shell shell) {
        this.shell = shell; killKey = shell.killKey; resumeKey = shell.resumeKey;
        control.swap = () -> { Path j = Path.of(cfg.linkDir).toAbsolutePath().getParent().resolve("bot-mod").resolve("factorybot-0.4.58.jar"); shell.replace(j); return "taking the build from bot-mod"; };
        control.record = this::record;
        on(EventPriority.HIGHEST, ClientTickEvent.Pre.class, e -> guard("tick", this::pre));
        on(EventPriority.NORMAL, ClientTickEvent.Post.class, e -> post());
        on(EventPriority.NORMAL, ClientTickEvent.Post.class, e -> { try { bright.tick(Minecraft.getInstance(), cfg.fullbright); } catch (Throwable t) { cfg.fullbright = false; LOG.warn("Factory Bot: no full brightness", t); } });
        on(EventPriority.NORMAL, ClientTickEvent.Post.class, e -> { try { control.tick(Minecraft.getInstance(), cfg.linkDir); } catch (Throwable t) { LOG.warn("Factory Bot control", t); } });
        on(EventPriority.NORMAL, ClientTickEvent.Post.class, e -> { if (recorder.on() && brain != null && mc.player != null && blocked == null) try { recorder.tick(mc, body, brain); } catch (Throwable t) { LOG.warn("Factory Bot recorder", t); } });
        on(EventPriority.NORMAL, RenderGuiEvent.Post.class, e -> { if (recorder.on()) recorder.draw(e.getGuiGraphics(), mc); });
        on(EventPriority.NORMAL, ClientChatEvent.class, e -> { if (recorder.on()) recorder.event("say", e.getMessage()); });
        on(EventPriority.NORMAL, PlayerInteractEvent.LeftClickBlock.class, e -> { if (recorder.on() && e.getSide().isClient()) recorder.once("dig", block(e.getPos())); });
        on(EventPriority.NORMAL, PlayerInteractEvent.RightClickBlock.class, e -> { if (recorder.on() && e.getSide().isClient()) recorder.event("use_on", item(e.getItemStack()) + " on " + block(e.getPos()) + " face " + e.getFace()); });
        on(EventPriority.NORMAL, PlayerInteractEvent.RightClickItem.class, e -> { if (recorder.on() && e.getSide().isClient()) recorder.once("use", item(e.getItemStack())); });
        on(EventPriority.NORMAL, PlayerInteractEvent.EntityInteract.class, e -> { if (recorder.on() && e.getSide().isClient()) recorder.event("use_on", item(e.getItemStack()) + " on " + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getTarget().getType())); });
        on(EventPriority.NORMAL, AttackEntityEvent.class, e -> { if (recorder.on() && e.getEntity() instanceof net.minecraft.client.player.LocalPlayer) recorder.event("hit", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getTarget().getType()) + " with " + item(e.getEntity().getMainHandItem())); });
        on(EventPriority.NORMAL, RenderFrameEvent.Pre.class, e -> guard("frame", this::frame));
        on(EventPriority.NORMAL, RenderGuiEvent.Post.class, e -> { if (brain != null && !cfg.overlay) guard("status", () -> status.draw(e.getGuiGraphics(), mc, brain, blocked)); });
        on(EventPriority.NORMAL, RenderGuiEvent.Post.class, e -> { if (brain != null && cfg.overlay) guard("overlay", () -> overlay(e.getGuiGraphics())); });
        on(EventPriority.HIGHEST, InputEvent.Key.class, e -> guard("key", () -> { if (e.getAction() == GLFW.GLFW_PRESS) keyPressed(e.getKey(), e.getScanCode()); }));
        on(EventPriority.HIGHEST, InputEvent.MouseButton.Pre.class, e -> guard("mouse", () -> { if (e.getAction() == GLFW.GLFW_PRESS) playerInput("mouse button"); }));
        on(EventPriority.HIGHEST, InputEvent.MouseScrollingEvent.class, e -> guard("mouse", () -> playerInput("mouse wheel")));
        on(EventPriority.HIGHEST, ScreenEvent.KeyPressed.Pre.class, e -> guard("key", () -> { if (mc != null && mc.screen instanceof AbstractContainerScreen<?>) keyPressed(e.getKeyCode(), e.getScanCode()); }));
        on(EventPriority.NORMAL, ClientPlayerNetworkEvent.LoggingOut.class, e -> guard("logout", this::left));
    }

    /** Nothing in the bot may ever take the game down: on any error let go of the keys, stop and log. */
    private void guard(String what, Runnable r) {
        if (closed) return;
        try { r.run(); }
        catch (Throwable t) {
            if (errors++ < 20) LOG.error("Factory Bot error in {}", what, t);
            try {
                out.clear();
                if (body != null) body.release();
                restoreGrab(); focus(false);
                if (brain != null && brain.hiccup(what, t)) return;
                if (brain != null) brain.stop("internal error in " + what + ": " + t);
                say("I hit an internal error and stopped. Details are in latest.log.");
            } catch (Throwable t2) { LOG.error("Factory Bot could not stop cleanly", t2); }
        }
    }

    private void init() {
        mc = Minecraft.getInstance();
        Cells cells = new Cells();
        eyes = new Eyes(cells);
        body = new Body(eyes, cells);
        brain = new Brain(body, eyes, cells, cfg, pool, io, new Random());
        brain.say = this::say;
        if (net.neoforged.fml.ModList.get().isLoaded("create")) {
            // by name, so nothing of Create is needed when it is missing
            try { brain.cannon = (Cannon) Class.forName("factorybot.game.CreateCannon").getDeclaredConstructor(Config.class).newInstance(cfg); }
            catch (Throwable t) { LOG.warn("Factory Bot: schematicannon support is off", t); }
        }
        if (net.neoforged.fml.ModList.get().isLoaded("ftbchunks")) {
            try { brain.claims = (Claims) Class.forName("factorybot.game.FtbClaims").getDeclaredConstructor().newInstance(); }
            catch (Throwable t) { LOG.warn("Factory Bot: claiming is off", t); }
        }
        brain.logger = s -> LOG.info("[bot] {}", s);
        reload();
    }
    private List<String> reload() {
        List<String> bad = new ArrayList<>();
        try { bad.addAll(cfg.load(cfgFile)); } catch (Exception e) { bad.add("could not read " + cfgFile + ": " + e); }
        try {
            Path k = keyPath();
            if (!k.equals(keyFile)) { if (brain.oracle != null) brain.oracle.close(); brain.oracle = new Oracle(cfg, k, FMLPaths.GAMEDIR.get().resolve("factorybot").resolve("claude-usage.json")); keyFile = k; }
        } catch (RuntimeException e) { bad.add("claude_key_file is not a usable path"); }
        for (String b : bad) LOG.warn("factorybot.cfg: {}", b);
        if (!cfg.linkDir.equals(linkedDir)) {
            if (link != null) link.close();
            link = null;
            brain.link = Link.NONE;
            try { if (!cfg.linkDir.isBlank()) { link = new FileLink(Path.of(cfg.linkDir)); brain.link = link; } } catch (RuntimeException e) { bad.add("link_dir: " + e.getMessage()); }
            linkedDir = cfg.linkDir;
        }
        loadModules(bad);
        brain.recipesLoading = true;
        bookFor = null;
        String file = cfg.routesFile;
        io.execute(() -> {
            try { Recipes r = Recipes.load(Path.of(file));
                Path all = Path.of(file).resolveSibling("recipes_all.json"), src = Path.of(file).resolveSibling("sources.json");
                if (Files.isRegularFile(all) && Files.isRegularFile(src)) try { r.pack = Pack.load(all, src); LOG.info("Factory Bot knows {} ways to get things", r.pack.ways.size()); } catch (Throwable t) { LOG.warn("Factory Bot could not read {}", all, t); }
                brain.recipes = r; brain.recipeProblem = ""; lists.ids(); lists.recipes(r); LOG.info("Factory Bot loaded {} recipes", r.routes.size()); }
            catch (Throwable e) { lists.ids(); brain.recipeProblem = e.toString(); LOG.warn("Factory Bot could not load {}", file, e); }
            brain.recipesLoading = false;
        });
        return bad;
    }

    private long modulesAt;
    private java.nio.file.attribute.FileTime modulesTime;
    private Path modulesPath() { return !cfg.modulesFile.isBlank() ? Path.of(cfg.modulesFile) : Path.of(cfg.linkDir).toAbsolutePath().getParent().resolve("modules").resolve("modules.json"); }
    private void loadModules(List<String> bad) {
        try {
            Path f = modulesPath();
            if (!Files.isRegularFile(f)) return;
            modulesTime = Files.getLastModifiedTime(f);
            brain.stations.load(f);
            LOG.info("Factory Bot knows {} modules", brain.stations.modules.size());
            if (!brain.stations.problem.isEmpty()) { bad.add("modules.json: " + brain.stations.problem); LOG.warn("modules.json: {}", brain.stations.problem); }
        } catch (Exception e) { bad.add("modules.json: " + e.getMessage()); LOG.warn("modules.json", e); }
    }
    private Path keyFile;
    private Path keyPath() { return cfg.claudeKeyFile.isBlank() ? FMLPaths.CONFIGDIR.get().resolve("factorybot-claude-key.txt") : Path.of(cfg.claudeKeyFile); }
    private long planTime = -1;
    private Path planPath() { return !cfg.planFile.isBlank() ? Path.of(cfg.planFile) : Path.of(cfg.linkDir).toAbsolutePath().getParent().resolve("plan.json"); }
    /** A half written or broken file leaves the old plan in place. */
    private void loadPlan() {
        try {
            Path f = planPath();
            if (!Files.isRegularFile(f)) { if (brain.plan.steps.isEmpty()) brain.plan.problem = "there is no " + f; return; }
            long t = Files.getLastModifiedTime(f).toMillis();
            if (t == planTime) return;
            planTime = t;
            brain.plan.load(f);
            LOG.info("Factory Bot has a plan of {} steps{}", brain.plan.steps.size(), brain.plan.problem.isEmpty() ? "" : ", problems: " + brain.plan.problem);
        } catch (Exception e) { brain.plan.problem = "plan.json: " + e.getMessage(); LOG.warn("plan.json", e); }
    }
    /** The file is still being written to while machines are designed: pick up changes within half a minute. */
    private void watchModules() {
        long now = System.currentTimeMillis();
        if (now - modulesAt < 30000 || brain.hasTask("station")) return;
        modulesAt = now;
        loadPlan();
        try { Path f = modulesPath(); if (Files.isRegularFile(f) && !Files.getLastModifiedTime(f).equals(modulesTime)) loadModules(new ArrayList<>()); } catch (Exception e) { /* next time */ }
    }

    // ---------------------------------------------------------------- tick

    private void pre() {
        if (brain == null) { init(); var os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean(); LOG.info("[bot] this computer: " + (os.getTotalMemorySize() >> 20) + " MB memory, " + (os.getFreeMemorySize() >> 20) + " free, " + os.getAvailableProcessors() + " threads, game may use " + (Runtime.getRuntime().maxMemory() >> 20) + " MB, uses " + ((Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20)); }
        long t0 = System.nanoTime();
        eyes.blink();
        body.newTick();
        boolean in = eyes.inWorld() && mc.gameMode != null;
        blocked = SafetyGate.check(in, mc.hasSingleplayerServer(), mc.getCurrentServer() == null ? "" : mc.getCurrentServer().ip, cfg.allowedServers);
        if (!in) { if (!worldKey.isEmpty()) left(); brain.listen(blocked); return; }
        if (blocked != null) {
            // not our place: no memory, no actions
            if (brain.run != Brain.Run.STOPPED) { brain.stop(blocked); say("Stopped: " + blocked); }
            letGo();
            looking();
            brain.listen(blocked);
            return;
        }
        brain.multiplayer = !mc.hasSingleplayerServer(); brain.hardcore = eyes.hardcore();
        String w = worldName(), key = w + "|" + eyes.dimension();
        if (!key.equals(worldKey)) { body.release(); brain.enter(FMLPaths.GAMEDIR.get().resolve("factorybot").resolve("memory").resolve(w), w, eyes.dimension()); worldKey = key; }
        loadBook();
        watchModules();
        carryOn();
        if (mc.isPaused()) {
            // an order from the link folder ends the pause: nobody is playing while that screen is up
            letGo();
            boolean menu = mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen && mc.hasSingleplayerServer();
            brain.away = menu; brain.woken = false;
            try { brain.listen(null); } finally { brain.away = false; }
            if (menu && brain.woken && brain.run == Brain.Run.RUNNING) { ignoreInputUntil = System.currentTimeMillis() + 400; mc.setScreen(null); }
            return;
        }
        if (body.dead()) { dead(); brain.listen(null); return; }
        if (brain.run == Brain.Run.DEAD) { respawnAt = 0; brain.respawned(); say(brain.hasWork() ? "Back. Going for my things." : "Back."); }
        if (brain.run != Brain.Run.STOPPED || cfg.watchWhilePlaying) {
            double v = Math.max(30, Math.min(100, mc.options.fov().get())), aspect = (double) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
            double h = Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(v / 2)) * Math.min(2.4, aspect)));
            brain.perceive(Math.min(150, h * 1.25), v, mc.options.getEffectiveRenderDistance() * 16);
        }
        if (brain.run == Brain.Run.PAUSED && (cfg.autoResumeSeconds > 0 || control.holding()) && brain.pauseWhy.startsWith("you") && mc.screen == null && System.currentTimeMillis() - lastInput > (cfg.autoResumeSeconds > 0 ? cfg.autoResumeSeconds : 40) * 1000L) { brain.resume(); say("Carrying on."); }
        brain.listen(null);
        boolean ownScreen = mc.screen == null || mc.screen instanceof AbstractContainerScreen<?> || body.sleeping();
        if (brain.run != Brain.Run.RUNNING || !ownScreen || mc.getOverlay() != null) { letGo(); return; }
        focus(true);
        out.clear();
        brain.act(out);
        speed.danger(mc, brain.threats.busy() || brain.threats.nearest() < (body.dimension().equals("minecraft:the_nether") ? 28 : 6) || body.health() < 6);
        if (brain.run != Brain.Run.RUNNING) { letGo(); return; }
        if (mc.screen != null) { body.release(); headLive = false; }
        else {
            if (!headLive) { head.sync(body.yaw(), body.pitch()); head.release(); headLive = true; budget = 0; }
            budget += 0.05;
            if (out.look) head.aim(out.yaw, out.pitch, out.urgent, out.precise, out.follow, out.planned);
            // frames did not keep up (low fps, window in the background): finish last tick's head motion now
            if (budget > 0.052) turn(budget - 0.05);
            body.apply(out);
            if (out.attackHold && !mc.mouseHandler.isMouseGrabbed()) fakeGrab();
        }
        tickMs = tickMs * 0.95 + (System.nanoTime() - t0) / 1e6 * 0.05;
    }
    private long respawnAt;
    /** A build that was put in while the old one was at work goes on in the same breath. */
    private void carryOn() {
        String c = System.getProperty("factorybot.carry", ""); if (c.isEmpty() || brain.recipes == null && brain.recipesLoading) return; // the world stands still until I know my recipes again
        System.clearProperty("factorybot.carry");
        try { if (!cfg.linkDir.isBlank()) java.nio.file.Files.writeString(java.nio.file.Path.of(cfg.linkDir, "bestiary.json"), Eyes.bestiary()); } catch (Exception e) { LOG.warn("bestiary", e); }
        String[] q = c.split(" "); loadPlan();
        if (q[1].equals("true")) control.hold(mc);
        LOG.info("[bot] going on where the old build stopped: {} {}", speed.set(mc, q[0]), brain.carryOn());
        ignoreInputUntil = System.currentTimeMillis() + 400;
        if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) mc.setScreen(null);
    }
    /** The player died: say why, and if the bot was playing press respawn after a moment, as a person would. */
    private void dead() {
        boolean ours = brain.run == Brain.Run.RUNNING;
        letGo();
        if (brain.run != Brain.Run.DEAD) {
            var d = mc.player.getLastDamageSource();
            String cause = d == null ? "unknown" : d.getMsgId() + (d.getEntity() == null ? "" : " by " + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(d.getEntity().getType()));
            brain.died(cause);
            respawnAt = ours && cfg.autoRespawn && !eyes.hardcore() ? System.currentTimeMillis() + 2000 + new Random().nextInt(2500) : 0;
        }
        if (brain.wantLife) { brain.wantLife = false; if (!eyes.hardcore()) respawnAt = System.currentTimeMillis() + 500; }
        if (respawnAt > 0 && System.currentTimeMillis() > respawnAt) {
            respawnAt = System.currentTimeMillis() + 5000; // try again if the first press did nothing
            mc.player.respawn();
        }
    }
    private void post() { try { restoreGrab(); if (mc != null) speed.picture(mc); } catch (Throwable t) { LOG.error("Factory Bot", t); } }

    private void letGo() {
        out.clear();
        body.release();
        head.release();
        headLive = false;
        focus(false);
    }

    /** Per frame head motion, applied the way mouse movement is. */
    private void frame() {
        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : Math.min(0.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        speed.drew();
        if (brain == null || mc.player == null) return;
        watchMouse();
        if (!headLive || brain.run != Brain.Run.RUNNING || mc.screen != null || mc.isPaused()) return;
        turn(Math.min(dt, budget));
    }
    private void turn(double dt) {
        if (dt <= 0) return;
        budget -= dt;
        // something else turned us (a hit, a teleport): start from where we really look
        if (Math.abs(Head.wrap(head.yaw - body.yaw())) > 0.05 || Math.abs(head.pitch - body.pitch()) > 0.05) head.sync(body.yaw(), body.pitch());
        head.step(dt);
        mc.player.turn((head.yaw - body.yaw()) / 0.15, (head.pitch - body.pitch()) / 0.15);
        head.sync(body.yaw(), body.pitch());
    }

    // ---------------------------------------------------------------- the player's own hands

    private void watchMouse() {
        MouseHandler m = mc.mouseHandler;
        double x = m.xpos(), y = m.ypos();
        if (mc.screen != null || !mc.isWindowActive()) { settle = 5; lastX = Double.NaN; return; }
        if (settle > 0) { settle--; lastX = x; lastY = y; moved = 0; return; }
        if (!Double.isNaN(lastX)) {
            double d = Math.hypot(x - lastX, y - lastY);
            long now = System.currentTimeMillis();
            if (now - movedAt > 400) moved = 0;
            if (d > 0) { moved += d; movedAt = now; }
            if (moved > 12) { moved = 0; playerInput("mouse"); }
        }
        lastX = x; lastY = y;
    }
    private void keyPressed(int key, int scan) {
        if (brain == null) return;
        boolean typing = mc.screen != null && !(mc.screen instanceof AbstractContainerScreen<?>);
        if (!typing && killKey.matches(key, scan)) {
            if (brain.run != Brain.Run.STOPPED) { brain.stop("stop key"); letGo(); say("Stopped."); }
            return;
        }
        if (mc.screen == null && resumeKey.matches(key, scan)) { if (brain.run == Brain.Run.PAUSED) { brain.resume(); say("Carrying on."); } return; }
        // Alt and the Windows key only switch windows
        if (key == GLFW.GLFW_KEY_LEFT_ALT || key == GLFW.GLFW_KEY_RIGHT_ALT || key == GLFW.GLFW_KEY_LEFT_SUPER || key == GLFW.GLFW_KEY_RIGHT_SUPER || key == InputConstants.UNKNOWN.getValue()) return;
        playerInput("keyboard");
    }
    private void playerInput(String what) {
        lastInput = System.currentTimeMillis();
        if (brain == null || brain.run != Brain.Run.RUNNING || lastInput < ignoreInputUntil) return;
        brain.pause("you used the " + what);
        letGo();
        mc.gui.setOverlayMessage(Component.literal("Bot paused. " + resumeKey.getTranslatedKeyMessage().getString() + " to resume, " + killKey.getTranslatedKeyMessage().getString() + " to stop."), false);
    }

    /**
     * Digging needs the game to think the mouse is captured, which is never true while another window is in front.
     * Set only for the length of one tick and put back right after, so the real cursor is never touched.
     */
    private void fakeGrab() {
        try {
            if (grabbedField == null) { grabbedField = MouseHandler.class.getDeclaredField("mouseGrabbed"); grabbedField.setAccessible(true); }
            // a window in front whose mouse was never caught (after a click on its frame) ignores every blow just the same
            if (cfg.runUnfocused || mc.isWindowActive()) { grabbedField.setBoolean(mc.mouseHandler, true); grabFaked = true; }
        } catch (ReflectiveOperationException | RuntimeException e) { if (errors++ < 5) LOG.warn("Digging in the background is not possible", e); }
    }
    private void restoreGrab() {
        if (!grabFaked) return;
        grabFaked = false;
        try { grabbedField.setBoolean(mc.mouseHandler, false); } catch (ReflectiveOperationException e) { LOG.warn("Factory Bot", e); }
    }
    /** Pause-on-lost-focus is off only while the bot runs. */
    private long lastRan;
    private void focus(boolean running) {
        if (mc == null) return;
        if (running) lastRan = System.currentTimeMillis();
        // Claude may send the next order while the window is in the background: do not let the game pause at once
        else if (focusSaved && cfg.linkCommands && !worldKey.isEmpty() && System.currentTimeMillis() - lastRan < 60000) return;
        if (running && cfg.runUnfocused && !focusSaved) { focusWas = mc.options.pauseOnLostFocus; mc.options.pauseOnLostFocus = false; focusSaved = true; }
        else if (!running && focusSaved) { mc.options.pauseOnLostFocus = focusWas; focusSaved = false; }
    }

    // ---------------------------------------------------------------- worlds, recipes

    private String worldName() {
        String n;
        if (mc.getSingleplayerServer() != null) n = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
        else n = "server_" + (mc.getCurrentServer() == null ? "unknown" : mc.getCurrentServer().ip);
        n = n.replaceAll("[^A-Za-z0-9 _.-]", "_").trim();
        return n.isEmpty() || n.startsWith(".") ? "world_" + n : n;
    }
    private long lidAt = Long.MIN_VALUE; private MenuView lid; /** Switched on by the player with /bot look, for this visit only. */ private boolean look;
    /** On a server that is only to be looked at: eyes open, hands in the pockets. What the player opens there is noted as well. */
    private void looking() {
        if (!look || body.dead()) return;
        String w = worldName(), key = w + "|" + eyes.dimension();
        if (!key.equals(worldKey)) { brain.enter(FMLPaths.GAMEDIR.get().resolve("factorybot").resolve("memory").resolve(w), w, eyes.dimension()); worldKey = key; }
        brain.perceive(125, 80, mc.options.getEffectiveRenderDistance() * 16);
        MenuView m = body.menu();
        if (m == null) {
            if (lid != null && lidAt != Long.MIN_VALUE) { brain.noteChest(lidAt, lid); }
            lid = null; Avatar.Cross c = body.cross(); lidAt = c != null && c.block() ? P.pack(c.x(), c.y(), c.z()) : Long.MIN_VALUE;
        } else if (m.own > 0 && (m.kind.equals("chest") || m.kind.equals("other"))) lid = m;
    }
    private void left() { look = false; lid = null; speed.reset(); if (recorder.on()) LOG.info("[bot] {}", record("stop"));
        if (brain == null || worldKey.isEmpty()) return;
        worldKey = "";
        letGo();
        brain.leave();
    }
    private void loadBook() {
        Recipes r = brain.recipes;
        var con = mc.getConnection();
        if (r == null || con == null || bookFor == con) return;
        bookFor = con;
        var rm = con.getRecipeManager();
        var reg = con.registryAccess();
        io.execute(() -> {
            try { Book b = new Book(rm, reg); r.book = b; lists.recipes(r); LOG.info("Factory Bot read crafting recipes for {} items", b.size()); }
            catch (Throwable e) { LOG.warn("Factory Bot could not read the game's recipes, using item_routes.json only", e); }
        });
    }

    // ---------------------------------------------------------------- chat, overlay

    private void say(String s) { if (mc != null && mc.player != null) mc.player.displayClientMessage(Component.literal("[Bot] " + s), false); }

    /** Built directly instead of through the builder, because the builder would sort our ranking away. */
    private CompletableFuture<Suggestions> suggest(SuggestionsBuilder b, List<String> extra) {
        try {
            if (brain == null || mc.player == null) return b.buildFuture();
            Complete.Result r = Complete.suggest(b.getRemaining(), extra, lists);
            StringRange at = StringRange.between(b.getStart() + r.start(), b.getInput().length());
            List<Suggestion> l = new ArrayList<>();
            for (String s : r.options()) l.add(new Suggestion(at, s));
            return CompletableFuture.completedFuture(new Suggestions(at, l));
        } catch (RuntimeException e) { if (errors++ < 20) LOG.warn("Factory Bot suggestions", e); return b.buildFuture(); }
    }

    /** Names for tab completion. The long lists are made once, off the game thread. */
    private final class Lists implements Complete.Source {
        volatile List<String> blocks = List.of(), items = List.of(), make = List.of(), smelt = List.of();
        void ids() {
            blocks = net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString).sorted().toList();
            items = net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().stream().map(Object::toString).sorted().toList();
        }
        void recipes(Recipes r) {
            TreeSet<String> m = new TreeSet<>(), s = new TreeSet<>();
            for (Recipes.Route o : r.routes.values()) if (!o.inputs.isEmpty() && !o.id.startsWith("fluid:")) { m.add(o.id); if (o.station.equals("SMELT")) s.add(o.id); }
            if (r.book instanceof Book b) m.addAll(b.items());
            make = List.copyOf(m); smelt = List.copyOf(s);
        }
        public List<String> blocks() { return blocks; } public List<String> items() { return items; }
        public List<String> makeable() { return make; } public List<String> smeltable() { return smelt; }
        public List<String> seen() {
            Map<String, Integer> n = new HashMap<>();
            for (int c : brain.mem.notable.values()) n.merge(brain.mem.cells().info(c).id, 1, Integer::sum);
            n.keySet().removeIf(k -> !Names.isLog(k) && !k.endsWith("_ore") && !k.endsWith("ancient_debris"));
            return n.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).map(Map.Entry::getKey).limit(40).toList();
        }
        public List<String> inChests() { return brain.chests.totals(brain.dimension()).entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).map(Map.Entry::getKey).toList(); }
        private List<String> bag(boolean blocksOnly) { LinkedHashSet<String> l = new LinkedHashSet<>(); for (ItemView i : body.bag()) if (!i.empty() && (!blocksOnly || i.isBlock)) l.add(i.id); return new ArrayList<>(l); }
        public List<String> inBag() { return bag(false); } public List<String> placeable() { return bag(true); }
        public List<String> players() { List<String> l = new ArrayList<>(); for (Sighting s : brain.vision.sightings.values()) if (s.player) l.add(s.detail); return l; }
        public List<String> modules() { return new ArrayList<>(brain.stations.modules.keySet()); }
        public List<String> schematics() { return brain.cannon == null ? List.of() : brain.cannon.names(); }
        public int[] lookingAt() { Avatar.Cross c = body.cross(); return c != null && c.block() ? new int[] {c.x(), c.y(), c.z()} : null; }
        public int[] standing() { return Nav.feet(body, brain.mem); }
    }
    private final Lists lists = new Lists();
    private final Speed speed = new Speed();
    private final Recorder recorder = new Recorder();
    private boolean brightWas;
    private String block(net.minecraft.core.BlockPos p) { return brain == null ? "" : brain.mem.info(p.getX(), p.getY(), p.getZ()).id + " " + p.getX() + " " + p.getY() + " " + p.getZ(); }
    private static String item(net.minecraft.world.item.ItemStack s) { return s.isEmpty() ? "hand" : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }
    /** For the person at the keyboard: the bot keeps its hands off, and they see the dark as it is. */
    private String record(String word) {
        if (word.equals("stop")) { if (recorder.on()) cfg.fullbright = brightWas; return recorder.stop(); }
        if (!word.equals("start") && !word.isEmpty()) return "Use /bot record start or /bot record stop.";
        if (blocked != null || !mc.hasSingleplayerServer()) return "Recording only works in your own singleplayer world.";
        if (recorder.on()) return recorder.start(cfg.linkDir, "");
        if (brain.run != Brain.Run.STOPPED) chat("stop");
        String s = recorder.start(cfg.linkDir, worldName());
        if (recorder.on()) { brightWas = cfg.fullbright; cfg.fullbright = false; }
        return s;
    }
    private final Control control = new Control(speed);

    /** Orders typed by the player at this keyboard. Messages from other people never come through here. */
    private void chat(String line) {
        if (brain == null) return;
        String[] p = line.trim().split("\\s+", 2);
        switch (p[0].toLowerCase(Locale.ROOT)) {
            case "help" -> { say("Jobs: " + String.join(", ", Orders.names()) + ". Also: debug, reload, link, answer <choice>. Example: /bot gather logs 16"); return; }
            case "record" -> { say(record(p.length > 1 ? p[1].trim().toLowerCase(Locale.ROOT) : "")); return; }
            case "speed" -> { say(speed.set(mc, p.length > 1 ? p[1] : "")); return; }
            case "bright" -> { cfg.fullbright = !cfg.fullbright; say("Full brightness " + (cfg.fullbright ? "on" : "off")); return; }
            case "phantoms" -> { say(Control.phantoms(mc, p.length > 1 && p[1].trim().equals("on"))); return; }
            case "panel" -> { status.on = !status.on; say("Status panel " + (status.on ? "on" : "off")); return; }
            case "debug" -> { cfg.overlay = !cfg.overlay; say("Overlay " + (cfg.overlay ? "on" : "off")); return; }
            case "reload" -> { List<String> bad = reload(); say(bad.isEmpty() ? "Settings loaded." : "Problems: " + String.join("; ", bad)); return; }
            case "ask" -> { if (blocked != null) { say("I will not act here: " + blocked + "."); return; } say(brain.askClaude(p.length > 1 ? p[1].trim() : "")); return; }
            case "answer" -> { say(p.length > 1 && brain.answer(null, p[1].trim()) ? "Got it." : "No open question with that answer."); return; }
            case "look" -> { if (mc.hasSingleplayerServer()) { say("That is for a server. Here I look all the time."); return; } look = !look; if (!look) brain.leave(); if (!look) worldKey = ""; say(look ? "Looking only: walk round and open your chests. What you see is remembered, I press nothing. /bot look again ends it." : "Not looking any more. What I saw is saved."); return; }
            case "link" -> { say(link == null ? "No link folder." : "Link folder: " + cfg.linkDir + (link.problem.isEmpty() ? " (working)" : " (problem: " + link.problem + ")")); return; }
            default -> { }
        }
        try {
            Orders.Order o = Orders.fromChat(line);
            boolean harmless = Set.of("stop", "status", "need").contains(o.task);
            if (blocked != null && !harmless) { say("I will not act here: " + blocked + "."); return; }
            String odd = Complete.check(o, lists);
            if (odd != null) { say(odd); return; }
            ignoreInputUntil = System.currentTimeMillis() + 400; // the Enter key that sent this
            say(brain.order(o));
        } catch (Orders.Bad e) { say(e.getMessage()); }
    }

    private final Bright bright = new Bright();
    private final StatusPanel status = new StatusPanel();
    private void overlay(GuiGraphics g) {
        if (mc.options.hideGui || mc.player == null) return;
        List<String> l = new ArrayList<>();
        l.add("Factory Bot: " + (blocked != null ? "BLOCKED, " + blocked : brain.run.name().toLowerCase(Locale.ROOT)) + String.format(Locale.ROOT, "  %.2f ms", tickMs));
        if (!brain.survival.doing.isEmpty()) l.add("! " + brain.survival.doing);
        for (Task t : brain.tasks()) l.add("> " + t.describe());
        List<Task> ts = brain.tasks();
        if (!ts.isEmpty() && ts.get(0).target != null) { double[] t = ts.get(0).target; l.add(String.format(Locale.ROOT, "target %.0f %.0f %.0f", t[0], t[1], t[2])); }
        l.add("path " + brain.nav.state.name().toLowerCase(Locale.ROOT) + " " + brain.nav.at + "/" + brain.nav.path.size() + (brain.nav.at < brain.nav.path.size() ? " " + brain.nav.path.get(brain.nav.at) : "") + (brain.nav.why.isEmpty() ? "" : " (" + brain.nav.why + ")"));
        l.add("danger " + brain.threats.mode.name().toLowerCase(Locale.ROOT) + " " + brain.threats.reason);
        int seen = 0, heard = 0, items = 0;
        StringBuilder s = new StringBuilder();
        for (Sighting q : brain.vision.sightings.values()) {
            if (q.item) { items++; continue; }
            if (q.heard) heard++; else seen++;
            if (q.hostile && s.length() < 90) s.append(Names.path(q.type)).append(q.heard ? "? " : " ").append(Math.round(q.dist(mc.player.getX(), mc.player.getY(), mc.player.getZ()))).append("m  ");
        }
        l.add("sees " + seen + ", hears " + heard + ", items " + items + (s.length() > 0 ? ": " + s : ""));
        l.add("remembers " + brain.mem.sectionCount() + " sections, " + brain.mem.notable.size() + " notable blocks, " + brain.chests.all.size() + " containers");
        Avatar.Cross c = body.cross();
        if (c != null && c.block()) l.add("looking at " + brain.mem.info(c.x(), c.y(), c.z()).id);
        int h = l.size() * 10, y = Math.max(4, (g.guiHeight() - h) / 2), w = 0; // mid left: clear of minimap, chat and hotbar
        for (String t : l) w = Math.max(w, mc.font.width(t));
        g.fill(2, y - 3, 8 + w, y + h + 1, 0x90000000);
        for (String t : l) { g.drawString(mc.font, t, 5, y, t.startsWith("!") ? 0xFFFF7060 : t.startsWith(">") ? 0xFF90E090 : 0xFFE0E0E0); y += 10; }
    }
}
