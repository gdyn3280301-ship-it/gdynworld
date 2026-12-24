package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 船在水里：浮不浮、漏不漏、干不干。 */
public class WaterTest extends ScriptTest {
    private static final Colliders.Pose CORNER = new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5));

    /** 水深 5 格的池子。 */
    private static void pool(TestSite t, int half) {
        t.fill(-half - 1, 0, -half - 1, half + 1, 5, half + 1, Blocks.STONE.defaultBlockState());
        t.fill(-half, 5, -half, half, 5, half, Blocks.AIR.defaultBlockState());
        t.fill(-half, 0, -half, half, 4, half, Blocks.WATER.defaultBlockState());
    }

    private static Map<BlockPos, BlockState> box(int x, int y, int z, Block of, boolean lid) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int a = -x; a <= x; a++) for (int b = 0; b <= y; b++) for (int c = -z; c <= z; c++)
            if (Math.abs(a) == x || Math.abs(c) == z || b == 0 || lid && b == y) m.put(new BlockPos(a, b, c), of.defaultBlockState());
        return m;
    }

    private RigidBody ship(TestSite t, Map<BlockPos, BlockState> m, double y) {
        return Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(0.5, y, 0.5)).spawn();
    }

    /** 木头浮，石头沉。 */
    @Test(sizeX = 32, sizeZ = 32, values = {0, 1})
    @Coroutine
    public void solid(TestSite t, double stone) {
        pool(t, 6);
        RigidBody b = ship(t, Map.of(BlockPos.ZERO, (stone > 0 ? Blocks.STONE : Blocks.OAK_PLANKS).defaultBlockState()), 3);
        sleep(240);
        double y = t.local(b.position()).y;
        if (stone > 0) t.expect("stone sinks", y).below(0.6);
        else t.expect("wood floats", y).between(4.0, 5.2);
        t.expect("comes to rest", b.asleep());
    }

    /** 空心的石头船浮着，站在舱里不湿；船底开个洞就进水沉了。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void hull(TestSite t) {
        pool(t, 8);
        RigidBody b = ship(t, box(4, 3, 4, Blocks.STONE, false), 3.6);
        sleep(140);
        double y = t.local(b.position()).y;
        t.note("floats at", y);
        t.expect("rooms", b.rooms().size()).is(1);
        t.expect("volume", b.rooms().get(0).volume()).is(147);
        t.expect("hollow stone floats", y).between(1, 4.5);
        t.expect("upright", b.pose().rotate(new Vec3(0, 1, 0)).y).above(0.99);
        TestPlayer p = t.player(0.5, y + 0.6, 0.5);
        sleep(20);
        t.expect("floor is under water", y + 0.5).below(4.5);
        t.expect("dry inside", !p.raw().isInWater());
        t.expect("eyes dry", !p.raw().isUnderWater());
        t.shot("hull", t.at(-6, 10, -7), t.at(0.5, 3, 0.5));
        b.pieces().get(0).destroy(new BlockPos(2, 0, 2), false);
        sleep(60);
        t.note("water after 3 s", b.rooms().isEmpty() ? -1 : b.rooms().get(0).water());
        t.expect("takes in water", b.rooms().get(0).water()).above(5);
        sleep(700);
        t.expect("sinks", t.local(b.position()).y).below(0.8);
        t.expect("wet now", p.raw().isInWater());
    }

    /** 隔成两舱，漏一边只淹一边。 */
    @Test(sizeX = 40, sizeZ = 32)
    @Coroutine
    public void bulkhead(TestSite t) {
        pool(t, 9);
        var m = box(6, 3, 3, Blocks.OAK_PLANKS, true);
        for (int y = 0; y <= 3; y++) for (int z = -3; z <= 3; z++) m.put(new BlockPos(0, y, z), Blocks.OAK_PLANKS.defaultBlockState());
        RigidBody b = ship(t, m, 3.6);
        sleep(80);
        t.note("size", b.pieces().get(0).size() + " of " + m.size() + " stress " + b.stress());
        t.expect("rooms", b.rooms().size()).is(2);
        int[] opened = {0};
        Bodies.ROOM_OPENED.on(l -> {
            if (l.body() == b) opened[0]++;
        });
        b.pieces().get(0).destroy(new BlockPos(5, 1, 3), false);
        sleep(300);
        double low = 0, high = 0;
        for (var r : b.rooms()) {
            if (b.pose().local(r.center()).x > 0) low = r.water();
            else high = r.water();
        }
        t.expect("told that a room broke", opened[0]).is(1);
        t.expect("one side floods", low).above(10);
        t.expect("the other stays dry", high).is(0);
        t.expect("leans to the flooded side", b.pose().rotate(new Vec3(1, 0, 0)).y).below(-0.02);
    }

    /** 大船要花多少时间。 */
    @Test(sizeX = 64, sizeZ = 64)
    @Coroutine
    public void cost(TestSite t) {
        pool(t, 24);
        var m = box(8, 14, 20, Blocks.OAK_PLANKS, true);
        for (int y : new int[]{4, 8, 11}) for (int x = -7; x <= 7; x++) for (int z = -19; z <= 19; z++) m.put(new BlockPos(x, y, z), Blocks.OAK_PLANKS.defaultBlockState());
        RigidBody b = ship(t, m, 5);
        t.note("blocks", m.size());
        for (int i = 0; i < 6; i++) {
            sleep(30);
            t.note("stats " + i, com.gaodynasty.gdynworld.internal.physics.backend.Backends.of(t.level()).stats(t.level()));
        }
        b.push(new Vec3(b.mass() * 3, 0, 0));
        sleep(40);
        t.note("pushed", com.gaodynasty.gdynworld.internal.physics.backend.Backends.of(t.level()).stats(t.level()));
    }
}
