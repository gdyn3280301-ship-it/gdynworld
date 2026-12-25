package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 玩家撞上去、走上去的手感。真的按着 W。 */
public class ShoveTest extends ScriptTest {
    private record Seen(double me, double block) {}

    /** 撞上一个方块，画面里它多久开始动。 */
    @Test(sizeX = 20, sizeZ = 12, values = {0, 1})
    @Coroutine
    public void hit(TestSite t, double kind) {
        var me = t.eye();
        if (me == null) return;
        Block block = kind == 0 ? Blocks.OAK_PLANKS : Blocks.STONE;
        t.level().setBlockAndUpdate(t.block(0, 0, 0), block.defaultBlockState());
        me.setGameMode(GameType.SURVIVAL);
        Vec3 from = t.at(-5, 0, 0);
        me.teleportTo(t.level(), from.x, from.y, from.z, -90, 20);
        RigidBody b = Bodies.lift(this, t.level(), List.of(t.block(0, 0, 0)), x -> x.keep("test:shove")).getFirst();
        t.note("mass", b.mass());
        sleep(15);
        List<Seen> seen = new CopyOnWriteArrayList<>();
        java.util.function.Consumer<net.neoforged.neoforge.client.event.ClientTickEvent.Post> on = e -> {
            var shown = ClientPhysics.pose(b.syncId(), 1);
            if (shown == null) return;
            seen.add(new Seen(Minecraft.getInstance().player.getX() - t.at(0, 0, 0).x, shown.position().x - t.at(0, 0, 0).x));
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, on);
        t.client(() -> Minecraft.getInstance().options.keyUp.setDown(true));
        sleep(50);
        t.client(() -> Minecraft.getInstance().options.keyUp.setDown(false));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(on);
        me.setGameMode(GameType.SPECTATOR);
        double rest = seen.getFirst().block;
        int touch = -1, moved = -1;
        for (int i = 1; i < seen.size(); i++) {
            if (touch < 0 && i > 5 && seen.get(i).me - seen.get(i - 1).me < 0.2 && seen.get(i - 1).me - seen.get(i - 2).me > 0.2) touch = i;
            if (moved < 0 && Math.abs(seen.get(i).block - rest) > 0.01) moved = i;
        }
        t.note("touch, moved", touch + ", " + moved);
        for (int i = Math.max(0, touch - 2); i < Math.min(seen.size(), touch + 14); i++) t.note("tick " + (i - touch), String.format("me %.3f block %.3f", seen.get(i).me, seen.get(i).block - rest));
        b.close();
        t.expect("ticks until it moves", moved < 0 || touch < 0 ? 99 : moved - touch).below(2.5);
    }

    /** 松开键以后，超滑块上还要滑出去老远，石头上马上停。 */
    @Test(sizeX = 40, sizeZ = 12, values = {0, 1})
    @Coroutine
    public void walkOnSlick(TestSite t, double kind) {
        var me = t.eye();
        if (me == null) return;
        Block block = kind == 0 ? Blocks.STONE : ScriptBlock.blockOf("lab:slick");
        t.fill(-15, 0, -1, 15, 0, 1, block.defaultBlockState());
        me.setGameMode(GameType.SURVIVAL);
        Vec3 from = t.at(-13, 1, 0);
        me.teleportTo(t.level(), from.x, from.y, from.z, -90, 0);
        sleep(15);
        t.client(() -> Minecraft.getInstance().options.keyUp.setDown(true));
        sleep(30);
        t.client(() -> Minecraft.getInstance().options.keyUp.setDown(false));
        sleep(2);
        double x = me.getX();
        sleep(30);
        me.setGameMode(GameType.SPECTATOR);
        if (kind == 0) t.expect("stops on stone", me.getX() - x).below(0.5);
        else t.expect("slides on", me.getX() - x).above(1.2);
    }
}
