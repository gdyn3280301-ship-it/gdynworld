package world;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 验证自动清理机器人：清掉落物、无主残骸与地图裂纹，同时保护命名贵重物和存档刚体。 */
public class CleanupTest extends ScriptTest {

    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void sweepsAndProtects(TestSite t) throws Exception {
        // 1) 放普通垃圾掉落物 + 命名贵重掉落物
        ItemEntity junk = new ItemEntity(t.level(), t.at(0, 1, 0).x, t.at(0, 1, 0).y, t.at(0, 1, 0).z, new ItemStack(Items.COBBLESTONE, 4));
        t.level().addFreshEntity(junk);
        ItemStack namedStack = new ItemStack(Items.DIAMOND_SWORD);
        namedStack.set(DataComponents.CUSTOM_NAME, Component.literal("Excalibur"));
        ItemEntity valuable = new ItemEntity(t.level(), t.at(2, 1, 0).x, t.at(2, 1, 0).y, t.at(2, 1, 0).z, namedStack);
        t.level().addFreshEntity(valuable);

        // 2) 放无主临时残骸 + 存档刚体
        RigidBody debris = Bodies.create(this, t.level(), Colliders.box(0.6, 0.6, 0.6))
                .at(t.at(-2, 1.5, 0)).mass(1.0).look(Blocks.COBBLESTONE.defaultBlockState()).spawn();
        RigidBody kept = Bodies.create(this, t.level(), Colliders.box(0.8, 0.8, 0.8))
                .at(t.at(-4, 1.5, 0)).mass(2.0).keep("test:vehicle").look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();

        // 3) 制造地图方块裂纹
        BlockPos stonePos = t.block(0, 0, 2);
        t.set(0, 0, 2, Blocks.STONE.defaultBlockState());
        Damages.add(t.level(), stonePos, 0.5, false);
        t.expect("crack created", Damages.get(t.level(), stonePos)).above(0.4);
        sleep(2);

        // 4) 直接调用内置脚本 core.AutoCleanup.active.sweep(server, true)
        var bot = core.AutoCleanup.active;
        t.expect("AutoCleanup loaded", bot != null);
        var res = bot.sweep(t.level().getServer(), true);
        t.note("sweep", String.valueOf(res));
        sleep(1);

        t.expect("junk removed", !junk.isAlive());
        t.expect("named sword protected", valuable.isAlive());
        t.expect("loose debris removed", !debris.active());
        t.expect("kept vehicle protected", kept.active());
        t.expect("map crack cleared", Damages.get(t.level(), stonePos)).is(0.0);

        valuable.discard();
        kept.close();
    }
}
