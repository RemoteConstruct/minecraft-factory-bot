package factorybot.game;

import java.nio.file.*;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;

/**
 * Lets the tester on this computer open and leave test worlds without the mouse. It reads control.txt in the link folder,
 * one word per line: "new ClaudeSomething", "open ClaudeSomething", "leave", "unpause", "speed 3", "quit". Works only for singleplayer worlds
 * whose folder name starts with "Claude", and does nothing on servers.
 */
final class Control {
    private final Speed speed;
    private int tick;
    private boolean hold, was, quit;
    java.util.function.Supplier<String> swap = () -> "";
    java.util.function.UnaryOperator<String> record = s -> "";
    private int calm;
    /** One of my own test worlds that runs by itself: nobody may be there to press resume. */
    boolean holding() { return hold; }
    /** Whether he lets a newer build in on any world. */ java.util.function.BooleanSupplier update = () -> false;
    Control(Speed speed) { this.speed = speed; }

    private static boolean testWorld(Minecraft mc) {
        var s = mc.getSingleplayerServer();
        return s != null && s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize().getFileName().toString().startsWith("Claude");
    }
    /** Phantoms come to whoever does not sleep. On or off in the world that is open here, your own only. */
    static String phantoms(Minecraft mc, boolean on) {
        var s = mc.getSingleplayerServer();
        if (s == null) return "Only in your own world.";
        s.execute(() -> s.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOINSOMNIA).set(on, s));
        return "Phantoms are " + (on ? "on" : "off") + " in this world.";
    }
    void hold(Minecraft mc) { if (!hold) { was = mc.options.pauseOnLostFocus; hold = true; } }
    /** Puts the player's own setting back. */
    void release(Minecraft mc) { if (hold) { hold = false; mc.options.pauseOnLostFocus = was; } }
    /** Should the game hang on its way out, its process is ended a minute after the world is gone and saved. Before that never. */
    private static void halt(Minecraft mc) {
        Thread t = new Thread(() -> {
            long out = 0;
            try {
                while (true) {
                    Thread.sleep(1000);
                    boolean gone = mc.level == null && mc.getSingleplayerServer() == null;
                    if (!gone) out = 0; else if (out == 0) out = System.nanoTime(); else if (System.nanoTime() - out > 63_000_000_000L) break;
                }
            } catch (InterruptedException e) { return; }
            FactoryBot.LOG.warn("Factory Bot: the game did not close by itself within a minute, ending it");
            try { Thread.sleep(300); } catch (InterruptedException e) { /* now then */ }
            Runtime.getRuntime().halt(0);
        }, "factorybot-goodbye");
        t.setDaemon(true); t.start();
    }
    /** He set a time for it, on any world or server: the same way as the button in the pause menu, and closing the game as the button on the title. */
    void goodbye(Minecraft mc, boolean close) {
        FactoryBot.LOG.info("Factory Bot: it is time, leaving{}", close ? " and closing the game" : "");
        if (close) { quit = true; calm = 0; halt(mc); }
        if (mc.level == null) return;
        boolean own = mc.isLocalServer(); var d = mc.getCurrentServer();
        release(mc); mc.level.disconnect();
        if (own) mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel"))); else mc.disconnect();
        TitleScreen t = new TitleScreen(); mc.setScreen(own || d == null || d.isRealm() ? t : new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(t));
    }
    private void leave(Minecraft mc) {
        release(mc);
        mc.level.disconnect();
        mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
        mc.setScreen(new TitleScreen());
    }
    private boolean opening;
    private Screen told;
    /** A mod may ask whether to bring the world up to date before it opens. For my own test worlds the answer is yes, with the backup it offers. */
    private void proceed(Minecraft mc) {
        if (mc.level != null) { opening = false; return; }
        Screen s = mc.screen;
        if (s == null || s instanceof TitleScreen || s instanceof GenericMessageScreen || s instanceof LevelLoadingScreen) return;
        for (var c : s.children()) if (c instanceof net.minecraft.client.gui.components.AbstractButton q && q.active && (q.getMessage().getString().equals("Proceed") || s instanceof net.minecraft.client.gui.screens.BackupConfirmScreen && q.getMessage().equals(Component.translatable("selectWorld.backupJoinSkipButton")))) { FactoryBot.LOG.info("Factory Bot control: proceed"); q.onPress(); return; }
        if (s.getClass().getName().equals("org.betterx.bclib.client.gui.screens.ConfirmFixScreen")) {
            // the same question with buttons of its own kind: yes, and with a backup
            if (told == s) return;
            told = s;
            try { var m = s.getClass().getDeclaredMethod("resolve", boolean.class, boolean.class); m.setAccessible(true); FactoryBot.LOG.info("Factory Bot control: proceed, with a backup"); m.invoke(s, true, true); }
            catch (ReflectiveOperationException | RuntimeException e) { FactoryBot.LOG.warn("Factory Bot control: that screen does not answer: {}", e.toString()); }
            return;
        }
        if (told != s) { told = s; StringBuilder l = new StringBuilder(); for (var c : s.children()) l.append(' ').append(c.getClass().getName()); FactoryBot.LOG.info("Factory Bot control: waiting at {} with{}", s.getClass().getName(), l); }
    }
    /** The window back on the main monitor, wherever it has got to: hidden, minimised or parked far outside. */
    private String keptAs = "";
    /** Where the person last left the window and how big: written down when it has been moved, so that the next start looks the same. */
    private void keep(Minecraft mc, Path dir) {
        long w = mc.getWindow().getWindow();
        if (mc.getWindow().isFullscreen() || org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(w, org.lwjgl.glfw.GLFW.GLFW_ICONIFIED) != 0) return;
        int[] x = new int[1], y = new int[1], a = new int[1], b = new int[1];
        org.lwjgl.glfw.GLFW.glfwGetWindowPos(w, x, y); org.lwjgl.glfw.GLFW.glfwGetWindowSize(w, a, b);
        if (x[0] < -20000 || a[0] < 300 || b[0] < 200) return; // parked out of sight
        String s = x[0] + " " + y[0] + " " + a[0] + " " + b[0] + " " + org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(w, org.lwjgl.glfw.GLFW.GLFW_MAXIMIZED);
        // the same twice in a row and not what is on file: it has been put there and stays there
        if (s.equals(keptAs) && !s.equals(filed)) { filed = s; try { Files.writeString(dir.resolve("window.txt"), s); } catch (java.io.IOException e) { FactoryBot.LOG.warn("Factory Bot", e); } }
        keptAs = s;
    }
    private String filed = "";
    private boolean placed;
    private String show(Minecraft mc, Path dir) {
        try {
            String[] q = Files.readString(dir.resolve("window.txt")).trim().split(" ");
            int x = Integer.parseInt(q[0]), y = Integer.parseInt(q[1]), a = Integer.parseInt(q[2]), b = Integer.parseInt(q[3]);
            // only where there is a monitor now
            var m = org.lwjgl.glfw.GLFW.glfwGetMonitors(); boolean on = false;
            for (int i = 0; m != null && i < m.limit(); i++) { int[] mx = new int[1], my = new int[1], mw = new int[1], mh = new int[1]; org.lwjgl.glfw.GLFW.glfwGetMonitorWorkarea(m.get(i), mx, my, mw, mh); if (x + a / 2 >= mx[0] && x + a / 2 < mx[0] + mw[0] && y + 20 >= my[0] - 40 && y + 20 < my[0] + mh[0]) on = true; }
            if (on && a >= 300 && b >= 200) {
                long w = mc.getWindow().getWindow();
                if (mc.getWindow().isFullscreen()) { mc.getWindow().toggleFullScreen(); mc.options.fullscreen().set(false); }
                org.lwjgl.glfw.GLFW.glfwShowWindow(w); org.lwjgl.glfw.GLFW.glfwRestoreWindow(w);
                org.lwjgl.glfw.GLFW.glfwSetWindowSize(w, a, b); org.lwjgl.glfw.GLFW.glfwSetWindowPos(w, x, y);
                if (q.length > 4 && q[4].equals("1")) org.lwjgl.glfw.GLFW.glfwMaximizeWindow(w);
                filed = String.join(" ", q);
                return where(w) + " (as it was left)";
            }
        } catch (java.io.IOException | RuntimeException e) { /* none on file yet */ }
        return show(mc);
    }
    private static String show(Minecraft mc) {
        long w = mc.getWindow().getWindow();
        if (mc.getWindow().isFullscreen()) { mc.getWindow().toggleFullScreen(); mc.options.fullscreen().set(false); }
        org.lwjgl.glfw.GLFW.glfwShowWindow(w); org.lwjgl.glfw.GLFW.glfwRestoreWindow(w);
        int[] x = new int[1], y = new int[1], wi = new int[1], he = new int[1];
        org.lwjgl.glfw.GLFW.glfwGetMonitorWorkarea(org.lwjgl.glfw.GLFW.glfwGetPrimaryMonitor(), x, y, wi, he);
        int a = Math.min(1600, wi[0] - 80), b = Math.min(900, he[0] - 80);
        if (a > 300 && b > 200) { org.lwjgl.glfw.GLFW.glfwSetWindowSize(w, a, b); org.lwjgl.glfw.GLFW.glfwSetWindowPos(w, x[0] + 40, y[0] + 40); }
        return where(w);
    }
    private static String where(long w) {
        int[] x = new int[1], y = new int[1], a = new int[1], b = new int[1];
        org.lwjgl.glfw.GLFW.glfwGetWindowPos(w, x, y); org.lwjgl.glfw.GLFW.glfwGetWindowSize(w, a, b);
        return "window at " + x[0] + " " + y[0] + ", " + a[0] + " by " + b[0] + ", minimised " + org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(w, org.lwjgl.glfw.GLFW.GLFW_ICONIFIED) + ", visible " + org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(w, org.lwjgl.glfw.GLFW.GLFW_VISIBLE);
    }
    void tick(Minecraft mc, String linkDir) {
        if (hold) {
            if (!testWorld(mc)) release(mc);
            else { mc.options.pauseOnLostFocus = false; if (mc.screen instanceof PauseScreen && !mc.isWindowActive()) mc.setScreen(null); }
        }
        // leave and save first, and only close the game when the world is really gone
        if (quit) { if (mc.level == null && mc.getSingleplayerServer() == null) { if (++calm > 60) { quit = false; mc.stop(); } } else calm = 0; return; }
        if (++tick % 20 != 0 || linkDir == null || linkDir.isBlank() || mc.getOverlay() != null) return;
        if (testWorld(mc)) {
            if (!placed) { placed = true; if (Files.isRegularFile(Path.of(linkDir, "window.txt"))) FactoryBot.LOG.info("Factory Bot control: {}", show(mc, Path.of(linkDir))); }
            else if (tick % 200 == 0) keep(mc, Path.of(linkDir));
        }
        if (opening) proceed(mc);
        Path f = Path.of(linkDir, "control.txt");
        if (!Files.isRegularFile(f)) return;
        List<String> lines;
        try { lines = Files.size(f) > 2000 ? List.of() : Files.readAllLines(f); Files.delete(f); } catch (java.io.IOException | RuntimeException e) { return; }
        for (String l : lines) {
            String[] w = l.trim().split("\\s+", 2);
            String a = w.length > 1 ? w[1] : "";
            boolean mine = testWorld(mc), out = mc.level == null;
            FactoryBot.LOG.info("Factory Bot control: {}", l.trim());
            switch (w[0]) {
                case "open" -> { if (out && !opening && a.matches("Claude[A-Za-z0-9_ -]{0,40}") && mc.getLevelSource().levelExists(a)) { opening = true; mc.createWorldOpenFlows().openWorld(a, () -> { opening = false; mc.setScreen(new TitleScreen()); }); return; } }
                case "new" -> {
                    // a fresh survival world like the menu makes it. Never over one that exists
                    if (out && a.matches("Claude[A-Za-z0-9_]{0,40}") && !mc.getLevelSource().levelExists(a)) {
                        var set = new net.minecraft.world.level.LevelSettings(a, net.minecraft.world.level.GameType.SURVIVAL, false, net.minecraft.world.Difficulty.NORMAL, true, new net.minecraft.world.level.GameRules(), net.minecraft.world.level.WorldDataConfiguration.DEFAULT);
                        mc.createWorldOpenFlows().createFreshLevel(a, set, net.minecraft.world.level.levelgen.WorldOptions.defaultWithRandomSeed(), net.minecraft.world.level.levelgen.presets.WorldPresets::createNormalWorldDimensions, new TitleScreen());
                        return;
                    }
                }
                case "unpause" -> { if (mine) { if (!hold) { was = mc.options.pauseOnLostFocus; hold = true; } if (mc.screen != null) mc.setScreen(null); } }
                case "volume" -> { try { double v = Math.max(0, Math.min(100, Double.parseDouble(a.trim()))) / 100; mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(v); mc.options.save(); FactoryBot.LOG.info("Factory Bot control: volume {}", v); } catch (NumberFormatException e) { FactoryBot.LOG.info("Factory Bot control: volume needs a number, 0 to 100"); } }
                case "window" -> { String was = where(mc.getWindow().getWindow()); FactoryBot.LOG.info("Factory Bot control: {} -> {}", was, a.equals("where") ? "left alone" : show(mc, Path.of(linkDir))); }
                case "phantoms" -> { if (mine) FactoryBot.LOG.info("Factory Bot control: {}", phantoms(mc, a.equals("on"))); }
                case "speed" -> { if (mine) FactoryBot.LOG.info("Factory Bot control: {}", speed.set(mc, a)); }
                case "record" -> { if (mine) FactoryBot.LOG.info("Factory Bot control: {}", record.apply(a)); }
                case "swap" -> { if (out || mine || update.getAsBoolean()) FactoryBot.LOG.info("Factory Bot control: {}", swap.get()); }
                case "leave" -> { if (mine) { leave(mc); return; } }
                case "quit" -> { if (out || mine) { quit = true; calm = 0; if (mine) leave(mc); return; } }
                default -> { }
            }
        }
    }
}
