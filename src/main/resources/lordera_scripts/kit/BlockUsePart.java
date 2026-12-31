package core.kit;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.ScriptPart;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Right click on an existing registered block. PASS delegates to the next hook.
 * The registered-block hook supplies no hand. For hand-specific logic use item useOn. */
public final class BlockUsePart extends ScriptPart {
    @FunctionalInterface public interface Action {
        InteractionResult use(BlockState state, ServerLevel level, BlockPos pos, ServerPlayer player, BlockHitResult hit);
    }

    private final Action action;
    public BlockUsePart(Action action) { this.action = Objects.requireNonNull(action); }

    @Around("use")
    public InteractionResult interact(BlockState state, Level level, BlockPos pos, Player player,
                                      BlockHitResult hit, Orig<InteractionResult> next) {
        if (level instanceof ServerLevel server && player instanceof ServerPlayer user && !user.isSpectator()) {
            InteractionResult result = action.use(state, server, pos, user, hit);
            if (result != InteractionResult.PASS) return result;
        }
        return next.call();
    }
}
