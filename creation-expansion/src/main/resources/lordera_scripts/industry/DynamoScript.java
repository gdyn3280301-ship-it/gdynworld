package creation.industry;

import core.kit.States;

import com.gaodynasty.gdynworld.api.script.Before;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** 直流发电机交互脚本：放置自动入网，右键查看当前机械输入与 36V 发电状态。 */
public final class DynamoScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.DYNAMO_ID.toString(); }


    @Before("use")
    public InteractionResult inspect(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);
        boolean lit = States.boolProp(state, "lit", false);
        sp.displayClientMessage(Component.translatable(
                lit ? "message.lordera_creation.elec.dynamo_on" : "message.lordera_creation.elec.dynamo_off"), true);
        return InteractionResult.SUCCESS;
    }
}
