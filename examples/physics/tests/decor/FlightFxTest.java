package decor;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.physics.ClientFlow;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 飞行特效：一刻的末尾和下一刻的开头必须画在同一个地方，不然就是一抽一抽的。只在 --view 时有客户端。 */
public class FlightFxTest extends ScriptTest {
    private record Frame(long tick, List<double[]> open, List<double[]> close) {}

    private static Frame frame() {
        var mc = Minecraft.getInstance();
        return mc.submit(() -> new Frame(mc.gui.getGuiTicks(), ClientFlow.lines(0), ClientFlow.lines(1))).join();
    }

    @Test(sizeX = 24, sizeZ = 200, timeout = 900, values = {1, 2, 3})
    @Coroutine
    public void smooth(TestSite t, double style) {
        if (t.eye() == null) return;
        var was = GdynClientConfig.airflow();
        GdynClientConfig.setAirflow(GdynClientConfig.Airflow.values()[(int) style]);
        try {
            Map<BlockPos, BlockState> cells = new HashMap<>();
            for (int x = -6; x <= 6; x++) for (int z = -1; z <= 1; z++) cells.put(new BlockPos(x, 0, z), Blocks.SPRUCE_PLANKS.defaultBlockState());
            for (int z = -5; z <= 4; z++) cells.put(new BlockPos(0, 1, z), Blocks.SPRUCE_PLANKS.defaultBlockState());
            for (int z = -5; z <= 4; z++) cells.put(new BlockPos(0, 0, z), Blocks.SPRUCE_PLANKS.defaultBlockState());
            RigidBody b = Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), cells).at(t.at(0, 20, -90)).gravityScale(0).strength(0).spawn();
            Frame last = null;
            double jump = 0;
            int pairs = 0, lines = 0;
            for (int i = 0; i < 90; i++) {
                b.velocity(new Vec3(Math.sin(i * 0.08) * 6, Math.cos(i * 0.1) * 4, 34), new Vec3(0, 0, Math.cos(i * 0.1) * 0.4));
                sleep(1);
                Frame f = frame();
                lines = Math.max(lines, f.open.size());
                if (last != null && f.tick == last.tick + 1 && f.open.size() == last.close.size()) {
                    pairs++;
                    for (int k = 0; k < f.open.size(); k++) jump = Math.max(jump, gap(last.close.get(k), f.open.get(k)));
                }
                last = f;
                if (i == 45 || i == 70) t.shot("side " + i, b.position().add(16, 7, -4), b.position().add(0, 0, -8));
                if (i == 55) t.shot("behind", b.position().add(3, 4, -20), b.position());
            }
            t.note("ticks compared", pairs);
            if (style != 2) {
                t.expect("two trails", lines).above(1.5);
                t.expect("jump between ticks", jump).below(0.02);
            } else t.expect("no trails", lines).is(0);
            b.close();
            sleep(5);
            long gone = frame().tick;
            for (int i = 0; i < 100 && frame().tick < gone + 45; i++) sleep(2);   // 按客户端自己走了几刻算，它可能比服务端慢
            t.expect("fades away", frame().open.size()).is(0);
        } finally {
            GdynClientConfig.setAirflow(was);
        }
    }

    /** 上一刻画完时每一点在哪，下一刻开头它往后排了一位，还得在那。 */
    private static double gap(double[] close, double[] open) {
        double out = Math.sqrt(sq(close[0] - open[0]) + sq(close[1] - open[1]) + sq(close[2] - open[2]));
        for (int i = 1; i * 5 + 5 < open.length && i * 5 < close.length; i++) {
            int a = i * 5, b = a + 5;
            out = Math.max(out, Math.sqrt(sq(close[a] - open[b]) + sq(close[a + 1] - open[b + 1]) + sq(close[a + 2] - open[b + 2])));
            out = Math.max(out, Math.abs(close[a + 3] - open[b + 3]) + Math.abs(close[a + 4] - open[b + 4]));
        }
        return out;
    }

    private static double sq(double v) {
        return v * v;
    }
}
