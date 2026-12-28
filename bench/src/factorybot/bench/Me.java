package factorybot.bench;

import com.mojang.authlib.GameProfile;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.*;
import net.minecraft.network.protocol.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.state.BlockState;

/** A player without a computer behind it: a real server player that moves by its own legs. */
final class Me {
    private Fake it;
    String title = "";
    Fake player() { return it; }
    ServerLevel level() { return it == null ? null : it.serverLevel(); }

    /** Swallows what would go to a screen. */
    private static final class Nowhere extends Connection {
        Nowhere() { super(PacketFlow.SERVERBOUND); new io.netty.channel.embedded.EmbeddedChannel(this); }
        @Override public void send(Packet<?> p, PacketSendListener l, boolean f) { }
        @Override public void setReadOnly() { }
        @Override public void disconnect(net.minecraft.network.chat.Component c) { Bench.LOG.warn("disconnect: {}", c.getString()); }
        @Override public void disconnect(DisconnectionDetails c) { Bench.LOG.warn("disconnect: {}", c); }
    }
    void join(MinecraftServer s, String name) {
        GameProfile g = new GameProfile(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)), name);
        ClientInformation info = ClientInformation.createDefault();
        it = new Fake(s, s.overworld(), g, info);
        Connection c = new Nowhere();
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(c);
        s.getPlayerList().placeNewPlayer(c, it, new CommonListenerCookie(g, 0, info, false));
        it.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
    }

    final class Fake extends ServerPlayer {
        Fake(MinecraftServer s, ServerLevel l, GameProfile g, ClientInformation i) { super(s, l, g, i); }
        void keys(float side, float ahead, boolean jump) { xxa = side; zza = ahead; setJumping(jump); }
        @Override public void tick() {
            if (isChangingDimension()) hasChangedDimension();
            super.tick();
            serverLevel().getChunkSource().move(this);
            doTick();
        }
        /** For people the numbers come in by post; here the legs are ours. */
        @Override protected void checkFallDamage(double y, boolean ground, BlockState s, BlockPos p) { doCheckFallDamage(0, y, 0, ground); }
        /** Nobody presses the button: stays down until Bench lets it live again. */
        @Override protected void tickDeath() { deathTime++; }
        @Override public OptionalInt openMenu(MenuProvider m, Consumer<RegistryFriendlyByteBuf> w) { if (m != null) title = m.getDisplayName().getString(); return super.openMenu(m, w); }
        /** Out of the world and in again at another place, the way the game does it for everybody who comes back to life. */
        void put(ServerLevel l, net.minecraft.world.phys.Vec3 p, float yaw) {
            stopRiding(); if (isSleeping()) stopSleepInBed(true, true);
            serverLevel().removePlayerImmediately(this, RemovalReason.CHANGED_DIMENSION);
            unsetRemoved(); setServerLevel(l);
            moveTo(p.x, p.y, p.z, yaw, 0); setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            connection.teleport(p.x, p.y, p.z, yaw, 0); connection.resetPosition();
            l.addDuringTeleport(this);
            if (isChangingDimension()) hasChangedDimension();
            updateFluidHeightAndDoFluidPushing(); setSwimming(false); setSprinting(false);
        }
        void live() {
            var t = findRespawnPositionAndUseSpawnBlock(false, net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING);
            dead = false; deathTime = 0; removeAllEffects(); clearFire(); setAirSupply(getMaxAirSupply()); setHealth(getMaxHealth()); setPose(Pose.STANDING); fallDistance = 0; setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            getFoodData().setFoodLevel(20); getFoodData().setSaturation(5); getCombatTracker().recheckStatus();
            put(t.newLevel(), t.pos(), t.yRot());
        }
    }
}
