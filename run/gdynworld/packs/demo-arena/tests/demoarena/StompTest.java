package demoarena;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;

import javax.imageio.ImageIO;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 引用了别的包公共文件的着色器，在真客户端里编得过、画得出来。 */
public class StompTest extends ScriptTest {
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void ring(TestSite t) throws Exception {
        if (t.eye() == null) return;
        t.level().setDayTime(18000);
        sleep(30);
        Stomp.ring(t.level(), t.at(0, 0, 0), 6, 200);
        sleep(80);
        t.shot("ring", t.at(0, 12, -6), t.at(0, 0, 0));
        t.level().setDayTime(6000);   // 别让后面的测试在黑夜里拍
        var image = ImageIO.read(t.image("ring").toFile());
        int orange = 0;
        for (int x = 0; x < image.getWidth(); x += 2) {
            for (int y = 0; y < image.getHeight(); y += 2) {
                int c = image.getRGB(x, y), r = c >> 16 & 255, b = c & 255;
                if (r > 120 && r > b * 2) orange++;
            }
        }
        t.expect("ring pixels", orange).above(300);
    }

    /** 包用到的能力列得出来：这个包没用到要留意的。 */
    @Test
    public void audit(TestSite t) {
        var p = t.player(0, 0, 0);
        String said = p.command("lordera packs audit demo-arena");
        t.note("audit", said);
        t.expect("audit answers", said.contains("demo-arena"));
    }
}
