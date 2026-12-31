package factorybot.shell;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

/**
 * The part of the mod that stays for as long as the game runs: the two keys and the chat command. The bot itself can be
 * replaced by a newer build from the owner's own bot-mod folder without closing the game.
 */
@Mod(value = "factorybot", dist = Dist.CLIENT)
public final class Shell {
    private static final Logger LOG = LogUtils.getLogger();
    public final KeyMapping killKey = new KeyMapping("Stop the bot", GLFW.GLFW_KEY_K, "Factory Bot");
    public final KeyMapping resumeKey = new KeyMapping("Resume the bot", GLFW.GLFW_KEY_J, "Factory Bot");
    public final KeyMapping menuKey = new KeyMapping("Open the bot menu", GLFW.GLFW_KEY_RIGHT_SHIFT, "Factory Bot");
    private Live live;
    private Path wanted;

    public Shell(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> { e.register(killKey); e.register(resumeKey); e.register(menuKey); });
        IEventBus bus = NeoForge.EVENT_BUS;
        live = new factorybot.game.FactoryBot(this);
        bus.addListener(EventPriority.HIGHEST, (ClientTickEvent.Pre e) -> { if (wanted != null) { Path f = wanted; wanted = null; swap(f); } });
        bus.addListener((GameShuttingDownEvent e) -> { if (live != null) live.close(); live = null; });
        bus.addListener((RegisterClientCommandsEvent e) -> e.getDispatcher().register(Commands.literal("bot")
                .executes(c -> { if (live != null) live.command("menu"); return 1; })
                .then(Commands.argument("order", StringArgumentType.greedyString())
                        .suggests((c, b) -> live == null ? b.buildFuture() : live.suggest(b))
                        .executes(c -> { if (live != null) live.command(StringArgumentType.getString(c, "order")); return 1; }))));
    }
    /** Between two ticks, never in the middle of one. */
    public void replace(Path jar) { wanted = jar; }

    private void swap(Path jar) {
        long t = System.currentTimeMillis();
        Class<?> c;
        try {
            // read whole, so that the file can be written again right after
            Map<String, byte[]> m = new HashMap<>();
            try (JarFile j = new JarFile(jar.toFile())) {
                for (JarEntry e : Collections.list(j.entries())) {
                    String n = e.getName();
                    if ((n.startsWith("factorybot/core/") || n.startsWith("factorybot/game/")) && n.endsWith(".class")) m.put(n.substring(0, n.length() - 6).replace('/', '.'), j.getInputStream(e).readAllBytes());
                }
            }
            c = new Build(m, Shell.class.getClassLoader()).loadClass("factorybot.game.FactoryBot");
            if (!m.containsKey("factorybot.core.Brain")) throw new IllegalStateException("no bot in there");
        } catch (Throwable e) { LOG.error("Factory Bot: that build cannot be used, the old one goes on", e); return; }
        try { if (live != null) live.close(); } catch (Throwable e) { LOG.error("Factory Bot: the old one did not end cleanly", e); }
        live = null;
        try { live = (Live) c.getConstructor(Shell.class).newInstance(this); LOG.info("[bot] new build in place after {} ms", System.currentTimeMillis() - t); }
        catch (Throwable e) { LOG.error("Factory Bot: the new build did not start", e); }
    }

    /** The bot's own classes from the new build, everything else from the game. */
    private static final class Build extends ClassLoader {
        private final Map<String, byte[]> own;
        Build(Map<String, byte[]> own, ClassLoader game) { super("factorybot-live", game); this.own = own; }
        @Override protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            byte[] b = own.get(n);
            if (b == null) return super.loadClass(n, resolve);
            synchronized (getClassLoadingLock(n)) {
                Class<?> c = findLoadedClass(n);
                if (c == null) c = defineClass(n, b, 0, b.length, Shell.class.getProtectionDomain());
                if (resolve) resolveClass(c);
                return c;
            }
        }
    }
}
