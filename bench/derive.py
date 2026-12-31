# makes the server side twins of the classes that only differ in where the world comes from
import re
S='../bot/src/game/factorybot/game/'; D='src/factorybot/bench/'
e=open(S+'Eyes.java').read().replace('package factorybot.game;','package factorybot.bench;')
e=e.replace('import net.minecraft.client.Minecraft;\n','').replace('import net.minecraft.client.multiplayer.ClientLevel;','import net.minecraft.server.level.ServerLevel;')
e=e.replace('private final Minecraft mc = Minecraft.getInstance();','private final Me mc;').replace('Eyes(Cells cells) { this.cells = cells; }','Eyes(Me mc, Cells cells) { this.mc = mc; this.cells = cells; }')
e=e.replace('ClientLevel l = mc.level;','ServerLevel l = mc.level();').replace('l.getSkyDarken(1f)','dark(l)').replace('mc.level','mc.level()').replace('mc.level()()','mc.level()').replace('mc.player','mc.player()')
e=e.replace('mc.level().getChunkSource().getChunk(x, z, ChunkStatus.FULL, false)','mc.level().getChunkSource().getChunkNow(x, z)').replace('entitiesForRendering()','getAllEntities()').replace('FactoryBot.LOG','Bench.LOG')
e=e.replace('    /** Call at the start of each tick','''    /** How light the sky is drawn: the client's own sum. */
    private static float dark(ServerLevel l) {
        float f = l.getTimeOfDay(1f), g = 1f - (net.minecraft.util.Mth.cos(f * (float) (Math.PI * 2)) * 2f + 0.2f);
        g = 1f - net.minecraft.util.Mth.clamp(g, 0f, 1f);
        g *= 1f - l.getRainLevel(1f) * 5f / 16f; g *= 1f - l.getThunderLevel(1f) * 5f / 16f;
        return g * 0.8f + 0.2f;
    }
    /** Call at the start of each tick''',1)
e=e.replace('    @Override public int blockAt(','    /** For the hands: about the block under the crosshair. */\n    float speed(BlockPos b) { return mc.level().getBlockState(b).getDestroyProgress(mc.player(), mc.level(), b); }\n    String name(BlockPos b) { return mc.level().getBlockState(b).toString(); }\n    boolean air(BlockPos b) { return mc.level().getBlockState(b).isAir(); }\n\n    @Override public int blockAt(',1)
open(D+'Eyes.java','w').write(e)
for f in ('Kinetics','Book','Rebuild','Toms','Packs'): open(D+f+'.java','w').write(open(S+f+'.java').read().replace('package factorybot.game;','package factorybot.bench;').replace('FactoryBot.LOG','Bench.LOG'))
c=open(S+'Chipped.java').read(); i=c.index('    /** The stack has been clicked'); j=c.index('    /** What turns into what')
open(D+'Chipped.java','w').write((c[:i]+c[j:]).replace('package factorybot.game;','package factorybot.bench;').replace('FactoryBot.LOG','Bench.LOG').replace('import net.minecraft.client.gui.screens.Screen;\n',''))
b=open(S+'Body.java').read()
senses=b[b.index('    public double x()'):b.index('    // --- items')]; items=b[b.index('    // --- items'):b.index('    public Cross cross()')]; tools=b[b.index('    private ItemStack stack(int slot)'):b.index('    private static java.lang.reflect.Field progressField')]; harv=b[b.index('    public boolean harvests('):b.index('    // --- screens')]
menu=b[b.index('    public MenuView menu()'):b.index('    public void openInventory()')].replace('mc.screen.getTitle().getString()','me.title')
imp='\n'.join(l for l in b.split('\n') if l.startswith('import') and 'minecraft.client' not in l)
open(D+'Body.java','w').write('package factorybot.bench;\n\n'+imp+'''
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;

/** The fake player's hands and senses. The senses are the text of the real Body; the hands do what the keys do in the client. Made by derive.py. */
final class Body implements Avatar {
    private final Me me; private final Eyes eyes; private final Cells cells;
    Body(Me me, Eyes eyes, Cells cells) { this.me = me; this.eyes = eyes; this.cells = cells; }
    private Me.Fake pl() { return me.player(); }
'''+senses+items+tools+harv+menu+open('hands.txt').read()+'}\n')
c=open(S+'CreateCannon.java').read()
i=c.index('    /** Schematics delivered next to'); j=c.index('    private static Object field('); st=c[c.index('    @Override public Status status()'):c.index('    @Override public void press(')].replace('mc.player.containerMenu','me.player().containerMenu')
top='\n'.join(l for l in c.split('\n') if l.startswith('import') and not any(x in l for x in ('.client','Client','gui','Screen','CatnipServices','AABB','Vec3i','reflect')))
body=c[i:j].replace('if (mc.hasSingleplayerServer()) return null;','if (me != null) return null;')
open(D+'BenchCannon.java','w').write(('package factorybot.bench;\n\n'+top+'''
import com.simibubi.create.Create;
import com.simibubi.create.content.schematics.packet.SchematicSyncPacket;
import com.simibubi.create.content.schematics.table.SchematicTableMenu;
import net.minecraft.world.level.block.Mirror;

/** Create's tables and cannons from the server's side: hands in what the client's screens would send. Made by derive.py. */
public final class BenchCannon implements Cannon {
    private final Config cfg; private final Me me;
    private List<String> names = List.of(); private long listed;
    public BenchCannon(Config cfg, Me me) { this.cfg = cfg; this.me = me; }
'''+body+'''    @Override public boolean upload(String name) {
        if (!(me.player().containerMenu instanceof SchematicTableMenu m)) return false;
        try {
            byte[] d = read(name); var p = me.player(); String f = name + ".nbt"; var r = Create.SCHEMATIC_RECEIVER;
            r.handleNewUpload(p, f, d.length, m.contentHolder.getBlockPos());
            int k = AllConfigs.server().schematics.maxSchematicPacketSize.get();
            for (int i = 0; i < d.length; i += k) r.handleWriteRequest(p, f, Arrays.copyOfRange(d, i, Math.min(d.length, i + k)));
            r.handleFinishedUpload(p, f);
            return true;
        } catch (IOException | RuntimeException e) { FactoryBot.LOG.warn("Schematic table", e); return false; }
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
'''+st+'''    @Override public void press(String option, boolean on) { if (open() != null) new ConfigureSchematicannonPacket(ConfigureSchematicannonPacket.Option.valueOf(option), on).handle(me.player()); }
}
''').replace('FactoryBot.LOG','Bench.LOG'))
