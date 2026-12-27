package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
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
 * <p>
 * 入座推迟到 {@code Aboard.as} 退出后的主线程队列执行，避免船体隐藏世界还原覆盖骑乘坐标；
 * 已入座时按潜行键或再次右键座位均可立即脱离。
 */
public final class AviationSeatScript extends BlockScript {
    @Override
    public String id() {
        return "lordera_creation:aviation_seat";
    }

    @Before("use")
    public InteractionResult sit(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;

        // 已经在座位上：推迟到 Aboard.as 退出后再脱离（避免在 SpaceLevel 里调 stopRiding 导致崩溃！）
        if (Seats.of(sp) != null) {
            ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(sl);
            realLevel.getServer().execute(() -> {
                if (sp.isAlive() && sp.isPassenger()) sp.stopRiding();
            });
            return InteractionResult.SUCCESS;
        }

        BlockPiece piece = BlockPiece.of(sl, pos);
        if (piece == null) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.aviation.seat_need_body"), true);
            return InteractionResult.SUCCESS;
        }

        RigidBody body = piece.body();
        BlockPos cell = piece.cell(pos);
        Vec3 worldSeat = piece.world(cell).add(piece.direction(Direction.UP).scale(0.35));
        Vec3 localSeat = body.pose().local(worldSeat);

        // 推迟到 Aboard.as 的 finally 还原玩家坐标之后再执行入座，彻底避免卡死/脱座异常
        ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(sl);
        realLevel.getServer().execute(() -> {
            if (!sp.isAlive() || !body.active()) return;
            if (Seats.sit(sp, body, localSeat)) {
                sp.displayClientMessage(Component.translatable("message.lordera_creation.aviation.seat_ok"), true);
            }
        });
        return InteractionResult.SUCCESS;
    }
}
