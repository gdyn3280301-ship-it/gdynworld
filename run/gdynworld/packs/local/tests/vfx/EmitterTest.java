package vfx;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Vfx;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 组合特效的粒子发射层：每个起步特效拍一张，显卡算的和处理器算的画面比一比。没开画面时跳过。 */
public class EmitterTest extends ScriptTest {
    @Test(sizeX = 24, sizeZ = 24, timeout = 2000, values = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10})
    @Coroutine
    public void presets(TestSite t, double which) throws java.io.IOException {
        if (t.eye() == null) return;
        t.level().setDayTime(6000);   // 别的测试可能把天调黑了，暗处看不出粒子
        String id = new String[]{"fire", "smoke", "sparks", "magic", "heal", "poison", "snow", "leaves", "energy_trail", "blood", "dust"}[(int) which];
        t.floor(Blocks.SMOOTH_STONE.defaultBlockState());
        t.fill(-4, 0, -4, 4, 5, -4, Blocks.GRAY_CONCRETE.defaultBlockState());
        // 灰贴着地时显卡那边会淡掉插进地里的部分，处理器画法没有这一步，抬高了比
        Vec3 at = t.at(0.5, id.equals("dust") ? 2.2 : 1, 0.5), eye = t.at(0.5, 2.6, 6), see = t.at(0.5, 1.8, 0);
        sleep(25);   // 时间一秒才同步一次
        t.shot("empty", eye, see);
        var h = Vfx.play("gdynworld:" + id, Vfx.args(t.level()).at(at).radius(1).seconds(2).color(0x6C9EF8));
        sleep(id.equals("snow") || id.equals("leaves") ? 60 : id.equals("smoke") || id.equals("poison") ? 40 : id.equals("fire") || id.equals("magic") || id.equals("energy_trail") || id.equals("heal") ? 20 : 1);
        for (int i = 0; i < 60 && EmitterFx.particles() <= 3; i++) sleep(1);   // 血和灰一闪就没，一出来就定住
        t.client(() -> EmitterFx.hold = true);
        t.shot(id, eye, see);
        t.client(() -> EmitterFx.onCpu = true);
        t.shot(id + " cpu", eye, see);
        t.client(() -> EmitterFx.onCpu = EmitterFx.hold = false);
        t.note(id + " particles", EmitterFx.particles() + ", " + EmitterFx.drawMs() + " ms");
        t.expect("particles are out", EmitterFx.particles() > 3);
        double shown = differ(t.image("empty"), t.image(id)), gap = differ(t.image(id), t.image(id + " cpu"));
        t.note("changed pixels, card vs processor", shown + ", " + gap);
        t.expect("visible", shown).above(id.equals("energy_trail") || id.equals("blood") ? 2e-5 : 1e-4);
        t.expect("both ways look alike", gap).below(shown * 0.35 + 1e-4);
        h.stop();
        sleep(140);
        t.expect("gone after stop", EmitterFx.emitters() == 0);
    }

    /** 几百个发射器一起放，整屏粒子不超过上限。 */
    @Test(sizeX = 48, sizeZ = 48, timeout = 2000)
    @Coroutine
    public void budget(TestSite t) {
        if (t.eye() == null) return;
        t.level().setDayTime(6000);   // 别的测试可能把天调黑了，暗处看不出粒子
        for (int x = -10; x < 10; x++) for (int z = -10; z < 10; z += 2) Vfx.play("gdynworld:sparks", Vfx.args(t.level()).at(t.at(x * 2, 1, z * 2)));
        for (int x = -10; x < 10; x++) for (int z = -10; z < 10; z += 4) Vfx.play("gdynworld:poison", Vfx.args(t.level()).at(t.at(x * 2, 1, z * 2)).radius(1).seconds(4));
        sleep(8);
        t.shot("crowd", t.at(0, 14, 30), t.at(0, 0, 0));
        t.note("emitters, particles, ms", EmitterFx.emitters() + ", " + EmitterFx.particles() + ", " + EmitterFx.drawMs());
        t.expect("emitters capped", EmitterFx.emitters() <= 256 && EmitterFx.emitters() > 100);
        t.expect("particles capped", EmitterFx.particles() <= 16384);
        t.client(EmitterFx::clear);
    }

    /** 平均每个像素差多少，0～1。 */
    private static double differ(Path a, Path b) throws java.io.IOException {
        BufferedImage x = ImageIO.read(a.toFile()), y = ImageIO.read(b.toFile());
        double sum = 0;
        for (int i = 0; i < x.getWidth(); i++) for (int j = 0; j < x.getHeight(); j++) {
            int p = x.getRGB(i, j), q = y.getRGB(i, j);
            for (int k = 0; k < 24; k += 8) sum += Math.abs((p >> k & 255) - (q >> k & 255));
        }
        return sum / (3 * 255.0 * x.getWidth() * x.getHeight());
    }
}
