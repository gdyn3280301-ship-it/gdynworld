package render;

import com.gaodynasty.gdynworld.api.physics.SoftBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Blocks;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 资源包一换，方块图集里每张图的位置都变：船上的方块、软体要跟着换，不能还按旧位置取图。 */
public class ReloadTest extends ScriptTest {
    static CompletableFuture<?> select(boolean on) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Minecraft.getInstance().execute(() -> {
            var mc = Minecraft.getInstance();
            var packs = mc.getResourcePackRepository();
            packs.reload();
            if (on) packs.addPack("file/atlas-test");
            else packs.removePack("file/atlas-test");
            mc.reloadResourcePacks().whenComplete((v, e) -> done.complete(null));
        });
        return done;
    }

    @Test(sizeX = 40, sizeZ = 40, timeout = 4000)
    @Coroutine
    public void atlas(TestSite t) throws Exception {
        if (t.eye() == null) return;
        Path dir = Minecraft.getInstance().getResourcePackDirectory().resolve("atlas-test");
        Files.createDirectories(dir.resolve("assets/minecraft/textures/block"));
        Files.writeString(dir.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":34,\"description\":\"test\"}}");
        for (int i = 0; i < 3; i++)
            javax.imageio.ImageIO.write(new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB), "png", dir.resolve("assets/minecraft/textures/block/aaa_big_" + i + ".png").toFile());
        t.level().setDayTime(5000);
        var ship = com.gaodynasty.gdynworld.api.physics.Bodies.create(this, t.level())
                .blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new net.minecraft.world.phys.Vec3(-0.5, -0.5, -0.5)), RenderTest.ship())
                .at(t.at(0, 4, 0)).gravityScale(0).spawn();
        SoftBody cloth = Softs.cloth(this, t.level(), 4, 4).at(t.at(-7, 1.5, -5)).look(Blocks.RED_WOOL.defaultBlockState()).spawn();
        sleep(60);
        t.shot("before", t.at(-9, 8, -12), t.at(-2, 3, 0));
        var on = select(true);
        while (!on.isDone()) sleep(5);
        sleep(60);
        t.shot("new atlas", t.at(-9, 8, -12), t.at(-2, 3, 0));
        var off = select(false);
        while (!off.isDone()) sleep(5);
        sleep(60);
        t.shot("old atlas", t.at(-9, 8, -12), t.at(-2, 3, 0));
        t.expect("ship is there", ship.simulated());
        t.expect("cloth is there", cloth.size() > 0);
    }
}
