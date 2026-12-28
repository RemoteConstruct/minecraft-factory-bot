package factorybot.game;

import dev.ftb.mods.ftbchunks.client.FTBChunksClient;
import dev.ftb.mods.ftbchunks.client.map.MapChunk;
import dev.ftb.mods.ftbchunks.client.map.MapDimension;
import dev.ftb.mods.ftbchunks.client.map.MapRegion;
import dev.ftb.mods.ftbchunks.net.RequestChunkChangePacket;
import dev.ftb.mods.ftbchunks.net.RequestMapDataPacket;
import dev.ftb.mods.ftblibrary.math.XZ;
import factorybot.core.Claims;
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * The only class that knows FTB Chunks. Loaded by name when that mod is installed. It sends the two messages the claim
 * map screen sends: one when it opens, one when chunks are painted with the left button. It has no way to unclaim.
 */
public final class FtbClaims implements Claims {
    /** The claim map shows this many chunks to each side. */
    private static final int VIEW = 7;
    private final Minecraft mc = Minecraft.getInstance();
    private final Method send;
    private long asked;

    public FtbClaims() throws ReflectiveOperationException {
        send = Class.forName("dev.architectury.networking.NetworkManager").getMethod("sendToServer", CustomPacketPayload.class);
    }
    private void send(CustomPacketPayload p) { try { send.invoke(null, p); } catch (ReflectiveOperationException e) { throw new IllegalStateException("claim message: " + e, e); } }
    private int[] here() { return new int[] {mc.player.getBlockX() >> 4, mc.player.getBlockZ() >> 4}; }
    @Override public int view() { return VIEW; }
    @Override public void look() {
        int[] h = here();
        asked = System.currentTimeMillis();
        send(new RequestMapDataPacket(h[0] - VIEW, h[1] - VIEW, h[0] + VIEW, h[1] + VIEW));
    }
    @Override public Owner owner(int cx, int cz) {
        int[] h = here();
        if (asked == 0 || System.currentTimeMillis() - asked < 1000 || Math.abs(cx - h[0]) > VIEW || Math.abs(cz - h[1]) > VIEW) return Owner.UNKNOWN;
        return peek(cx, cz);
    }
    private static MapChunk chunk(int cx, int cz) {
        Optional<MapDimension> d = MapDimension.getCurrent();
        MapRegion r = d.isEmpty() ? null : d.get().getRegions().get(XZ.regionFromChunk(cx, cz));
        return r == null ? null : r.getMapChunk(XZ.of(cx & 31, cz & 31));
    }
    @Override public String team(int cx, int cz) {
        MapChunk c = chunk(cx, cz);
        return c == null || c.getTeam().isEmpty() ? "" : c.getTeam().get().getName().getString();
    }
    @Override public Owner peek(int cx, int cz) {
        if (MapDimension.getCurrent().isEmpty()) return Owner.UNKNOWN;
        MapChunk c = chunk(cx, cz);
        if (c == null || c.getTeam().isEmpty()) return Owner.FREE;
        return c.isTeamMember(mc.player) ? Owner.OURS : Owner.OTHER;
    }
    @Override public int[] limit() {
        var g = FTBChunksClient.INSTANCE.getGeneralChunkData();
        return g == null || g.maxClaimChunks() <= 0 ? null : new int[] {g.claimed(), g.maxClaimChunks()};
    }
    @Override public void claim(List<int[]> chunks) {
        Set<XZ> s = new LinkedHashSet<>();
        int[] h = here();
        for (int[] c : chunks) if (Math.abs(c[0] - h[0]) <= VIEW && Math.abs(c[1] - h[1]) <= VIEW) s.add(XZ.of(c[0], c[1]));
        if (!s.isEmpty()) send(new RequestChunkChangePacket(RequestChunkChangePacket.ChunkChangeOp.CLAIM, s, false, Optional.empty()));
    }
}
