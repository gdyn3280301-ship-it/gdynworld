package npc;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.phys.AABB;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 跳过软实体、记住方块烫不烫，结果都得和原版一个个问的一样。 */
public class HardTest extends ScriptTest {
    @Test
    @Coroutine
    public void sameAsAsking(TestSite t) {
        Entity pig = t.spawn(EntityType.PIG, 0, 1, 0), other = t.spawn(EntityType.COW, 1, 1, 0);
        sleep(1);
        t.expect("a cow never blocks", blocks(pig)).is(0);
        Entity boat = t.spawn(EntityType.BOAT, 0, 1, 1), shulker = t.spawn(EntityType.SHULKER, -1, 1, 0);
        // 当刻就量：过一刻船会把旁边的载上，同船的互不挡
        t.expect("boat and shulker block a pig", blocks(pig)).is(asked(pig));
        t.expect("both of them", blocks(pig)).is(2);
        t.expect("a boat is blocked by anything", blocks(boat)).is(asked(boat));
        t.expect("which is more than two", blocks(boat)).above(1);
        boat.discard();
        shulker.setPos(shulker.getX(), shulker.getY() + 40, shulker.getZ());
        sleep(2);
        t.expect("gone again", blocks(pig)).is(0);
    }

    private static int blocks(Entity e) {
        return e.level().getEntityCollisions(e, box(e)).size();
    }

    private static int asked(Entity e) {
        return e.level().getEntities(e, box(e).inflate(1.0E-7), EntitySelector.NO_SPECTATORS.and(e::canCollideWith)).size();
    }

    private static AABB box(Entity e) {
        return e.getBoundingBox().inflate(3);
    }

    @Test
    public void burning(TestSite t) {
        int wrong = 0, hot = 0;
        for (int round = 0; round < 2; round++) for (Block b : BuiltInRegistries.BLOCK) for (BlockState s : b.getStateDefinition().getPossibleStates()) {
            boolean want = s.is(BlockTags.FIRE) || s.is(Blocks.LAVA) || s.is(Blocks.MAGMA_BLOCK) || CampfireBlock.isLitCampfire(s) || s.is(Blocks.LAVA_CAULDRON);
            if (NodeEvaluator.isBurningBlock(s) != want) wrong++;
            if (want) hot++;
        }
        t.expect("wrong", wrong).is(0);
        t.expect("hot states", hot).above(10);
    }
}
