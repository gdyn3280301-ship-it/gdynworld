package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 航空驾驶座交互脚本（挂载在真方块 {@code lordera_creation:aviation_seat} 上，零动态槽，热重载）。
 */
public final class AviationSeatScript extends BlockScript {
    @Override
    public String id() {
        return "lordera_creation:aviation_seat";
    }

    @Before("use")
    public InteractionResult sit(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        BlockPiece piece = BlockPiece.of(sl, pos);
        if (piece == null) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.aviation.seat_need_body"), true);
            return InteractionResult.SUCCESS;
        }
        BlockPos cell = piece.cell(pos);
        Vec3 worldSeat = piece.world(cell).add(piece.direction(Direction.UP).scale(0.25));
        Vec3 localSeat = piece.body().pose().local(worldSeat);
        boolean ok = BlockPiece.outside(sp, () -> Seats.sit(sp, piece.body(), localSeat));
        if (ok) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.aviation.seat_ok"), true);
        }
        return InteractionResult.SUCCESS;
    }
}
