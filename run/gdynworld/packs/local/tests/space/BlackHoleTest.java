package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import demo.BlackHole;
import net.minecraft.world.level.block.Blocks;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 黑洞把地上的方块一块块吸走，合上以后不留东西飘着。 */
public class BlackHoleTest extends ScriptTest {
    @Test(sizeX = 40, sizeZ = 40, timeout = 900)
    @Coroutine
    public void eats(TestSite t) {
        t.fill(-12, 0, -12, 12, 1, 12, Blocks.GRASS_BLOCK.defaultBlockState());
        for (int x = -4; x <= 4; x += 4) for (int y = 2; y < 5; y++) t.set(x, y, -3, Blocks.OAK_LOG.defaultBlockState());
        sleep(10);
        var hole = new BlackHole().open(t.level(), t.at(0, 7, 0));
        double worst = 0;
        var server = t.level().getServer();
        for (int i = 0; i < 26 && !hole.done(); i++) {
            sleep(10);
            for (int k = 0; k < 10; k++) worst = Math.max(worst, server.getTickTimesNanos()[(server.getTickCount() - 1 - k + 100) % 100] / 1e6);
            if (i % 6 == 3) t.shot("hole " + i, t.at(0, 9, 17), t.at(0, 5, 0));
        }
        t.note("worst tick ms", worst);
        t.note("lifted", hole.lifted);
        t.expect("ate many", hole.eaten).above(40);
        sleep(60);
        t.expect("closed", hole.done());
        Bodies.clear(t.level());
    }
}
