package space;

import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.physics.FinePlace;
import com.gaodynasty.gdynworld.internal.physics.space.Layers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.TreeSet;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 真客户端按着微调键放方块：落点、吸齐、声音、接着放、挖掉。只在 --view 时跑。 */
public class LayerHandTest extends ScriptTest {
    /** 所有错开的方块的角，场地坐标，单位 1/16 格。 */
    private static TreeSet<String> all(TestSite t) {
        var out = new TreeSet<String>();
        for (RigidBody b : LayerTest.layers(t)) for (var p : b.pieces()) p.each((c, s) -> {
            Vec3 v = t.local(p.world(c)).subtract(0.5, 0.5, 0.5).scale(16);
            out.add(Math.round(v.x) + " " + Math.round(v.y) + " " + Math.round(v.z));
        });
        return out;
    }

    private static volatile String aim;

    private static void key(TestSite t, boolean down) {
        t.client(() -> FinePlace.KEY.setDown(down));
    }

    @Test(timeout = 900)
    @Coroutine
    public void hands(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        t.fill(-1, 2, 0, 1, 3, 0, Blocks.STONE.defaultBlockState());
        me.teleportTo(t.at(0, 0, 4).x, t.at(0, 0, 4).y, t.at(0, 0, 4).z);
        sleep(5);
        me.setGameMode(GameType.SURVIVAL);
        me.setInvulnerable(true);   // 换机位是客户端瞬移，会被当成高速撞墙
        me.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS, 9));
        sleep(10);
        // 点石头朝南的面，偏右 5/16、偏上 6/16
        key(t, true);
        t.sounds().clear();
        Vec3 spot = t.at(0.5 + 5 / 16.0, 2.5 + 6 / 16.0, 1);
        t.press(spot.add(0, 0, 3), spot, false, 1);
        sleep(12);
        t.note("first", all(t));
        t.expect("follows the crosshair", all(t).contains("5 38 16"));
        t.expect("sound once", t.sounds().stream().filter("minecraft:block.wood.place"::equals).count()).is(1L);
        t.expect("one used", me.getMainHandItem().getCount()).is(8);
        // 不按键，点它朝南的面：接着这一层放
        key(t, false);
        sleep(2);
        Vec3 next = t.at(0.5 + 5 / 16.0, 2.5 + 6 / 16.0, 2);
        t.sounds().clear();
        t.press(next.add(0, 0, 3), next, false, 1);
        sleep(4);
        t.client(() -> aim = String.valueOf(net.minecraft.client.Minecraft.getInstance().hitResult instanceof net.minecraft.world.phys.BlockHitResult h ? h.getBlockPos() + " " + h.getDirection() + " " + t.local(h.getLocation()) : null));
        sleep(8);
        t.note("aimed at", aim + " from " + t.local(me.getEyePosition()) + " sounds " + t.sounds());
        t.note("second", all(t));
        t.expect("continues the layer", all(t).contains("5 38 32") && LayerTest.layers(t).size() == 1);
        t.expect("sound once again", t.sounds().stream().filter("minecraft:block.wood.place"::equals).count()).is(1L);
        // 按着键，差两格像素：和点中的石头吸齐，就是世界自己的方块
        key(t, true);
        Vec3 edge = t.at(-1 + 0.5 + 2 / 16.0, 3.5 - 1 / 16.0, 1);
        t.press(edge.add(0, 0, 3), edge, false, 1);
        sleep(12);
        t.expect("snaps to the stone", t.level().getBlockState(t.block(-1, 3, 1)).is(Blocks.OAK_PLANKS));
        // 顶上放，画面里有线框
        me.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH, 9));
        Vec3 top = t.at(1.5 - 5 / 16.0, 4, 0.5);
        t.press(top.add(0, 1.5, 2.5), top, false, 1);
        sleep(12);
        t.note("torch", all(t));
        t.expect("torch stands off the grid", all(t).contains("11 64 0"));
        t.screenShot("outline");
        sleep(4);
        key(t, false);
        t.shot("placed", t.at(3, 5.5, 5), t.at(0.5, 3, 1));
        // 左键挖
        me.setGameMode(GameType.CREATIVE);
        sleep(3);
        int had = all(t).size();
        t.press(next.add(0, 0, 4), next.add(0, 0, 0.9), true, 1);
        for (int i = 0; i < 40 && all(t).size() == had; i++) sleep(1);   // 要等画面画过两帧才按下，慢的时候晚几刻
        t.expect("dug one", all(t).size()).is(had - 1);
        me.setInvulnerable(false);
        me.setGameMode(GameType.SPECTATOR);
    }
}
