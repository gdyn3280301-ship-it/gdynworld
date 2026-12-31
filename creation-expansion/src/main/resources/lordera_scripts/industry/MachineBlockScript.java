package creation.industry;

import core.kit.SwitchPart;

import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Immediate placement hook, including blocks in moving spaces. */
public abstract class MachineBlockScript extends BlockScript {
    // Reserve the upper terminals and crouch-click for cable removal. Tools pass through.
    protected final SwitchPart control(SwitchPart part) {
        return part.when((player, pos, hit) -> player.getMainHandItem().isEmpty()
                && !player.isShiftKeyDown() && hit.getLocation().y < pos.getY() + 0.80);
    }

    @Before("place")
    public void onPlaced(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) {
            ElectricRuntime.track(sl,pos);
            if (id().equals(ElectricRuntime.BATTERY_ID.toString())) ElectricRuntime.ensureBatteryEnergy(sl,pos);
            if (id().equals(ElectricRuntime.MOTOR_ID.toString())) KineticNetwork.trackSource(sl,pos);
        }
    }
}
