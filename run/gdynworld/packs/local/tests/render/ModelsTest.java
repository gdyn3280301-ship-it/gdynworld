package render;

import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.NpcLook;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 模型：一堆同款物体合成一批画，细手臂皮肤。只在带画面时有意义。 */
public class ModelsTest extends ScriptTest {
    @Test(sizeX = 40, sizeZ = 40, timeout = 3000)
    @Coroutine
    public void manyBarrels(TestSite t) {
        if (t.eye() == null) return;
        t.level().setDayTime(6000);
        List<RigidBody> all = new ArrayList<>();
        for (int x = 0; x < 20; x++) for (int z = 0; z < 20; z++) all.add(t.machine("local:demo/machines/Barrel", x * 1.2 - 12, 0.05, z * 1.2 - 12));
        sleep(60);
        Vec3 from = t.at(-2, 9, 20), to = t.at(0, 0, 0);
        t.press(from, to, false, 1);
        sleep(40);
        // 来回各量三遍：坑很浅，画面几乎一样，只差是不是一批画
        for (int round = 0; round < 3; round++) for (boolean dented : new boolean[] {false, true}) {
            for (RigidBody b : all) {
                if (dented) b.dent(b.pose().world(new Vec3(0.4, 0.4, 0)), b.pose().rotate(new Vec3(-1, 0, 0)), 0.4, 0.12);
                else b.mend();
            }
            t.expect("dents " + round + dented, all.stream().allMatch(b -> b.dents() == (dented ? 1 : 0)));
            sleep(15);
            double[] f = RenderTest.frames(2.5);
            t.note((dented ? "one by one ms " : "batched ms ") + round, String.format("%.2f", f[f.length / 2]));
        }
        for (int i = 0; i < all.size(); i += 2) all.get(i).mend();
        sleep(10);
        t.shot("half mended", from, to);
        all.forEach(RigidBody::close);
        sleep(15);
        double[] f = RenderTest.frames(2.5);
        t.note("none ms", String.format("%.2f", f[f.length / 2]));
    }

    /** 左粗右细，细手臂那个胳膊窄一格。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void slimArms(TestSite t) {
        if (t.eye() == null) return;
        t.level().setDayTime(6000);
        var wide = t.npc(-0.8, 0, 0);
        var slim = t.npc(0.8, 0, 0);
        wide.setObeying(true);
        slim.setObeying(true);
        NpcLook.skin(wide, "minecraft:entity/player/wide/alex");
        NpcLook.skin(slim, "minecraft:entity/player/slim/alex");
        for (var n : List.of(wide, slim)) {
            n.setYRot(0);
            n.setYBodyRot(0);
            n.setYHeadRot(0);
        }
        sleep(10);
        t.shot("arms", t.at(0, 1.3, 3.2), t.at(0, 1, 0));
    }
}
