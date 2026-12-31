package core.kit;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;

/** StateDefinition already indexes properties by name. */
public final class States {
    private States() {}

    /** Return the input unchanged for missing or incompatible properties. */
    public static BlockState cycleIntProp(BlockState state, String name, int count) {
        IntegerProperty key = findInt(state, name);
        if (key == null || count < 2) return state;
        int current = state.getValue(key);
        if (current < 0 || current >= count || !key.getPossibleValues().contains(0)
                || !key.getPossibleValues().contains(count - 1)) return state;
        return state.setValue(key, (current + 1) % count);
    }

    public static void setLit(ServerLevel level, BlockPos pos, BlockState st, boolean lit) {
        if (st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT) != lit) {
            level.setBlock(pos, st.setValue(BlockStateProperties.LIT, lit), Block.UPDATE_ALL);
        }
    }

    public static IntegerProperty findInt(BlockState st,String name) {
        return st.getBlock().getStateDefinition().getProperty(name) instanceof IntegerProperty p ? p : null;
    }
    public static BooleanProperty findBool(BlockState st,String name) {
        return st.getBlock().getStateDefinition().getProperty(name) instanceof BooleanProperty p ? p : null;
    }
    public static int intProp(BlockState st,String name,int fallback) {
        var p=findInt(st,name);
        return p==null ? fallback : st.getValue(p);
    }
    public static boolean boolProp(BlockState st,String name,boolean fallback) {
        var p=findBool(st,name);
        return p==null ? fallback : st.getValue(p);
    }
}
