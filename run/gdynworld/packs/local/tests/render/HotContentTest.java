package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.reload.HotSprites;
import com.gaodynasty.gdynworld.internal.client.reload.QuietReload;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 游戏开着加、改脚本物品和方块，画面跟着变，但是不重载资源；按 F3+T 不弹全屏。 */
public class HotContentTest extends ScriptTest {
    /** 上一次跑的贴图还在本机缓存里，每次换个名字。 */
    static final String RUN = Long.toString(System.currentTimeMillis(), 36);

    static void picture(Path pack, String name, int size, int color) throws Exception {
        var img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) img.setRGB(x, y, x == 0 || y == 0 ? 0xFF202020 : color);
        Path to = pack.resolve("assets/" + name + ".png");
        Files.createDirectories(to.getParent());
        javax.imageio.ImageIO.write(img, "png", to.toFile());
    }

    static void script(Path pack, String more) throws Exception {
        Files.createDirectories(pack.resolve("server_scripts"));
        Files.writeString(pack.resolve("pack.json"), "{\"id\":\"hottest\",\"version\":\"1.0.0\",\"apiVersion\":\"0.3\",\"name\":\"Hot test\"}");
        Files.writeString(pack.resolve("server_scripts/HotThings.java"), """
                import com.gaodynasty.gdynworld.api.script.*;
                public class HotThings extends RuleScript {
                    static final ScriptBlock CUBE = ScriptBlock.define("hottest:cube").cube("hottest:blocks/RUNcube");
                    static final ScriptItem GEM = ScriptItem.define("hottest:gem").texture("hottest:items/RUNgem");
                    %s
                }
                """.formatted(more).replace("RUN", RUN));
    }

    static Object skin() {
        return TerrainTest.client(() -> com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.modelShader(ResourceLocation.fromNamespaceAndPath("gdynworld", "glb_skin")));
    }

    static int placed() { return TerrainTest.client(HotSprites::placed); }

    static String colour(BlockPos at) {
        return TerrainTest.client(() -> {
            var mc = Minecraft.getInstance();
            var state = mc.level.getBlockState(at);
            var quads = mc.getBlockRenderer().getBlockModel(state).getQuads(state, net.minecraft.core.Direction.UP, net.minecraft.util.RandomSource.create(1));
            return quads.isEmpty() ? "none" : Integer.toHexString(quads.getFirst().getSprite().contents().getOriginalImage().getPixelRGBA(5, 5));
        });
    }

    @Test(sizeX = 24, sizeZ = 24, timeout = 4000)
    @Coroutine
    public void swaps(TestSite t) throws Exception {
        if (t.eye() == null) return;
        var server = t.level().getServer();
        Path pack = Packs.worldRoot().resolve("hottest");
        t.level().setDayTime(5000);
        try {
            picture(pack, "blocks/" + RUN + "cube", 16, 0xFFFF0000);
            picture(pack, "items/" + RUN + "gem", 16, 0xFFFFFF00);
            script(pack, "");
            int before = placed();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "lordera scripts reload");
            for (int i = 0; i < 60 && placed() < before + 2; i++) sleep(10);
            t.expect("textures added without a reload", placed() - before).is(2);
            Block cube = ScriptBlock.blockOf(net.minecraft.resources.ResourceLocation.parse("hottest:cube").toString());
            BlockPos at = BlockPos.containing(t.at(0, 1, 0));
            t.level().setBlockAndUpdate(at, cube.defaultBlockState());
            sleep(30);
            t.shot("red", t.at(-3, 4, -4), t.at(0, 1, 0));
            t.expect("red", colour(at).equals("ff0000ff"));

            picture(pack, "blocks/" + RUN + "cube", 32, 0xFF00FF00);
            script(pack, "static final ScriptItem MORE = ScriptItem.define(\"hottest:more\").texture(\"hottest:items/RUNgem\").handheld();");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "lordera scripts reload");
            for (int i = 0; i < 60 && placed() < before + 3; i++) sleep(10);
            sleep(30);
            t.shot("green", t.at(-3, 4, -4), t.at(0, 1, 0));
            t.expect("only the changed one again", placed() - before).is(3);
            t.expect("green", colour(at).equals("ff00ff00"));

            // 只改颜色：原地改图集里那一格，不占新地方
            picture(pack, "blocks/" + RUN + "cube", 32, 0xFF0000FF);
            for (int i = 0; i < 60 && !colour(at).equals("ffff0000"); i++) sleep(10);
            t.expect("patched in place", colour(at).equals("ffff0000"));
            t.expect("nothing new in the atlas", placed() - before).is(3);
            t.shot("blue", t.at(-3, 4, -4), t.at(0, 1, 0));

            for (boolean quiet : new boolean[]{true, false}) {
                Object shader = skin();
                long[] frames = TerrainTest.client(() -> {
                    GdynClientConfig.setQuietReload(quiet);
                    Minecraft.getInstance().reloadResourcePacks();
                    return new long[]{Minecraft.getInstance().getFrameTimeNs(), System.nanoTime()};
                });
                sleep(5);
                if (quiet) {
                    t.shot("reloading", t.at(-3, 4, -4), t.at(0, 1, 0));
                    t.expect("no full screen", TerrainTest.client(() -> Minecraft.getInstance().getOverlay() == null));
                }
                while (TerrainTest.client(() -> QuietReload.running() || Minecraft.getInstance().getOverlay() != null)) sleep(5);
                double seconds = (System.nanoTime() - frames[1]) / 1e9;
                t.note((quiet ? "quiet" : "vanilla") + " reload", String.format("%.1f s", seconds) + (quiet ? String.format(", stopped %.0f ms", QuietReload.lastPause()) : ""));
                sleep(40);
                t.shot(quiet ? "after quiet" : "after vanilla", t.at(-3, 4, -4), t.at(0, 1, 0));
                t.expect("in the atlas now", placed()).is(0);
                t.expect("still blue", colour(at).equals("ffff0000"));
                if (quiet) t.expect("shaders kept", skin() == shader);
            }
        } finally {
            TerrainTest.client(() -> { GdynClientConfig.setQuietReload(true); return 0; });
            for (String f : new String[]{"server_scripts/HotThings.java", "assets/blocks/" + RUN + "cube.png", "assets/items/" + RUN + "gem.png", "pack.json"}) Files.deleteIfExists(pack.resolve(f));
        }
    }
}
