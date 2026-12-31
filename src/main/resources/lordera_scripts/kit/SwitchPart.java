package core.kit;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.Part;
import com.gaodynasty.gdynworld.api.script.ScriptPart;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import java.util.Objects;

/** Reusable on registered blocks. State belongs to each block, never to the shared script.
 * For script-defined slots call tryUse from BlockScript.onUse. Server thread only. */
@Part("gdynworld:switch")
public final class SwitchPart extends ScriptPart {
    @FunctionalInterface public interface Filter {
        boolean accepts(ServerPlayer player, BlockPos pos, BlockHitResult hit);
    }
    @FunctionalInterface public interface Feedback {
        void changed(ServerLevel level, ServerPlayer player, BlockPos pos, int value);
    }

    private final String property;
    private final int modes;
    private final Feedback feedback;
    private Filter filter = (player, pos, hit) -> player.getMainHandItem().isEmpty();

    private SwitchPart(String property, int modes, Feedback feedback) {
        this.property = Objects.requireNonNull(property);
        this.modes = modes;
        this.feedback = Objects.requireNonNull(feedback);
    }

    public static SwitchPart toggle(String property, Feedback feedback) {
        return new SwitchPart(property, 0, feedback);
    }

    /** Cycle a zero-based integer property. Configure the filter once during construction. */
    public static SwitchPart cycle(String property, int count, Feedback feedback) {
        if (count < 2) throw new IllegalArgumentException("Expected at least two modes");
        return new SwitchPart(property, count, feedback);
    }

    public SwitchPart when(Filter filter) {
        this.filter = Objects.requireNonNull(filter);
        return this;
    }

    @Around("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 BlockHitResult hit, Orig<InteractionResult> next) {
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp
                && tryUse(sl, pos, sp, hit)) return InteractionResult.SUCCESS;
        return next.call();
    }

    public boolean tryUse(ServerLevel level, BlockPos pos, ServerPlayer player, BlockHitResult hit) {
        if (player.isSpectator() || !filter.accepts(player, pos, hit)) return false;
        return advance(level, pos, player);
    }

    /** Programmatic activation after caller authorization. */
    public boolean advance(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (!level.isLoaded(pos)) return false;
        BlockState state = level.getBlockState(pos);
        BlockState next;
        int value;
        if (modes == 0) {
            var flag = States.findBool(state, property);
            if (flag == null) return false;
            next = state.cycle(flag);
            value = next.getValue(flag) ? 1 : 0;
        } else {
            next = States.cycleIntProp(state, property, modes);
            if (next == state) return false;
            value = States.intProp(next, property, -1);
        }
        if (!level.setBlock(pos, next, Block.UPDATE_ALL)) return false;
        feedback.changed(level, player, pos, value);
        return true;
    }
}
