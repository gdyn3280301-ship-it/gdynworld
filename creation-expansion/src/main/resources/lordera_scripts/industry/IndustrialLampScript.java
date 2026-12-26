package creation.industry;

import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class IndustrialLampScript extends BlockScript {
    @Override public String id() { return ElectricRuntime.LAMP_ID.toString(); }
    @Before("place") public void onPlaced(BlockState st, Level l, BlockPos p) { if (l instanceof ServerLevel sl) ElectricRuntime.track(sl, p); }
}
