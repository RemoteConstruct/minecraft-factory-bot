package factorybot.bench;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.schematics.cannon.ConfigureSchematicannonPacket;
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity;
import com.simibubi.create.content.schematics.cannon.SchematicannonMenu;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.foundation.utility.CreatePaths;
import com.simibubi.create.infrastructure.config.AllConfigs;
import factorybot.core.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import com.simibubi.create.Create;
import com.simibubi.create.content.schematics.packet.SchematicSyncPacket;
import com.simibubi.create.content.schematics.table.SchematicTableMenu;
import net.minecraft.world.level.block.Mirror;

/** Create's tables and cannons from the server's side: hands in what the client's screens would send. Made by derive.py. */
public final class BenchCannon implements Cannon {
    private final Config cfg; private final Me me;
    private List<String> names = List.of(); private long listed;
    public BenchCannon(Config cfg, Me me) { this.cfg = cfg; this.me = me; }
    /** Schematics delivered next to the link folder. */
    private Path extra() { try { Path p = Path.of(cfg.linkDir).toAbsolutePath().getParent(); return p == null ? null : p.resolve("schematics"); } catch (RuntimeException e) { return null; } }
    private static void list(Path dir, Set<String> to) {
        if (dir == null || !Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.list(dir)) { s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".nbt")).forEach(n -> to.add(n.substring(0, n.length() - 4))); }
        catch (IOException | RuntimeException e) { Bench.LOG.warn("Cannot list {}", dir, e); }
    }
    @Override public List<String> names() {
        if (System.currentTimeMillis() - listed > 5000) {
            listed = System.currentTimeMillis();
            TreeSet<String> n = new TreeSet<>();
            list(CreatePaths.SCHEMATICS_DIR, n);
            list(extra(), n);
            names = List.copyOf(n);
        }
        return names;
    }
    private List<int[]> sites = List.of(); private long sitesAt;
    /** Lines of "site x0 y0 z0 x1 y1 z1" in the same file. */
    @Override public List<int[]> sites() {
        if (System.currentTimeMillis() - sitesAt < 10000) return sites;
        sitesAt = System.currentTimeMillis(); List<int[]> l = new ArrayList<>();
        try { Path f = extra().resolve("spots.txt"); if (Files.isRegularFile(f)) for (String s : Files.readAllLines(f)) { String[] q = s.trim().split("\\s+"); if (q.length == 7 && q[0].equals("site")) { int[] n = new int[6]; for (int i = 0; i < 6; i++) n[i] = Integer.parseInt(q[i + 1]); l.add(n); } } sites = l; }
        catch (IOException | RuntimeException e) { Bench.LOG.warn("spots.txt: {}", e.toString()); }
        return sites;
    }
    @Override public String mode(String file) {
        try { Path f = extra().resolve("spots.txt"); if (Files.isRegularFile(f)) for (String l : Files.readAllLines(f)) { String[] q = l.trim().split("\\s+"); if (q.length == 2 && (q[1].equalsIgnoreCase(file) || (q[1] + ".nbt").equalsIgnoreCase(file))) { if (q[0].equals("clear")) return "REPLACE_EMPTY"; if (q[0].equals("fill")) return "DONT_REPLACE"; } } }
        catch (IOException | RuntimeException e) { Bench.LOG.warn("spots.txt: {}", e.toString()); }
        return "REPLACE_ANY";
    }
    @Override public List<String> order() {
        try { Path f = extra().resolve("order.txt"); if (Files.isRegularFile(f)) return Files.readAllLines(f); } catch (IOException | RuntimeException e) { Bench.LOG.warn("order.txt: {}", e.toString()); }
        return List.of();
    }
    @Override public boolean order(List<String> lines) {
        try { Path f = extra().resolve("order.txt"), t = extra().resolve("order.txt.new"); Files.write(t, lines); Files.move(t, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING); return true; }
        catch (IOException | RuntimeException e) { Bench.LOG.warn("order.txt: {}", e.toString()); return false; }
    }
    /** Lines of "name step..." in steps.txt beside the schematics. */
    @Override public List<String> steps(String name) {
        List<String> r = new ArrayList<>();
        try { Path f = extra().resolve("steps.txt"); if (Files.isRegularFile(f)) for (String l : Files.readAllLines(f)) { String[] q = l.trim().split("\\s+", 2); if (q.length == 2 && !l.startsWith("#") && q[0].equalsIgnoreCase(name)) r.add(q[1].trim()); } }
        catch (IOException | RuntimeException e) { Bench.LOG.warn("steps.txt: {}", e.toString()); }
        return r;
    }
    /** Lines of "name x y z" in spots.txt beside the schematics. */
    @Override public int[] spot(String name) {
        try { Path f = extra().resolve("spots.txt"); if (Files.isRegularFile(f)) for (String l : Files.readAllLines(f)) { String[] q = l.trim().split("\\s+"); if (q.length == 4 && q[0].equalsIgnoreCase(name)) return new int[] {Integer.parseInt(q[1]), Integer.parseInt(q[2]), Integer.parseInt(q[3])}; } }
        catch (IOException | RuntimeException e) { Bench.LOG.warn("spots.txt: {}", e.toString()); }
        return null;
    }
    /** The bot's own folder has another version, delivered after the copy was made. */
    private static boolean newer(Path own, Path f) throws IOException { return own != null && Files.isRegularFile(own) && Files.isRegularFile(f) && Files.getLastModifiedTime(own).compareTo(Files.getLastModifiedTime(f)) > 0 && Files.mismatch(own, f) != -1; }
    @Override public boolean renewed(String name) {
        try { read(name); return Files.isRegularFile(CreatePaths.SCHEMATICS_DIR.resolve(name + ".nbt.new")); } catch (IOException | RuntimeException e) { return false; }
    }
    @Override public byte[] read(String name) throws IOException {
        if (name.contains("/") || name.contains("\\") || name.contains("..")) throw new IOException("bad name");
        Path f = CreatePaths.SCHEMATICS_DIR.resolve(name + ".nbt");
        // machine files belong to the bot: a newer one replaces the copy made earlier
        Path own = extra() == null ? null : extra().resolve(name + ".nbt");
        if (newer(own, f)) {
            // the copy goes aside, so that nothing somebody changed in it is lost
            if (!name.startsWith("mod_")) Files.copy(f, f.resolveSibling(name + ".nbt.old"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(own, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(f.resolveSibling(name + ".nbt.new"), "not yet written onto a schematic");
        }
        if (!Files.isRegularFile(f)) {
            // only in the bot's own folder: put a copy where Create looks. Never overwrites anything
            Path e = extra() == null ? null : extra().resolve(name + ".nbt");
            if (e == null || !Files.isRegularFile(e)) throw new IOException("file not found");
            Files.createDirectories(f.getParent());
            Files.copy(e, f);
        }
        if (Files.size(f) > 16 << 20) throw new IOException("the file is over 16 MB");
        return Files.readAllBytes(f);
    }
    @Override public String tooBig(long bytes) {
        if (me != null) return null; // Create does not limit your own world
        int kb = 256;
        try { kb = AllConfigs.server().schematics.maxTotalSchematicSize.get(); } catch (RuntimeException e) { /* the usual limit */ }
        return bytes > kb * 1000L ? "the file is " + bytes / 1000 + " KB and this server takes at most " + kb + " KB" : null;
    }
    @Override public Map<String, Integer> cost(String state) {
        try {
            var s = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), state, false).blockState();
            ItemRequirement r = ItemRequirement.of(s, null);
            if (r.isInvalid() || r.isEmpty()) return Map.of();
            Map<String, Integer> m = new HashMap<>();
            for (ItemRequirement.StackRequirement q : r.getRequiredItems())
                if (q.usage == ItemRequirement.ItemUseType.CONSUME) m.merge(BuiltInRegistries.ITEM.getKey(q.stack.getItem()).toString(), q.stack.getCount(), Integer::sum);
            return m;
        } catch (Exception | LinkageError e) { return null; }
    }

    @Override public boolean upload(String name) {
        if (!(me.player().containerMenu instanceof SchematicTableMenu m)) return false;
        try {
            byte[] d = read(name); var p = me.player(); String f = name + ".nbt"; var r = Create.SCHEMATIC_RECEIVER;
            r.handleNewUpload(p, f, d.length, m.contentHolder.getBlockPos());
            int k = AllConfigs.server().schematics.maxSchematicPacketSize.get();
            for (int i = 0; i < d.length; i += k) r.handleWriteRequest(p, f, Arrays.copyOfRange(d, i, Math.min(d.length, i + k)));
            r.handleFinishedUpload(p, f);
            return true;
        } catch (IOException | RuntimeException e) { Bench.LOG.warn("Schematic table", e); return false; }
    }
    @Override public int position(String name, int x, int y, int z, int turns) {
        ItemStack held = me.player().getMainHandItem();
        if (held.get(AllDataComponents.SCHEMATIC_FILE) == null) return 0;
        var dim = held.get(AllDataComponents.SCHEMATIC_BOUNDS);
        if (dim == null) { com.simibubi.create.content.schematics.SchematicItem.writeSize(me.level(), held); dim = held.get(AllDataComponents.SCHEMATIC_BOUNDS); if (dim == null) return -1; }
        int[] a = Schem.anchor(dim.getX(), dim.getZ(), x, y, z, turns);
        BlockPos want = new BlockPos(a[0], a[1], a[2]);
        if (want.equals(held.get(AllDataComponents.SCHEMATIC_ANCHOR)) && Boolean.TRUE.equals(held.get(AllDataComponents.SCHEMATIC_DEPLOYED)) && held.getOrDefault(AllDataComponents.SCHEMATIC_ROTATION, Rotation.NONE).ordinal() == turns) return 1;
        new SchematicSyncPacket(me.player().getInventory().selected, true, want, Rotation.values()[turns], Mirror.NONE).handle(me.player());
        return 0;
    }
    private SchematicannonBlockEntity open() { return me.player() != null && me.player().containerMenu instanceof SchematicannonMenu m ? m.contentHolder : null; }
    @Override public Status status() {
        SchematicannonBlockEntity c = open();
        if (c == null) return null;
        ItemStack miss = c.missingItem == null ? ItemStack.EMPTY : c.missingItem;
        return new Status(c.state.name(), c.statusMsg == null ? "" : c.statusMsg, c.blocksPlaced, c.blocksToPlace, miss.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(miss.getItem()).toString(), miss.getCount(), c.hasCreativeCrate ? 9999 : c.remainingFuel);
    }
    @Override public Print print() {
        SchematicannonBlockEntity c = open();
        ItemStack s = c == null ? ItemStack.EMPTY : me.player().containerMenu.slots.get(0).getItem();
        String f = s.get(AllDataComponents.SCHEMATIC_FILE); BlockPos a = s.get(AllDataComponents.SCHEMATIC_ANCHOR);
        if (f == null) return null;
        boolean flat = s.getOrDefault(AllDataComponents.SCHEMATIC_MIRROR, Mirror.NONE) == Mirror.NONE;
        return new Print(f.endsWith(".nbt") ? f.substring(0, f.length() - 4) : f, a == null ? new int[3] : new int[] {a.getX(), a.getY(), a.getZ()}, s.getOrDefault(AllDataComponents.SCHEMATIC_ROTATION, Rotation.NONE).ordinal(), a != null && flat && Boolean.TRUE.equals(s.get(AllDataComponents.SCHEMATIC_DEPLOYED)));
    }
    @Override public void press(String option, boolean on) { if (open() != null) new ConfigureSchematicannonPacket(ConfigureSchematicannonPacket.Option.valueOf(option), on).handle(me.player()); }
}
