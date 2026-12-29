package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** 停泊锚 / 着陆锁右键一键锁定/释放（贴近其他刚体自动对接焊死，否则停泊锁定在世界）。 */
public final class DockingAnchorScript extends BlockScript {
    @Override
    public String id() {
        return "lordera_creation:docking_anchor";
    }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        boolean nextLock = !(state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED));
        level.setBlock(pos, state.setValue(BlockStateProperties.POWERED, nextLock), Block.UPDATE_ALL);
        level.playSound(null, pos, nextLock ? SoundEvents.ANVIL_LAND : SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 0.5F, nextLock ? 1.4F : 1.1F);

        if (!nextLock) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.anchor.unlocked"), true);
        } else {
            boolean dockedToBody = false;
            BlockPiece piece = BlockPiece.of(sl, pos);
            if (piece != null) {
                Direction dir = state.hasProperty(BlockStateProperties.FACING) ? state.getValue(BlockStateProperties.FACING) : Direction.DOWN;
                Vec3 origin = piece.world(piece.cell(pos));
                Vec3 axis = piece.direction(dir);
                RigidBody target = ChassisRuntime.findFrontBody((ServerLevel) BlockPiece.realLevel(sl), piece.body(), origin, axis, 2.2);
                dockedToBody = target != null;
            }
            sp.displayClientMessage(Component.translatable(dockedToBody
                    ? "message.lordera_creation.anchor.locked_body"
                    : "message.lordera_creation.anchor.locked_world"), true);
        }
        return InteractionResult.SUCCESS;
    }
}
