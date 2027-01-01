package factorybot.core;

import java.util.*;

/** Staying alive comes before any job. Returns true when it has taken over the hands this tick. */
public final class Survival {
    private final Brain b;
    private final Nav flight;
    public String doing = "", did = "";
    private Goal escape;
    private long escapeAt, lastNoFood, lastHome, lastTorch, lastNight, eatUntil, corneredSince, lastBagFull;
    private boolean eating;
    private float lastHealth = -1;

    Survival(Brain b) { this.b = b; flight = new Nav(b, b.pool, b.rnd); }

    private String logged = "";
    private long loggedAt = -999;
    void reset() { flight.stop(); escape = null; eating = false; doing = ""; lastHealth = -1; }

    boolean tick(Out out) {
        Avatar a = b.me;
        if (lastHealth >= 0 && a.health() < lastHealth - 0.4f) {
            b.event("damage", "lost " + Math.round((lastHealth - a.health()) * 10) / 10.0 + " health, now " + Math.round(a.health()),
                    "attacker", b.vision.sightings.containsKey(a.attacker()) ? b.vision.sightings.get(a.attacker()).type : "");
            if (a.attacker() >= 0) b.threats.hit(a.attacker());
            if (a.attacker() < 0 && !a.onFire() && !(a.effects() + "").matches("(?s).*\\b(poison|wither):.*") && !a.inLava() && a.air() > 5 && a.food() > 0 && !a.buried() && !a.freezing() && !a.dead()) {
                if (b.tick - oddAt > 160) odd = 0;
                odd++; oddAt = b.tick;
                if (odd == 3 || odd > 3 && odd % 6 == 0 && b.tick - ouch > 60) {
                    ouch = b.tick; ox = a.x(); oy = a.y(); oz = a.z();
                    StringJoiner j = new StringJoiner(" ");
                    Set<String> ids = new LinkedHashSet<>();
                    for (int y = -1; y <= 2; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) { Cells.Info i = b.mem.info(P.floor(a.x()) + x, a.footY() + y, P.floor(a.z()) + z); if (!i.is(Cells.AIR)) ids.add(Names.path(i.id)); }
                    for (Sighting s : b.vision.sightings.values()) if (b.tick - s.seenTick < 100 && s.dist(a.x(), a.y(), a.z()) < 16) j.add(s.type + "@" + Math.round(s.dist(a.x(), a.y(), a.z())));
                    b.log("something hurts me and I do not see what: effects [" + a.effects() + "]" + (a.onFire() ? " on fire" : "") + ", in me " + b.mem.info(P.floor(a.x()), P.floor(a.y() + 0.1), P.floor(a.z())).id + " " + b.mem.info(P.floor(a.x()), P.floor(a.y() + 1.1), P.floor(a.z())).id + ", under me " + b.mem.info(P.floor(a.x()), P.floor(a.y() - 0.2), P.floor(a.z())).id + ", round me " + ids + ", in sight " + j);
                }
            }
        }
        lastHealth = a.health();
        String was = doing;
        did = doing;
        doing = "";
        boolean r = act(out);
        if (!r) { flight.stop(); escape = null; eating = false; }
        if (r && !doing.equals(was) && !doing.isEmpty() && !doing.startsWith("eat")) {
            // once per kind of trouble, not once per tick of dithering
            String kind = doing.replaceAll("\\(.*", "");
            if (!kind.equals(logged) || b.tick - loggedAt > 400) b.log("survival: " + doing);
            logged = kind; loggedAt = b.tick;
        }
        return r;
    }

    private int odd;
    private long oddAt = -999, ouch = -999, fled = -9999;
    private double ox, oy, oz;
    /** Hurt again and again without anybody about: away from this spot, and out of the Nether when it goes on. */
    private boolean unwell(Out out) {
        Avatar a = b.me;
        if (b.tick - ouch > 200) return false;
        if (a.dimension().equals("minecraft:the_nether") && a.health() < 11 && b.tick - fled > 3000 && !b.hasTask("travel") && b.portals.containsKey(a.dimension()) && P.dist(b.portals.get(a.dimension()), a.x(), a.y(), a.z()) < 40) { fled = b.tick; b.event("note", "this place makes me ill, back through the portal"); b.push(new Gate.Go(b, "minecraft:overworld").flee(true).within(400), "out of here"); return false; }
        if (b.hasTask("travel") || Math.hypot(a.x() - ox, a.z() - oz) > 6 || a.menu() != null) return false;
        doing = "something here hurts me, away from it";
        flight.go(new Goal.Away(new double[][] {{ox, oz}}, 7), new Nav.Style().dig(true));
        if (flight.tick(out) != Nav.State.FAILED) return true;
        ouch = -999;
        return false;
    }
    private boolean act(Out out) {
        Avatar a = b.me;
        if (a.riding() && b.hasTask("sail")) return false; // out on the water there is only the way on
        if (a.inLava()) return hazard(out, "getting out of lava", true);
        if (!b.tasks().isEmpty() && b.tasks().get(0) instanceof Rise r && r.opening() && a.air() > 0) return false; // the way to air is the block over my head
        if (offHot(out)) return true; // a column that pulls me down onto hot stone is not left by swimming up
        if (breathless()) return air(out); // before anything else
        if (glowing(out)) return true;
        if (leak(out)) return true;
        if (a.eyesInWater() && b.nav.state != Nav.State.MOVING && !b.hands.busy()) out.jump = true; // nobody stands about on the sea floor
        // hanging in vines and getting nowhere: cut them
        if (a.menu() == null && b.nav.state == Nav.State.MOVING && b.threats.nearest() > 3) {
            int vx = P.floor(a.x()), vy = a.footY(), vz = P.floor(a.z());
            if (Math.abs(a.x() - hangX) + Math.abs(a.z() - hangZ) > 0.6 || Math.abs(a.y() - hangY) > 1.1) { hangX = a.x(); hangY = a.y(); hangZ = a.z(); hangAt = b.tick; }
            if (b.tick - hangAt > 50 && b.tick - hangAt < 260) for (int h = 0; h <= 2; h++) if (Hands.vine(b.mem.info(vx, vy + h, vz))) { doing = "cutting my way out of the vines"; b.hands.cut(out, vx, vy + h, vz); return true; }
            if (b.tick - hangAt > 600) hangAt = b.tick;
        } else hangAt = b.tick;
        // a web holds whoever walks into it: cut it, the one I am in and the one right in front
        if (a.menu() == null && !a.inWater() && b.threats.nearest() > 2.5) {
            int wx = 0, wy = 0, wz = 0; boolean web = false;
            double[] v = b.nav.state == Nav.State.MOVING && b.nav.at < b.nav.path.size() ? new double[] {b.nav.path.get(b.nav.at).x + 0.5 - a.x(), b.nav.path.get(b.nav.at).z + 0.5 - a.z()} : new double[] {0, 0};
            double l = Math.max(0.01, Math.hypot(v[0], v[1]));
            for (double r = 0; r <= (l > 0.05 ? 1.3 : 0) && !web; r += 0.65) for (int h = 1; h >= 0 && !web; h--) {
                int x = P.floor(a.x() + v[0] / l * r), y = a.footY() + h, z = P.floor(a.z() + v[1] / l * r);
                if (b.mem.info(x, y, z).id.endsWith("cobweb") && b.avoid.getOrDefault(P.pack(x, y, z), 0L) <= b.tick) { web = true; wx = x; wy = y; wz = z; }
            }
            if (web) {
                if (webAt != P.pack(wx, wy, wz)) { webAt = P.pack(wx, wy, wz); webSince = b.tick; }
                if (b.tick - webSince > 260) b.avoid.put(webAt, b.tick + 400);
                else { doing = "cutting a cobweb"; b.hands.mine(out, wx, wy, wz); return true; }
            }
        }
        Cells.Info feet = b.mem.info(P.floor(a.x()), a.footY(), P.floor(a.z()));
        if (a.buried()) {
            // every second counts: hit what the head is in, more of it may come down after
            doing = "digging my head free";
            if (a.menu() != null) { a.closeMenu(); return true; }
            int hx = P.floor(a.x()), hy = P.floor(a.eyeY()), hz = P.floor(a.z());
            // it hurts when any corner of the head is in something, not only the middle of it
            boolean side = false;
            if (b.mem.info(hx, hy, hz).height <= 0) for (int k = 0; k < 4 && !side; k++) { int cx = P.floor(a.x() + (k < 2 ? 0.25 : -0.25)), cz = P.floor(a.z() + (k % 2 == 0 ? 0.25 : -0.25)); if (b.mem.info(cx, hy, cz).height > 0) { side = true; hx = cx; hz = cz; } }
            if (b.tick - buriedAt > 100) b.log("my head is in " + b.mem.info(hx, hy, hz).id + (side ? " beside me" : "") + ", known " + b.mem.known(hx, hy, hz) + ", holding " + (a.selected() < 9 ? a.bag().get(a.selected()).id : ""));
            buriedAt = b.tick;
            int tool = b.bag.toolFor(b.mem.cell(hx, hy, hz));
            if (tool >= 0 && tool < 9 && a.selected() != tool) a.select(tool);
            out.look = true; out.pitch = b.tick / 30 % 2 == 0 ? -60 : 0; out.yaw = a.yaw(); out.urgent = true;
            if (side) { out.lookAt(a, hx + 0.5, hy + 0.5, hz + 0.5); out.urgent = true; }
            out.attackHold = true;
            // and away from under it, wherever there is room for a head: gravel comes down faster than it can be dug
            double bd = 9; double[] to = null;
            for (int[] d : Avatar.FACE) {
                if (d[1] != 0) continue;
                Cells.Info h = b.mem.info(hx + d[0], hy, hz + d[2]), l = b.mem.info(hx + d[0], hy - 1, hz + d[2]);
                if (h.height > 0 || h.is(Cells.LAVA) || l.is(Cells.LAVA)) continue;
                double q = Math.hypot(hx + d[0] + 0.5 - a.x(), hz + d[2] + 0.5 - a.z()) + (l.height > 0 ? 0.6 : 0);
                if (q < bd) { bd = q; to = new double[] {hx + d[0] + 0.5 - a.x(), hz + d[2] + 0.5 - a.z(), l.height > 0 ? 1 : 0}; }
            }
            if (to != null) { out.move(a, to[0], to[1]); if (to[2] > 0 || a.bumped()) out.jump = true; }
            return true;
        }
        if (a.freezing() || feet.id.equals("minecraft:powder_snow")) {
            // nobody can climb in it without leather boots. Hands clear it in half a second a block, but only standing still on firm ground:
            // jumping or sinking makes it five times slower. So: not a step, first what the head is in, then what the rest of me touches
            long cut = Long.MIN_VALUE; double cd = 1e9;
            int top = P.floor(a.y() + 1.8);
            for (int k = 0; k < 4; k++) for (int cy = P.floor(a.y()); cy <= top; cy++) {
                int cx = P.floor(a.x() + (k < 2 ? 0.3 : -0.3)), cz = P.floor(a.z() + (k % 2 == 0 ? 0.3 : -0.3));
                if (!b.mem.info(cx, cy, cz).id.equals("minecraft:powder_snow")) continue;
                double d = Math.abs(cy + 0.5 - a.eyeY()) + 2 * Math.hypot(cx + 0.5 - a.x(), cz + 0.5 - a.z());
                if (P.pack(cx, cy, cz) == snowAt) d -= 50; // the one that is begun
                if (d < cd) { cd = d; cut = P.pack(cx, cy, cz); }
            }
            if (cut != Long.MIN_VALUE) {
                doing = "digging out of powder snow"; snowAt = cut;
                if (a.menu() != null) { a.closeMenu(); return true; }
                b.nav.stop(); out.fwd = out.back = out.left = out.right = out.jump = out.sprint = false; out.urgent = true;
                b.hands.mine(out, P.x(cut), P.y(cut), P.z(cut));
                return true;
            }
            snowAt = Long.MIN_VALUE;
            if (feet.id.equals("minecraft:powder_snow")) return hazard(out, "getting out of powder snow", false);
        }
        if (feet.is(Cells.HURT) && !(feet.is(Cells.PORTAL) && b.hasTask("travel"))) return hazard(out, "getting off " + feet.id, false);
        Cells.Info chest = b.mem.info(P.floor(a.x()), P.floor(a.y() + 1.2), P.floor(a.z()));
        if (chest.is(Cells.HURT) && !(chest.is(Cells.PORTAL) && b.hasTask("travel"))) return hazard(out, "getting out of " + chest.id, false);
        // a flame in the next cell burns as well when my elbow is in it
        for (int c = 0; c < 4; c++) {
            Cells.Info i = b.mem.info(P.floor(a.x() + (c < 2 ? 0.31 : -0.31)), a.footY(), P.floor(a.z() + (c % 2 == 0 ? 0.31 : -0.31)));
            if (i.is(Cells.HURT) && i.id.contains("fire") && a.menu() == null) return hazard(out, "getting away from " + i.id, false);
        }
        if (a.onFire() && a.health() < 16 && !a.inWater() && b.threats.nearest() > 5) { // whoever stands there and hits me comes first
            long w = nearestWater(12);
            if (w != Long.MIN_VALUE) {
                doing = "putting out the fire";
                flight.go(new Goal.Near(P.x(w), P.y(w), P.z(w), 1), new Nav.Style());
                if (flight.tick(out) != Nav.State.FAILED) return true;
            }
        }
        if (unwell(out)) return true;
        b.threats.update();
        if (b.hasTask("front") && a.health() > 4) return false; // a wall is quicker than a fight, and to run is to fall out of the portal
        if (a.health() > 4 && b.hasTask("travel") && Haven.besieged(b)) for (Task q : b.tasks()) if (q instanceof Gate.Go g && g.fresh()) return false;
        if (b.tick % 40 == 0) cage();
        if (b.threats.nearest() < 14) b.foeTick = b.tick;
        // hit by something I have not seen: turn round and look, on dry land if there is any near
        int by = a.attacker();
        Sighting who = by >= 0 ? b.vision.sightings.get(by) : null;
        if (by >= 0 && !b.threats.busy() && (who == null || b.tick - who.seenTick > 40)) {
            if (blindSince == 0 || b.tick - blindSince > 200) { blindSince = b.tick; blindYaw = a.yaw(); }
            long t = b.tick - blindSince;
            if (t < 42 && a.menu() == null) {
                doing = "something hit me";
                out.look = true; out.yaw = blindYaw + (t < 15 ? 120 : t < 32 ? 190 : 250); out.pitch = 25; // over one shoulder and on to the other side, no spinning out.urgent = true;
                double[] land = a.inWater() ? shore() : null;
                if (land != null) { out.move(a, land[0] - a.x(), land[1] - a.z()); out.jump = true; }
                return true;
            }
        }
        if (b.threats.mode != Threats.Mode.NONE && !lit(5) && (!b.threats.struck(100) || boxed()) && !b.tasks().isEmpty() && b.tasks().get(0) instanceof Tasks.Shelter q && q.dugIn()) {
            Sighting t = b.threats.target;
            if (boxed()) return false;
            if (t == null || Math.abs(t.y - a.y()) > 1.4 || t.dist(a.x(), a.y(), a.z()) > 2.5) return false;
        }
        if (b.threats.mode != Threats.Mode.NONE && !b.tasks().isEmpty() && b.tasks().get(0) instanceof Perch q && q.up()) {
            Sighting t = b.threats.target;
            if (t == null || a.y() - t.y > 1.4 || t.dist(a.x(), a.y(), a.z()) > 2.5) return false;
        }
        if (b.threats.busy() && b.threats.target != null && !lit(8) && !b.threats.reason.contains("fuse") && !b.threats.reason.contains("blow") && !b.tasks().isEmpty() && b.tasks().get(0) instanceof Tasks.Shelter q && q.digging()) {
            // the hole is the way out: go on with it, and hit whoever comes too near meanwhile
            Sighting t = b.threats.target;
            double d = t.dist(a.x(), a.y(), a.z());
            if (d > 3 || Threats.kind(t).explodes()) return false;
            doing = "keeping " + t.type + " off";
            return strike(out, t, d);
        }
        // the stairs down are the cover from what flies and shoots: no running about in the open now
        if (b.hasTask("cover") && b.threats.mode == Threats.Mode.FLEE && b.threats.target != null && b.threats.target.type.endsWith("ghast")) return false;
        // behind my own walls: they can knock, I have better things to do
        boolean walls = b.threats.busy() && !a.openSky() && !a.inWater() && (boxed() || Haven.shut(b) && b.threats.nearest() > 1.6);
        if (walls && Haven.in(b) && b.hasTask("travel")) return false; // the trip itself waits in there until I am well
        if (walls && !b.hasTask("shelter") && b.tick > boxRest && b.hasWork()) {
            boxRest = b.tick + 400; boxSince = -999;
            b.push(new Tasks.Shelter(b).walled(), "walled in: getting better in here");
            return false;
        }
        if (!walls && (blast(out) || guard(out) || ambush(out) || rim(out))) return true;
        if (brink(out)) return true;
        if ((up != null || b.threats.mode == Threats.Mode.WATCH) && b.tick > upNot && tower(out)) return true;
        switch (walls ? Threats.Mode.WATCH : b.threats.mode) {
            case FLEE -> { return den(out) || flee(out); }
            case FIGHT -> { return tower(out) || den(out) || fight(out); }
            default -> { corneredSince = 0; fleeSince = 0; }
        }
        if (b.tick - homeRun < 400 && a.health() <= 12 && a.dimension().equals("minecraft:the_nether") && b.portals.containsKey(a.dimension()) && P.dist(b.portals.get(a.dimension()), a.x(), a.y(), a.z()) < 40 && !b.hasTask("travel") && a.menu() == null) {
            homeRun = -9999; b.nav.stop();
            b.push(new Gate.Go(b, "minecraft:overworld").flee(true).within(120), "through the portal to get better");
            return false;
        }
        // on the run home and nobody in sight for a moment: that is no time to stand and eat. On, until they are really far behind
        if (b.tick - homeRun < 400 && a.health() <= 10 && a.food() > 6 && b.home != null && b.home.dim().equals(a.dimension()) && a.menu() == null && Math.hypot(P.x(b.home.pos()) - a.x(), P.z(b.home.pos()) - a.z()) > 16) {
            boolean behind = false;
            for (Sighting q : b.vision.sightings.values()) behind |= q.hostile && !Threats.kind(q).neutral() && b.tick - q.seenTick < 240 && q.dist(a.x(), a.y(), a.z()) < 40;
            if (behind) {
                homeRun = b.tick;
                if (!b.hasTask("go_home") && a.onGround()) { b.nav.stop(); lastHome = b.tick; b.push(new Tasks.GoHome(b), "straight home"); }
                return false;
            }
        }
        if (eat(out)) return true;
        // badly hurt with monsters about, or in the dark: out of sight first, then heal, then on with the job
        boolean dusk = a.hasSky() && a.dayTime() > 12700 && a.dayTime() < 23000;
        if (a.health() <= (dusk ? 11 : 9) && b.tick > hideAt && !Haven.in(b) && b.hasWork() && !b.hasTask("shelter") && !b.hasTask("sleep") && !a.inWater() && a.onGround() && a.menu() == null && (dusk && a.openSky() || b.threats.nearest() < 24) && b.threats.nearest() > 8 && !creeper(20) && b.bag.countBuilding() > 0 && (b.hands.canHeal() || dusk && a.openSky() && !b.nearHome(P.floor(a.x()), P.floor(a.z())))) {
            hideAt = b.tick + 2400;
            resting = 0;
            b.push(new Tasks.Shelter(b).heal(), "badly hurt: hide and get better");
            return false;
        }
        // no standing about to get better: it heals just as fast on the way, once I have eaten
        if (a.sleeping()) return false;
        upkeep();
        return false;
    }

    private long hotDrop = -999; private double dropX, dropZ;
    /** Something radioactive in the bag kills within ten seconds: out with it at once, whatever goes on, and away from where it lies. */
    private boolean glowing(Out out) {
        Avatar a = b.me;
        if (a.dead()) return false;
        if (!Radiation.harmful(b)) {
            if (b.tick - hotDrop > 50 || Math.hypot(a.x() - dropX, a.z() - dropZ) > 6) return false;
            if (a.menu() != null) { a.closeMenu(); return true; }
            doing = "away from the radioactive stuff";
            flight.go(new Goal.Away(new double[][] {{dropX, dropZ}}, 7), new Nav.Style());
            return flight.tick(out) != Nav.State.FAILED;
        }
        for (int k = 0; k < 4; k++) if (!a.bag().get(39 - k).id.contains("anti_radiation_") && b.bag.count(Radiation.SUIT.get(k)) == 0) {
            doing = "throwing out what glows";
            MenuView m = a.menu();
            if (m == null) { a.openInventory(); return true; }
            if (!m.kind.equals("inventory")) { a.closeMenu(); return true; }
            if (b.tick % 2 == 0) for (int s = 0; s < 36; s++) if (!a.bag().get(s).empty() && Radiation.hot(a.bag().get(s).id)) {
                a.click(m.mine[s], 1, Avatar.Click.THROW); hotDrop = b.tick;
                dropX = a.x() - Math.sin(Math.toRadians(a.yaw())) * 2; dropZ = a.z() + Math.cos(Math.toRadians(a.yaw())) * 2; break;
            }
            return true;
        }
        return false;
    }
    /** Water that goes down: a whirl over magma. */
    private boolean whirl(int x, int y, int z) {
        Cells.Info i = b.mem.info(x, y, z);
        return i.id.endsWith("bubble_column") && !i.prop("drag").equals("false");
    }
    /** Standing on magma or the like, or in the whirl over it: to the side, by the shortest way. */
    private long hotTo = Long.MIN_VALUE, hotAt = -99;
    private boolean offHot(Out out) {
        Avatar a = b.me;
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        boolean pull = whirl(x, y, z) || whirl(x, y + 1, z), hot = a.onGround() && b.mem.info(x, P.floor(a.y() - 0.06), z).is(Cells.HURT) && b.mem.info(x, P.floor(a.y() - 0.06), z).height > 0.8;
        if (!pull && !hot || a.menu() != null && !pull) return false;
        Map<Long, Long> from = new HashMap<>(); ArrayDeque<Long> q = new ArrayDeque<>();
        long s = P.pack(x, y, z), end = Long.MIN_VALUE; from.put(s, s); q.add(s);
        while (!q.isEmpty() && from.size() < 260) {
            long c = q.poll(); int cx = P.x(c), cy = P.y(c), cz = P.z(c);
            if (c != s && (end == Long.MIN_VALUE || c == hotTo && b.tick - hotAt < 5) && !whirl(cx, cy, cz) && !whirl(cx, cy + 1, cz) && !b.mem.info(cx, cy, cz).is(Cells.LAVA | Cells.HURT) && (b.mem.info(cx, cy, cz).is(Cells.WATER) || b.mem.info(cx, cy - 1, cz).height > 0) && !b.mem.info(cx, cy - 1, cz).is(Cells.HURT | Cells.LAVA)) { end = c; if (c == hotTo || b.tick - hotAt >= 5) break; }
            for (int[] d : new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}, {1, -1, 0}, {-1, -1, 0}, {0, -1, 1}, {0, -1, -1}}) {
                int nx = cx + d[0], ny = cy + d[1], nz = cz + d[2]; long p = P.pack(nx, ny, nz);
                if (from.containsKey(p) || !b.mem.known(nx, ny, nz) || b.mem.info(nx, ny, nz).height > 0.2 || b.mem.info(nx, ny + 1, nz).height > 0 || b.mem.info(nx, ny, nz).is(Cells.LAVA)) continue;
                if (d[1] == 1 && b.mem.info(cx, cy + 2, cz).height > 0 || d[1] == -1 && b.mem.info(nx, cy + 1, nz).height > 0) continue;
                from.put(p, c); q.add(p);
            }
        }
        if (end == Long.MIN_VALUE) { if (hot && !pull && b.nav.state != Nav.State.MOVING) out.sneak = true; return false; }
        hotTo = end; hotAt = b.tick; // the same way until I am off
        while (from.get(end) != s) end = from.get(end);
        doing = pull ? "out of the whirl, to the side" : "off the hot stone";
        double dx = P.x(end) + 0.5 - a.x(), dz = P.z(end) + 0.5 - a.z();
        out.move(a, dx, dz); out.lookAt(a, a.x() + dx * 4, a.eyeY(), a.z() + dz * 4); out.urgent = true;
        out.jump = a.inWater() || P.y(end) > y || a.bumped();
        return true;
    }
    private long hole = Long.MIN_VALUE, holeAt;
    private int plugged; private boolean lavaHole;
    /** Water or lava comes in where I just dug: shut that hole at once, before anything else. */
    private boolean leak(Out out) {
        Avatar a = b.me;
        if (b.tasks().stream().anyMatch(t -> t instanceof Tasks.Kelp || t instanceof Rise && a.inWater())) { hole = Long.MIN_VALUE; b.opened.clear(); return false; } // nobody dries out the sea
        if (hole == Long.MIN_VALUE) {
            for (var it = b.opened.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (b.tick - e.getValue() > 60) { it.remove(); continue; }
                long p = e.getKey();
                Cells.Info i = b.mem.info(P.x(p), P.y(p), P.z(p));
                // lava looks in through the hole I just made: it takes half a second to run, so shut it before it does
                boolean soon = false;
                if (i.is(Cells.AIR) && b.mem.known(P.x(p), P.y(p), P.z(p)) && !a.openSky() && b.bag.countBuilding() > 0) for (int[] d : Avatar.FACE) if (d[1] >= 0 && b.mem.info(P.x(p) + d[0], P.y(p) + d[1], P.z(p) + d[2]).is(Cells.LAVA)) soon = true;
                if (!soon && (!i.is(Cells.WATER | Cells.LAVA) || i.height > 0)) continue;
                it.remove();
                if (a.openSky() || b.hasTask("obsidian") || b.hasTask("pour") || !b.tasks().isEmpty() && b.tasks().get(0).name.equals("fill")) continue; // a pond outside is no danger
                hole = p; holeAt = b.tick; plugged = 0;
                b.leaks.add(p); b.leakTick = b.tick;
                break;
            }
            if (hole == Long.MIN_VALUE) return false;
        }
        int x = P.x(hole), y = P.y(hole), z = P.z(hole);
        Cells.Info i = b.mem.info(x, y, z);
        boolean shut = b.mem.known(x, y, z) && i.height > 0;
        if (shut || b.tick - holeAt > 70 || b.bag.countBuilding() == 0 || P.dist(hole, a.x(), a.eyeY(), a.z()) > 5 || a.menu() != null && b.tick - holeAt > 20) {
            if (shut) { b.log("shut a leak at " + P.str(hole)); if (lavaHole) b.lavaNear(x, y, z); }
            hole = Long.MIN_VALUE;
            b.nav.stop();
            return false;
        }
        if (a.menu() != null) { a.closeMenu(); return true; }
        lavaHole = i.is(Cells.LAVA); for (int[] d : Avatar.FACE) lavaHole |= b.mem.info(x + d[0], y + d[1], z + d[2]).is(Cells.LAVA);
        // an empty bucket in the bag and somebody waits for lava: that shuts it just as well
        if (lavaHole && b.hands.lavaWanted() && b.hands.scoopLava(out)) { doing = "taking that lava along"; return true; }
        doing = lavaHole ? "shutting the lava out" : "shutting the water out";
        // not while I stand in the hole myself: a step back the way I came
        if (Math.abs(a.x() - x - 0.5) < 0.8 && Math.abs(a.z() - z - 0.5) < 0.8 && y - a.y() > -0.9 && y - a.y() < 1.8) {
            double dx = a.x() - x - 0.5, dz = a.z() - z - 0.5;
            // to the open side that has the least of it round it
            int fx = P.floor(a.x()), fy = a.footY(), fz = P.floor(a.z()); double few = 99;
            for (int[] d : Avatar.FACE) {
                if (d[1] != 0 || b.mem.info(fx + d[0], fy, fz + d[2]).height > 0 || b.mem.info(fx + d[0], fy + 1, fz + d[2]).height > 0 || b.mem.info(fx + d[0], fy, fz + d[2]).is(Cells.LAVA) || b.mem.info(fx + d[0], fy + 1, fz + d[2]).is(Cells.LAVA) || Double.isNaN(PathSearch.floorY(b.mem, fx + d[0], fy, fz + d[2]))) continue;
                double n = b.opened.containsKey(P.pack(fx + d[0], fy, fz + d[2])) ? 0.5 : 0;
                for (int[] e : Avatar.FACE) for (int h = 0; h < 2; h++) if (b.mem.info(fx + d[0] + e[0], fy + h + e[1], fz + d[2] + e[2]).is(Cells.LAVA)) n++;
                if (n < few) { few = n; dx = fx + d[0] + 0.5 - a.x(); dz = fz + d[2] + 0.5 - a.z(); }
            }
            for (int k = b.crumbs.size() - 1; k >= 0; k--) { long c = b.crumbs.get(k); double l = Math.hypot(P.x(c) - x, P.z(c) - z); if (l >= 1.5 && l < 6) { dx = P.x(c) + 0.5 - a.x(); dz = P.z(c) + 0.5 - a.z(); break; } }
            out.move(a, dx, dz);
            out.lookAt(a, x + 0.5, y + 0.5, z + 0.5);
            out.urgent = true;
            return true;
        }
        b.hands.place(out, x, y, z, q -> q.building, false);
        if (!out.look) out.lookAt(a, x + 0.5, y + 0.5, z + 0.5);
        out.urgent = true;
        return true;
    }

    /** The cell beside me the lava comes through: where I dug last if it is that, else the side where it stands highest. My own two cells never. */
    private long inflow() {
        Avatar a = b.me;
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        long best = Long.MIN_VALUE; double bd = 1e9;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy <= 2; dy++) {
            if (Math.abs(dx) + Math.abs(dz) > 2 || dx == 0 && dz == 0 && dy < 2) continue;
            int cx = x + dx, cy = y + dy, cz = z + dz;
            if (!b.mem.info(cx, cy, cz).is(Cells.LAVA)) continue;
            // not where my own shoulders are
            if (dy < 2 && Math.abs(cx + 0.5 - a.x()) < 0.8 && Math.abs(cz + 0.5 - a.z()) < 0.8) continue;
            String l = b.mem.info(cx, cy, cz).prop("level"); int lv = l.isEmpty() ? 0 : Integer.parseInt(l); if (lv >= 8) lv = 1;
            double d = lv * 3 + Math.hypot(cx + 0.5 - a.x(), cz + 0.5 - a.z()) + (b.opened.containsKey(P.pack(cx, cy, cz)) ? -2 : 0);
            if (d < bd && b.hands.support(cx, cy, cz, false) != null) { bd = d; best = P.pack(cx, cy, cz); }
        }
        return best;
    }
    /** Step by step through what is open, lava too, to the nearest place that is dry: the cells of the way there, or null. */
    private int[][] ashore(int x, int y, int z) {
        Map<Long, Long> from = new HashMap<>();
        ArrayDeque<Long> q = new ArrayDeque<>();
        long s = P.pack(x, y, z); from.put(s, s); q.add(s);
        long end = Long.MIN_VALUE; int found = 0; double es = 1e9;
        while (!q.isEmpty() && from.size() < 700) {
            long c = q.poll(); int cx = P.x(c), cy = P.y(c), cz = P.z(c);
            Cells.Info in = b.mem.info(cx, cy, cz);
            if (c != s && !in.is(Cells.LAVA | Cells.HURT) && !b.mem.info(cx, cy + 1, cz).is(Cells.LAVA) && !Double.isNaN(PathSearch.floorY(b.mem, cx, cy, cz))) {
                int n = 0; for (long k = c; k != s; k = from.get(k)) n++;
                double v = n; for (int[] d : Avatar.FACE) if (b.mem.info(cx + d[0], cy + d[1], cz + d[2]).is(Cells.LAVA)) v += 1.5; // the next one along may be safer
                if (v < es) { es = v; end = c; }
                if (++found > 12) break;
                }
            for (int[] d : new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}, {1, -1, 0}, {-1, -1, 0}, {0, -1, 1}, {0, -1, -1}, {0, 1, 0}}) {
                int nx = cx + d[0], ny = cy + d[1], nz = cz + d[2]; long p = P.pack(nx, ny, nz);
                if (from.containsKey(p) || !b.mem.known(nx, ny, nz) || b.mem.info(nx, ny, nz).height > 0 || b.mem.info(nx, ny + 1, nz).height > 0) continue;
                if (d[1] == 1 && b.mem.info(cx, cy + 2, cz).height > 0 || d[1] == -1 && b.mem.info(nx, cy + 1, nz).height > 0) continue;
                from.put(p, c); q.add(p);
            }
        }
        if (end == Long.MIN_VALUE) return null;
        ArrayList<int[]> l = new ArrayList<>();
        for (long k = end; k != s; k = from.get(k)) l.add(0, new int[] {P.x(k), P.y(k), P.z(k)});
        return l.isEmpty() ? null : l.toArray(new int[0][]);
    }
    private boolean hazard(Out out, String what, boolean lava) {
        Avatar a = b.me;
        doing = what;
        if (lava) out.jump = true;
        double bd = 1e9;
        int[] best = null;
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        // it runs as fast as I wade: only what shuts it off gets me out of a tunnel. A stone into the hole it comes from, and backwards out of it at the same time
        if (lava && b.bag.countBuilding() > 0 && a.menu() == null) {
            long c = inflow();
            if (c != Long.MIN_VALUE) {
                doing = what + ", shutting it off";
                b.hands.place(out, P.x(c), P.y(c), P.z(c), q -> q.building, false);
                int[][] w = ashore(x, y, z);
                if (w != null) out.move(a, w[0][0] + 0.5 - a.x(), w[0][2] + 0.5 - a.z());
                out.jump = w != null && (w[0][1] > y || a.bumped()); out.sneak = false; out.urgent = true;
                return true;
            }
        }
        // the nearest dry place counted in steps, not through the wall: in a tunnel there is only the way I came
        boolean shoved = !lava && b.tick - hazSeen <= 10 && b.tick - hazAt > 24; // straight there does not work
        int[][] out2 = lava || shoved ? ashore(x, y, z) : null;
        if (shoved && out2 != null) hazSeen = b.tick;
        if (out2 != null) {
            int[] n = out2[0];
            double mx = n[0] + 0.5 - a.x(), mz = n[2] + 0.5 - a.z();
            if (Math.hypot(mx, mz) < 0.3 && out2.length > 1) { mx = out2[1][0] + 0.5 - a.x(); mz = out2[1][2] + 0.5 - a.z(); }
            out.lookAt(a, a.x() + mx * 4, a.eyeY(), a.z() + mz * 4);
            out.move(a, mx, mz); out.sprint = out.fwd;
            out.jump = n[1] > y || a.bumped() || a.y() - y > 0.3 && !a.onGround(); // hopping up and down in it is no faster
            out.urgent = true;
            return true;
        }
        for (int dy = -1; dy <= 3; dy++) for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
            if (Double.isNaN(PathSearch.floorY(b.mem, x + dx, y + dy, z + dz))) continue;
            if (b.mem.info(x + dx, y + dy, z + dz).is(Cells.HURT | Cells.LAVA)) continue;
            double d = dx * dx + dz * dz + Math.abs(dy) * 2;
            for (int[] n : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}}) if (b.mem.info(x + dx + n[0], y + dy, z + dz + n[1]).is(Cells.HURT | Cells.LAVA)) d += 3;
            if (d < bd) { bd = d; best = new int[] {x + dx, y + dy, z + dz}; }
        }
        // pushing against a wall gets nobody out: after a second of that the wall goes. A portal that came up inside the rock is the usual case
        if (Math.hypot(a.x() - hazX, a.z() - hazZ) > 0.6 || b.tick - hazSeen > 10) { hazX = a.x(); hazZ = a.z(); hazAt = b.tick; }
        hazSeen = b.tick;
        if (b.tick - hazAt > 24 && !lava) {
            double tx = best == null ? 0 : best[0] - x, tz = best == null ? 0 : best[2] - z;
            long cut = Long.MIN_VALUE; double cd = 1e9;
            for (int k = 0; k < 4; k++) {
                int ex = k == 0 ? 1 : k == 1 ? -1 : 0, ez = k == 2 ? 1 : k == 3 ? -1 : 0;
                Cells.Info up = b.mem.info(x + ex, y + 1, z + ez), low = b.mem.info(x + ex, y, z + ez);
                if (up.is(Cells.HURT | Cells.LAVA) || low.is(Cells.HURT | Cells.LAVA) || b.mem.info(x + ex * 2, y, z + ez * 2).is(Cells.LAVA) || b.mem.info(x + ex * 2, y + 1, z + ez * 2).is(Cells.LAVA)) continue;
                Cells.Info c = up.height > 0 ? up : low;
                if (c.height <= 0 || !c.breakable() || c.hardness > 20 || !Names.natural(c.id) && !Names.path(c.id).contains("netherrack")) continue;
                double d = 2 - (tx * ex + tz * ez) / Math.max(1, Math.hypot(tx, tz));
                if (d < cd) { cd = d; cut = P.pack(x + ex, up.height > 0 ? y + 1 : y, z + ez); }
            }
            if (cut != Long.MIN_VALUE) { doing = what + ", cutting a way out"; out.sneak = false; b.hands.mine(out, P.x(cut), P.y(cut), P.z(cut)); if (b.tick - hazAt > 400) hazAt = b.tick; return true; }
        }
        if (best == null) { out.fwd = true; return true; }
        out.move(a, best[0] + 0.5 - a.x(), best[2] + 0.5 - a.z());
        if (best[1] > a.y() + 0.3 || a.bumped()) out.jump = true;
        out.lookAt(a, best[0] + 0.5, best[1] + 1, best[2] + 0.5);
        out.urgent = true;
        return true;
    }
    private long dressAt, pickAt, shieldAt, lastSpare = -6000, lastToss = -1000, resting, blindSince;
    private long mendAt;
    private double blindYaw;
    // --- breath
    private boolean gasping; private long snowAt = Long.MIN_VALUE;
    private long[] way = {};
    private int wayAt;
    private long wayWhen = -100;
    /** Under water: is it time to go up? Stays true until the lungs are full again, whatever the job wants. */
    /** The cells I swam through since I last had my head in the air: the one way back that is certain. */
    private final ArrayList<Long> dive = new ArrayList<>();
    private boolean homeward;
    private void trail() {
        Avatar a = b.me;
        if (!a.eyesInWater()) { dive.clear(); homeward = false; dive.add(P.pack(P.floor(a.x()), a.footY(), P.floor(a.z()))); return; }
        long c = P.pack(P.floor(a.x()), a.footY(), P.floor(a.z()));
        int k = dive.indexOf(c);
        if (k >= 0) { while (dive.size() > k + 1) dive.remove(dive.size() - 1); } else { dive.add(c); if (dive.size() > 400) dive.remove(0); }
    }
    /** Back the way I came, when that is no longer than what I hope for in water I have not seen. */
    private long[] back(long[] w) {
        if (dive.size() < 2) return w;
        boolean sure = w.length > 0 && b.mem.known(P.x(w[w.length - 1]), P.y(w[w.length - 1]) + 1, P.z(w[w.length - 1])) && !b.mem.info(P.x(w[w.length - 1]), P.y(w[w.length - 1]) + 1, P.z(w[w.length - 1])).is(Cells.WATER);
        if (!homeward && sure && w.length <= dive.size() + 6) return w;
        // where I last breathed may be under water by now
        long first = dive.get(0);
        if (b.mem.info(P.x(first), P.y(first) + 1, P.z(first)).is(Cells.WATER) && b.seenNow(first)) { homeward = false; return w; }
        homeward = true;
        long[] q = new long[dive.size()];
        for (int i = 0; i < q.length; i++) q[i] = dive.get(q.length - 1 - i);
        return q;
    }
    private boolean breathless() {
        Avatar a = b.me;
        trail();
        if (!a.eyesInWater()) { if (gasping && (a.air() > a.maxAir() * 0.93 || !a.inWater())) gasping = false; return gasping; }
        if (gasping) return true;
        if (b.tick - wayWhen >= 10) { way = back(breath()); wayAt = 0; wayWhen = b.tick; }
        boolean kelp = b.tasks().stream().anyMatch(t -> t instanceof Tasks.Kelp) || !b.tasks().isEmpty() && b.tasks().get(0).name.equals("mine"); // a job that is under water itself
        // no job but kelp keeps the head down there: up after a few seconds, whatever the air says
        if (!kelp && b.under > 70 && !b.hands.busy()) { gasping = true; wayWhen = -100; return true; }
        // well over half the air is the latest moment, earlier when the way is long or not known
        int need = way.length == 0 ? 200 : 60 + 11 * way.length;
        if (a.air() < Math.max(!b.tasks().isEmpty() && b.tasks().get(0).name.equals("mine") ? a.maxAir() / 2 : b.tasks().stream().anyMatch(t -> t instanceof Tasks.Kelp k && k.diving()) ? a.maxAir() * 45 / 100 : kelp ? a.maxAir() * 7 / 10 : a.maxAir() * 3 / 5, Math.min(need, a.maxAir() - 20))) { gasping = true; wayWhen = -100; }
        return gasping;
    }
    /** Shortest swim to a place where the head is in the open: through water I know, else through what I have not seen. */
    private double diveX, diveZ;
    private long diveAt = -9999, pinAt; private double pinX, pinY, pinZ;
    private long[] breath() {
        Avatar a = b.me;
        long from = P.pack(P.floor(a.x()), a.footY(), P.floor(a.z()));
        long[] hope = null;
        double hopeFar = 0;
        for (int pass = 0; pass < 2; pass++) {
            var came = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
            came.defaultReturnValue(Long.MIN_VALUE);
            ArrayDeque<Long> q = new ArrayDeque<>();
            q.add(from); came.put(from, from);
            while (!q.isEmpty() && came.size() < 4000) {
                long c = q.poll();
                int x = P.x(c), y = P.y(c), z = P.z(c);
                Cells.Info head = b.mem.info(x, y + 1, z);
                if (b.mem.known(x, y + 1, z) && head.height <= 0 && !head.is(Cells.WATER | Cells.LAVA) && c != from) {
                    ArrayDeque<Long> l = new ArrayDeque<>();
                    for (long k = c; k != from; k = came.get(k)) l.addFirst(k);
                    return l.stream().mapToLong(Long::longValue).toArray();
                }
                // up first: of two ways of the same length that is the one to take
                for (int f : new int[] {1, 2, 3, 4, 5, 0}) {
                    int[] d = Avatar.FACE[f];
                    int nx = x + d[0], ny = y + d[1], nz = z + d[2];
                    long n = P.pack(nx, ny, nz);
                    if (came.containsKey(n)) continue;
                    boolean known = b.mem.known(nx, ny, nz) && b.mem.known(nx, ny + 1, nz);
                    if (pass == 0 && !known) {
                        // the water goes on where I cannot see yet: the furthest such place is the best guess
                        if (c != from && b.mem.info(x, y, z).is(Cells.WATER)) { ArrayDeque<Long> l = new ArrayDeque<>(); for (long k = c; k != from; k = came.get(k)) l.addFirst(k); double far = 5.0 * (y - P.y(from)) + Math.min(8, P.dist(c, diveX, a.y(), diveZ)); /* air is above, not far away */ if (hope == null || far > hopeFar) { hopeFar = far; hope = l.stream().mapToLong(Long::longValue).toArray(); } }
                        continue;
                    }
                    Cells.Info u = b.mem.info(nx, ny, nz), v = b.mem.info(nx, ny + 1, nz);
                    if (u.height > 0 || v.height > 0 || u.is(Cells.LAVA) || v.is(Cells.LAVA)) continue;
                    came.put(n, c);
                    q.add(n);
                }
            }
        }
        if (hope != null) {
            int hy = P.floor(a.eyeY()), roof = 0;
            for (int k = 1; k <= 2 && roof == 0; k++) if (b.mem.info(P.floor(a.x()), hy + k, P.floor(a.z())).height > 0) roof = b.mem.cell(P.floor(a.x()), hy + k, P.floor(a.z()));
            if (roof == 0 || a.digTicks(roof, b.bag.toolFor(roof)) * 5 > 100) return hope;
        }
        return new long[0];
    }
    /** Something solid right beside that cell. */
    private boolean narrow(int x, int y, int z) { for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) if (b.mem.info(x + i, y, z + k).height > 0) return true; return false; }
    private boolean air(Out out) {
        Avatar a = b.me;
        doing = "coming up for air";
        if (b.tick - b.gaspTick > 200) b.gasps.merge(P.pack(P.floor(a.x()) >> 2, P.floor(a.y()) >> 2, P.floor(a.z()) >> 2), 1, Integer::sum);
        b.gaspTick = b.tick;
        if (a.menu() != null) { a.closeMenu(); return true; }
        if (!a.eyesInWater()) { // at the top: stay there until the lungs are full
            out.jump = true;
            return true;
        }
        if (b.tick - diveAt > 100) { diveX = a.x(); diveZ = a.z(); pinAt = b.tick; pinX = a.x(); pinY = a.y(); pinZ = a.z(); }
        diveAt = b.tick;
        if (Math.abs(a.x() - pinX) + Math.abs(a.y() - pinY) + Math.abs(a.z() - pinZ) > 0.45) { pinAt = b.tick; pinX = a.x(); pinY = a.y(); pinZ = a.z(); }
        // swimming for two seconds and still in the same place: whatever the plan was, something holds me. Through the roof then, or through the side
        long pinned = b.tick - pinAt;
        if (pinned > 30) {
            int px = P.floor(a.x()), pz = P.floor(a.z()), hy = P.floor(a.eyeY()), turn = pinned < 190 ? 0 : (int) ((pinned - 190) / 60) % 4 + 1;
            if (pinned == 31) { StringBuilder s = new StringBuilder("held under water, round me:"); for (int dy = 2; dy >= -2; dy--) { s.append(" | ").append(dy); for (int[] d : new int[][] {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) s.append(' ').append(b.mem.known(px + d[0], hy + dy, pz + d[1]) ? Names.path(b.mem.info(px + d[0], hy + dy, pz + d[1]).id) : "?"); } b.log(s + ", way " + wayAt + "/" + way.length + (wayAt < way.length ? " to " + P.str(way[wayAt]) : "")); }
            // the water beside me has air over it: over there with all I have, before I dig at the roof
            if (pinned < 110) for (int[] q : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) if (b.mem.info(px + q[0], hy, pz + q[1]).height <= 0 && b.mem.info(px + q[0], hy - 1, pz + q[1]).height <= 0 && b.mem.known(px + q[0], hy + 1, pz + q[1]) && b.mem.info(px + q[0], hy + 1, pz + q[1]).is(Cells.AIR)) {
                out.move(a, px + q[0] + 0.5 - a.x(), pz + q[1] + 0.5 - a.z()); out.sprint = true; out.jump = true; out.look = true; out.urgent = true;
                out.yaw = (float) Math.toDegrees(Math.atan2(-(px + q[0] + 0.5 - a.x()), pz + q[1] + 0.5 - a.z())); out.pitch = -30; return true;
            }
            int[] d = turn == 0 ? new int[] {0, 0} : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}[turn - 1];
            for (int k = turn == 0 ? 1 : 0; k <= 2; k++) if (b.mem.info(px + d[0], hy + k, pz + d[1]).height > 0) { 
                if (turn == 0) { // digging while afloat takes five times as long: feet on the ground if there is any
                    boolean floor = false; for (int q = 1; q <= 2; q++) floor |= b.mem.info(px, a.footY() - q, pz).height > 0;
                    if (floor) { out.jump = false; out.sneak = true; } else out.jump = true;
                }
                b.hands.mine(out, px + d[0], hy + k, pz + d[1]); return true; }
            if (turn > 0) { out.move(a, d[0], d[1]); out.jump = true; out.look = true; out.yaw = (float) Math.toDegrees(Math.atan2(-d[0], d[1])); out.pitch = -40; return true; }
        }
        if (b.tick - wayWhen >= 12) { way = back(breath()); wayAt = 0; wayWhen = b.tick; }
        int fx = P.floor(a.x()), fy = a.footY(), fz = P.floor(a.z());
        while (wayAt < way.length && P.x(way[wayAt]) == fx && P.y(way[wayAt]) <= fy && P.z(way[wayAt]) == fz) wayAt++;
        if (wayAt >= way.length) {
            // the way I dug myself was full of air: back along it, it may be so still
            long back = Long.MIN_VALUE;
            for (int k = b.crumbs.size() - 1; k >= 0 && k > b.crumbs.size() - 14; k--) { long c = b.crumbs.get(k); if (!b.mem.info(P.x(c), P.y(c) + 1, P.z(c)).is(Cells.WATER) && P.dist(c, a.x(), a.y(), a.z()) < 26) { back = c; break; } }
            if (pocket(out, fx, fy, fz)) return true;
            if (back != Long.MIN_VALUE && b.tick - diveAt < 200) { out.move(a, P.x(back) + 0.5 - a.x(), P.z(back) + 0.5 - a.z()); out.sprint = true; if (P.y(back) > a.y()) out.jump = true; out.lookAt(a, P.x(back) + 0.5, P.y(back) + 1.5, P.z(back) + 0.5); out.urgent = true; return true; }
            // no opening known: through the ceiling, but with both feet on the ground, or it takes for ever
            if (!a.onGround() && a.air() > 60 && b.mem.info(fx, P.floor(a.eyeY()) + 1, fz).height > 0) for (int d = 1; d <= 2; d++) if (b.mem.info(fx, fy - d, fz).height > 0) { out.sneak = true; out.jump = false; b.hands.mine(out, fx, P.floor(a.eyeY()) + 1, fz); return true; }
            out.jump = true;
            int hy = P.floor(a.eyeY());
            for (int k = 1; k <= 2; k++) if (b.mem.info(fx, hy + k, fz).height > 0) { b.hands.mine(out, fx, hy + k, fz); return true; }
            out.look = true; out.yaw = a.yaw(); out.pitch = -80; out.urgent = true;
            return true;
        }
        long w = way[wayAt];
        double dx = P.x(w) + 0.5 - a.x(), dz = P.z(w) + 0.5 - a.z();
        double flat = Math.hypot(dx, dz);
        // through a gap one block wide only from its very middle: a fifth of a block off and a shoulder hangs under the edge
        if (flat > (P.y(w) > fy && narrow(P.x(w), P.y(w) + 1, P.z(w)) ? 0.1 : 0.25)) { out.move(a, dx, dz); out.sprint = flat > 0.6; }
        if (P.y(w) > a.y() - 0.1) out.jump = true;
        else if (P.y(w) < fy) out.sneak = true;
        // look where it goes: that also shows more of the way
        long far = way[Math.min(way.length - 1, wayAt + 5)];
        out.lookAt(a, P.x(far) + 0.5, P.y(far) + 1.6, P.z(far) + 0.5);
        out.urgent = true;
        return true;
    }
    /**
     * Narrow and full of running water: blocks round the head keep it out, and what is left runs off. Only worth trying
     * while there is still some air, and only where a source cannot be right here.
     */
    private boolean pocket(Out out, int x, int y, int z) {
        Avatar a = b.me;
        if (a.air() < 40 || b.bag.countBuilding() < 2) return false;
        int hy = P.floor(a.eyeY());
        Cells.Info me = b.mem.info(x, hy, z);
        if (!me.is(Cells.WATER) || me.prop("level").isEmpty() || me.prop("level").equals("0")) return false;
        List<int[]> l = new ArrayList<>();
        int walls = 0;
        for (int f = 1; f < 6; f++) { int[] d = Avatar.FACE[f]; Cells.Info i = b.mem.info(x + d[0], hy + d[1], z + d[2]); if (i.height > 0) walls++; else if (i.is(Cells.WATER)) l.add(new int[] {x + d[0], hy + d[1], z + d[2]}); }
        if (l.isEmpty() || walls < 2) return false;
        // where it comes from first: the higher water
        l.sort(Comparator.comparingInt(q -> { String s = b.mem.info(q[0], q[1], q[2]).prop("level"); return s.isEmpty() || s.equals("8") ? 0 : Integer.parseInt(s); }));
        for (int[] q : l) if (b.hands.support(q[0], q[1], q[2], false) != null) { doing = "keeping the water out"; b.hands.place(out, q[0], q[1], q[2], i -> i.building, false); out.urgent = true; return true; }
        return false;
    }
    private long nearestWater(int r) {
        Avatar a = b.me;
        long best = Long.MIN_VALUE;
        double bd = r + 1;
        int x = P.floor(a.x()), y = P.floor(a.y()), z = P.floor(a.z());
        for (int dy = -3; dy <= 2; dy++) for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (!PathSearch.wet(b.mem.info(x + dx, y + dy, z + dz))) continue;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < bd) { bd = d; best = P.pack(x + dx, y + dy, z + dz); }
        }
        return best;
    }

    private boolean flee(Out out) {
        Avatar a = b.me;
        Sighting t = b.threats.target;
        doing = "backing off from " + (t == null ? "danger" : t.type) + (b.threats.reason.isEmpty() ? "" : " (" + b.threats.reason + ")");
        if (a.menu() != null) { a.closeMenu(); return true; }
        if (t != null && Threats.kind(t).explodes() && (t.swelling || b.tick - t.seenTick < 5 && t.dist(b.me.x(), b.me.y(), b.me.z()) > 3.2) && screen(out, t)) return true;
        boolean fuse = b.threats.reason.contains("fuse") || b.threats.reason.contains("blow");
        if (!fuse && tower(out)) return true;
        if (box(out)) return true;
        if (fleeSince == 0 || b.tick - fledAt > 60) fleeSince = b.tick;
        fledAt = b.tick;
        // far enough for the moment: into the ground, before they are here again
        boolean archers = DIGIN && b.threats.archersOnly();
        boolean run4 = homeward() != null;
        if (b.threats.hide && !fuse && !run4 && !Haven.in(b) && (archers || b.tick - fleeSince > 30) && (archers || b.threats.nearest() > GAP || b.tick - fleeSince > 140 && b.threats.nearest() > 8) && a.onGround() && !a.inWater() && b.tick > digAt && !b.hasTask("shelter") && !b.hasTask("sleep") && b.hasWork() && b.bag.countBuilding() > 0) {
            digAt = b.tick + 300; hideAt = b.tick + 1200;
            b.push(new Tasks.Shelter(b).heal(), "too many of them: out of sight until I am well");
            return false;
        }
        if (escape == null || flight.goal() != escape || b.tick - escapeAt > (t != null && Threats.kind(t).explodes() ? 30 : 100) || flight.state == Nav.State.FAILED || flight.state == Nav.State.ARRIVED) {
            List<double[]> from = new ArrayList<>();
            double mx = 0, mz = 0, mw = 0;
            for (Sighting s : b.threats.hostile) {
                double q = s.dist(a.x(), a.y(), a.z());
                if (q > 24 || b.tick - s.seenTick > 100) continue;
                double v = 1 / Math.max(2, q);
                mx += (s.x + s.vx * 10) * v; mz += (s.z + s.vz * 10) * v; mw += v;
            }
            if (mw == 0) return false;
            // not further and further out: in a curve back to where the trouble began
            if (b.tick - anchorAt > 1200 || anchor == null) anchor = new double[] {a.x(), a.y(), a.z()};
            anchorAt = b.tick;
            boolean home = Math.hypot(a.x() - anchor[0], a.z() - anchor[2]) > 32 && b.threats.nearest() > 5;
            b.hot = new double[] {mx / mw, a.y(), mz / mw, b.tick};
            // one direction: away from the middle of them all, the near ones weigh more
            from.add(new double[] {mx / mw, mz / mw});
            boolean stuck = flight.state == Nav.State.FAILED;
            double r = t != null && Threats.kind(t).explodes() ? 12 : t != null && Threats.kind(t).range() > 10 ? 26 : 20;
            escape = new Goal.Away(from.toArray(new double[0][]), r);
            if (home) escape = new Goal.Column(P.floor(anchor[0]), P.floor(anchor[2]), 8);
            // hurt or outnumbered up on the land: not away from this one and that one in circles, but home. There is my bed, and should it end on the way my things lie near it
            double[] way = fuse ? null : homeward();
            if (way != null && !stuck) {
                escape = new Goal.Column(P.floor(way[0]), P.floor(way[1]), 5);
                if (b.tick - homeRun > 400) b.event("note", "too much for me here: straight " + (a.dimension().equals("minecraft:the_nether") ? "to the portal" : "home, " + (int) Math.hypot(P.x(b.home.pos()) - a.x(), P.z(b.home.pos()) - a.z()) + " blocks"));
                homeRun = b.tick;
            }
            // from arrows: behind something, when there is anything near
            int[] c = COVER && !fuse && way == null ? cover() : null;
            if (c != null) escape = new Goal.At(c[0], c[1], c[2]);
            // swimming away from anything is hopeless: ashore first
            double[] land = a.inWater() ? shore() : null;
            if (land != null) escape = new Goal.Near(P.floor(land[0]), P.floor(land[2]), P.floor(land[1]), 0.5);
            escapeAt = b.tick;
            if (stuck) { if (corneredSince == 0) corneredSince = b.tick; }
            flight.stop();
            Nav.Style run = new Nav.Style();
            run.flee = true;
            flight.go(escape, run);
        }
        Nav.State s = flight.tick(out);
        double d = t == null ? 99 : t.dist(a.x(), a.y(), a.z());
        double[] dry = a.inWater() && t != null && t.type.endsWith(":drowned") ? shore() : null;
        if (dry != null) {
            // it swims better than I do: up and to the nearest dry ground, whatever the path says
            flight.stop();
            out.still(); out.sneak = false;
            out.move(a, dry[0] - a.x(), dry[1] - a.z());
            out.jump = true; out.sprint = out.fwd;
            out.lookAt(a, dry[0], a.eyeY() + 0.5, dry[1]);
            out.urgent = true;
            return true;
        }
        if (a.inWater() && t != null && t.thrower) {
            // no land in reach: straight away from him, ten blocks and he throws no more
            flight.stop(); out.still(); out.sneak = false;
            out.move(a, a.x() - t.x, a.z() - t.z); out.jump = true; out.sprint = out.fwd;
            out.lookAt(a, a.x() * 2 - t.x, a.eyeY() + 0.3, a.z() * 2 - t.z); out.urgent = true;
            return true;
        }
        if (corneredSince > 0 && b.tick - corneredSince < 200 && d < 6) return lastStand(out, t, d);
        if (s == Nav.State.MOVING && flight.path.isEmpty() && t != null) {
            // path not ready yet: move away at once, but not over an edge; out of the water first
            double[] land = a.inWater() ? shore() : null;
            if (land != null) { out.move(a, land[0] - a.x(), land[1] - a.z()); out.jump = true; } else
            out.move(a, a.x() - t.x, a.z() - t.z);
            out.sprint = out.fwd;
            out.sneak = edgeAhead(a.x() - t.x, a.z() - t.z);
        }
        out.urgent = true;
        // eat on the run once there is a gap
        if (d > 9 && a.food() < 18 && a.health() < 12 && b.hands.hasFood(false)) b.hands.eat(out, false);
        return true;
    }
    private double[] anchor;
    private long homeRun = -9999, gleanAt;
    private final Set<Integer> gleaned = new HashSet<>();
    private boolean worthALook(String id) {
        if (Names.fromOre(id) || id.matches("minecraft:(string|bone|arrow|gunpowder|ender_pearl|slime_ball|iron_ingot|iron_nugget|gold_ingot|blaze_rod|ghast_tear|leather|(cooked_)?(beef|porkchop|chicken|mutton)|potato|carrot|bread|apple)")) return true;
        if (id.matches(".*(cobble|dirt|gravel|sand|stone|granite|diorite|andesite|tuff|deepslate|netherrack|calcite|basalt).*") || Work.Purge.JUNK.matcher(id).matches()) return false;
        return b.wanted(id) || b.worths.known() && b.worths.value(id, 1) >= 6;
    }
    /** Badly hurt or too many of them, up on the land, legs that still run, and home not a day away: the next stretch of the straight way there, bent round whoever stands in it. Null when that is not the thing to do. */
    private double[] homeward() {
        Avatar a = b.me;
        // over there home is the portal, and from its other side nobody follows
        Long gate = a.dimension().equals("minecraft:the_nether") ? b.portals.get(a.dimension()) : null;
        if (gate != null) {
            int many = 0; for (Sighting s : b.threats.hostile) if (b.tick - s.seenTick < 100 && s.dist(a.x(), a.y(), a.z()) < 18) many++;
            double d = P.dist(gate, a.x(), a.y(), a.z());
            return a.food() <= 6 || d < 5 || d > 160 || a.health() > 10 && many < 3 && b.tick - homeRun > 200 ? null : new double[] {P.x(gate) + 0.5, P.z(gate) + 0.5};
        }
        if (b.home == null || !b.home.dim().equals(a.dimension()) || !a.hasSky() || Tasks.Surface.deep(b) || a.food() <= 6 || a.inWater()) return null;
        double hx = P.x(b.home.pos()) + 0.5 - a.x(), hz = P.z(b.home.pos()) + 0.5 - a.z(), far = Math.hypot(hx, hz);
        if (far < 16 || far > 260) return null;
        int many = 0;
        for (Sighting s : b.threats.hostile) if (b.tick - s.seenTick < 100 && s.dist(a.x(), a.y(), a.z()) < 18) many++;
        if (a.health() > 10 && many < 3 && b.tick - homeRun > 200) return null;
        double base = Math.atan2(hz, hx), len = Math.min(30, far);
        for (double off : new double[] {0, 0.5, -0.5, 1, -1, 1.5, -1.5}) {
            double dx = Math.cos(base + off), dz = Math.sin(base + off); boolean free = true;
            for (Sighting s : b.threats.hostile) {
                if (b.tick - s.seenTick > 100) continue;
                double sx = s.x - a.x(), sz = s.z - a.z(), along = sx * dx + sz * dz, side = Math.abs(sx * dz - sz * dx);
                if (along > 0.5 && along < 22 && side < (Threats.kind(s).explodes() ? 6 : 4)) { free = false; break; }
            }
            if (free) return new double[] {a.x() + dx * len, a.z() + dz * len};
        }
        return null;
    }
    private long anchorAt = -9999, fleeSince, fledAt, digAt;
    private long boxSince = -999, boxNot = -999, boxRest = -999;
    /** The cells round my body somebody could come or shoot through. */
    private List<int[]> gaps() {
        int x = P.floor(b.me.x()), y = b.me.footY(), z = P.floor(b.me.z());
        List<int[]> l = new ArrayList<>();
        for (int f = 0; f < 6; f++) { int[] d = Avatar.FACE[f]; if (d[1] != 0) continue; for (int h = 0; h < 2; h++) if (b.mem.info(x + d[0], y + h, z + d[2]).height < 0.9) l.add(new int[] {x + d[0], y + h, z + d[2]}); }
        if (b.mem.info(x, y + 2, z).height <= 0) l.add(new int[] {x, y + 2, z});
        return l;
    }
    private long sealedAt = -99;
    private boolean sealed;
    /** In a hole of my own with rock or blocks all round it and nobody in it but me. */
    boolean boxed() {
        boolean leaky = b.threats.struck(60); // something reached me in here
        if (b.tick - sealedAt < 6 && b.tick >= sealedAt) return sealed;
        sealedAt = b.tick; sealed = false;
        int[] f = Nav.feet(b.me, b.mem);
        Set<Long> seen = new HashSet<>();
        ArrayDeque<Long> q = new ArrayDeque<>();
        for (int h = 0; h < 2; h++) { long p = P.pack(f[0], f[1] + h, f[2]); seen.add(p); q.add(p); }
        while (!q.isEmpty()) {
            long c = q.poll();
            if (seen.size() > 400) return false;
            for (int[] d : Avatar.FACE) {
                int x = P.x(c) + d[0], y = P.y(c) + d[1], z = P.z(c) + d[2];
                if (!b.mem.known(x, y, z)) { if (leaky || Math.abs(x - f[0]) + Math.abs(z - f[2]) <= 1) return false; continue; } // what I have not looked at is no wall
                Cells.Info i = b.mem.info(x, y, z);
                if (i.height >= 0.9 && !i.is(Cells.DOOR)) continue;
                if (seen.add(P.pack(x, y, z))) q.add(P.pack(x, y, z));
            }
        }
        for (Sighting s : b.threats.hostile) if (b.tick - s.seenTick < 10 && !s.heard && s.dist(b.me.x(), b.me.y(), b.me.z()) < 8 && Math.abs(s.y - b.me.y()) < 1.5 && s.dist(b.me.x(), b.me.y(), b.me.z()) > 1.2 && Goal.open(b.mem, b.me.x(), b.me.y() + 0.4, b.me.z(), s.x, s.y + 0.4, s.z, Integer.MIN_VALUE, 0, 0) && Goal.open(b.mem, b.me.x(), b.me.eyeY(), b.me.z(), s.x, s.y + Math.min(1.6, s.height * 0.8), s.z, Integer.MIN_VALUE, 0, 0)) return false;
        for (Sighting s : b.threats.hostile) if (b.tick - s.seenTick < 40) for (int h = 0; h < 2; h++) if (seen.contains(P.pack(P.floor(s.x), P.floor(s.y + 0.1) + h, P.floor(s.z)))) return false;
        return sealed = true;
    }
    /** Down in a tunnel with a pack coming: nobody outruns them there, but two blocks shut it. */
    static final boolean OPENBOX = !Boolean.getBoolean("NOOPENBOX");
    private boolean boxOpen;
    private boolean box(Out out) {
        Avatar a = b.me;
        // out in the open only when it is that or dying: archers hit whoever runs in the back
        boolean open = a.openSky() || boxOpen && b.tick - boxSince < 90;
        if (open && !OPENBOX || open && a.health() > 9 && !(boxOpen && b.tick - boxSince < 90)) return false;
        if (!a.onGround() || a.inWater() || b.tick < boxNot || b.foreign(P.floor(a.x()), P.floor(a.z())) || b.hasTask("shelter") && !b.tasks().get(0).name.equals("shelter")) return false;
        double mx = 0, mz = 0, nd = 99; int n = 0, bows = 0;
        for (Sighting s : b.threats.hostile) {
            double q = s.dist(a.x(), a.y(), a.z());
            if (q > 16 || b.tick - s.seenTick > 60 || Math.abs(s.y - a.y()) > 5) continue;
            if (s.swelling && q < 4 || open && Threats.kind(s).explodes() && q < 7) return false;
            if (s.type.endsWith("witch") && q < 7) return false; // what she throws comes over any wall I can put up in that time
            // half a second is what a wall takes. With a creeper this close and the wall still open, standing here is the worst of all
            if (Threats.kind(s).explodes() && q < 5.5 && b.tick - boxSince < 90 && b.tick - boxSince > 14) { boxNot = b.tick + 80; boxSince = -999; return false; }
            if (Threats.kind(s).range() > 5) bows++;
            if (!b.threats.veiled(s)) nd = Math.min(nd, q);
            double v = 1 / Math.max(1, q);
            mx += (s.x - a.x()) * v; mz += (s.z - a.z()) * v; n++;
        }
        if (n == 0 || open && bows == 0) return false;
        List<int[]> l = gaps();
        boolean on = b.tick - boxSince < 90;
        if (l.isEmpty()) {
            if (!on) return false;
            boxSince = -999; boxNot = b.tick + 200;
            if (Haven.in(b)) return false;
            if (b.tasks().isEmpty() || !b.tasks().get(0).name.equals("shelter")) b.push(new Tasks.Shelter(b).walled(), "walled in: getting better in here");
            return true;
        }
        // a head start first: with one of them at arm's length nothing can be placed any more
        if (!on && nd < 3.4) return false;
        if (on && nd < 1.6 && l.size() > 2) { boxNot = b.tick + 20; boxSince = -999; return false; }
        if (!on && (l.size() > (open ? 9 : 5) || b.bag.countBuilding() < l.size())) return false;
        if (!on) { boxSince = b.tick; boxOpen = open; }
        if (b.tick - boxSince > 80) { boxNot = b.tick + 300; boxSince = -999; return false; }
        final double fx = mx, fz = mz;
        int px = P.floor(a.x()), py = a.footY(), pz = P.floor(a.z());
        l.sort(Comparator.comparingDouble(q -> -((q[0] - px) * fx + (q[2] - pz) * fz) * 4 + (q[1] - py)));
        for (int[] q : l) {
            boolean taken = false;
            for (Sighting s : b.threats.hostile) if (Math.abs(s.x - q[0] - 0.5) < 0.5 + s.width / 2 && Math.abs(s.z - q[2] - 0.5) < 0.5 + s.width / 2 && s.y < q[1] + 1 && s.y + s.height > q[1]) taken = true;
            if (taken || b.hands.support(q[0], q[1], q[2], false) == null) continue;
            doing = "shutting the tunnel";
            flight.stop();
            double cx = px + 0.5 - a.x(), cz = pz + 0.5 - a.z();
            b.hands.place(out, q[0], q[1], q[2], i -> i.building, false);
            if (Math.hypot(cx, cz) > 0.22) { out.move(a, cx, cz); out.sneak = true; } // out of the way of my own blocks
            out.urgent = true;
            return true;
        }
        return false;
    }
    private long screenSince = -999, screenAt = Long.MIN_VALUE;
    /** In a tunnel a block at head height between us does more than running: it goes off only while it sees me. */
    private boolean screen(Out out, Sighting t) {
        Avatar a = b.me;
        double dx = t.x - a.x(), dz = t.z - a.z(), l = Math.hypot(dx, dz);
        if (l < 1.7 || l > (t.swelling ? 6 : 8) || !a.onGround() || a.inWater() || b.bag.countBuilding() == 0) return false;
        int x = P.floor(a.x()), y = a.footY() + 1, z = P.floor(a.z());
        if (b.mem.info(x, y + 1, z).height <= 0 && b.mem.info(x, y + 2, z).height <= 0) return false; // room to run
        int[][] c = Math.abs(dx) > Math.abs(dz) ? new int[][] {{(int) Math.signum(dx), 0}} : new int[][] {{0, (int) Math.signum(dz)}};
        int px = x + c[0][0], pz = z + c[0][1];
        if (!b.mem.info(px, y, pz).is(Cells.AIR | Cells.REPLACEABLE) || b.hands.support(px, y, pz, false) == null || b.foreign(px, pz)) return false;
        if (b.tick - screenSince > 100) screenSince = b.tick;
        if (b.tick - screenSince > (t.swelling ? 16 : 34)) return false; // that does not work here
        doing = "a block between me and the creeper";
        screenAt = P.pack(px, y, pz);
        b.hands.place(out, px, y, pz, i -> i.building, false);
        out.urgent = true;
        return true;
    }
    /** The nearest place none of the archers can see, and not next to anything that bites. */
    private int[] cover() {
        Avatar a = b.me;
        List<Sighting> l = new ArrayList<>();
        for (Sighting s : b.threats.hostile) if (Threats.kind(s).range() >= 12 && b.tick - s.seenTick < 60 && s.dist(a.x(), a.y(), a.z()) < 18) l.add(s);
        if (l.isEmpty()) return null;
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        int[] best = null; double bd = 14;
        for (int dx = -10; dx <= 10; dx++) for (int dz = -10; dz <= 10; dz++) for (int dy = 1; dy >= -2; dy--) {
            double d = Math.hypot(dx, dz) + Math.abs(dy);
            if (d >= bd || !b.mem.known(x + dx, y + dy - 1, z + dz) || Double.isNaN(PathSearch.floorY(b.mem, x + dx, y + dy, z + dz)) || PathSearch.wet(b.mem.info(x + dx, y + dy, z + dz))) continue;
            boolean ok = true;
            for (Sighting s : b.threats.hostile) if (Math.hypot(s.x - x - dx - 0.5, s.z - z - dz - 0.5) < 5) ok = false;
            for (Sighting s : l) for (double h : new double[] {0.4, 1.5}) if (ok && Goal.open(b.mem, s.x, s.y + 1.6, s.z, x + dx + 0.5, y + dy + h, z + dz + 0.5, Integer.MIN_VALUE, 0, 0)) ok = false;
            if (ok) { bd = d; best = new int[] {x + dx, y + dy, z + dz}; }
        }
        return best;
    }
    /** Nearest dry place to stand on, or null. */
    private double[] shore() {
        Avatar a = b.me;
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        for (int r = 1; r <= 14; r++) { double bd = 1e9; double[] best = null; for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) { if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue; for (int dy = -1; dy <= 2; dy++) if (!Double.isNaN(PathSearch.floorY(b.mem, x + dx, y + dy, z + dz)) && !PathSearch.wet(b.mem.info(x + dx, y + dy, z + dz))) { double d = dx * dx + dz * dz; for (Sighting s : b.threats.hostile) if (Math.hypot(s.x - x - dx, s.z - z - dz) < 3) d += 60; if (d < bd) { bd = d; best = new double[] {x + dx + 0.5, z + dz + 0.5, y + dy}; } } } if (best != null) return best; }
        return null;
    }
    private long brinkAt, brinkOff, buriedAt = -999;
    /** Nothing under this spot for so far that the fall would nearly kill me as I am now, or lava. */
    private boolean chasm(double px, double pz) {
        int x = P.floor(px), y = b.me.footY(), z = P.floor(pz);
        if (b.mem.info(x, y, z).height > 0 || b.mem.info(x, y + 1, z).height > 0.6) return false;
        int far = (int) Math.max(5, Math.min(12, b.me.health() * 0.6 + 3)); // a drop that costs two hearts is no reason to break off a fight or a flight
        for (int d = 1; d <= far; d++) { if (!b.mem.known(x, y - d, z)) return d > 3; Cells.Info i = b.mem.info(x, y - d, z); if (i.is(Cells.LAVA)) return true; if (i.height > 0 || i.is(Cells.WATER)) return false; }
        return true;
    }
    /** One hit is enough to throw me over an edge, and that kills more surely than the hit. With anybody about who can do that: two steps back from it first, whatever the fight is like. */
    private boolean brink(Out out) {
        Avatar a = b.me;
        if (!a.onGround() || a.inWater() || a.menu() != null || b.tick < brinkOff) return false;
        boolean foe = a.attacker() >= 0 || b.threats.struck(60);
        if (!foe) for (Sighting s : b.vision.sightings.values()) if (s.hostile && !s.heard && b.tick - s.seenTick < 60 && s.dist(a.x(), a.y(), a.z()) < (Threats.shoots(s) ? 26 : 7)) { foe = true; break; }
        if (!foe) return false;
        double ox = 0, oz = 0; int n = 0;
        for (int k = 0; k < 8; k++) { double c = Math.cos(k * Math.PI / 4), s = Math.sin(k * Math.PI / 4); for (double r : new double[] {1, 2}) if (chasm(a.x() + c * r, a.z() + s * r)) { ox -= c / r; oz -= s / r; n++; break; } }
        // clear of it: then the flight or the fight goes on for a while, and is not called back at every second step
        if (n == 0) { if (brinkAt != 0) brinkOff = b.tick + 50; brinkAt = 0; return false; }
        if (b.threats.mode == Threats.Mode.FLEE && brinkAt == 0 && b.tick - fledAt < 10 && b.tick - fleeSince > 20) return false; // running already, along a way that keeps clear of drops
        double l = Math.hypot(ox, oz);
        // a narrow bridge has an edge on both sides: no way back from it, so on with the fight or the way
        if (l < 0.5 || chasm(a.x() + ox / l, a.z() + oz / l) || chasm(a.x() + ox / l * 2, a.z() + oz / l * 2) || b.mem.info(P.floor(a.x() + ox / l), a.footY() + 1, P.floor(a.z() + oz / l)).height > 0) return false;
        if (brinkAt == 0) brinkAt = b.tick;
        if (b.tick - brinkAt > 50) { brinkAt = 0; brinkOff = b.tick + 120; return false; }
        doing = "away from the edge";
        out.move(a, ox / l, oz / l);
        if (a.bumped()) out.jump = true;
        return true;
    }
    private boolean edgeAhead(double dx, double dz) {
        double l = Math.hypot(dx, dz);
        if (l < 1e-3) return true;
        int x = P.floor(b.me.x() + dx / l), y = b.me.footY(), z = P.floor(b.me.z() + dz / l);
        for (int d = 1; d <= 3; d++) if (b.mem.info(x, y - d, z).height > 0) return false;
        return true;
    }

    /** No way out: go up if there are blocks and it cannot shoot, otherwise fight. */
    static boolean DEN = Boolean.getBoolean("DEN");
    private int[] den; private long denUntil, denNot = -999, denSince;
    private boolean solid(int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).height >= 0.9; }
    private boolean free(int x, int y, int z) { return b.mem.known(x, y, z) && b.mem.info(x, y, z).height <= 0 && !b.mem.info(x, y, z).is(Cells.WATER | Cells.LAVA | Cells.HURT); }
    /** Rock I get through quickly: that leaves no water, lava or sand running after it. */
    private boolean soft(int x, int y, int z) {
        if (free(x, y, z)) return true;
        Cells.Info i = b.mem.info(x, y, z);
        if (!b.mem.known(x, y, z) || !i.breakable() || !Names.natural(i.id) || i.is(Cells.GRAVITY) || b.foreign(x, z)) return false;
        for (int[] d : Avatar.FACE) if (b.mem.info(x + d[0], y + d[1], z + d[2]).is(Cells.WATER | Cells.LAVA)) return false;
        return b.bag.bestDigTicks(b.mem.cell(x, y, z), b.me.bag()) < 26;
    }
    /**
     * Against somebody I cannot simply beat the place decides, not the monster: in the arena 19 of 66 died in an open cave and 2 of 66 in a tunnel two high.
     * What is taller does not fit in, and the others come one by one. So: into the nearest rock, two deep, face to the way in, and hit what stands there.
     */
    private boolean den(Out out) {
        Avatar a = b.me;
        if (!DEN || a.menu() != null || a.inWater() || b.tick < denNot) return false;
        boolean grave = false, big = false;
        for (Sighting s : b.threats.hostile) {
            double d = s.dist(a.x(), a.y(), a.z());
            if (d > 15 || b.tick - s.seenTick > 80) continue;
            if (Threats.kind(s).explodes()) { if (d < 9) { den = null; return false; } continue; } // rock does not stop that
            if (Threats.ARCHERS.contains(s.type) || Threats.shoots(s)) { if (den != null && b.threats.struck(40) && d > 4) { den = null; denNot = b.tick + 300; return false; } if (s.height < 2.2) continue; } // a hole with one opening is the wrong place to be shot at
            big |= s.height > 2.05 && s.health > 14;
            grave |= !Threats.KNOWN.containsKey(s.type) && s.health > 22;
        }
        if (den == null) {
            if (!big && !grave || b.threats.nearest() < 2.2 || !a.onGround()) return false;
            int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
            double best = 1e9;
            for (int dx = -7; dx <= 7; dx++) for (int dz = -7; dz <= 7; dz++) for (int dy = -1; dy <= 1; dy++) {
                int cx = x + dx, cy = y + dy, cz = z + dz;
                if (!free(cx, cy, cz) || !free(cx, cy + 1, cz) || !solid(cx, cy - 1, cz)) continue;
                for (int f = 2; f < 6; f++) {
                    int ux = Avatar.FACE[f][0], uz = Avatar.FACE[f][2], work = 0; boolean ok = true;
                    for (int k = 1; k <= 2 && ok; k++) {
                        int tx = cx + ux * k, tz = cz + uz * k;
                        ok = soft(tx, cy, tz) && soft(tx, cy + 1, tz) && solid(tx, cy + 2, tz) && solid(tx, cy - 1, tz) && !free(tx + uz, cy, tz + ux) && !free(tx - uz, cy, tz - ux) && !free(tx + uz, cy + 1, tz + ux) && !free(tx - uz, cy + 1, tz - ux);
                        if (!free(tx, cy, tz)) work++; if (!free(tx, cy + 1, tz)) work++;
                    }
                    ok &= !free(cx + ux * 3, cy, cz + uz * 3) && !free(cx + ux * 3, cy + 1, cz + uz * 3);
                    if (!ok) continue;
                    double foe = 99; for (Sighting s : b.threats.hostile) foe = Math.min(foe, Math.hypot(s.x - cx, s.z - cz));
                    double c = Math.hypot(dx, dz) + work * 2.4 + Math.max(0, 6 - foe) * 2.5;
                    if (c < best) { best = c; den = new int[] {cx, cy, cz, ux, uz}; }
                }
            }
            if (den == null || best > 16) { den = null; denNot = b.tick + 60; return false; }
            denSince = b.tick; denUntil = b.tick + 1200; flight.stop();
        }
        if (b.tick > denUntil || !big && !grave && b.threats.nearest() > 12) { den = null; denNot = b.tick + 100; return false; }
        int ix = den[0] + den[3] * 2, iz = den[2] + den[4] * 2, iy = den[1];
        double in = Math.hypot(a.x() - ix - 0.5, a.z() - iz - 0.5);
        Sighting t = null; double td = 99;
        for (Sighting s : b.threats.hostile) { double d = s.dist(a.x(), a.y(), a.z()); if (d < td && b.tick - s.seenTick < 40) { td = d; t = s; } }
        out.urgent = true; out.still();
        if (in > (doing.startsWith("in my hole") ? 0.85 : 0.45) || Math.abs(a.y() - iy) > 0.6) {
            if (b.tick - denSince > 260) { den = null; denNot = b.tick + 400; return false; }
            doing = "into a narrow hole, it is stronger than me out here";
            double along = (a.x() - den[0] - 0.5) * den[3] + (a.z() - den[2] - 0.5) * den[4], off = Math.abs((a.x() - den[0] - 0.5) * den[4]) + Math.abs((a.z() - den[2] - 0.5) * den[3]);
            if (along < -0.6 || off > 0.35 || along > 2.6) {
                Goal g = new Goal.At(den[0], den[1], den[2]);
                if (flight.goal() == null || flight.state != Nav.State.MOVING) { if (flight.state == Nav.State.FAILED && b.tick - denSince > 20) { den = null; denNot = b.tick + 200; flight.stop(); return false; } Nav.Style q = new Nav.Style(); q.flee = true; flight.stop(); flight.go(g, q); }
                flight.tick(out);
                if (Math.hypot(a.x() - den[0] - 0.5, a.z() - den[2] - 0.5) < 1.3) { flight.stop(); out.move(a, den[0] + 0.5 - a.x(), den[2] + 0.5 - a.z()); }
                return true;
            }
            flight.stop();
            for (int k = 1; k <= 2; k++) for (int h = 1; h >= 0; h--) {
                int tx = den[0] + den[3] * k, tz = den[2] + den[4] * k;
                if (!free(tx, iy + h, tz)) {
                    if (td < 2.4 && t != null && a.charge() > 0.9f) return strike(out, t, td);
                    b.hands.mine(out, tx, iy + h, tz);
                    return true;
                }
            }
            out.move(a, ix + 0.5 - a.x(), iz + 0.5 - a.z());
            return true;
        }
        doing = "in my hole, waiting for it to come to me";
        if (t == null) { b.rest(out); return true; }
        out.lookAt(a, t.x, t.y + Math.min(t.height * 0.6, 1.4), t.z);
        Avatar.Cross c = a.cross();
        if (c != null && !c.block() && c.entity() == t.id && a.charge() > 0.93f) out.attackTap = true;
        else if (b.threats.shielded() && Threats.shoots(t) && t.drawing) out.useHold = true;
        else if (td > 4.5 && a.food() < 20 && a.health() < a.maxHealth() - 3 && b.hands.hasFood(false)) b.hands.eat(out, false);
        return true;
    }

    private int[] up; private long upSince, upFoe, upNot;
    /**
     * Strong, but it walks: three blocks straight up, and from there down on its head. It comes back to the foot of it every time and never reaches me.
     * The player's way with the wither skeleton that had killed me five times.
     */
    private boolean tower(Out out) {
        Avatar a = b.me;
        if (!TOWER || a.menu() != null || a.inWater() || b.tick < upNot) { if (up == null) return false; }
        Sighting foe = null; double fd = 99, sum = 0; boolean other = false; int high = 2, n = 0;
        for (Sighting s : b.threats.hostile) {
            double d = s.dist(a.x(), a.y(), a.z());
            if (d > 18 || b.tick - s.seenTick > 100) continue;
            if (!Foes.grounded(s)) { if (d < (Threats.kind(s).explodes() ? 9 : 16) && !(s.y < a.y() - 6)) other = true; continue; }
            n++; sum += Threats.kind(s).dps() * Foes.life(s); high = Math.max(high, Foes.above(s));
            if (d < fd) { fd = d; foe = s; }
        }
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        if (up == null) {
            // worth it only for who is a match for me: a zombie alone is quicker beaten on the ground
            double hit = Math.max(1, b.bag.weapon().empty() ? 1 : b.bag.weapon().attack);
            if ((n > 2 || a.health() <= 10) && b.home != null && b.home.dim().equals(a.dimension())) return false; // a whole crowd, and home is near
            if (foe == null || other || !a.onGround() || sum / hit * 0.35 * Threats.armorFactor(a.armor()) < a.health() * 0.45 || fd < 2.2 + high * (foe.pack ? 2.5 : 1.9) || fd > 15) return false;
            if (b.bag.countBuilding() < high || b.foreign(x, z) || !solid(x, y - 1, z)) return false;
            for (int k = 0; k <= high + 1; k++) if (!free(x, y + k, z)) return false;
            // and nothing beside it that it could stand on
            for (int[] d : Avatar.FACE) if (d[1] == 0) for (int k = 1; k < high; k++) if (b.mem.info(x + d[0], y + k - 1, z + d[2]).height > 0 && b.mem.info(x + d[0], y + k, z + d[2]).height <= 0 && k > 1) return false;
            up = new int[] {x, y, z, high}; upSince = upFoe = b.tick; flight.stop();
            b.event("note", "a " + Names.path(foe.type) + (foe.pack ? " with a backpack" : "") + " is too strong down here: up, and at it from above");
        }
        int top = up[1] + up[3];
        boolean away = Math.hypot(a.x() - up[0] - 0.5, a.z() - up[2] - 0.5) > 1.25;
        if (foe != null) upFoe = b.tick;
        boolean shot = b.threats.struck(30) && (foe == null || other);
        if (away || shot || b.tick - upFoe > 160 || b.tick - upSince > 2400 || b.mem.info(up[0], top - 1, up[2]).height <= 0 && b.tick - upSince > 160) {
            // done, or it does not work here
            up = null; upNot = b.tick + (away || shot ? 400 : 100); return false;
        }
        out.still(); out.urgent = true;
        double mx = up[0] + 0.5 - a.x(), mz = up[2] + 0.5 - a.z();
        if (b.mem.info(up[0], top - 1, up[2]).height <= 0) {
            doing = "up out of its reach";
            out.look = true; out.yaw = a.yaw(); out.pitch = 89;
            if (Math.hypot(mx, mz) > 0.15) { out.move(a, mx, mz); }
            if (!b.bag.holdBuilding()) return true;
            if (a.onGround() && a.pitch() > 75) out.jump = true;
            Avatar.Cross c = a.cross();
            if (!a.onGround() && c != null && c.block() && c.face() == 1 && a.y() > c.y() + 2.0) { out.useTap = true; b.scaffold.add(P.pack(up[0], c.y() + 1, up[2])); }
            return true;
        }
        doing = "at it from above";
        out.sneak = true;
        if (foe != null && fd < 5) {
            // it stands right at the foot of it: over the edge, crouched, or my own blocks are in the way
            double ex = foe.x - up[0] - 0.5, ez = foe.z - up[2] - 0.5, l = Math.max(0.01, Math.hypot(ex, ez)), m = 0.7 / Math.max(Math.abs(ex), Math.abs(ez)) * l; m = Math.min(m, 0.74);
            mx = up[0] + 0.5 + ex / l * m - a.x(); mz = up[2] + 0.5 + ez / l * m - a.z();
        }
        if (Math.hypot(mx, mz) > 0.12) out.move(a, mx, mz);
        if (foe == null) { b.rest(out); return true; }
        ItemView w = b.bag.weapon();
        double reach = Math.sqrt(Math.pow(Math.max(0, Math.hypot(foe.x - a.x(), foe.z - a.z()) - foe.width / 2), 2) + Math.pow(Math.max(0, a.eyeY() - foe.y - foe.height), 2));
        if (reach > 3.4 && a.food() < 20 && a.health() < a.maxHealth() - 2 && b.hands.hasFood(false)) { b.hands.eat(out, false); return true; }
        if (w.slot >= 0 && w.slot < 9 && a.selected() != w.slot) a.select(w.slot);
        out.lookAt(a, foe.x + foe.vx * 2, foe.y + foe.height * 0.92, foe.z + foe.vz * 2);
        Avatar.Cross c = a.cross();
        if (c != null && !c.block() && a.charge() > 0.93f && c.entity() == foe.id) out.attackTap = true;
        return true;
    }
    static boolean TOWER = !Boolean.getBoolean("NOTOWER");
    private boolean lastStand(Out out, Sighting t, double d) {
        Avatar a = b.me;
        Threats.Kind k = Threats.kind(t);
        out.still();
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        if (k.range() < 5 && !k.explodes() && b.bag.countBuilding() >= 3 && a.y() - t.y < 3 && b.mem.info(x, y + 2, z).height <= 0) {
            doing = "cornered: going up out of reach";
            out.look = true; out.yaw = a.yaw(); out.pitch = 88; out.urgent = true;
            if (!b.bag.holdBuilding()) return true;
            if (a.onGround() && a.pitch() > 75) out.jump = true;
            Avatar.Cross c = a.cross();
            if (!a.onGround() && c != null && c.block() && c.face() == 1 && a.y() > c.y() + 2.0) out.useTap = true;
            return true;
        }
        doing = "cornered: fighting " + t.type;
        return strike(out, t, d);
    }

    private boolean fight(Out out) {
        Sighting t = b.threats.target;
        Avatar a = b.me;
        doing = "fighting " + t.type;
        if (a.menu() != null) { a.closeMenu(); return true; }
        double d = t.dist(a.x(), a.y(), a.z());
        // top up first when there is time for it
        if (d > 9 && a.food() < 18 && a.health() < a.maxHealth() - 5 && b.hands.hasFood(false)) { b.hands.eat(out, false); return true; }
        // an empty burner in the bag and a blaze within reach: one tap and it is in there, quicker than any fight
        if (t.type.equals("minecraft:blaze") && burnerSlot() >= 0 && t.dist(a.x(), a.eyeY(), a.z()) < 3.6 && b.tick - tapSince < 40) {
            doing = "catching a blaze";
            out.lookAt(a, t.x + t.vx, t.y + t.height * 0.5, t.z + t.vz); out.urgent = true;
            if (!b.bag.holdSlot(burnerSlot())) return true;
            Avatar.Cross q = a.cross();
            if (q != null && !q.block() && q.entity() == t.id && b.tick > tapAt) { out.useTap = true; tapAt = b.tick + 6; }
            return true;
        }
        if (t.dist(a.x(), a.eyeY(), a.z()) >= 3.6 || b.tick - tapSince > 160) tapSince = b.tick;
        return strike(out, t, d);
    }
    private long tapAt, tapSince;
    /** Ready to hand only: nobody rummages in the bag in the middle of a fight. */
    private int burnerSlot() { for (int k = 0; k < 9; k++) if (b.me.bag().get(k).id.equals("create:empty_blaze_burner")) return k; return -1; }

    /** That way, or a little to the side of it when there is a wall or an edge. */
    private double[] side(double dx, double dz) {
        Avatar a = b.me;
        for (double t : new double[] {0, 0.6, -0.6, 1.1, -1.1, 1.6, -1.6}) {
            double c = Math.cos(t), s = Math.sin(t), x = dx * c - dz * s, z = dx * s + dz * c;
            boolean open = !edgeAhead(x, z);
            for (double r = 0.7; r < 1.6 && open; r += 0.7) { int px = P.floor(a.x() + x * r), pz = P.floor(a.z() + z * r), py = a.footY(); open = b.mem.info(px, py, pz).height <= 0.6 && b.mem.info(px, py + 1, pz).height <= 0 && !b.mem.info(px, py, pz).is(Cells.WATER | Cells.LAVA | Cells.HURT); }
            if (open) return new double[] {x, z};
        }
        return null;
    }
    /** A creeper near me is hissing, or was a moment ago: that comes before any digging. */
    private boolean lit(double r) { for (Sighting s : b.threats.hostile) if (Threats.kind(s).explodes() && b.tick - s.seenTick < 40 && (s.swelling || b.threats.burnt(s) > 0) && s.dist(b.me.x(), b.me.y(), b.me.z()) < r) return true; return false; }
    /** Something keeps making them: with thin armour that place is left alone for a few days. */
    private void cage() {
        if (b.hasTask("catch") || !b.me.dimension().equals("minecraft:overworld")) return;
        // they never stop coming until it is broken: a second with an iron pickaxe, two with a stone one
        if (b.armed() && b.me.health() >= 14 && !b.hasTask("mine") && b.tasks().size() < 14 && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 3) > 0) for (var q : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(q.getIntValue()).is(Cells.SPAWNER)) {
            long p = q.getLongKey(); double d = P.dist(p, b.me.x(), b.me.eyeY(), b.me.z());
            int near = 0; for (Sighting s : b.threats.hostile) if (b.tick - s.seenTick < 60 && s.dist(b.me.x(), b.me.y(), b.me.z()) < 10) near++;
            if (d > (b.me.armor() >= 8 ? 18 : near <= 1 ? 7 : 4.5) || near > (b.me.armor() >= 12 ? 6 : 3) || smashed.getOrDefault(p, 0) >= 3 || b.nearHome(P.x(p), P.z(p))) continue;
            smashed.merge(p, 1, Integer::sum);
            b.event("note", "breaking the spawner at " + P.str(p));
            b.zones.removeIf(z -> !z.water() && Math.hypot(z.x() - P.x(p), z.z() - P.z(p)) < 9 && Math.abs(z.y() - P.y(p)) < 2);
            b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)).within(45), "the cage they come out of");
            return;
        }
        if (b.me.armor() >= 14 || b.threats.hostile.size() < 3) return;
        for (var q : b.mem.notable.long2IntEntrySet()) if (b.mem.cells().info(q.getIntValue()).is(Cells.SPAWNER)) {
            int x = P.x(q.getLongKey()), y = P.y(q.getLongKey()), z = P.z(q.getLongKey());
            if (P.dist(q.getLongKey(), b.me.x(), b.me.y(), b.me.z()) > 16 || b.zoned(x, y, z) || b.nearHome(x, z)) continue;
            for (int[] o : new int[][] {{0, 0}, {8, 0}, {-8, 0}, {0, 8}, {0, -8}}) b.zones.add(new Brain.Zone(x + o[0], y, z + o[1], b.me.dimension(), false, b.me.gameTime() + 1200000));
            b.event("note", "a spawner at " + x + " " + y + " " + z + ", I keep away from there until I wear more");
        }
    }
    private double spotX, spotZ;
    private long spotAt, spotLast, roundUntil, deaf;
    private int blocks;
    private final Map<Long, Integer> smashed = new HashMap<>();
    private long bushAt;
    private long blastAt = -999;
    /** A creeper that will not be outrun any more: face it with the shield up, that takes the whole bang. */
    private boolean blast(Out out) {
        Avatar a = b.me;
        if (!b.threats.shielded() || a.menu() != null || a.eyesInWater()) return false;
        Sighting t = null; double bd = 5.4; int late = 0;
        for (Sighting s : b.threats.hostile) {
            if (!Threats.kind(s).explodes() || b.tick - s.seenTick > 10) continue;
            int f = b.threats.burnt(s);
            double d = s.dist(a.x(), a.y(), a.z());
            if (f < 13 || !s.swelling && b.tick - blastAt > 6 || d >= bd || b.threats.veiled(s)) continue;
            t = s; bd = d; late = f;
        }
        if (t == null) return false;
        // with open ground behind me and time left, running is as good
        if (late < 17 && bd > 4.2 && b.tick - blastAt > 6) return false;
        blastAt = b.tick;
        ItemView w = b.bag.weapon();
        if (w.slot >= 0 && w.slot < 9 && a.selected() != w.slot) a.select(w.slot);
        doing = "shield up against the blast";
        out.still();
        out.lookAt(a, t.x, t.y + t.height * 0.6, t.z);
        out.useHold = true; out.urgent = true;
        double[] q = side((a.x() - t.x) / Math.max(0.1, bd), (a.z() - t.z) / Math.max(0.1, bd));
        if (q != null) out.move(a, q[0], q[1]);
        return true;
    }
    /** The shield is up while an arrow is drawn or in the air, and down the rest of the time: with it up I hardly get anywhere. */
    private boolean guard(Out out) {
        Avatar a = b.me;
        if (!b.tasks().isEmpty() && b.tasks().get(0) instanceof Tasks.Shelter q0 && q0.digging() && b.threats.nearest() > 3) return false; // the hole is better cover than the shield
        if (!b.threats.shielded() || a.menu() != null || a.inWater() && a.eyesInWater()) return false;
        if (b.threats.mode == Threats.Mode.FLEE && b.threats.hide) return false;
        Sighting s = b.threats.archer();
        if (s == null) return false;
        double d = s.dist(a.x(), a.y(), a.z());
        Sighting t = b.threats.target;
        // a charged blow within reach comes first
        if (b.threats.mode == Threats.Mode.FIGHT && t != null && t.dist(a.x(), a.y(), a.z()) < 3.1 && a.charge() > 0.93f) return false;
        ItemView w = b.bag.weapon();
        if (w.slot >= 0 && w.slot < 9 && a.selected() != w.slot) a.select(w.slot); // with food or a bow in the hand the shield would stay down
        doing = "shield up against " + s.type;
        out.lookAt(a, s.x, s.y + s.height * 0.8, s.z);
        out.useHold = true; out.urgent = true;
        if (b.threats.mode == Threats.Mode.FIGHT && d > 2.4 && !edgeAhead(s.x - a.x(), s.z - a.z())) out.move(a, s.x - a.x(), s.z - a.z());
        else if (b.threats.mode == Threats.Mode.FLEE) { double[] q = side((a.x() - s.x) / d, (a.z() - s.z) / d); if (q != null) out.move(a, q[0], q[1]); }
        return true;
    }
    private long rimSince = -999, rimAt = -999, belowAt;
    private int belowId = -1;
    /** It stands at the edge above my hole: from down here I reach its legs and it does not reach me. Jumping up at it only costs health. */
    private boolean rim(Out out) {
        Avatar a = b.me;
        if (b.threats.mode == Threats.Mode.FLEE || !a.onGround() || a.inWater() || a.menu() != null || a.health() <= 6) return false;
        ItemView w = b.bag.weapon();
        if (w.empty() || w.attack < 4) return false;
        for (Sighting s : b.threats.hostile) if (Threats.kind(s).explodes() && b.tick - s.seenTick < 200 && s.dist(a.x(), a.y(), a.z()) < 10) return false; // no standing still under a creeper
        Sighting t = null; double bd = 2.4, high = 0;
        for (Sighting s : b.threats.hostile) {
            Threats.Kind k = Threats.kind(s);
            double up = s.y - a.y(), flat = Math.hypot(s.x - a.x(), s.z - a.z());
            if (k.explodes() || k.range() >= 5 || k.never() || s.heard || b.tick - s.seenTick > 15 || up < 1.85 || up > 3.7 || flat >= bd) continue;
            // the part of it that shows over the edge
            for (double h = 0.2; h < s.height - 0.1; h += 0.2) if (Math.sqrt(flat * flat + Math.pow(s.y + h - a.eyeY(), 2)) < 3.1 && Goal.open(b.mem, a.x(), a.eyeY(), a.z(), s.x, s.y + h, s.z, Integer.MIN_VALUE, 0, 0)) { t = s; bd = flat; high = h; break; }
        }
        if (t == null) return false;
        if (b.tick - rimAt > 100) rimSince = b.tick;
        if (b.tick - rimSince > 400) { if (b.tick - rimSince > 700) rimAt = -999; return false; } // that does not work here
        rimAt = b.tick;
        doing = "hitting the " + Names.path(t.type) + " above me";
        if (w.slot >= 0 && a.selected() != w.slot) b.bag.holdSlot(w.slot);
        b.nav.stop();
        out.lookAt(a, t.x, t.y + high, t.z);
        out.urgent = true;
        Avatar.Cross c = a.cross();
        if (a.charge() > 0.93f && c != null && !c.block() && c.entity() == t.id) out.attackTap = true;
        return true;
    }
    private long wallSince = -999, waitUntil = -999, wallNext;
    private int[] wall;
    /** No shield and an archer some way off: two blocks between us, and hit it when it comes round the corner. */
    private boolean ambush(Out out) {
        Avatar a = b.me;
        if (!AMBUSH || b.threats.shielded()) return false;
        if (b.tick < waitUntil) {
            Sighting n = null; double nd = 99;
            for (Sighting s : b.threats.hostile) { double d = s.dist(a.x(), a.y(), a.z()); if (d < nd && b.tick - s.seenTick < 20) { nd = d; n = s; } }
            if (n != null && (nd < 6.5 || !b.threats.veiled(n) || !Threats.shoots(n))) { waitUntil = -999; return false; }
            doing = "waiting for it behind a block";
            if (wall != null) out.lookAt(a, wall[0] + 0.5, a.eyeY(), wall[2] + 0.5);
            out.urgent = true;
            return true;
        }
        Sighting t = b.threats.target;
        if (wall == null) {
            if (b.threats.mode != Threats.Mode.FIGHT || t == null || !Threats.shoots(t) || t.heard || b.tick < wallNext || !a.onGround() || a.inWater() || b.bag.countBuilding() < 2) return false;
            double dx = t.x - a.x(), dz = t.z - a.z();
            if (Math.hypot(dx, dz) < 8 || b.threats.veiled(t)) return false;
            int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
            int[] c = Math.abs(dx) > Math.abs(dz) ? new int[] {x + (int) Math.signum(dx), y, z} : new int[] {x, y, z + (int) Math.signum(dz)};
            if (b.foreign(c[0], c[2]) || !b.mem.info(c[0], y - 1, c[2]).is(Cells.FULL)) return false;
            wall = c; wallSince = b.tick;
        }
        boolean low = b.mem.info(wall[0], wall[1], wall[2]).height > 0.9, high = b.mem.info(wall[0], wall[1] + 1, wall[2]).height > 0.9;
        if (low && high) { waitUntil = b.tick + 160; wallNext = b.tick + 400; return true; }
        if (b.tick - wallSince > 45 || Math.hypot(wall[0] + 0.5 - a.x(), wall[2] + 0.5 - a.z()) > 2.5) { wall = null; wallNext = b.tick + 300; return false; }
        doing = "a wall against the arrows";
        b.hands.place(out, wall[0], wall[1] + (low ? 1 : 0), wall[2], i -> i.building, false);
        out.urgent = true;
        return true;
    }
    static boolean AMBUSH = Boolean.getBoolean("AMBUSH");
    static boolean FLANK = !Boolean.getBoolean("NOFLANK");
    static double ZAG = Double.parseDouble(System.getProperty("ZAG", "5.5"));
    static boolean ZIG = !Boolean.getBoolean("NOZIG"), COVER = Boolean.getBoolean("COVER"), DIGIN = !Boolean.getBoolean("NODIG");
    static double GAP = Double.parseDouble(System.getProperty("GAP", "13"));
    static double BACK = Double.parseDouble(System.getProperty("BACK", "1.9"));
    private boolean strike(Out out, Sighting t, double d) {
        Avatar a = b.me;
        Threats.Kind k = Threats.kind(t);
        ItemView w = b.bag.weapon();
        if (w.slot >= 0 && a.selected() != w.slot) b.bag.holdSlot(w.slot);
        out.lookAt(a, t.x + t.vx * 2, t.y + t.height * 0.7, t.z + t.vz * 2);
        out.urgent = true;
        double flat = Math.hypot(t.x - a.x(), t.z - a.z());
        boolean ready = a.charge() > 0.93f;
        // it stands below me: to the edge, crouched so that I do not go over it, and down on its head
        if (!k.explodes() && a.onGround() && a.y() - t.y > 1.2 && a.y() - t.y < 3.6 && flat < 3.4) {
            doing = "hitting " + t.type + " from above";
            out.lookAt(a, t.x, t.y + t.height * 0.92, t.z);
            out.sneak = true;
            if (flat > 1.1) out.move(a, t.x - a.x(), t.z - a.z());
            Avatar.Cross q = a.cross();
            if (ready && q != null && !q.block() && q.entity() == t.id) out.attackTap = true;
            if (belowId != t.id) { belowId = t.id; belowAt = b.tick; }
            if (b.tick - belowAt < 160) return true;
        }
        // a creeper lights its fuse within three blocks; my arm reaches a little further than that
        double hit = k.explodes() ? 3.25 : 2.9;
        if (k.explodes() && d < 5 && b.threats.veiled(t)) {
            // it cannot see me and stays calm: hit its legs under the block
            doing = "hitting the creeper under the block";
            out.lookAt(a, t.x, t.y + 0.2, t.z);
            double sx = screenAt == Long.MIN_VALUE ? 99 : P.x(screenAt) + 0.5 - a.x(), sz = screenAt == Long.MIN_VALUE ? 99 : P.z(screenAt) + 0.5 - a.z(), sl = Math.hypot(sx, sz);
            if (sl < 5) {
                // a step and a half from the block is where its legs can be seen and reached
                if (b.tick - t.seenTick > 5) out.lookAt(a, a.x() + sx / sl * (sl + 1), a.y() + 0.2, a.z() + sz / sl * (sl + 1));
                if (sl > 1.75) out.move(a, sx, sz); else if (sl < 1.35) out.move(a, -sx, -sz);
                out.sneak = Math.abs(sl - 1.55) < 0.5;
            } else if (flat > 2.25 && !edgeAhead(t.x - a.x(), t.z - a.z())) out.move(a, t.x - a.x(), t.z - a.z());
            Avatar.Cross q = a.cross();
            if (ready && q != null && !q.block() && q.entity() == t.id) out.attackTap = true;
            return true;
        }
        if (FLANK && k.range() >= 12 && d > 3.4 && b.threats.hostile.stream().filter(Threats::shoots).count() == 2) {
            // archers on two sides: round to where I have them all in front of me
            for (Sighting s : b.threats.hostile) {
                double q = s.dist(a.x(), a.y(), a.z());
                if (s.id == t.id || !Threats.shoots(s) || q > 18 || b.tick - s.seenTick > 100) continue;
                double dot = ((t.x - a.x()) * (s.x - a.x()) + (t.z - a.z()) * (s.z - a.z())) / Math.max(0.1, d * q);
                if (dot > 0.2) continue;
                double mx = a.x() - (t.x + s.x) / 2, mz = a.z() - (t.z + s.z) / 2, l = Math.hypot(mx, mz), ux = (t.x - s.x), uz = (t.z - s.z), ul = Math.max(0.1, Math.hypot(ux, uz));
                // out sideways of the line between them
                double nx = -uz / ul, nz = ux / ul;
                if (nx * mx + nz * mz < 0) { nx = -nx; nz = -nz; }
                double[] w0 = side(nx + ux / ul * 0.6, nz + uz / ul * 0.6);
                if (w0 != null) { out.move(a, w0[0], w0[1]); out.sprint = out.fwd && a.food() > 6; return true; }
            }
        }
        // several, or one: slow ones are fought walking backwards, so that they come into my reach one by one and I not into theirs
        if (!k.explodes() && k.range() < 5 && k.speed() <= 3.5) {
            double mx = 0, mz = 0; int n = 0;
            for (Sighting s : b.threats.hostile) { double q = s.dist(a.x(), a.y(), a.z()); if (q < 7 && b.tick - s.seenTick < 40) { double v = 1 / Math.max(0.6, q * q); mx += (a.x() - s.x) * v; mz += (a.z() - s.z) * v; n++; } }
            double l = Math.hypot(mx, mz);
            if (l > 1e-3 && (!ready && d < 3.7 || d < 2.2 || n > 1 && d < 2.8)) {
                double[] q = side(mx / l, mz / l);
                if (q != null) out.move(a, q[0], q[1]);
            } else if (d > hit && (n < 2 || d > 5) && !edgeAhead(t.x - a.x(), t.z - a.z())) out.move(a, t.x - a.x(), t.z - a.z());
        } else if (ZIG && k.range() >= 12 && d > ZAG && b.threats.busy()) {
            // at the archer, but never in a straight line: the arrow goes where I was going to be
            double dx = (t.x - a.x()) / d, dz = (t.z - a.z()) / d, zig = (b.tick / 9 & 1) == 0 ? 0.9 : -0.9;
            double[] q = side(dx - dz * zig, dz + dx * zig);
            if (q == null) q = side(dx, dz);
            if (q != null) { out.move(a, q[0], q[1]); out.sprint = out.fwd && a.food() > 6; }
            else { flight.go(new Goal.Near(P.floor(t.x), P.floor(t.y + 0.2), P.floor(t.z), 2.2), new Nav.Style()); Out n = new Out(); flight.tick(n); copyMove(n, out, a); }
        } else if (d > hit) {
            // close in, but let slow walkers come to us
            if (d > 4.5 || k.range() > 5 || ready) {
                if (d > 5) {
                    Nav.Style quick = new Nav.Style(); quick.now = true;
                    flight.go(new Goal.Near(P.floor(t.x), P.floor(t.y + 0.2), P.floor(t.z), 2.2), quick);
                    Out n = new Out();
                    Nav.State s = flight.tick(n);
                    if (s == Nav.State.ARRIVED || b.tick % 20 == 0) flight.stop();
                    copyMove(n, out, a);
                    if (flight.path.isEmpty() && !edgeAhead(t.x - a.x(), t.z - a.z())) out.move(a, t.x - a.x(), t.z - a.z());
                } else if (!edgeAhead(t.x - a.x(), t.z - a.z())) out.move(a, t.x - a.x(), t.z - a.z());
            }
        } else if ((k.explodes() || !ready && flat < BACK) && !edgeAhead(a.x() - t.x, a.z() - t.z) && (!ready || flat < (k.explodes() ? 3.02 : 1.0))) {
            out.move(a, a.x() - t.x, a.z() - t.z);
        }
        // I want to get at it and stay on the spot: there is a corner in the way, round it by a proper path
        if (Math.hypot(a.x() - spotX, a.z() - spotZ) > 0.8 || d <= hit || b.tick - spotLast > 20) { spotX = a.x(); spotZ = a.z(); spotAt = b.tick; }
        spotLast = b.tick;
        if (d > hit && b.tick - spotAt > 40) roundUntil = b.tick + 50;
        if (b.tick < roundUntil && d > 2.2) {
            Nav.Style quick = new Nav.Style(); quick.now = true;
            flight.go(new Goal.Near(P.floor(t.x), P.floor(t.y + 0.2), P.floor(t.z), 1.2), quick);
            Out n = new Out();
            Nav.State s = flight.tick(n);
            if (s == Nav.State.FAILED) { flight.stop(); roundUntil = 0; spotAt = b.tick; if (b.tick - deaf > 400) { blocks = 0; } deaf = b.tick; if (++blocks >= 3) { blocks = 0; b.threats.hopeless(t); } }
            else { copyMove(n, out, a); if (d > 3.5) { out.look = n.look; out.yaw = n.yaw; out.pitch = n.pitch; } out.useHold = false; return true; }
        }
        if (a.bumped() && a.onGround()) out.jump = true;
        Avatar.Cross c = a.cross();
        if (ready && c != null && !c.block() && c.entity() == t.id) { out.attackTap = true; bushAt = 0; }
        // a torch, a vine or tall grass between us catches every blow: aim past it, and take it away
        else if (ready && c != null && c.block() && d < 3.4 && Math.hypot(c.x() + 0.5 - a.x(), c.z() + 0.5 - a.z()) < d + 0.3) {
            if (bushAt == 0) bushAt = b.tick;
            long n = b.tick - bushAt;
            if (n > 1) out.lookAt(a, t.x, t.y + t.height * new double[] {0.95, 0.45, 0.15, 0.7}[(int) (n / 3 % 4)], t.z);
            if (b.mem.info(c.x(), c.y(), c.z()).height <= 0 && !b.foreign(c.x(), c.z())) out.attackHold = true;
        } else if (c == null || !c.block()) bushAt = 0;
        boolean shield = a.bag().size() > 40 && a.bag().get(40).kind.equals("shield");
        if (shield && !out.attackTap && a.charge() < 0.8f && d < Math.max(4, Math.min(16, k.range()))) out.useHold = true;
        return true;
    }
    /** Take the walking from a path but keep our own eyes on the target. */
    private static void copyMove(Out from, Out to, Avatar a) {
        to.fwd = from.fwd; to.back = from.back; to.left = from.left; to.right = from.right;
        to.jump = from.jump; to.sneak = from.sneak; to.sprint = from.sprint && from.fwd;
    }

    private long kitSince;
    /** Is there enough at home to make or take a weapon? */
    private boolean kit() {
        Map<String, Integer> m = b.atHand();
        return m.getOrDefault("minecraft:iron_ingot", 0) + m.getOrDefault("minecraft:raw_iron", 0) > 3 || m.getOrDefault("minecraft:diamond", 0) > 2 || m.getOrDefault("minecraft:cobblestone", 0) > 8 || m.keySet().stream().anyMatch(k -> k.endsWith("_sword"));
    }
    private boolean eat(Out out) {
        Avatar a = b.me;
        if (a.food() >= 20) { eating = false; return false; }
        if (a.food() > 6 && !b.tasks().isEmpty() && b.tasks().get(0) instanceof Rise && (a.inWater() || PathSearch.wet(b.mem.info(P.floor(a.x()), P.floor(a.y() - 0.4), P.floor(a.z()))))) { eating = false; return false; } // up and down in the water neither the meal nor the digging gets done
        boolean safe = b.threats.nearest() > (a.food() <= 6 ? 7 : 9) && a.attacker() < 0;
        boolean hurt = a.health() < a.maxHealth() - 4;
        // hurt: right up to a full bar, for with that and some saturation it heals in seconds, and while I walk
        boolean want = a.food() <= b.cfg.eatAt || hurt && a.food() < (a.health() <= 14 ? 20 : 18) || a.health() < a.maxHealth() - 1 && a.food() < 18 && a.saturation() <= 0;
        if (eating && a.usingItem()) want = true;
        if (!want || !safe || a.inWater()) { eating = false; return false; }
        boolean risky = a.food() <= 4;
        if (!b.hands.hasFood(risky)) {
            eating = false;
            if ((a.food() <= 3 && lastNoFood > 0 && b.tick - lastNoFood > 1200 || Farm.Afresh.lost(b)) && !b.hasTask("forage") && !b.hasTask("hunt") && !b.hasTask("start_afresh") && b.tick > afreshAt && Farm.Afresh.may(b)) {
                afreshAt = b.tick + 6000;
                b.push(new Farm.Afresh(b), "starving and nothing to eat anywhere");
                return false;
            }
            boolean dark = !b.nightWork() && a.hasSky() && a.dayTime() > 11500 && a.dayTime() < 23000;
            if (dark || b.hasTask("cook") || b.hasTask("recover_items")) return false;
            // empty hands and a home with iron in the chests: a sword and something to wear first, then the animals
            if (a.food() > 3 && b.plan.on && !b.armed() && b.home != null && b.home.dim().equals(a.dimension()) && Math.hypot(P.x(b.home.pos()) - a.x(), P.z(b.home.pos()) - a.z()) < 260 && kit() && b.tick - kitSince < 9000) return false;
            if (b.armed()) kitSince = b.tick;
            if ((a.food() <= (Tasks.Surface.deep(b) ? 10 : 8) || a.health() <= 9 && a.food() < 18 /* it does not heal by itself like this */) && (lastNoFood == 0 || b.tick - lastNoFood > 2400)) {
                lastNoFood = b.tick;
                b.event("low_food", "I am hungry (" + a.food() + "/20) and have nothing to eat");
                // nothing to eat grows over there: home, where the chests and the field are
                if (a.dimension().equals("minecraft:the_nether") && b.portals.containsKey(a.dimension())) { if (!b.hasTask("travel") || a.health() <= 9) b.push(new Gate.Go(b, "minecraft:overworld").flee(false).within(400), "hurt and nothing to eat: home"); return false; }
                if (!b.hasTask("hunt") && !b.hasTask("forage") && b.hasWork()) b.push(new Work.Forage(b), "nothing else matters until I have eaten");
            }
            return false;
        }
        if (a.menu() != null) return false; // finish at the chest first
        if (!eating) { eating = true; eatUntil = b.tick + 120; }
        if (b.tick > eatUntil) { if (b.tick > eatUntil + 60) eating = false; return false; }
        doing = "eating";
        b.hands.eat(out, risky);
        return true;
    }

    /** Slower worries: home, night, light. Handled by putting a small job on top of the stack. */
    private void upkeep() {
        Avatar a = b.me;
        // in running water deep down for a while and still not out of it: no more swimming against it
        Cells.Info run = b.mem.info(P.floor(a.x()), a.footY(), P.floor(a.z()));
        if (a.inWater() && a.hasSky() && !a.openSky() && Tasks.Surface.deep(b) && !run.prop("level").isEmpty() && !run.prop("level").equals("0")) soak += 1; else if (soak > 0 && b.tick % 3 == 0) soak--;
        if (soak > 45 && soak % 30 == 16 && plugsSet < 4 && b.bag.countBuilding() > 2 && !b.hasTask("rise") && !b.hasTask("place") && b.tasks().stream().noneMatch(t -> t instanceof Tasks.Kelp)) {
            // where does it come from? A block into the spring, and the rest runs dry
            long at = Long.MIN_VALUE; double bd = 7;
            for (int x = -6; x <= 6; x++) for (int y = -2; y <= 6; y++) for (int z = -6; z <= 6; z++) {
                int px = P.floor(a.x()) + x, py = P.floor(a.y()) + y, pz = P.floor(a.z()) + z;
                Cells.Info w = b.mem.info(px, py, pz);
                if (!w.is(Cells.WATER) || !b.mem.known(px, py, pz) || !(w.prop("level").isEmpty() || w.prop("level").equals("0"))) continue;
                boolean feeds = false;
                for (int[] d : Avatar.FACE) { Cells.Info q = b.mem.info(px + d[0], py + d[1], pz + d[2]); feeds |= q.is(Cells.WATER) && !q.prop("level").isEmpty() && !q.prop("level").equals("0"); }
                double d = P.dist(P.pack(px, py, pz), a.x(), a.eyeY(), a.z());
                if (feeds && d < bd && b.avoid.getOrDefault(P.pack(px, py, pz), 0L) <= b.tick) { bd = d; at = P.pack(px, py, pz); }
            }
            if (at != Long.MIN_VALUE) {
                String brick = ""; for (int s = 0; s < 36; s++) if (a.bag().get(s).building && a.bag().get(s).count > 2) brick = a.bag().get(s).id;
                if (!brick.isEmpty()) {
                    plugsSet++; b.avoid.put(at, b.tick + 2400); soak++;
                    b.log("the water comes from " + P.str(at) + ", plugging it");
                    b.push(new Tasks.Place(b, brick, P.x(at), P.y(at), P.z(at), false).within(12), "plugging the spring");
                    return;
                }
            }
        }
        if (soak == 0) plugsSet = 0;
        if (soak > 130 && b.tick > riseAt && !b.hasTask("rise") && b.tasks().stream().noneMatch(t -> t instanceof Tasks.Kelp) && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 5) > 0) {
            soak = 0; riseAt = b.tick + 300;
            b.log("this water is stronger than me: dry stairs up beside it");
            b.nav.stop();
            b.push(new Rise(b).within(240), "out of the current");
            return;
        }
        if (a.menu() != null || b.threats.near()) return;
        if (b.tick > shieldAt && b.bag.count(i -> i.kind.equals("shield")) > 0 && !b.threats.shielded() && a.bag().size() > 40 && a.bag().get(40).empty() && !b.hasTask("wear") && !b.hasTask("polish") && !b.hands.busy() && a.onGround()) {
            shieldAt = b.tick + 1200;
            Task w = Work.wear(b, false);
            if (w != null) { b.push(w, "a shield belongs on the arm"); return; }
        }
        // armour in the bag protects nobody: each piece goes on as soon as it is there
        if (b.tick % 40 == 0 && b.tick > dressAt && a.onGround() && !a.inWater() && !b.hands.busy() && !b.hasTask("wear") && !b.hasTask("polish") && !b.hasTask("craft_step") && !b.hasTask("visit") && !b.hasTask("place") && !b.hasTask("shelter")) {
            Task w = Work.wear(b, a.dimension().equals("minecraft:the_nether"));
            if (w != null) { dressAt = b.tick + 600; b.push(w, "armour belongs on me, not in the bag"); return; }
        }
        if (night()) return;
        if (b.tick % 20 == 0 && Radiation.harmful(b) && !b.hasTask("throw_away") && !b.hasTask("wear")) {
            boolean all = true;
            for (int k = 0; k < 4; k++) all &= a.bag().get(39 - k).id.contains("anti_radiation_") || b.bag.count(Radiation.SUIT.get(k)) > 0;
            b.event("radiation", "something in my bag is radioactive");
            b.push(all ? new Radiation.SuitUp(b) : new Tasks.Toss(b), "this harms me");
            return;
        }
        if (!b.hasWork()) return;
        boolean homeHere = b.home != null && b.home.dim().equals(a.dimension());
        double away = homeHere ? P.dist(b.home.pos(), a.x(), a.y(), a.z()) : 0;
        if (b.cfg.autoHome && homeHere && away > 24 && !b.hasTask("go_home") && (lastHome == 0 || b.tick - lastHome > 6000 || b.tick - homeRun < 200 && b.tick - lastHome > 600)) {
            long clock = a.dayTime();
            // a hole in the ground at night is safer than any walk home
            boolean stay = b.hasTask("shelter") || b.hasTask("sleep") || b.hasTask("perch") || a.hasSky() && clock > 12000 && clock < 23200 && away > 40;
            boolean weak = !stay && a.health() < 7 && !b.hands.hasFood(false) || !stay && a.food() < 5 && !b.hands.hasFood(true) && homeFood();
            // begun, so finished too: they are out of sight, not gone
            weak |= b.tick - homeRun < 200 && a.health() < 13;
            if (weak) {
                lastHome = b.tick;
                b.event("going_home", "low health or food, heading home");
                b.push(new Tasks.GoHome(b), "too weak to go on");
                return;
            }
        }
        // two nearly broken ones are worth one good one
        if (b.tick % 100 == 0 && b.tick > mendAt && a.onGround() && !a.inWater() && a.menu() == null && !b.hands.busy() && b.threats.nearest() > 16 && b.nav.state != Nav.State.MOVING && Set.of("mend", "craft_step", "visit", "place", "wear", "shelter", "sleep", "throw_away").stream().noneMatch(b::hasTask)) {
            String two = Mend.pair(b);
            // with iron to spare the plain ones are simply used up
            if (two != null && (b.thrifty() || two.contains("diamond"))) { mendAt = b.tick + 1200; b.push(new Mend(b, two).within(12), "two worn ones make one"); return; }
            if (two == null && b.bag.free() > 8 && b.nearHome(P.floor(a.x()), P.floor(a.z()))) for (String q : b.thrifty() ? List.of("minecraft:diamond_pickaxe", "minecraft:iron_pickaxe", "minecraft:iron_axe", "minecraft:stone_pickaxe") : List.of("minecraft:diamond_pickaxe")) if (b.chests.worn(q, b.dimension()) >= 2 && !b.errand() && b.bag.count(i -> q.endsWith("_" + i.kind) && !i.cheap() && i.left() > 250) == 0) {
                mendAt = b.tick + 6000; b.push(new Tasks.Withdraw(b, q, 2, null).within(60), "two worn ones out of the chest, to make one"); return;
            }
        }
        // no pickaxe with any life left but the stuff for one in the bag: never dig on by hand
        if (b.tick % 20 == 0 && b.tick > pickAt && a.onGround() && !a.inWater() && b.recipes != null && !b.threats.near() && !b.hasTask("craft_step") && !b.hasTask("smelt_many") && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 5) == 0 && b.bag.count(i -> i.kind.equals("pickaxe")) > 0) {
            int sticks = b.bag.count("minecraft:stick") + 2 * b.bag.count(i -> i.id.endsWith("_planks")) + 8 * b.bag.count(i -> Names.isLog(i.id));
            boolean iron = b.bag.count("minecraft:iron_ingot") >= 3;
            if (sticks >= 2 && (iron || b.bag.count("minecraft:cobblestone") >= 3) && (b.bag.count("minecraft:crafting_table") > 0 || Tasks.station(b, Cells.WORKBENCH, 10) != Long.MIN_VALUE)) {
                pickAt = b.tick + 400;
                b.event("note", "my pickaxes are worn out, making a new one");
                b.push(new Tasks.Collect(b, i -> i.endsWith("crafting_table"), 6, 5), "my table");
                b.push(new Tasks.Craft(b, iron ? "minecraft:iron_pickaxe" : "minecraft:stone_pickaxe", 1, 0).within(60), "the old one is worn out");
                return;
            }
        }
        // done crafting: the table comes along, once, not after every single thing
        if (b.leftTable != Long.MIN_VALUE) {
            double d = P.dist(b.leftTable, a.x(), a.y(), a.z());
            if (d > 40 || b.shut(b.leftTable) || b.mem.known(P.x(b.leftTable), P.y(b.leftTable), P.z(b.leftTable)) && !b.mem.info(P.x(b.leftTable), P.y(b.leftTable), P.z(b.leftTable)).id.endsWith("crafting_table")) b.leftTable = Long.MIN_VALUE;
            else if ((b.tick - b.leftTableAt > 50 || d > 6) && a.onGround() && !a.inWater() && a.menu() == null && !b.threats.near() && b.bag.free() > 0 && !b.hasTask("craft_step") && !b.hasTask("craft") && !b.hasTask("shelter") && !b.hasTask("sleep")) {
                long p = b.leftTable; b.leftTable = Long.MIN_VALUE;
                b.push(new Tasks.Collect(b, i -> i.endsWith("crafting_table"), 6, 5).at_(p), "our table");
                b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)).within(20), "taking the table along");
                return;
            }
        }
        boolean lamp = a.dimension().equals("minecraft:the_nether") && burnerSlot() < 0 && b.bag.count("create:empty_blaze_burner") > 0; // not a minute from now: the blaze is round the corner
        if (b.tick - lastTidy > (lamp ? 100 : 1200) && a.onGround() && !a.inWater() && (lamp || b.nav.state != Nav.State.MOVING) && !b.hands.busy() && b.keptOpen == Long.MIN_VALUE && !b.hasTask("tidy") && !b.hasTask("build") && !b.hasTask("station") && !b.hasTask("place") && !b.hasTask("craft_step") && !b.hasTask("visit")) {
            lastTidy = b.tick;
            if (Work.untidy(b) != null) { b.push(new Work.Tidy(b), "a tidy hotbar"); return; }
        }
        if (homeHere && away < 60 && b.tick - lastSpare > 6000 && (b.hasTask("gather") || b.hasTask("explore")) && !b.hasTask("deposit") && !b.hasTask("withdraw") && !b.hasTask("way_back") && !b.hasTask("shelter") && !b.hasTask("craft_step") && a.openSky() && b.nav.state != Nav.State.MOVING && !b.hands.busy() && b.bag.count("minecraft:iron_pickaxe") + b.bag.count("minecraft:diamond_pickaxe") > 0 && b.chests.hasSpaceNear(b.home.pos(), b.cfg.homeRadius, a.dimension()) && Tasks.Deposit.spare(b).size() > 0) {
            lastSpare = b.tick;
            b.push(new Tasks.Deposit(b, "spare", 0, null).within(120), "one accident must not cost everything");
            return;
        }
        if (b.bag.free() <= 1 && !b.hasTask("move_store") && !b.hasTask("deposit") && !b.hasTask("throw_away") && b.tick - lastToss > 600 && !b.outdoors() && Tasks.Toss.rubble(b).size() >= (b.me.openSky() ? 3 : 1)) { lastToss = b.tick; b.push(new Tasks.Toss(b), "bag is full of rubble"); return; }
        boolean below = a.hasSky() && !a.openSky() && a.dayTime() > 12000 && a.dayTime() < 23000 && !b.nightWork(); // no walk home through the night for that
        // a backpack: once a look into it, and with a full bag what I need not have at hand goes in there, wherever I am
        if (a.hasPack() && a.menu() == null && a.onGround() && !b.threats.busy() && !b.hasTask("deposit") && !b.hasTask("backpack") && b.tick > b.packAt && b.chestOff.getOrDefault(Chests.PACK, 0L) <= b.tick) {
            Chests.Rec pk = b.chests.pack();
            if (pk == null) { b.packAt = b.tick + 200; b.push(new Tasks.LookInPack(b).within(20), "what is in my backpack"); return; }
            if (b.bag.free() <= 1 && pk.free > 0 && !b.errand() && java.util.stream.Stream.of("build", "cannon", "station", "fetch", "withdraw", "haul", "feed").noneMatch(b::hasTask)) { b.packAt = b.tick + 600; b.push(new Tasks.Deposit(b, "junk", 0, Chests.PACK).within(40), "into the backpack with it"); return; }
        }
        if (!below && b.bag.free() <= 1 && !b.hasTask("deposit") && !b.hasTask("throw_away") && (lastBagFull == 0 || b.tick - lastBagFull > 6000)) {
            lastBagFull = b.tick;
            b.event("bag_full", "my bag is full");
            if (!homeHere && Tasks.Surface.deep(b) && b.hasTask("gather") && !b.hasTask("stow") && (b.bag.count("minecraft:chest") > 0 || b.bag.count(i -> Names.isLog(i.id)) >= 2 || b.bag.count(i -> i.id.endsWith("_planks")) >= 8)) { b.push(new Work.Stow(b).here(), "a chest down here saves the way up"); return; }
            if (b.cfg.autoHome && homeHere && b.chests.hasSpaceNear(b.home.pos(), b.cfg.homeRadius, a.dimension())) { b.push(new Tasks.Deposit(b, "junk", 0, null), "bag is full"); return; }
            if (b.cfg.autoHome && homeHere && !b.hasTask("stow")) { b.push(new Work.Stow(b), "home with a full bag"); return; }
        }
        if ((Work.Cook.raw(b) > 3 || Work.Cook.raw(b) > 0 && a.food() < 15) && (lastCook == 0 || b.tick - lastCook > 1200) && !b.hasTask("hunt") && !b.hasTask("cook") && !b.hasTask("forage") && !b.hasTask("food") && !b.hasTask("get") && !b.hasTask("shelter") && !b.hasTask("sleep")
                && (!a.hasSky() || a.dayTime() < 12000 || !a.openSky()) && Work.Cook.can(b)) { lastCook = b.tick; b.push(new Work.Cook(b), "raw meat in the bag"); return; }
        // an animal right here and little to eat in the bag: that saves a long search later
        // deep down with nothing to dig with and nothing to make it from: up the way I came, whatever I was sent for. Bare hands take ten times as long and stone gives nothing
        // the same in the Nether: no search for strange wood there, home through the portal is quicker
        boolean abroad = a.dimension().equals("minecraft:the_nether") && b.portals.containsKey(a.dimension()) && b.home != null && !b.hasTask("travel") && b.bag.count(i -> i.kind.equals("pickaxe") && !i.spent() && i.left() > 4) == 0;
        if (b.tick > emptyAt && (abroad || PlanRun.stranded(b)) && a.onGround() && b.threats.nearest() > 8 && a.menu() == null && !b.hasTask("surface") && !b.hasTask("way_back") && !b.hasTask("recover_items")) {
            boolean stone = b.bag.count(i -> i.id.matches("minecraft:(cobblestone|cobbled_deepslate|blackstone|iron_ingot)")) >= 3;
            int wood = b.bag.count(i -> i.id.endsWith("_planks")) + 4 * b.bag.count(i -> Names.isLog(i.id));
            boolean table = b.bag.count("minecraft:crafting_table") > 0 || wood >= 4 || Tasks.station(b, Cells.WORKBENCH, 12) != Long.MIN_VALUE, sticks = b.bag.count("minecraft:stick") >= 2 || wood >= 6;
            if (!(stone && table && sticks)) {
                emptyAt = b.tick + 1500;
                b.event("note", "no pickaxe and nothing to make one from: up again");
                b.grant(6000);
                if (abroad) b.push(new Gate.Go(b, "minecraft:overworld").flee(false).within(600), "no pickaxe");
                else b.push(new Tasks.Surface(b).within(300), "no pickaxe");
                return;
            }
        }
        // a body of mine right beside the way I am going: that costs a few steps, so whatever I am doing can wait
        if (b.cfg.recoverAfterDeath && b.tick > passAt && a.health() > 8 && a.onGround() && a.menu() == null && b.bag.free() > 2 && b.threats.nearest() > 7
                && Set.of("idle", "recover_items", "shelter", "sleep", "craft_step", "visit", "withdraw", "deposit", "pour", "home_bed", "place").stream().noneMatch(b::hasTask)) {
            passAt = b.tick + 20;
            for (Sighting s : b.vision.sightings.values()) {
                if (!s.type.equals("corpse:corpse") || !s.tame || s.dist(a.x(), a.y(), a.z()) > 9 || Math.abs(s.y - a.y()) > 4 || b.tick < passed.getOrDefault(s.id, 0L)) continue;
                passed.put(s.id, b.tick + 900);
                Brain.Grave g = null;
                for (Brain.Grave q : b.graves) if (q.dim.equals(a.dimension()) && P.dist(q.at, s.x, s.y, s.z) < 12 && (g == null || P.dist(q.at, s.x, s.y, s.z) < P.dist(g.at, s.x, s.y, s.z))) g = q;
                b.event("note", "a body of mine right here, taking my things along");
                b.grant(900);
                b.push((g == null ? new Tasks.Recover(b, P.floor(s.x), P.floor(s.y + 0.2), P.floor(s.z)) : new Tasks.Recover(b, g).beside()).within(90), "my things, right here");
                return;
            }
        }
        // what I died with lies out there: that comes before wheat, ore or any machine, as soon as it is light
        if (b.cfg.recoverAfterDeath && b.tick > bodyAt && !b.graves.isEmpty() && (b.recentDeaths() == 0 || b.armed() && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 20) > 0) && a.health() > 7 && a.food() > 3 && a.onGround() && a.menu() == null && b.bag.free() > 6 && !PlanRun.stranded(b) && (a.dayTime() < 10800 || a.dayTime() > 23200) && b.threats.nearest() > 10
                && Set.of("recover_items", "shelter", "sleep", "build", "craft_step", "visit", "withdraw", "deposit", "start_afresh", "hunt", "cook", "pour", "home_bed", "collect", "place").stream().noneMatch(b::hasTask)) {
            bodyAt = b.tick + 100;
            for (Brain.Grave g : b.byWorth()) {
                double d = P.dist(g.at, a.x(), a.y(), a.z());
                if (!g.worth || !g.dim.equals(a.dimension()) || d > (a.dimension().equals("minecraft:the_nether") ? 40 : 700) || !b.match(g.at) || !b.dares(g) && b.zoned(P.x(g.at), P.y(g.at), P.z(g.at))) continue;
                bodyAt = b.tick + 3000;
                b.later = false;
                b.event("note", "my things lie " + Math.round(d) + " blocks from here, fetching them now");
                b.grant(6000);
                b.push(new Tasks.Recover(b, g).within(400), "my things");
                return;
            }
        }
        // what fell out of a monster or out of the wall and lies right here comes along, whatever I am on the way to
        if (b.tick % 5 == 0 && b.tick > gleanAt && a.onGround() && !b.hands.busy() && b.bag.free() > 0 && a.health() > 5 && Set.of("collect", "shelter", "sleep", "build", "station", "craft_step", "visit", "withdraw", "deposit", "recover_items", "throw_away", "kelp", "wear", "tidy").stream().noneMatch(b::hasTask) && (b.plan.on || !b.hasTask("cannon"))
                && !(b.litterAt != Long.MIN_VALUE && b.tick - b.litterTick < 6000 && P.dist(b.litterAt, a.x(), a.y(), a.z()) < 12)) {
            if (gleaned.size() > 400) gleaned.clear();
            Set<String> ids = new HashSet<>();
            // on an order only what lies at my feet; the rest waits until I have nothing to do
            double reach = b.asked() || b.hasTask("pour") ? 3 : 7;
            for (Sighting s : b.vision.sightings.values()) {
                if (!s.item || b.tick - s.seenTick > 200 || gleaned.contains(s.id) || Math.abs(s.y - a.y()) > 2.5 || s.dist(a.x(), a.y(), a.z()) > reach || !worthALook(s.detail) || b.fromMachine(s)) continue;
                gleaned.add(s.id); ids.add(s.detail);
            }
            if (!ids.isEmpty()) { gleanAt = b.tick + 10; b.push(new Tasks.Collect(b, ids::contains, reach + 0.5, 6).leave(b::fromMachine), "that lies there for the taking"); return; }
        }
        // a village or a ruin on the way: what is in the chests and urns, and hay for bread
        if (b.tick > lootAt && !b.hasTask("loot") && !b.hasTask("shelter") && !b.hasTask("sleep") && !b.hasTask("build") && !b.hasTask("station") && !b.hasTask("craft_step") && !b.hasTask("recover_items") && !b.hasTask("visit") && !b.hasTask("withdraw") && a.onGround() && a.health() > 11 && b.nightWork()) {
            lootAt = b.tick + 60;
            if (!b.errand() && !b.asked() && Loot.near(b, 48, Set.of()) != Long.MIN_VALUE) { lootAt = b.tick + 900; b.grant(3600); b.push(new Loot(b).within(170), "something worth a look"); return; }
        }
        // the field at home stands ripe and I am close by: a minute's work for two days of bread
        if (!b.errand() && b.farm != Long.MIN_VALUE && b.tick > ripeAt && b.farmDim.equals(a.dimension()) && P.dist(b.farm, a.x(), a.y(), a.z()) < 40 && a.openSky() && a.dayTime() < 11000 && a.health() > 10 && b.threats.nearest() > 14 && b.bag.free() > 4
                && Set.of("farm", "recover_items", "shelter", "sleep", "craft_step", "build", "station", "build_module", "visit", "withdraw", "deposit", "pour", "place", "hunt", "gather").stream().noneMatch(b::hasTask)) {
            ripeAt = b.tick + 400;
            int ripe = 0; for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) if (b.mem.info(P.x(b.farm) + x, P.y(b.farm), P.z(b.farm) + z).is(Cells.RIPE)) ripe++;
            if (ripe >= 12 || a.gameTime() - b.reapedAt > 24000) { ripeAt = b.tick + 6000; b.grant(3000); b.push(new Farm.Field(b).within(240), "the wheat is ripe"); return; }
        }
        // iron, coal or a diamond within arm's reach of the way I am going: a person takes that along
        if (!b.errand() && b.tick > orePass && a.onGround() && !a.inWater() && !b.hands.busy() && b.bag.free() > 2 && b.threats.nearest() > 9 && a.health() > 8 && !b.tasks().isEmpty()
                && Set.of("goto", "way_back", "way_down", "withdraw", "deposit", "surface", "explore", "go_home", "hunt", "forage", "fetch", "stow").contains(b.tasks().get(0).name) && !b.hasTask("recover_items") && !b.hasTask("shelter")) {
            orePass = b.tick + 8;
            double[] bd = {4.2}; long[] at = {Long.MIN_VALUE};
            b.scanNear(i -> i.is(Cells.ORE) && (i.id.contains("iron_ore") || i.id.contains("diamond") || i.id.contains("coal_ore")), 5, (p, d) -> {
                double e = P.dist(p, a.x(), a.eyeY() - 0.5, a.z());
                int x = P.x(p), y = P.y(p), z = P.z(p);
                if (e >= bd[0] || b.avoid.getOrDefault(p, 0L) > b.tick || b.shut(p) || y == a.footY() - 1 && x == P.floor(a.x()) && z == P.floor(a.z()) || !b.bag.canHarvest(b.mem.cell(x, y, z)) || !b.worthTaking(b.mem.info(x, y, z).id)) return;
                boolean open = false;
                for (int[] f : Avatar.FACE) { Cells.Info q = b.mem.info(x + f[0], y + f[1], z + f[2]); if (q.is(Cells.WATER | Cells.LAVA)) return; open |= b.mem.known(x + f[0], y + f[1], z + f[2]) && q.height <= 0; }
                if (!open) return;
                bd[0] = e; at[0] = p;
            });
            if (at[0] != Long.MIN_VALUE && b.bag.count(i -> i.kind.equals("pickaxe") && i.left() > 10) > 0) {
                long p = at[0];
                b.avoid.put(p, b.tick + 6000); // one try
                b.push(new Tasks.Collect(b, Names::fromOre, 4, 4).at_(p), "ore on the way");
                b.push(new Tasks.Mine(b, P.x(p), P.y(p), P.z(p)).within(12), "ore on the way");
                return;
            }
        }
        if (b.tick > passing && !b.errand() && !b.hasTask("hunt") && !b.hasTask("forage") && !b.hasTask("shelter") && !b.hasTask("sleep") && !b.hasTask("build") && !b.hasTask("station") && !b.hasTask("craft_step") && !b.hasTask("recover_items") && a.openSky() && (!a.hasSky() || a.dayTime() < 11000) && a.health() > 8) {
            passing = b.tick + 100;
            // sheep right here and no bed yet: three wool are a bed
            if (!b.bedHere() && b.home != null && b.tick > woolAt && Farm.HomeBed.item(b).isEmpty() && b.owned(true).entrySet().stream().noneMatch(e -> e.getKey().endsWith("_bed") || e.getKey().endsWith("_wool") && e.getValue() >= 3)) {
                int sheep = 0;
                for (Sighting s : b.vision.sightings.values()) if (s.type.equals("minecraft:sheep") && !s.baby && !s.named && !s.tame && !b.kept(s) && !s.heard && s.dist(a.x(), a.y(), a.z()) < 24 && !b.foreign(P.floor(s.x), P.floor(s.z))) sheep++;
                if (sheep >= 2) { woolAt = b.tick + 6000; b.grant(1200); b.push(new Tasks.Hunt(b, 3).only(Set.of("sheep"), "minecraft:white_wool", 3).passing().within(40), "wool for a bed"); return; }
            }
            int meals = 0;
            for (int s = 0; s < 36; s++) { ItemView i = a.bag().get(s); if (!i.empty() && i.nutrition > 1 && !i.riskyFood) meals += i.count; }
            if (meals < 12) for (Sighting s : b.vision.sightings.values()) if (s.animal && !s.baby && !s.named && !s.tame && !b.kept(s) && !s.heard && Tasks.Hunt.GAME.contains(Names.path(s.type)) && s.dist(a.x(), a.y(), a.z()) < (meals < 5 ? 26 : 15) && Math.abs(s.y - a.y()) < 5 && !PathSearch.wet(b.mem.info(P.floor(s.x), P.floor(s.y + 0.1), P.floor(s.z))) && !b.foreign(P.floor(s.x), P.floor(s.z)) && !(b.cfg.spareHomeAnimals && b.nearHome(P.floor(s.x), P.floor(s.z)))) {
                passing = b.tick + 300;
                b.grant(900);
                b.push(new Tasks.Hunt(b, 1).passing().within(24), "food on the way");
                return;
            }
        }
        int l = b.mem.light(P.floor(a.x()), a.footY(), P.floor(a.z()));
        if (l >= 0 && l <= 2 && a.onGround() && !b.outdoors() && b.tick - lastTorch > 100 && lampless() && b.bag.count(i -> i.kind.equals("torch")) > 0 && !b.hasTask("torch") && !b.hasTask("shelter")) {
            lastTorch = b.tick;
            lamps.addLast(P.pack(P.floor(a.x()), a.footY(), P.floor(a.z())));
            while (lamps.size() > 200) lamps.removeFirst();
            b.push(new Tasks.Torch(b), "too dark");
        }
    }
    private boolean homeFood() { for (String f : PlanRun.FOOD) if (b.chests.total(f, b.me.dimension()) > 0) return true; return false; }
    private boolean creeper(double r) { for (Sighting s : b.vision.sightings.values()) if (s.hostile && Threats.kind(s).explodes() && s.dist(b.me.x(), b.me.y(), b.me.z()) < r) return true; return false; }
    private long hideAt, afreshAt, woolAt;
    private final ArrayDeque<Long> lamps = new ArrayDeque<>();
    /** Under ground, and no torch of mine or anyone's near: one every eight blocks is plenty. */
    private boolean lampless() {
        Avatar a = b.me;
        int x = P.floor(a.x()), y = a.footY(), z = P.floor(a.z());
        for (long p : lamps) if (P.dist(p, a.x(), a.y(), a.z()) < 8) return false;
        for (int dx = -7; dx <= 7; dx++) for (int dy = -3; dy <= 3; dy++) for (int dz = -7; dz <= 7; dz++) if (b.mem.info(x + dx, y + dy, z + dz).id.endsWith("torch")) return false;
        // a tree or a roof overhang is no cave
        if (!a.hasSky()) return true;
        for (int h = 2; h <= 12; h++) { Cells.Info i = b.mem.info(x, y + h, z); if (i.is(Cells.FULL)) return Names.natural(i.id) && !i.is(Cells.LEAVES | Cells.LOG) && (b.skyPos == Long.MIN_VALUE || P.y(b.skyPos) - y > 3); }
        return false;
    }
    private long lastTidy = -900;
    private final Map<Integer, Long> passed = new HashMap<>();
    private double hazX, hazZ;
    private long hazAt, hazSeen = -100, emptyAt, passAt, ripeAt, lastCook, passing, lootAt, orePass, riseAt;
    private long webAt = Long.MIN_VALUE, webSince;
    private double hangX, hangY, hangZ;
    private long hangAt;
    private int soak, plugsSet;
    private long bodyAt;
    private long bedTime = -9999;
    private boolean night() {
        Avatar a = b.me;
        long t = a.dayTime();
        boolean night = a.hasSky() && t > 12700 && t < 22900;
        if (a.hasSky() && t > 12600 && t < 22900 && !b.armed() && b.outdoors() && !a.inWater() && a.menu() == null && !b.hasTask("shelter") && !b.hasTask("sleep") && !b.hasTask("perch") && !b.hasTask("start_afresh") && b.tick - lastNight > 200) {
            // out here with empty hands the night is only a way to die: under ground or up out of reach, at once
            lastNight = b.tick;
            b.push(new Tasks.Shelter(b), "it is night and I have no weapon");
            return true;
        }
        // dressed and armed, with my own chests round me: what is in them first, that needs no daylight
        if (b.errand() && a.hasSky() && b.armed() && a.armor() >= 10 && a.health() > 10) return false;
        // with a bed at hand the night is over in a moment
        if (a.hasSky() && t > 12560 && t < 22000 && a.dimension().equals("minecraft:overworld") && a.onGround() && !a.inWater() && a.menu() == null && b.threats.nearest() > 9 && b.tick - bedTime > 400 && b.bedNear()
                && Set.of("sleep", "home_bed", "start_afresh", "perch", "recover_items", "cannon", "collect", "craft_step", "place", "visit", "pour").stream().noneMatch(b::hasTask)) {
            bedTime = b.tick;
            boolean carried = b.bag.count(q -> q.id.endsWith("_bed")) > 0;
            Tasks.Sleep s = new Tasks.Sleep(b);
            b.push((carried && !a.openSky() ? s.here() : s).within(140), "it is night, to bed");
            return true;
        }
        if (night && b.nightWork() && b.outdoors() && !b.hasTask("shelter") && !b.hasTask("sleep") && !b.hasTask("wait_for_dawn") && b.tick - lastNight > 900 && b.surfaceJob()) {
            // trees, sand and animals are for the day: ore can be had all night, and nobody disturbs me down there
            lastNight = b.tick;
            if (Tasks.Shelter.canMine(b)) { b.push(new Tasks.Shelter(b), "at night I work under ground"); return true; }
        }
        if (night && b.bareNight() && b.outdoors() && t < 21500 && b.tick - lastNight > 900 && a.onGround() && !a.inWater() && a.menu() == null
                && Set.of("shelter", "sleep", "wait_for_dawn", "start_afresh", "forage", "hunt", "food", "perch", "trek").stream().noneMatch(b::hasTask)) {
            lastNight = b.tick;
            b.push(new Tasks.Shelter(b), "no armour on and it is night: under ground");
            return true;
        }
        if (night && !b.nightWork() && b.outdoors() && !b.hasTask("sleep") && !b.hasTask("shelter") && (lastNight == 0 || b.tick - lastNight > (a.armor() < 8 || b.bag.weapon().empty() ? 200 : 1200))) {
            lastNight = b.tick;
            b.push(b.cfg.night.equals("shelter") || b.tick < b.stayUp || !b.maySleep() ? new Tasks.Shelter(b) : new Tasks.Sleep(b), "it is night");
            return true;
        }
        return false;
    }
}
