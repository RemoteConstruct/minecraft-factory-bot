package factorybot.game;

import factorybot.core.*;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Writes down how a person plays: where they walk and look, which keys they hold, what they break, place, fight and craft, and what they
 * type to explain it. Only when the player starts it, only in their own world, only to a file in the link folder. A red mark shows while it runs.
 */
final class Recorder {
    private BufferedWriter w;
    private Path file;
    private long start, tick;
    private int lines, sayings;
    private String last = "", menu = "", hit = "";
    private Map<String, Integer> had = Map.of();
    private boolean dead;
    private float health;
    boolean on() { return w != null; }

    String start(String linkDir, String world) {
        if (w != null) return "Already recording to " + file.getFileName() + ".";
        if (linkDir == null || linkDir.isBlank()) return "No link folder to write to.";
        try {
            Path d = Files.createDirectories(Path.of(linkDir, "plays"));
            file = d.resolve("play-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")) + ".jsonl");
            w = Files.newBufferedWriter(file);
        } catch (IOException | RuntimeException e) { w = null; return "Could not make the file: " + e.getMessage(); }
        start = System.currentTimeMillis(); tick = 0; lines = sayings = 0; last = menu = hit = ""; had = Map.of(); dead = false; health = -1;
        put("{\"type\":\"start\",\"version\":1,\"world\":" + q(world) + ",\"time\":" + q(LocalDateTime.now().toString()) + "}");
        return "Recording. Type in chat why you do things. /bot record once more ends it.";
    }
    String stop() {
        if (w == null) return "Not recording. /bot record start begins.";
        put("{\"type\":\"end\",\"t\":" + tick + "}");
        BufferedWriter o = w; w = null;
        try { o.close(); } catch (IOException e) { return "The end of the file could not be written: " + e.getMessage(); }
        return "Saved " + clock() + " of play with " + sayings + " notes: " + file.getFileName();
    }
    private String clock() { long s = (System.currentTimeMillis() - start) / 1000; return s / 60 + ":" + String.format(Locale.ROOT, "%02d", s % 60); }

    private static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) { if (c == '"' || c == '\\') b.append('\\').append(c); else if (c < 32) b.append(' '); else b.append(c); }
        return b.append('"').toString();
    }
    private static String n(double v) { return String.format(Locale.ROOT, "%.2f", v); }
    private void put(String line) {
        if (w == null) return;
        try { w.write(line); w.newLine(); lines++; } catch (IOException e) { FactoryBot.LOG.warn("recorder", e); try { w.close(); } catch (IOException x) { /* gone */ } w = null; }
    }
    /** Something that happened: broke, placed, used, hit, said. */
    void event(String type, String what) { if (w != null) { if (type.equals("say")) sayings++; put("{\"type\":" + q(type) + ",\"t\":" + tick + ",\"what\":" + q(what) + "}"); } }
    /** The game repeats these every tick while the button is down. */
    void once(String type, String what) { if (!hit.equals(type + what)) { hit = type + what; event(type, what); } }

    void tick(Minecraft mc, Avatar a, Brain b) {
        if (w == null || mc.isPaused()) return;
        tick++;
        var o = mc.options;
        if (!o.keyAttack.isDown() && !o.keyUse.isDown()) hit = "";
        if (a.dead()) { if (!dead) { dead = true; event("death", P.str(P.pack(P.floor(a.x()), P.floor(a.y()), P.floor(a.z())))); } return; }
        if (dead) { dead = false; event("respawn", ""); }
        if (health >= 0 && a.health() < health - 0.4) event("hurt", n(health - a.health()) + " by " + who(b, a.attacker()));
        health = a.health();
        MenuView m = a.menu();
        String now = m == null ? mc.screen == null ? "" : mc.screen.getClass().getSimpleName() : m.kind + " " + m.title;
        if (!now.equals(menu)) { if (!now.isEmpty()) event("open", now + (m == null || m.own == 0 ? "" : " " + count(m.slots.subList(0, Math.min(m.own, m.slots.size()))))); else event("close", menu); menu = now; }
        if (tick % 5 == 0) {
            List<ItemView> all = new ArrayList<>(a.bag()); if (m != null) all.add(m.carried);
            Map<String, Integer> have = count(all);
            StringBuilder d = new StringBuilder();
            Set<String> ids = new TreeSet<>(have.keySet()); ids.addAll(had.keySet());
            for (String i : ids) { int c = have.getOrDefault(i, 0) - had.getOrDefault(i, 0); if (c != 0) d.append(d.isEmpty() ? "" : ",").append(q(i)).append(':').append(c); }
            if (!d.isEmpty()) put("{\"type\":\"items\",\"t\":" + tick + ",\"change\":{" + d + "}}");
            had = have;
        }
        if (tick % 2 == 0) {
            StringBuilder k = new StringBuilder();
            if (mc.screen == null) { if (o.keyUp.isDown()) k.append('w'); if (o.keyLeft.isDown()) k.append('a'); if (o.keyDown.isDown()) k.append('s'); if (o.keyRight.isDown()) k.append('d'); if (o.keyJump.isDown()) k.append('j'); if (o.keyShift.isDown()) k.append('c'); if (o.keyAttack.isDown()) k.append('L'); if (o.keyUse.isDown()) k.append('R'); }
            if (mc.player.isSprinting()) k.append('r');
            Avatar.Cross c = a.cross();
            String at = c == null ? "" : c.block() ? b.mem.info(c.x(), c.y(), c.z()).id + " " + c.x() + " " + c.y() + " " + c.z() : who(b, c.entity());
            ItemView held = a.selected() < a.bag().size() ? a.bag().get(a.selected()) : ItemView.EMPTY;
            String s = "\"p\":[" + n(a.x()) + "," + n(a.y()) + "," + n(a.z()) + "],\"r\":[" + n(a.yaw()) + "," + n(a.pitch()) + "],\"k\":" + q(k.toString()) + ",\"hp\":" + n(a.health()) + ",\"food\":" + a.food() + ",\"armor\":" + a.armor()
                    + ",\"held\":" + q(held.empty() ? "" : held.id) + ",\"at\":" + q(at) + ",\"g\":" + (a.onGround() ? 1 : 0) + ",\"wet\":" + (a.inWater() ? 1 : 0);
            if (!s.equals(last)) { last = s; put("{\"t\":" + tick + "," + s + "}"); }
        }
        if (tick % 10 == 0) {
            StringBuilder l = new StringBuilder();
            for (Sighting s : b.vision.sightings.values()) if (!s.item && !s.heard && b.tick - s.seenTick < 10 && s.dist(a.x(), a.y(), a.z()) < 40) l.append(l.isEmpty() ? "" : ",").append('[').append(q(s.type)).append(',').append(s.id).append(',').append(n(s.x)).append(',').append(n(s.y)).append(',').append(n(s.z)).append(',').append(s.hostile ? 1 : 0).append(']');
            if (!l.isEmpty()) put("{\"type\":\"mobs\",\"t\":" + tick + ",\"list\":[" + l + "]}");
        }
        if (tick % 200 == 1) {
            // what they know of by now and is near: the choice was between these
            StringBuilder l = new StringBuilder(); int[] left = {80};
            b.mem.notable.long2IntEntrySet().forEach(e -> { long p = e.getLongKey(); if (left[0] > 0 && P.dist(p, a.x(), a.y(), a.z()) < 48) { left[0]--; l.append(l.isEmpty() ? "" : ",").append('[').append(q(b.mem.info(P.x(p), P.y(p), P.z(p)).id)).append(',').append(P.x(p)).append(',').append(P.y(p)).append(',').append(P.z(p)).append(']'); } });
            put("{\"type\":\"around\",\"t\":" + tick + ",\"day\":" + a.dayTime() + ",\"dimension\":" + q(a.dimension()) + ",\"sky\":" + (a.openSky() ? 1 : 0) + ",\"known\":[" + l + "]}");
            try { if (w != null) w.flush(); } catch (IOException e) { FactoryBot.LOG.warn("recorder", e); }
        }
    }
    private static String who(Brain b, int id) { Sighting s = id < 0 ? null : b.vision.sightings.get(id); return s == null ? "unknown" : s.type; }
    private static Map<String, Integer> count(List<ItemView> l) { Map<String, Integer> r = new TreeMap<>(); for (ItemView i : l) if (i != null && !i.empty()) r.merge(i.id, i.count, Integer::sum); return r; }

    void draw(GuiGraphics g, Minecraft mc) {
        if (w == null || mc.options.hideGui) return;
        String s = "REC " + clock() + "  notes " + sayings;
        int x = mc.getWindow().getGuiScaledWidth() - mc.font.width(s) - 8;
        g.fill(x - 12, 4, x + mc.font.width(s) + 4, 18, 0x90000000);
        g.fill(x - 8, 8, x - 3, 13, 0xFFFF3030);
        g.drawString(mc.font, s, x, 7, 0xFFFFFFFF);
    }
}
