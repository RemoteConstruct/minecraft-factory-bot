package factorybot.game;

import factorybot.core.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * What the bot has in mind, drawn over the picture: the way it means to go, what it will dig and place on it, what the job is about, and who it is wary of.
 * Only what it knows itself. Drawn flat after the world, so shader packs have no say in it.
 */
final class Thoughts {
    private static final int WAY = 0xD040D8FF, DIG = 0xD0FF5040, PLACE = 0xD060E860, AIM = 0xE0FFD040, FOE = 0xD0FF9030;
    private static final int STEPS = 80, BLOCKS = 24, FOES = 10;
    private final Matrix4f view = new Matrix4f();
    private double cx, cy, cz; private boolean ready;
    private GuiGraphics g; private int w, h;

    /** Where the camera stands and looks in this picture. */
    void camera(Matrix4f model, Matrix4f projection, double x, double y, double z) { view.set(projection).mul(model); cx = x; cy = y; cz = z; ready = true; }

    void draw(GuiGraphics gui, Minecraft mc, Brain b) {
        if (!ready) return;
        ready = false;
        if (mc.options.hideGui || mc.player == null || mc.screen != null || b.run != Brain.Run.RUNNING) return;
        g = gui; w = g.guiWidth(); h = g.guiHeight();
        List<PathSearch.Step> p = b.nav.path; int blocks = 0;
        if (b.nav.state == Nav.State.MOVING) {
            double x = mc.player.getX(), y = mc.player.getY() + 0.1, z = mc.player.getZ();
            for (int i = Math.max(0, b.nav.at), n = 0; i < p.size() && n < STEPS; i++, n++) {
                PathSearch.Step s = p.get(i); double sx = s.x + 0.5, sy = s.y + 0.1, sz = s.z + 0.5;
                line(x, y, z, sx, sy, sz, s.place ? PLACE : WAY, 1.6f);
                x = sx; y = sy; z = sz;
                for (long q : s.dig) if (blocks++ < BLOCKS) box(P.x(q), P.y(q), P.z(q), P.x(q) + 1, P.y(q) + 1, P.z(q) + 1, DIG);
                if (s.place && blocks++ < BLOCKS) box(s.x, s.y - 1, s.z, s.x + 1, s.y, s.z + 1, PLACE);
            }
        }
        int foes = 0;
        for (Sighting q : b.vision.sightings.values()) {
            if (!q.hostile || q.item || b.tick - q.seenTick > 100 || q.dist(cx, cy, cz) > 40 || foes++ >= FOES) continue;
            double r = q.width / 2; box(q.x - r, q.y, q.z - r, q.x + r, q.y + q.height, q.z + r, FOE);
            label(mc, StatusPanel.plain(q.type) + (q.heard ? "?" : ""), q.x, q.y + q.height + 0.3, q.z, FOE);
        }
        for (Task t : b.tasks()) if (t.target != null) {
            double bx = Math.floor(t.target[0]), by = Math.floor(t.target[1]), bz = Math.floor(t.target[2]);
            box(bx, by, bz, bx + 1, by + 1, bz + 1, AIM);
            label(mc, StatusPanel.words(t.name) + (t.note.isEmpty() ? "" : ": " + StatusPanel.plain(t.note)), bx + 0.5, by + 1.4, bz + 0.5, AIM);
            break;
        }
    }

    private Vector4f at(double x, double y, double z) { return view.transform(new Vector4f((float) (x - cx), (float) (y - cy), (float) (z - cz), 1)); }
    private void box(double x0, double y0, double z0, double x1, double y1, double z1, int color) {
        for (int k = 0; k < 4; k++) {
            boolean a = (k & 1) == 1, c = (k & 2) == 2;
            line(x0, a ? y1 : y0, c ? z1 : z0, x1, a ? y1 : y0, c ? z1 : z0, color, 0.8f);
            line(a ? x1 : x0, y0, c ? z1 : z0, a ? x1 : x0, y1, c ? z1 : z0, color, 0.8f);
            line(a ? x1 : x0, c ? y1 : y0, z0, a ? x1 : x0, c ? y1 : y0, z1, color, 0.8f);
        }
    }
    private void line(double x0, double y0, double z0, double x1, double y1, double z1, int color, float thick) {
        Vector4f a = at(x0, y0, z0), b = at(x1, y1, z1);
        float near = 0.1f;
        if (a.w < near && b.w < near) return;
        if (a.w < near) a.lerp(b, (near - a.w) / (b.w - a.w)); else if (b.w < near) b.lerp(a, (near - b.w) / (a.w - b.w));
        float ax = (a.x / a.w + 1) / 2 * w, ay = (1 - a.y / a.w) / 2 * h, bx = (b.x / b.w + 1) / 2 * w, by = (1 - b.y / b.w) / 2 * h;
        if (Math.max(ax, bx) < 0 || Math.min(ax, bx) > w || Math.max(ay, by) < 0 || Math.min(ay, by) > h) return;
        float len = (float) Math.hypot(bx - ax, by - ay);
        if (len < 0.3f || len > 20000) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(ax, ay, 0);
        pose.mulPose(com.mojang.math.Axis.ZP.rotation((float) Math.atan2(by - ay, bx - ax)));
        pose.scale(len, thick, 1);
        pose.translate(0, -0.5f, 0);
        g.fill(0, 0, 1, 1, color);
        pose.popPose();
    }
    private void label(Minecraft mc, String s, double x, double y, double z, int color) {
        Vector4f a = at(x, y, z);
        if (a.w < 0.1f) return;
        float ax = (a.x / a.w + 1) / 2 * w, ay = (1 - a.y / a.w) / 2 * h;
        if (ax < 0 || ax > w || ay < 0 || ay > h) return;
        if (s.length() > 48) s = s.substring(0, 46) + "..";
        int n = mc.font.width(s), px = Math.max(2, Math.min(w - n - 2, Math.round(ax - n / 2f))), py = Math.max(2, Math.round(ay) - 9);
        g.fill(px - 2, py - 1, px + n + 1, py + 9, 0x90000000);
        g.drawString(mc.font, s, px, py, color | 0xFF000000);
    }
}
