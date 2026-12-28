package factorybot.test;
import factorybot.core.*;
import java.util.*;
/** Many random worlds. Usage: Soak <seeds> */
public class Soak {
    public static void main(String[] a) throws Exception {
        int n = Integer.parseInt(a[0]);
        String only = a.length > 1 ? a[1] : "";
        for (String kind : new String[] {"walk", "logs", "mobs", "ore", "night"}) {
            if (!kind.contains(only)) continue;
            int ok = 0, died = 0; long ticks = 0; double worst = 0; List<String> bad = new ArrayList<>();
            for (int seed = a.length > 2 ? Integer.parseInt(a[2]) : 1; seed <= n; seed++) {
                Random r = new Random(seed * 31);
                Sim s = AllTests.hills(seed);
                Config c = AllTests.cfg();
                boolean good;
                switch (kind) {
                    case "walk" -> { int z = r.nextInt(50) - 25; AllTests.go(s, c, "goto 75 " + z); s.finish(3000); good = Math.hypot(s.x - 75.5, s.z - z - 0.5) < 2.5; }
                    case "logs" -> { AllTests.go(s, c, "gather logs 6"); s.finish(6000); good = s.count("minecraft:oak_log") >= 6; }
                    case "mobs" -> {
                        if (seed % 2 == 0) s.give("minecraft:iron_sword", 1);
                        s.give("minecraft:bread", 8);
                        AllTests.go(s, c, "goto 75 0");
                        String[] t = {"minecraft:zombie", "minecraft:zombie", "minecraft:creeper", "mod:thing"};
                        for (int i = 0; i < 4000 && !s.dead && s.brain.hasWork(); i++) {
                            if (i % 260 == 100 && s.mobs.size() < 6) { double q = r.nextDouble() * 6.28; int mx = (int) (s.x + Math.cos(q) * 18), mz = (int) (s.z + Math.sin(q) * 18), my = 85; while (my > 40 && s.get(mx, my - 1, mz) == s.AIR) my--; s.mob(t[r.nextInt(4)], mx + 0.5, my, mz + 0.5); }
                            s.step();
                        }
                        good = !s.dead;
                    }
                    case "ore" -> { s = AllTests.sim(); s.dark = true; s.groundTop = 40; s.y = 41; for (int i = 0; i < 9000; i++) { int x = r.nextInt(700) - 350, y = 8 + r.nextInt(30), z = r.nextInt(60) - 30; if (i % 2 == 0) { int q = x; x = z; z = q; } int b = r.nextInt(4) == 0 ? s.LAVA : r.nextInt(3) == 0 ? s.AIR : s.IRON; s.box(x, y, z, x + 1 + (b == s.AIR ? 4 : 0), y + 1, z + (b == s.AIR ? 3 : 0), b); } s.give("minecraft:iron_pickaxe", 5); s.give("minecraft:torch", 40); s.give("minecraft:cobblestone", 30); AllTests.go(s, c, "gather iron 8"); if (a.length > 3) { Sim q = s; for (int i = 0; i < 14000 && !q.dead && q.brain.hasWork(); i++) { q.step(); if (i > Integer.parseInt(a[3]) && i % 2 == 0) System.out.printf("%d %.2f %.2f %.2f k%b%b sn%b %s | %s%n", i, q.x, q.y, q.z, q.out.fwd, q.out.back, q.out.sneak, q.brain.status(), q.brain.nav.at < q.brain.nav.path.size() ? q.brain.nav.path.subList(q.brain.nav.at, Math.min(q.brain.nav.path.size(), q.brain.nav.at + 3)) + " known " + q.brain.mem.info(q.brain.nav.path.get(q.brain.nav.at).x, q.brain.nav.path.get(q.brain.nav.at).y - 1, q.brain.nav.path.get(q.brain.nav.at).z).id : ""); } } s.finish(14000); good = s.count("minecraft:raw_iron") >= 8; }
                    default -> { c.night = "sleep"; s.time = 12000; s.give("minecraft:iron_pickaxe", 1); s.give("minecraft:cobblestone", 20); AllTests.go(s, c, "explore 900"); s.run(3500); boolean in = AllTests.did("shelter"); s.time = 23600; s.run(1500); good = !s.dead && s.openSky(); }
                }
                if (s.dead) { died++; good = false; }
                if (good) ok++; else bad.add("seed " + seed + ": " + AllTests.where(s));
                ticks += s.ticks; worst = Math.max(worst, s.worstPool / 1e6);
            }
            System.out.printf("%s: %d/%d ok, %d died, avg %d ticks, slowest path %.0f ms%n", kind, ok, n, died, ticks / n, worst);
            for (String b : bad.subList(0, Math.min(6, bad.size()))) System.out.println("   " + b.substring(0, Math.min(700, b.length())));
        }
    }
}
