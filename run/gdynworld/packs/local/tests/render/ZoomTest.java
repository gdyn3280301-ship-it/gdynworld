package render;

import com.gaodynasty.gdynworld.api.render.ZoomView;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.function.Consumer;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 镜片里的第二份画面：同一个视野画出来要和主画面一样，主画面自己不能变。 */
public class ZoomTest extends ScriptTest {
    private static volatile double fov;
    private static volatile boolean center, corner;
    private static volatile int drawn;
    private static ZoomView view;

    private static void overlay(RenderGuiEvent.Post event) {
        if (!view.ready()) return;
        drawn++;
        int h = event.getGuiGraphics().guiHeight(), w = event.getGuiGraphics().guiWidth();
        if (center) quad(event, (w - h) / 2F, 0, h);
        else if (corner) quad(event, 4, h - 4 - h * 0.45F, h * 0.45F);
    }

    private static void quad(RenderGuiEvent.Post event, float x, float y, float size) {
        var m = event.getGuiGraphics().pose().last().pose();
        RenderSystem.disableBlend();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, view.texture());
        var b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.addVertex(m, x, y + size, 0).setUv(0, 0);
        b.addVertex(m, x + size, y + size, 0).setUv(1, 0);
        b.addVertex(m, x + size, y, 0).setUv(1, 1);
        b.addVertex(m, x, y, 0).setUv(0, 1);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.enableBlend();
    }

    @Test(sizeX = 64, sizeZ = 64, timeout = 3000)
    @Coroutine
    public void scope(TestSite t) {
        if (t.eye() == null) return;
        new RenderTest().build(t, false);
        var from = t.at(-22, 6, 22);
        var to = t.at(4, 1.5, -2);
        Consumer<RenderGuiEvent.Post> gui = ZoomTest::overlay;
        int[] was = {0};
        fov = 0;
        center = corner = false;
        t.client(() -> {
            was[0] = Minecraft.getInstance().options.fov().get();
            Minecraft.getInstance().options.fov().set(30);
            Minecraft.getInstance().options.fovEffectScale().set(0.0);   // 飞着的时候原版会把视野放宽一成
            view = ZoomView.open("local:test", 1024, () -> fov);
            NeoForge.EVENT_BUS.addListener(RenderGuiEvent.Post.class, gui);
        });
        t.expect("can be used", ZoomView.unavailable() == null);
        sleep(40);
        t.shot("main", from, to);
        t.expect("nothing drawn while closed", drawn).is(0);
        fov = 30;
        sleep(3);
        t.shot("main with the lens working", from, to);
        center = true;
        sleep(3);
        t.shot("lens over the middle", from, to);
        t.expect("drawn", drawn).above(0);
        t.expect("main picture untouched", differs(t, "main", "main with the lens working")).below(0.02);
        t.expect("lens shows the same world", differs(t, "main", "lens over the middle")).below(0.08);
        center = false;
        corner = true;
        fov = 7;
        t.client(() -> Minecraft.getInstance().options.fov().set(70));
        sleep(5);
        t.shot("ten times", from, to);
        t.client(() -> {
            view.close();
            NeoForge.EVENT_BUS.unregister(gui);
            Minecraft.getInstance().options.fov().set(was[0]);
            Minecraft.getInstance().options.fovEffectScale().set(1.0);
        });
        int last = drawn;
        sleep(5);
        t.expect("closed", drawn).is(last);
    }

    /** 每 8×8 一块取平均再比：缩放过的图边缘总有点不同，草叶也在细节上闪。 */
    private static double differs(TestSite t, String a, String b) {
        try {
            var one = javax.imageio.ImageIO.read(t.image(a).toFile());
            var two = javax.imageio.ImageIO.read(t.image(b).toFile());
            int n = 0, all = 0;
            for (int y = 0; y + 8 <= one.getHeight(); y += 8) for (int x = 0; x + 8 <= one.getWidth(); x += 8, all++) {
                int d = 0;
                for (int shift = 0; shift <= 16; shift += 8) {
                    int sum = 0;
                    for (int i = 0; i < 8; i++) for (int j = 0; j < 8; j++) sum += (one.getRGB(x + i, y + j) >> shift & 255) - (two.getRGB(x + i, y + j) >> shift & 255);
                    d = Math.max(d, Math.abs(sum) / 64);
                }
                if (d > 24) n++;
            }
            return n / (double) all;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
