package creation.industry;

import com.gaodynasty.gdynworld.api.script.Before;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** 工业电动机交互脚本：放置自动入网；烧毁后持黄铜扳手右键重绕线圈修复。 */
public final class ElectricMotorScript extends MachineBlockScript {
    private static final ResourceLocation WRENCH_ID = ResourceLocation.parse("lordera_creation:brass_wrench");

    @Override public String id() { return ElectricRuntime.MOTOR_ID.toString(); }

    @Before("use")
    public InteractionResult onUse(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        if (!ElectricRuntime.isMotorBurned(sl, pos)) return InteractionResult.PASS;
        ResourceLocation held = BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem());
        if (WRENCH_ID.equals(held)) {
            if (ElectricRuntime.repairMotor(sl, sp, pos)) return InteractionResult.SUCCESS;
        } else if (player.getMainHandItem().isEmpty()) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.motor_need_wrench"), true);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }
}
