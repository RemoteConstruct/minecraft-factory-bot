package factorybot.core;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Plain "key = value" settings file with a comment above every key. */
public final class Config {
    public String linkDir = "factory-bot/bot-link";
    public String routesFile = "factory-bot/item_routes.json";
    public boolean linkCommands = true, watchWhilePlaying = true, runUnfocused = true, protectHome = true, travelDig = true, travelPlace = true,
            barrelRoom = true, myStore = true, autoHome = true, finishPrints = true, spareHomeAnimals = true, useBenches = true, sideOres = true, shutMine = true, nightMine = true, overlay = false, showPath = true, fellWholeTree = true, replantTrees = true, autoRespawn = true, recoverAfterDeath = true, autoGather = true;
    public int homeRadius = 24, eatAt = 14, pathNodes = 60000, viewBlocks = 96, raysPerTick = 260, searchRadius = 160, maxTreeLogs = 40, maxFurnaces = 6, autoResumeSeconds = 0;
    public double visionMillis = 1.2, hearing = 8;
    public String modulesFile = "", planFile = "", planAsk = "wait";
    public int planAskSeconds = 600, stuckSeconds = 45, claudeCalls = 60, claudeTokens = 700;
    public String claudeKeyFile = "", claudeModel = "claude-haiku-5-5";
    /** A newer build that was put in my folder may be taken on any world when the one who put it there asks for it. */ public boolean autoUpdate = true;
    /** The menu stays on the screen when he starts a job with it. */ public boolean menuStays = true;
    /** Bright picture for whoever watches, singleplayer only. */ public boolean fullbright = true;
    /** Use the animals the minimap shows. */ public boolean mapAnimals = true;
    /** With a bed at home: start afresh when starving with nothing to eat anywhere. */ public boolean deathReset = true;
    /** Places chosen by the player, see {@link Places}. */ public int[] homeSpot, oldBase, mineArea, mineDoor, castleSpot; public List<int[]> keepAway = List.of();
    public boolean serverSleep, keepPrinting = true;
    /** Parts of names of things that never leave the bag by themselves. */ public List<String> keepOnMe = List.of("portal_gun");
    boolean stays(ItemView i) { if (!i.empty()) for (String w : keepOnMe) if (i.id.contains(w)) return true; return false; }
    public String night = "work", oreSearch = "ask";

    record Key(String name, String help, java.util.function.Supplier<String> get, java.util.function.Consumer<String> set) {}
    List<Key> keys() {
        List<Key> k = new ArrayList<>();
        k.add(new Key("link_dir", "Folder used to talk to Claude (state.json, commands.jsonl and so on).", () -> linkDir, v -> linkDir = v));
        k.add(new Key("link_commands", "Take orders from commands.jsonl in that folder. false = report only.", () -> "" + linkCommands, v -> linkCommands = bool(v)));
        k.add(new Key("routes_file", "Recipe data for /bot need and /bot craft.", () -> routesFile, v -> routesFile = v));
        k.add(new Key("watch_while_playing", "Remember what you look at while you play yourself. Same rule as the bot: only what is really in view.", () -> "" + watchWhilePlaying, v -> watchWhilePlaying = bool(v)));
        k.add(new Key("run_unfocused", "Keep working when the game window is not in front. Turns off pause-on-lost-focus only while the bot is running.", () -> "" + runUnfocused, v -> runUnfocused = bool(v)));
        k.add(new Key("auto_resume_seconds", "After you touch the mouse or keys the bot pauses. Resume by itself after this many quiet seconds. 0 = wait for /bot resume or the resume key.", () -> "" + autoResumeSeconds, v -> autoResumeSeconds = num(v, 0, 3600)));
        k.add(new Key("home_spot", "Where the base goes: x z. The bot walks there before it settles. Empty = where it likes.", () -> list(homeSpot), v -> homeSpot = Places.nums(v, 2)));
        k.add(new Key("old_base", "A base of yours that may be packed up: x z radius. Everything in its chests, then the machines and empty chests, go to the new home. Only blocks inside this circle. Empty = nothing is taken down.", () -> list(oldBase), v -> { int[] q = Places.nums(v, 3); if (q != null) q[2] = Math.max(4, Math.min(64, q[2])); oldBase = q; }));
        k.add(new Key("mine_area", "Where to dig for ore: x1 z1 x2 z2, two corners. Used when home is within 300 blocks of it. Empty = near home.", () -> list(mineArea), v -> mineArea = Places.area(v)));
        k.add(new Key("mine_door", "Where the first stairs into that area go: x z, inside it. Empty = anywhere in it.", () -> list(mineDoor), v -> mineDoor = Places.nums(v, 2)));
        k.add(new Key("castle_spot", "North west corner of the castle: x y z. Empty = set it with /bot plan castle.", () -> list(castleSpot), v -> castleSpot = Places.nums(v, 3)));
        k.add(new Key("keep_away", "Places to walk round, such as an outpost: x z radius; x z radius", () -> { StringJoiner q = new StringJoiner("; "); for (int[] c : keepAway) q.add(list(c)); return q.toString(); }, v -> keepAway = Places.circles(v)));
        k.add(new Key("home_radius", "Blocks around home that count as home.", () -> "" + homeRadius, v -> homeRadius = num(v, 4, 256)));
        k.add(new Key("protect_home", "Never dig or chop inside the home radius (ripe crops are fine).", () -> "" + protectHome, v -> protectHome = bool(v)));
        k.add(new Key("spare_home_animals", "Never hunt animals inside the home radius.", () -> "" + spareHomeAnimals, v -> spareHomeAnimals = bool(v)));
        k.add(new Key("auto_home", "Go home when weak with no food, and put things away when the bag is full.", () -> "" + autoHome, v -> autoHome = bool(v)));
        k.add(new Key("travel_dig", "May dig through natural ground on the way when walking round is much longer.", () -> "" + travelDig, v -> travelDig = bool(v)));
        k.add(new Key("travel_place", "May place spare blocks to bridge or climb on the way.", () -> "" + travelPlace, v -> travelPlace = bool(v)));
        k.add(new Key("eat_at", "Eat when the food bar is at or below this (0 to 20).", () -> "" + eatAt, v -> eatAt = num(v, 2, 19)));
        k.add(new Key("fell_whole_tree", "Always finish a tree that was started, even past the number asked for.", () -> "" + fellWholeTree, v -> fellWholeTree = bool(v)));
        k.add(new Key("max_tree_logs", "Trees with more logs than this are not finished.", () -> "" + maxTreeLogs, v -> maxTreeLogs = num(v, 4, 400)));
        k.add(new Key("replant_trees", "Put a sapling back where the tree stood when there is one in the bag.", () -> "" + replantTrees, v -> replantTrees = bool(v)));
        k.add(new Key("keep_on_me", "Things that stay on you: never put into a chest or thrown away unless you name them. Names or parts of names with commas between.", () -> String.join(", ", keepOnMe), v -> { List<String> q = new ArrayList<>(); for (String w : v.toLowerCase(Locale.ROOT).split(",")) if (!w.isBlank()) q.add(w.trim().replace(' ', '_')); keepOnMe = q; }));
        k.add(new Key("only_my_storage", "On your orders, take things only from your storage terminal and the chests within 48 blocks of it (and those beside the cannon). false = from any chest it has ever looked into.", () -> "" + myStore, v -> myStore = bool(v)));
        k.add(new Key("finish_prints", "Finish prints by myself: water, filters and whatever else steps.txt says a cannon cannot do.", () -> "" + finishPrints, v -> finishPrints = bool(v)));
        k.add(new Key("keep_printing", "While a time to leave is set (/bot leave in 2h): print one thing after the other from the list, whatever there is enough for.", () -> "" + keepPrinting, v -> keepPrinting = bool(v)));
        k.add(new Key("auto_gather_for_builds", "Get missing building materials by itself instead of stopping.", () -> "" + autoGather, v -> autoGather = bool(v)));
        k.add(new Key("barrel_room", "Build a room of barrels at home and keep everything in there.", () -> "" + barrelRoom, v -> barrelRoom = bool(v)));
        k.add(new Key("max_furnaces", "Furnaces used side by side for big batches.", () -> "" + maxFurnaces, v -> maxFurnaces = num(v, 1, 16)));
        k.add(new Key("modules_file", "Machine modules the bot can build. Empty = modules/modules.json next to the link folder.", () -> modulesFile, v -> modulesFile = v));
        k.add(new Key("plan_file", "The big plan for /bot plan. Empty = plan.json next to the link folder.", () -> planFile, v -> planFile = v));
        k.add(new Key("plan_ask", "When a plan step wants a yes and nobody answers: wait (do other steps first) or go. Dangerous steps always wait.", () -> planAsk, v -> planAsk = one(v, "wait", "go")));
        k.add(new Key("plan_ask_seconds", "How long a plan question stays open.", () -> "" + planAskSeconds, v -> planAskSeconds = num(v, 30, 7200)));
        k.add(new Key("stuck_seconds", "Give up on a job when nothing at all happened for this long, and try another way.", () -> "" + stuckSeconds, v -> stuckSeconds = num(v, 15, 600)));
        k.add(new Key("claude_key_file", "File that holds your own Claude API key. Without the file the bot never contacts the API. Empty = config/factorybot-claude-key.txt. Costs go to that account.", () -> claudeKeyFile, v -> claudeKeyFile = v));
        k.add(new Key("claude_model", "Claude model to ask.", () -> claudeModel, v -> { if (!v.matches("[A-Za-z0-9._\\-]{3,80}")) throw new IllegalArgumentException("not a model name"); claudeModel = v; }));
        k.add(new Key("claude_daily_calls", "Never ask more often than this in one day. 0 = never.", () -> "" + claudeCalls, v -> claudeCalls = num(v, 0, 2000)));
        k.add(new Key("claude_max_tokens", "Limit for the length of one answer.", () -> "" + claudeTokens, v -> claudeTokens = num(v, 200, 8000)));
        k.add(new Key("use_benches", "Also use the stonecutter, the smithing table and the Chipped tables. Switched off by itself for the session after two failures.", () -> "" + useBenches, v -> useBenches = bool(v)));
        k.add(new Key("side_ores", "While digging for one ore, take other useful ores that come into arm's reach too.", () -> "" + sideOres, v -> sideOres = bool(v)));
        k.add(new Key("shut_mine", "Put two blocks in the stairs behind us when digging down, so that no monster follows.", () -> "" + shutMine, v -> shutMine = bool(v)));
        k.add(new Key("server_sleep", "Go to bed at night on a server too. Off, because the night only ends there when enough players sleep.", () -> "" + serverSleep, v -> serverSleep = bool(v)));
        k.add(new Key("night_mine", "With no bed near, dig for ore from inside the night shelter.", () -> "" + nightMine, v -> nightMine = bool(v)));
        k.add(new Key("auto_respawn", "Press respawn after a short pause when the bot dies (never in hardcore).", () -> "" + autoRespawn, v -> autoRespawn = bool(v)));
        k.add(new Key("recover_after_death", "After respawning, go back once for the dropped things.", () -> "" + recoverAfterDeath, v -> recoverAfterDeath = bool(v)));
        k.add(new Key("auto_update", "A newer build of the bot is taken by itself, without /bot update.", () -> "" + autoUpdate, v -> autoUpdate = bool(v)));
        k.add(new Key("menu_stays", "The menu stays open when you start a job with it. Off: it closes.", () -> "" + menuStays, v -> menuStays = bool(v)));
        k.add(new Key("fullbright", "Show caves and nights bright on your screen, in your own worlds only. The bot does not see more. Also /bot bright.", () -> "" + fullbright, v -> fullbright = bool(v)));
        k.add(new Key("map_animals", "Go to animals that the minimap shows as dots.", () -> "" + mapAnimals, v -> mapAnimals = bool(v)));
        k.add(new Key("death_reset", "Starving, nothing to eat and a bed at home: put everything into the chests and die to wake up full. Never on servers or in hardcore.", () -> "" + deathReset, v -> deathReset = bool(v)));
        k.add(new Key("at_night", "What to do outdoors at night: work (keep going and avoid the mobs), sleep (bed, else shelter) or shelter.", () -> night, v -> night = one(v, "sleep", "shelter", "work")));
        k.add(new Key("ore_search", "When no ore is in view: ask (Claude; with no answer it tunnels when already underground, else explores), strip or explore.", () -> oreSearch, v -> oreSearch = one(v, "ask", "strip", "explore")));
        k.add(new Key("search_radius", "When looking for something, never wander further than this from where the job began.", () -> "" + searchRadius, v -> searchRadius = num(v, 24, 2000)));
        k.add(new Key("view_blocks", "How far the bot can make things out. Also limited by your render distance.", () -> "" + viewBlocks, v -> viewBlocks = num(v, 16, 256)));
        k.add(new Key("rays_per_tick", "Sight lines per tick. More = notices things faster.", () -> "" + raysPerTick, v -> raysPerTick = num(v, 20, 4000)));
        k.add(new Key("vision_millis", "Time limit per tick for looking, in milliseconds.", () -> "" + visionMillis, v -> visionMillis = Math.max(0.1, Math.min(10, Double.parseDouble(v)))));
        k.add(new Key("hearing_blocks", "Mobs moving this close are noticed without being seen, with a rough position.", () -> "" + hearing, v -> hearing = Math.max(0, Math.min(16, Double.parseDouble(v)))));
        k.add(new Key("path_nodes", "Limit for one path search.", () -> "" + pathNodes, v -> pathNodes = num(v, 2000, 400000)));
        k.add(new Key("show_path", "Draw the way the bot means to go, what it digs and what it is after (also /bot path).", () -> "" + showPath, v -> showPath = bool(v)));
        k.add(new Key("overlay", "Show the debug overlay (also /bot debug).", () -> "" + overlay, v -> overlay = bool(v)));
        return k;
    }
    private static String list(int[] a) { if (a == null) return ""; StringJoiner s = new StringJoiner(" "); for (int i : a) s.add("" + i); return s.toString(); }
    private static boolean bool(String v) { if (v.equalsIgnoreCase("true")) return true; if (v.equalsIgnoreCase("false")) return false; throw new IllegalArgumentException("true or false"); }
    private static int num(String v, int lo, int hi) { return Math.max(lo, Math.min(hi, Integer.parseInt(v))); }
    private static String one(String v, String... o) { for (String s : o) if (s.equalsIgnoreCase(v)) return s; throw new IllegalArgumentException("one of " + String.join(", ", o)); }

    /** Reads the settings. Bad values keep their default and are listed in the result. */
    public List<String> read(String text) {
        List<String> bad = new ArrayList<>();
        Map<String, Key> m = new HashMap<>();
        for (Key k : keys()) m.put(k.name, k);
        for (String line : text.split("\r?\n")) {
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("#") || l.startsWith("allowed_servers")) continue; // an older setting that is gone
            if (l.matches("night\\s*=.*") && !text.contains("at_night")) { if (l.contains("work")) night = "work"; continue; } // older name of at_night
            int e = l.indexOf('=');
            Key k = e < 0 ? null : m.get(l.substring(0, e).trim());
            if (k == null) { bad.add("unknown line: " + l); continue; }
            try { k.set.accept(l.substring(e + 1).trim()); } catch (RuntimeException x) { bad.add(k.name + ": " + x.getMessage()); }
        }
        return bad;
    }
    public String write() {
        StringBuilder s = new StringBuilder("# Factory Bot settings. Changes load with /bot reload or when the game starts.\n");
        for (Key k : keys()) s.append("\n# ").append(k.help).append('\n').append(k.name).append(" = ").append(k.get.get()).append('\n');
        return s.toString();
    }
    public List<String> load(Path f) throws IOException {
        List<String> bad = Files.exists(f) ? read(Files.readString(f)) : List.of();
        if (bad.isEmpty()) { Files.createDirectories(f.getParent()); Files.writeString(f, write()); }
        return bad;
    }
}
