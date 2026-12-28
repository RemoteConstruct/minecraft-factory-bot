package factorybot.game;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/** Full brightness for whoever watches: night vision that only this screen knows about. Your own worlds only. The bot gets nothing out of it. */
final class Bright {
    private MobEffectInstance mine;
    private LocalPlayer on;
    void tick(Minecraft mc, boolean want) {
        LocalPlayer p = mc.player;
        if (p == null) { mine = null; on = null; return; }
        want &= mc.hasSingleplayerServer();
        if (on != p) { mine = null; on = p; }
        MobEffectInstance now = p.getEffect(MobEffects.NIGHT_VISION);
        if (want && now == null) { mine = new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, true, false, false); p.addEffect(mine); }
        else if (!want && mine != null) { if (now == mine) p.removeEffect(MobEffects.NIGHT_VISION); mine = null; }
    }
}
