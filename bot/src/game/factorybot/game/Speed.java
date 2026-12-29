package factorybot.game;

import it.unimi.dsi.fastutil.floats.FloatUnaryOperator;
import java.lang.reflect.Field;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;

/** Runs your own world faster: server clock and client clock together. Singleplayer only, back to normal when the world is left. */
final class Speed {
    private static final int NORMAL = 20;
    private volatile float factor = 1;
    private boolean hooked;

    String set(Minecraft mc, String word) {
        float f;
        try { f = Float.parseFloat(word.trim()); } catch (NumberFormatException e) { return "Speed is " + factor + "x. Example: /bot speed 3 (1 is normal, 10 is the most)"; }
        if (!(f >= 1 && f <= 10)) return "Pick a speed from 1 to 10.";
        var server = mc.getSingleplayerServer();
        if (server == null) return "Speed only works in your own singleplayer world.";
        if (server.isPublished()) return "Not while the world is open to LAN.";
        try { hook(mc); } catch (ReflectiveOperationException | RuntimeException e) { return "Speed does not work with this game version: " + e.getClass().getSimpleName(); }
        if (f > 1) before = f; else if (want > 1) before = want;
        factor = want = f;
        server.execute(() -> server.tickRateManager().setTickRate(NORMAL * f));
        return f == 1 ? "Back to normal speed." : "The world now runs " + f + "x as fast.";
    }
    private volatile float want = 1;
    private float before = 1;
    /** As fast as it was before somebody slowed it down to do something by hand. Empty when there is nothing to put back. */
    String back(Minecraft mc) { return want == 1 && before > 1 && mc.getSingleplayerServer() != null && !mc.getSingleplayerServer().isPublished() ? set(mc, "" + before) : ""; }
    private long calmAt;
    /** With several ticks to a frame everything I see is old: near monsters the world slows down, and speeds up again afterwards. */
    void danger(Minecraft mc, boolean near) {
        if (want <= 2) return;
        long now = System.currentTimeMillis();
        if (near) calmAt = now + 1500;
        float f = now < calmAt ? mc.noRender || light ? Math.min(want, 3f) : 1.5f : want;
        var server = mc.getSingleplayerServer();
        if (f == factor || server == null || server.isPublished()) return;
        factor = f;
        server.execute(() -> server.tickRateManager().setTickRate(NORMAL * f));
    }
    float wanted() { return want; }
    void reset() { factor = 1; want = 1; before = 1; picture(Minecraft.getInstance()); }

    private boolean light;
    private long drawn, since, ticks0;
    private int ticks, pictures;
    void drew() { drawn = System.nanoTime(); pictures++; }
    /** After every tick of a fast world: only some fifteen pictures a second are drawn, so the time goes into the game and I see every tick as it comes. */
    void picture(Minecraft mc) {
        boolean fast = want > 2 && mc.player != null && mc.hasSingleplayerServer();
        if (fast != light) {
            light = fast;
            mc.getWindow().updateVsync(!fast && mc.options.enableVsync().get());
            mc.getWindow().setFramerateLimit(fast ? 260 : mc.options.framerateLimit().get());
        }
        mc.noRender = fast && System.nanoTime() - drawn < 65_000_000L;
        if (!fast) { since = 0; return; }
        long now = System.nanoTime();
        if (since == 0) { since = now; ticks0 = mc.getSingleplayerServer().getTickCount(); ticks = pictures = 0; }
        ticks++;
        if (now - since > 60_000_000_000L) {
            double s = (now - since) / 1e9;
            FactoryBot.LOG.info(String.format(java.util.Locale.ROOT, "[bot] speed: %.1fx asked, server %.1fx, bot %.1fx, %.0f pictures a second, server tick %.1f ms", want, (mc.getSingleplayerServer().getTickCount() - ticks0) / s / 20, ticks / s / 20, pictures / s, mc.getSingleplayerServer().getAverageTickTimeNanos() / 1e6));
            since = 0;
        }
    }

    /** The client never ticks faster than 20 per second by itself, so its clock gets a new target. */
    private void hook(Minecraft mc) throws ReflectiveOperationException {
        if (hooked) return;
        Field f = DeltaTracker.Timer.class.getDeclaredField("targetMsptProvider");
        f.setAccessible(true);
        FloatUnaryOperator old = (FloatUnaryOperator) f.get(mc.getTimer());
        f.set(mc.getTimer(), (FloatUnaryOperator) ms -> factor > 1 && mc.hasSingleplayerServer() ? ms / factor : old.apply(ms));
        hooked = true;
    }
}
