package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 放一支火把，客户端那边也要亮。 */
public class LightTest extends ScriptTest {
    @Test(sizeX = 48, sizeZ = 48, timeout = 1200)
    @Coroutine
    public void torch(TestSite t) {
        if (t.eye() == null) return;
        BlockPos at = t.block(2, 0, 2);
        t.shot("wait for the chunks", t.at(-6, 6, -6), t.at(2, 0, 2));   // 区块正在发送时改方块，原版也会漏光照
        sleep(40);
        for (int i = 0; i < 4; i++) {
            BlockPos p = at.offset(i * 5, 0, 0);
            t.level().setBlockAndUpdate(p, Blocks.TORCH.defaultBlockState());
            sleep(30);
            t.note("torch " + i, look(t, p.east()));
        }
        BlockPos p = at.east();
        t.expect("the client sees the torch light", Minecraft.getInstance().submit(() -> Minecraft.getInstance().level.getBrightness(LightLayer.BLOCK, p)).join()).above(10);
    }

    private static String look(TestSite t, BlockPos p) {
        return t.level().getBrightness(LightLayer.BLOCK, p) + " / " + Minecraft.getInstance().submit(() -> {
            var l = Minecraft.getInstance().level;
            var s = SectionPos.of(p);
            return l.getBrightness(LightLayer.BLOCK, p) + " block " + l.getBlockState(p.west()) + " queue empty " + l.isLightUpdateQueueEmpty() + " work " + l.getLightEngine().hasLightWork()
                    + " data " + l.getLightEngine().getDebugData(LightLayer.BLOCK, s).length() + " " + l.getLightEngine().getDebugSectionType(LightLayer.BLOCK, s) + " sky " + l.getBrightness(LightLayer.SKY, p);
        }).join();
    }
}
