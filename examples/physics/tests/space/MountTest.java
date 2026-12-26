package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.physics.movement.CollisionGlb;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 静态的场景物品：地上、船上都能摆，装上去就是船的一部分；能放方块的地方由模型说了算。 */
public class MountTest extends ScriptTest {
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void pillarOnShip(TestSite t) {
        RigidBody ship = t.machine("lordera_creation:physics/machines/HoverDeck", 0, 3, 0);
        TestPlayer p = t.player(-1, 3.6, -1);
        p.mode(GameType.CREATIVE);
        sleep(20);
        double mass = ship.mass();
        BlockPiece deck = ship.pieces().get(0);
        p.give(new ItemStack(ItemScript.itemOf("demo:pillar"), 4));
        p.look(deck.pose().world(new Vec3(1.4, 1, 1.6)));
        p.use(deck, new BlockPos(1, 0, 1), net.minecraft.core.Direction.UP);   // 真人点甲板走这条
        sleep(3);
        t.expect("used once", p.raw().getMainHandItem().getCount()).is(4);   // 创造模式不扣
        t.expect("part of the ship", ship.parts().contains("pillar"));
        t.expect("ship heavier", ship.mass() - mass).near(1.6, 0.01);
        ship.velocity(new Vec3(3, 0, 0), new Vec3(0, 1, 0));
        sleep(10);
        // 柱头能放，柱身不能
        int before = ship.pieces().size();
        p.give(new ItemStack(Items.GOLD_BLOCK, 4));
        Vec3 shaft = new Vec3(1, 1.7, 1), top = new Vec3(1, 2.9, 1);
        p.press(TestPlayer.Key.SNEAK);   // 船登记了右键，潜行才是放
        sleep(1);
        p.click(ship, ship.pose().world(shaft));
        sleep(2);
        t.expect("nothing on the shaft", ship.pieces().size()).is(before);
        p.teleport(ship.pose().world(new Vec3(-1, 3, 0)));
        p.click(ship, ship.pose().world(top));
        sleep(2);
        t.expect("block on top", ship.pieces().size()).is(before + 1);
        BlockPiece gold = ship.pieces().get(before);
        t.expect("centred on the pillar", ship.pose().local(gold.world(gold.cellAt(ship.pose().world(new Vec3(1, 3.4, 1))))).distanceTo(new Vec3(1, 3.4, 1))).below(0.02);
        p.releaseAll();
        t.shot("pillar", ship.position().add(7, 5, 8), ship.position().add(0, 1, 0));
        // 存档
        t.reopen();
        sleep(15);
        RigidBody back = Bodies.near(t.level(), t.at(0, 3, 0), 16).stream().filter(b -> b.parts().contains("pillar")).findFirst().get();
        t.expect("pillar kept", back.pieces().size()).is(before + 1);
        // 打掉：带着上面的金块一起走
        RigidBody off = back.breakOff("pillar");
        sleep(3);
        t.expect("gold goes with it", off.pieces().size() == 1 && off.pieces().get(0).size() == 1 && back.pieces().size() == before);
    }

    /** 方块、模型、地面互相都插不进去。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void noClipping(TestSite t) {
        RigidBody ship = t.machine("lordera_creation:physics/machines/HoverDeck", 0, 3, 0);
        TestPlayer p = t.player(-1, 3.6, -1);
        p.mode(GameType.CREATIVE);
        sleep(20);
        BlockPiece deck = ship.pieces().get(0);
        p.give(new ItemStack(ItemScript.itemOf("demo:pillar"), 4));
        Vec3 spot = deck.pose().world(new Vec3(1.4, 1, 1.6));
        p.look(spot);
        p.use();
        sleep(3);
        t.expect("first pillar", ship.parts().contains("pillar"));
        // 柱子占着的那一格放不进方块
        BlockPos under = deck.cellAt(ship.pose().world(new Vec3(1, 0, 1)));
        p.give(new ItemStack(Items.STONE, 8));
        p.use(deck, under, net.minecraft.core.Direction.UP);
        sleep(2);
        t.expect("no stone inside the pillar", deck.get(under.above()).isAir());
        // 旁边一格可以
        p.use(deck, under.north(3), net.minecraft.core.Direction.UP);
        sleep(2);
        t.expect("stone next to it", deck.get(under.north(3).above()).is(Blocks.STONE));
        // 往世界里放，不能放进船里
        BlockPos in = BlockPos.containing(ship.pose().world(new Vec3(0, 0, 0)));
        var placed = net.neoforged.neoforge.event.EventHooks.onBlockPlace(p.raw(), net.neoforged.neoforge.common.util.BlockSnapshot.create(t.level().dimension(), t.level(), in.below(3)), net.minecraft.core.Direction.UP);
        t.expect("fine below the ship", !placed);
        t.level().setBlock(in, Blocks.STONE.defaultBlockState(), 18);
        placed = net.neoforged.neoforge.event.EventHooks.onBlockPlace(p.raw(), net.neoforged.neoforge.common.util.BlockSnapshot.create(t.level().dimension(), t.level(), in), net.minecraft.core.Direction.UP);
        t.level().removeBlock(in, false);
        t.expect("not inside the ship", placed);
    }

    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void pillarOnGround(TestSite t) {
        TestPlayer p = t.player(0, 0, -3);
        p.mode(GameType.CREATIVE);
        sleep(5);
        p.give(new ItemStack(ItemScript.itemOf("demo:pillar"), 4));
        p.look(t.at(0.3, 0, -0.2));
        p.use();
        sleep(20);
        List<RigidBody> all = Bodies.near(t.level(), t.at(0, 0, 0), 3);
        t.expect("one pillar", all.size()).is(1);
        t.expect("stands in the middle of the cell", t.local(all.get(0).position()).distanceTo(new Vec3(0.5, 0, -0.5))).below(0.01);
        all.get(0).push(new Vec3(30, 0, 0));
        sleep(20);
        t.expect("does not fall", all.get(0).pose().rotate(new Vec3(0, 1, 0)).y).above(0.999);
        // 柱子顶上再立一根：并成一个
        p.teleport(t.at(-1, 2.5, -2));
        p.raw().getAbilities().flying = true;
        p.look(all.get(0).pose().world(new Vec3(0, 2.4, 0)));
        p.use();
        sleep(3);
        t.expect("second one mounted", all.get(0).parts().equals(List.of("pillar", "pillar2")));
    }

    /** 模型里名字以 BUILD_ 开头的平面。 */
    @Test
    public void markedInModel(TestSite t) {
        // 2×3 的平面，绕 X 立起来再往上挪 1：朝外的方向变成 +Z
        float[] v = {-1, 0, -1.5F, -1, 0, 1.5F, 1, 0, 1.5F, 1, 0, -1.5F};
        short[] f = {0, 1, 2, 0, 2, 3};
        var areas = CollisionGlb.areas(glb("BUILD_side", v, f));
        t.expect("one area", areas.size()).is(1);
        var a = areas.get(0);
        t.expect("size", Math.min(a.width(), a.depth()) * 10 + Math.max(a.width(), a.depth())).near(23, 1e-3);
        t.expect("centre", a.at().position().distanceTo(new Vec3(0, 1, 0))).below(1e-4);
        t.expect("faces +Z", a.at().rotate(new Vec3(0, 1, 0)).z).near(1, 1e-4);
    }

    /** 名字以 TRG_ 开头的感应区：长方体按盒子算，转过的也对。 */
    @Test
    public void triggerInModel(TestSite t) {
        float[] v = new float[24];
        for (int i = 0; i < 8; i++) {
            v[i * 3] = (i & 1) == 0 ? -1 : 1;
            v[i * 3 + 1] = (i & 2) == 0 ? -2 : 2;
            v[i * 3 + 2] = (i & 4) == 0 ? -3 : 3;
        }
        short[] f = {0, 1, 3, 0, 3, 2, 4, 6, 7, 4, 7, 5, 0, 4, 5, 0, 5, 1, 2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 5, 7, 1, 7, 3};
        var glb = glb("TRG_door", v, f);
        var zones = CollisionGlb.triggers(glb);
        t.expect("named", zones.keySet().equals(java.util.Set.of("door")));
        var box = zones.get("door").boxes().get(0);
        t.expect("size", box.size().distanceTo(new Vec3(2, 4, 6))).below(1e-4);
        t.expect("centre", box.local().position().distanceTo(new Vec3(0, 1, 0))).below(1e-4);
        t.expect("turned", box.local().rotate(new Vec3(0, 1, 0)).z).near(1, 1e-4);
        boolean solid = true;
        try {
            CollisionGlb.decode(glb);
        } catch (IllegalArgumentException e) {
            solid = false;
        }
        t.expect("not part of the collision shape", !solid);
        v[0] = -1.5F;   // 歪了就按凸包
        t.expect("odd shapes become hulls", CollisionGlb.triggers(glb("TRG_door", v, f)).get("door").meshes().size()).is(1);
    }

    /** 一个网格的 GLB，绕 X 立起来再往上挪 1。 */
    private static byte[] glb(String name, float[] v, short[] f) {
        int points = v.length * 4, faces = f.length * 2, all = points + faces;
        var bin = ByteBuffer.allocate(all).order(ByteOrder.LITTLE_ENDIAN);
        for (float x : v) bin.putFloat(x);
        for (short x : f) bin.putShort(x);
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"name\":\"" + name + "\",\"mesh\":0,\"translation\":[0,1,0],"
                + "\"rotation\":[0.70710678,0,0,0.70710678]}],\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1}]}],\"buffers\":[{\"byteLength\":" + all + "}],"
                + "\"bufferViews\":[{\"buffer\":0,\"byteLength\":" + points + "},{\"buffer\":0,\"byteOffset\":" + points + ",\"byteLength\":" + faces + "}],"
                + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":" + v.length / 3 + ",\"type\":\"VEC3\"},{\"bufferView\":1,\"componentType\":5123,\"count\":" + f.length + ",\"type\":\"SCALAR\"}]}";
        while (json.length() % 4 != 0) json += " ";
        var out = ByteBuffer.allocate(28 + json.length() + all).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46546c67).putInt(2).putInt(out.capacity()).putInt(json.length()).putInt(0x4e4f534a).put(json.getBytes(StandardCharsets.UTF_8)).putInt(all).putInt(0x004e4942).put(bin.array());
        return out.array();
    }
}
