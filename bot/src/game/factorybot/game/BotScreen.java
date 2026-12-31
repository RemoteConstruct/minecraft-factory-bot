package factorybot.game;

import factorybot.core.Menu;
import factorybot.core.Paint;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/** The window the bot's menu is shown in. What is in it lives in {@link Menu}. */
final class BotScreen extends Screen {
    private final Menu menu; private final java.util.function.IntPredicate same;
    BotScreen(Menu menu, java.util.function.IntPredicate same) { super(Component.literal("Factory Bot")); this.menu = menu; this.same = same; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { menu.tick(); }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float t) { }
    @Override public void render(GuiGraphics g, int x, int y, float t) { safe(() -> menu.draw(new Brush(g), width, height, x, y)); }
    /** Nothing in here may take the game down: an error closes the window. */
    private void safe(Runnable r) { try { r.run(); } catch (Throwable e) { FactoryBot.LOG.error("[bot] the menu", e); RenderReset.run(); Minecraft.getInstance().tell(() -> Minecraft.getInstance().setScreen(null)); } }
    private static final Runnable RenderReset = () -> { try { com.mojang.blaze3d.systems.RenderSystem.disableScissor(); } catch (Throwable e) { FactoryBot.LOG.warn("scissor", e); } };
    @Override public boolean mouseClicked(double x, double y, int b) { boolean[] hit = {false}; if (b == 0) safe(() -> hit[0] = menu.click(x, y)); if (hit[0]) { Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f)); return true; } return false; }
    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) { menu.wheel(dy); return true; }
    @Override public boolean charTyped(char c, int mods) { return menu.type(c); }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (menu.typing()) {
            boolean ctrl = hasControlDown();
            if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) return menu.cut(key == GLFW.GLFW_KEY_DELETE, ctrl);
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) return menu.go(key == GLFW.GLFW_KEY_LEFT ? -1 : 1, ctrl);
            if (key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_END) return menu.go(key == GLFW.GLFW_KEY_HOME ? -99 : 99, false);
            if (isSelectAll(key)) return menu.all();
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) return menu.enter();
            if (isPaste(key)) { for (char c : Minecraft.getInstance().keyboardHandler.getClipboard().toCharArray()) menu.type(c); return true; }
            if (key != GLFW.GLFW_KEY_ESCAPE) return true;
        } else if (same.test(key)) { onClose(); return true; }
        return super.keyPressed(key, scan, mods);
    }

    private static final Map<String, ItemStack> STACKS = new HashMap<>();
    static ItemStack stack(String id) { return STACKS.computeIfAbsent(id, k -> { ResourceLocation r = ResourceLocation.tryParse(k); return r == null || !BuiltInRegistries.ITEM.containsKey(r) ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(r)); }); }
    private static final Map<String, ResourceLocation> PICTURES = new HashMap<>(); private static final Map<String, int[]> OF = new HashMap<>();
    private static int made;

    private record Brush(GuiGraphics g) implements Paint {
        public void rect(int x, int y, int w, int h, int c) { if (w > 0 && h > 0) g.fill(x, y, x + w, y + h, c); }
        public void text(String s, int x, int y, int c) { g.drawString(Minecraft.getInstance().font, s, x, y, c); }
        public int width(String s) { return Minecraft.getInstance().font.width(s); }
        public void item(String id, int x, int y, float big) {
            ItemStack s = stack(id); if (s.isEmpty()) { rect(x + 3, y + 3, (int) (16 * big) - 6, (int) (16 * big) - 6, 0xFF5A4B75); return; }
            g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale(big, big, 1); g.renderItem(s, 0, 0); g.pose().popPose();
        }
        public void image(String key, int[] px, int w, int h, int x, int y, int dw, int dh) {
            if (OF.get(key) != px) {
                DynamicTexture t = new DynamicTexture(w, h, false); var i = t.getPixels(); if (i == null) return;
                // the game keeps its colours the other way round
                for (int b = 0; b < h; b++) for (int a = 0; a < w; a++) { int c = px[b * w + a]; i.setPixelRGBA(a, b, c & 0xFF00FF00 | (c & 255) << 16 | c >> 16 & 255); }
                t.upload(); ResourceLocation r = ResourceLocation.fromNamespaceAndPath("factorybot", "menu/" + ++made); Minecraft.getInstance().getTextureManager().register(r, t);
                ResourceLocation old = PICTURES.put(key, r); if (old != null) Minecraft.getInstance().getTextureManager().release(old); OF.put(key, px);
            }
            com.mojang.blaze3d.systems.RenderSystem.enableBlend(); g.blit(PICTURES.get(key), x, y, dw, dh, 0, 0, w, h, w, h);
        }
        public void clip(int x, int y, int w, int h) { g.enableScissor(x, y, x + w, y + h); }
        public void unclip() { g.disableScissor(); }
    }
}
