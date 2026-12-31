package core.kit;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.script.ChunkCensus;
import net.minecraft.world.entity.LivingEntity;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.util.function.Consumer;

/** Block-local center; radius in world blocks. */
public final class Area {
    private Area() {}

    /** Read-only traversal. Do not move, spawn or remove entities inside the visitor. */
    public static int living(ServerLevel level, BlockPos pos, double radius, Predicate<LivingEntity> filter,
                             Consumer<LivingEntity> visit) {
        if (!(BlockPiece.realLevel(level) instanceof ServerLevel world)) return 0;
        return ChunkCensus.visitAround(world, BlockPiece.real(level, pos), radius, filter, visit);
    }

    public static void players(ServerLevel level, BlockPos pos, double radius, Consumer<ServerPlayer> visit) {
        if (!(radius >= 0) || !Double.isFinite(radius)) throw new IllegalArgumentException("Invalid radius");
        if (!(BlockPiece.realLevel(level) instanceof ServerLevel world)) return;
        var center = BlockPiece.real(level, pos);
        for (ServerPlayer player : world.players())
            if (player.position().distanceToSqr(center) <= radius * radius) visit.accept(player);
    }
}
