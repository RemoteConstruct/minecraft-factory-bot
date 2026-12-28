package factorybot.test;

import factorybot.core.*;
import java.util.*;

/** Seeded fights: one to five mixed monsters come at the bot while it is on its way, stone sword, no armour. Deaths and health lost. */
final class Skirmish {
    static String one(int k, boolean loud) throws Exception {
        Random r = new Random(1000 + k);
        Sim s = AllTests.sim(); Sim.seed = 300 + k; s.rich = true;
        boolean day = k % 2 == 0;
        s.time = day ? 3000 : 14000;
        Config c = AllTests.cfg(); c.night = "work";
        for (int i = 0; i < 26; i++) { int x = r.nextInt(90) - 30, z = r.nextInt(60) - 30; if (Math.hypot(x, z) > 3) s.box(x, 64, z, x + r.nextInt(3), 64 + r.nextInt(3), z + r.nextInt(3), s.STONE); }
        s.give("minecraft:stone_sword", 1); s.give("minecraft:cobblestone", 24); s.give("minecraft:stone_pickaxe", 1); s.give("minecraft:bread", 5);
        AllTests.go(s, c, "goto 60 64 0");
        int n = 1 + k / 2 % 5;
        String[] kinds = {"minecraft:zombie", "minecraft:zombie", "minecraft:skeleton", "minecraft:spider", "minecraft:creeper", "minecraft:zombie", "minecraft:skeleton", "minecraft:husk"};
        String who = "";
        for (int i = 0; i < n; i++) { double an = r.nextDouble() * 6.28, d = 9 + r.nextInt(9); String t = kinds[r.nextInt(8)]; AllTests.monster(s, t, 8 + Math.cos(an) * d, 64, Math.sin(an) * d); s.mobs.get(s.mobs.size() - 1).hp = t.contains("spider") ? 16 : 20; who += t.charAt(10); }
        double lost = 0, was = s.health; int t = 0; StringBuilder hist = new StringBuilder(); String hw = "";
        String mode = ""; int flips = 0;
        double turned = 0, yaw = s.yaw;
        for (; t < 3000 && !s.dead && (s.brain.hasWork() || t < 100); t++) {
            s.step();
            if (day && t % 20 == 0) for (Sim.Mob o : s.mobs) if ((o.type.endsWith("zombie") || o.type.endsWith("skeleton")) && --o.hp <= 0) o.dead = true; // the sun
            if (s.health < was) lost += was - Math.max(0, s.health); was = s.health;
            String m = "" + s.brain.threats.mode; if (!m.equals(mode)) { flips++; mode = m; }
            turned += Math.abs(Head.wrap(s.yaw - yaw)); yaw = s.yaw;
            { String h = (s.brain.survival.doing.isEmpty() ? s.brain.tasks().isEmpty() ? "" : s.brain.tasks().get(0).name : s.brain.survival.doing.replace("minecraft:", "")); if (!h.equals(hw)) { hw = h; hist.append(t + " " + (int) s.health + " " + h + "; "); } }
            if (loud && t % Integer.getInteger("ST", 5) == 0) { StringBuilder q = new StringBuilder(); for (Sim.Mob o : s.mobs) if (o.item.isEmpty()) q.append(String.format(" %s(%.0f %.0f d%.1f h%d)", o.type.substring(10, 13), o.x, o.z, Math.hypot(o.x - s.x, o.z - s.z), o.hp)); System.out.printf("%d %.1f %.1f %.1f hp %.0f %s %s |%s | %s %s%n", t, s.x, s.y, s.z, s.health, m, s.brain.survival.doing, q, s.brain.threats.reason, s.brain.status()); }
        }
        return String.format(Locale.ROOT, "%d %s %s %s %.1f %d %d %.0f", k, who, day ? "day" : "night", s.dead ? "DEAD" : s.brain.hasWork() ? "open" : "done", lost, t, flips, turned) + (s.dead ? " | " + s.last + " | " + hist : s.brain.hasWork() ? " | " + s.brain.status() + " " + (int) s.health : "");
    }
    /** So many skeletons on open ground at night. */
    static String archers(int n, boolean shield, int runs, boolean loud) throws Exception {
        int dead = 0, killed = 0, slow = 0; double lost = 0;
        for (int k = 0; k < runs; k++) {
            Random r = new Random(77 + k); Sim s = AllTests.sim(); Sim.seed = 900 + k; s.rich = true; s.time = 14000;
            Config c = AllTests.cfg(); c.night = "work";
            for (int i = 0; i < 14; i++) { int x = r.nextInt(90) - 30, z = r.nextInt(60) - 30; if (Math.hypot(x, z) > 3) s.box(x, 64, z, x + r.nextInt(3), 64 + r.nextInt(3), z + r.nextInt(3), s.STONE); }
            s.give("minecraft:stone_sword", 1); s.give("minecraft:cobblestone", 24); s.give("minecraft:stone_pickaxe", 1); s.give("minecraft:bread", 5);
            if (shield) s.inv[40] = Sim.item("minecraft:shield", 1);
            AllTests.go(s, c, "goto 60 64 0"); s.run(40);
            for (int i = 0; i < n; i++) { double an = r.nextDouble() * 6.28, d = 8 + r.nextInt(7); AllTests.monster(s, "minecraft:skeleton", s.x + Math.cos(an) * d, 64, s.z + Math.sin(an) * d); }
            double was = s.health; int t = 0;
            for (; t < 2000 && !s.dead && s.brain.hasWork(); t++) { s.step(); if (s.health < was) lost += was - Math.max(0, s.health); was = s.health;
                if (loud && t % 4 == 0) { StringBuilder q = new StringBuilder(); for (Sim.Mob o : s.mobs) if (o.item.isEmpty()) q.append(String.format(" (d%.1f h%d cd%d %s)", Math.hypot(o.x - s.x, o.z - s.z), o.hp, o.cd, s.sees(o))); System.out.printf("%d %.1f %.1f %.1f hp %.0f %s %s |%s%n", t, s.x, s.y, s.z, s.health, s.brain.threats.mode, s.brain.survival.doing, q); } }
            if (s.dead) dead++; if (t >= 2000) slow++;
            killed += n - (int) s.mobs.stream().filter(m -> m.type.endsWith("skeleton")).count();
        }
        return String.format(Locale.ROOT, "%d skeletons, %s: %d of %d dead, %.1f health lost each, %d of %d killed, %d still hiding", n, shield ? "shield" : "no shield", dead, runs, lost / runs, killed, n * runs, slow);
    }
    static String all(int n, boolean loud) throws Exception {
        int dead = 0, open = 0; double lost = 0, flips = 0, time = 0, turn = 0;
        for (int k = 0; k < n; k++) { String o = one(k, false); if (loud) System.out.println(o); String[] w = o.split(" "); if (w[3].equals("DEAD")) dead++; if (w[3].equals("open")) open++; lost += Double.parseDouble(w[4]); time += Integer.parseInt(w[5]); flips += Integer.parseInt(w[6]) * 1200.0 / Integer.parseInt(w[5]); turn += Double.parseDouble(w[7]) * 1200 / Integer.parseInt(w[5]); }
        return String.format(Locale.ROOT, "%d fights: %d deaths, %.1f health lost each, %.0f ticks, %d not there yet, %.0f changes of mind and %.0f degrees a minute", n, dead, lost / n, time / n, open, flips / n, turn / n);
    }
    public static void main(String[] a) throws Exception { AllTests.define(); if (a[0].equals("bow")) { if (a.length > 1) System.out.println(archers(Integer.parseInt(a[1]), a[2].equals("s"), 1, true)); else for (int n = 1; n < 4; n++) for (boolean q : new boolean[] {false, true}) System.out.println(archers(n, q, 20, false)); return; } if (a.length > 1) System.out.println(one(Integer.parseInt(a[1]), true)); else System.out.println(all(Integer.parseInt(a[0]), System.getenv("EACH") != null)); }
}
