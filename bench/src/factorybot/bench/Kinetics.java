package factorybot.bench;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlockEntity;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;

/** What the moving parts of Create show on screen. Loaded only when Create is there; Eyes hands over the block it looks at. */
final class Kinetics {
    private Kinetics() {}
    static double speed(BlockEntity e) { return e instanceof KineticBlockEntity k ? k.getSpeed() : Double.NaN; }
    static boolean strained(BlockEntity e) { return e instanceof KineticBlockEntity k && k.isOverStressed(); }
    /** What stands in a drain or basin, which is drawn on screen. */
    static int level(BlockEntity e) {
        if (!(e instanceof com.simibubi.create.foundation.blockEntity.SmartBlockEntity s)) return -1;
        var t = s.getBehaviour(com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour.TYPE);
        return t == null ? -1 : t.getPrimaryHandler().getFluidAmount();
    }
    static int busy(BlockEntity e) {
        if (e instanceof MechanicalPressBlockEntity p) return p.getPressingBehaviour().running ? 1 : 0;
        if (e instanceof MechanicalMixerBlockEntity m) return m.running ? 1 : 0;
        if (e instanceof CrushingWheelControllerBlockEntity c) return c.isOccupied() ? 1 : 0;
        if (e instanceof BeltBlockEntity b) {
            BeltBlockEntity c = b.isController() ? b : b.getControllerBE();
            return c == null || c.getInventory() == null ? -1 : c.getInventory().getTransportedItems().isEmpty() ? 0 : 1;
        }
        return -1;
    }
}
