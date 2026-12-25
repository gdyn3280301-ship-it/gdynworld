package space;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.physics.space.Layers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 错开几个 1/16 格的方块：同样错开的归一层，红石箱子照跑，不会掉，存得下，挖光了就没。 */
public class LayerTest extends ScriptTest {
    private static final double S = 1 / 16.0;

    public static List<RigidBody> layers(TestSite t) {
        return Bodies.near(t.level(), t.at(0, 0, 0), 60).stream().filter(b -> b.tag().equals(Layers.TAG)).toList();
    }

    private static BlockState at(TestSite t, Vec3 corner) {
        Layers.Found f = Layers.find(t.level(), Layers.spot(corner));
        return f == null ? Blocks.AIR.defaultBlockState() : ((BlockPiece) f.layer()).get(f.cell());
    }

    private static Map<BlockPos, BlockState> cells(BlockPiece p) {
        Map<BlockPos, BlockState> out = new HashMap<>();
        p.each((c, s) -> out.put(c.immutable(), s));
        return out;
    }

    private static BlockPiece put(TestSite t, double x, double y, double z, BlockState s) {
        return Bodies.place(t.level(), t.at(x, y, z), s);
    }

    /** 一排红石：同一层里接得通，隔着世界也接不到；存档重进还在。 */
    @Test
    @Coroutine
    public void redstoneAndSave(TestSite t) {
        double o = 3 * S;
        for (int x = 0; x < 6; x++) put(t, x + o, 2 + S, o, Blocks.STONE.defaultBlockState());
        t.expect("one layer", layers(t).size()).is(1);
        put(t, o, 3 + S, o, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
        for (int x = 1; x < 5; x++) put(t, x + o, 3 + S, o, Blocks.REDSTONE_WIRE.defaultBlockState());
        put(t, 5 + o, 3 + S, o, Blocks.REDSTONE_LAMP.defaultBlockState());
        put(t, 2 + o, 2 + S, 1 + o, Blocks.CHEST.defaultBlockState());
        put(t, 2 + o, 3 + S, 1 + o, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
        sleep(3);
        t.expect("still one layer", layers(t).size()).is(1);
        BlockPiece p = layers(t).get(0).pieces().get(0);
        TestPlayer who = t.player(2, 0, 4);
        BlockPos lever = p.cellAt(t.at(o + 0.5, 3.5 + S, o + 0.5));
        who.use(p, lever, Direction.UP);
        sleep(4);
        t.expect("lamp lit", at(t, t.at(5 + o, 3 + S, o)).getValue(RedstoneLampBlock.LIT));
        t.expect("wire power", at(t, t.at(4 + o, 3 + S, o)).getValue(RedStoneWireBlock.POWER)).is(12);
        BlockPos chest = lever.offset(2, -1, 1);
        ((Container) p.level().getBlockEntity(p.at(chest.above()))).setItem(0, new ItemStack(Items.DIAMOND, 2));
        sleep(30);
        t.expect("hopper fed chest", ((Container) p.level().getBlockEntity(p.at(chest))).countItem(Items.DIAMOND)).is(2);
        Vec3 was = layers(t).get(0).position();
        sleep(20);
        t.expect("never falls", layers(t).get(0).position().distanceTo(was)).is(0);

        t.reopen();
        sleep(5);
        t.expect("kept after reopen", layers(t).size()).is(1);
        t.expect("still pinned", layers(t).get(0).position().distanceTo(was)).is(0);
        t.expect("lamp still lit", at(t, t.at(5 + o, 3 + S, o)).getValue(RedstoneLampBlock.LIT));
        BlockPiece q = layers(t).get(0).pieces().get(0);
        t.expect("chest kept its items", ((Container) q.level().getBlockEntity(q.at(chest))).countItem(Items.DIAMOND)).is(2);
        who.use(q, lever, Direction.UP);
        sleep(6);
        t.expect("lever works after reopen", !at(t, t.at(5 + o, 3 + S, o)).getValue(RedstoneLampBlock.LIT));
        t.shot("row", t.at(3, 5, 6), t.at(3, 2.5, 0));
    }

    /** 分开盖的两层挨上了：并成一层，红石接得上，箱子里的东西不丢不多。 */
    @Test
    @Coroutine
    public void joins(TestSite t) {
        double o = 5 * S;
        for (int x = 0; x < 3; x++) put(t, x + o, 1, o, Blocks.STONE.defaultBlockState());
        for (int x = 12; x < 20; x++) put(t, x - 1 + o, 1, o, Blocks.STONE.defaultBlockState());
        t.expect("two layers", layers(t).size()).is(2);
        put(t, o, 2, o, Blocks.REDSTONE_BLOCK.defaultBlockState());
        BlockPiece a = put(t, 1 + o, 2, 1 + o, Blocks.CHEST.defaultBlockState());
        for (var e : cells(a).entrySet()) if (e.getValue().is(Blocks.CHEST)) ((Container) a.level().getBlockEntity(a.at(e.getKey()))).setItem(3, new ItemStack(Items.EMERALD, 5));
        for (int x = 1; x < 14; x++) {
            put(t, x + o, 1, o, Blocks.STONE.defaultBlockState());
            put(t, x + o, 2, o, Blocks.REDSTONE_WIRE.defaultBlockState());
        }
        sleep(4);
        t.expect("one layer now", layers(t).size()).is(1);
        t.expect("wire crosses the seam", at(t, t.at(13 + o, 2, o)).getValue(RedStoneWireBlock.POWER)).is(3);
        BlockPiece p = layers(t).get(0).pieces().get(0);
        int gems = 0, chests = 0;
        for (var e : cells(p).entrySet()) if (e.getValue().is(Blocks.CHEST)) {
            chests++;
            gems += ((Container) p.level().getBlockEntity(p.at(e.getKey()))).countItem(Items.EMERALD);
        }
        t.expect("one chest", chests).is(1);
        t.expect("same items", gems).is(5);
        t.expect("nothing dropped", t.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(t.at(0, 0, 0), t.at(1, 1, 1)).inflate(25)).size()).is(0);
    }

    /** 人站得住，球落得住，挖光了就没；中间挖断不会分成两个掉下去。 */
    @Test
    @Coroutine
    public void standsAndBreaks(TestSite t) {
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) put(t, x + S, 2 + 7 * S, z, Blocks.OAK_PLANKS.defaultBlockState());
        TestPlayer p = t.player(0.5, 4, 0.5);
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(-2, 6, -2)).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        sleep(60);
        t.expect("player stands on it", t.local(p.position()).y).near(3 + 7 * S, 0.01);
        t.expect("body rests on it", t.local(box.position()).y).near(3.5 + 7 * S, 0.04);
        BlockPiece layer = layers(t).get(0).pieces().get(0);
        p.mode(GameType.CREATIVE);
        for (var c : cells(layer).keySet()) if (Math.abs(layer.world(c).x - t.at(1.5 + S, 0, 0).x) < 0.1) p.dig(layer, c);
        sleep(5);
        t.expect("cut in two, still one layer", layers(t).size()).is(1);
        t.expect("far side stays", at(t, t.at(3 + S, 2 + 7 * S, 0)).is(Blocks.OAK_PLANKS));
        t.shot("deck", t.at(7, 7, 7), t.at(0, 2, 0));
        box.close();
        for (var c : cells(layer).keySet()) layer.set(c, Blocks.AIR.defaultBlockState());
        sleep(3);
        t.expect("gone when empty", layers(t).size()).is(0);
        sleep(20);
        t.expect("player falls to the floor", t.local(p.position()).y).near(0, 0.01);
    }

    /** 按着微调键放：服务端收到要放在哪，照原版扣东西、算朝向；挡着的放不下，隔一个 1/16 的放得下。 */
    @Test
    @Coroutine
    public void playerPlaces(TestSite t) {
        t.set(0, 0, 0, Blocks.STONE.defaultBlockState());
        TestPlayer p = t.player(0.5, 0, 4);
        p.mode(GameType.SURVIVAL);
        p.give(new ItemStack(Items.OAK_PLANKS, 8));
        sleep(3);
        fine(t, p, new Vec3(3 * S, 1, 0), Direction.UP);
        sleep(2);
        t.expect("placed", at(t, t.at(3 * S, 1, 0)).is(Blocks.OAK_PLANKS));
        t.expect("one used", p.raw().getMainHandItem().getCount()).is(7);
        // 陷进去一个 1/16，不行
        fine(t, p, new Vec3(1 + 2 * S, 1, 0), Direction.EAST);
        sleep(2);
        t.expect("one sixteenth inside is refused", p.raw().getMainHandItem().getCount()).is(7);
        // 离开一个 1/16，行
        fine(t, p, new Vec3(1 + 4 * S, 1, 0), Direction.EAST);
        t.expect("one sixteenth apart is fine", at(t, t.at(1 + 4 * S, 1, 0)).is(Blocks.OAK_PLANKS));
        sleep(2);
        t.expect("two offsets, two layers", layers(t).size()).is(2);
        // 没错开的就是世界的方块
        fine(t, p, new Vec3(-1, 0, 0), Direction.WEST);
        t.expect("no offset goes to the world", t.level().getBlockState(t.block(-1, 0, 0)).is(Blocks.OAK_PLANKS));
        // 拿着火把往层的侧面、顶上放，靠得住
        p.give(new ItemStack(Items.TORCH, 4));
        sleep(1);
        // 太远的不认
        int had = p.raw().getMainHandItem().getCount();
        fine(t, p, new Vec3(12 + S, 0, 0), Direction.UP);
        t.expect("too far is refused", p.raw().getMainHandItem().getCount()).is(had);
        // 火把插在世界的石头上，横着错开三格：大半个底挨着，撑得住
        t.set(0, 0, 2, Blocks.STONE.defaultBlockState());
        fine(t, p, new Vec3(3 * S, 1, 2), Direction.UP);
        sleep(3);
        t.note("torch", at(t, t.at(3 * S, 1, 2)));
        t.expect("torch on a world block", at(t, t.at(3 * S, 1, 2)).is(Blocks.TORCH));
        t.shot("placed", t.at(3, 3, 5), t.at(0.5, 1, 0.5));
    }

    /** 不按微调键，点层里方块的侧面：接着这一层放。 */
    @Test
    @Coroutine
    public void continues(TestSite t) {
        BlockPiece l = put(t, 5 * S, 6 * S, 0, Blocks.OAK_PLANKS.defaultBlockState());
        TestPlayer p = t.player(0.5, 0, 4);
        p.mode(GameType.SURVIVAL);
        p.give(new ItemStack(Items.OAK_PLANKS, 8));
        sleep(5);
        t.note("result", p.use(l, BlockPos.ZERO, Direction.SOUTH));
        t.expect("next to it", at(t, t.at(5 * S, 6 * S, 1)).is(Blocks.OAK_PLANKS));
        t.expect("same layer", layers(t).size()).is(1);
    }

    private static void fine(TestSite t, TestPlayer p, Vec3 corner, Direction face) {
        Vec3 c = t.at(corner.x, corner.y, corner.z);
        Layers.wish(p.raw(), Layers.spot(c));
        Vec3 on = c.add(0.5, 0.5, 0.5).subtract(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5));
        p.raw().gameMode.useItemOn(p.raw(), t.level(), p.raw().getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(on, face, BlockPos.containing(on.subtract(Vec3.atLowerCornerOf(face.getNormal()).scale(0.01))), false));
    }
}
