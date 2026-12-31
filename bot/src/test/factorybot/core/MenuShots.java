package factorybot.core;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Draws the menu into pictures with the game's own letters and textures, to look at it without the game. */
public final class MenuShots implements Paint {
    private final Graphics2D g; private final List<ZipFile> jars; private final BufferedImage font; private final Map<String, BufferedImage> tex = new HashMap<>(); private Shape old;
    MenuShots(Graphics2D g, List<ZipFile> jars) throws Exception { this.g = g; this.jars = jars; font = read("assets/minecraft/textures/font/ascii.png"); }
    private BufferedImage read(String n) { for (ZipFile z : jars) try { var e = z.getEntry(n); if (e != null) { BufferedImage i = ImageIO.read(z.getInputStream(e)), o = new BufferedImage(i.getWidth(), i.getHeight(), 2); o.getGraphics().drawImage(i, 0, 0, null); return o.getHeight() > o.getWidth() && n.contains("/block/") ? o.getSubimage(0, 0, o.getWidth(), o.getWidth()) : o; } } catch (Exception x) { } return null; }
    BufferedImage tex(String id) { return tex.computeIfAbsent(id, k -> { String ns = k.substring(0, k.indexOf(':')), p = k.substring(ns.length() + 1); for (String q : new String[] {"item/" + p, "item/" + p + "_00", "item/" + p + "_standby", "block/" + p.replace("_block", ""), p.equals("chest") ? "block/barrel_side" : p.endsWith("_bed") ? "block/red_wool" : "item/" + p, "block/" + p, "block/" + p + "_side", "block/" + p + "_front", "block/" + p + "_top", "block/" + p.replace("bricks", "brick")}) { BufferedImage i = read("assets/" + ns + "/textures/" + q + ".png"); if (i != null) return i; } return null; }); }
    private int cw(char c) { if (c == ' ') return 4; if (c > 255) c = '?'; int s = font.getWidth() / 16, x0 = c % 16 * s, y0 = c / 16 * s; for (int x = s - 1; x >= 0; x--) for (int y = 0; y < s; y++) if ((font.getRGB(x0 + x, y0 + y) >>> 24) > 0) return x + 2; return 4; }
    public int width(String s) { int n = 0; for (char c : s.toCharArray()) n += cw(c); return n; }
    public void rect(int x, int y, int w, int h, int c) { g.setColor(new Color(c, true)); g.fillRect(x, y, w, h); }
    public void text(String s, int x, int y, int c) { put(s, x + 1, y + 1, (c & 0xFCFCFC) >> 2 | 0xFF000000); put(s, x, y, c); }
    private void put(String s, int x, int y, int argb) { int z = font.getWidth() / 16; g.setColor(new Color(argb, true)); for (char c : s.toCharArray()) { char q = c > 255 ? '?' : c; for (int a = 0; a < z; a++) for (int b = 0; b < z; b++) if ((font.getRGB(q % 16 * z + a, q / 16 * z + b) >>> 24) > 0) g.fillRect(x + a, y + b, 1, 1); x += cw(c); } }
    public void item(String id, int x, int y, float big) {
        String ns = id.substring(0, id.indexOf(':')), p = id.substring(ns.length() + 1); BufferedImage flat = read("assets/" + ns + "/textures/item/" + p + ".png"); if (flat == null) flat = read("assets/" + ns + "/textures/item/" + p + "_00.png"); if (flat == null) flat = read("assets/" + ns + "/textures/item/" + p + "_standby.png"); BufferedImage t = flat != null ? flat : tex(id); int s = Math.round(16 * big);
        if (t == null) { rect(x + 2, y + 2, s - 4, s - 4, 0xFF80709A); return; }
        if (flat != null) { g.drawImage(t, x, y, s, s, null); return; }
        BufferedImage top = read("assets/" + ns + "/textures/block/" + p + "_top.png"); if (top == null) top = t;
        AffineTransform o = g.getTransform(); double k = s / 16.0; g.translate(x, y); g.scale(k, k); double u = 1.0 / t.getWidth();
        for (int f = 0; f < 3; f++) { AffineTransform q = g.getTransform(); BufferedImage i = f == 0 ? top : t; double m = 1.0 / i.getWidth(); g.transform(f == 0 ? new AffineTransform(7 * m, 3.5 * m, -7 * m, 3.5 * m, 8, 0.5) : f == 1 ? new AffineTransform(7 * m, 3.5 * m, 0, 8 * m, 1, 4) : new AffineTransform(7 * m, -3.5 * m, 0, 8 * m, 8, 7.5)); g.drawImage(i, 0, 0, null); if (f > 0) { g.setColor(new Color(0, 0, 0, f == 1 ? 50 : 100)); g.fillRect(0, 0, i.getWidth(), i.getWidth()); } g.setTransform(q); }
        g.setTransform(o);
    }
    public void image(String key, int[] px, int w, int h, int x, int y, int dw, int dh) { BufferedImage i = new BufferedImage(w, h, 2); i.setRGB(0, 0, w, h, px, 0, w); g.drawImage(i, x, y, dw, dh, null); }
    public void clip(int x, int y, int w, int h) { old = g.getClip(); g.setClip(x, y, w, h); }
    public void unclip() { g.setClip(old); }

    /** Pictures of all pages: folder, jars with the textures. */
    public static void shoot(Brain b, String dir, List<String> jarNames, String schematic) throws Exception {
        List<ZipFile> jars = new ArrayList<>(); for (String j : jarNames) jars.add(new ZipFile(j));
        List<String> orders = new ArrayList<>(); Menu[] m = {null}; MenuShots[] cur = {null}; int W = 640, H = 338, S = 3;
        Menu.Host host = new Menu.Host() {
            public void order(String l) { orders.add(l); m[0].say("started " + l); } public void save() { orders.add("save"); } public void close() { }
            public int color(String id) { BufferedImage t = cur[0].tex(id); if (t == null) return 0x8070A0; long r = 0, g = 0, a = 0, n = 0; for (int x = 0; x < t.getWidth(); x++) for (int y = 0; y < t.getHeight(); y++) { int c = t.getRGB(x, y); if (c >>> 24 > 100) { r += c >> 16 & 255; g += c >> 8 & 255; a += c & 255; n++; } } return n == 0 ? 0x808080 : (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (a / n); }
            public List<String> makeable() { return List.of("minecraft:cracked_stone_bricks"); }
            public String name(String id) { String q = Names.path(id).replace('_', ' '); return Character.toUpperCase(q.charAt(0)) + q.substring(1); } };
        m[0] = new Menu(b, host);
        BufferedImage bg = new BufferedImage(W * S, H * S, 1); Graphics2D g0 = bg.createGraphics(); g0.setPaint(new GradientPaint(0, 0, new Color(0x7FA7D8), 0, H * S, new Color(0x5D7F49))); g0.fillRect(0, 0, W * S, H * S);
        Object[][] shots = {{"1_home", 0, null}, {"2_build", 1, null}, {"3_building", 1, schematic}, {"8_list", 1, schematic}, {"4_storage", 2, null}, {"5_jobs", 3, null}, {"6_settings", 4, null}, {"7_places", 4, "Places"}};
        for (Object[] s : shots) for (int round = 0; round < 3; round++) {
            BufferedImage i = new BufferedImage(W * S, H * S, 1); Graphics2D g = i.createGraphics(); g.drawImage(bg, 0, 0, null); g.scale(S, S); cur[0] = new MenuShots(g, jars);
            int mx = 0, my = 0;
            if (round == 0) { m[0].tab((Integer) s[1]); }
            m[0].draw(cur[0], W, H, mx, my);
            if (round == 1 && s[0].equals("8_list")) { m[0].choose(schematic); m[0].draw(cur[0], W, H, 0, 0); for (int cx = 470; cx < 520; cx += 10) if (!m[0].listed()) m[0].click(cx, 57); }
            if (round == 0 && s[0].equals("3_building")) { for (int y = 60; y < 300; y += 72) for (int x = 200; x < 520; x += 110) { m[0].choose(schematic); } }
            if (round == 0 && "Places".equals(s[2])) m[0].click(320, 46);
            if (round == 0 && s[0].equals("4_storage")) m[0].click(212, 80);
            Thread.sleep(500); for (int k = 0; k < 60; k++) m[0].tick();
            if (round == 2) ImageIO.write(i, "png", new File(dir, s[0] + ".png"));
        }
        System.out.println("orders " + orders);
    }
}
