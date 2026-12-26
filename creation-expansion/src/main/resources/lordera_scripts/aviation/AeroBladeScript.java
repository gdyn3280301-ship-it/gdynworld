package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 流线翼片迎角调节脚本（挂载在真方块 {@code lordera_creation:aero_blade} 上，零动态槽，热重载）。
 */
public final class AeroBladeScript extends BlockScript {
    public static final double[] PITCH_DEG = {0.0, 15.0, -15.0, 30.0};

    @Override
    public String id() {
        return "lordera_creation:aero_blade";
    }

    @Before("use")
    public InteractionResult cyclePitch(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        IntegerProperty prop = pitchProperty(state);
        if (prop == null) return InteractionResult.PASS;

        int next = (state.getValue(prop) + 1) % 4;
        sl.setBlock(pos, state.setValue(prop, next), Block.UPDATE_ALL);
        Vec3 rp = BlockPiece.real(sl, pos);
        ServerLevel rl = (ServerLevel) BlockPiece.realLevel(sl);
        rl.playSound(null, rp.x, rp.y, rp.z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 1.15F + next * 0.12F);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.aviation.blade_pitch",
                String.format("%+.0f°", PITCH_DEG[next])), true);
        return InteractionResult.SUCCESS;
    }

    public static IntegerProperty pitchProperty(BlockState state) {
        for (Property<?> p : state.getProperties()) {
            if (p instanceof IntegerProperty ip && "pitch".equals(ip.getName())) return ip;
        }
        return null;
    }
}
