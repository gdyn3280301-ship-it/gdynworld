package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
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

/** 物理分离螺栓：右键起爆切断邻近关节并施加双向分离冲量（多级火箭/抛副油箱/空投）。 */
public final class DecouplerBoltScript extends BlockScript {
    @Override public String id() { return "lordera_creation:decoupler_bolt"; }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        boolean fired = state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED);
        if (fired) {
            level.setBlock(pos, state.setValue(BlockStateProperties.POWERED, false), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 1.3F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.decoupler.reset"), true);
            return InteractionResult.SUCCESS;
        }

        level.setBlock(pos, state.setValue(BlockStateProperties.POWERED, true), Block.UPDATE_ALL);
        ServerLevel real = (ServerLevel) BlockPiece.realLevel(sl);
        int severed = 0;

        BlockPiece piece = BlockPiece.of(sl, pos);
        if (piece != null) {
            RigidBody body = piece.body();
            Direction dir = state.hasProperty(BlockStateProperties.FACING) ? state.getValue(BlockStateProperties.FACING) : Direction.UP;
            Vec3 worldAt = piece.world(piece.cell(pos));
            Vec3 axis = piece.direction(dir);

            RigidBody front = ChassisRuntime.findFrontBody(real, body, worldAt, axis, 2.5);
            for (Joints.Joint j : Joints.of(body)) {
                if (!j.active()) continue;
                boolean matchFront = front != null && (j.first() == front || j.second() == front);
                boolean nearBolt = j.at().distanceToSqr(worldAt) <= 6.25;
                if (matchFront || nearBolt) {
                    j.close();
                    severed++;
                }
            }
            if (front != null && front.active()) {
                double impulse = Math.max(18.0, Math.min(body.mass(), front.mass()) * 4.5);
                front.pushAt(worldAt.add(axis.scale(0.5)), axis.scale(impulse));
                body.pushAt(worldAt, axis.scale(-impulse * 0.6));
            }
            real.playSound(null, worldAt.x, worldAt.y, worldAt.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.7F, 1.5F);
            real.sendParticles(ParticleTypes.EXPLOSION, worldAt.x, worldAt.y, worldAt.z, 2, 0.2, 0.2, 0.2, 0.02);
        } else {
            level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.5F, 1.5F);
        }

        sp.displayClientMessage(Component.translatable("message.lordera_creation.decoupler.fired", severed), true);
        return InteractionResult.SUCCESS;
    }
}
