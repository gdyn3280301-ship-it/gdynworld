package npc;

import com.gaodynasty.gdynworld.api.test.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.HashMap;

/** 状态表共用一份以后，每种方块、每个状态、每个属性改出来的都得是对的那个。 */
public class StateTest extends ScriptTest {
    @Test
    public void everyState(TestSite t) {
        int[] n = {0, 0, 0};
        for (Block b : BuiltInRegistries.BLOCK) for (var s : b.getStateDefinition().getPossibleStates()) check(s, n);
        for (var f : BuiltInRegistries.FLUID) for (var s : f.getStateDefinition().getPossibleStates()) check(s, n);
        t.note("states", n[0]);
        t.note("changes checked", n[1]);
        t.expect("wrong", n[2]).is(0);
        boolean refused = false;
        try {
            Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        t.expect("a property it does not have is refused", refused);
        refused = false;
        try {
            Blocks.HOPPER.defaultBlockState().setValue(BlockStateProperties.FACING_HOPPER, net.minecraft.core.Direction.UP);
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        t.expect("a value it does not allow is refused", refused);
        System.gc();
        var r = Runtime.getRuntime();
        t.note("heap MB", (r.totalMemory() - r.freeMemory()) >> 20);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <S extends StateHolder<?, S>> void check(S s, int[] n) {
        n[0]++;
        for (Property p : s.getProperties()) for (Object v : p.getPossibleValues()) {
            var want = new HashMap<Object, Object>(s.getValues());
            want.put(p, v);
            S got = (S) s.setValue(p, (Comparable) v);
            n[1]++;
            if (!want.equals(new HashMap<Object, Object>(got.getValues())) || s.trySetValue(p, (Comparable) v) != got) n[2]++;
        }
    }
}
