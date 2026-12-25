package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 物体身上的方块：甲板能站能走，箱子红石照跑，能挖能放；模型侧面能放，零件掉了方块跟着走。 */
public class BlockPieceTest extends ScriptTest {
    /** 9×9 的木甲板，上面有箱子、漏斗、拉杆和灯。原点在甲板中间那格的角。 */
    static Map<BlockPos, BlockState> deck() {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) m.put(new BlockPos(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
        m.put(new BlockPos(2, 1, 2), Blocks.CHEST.defaultBlockState());
        m.put(new BlockPos(2, 2, 2), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
        m.put(new BlockPos(-2, 1, 2), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
        m.put(new BlockPos(-3, 1, 2), Blocks.REDSTONE_LAMP.defaultBlockState());
        for (int x = -4; x <= 4; x++) m.put(new BlockPos(x, 1, -4), Blocks.GLASS.defaultBlockState());
        m.put(new BlockPos(0, 1, -3), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH));
        return m;
    }

    RigidBody ship(TestSite t, double y) {
        return Bodies.create(this, t.level()).blocks(new Pose(new Vec3(-0.5, -0.5, -0.5)), deck()).at(t.at(0, y, 0)).gravityScale(0).keep("test:ship").spawn();
    }

    static BlockPos c(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void deckWorks(TestSite t) {
        RigidBody ship = ship(t, 6);
        BlockPiece deck = ship.pieces().get(0);
        t.expect("mass", ship.mass()).between(90, 110);
        TestPlayer p = t.player(0, 8, 0);
        sleep(20);
        t.expect("stands on deck", ship.pose().local(p.position()).y).near(0.5, 0.05);
        t.expect("torch stayed", deck.get(c(0, 1, -3)).is(Blocks.WALL_TORCH));
        t.shot("deck", ship.position(), 11);

        // 边走边转，人跟着
        ship.velocity(new Vec3(2, 0, 0), new Vec3(0, 0.4, 0));
        Vec3 before = ship.pose().local(p.position());
        sleep(40);
        t.expect("carried", ship.pose().local(p.position()).distanceTo(before)).below(0.4);
        t.expect("ship moved", t.local(ship.position()).x).near(4, 0.5);

        // 拉杆点灯
        p.use(deck, c(-2, 1, 2), Direction.UP);
        sleep(4);
        t.expect("lever lights lamp", deck.get(c(-3, 1, 2)).getValue(RedstoneLampBlock.LIT));
        t.shot("lamp", ship.position(), 9);

        // 箱子：打开、走远自动关
        t.note("open result", p.use(deck, c(2, 1, 2), Direction.NORTH) + " " + p.raw().containerMenu.getClass().getSimpleName() + " facing " + deck.get(c(2, 1, 2)));
        sleep(1);
        t.note("a tick later", p.raw().containerMenu.getClass().getSimpleName());
        sleep(5);
        t.expect("chest open while moving", p.raw().containerMenu instanceof ChestMenu);
        ((Container) deck.level().getBlockEntity(deck.at(c(2, 1, 2)))).setItem(0, new ItemStack(Items.DIAMOND, 3));
        t.expect("menu sees item", p.raw().containerMenu.getSlot(0).getItem().is(Items.DIAMOND));
        p.teleport(t.at(-20, 0, -20));
        sleep(3);
        t.expect("chest closes when away", !(p.raw().containerMenu instanceof ChestMenu));

        // 真世界里掉下来的东西被船上的漏斗吸进箱子
        ship.velocity(Vec3.ZERO, Vec3.ZERO);
        sleep(2);
        Vec3 above = deck.world(c(2, 2, 2)).add(0, 0.9, 0);
        var e = new ItemEntity(t.level(), above.x, above.y, above.z, new ItemStack(Items.EMERALD));
        e.setDeltaMovement(Vec3.ZERO);
        t.level().addFreshEntity(e);
        sleep(40);
        Container chest = (Container) deck.level().getBlockEntity(deck.at(c(2, 1, 2)));
        t.expect("hopper took dropped item", chest.countItem(Items.EMERALD)).is(1);

        // 真实坐标换算
        BlockPos at = deck.at(c(2, 1, 2));
        t.expect("of()", BlockPiece.of(deck.level(), at) == deck);
        t.expect("real()", BlockPiece.real(deck.level(), at).distanceTo(deck.world(c(2, 1, 2)))).below(1e-6);
        t.expect("realLevel()", BlockPiece.realLevel(deck.level()) == t.level());
        t.expect("find()", BlockPiece.find(t.level(), deck.world(c(2, 1, 2))) == deck);

        // 挖掉箱子，东西掉在真世界的船边
        Vec3 where = deck.world(c(2, 1, 2));
        p.teleport(ship.pose().world(new Vec3(0, 0.55, 0)));
        p.mode(GameType.SURVIVAL);
        p.dig(deck, c(2, 1, 2));
        sleep(100);
        t.expect("chest dug", deck.get(c(2, 1, 2)).isAir());
        t.expect("items fell in real world", t.level().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(where, 6, 14, 6)).stream().anyMatch(i -> i.getItem().is(Items.DIAMOND))
                || p.raw().getInventory().contains(new ItemStack(Items.DIAMOND)));   // 站得近，可能已经捡走了
    }

    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void placeAndBreak(TestSite t) {
        RigidBody ship = ship(t, 4);
        BlockPiece deck = ship.pieces().get(0);
        TestPlayer p = t.player(0, 5, 0);
        p.mode(GameType.CREATIVE);
        sleep(10);
        double mass = ship.mass();
        Vec3 kept = deck.world(c(0, 0, 0));
        p.give(new ItemStack(Items.STONE, 8));
        p.use(deck, c(3, 0, 0), Direction.UP);
        sleep(2);
        t.expect("placed", deck.get(c(3, 1, 0)).is(Blocks.STONE));
        t.expect("heavier", ship.mass() - mass).near(1, 0.01);
        // 没重力的船被人慢慢压下去一点；质心挪了 0.06，算错的话会差这么多
        t.expect("nothing jumps when mass changes", deck.world(c(0, 0, 0)).distanceTo(kept)).below(0.03);
        // 人站着的那格放不进去
        p.use(deck, c(0, 0, 0), Direction.UP);
        t.expect("not inside myself", deck.get(c(0, 1, 0)).isAir());
        p.dig(deck, c(3, 1, 0));
        sleep(2);
        t.expect("broken", deck.get(c(3, 1, 0)).isAir());
        // 把火把靠着的玻璃拆了，火把掉
        deck.destroy(c(0, 1, -4), false);
        sleep(3);
        t.expect("torch falls with its wall", deck.get(c(0, 1, -3)).isAir());
        // 全拆光，物体跟着没
        p.teleport(t.at(8, 0, 8));
        deck.each((cell, s) -> deck.set(cell, Blocks.AIR.defaultBlockState()));
        sleep(3);
        t.expect("no blocks, no body", !ship.active());
    }

    /** 一个箱体，侧面挂一块歪着的门板。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void blocksOnModel(TestSite t) {
        var side = new Pose(new Vec3(1.6, 0.4, 0), new Quaterniond().rotateZ(Math.toRadians(20)));
        var spec = Bodies.create(this, t.level(), new Colliders.Shape(List.of(
                new Colliders.Box(new Pose(Vec3.ZERO), new Vec3(3, 1, 3)), new Colliders.Box(side, new Vec3(0.2, 1.4, 2)))));
        spec.parts = new String[]{"", "door"};
        RigidBody car = spec.at(t.at(0, 3, 0)).mass(8).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).keep("test:car").spawn();
        TestPlayer p = t.player(4, 2.5, 0);
        p.mode(GameType.CREATIVE);
        p.raw().getAbilities().flying = true;
        sleep(3);
        p.give(new ItemStack(Items.TORCH, 4));
        p.click(car, "door");
        sleep(3);
        t.expect("one piece", car.pieces().size()).is(1);
        BlockPiece on = car.pieces().get(0);
        t.expect("torch hangs on door", on.size()).is(1);
        BlockState[] what = new BlockState[1];
        BlockPos[] where = new BlockPos[1];
        on.each((cell, s) -> {
            what[0] = s;
            where[0] = cell;
        });
        t.expect("wall torch", what[0].is(Blocks.WALL_TORCH));
        t.expect("tilted like the door", on.direction(Direction.UP).y).near(Math.cos(Math.toRadians(20)), 0.001);

        // 车顶放箱子，另开一片；同一面再放一个，还是那一片
        p.teleport(t.at(0, 3.6, 1.2));
        sleep(2);
        p.give(new ItemStack(Items.CHEST, 4));
        p.click(car, car.pose().world(new Vec3(-1, 0.5, -1)));
        sleep(2);
        p.click(car, car.pose().world(new Vec3(1, 0.5, -1)));   // 会插进歪着的门里，放不下
        sleep(2);
        t.expect("no chest through the door", car.pieces().get(1).size()).is(1);
        p.click(car, car.pose().world(new Vec3(0, 0.5, -1)));
        sleep(2);
        t.expect("roof is a second piece", car.pieces().size()).is(2);
        BlockPiece roof = car.pieces().get(1);
        t.expect("two chests", roof.size()).is(2);
        t.shot("on model", car.position(), 6);

        // 门掉了，火把跟着门走，箱子留下
        car.velocity(new Vec3(0, 0, 1), Vec3.ZERO);
        sleep(2);
        t.expect("parts", car.parts().equals(List.of("door")));
        RigidBody door = car.breakOff("door");
        sleep(3);
        t.expect("door tag", door.tag().equals("test:car#door"));
        t.expect("door keeps speed", door.velocity().z).near(1, 0.1);
        t.expect("torch left with door", door.pieces().size() == 1 && door.pieces().get(0).size() == 1);
        t.expect("roof stays", car.pieces().size() == 1 && car.pieces().get(0).size() == 2);
        t.expect("no parts left", car.parts().isEmpty());
        t.expect("can't break twice", car.breakOff("door") == null);
        sleep(20);
        t.shot("door off", car.position(), 6);
        door.close();
        car.close();
    }

    /** 挨打：近战、箭和爆炸都说得出是哪个零件，爆炸炸得掉船上的方块。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void damage(TestSite t) {
        var spec = Bodies.create(this, t.level(), new Colliders.Shape(List.of(
                new Colliders.Box(new Pose(Vec3.ZERO), new Vec3(2, 2, 2)), new Colliders.Box(new Pose(new Vec3(1.2, 0, 0)), new Vec3(0.3, 1.5, 1.5)))));
        spec.parts = new String[]{"", "panel"};
        RigidBody body = spec.at(t.at(0, 2, 0)).mass(20).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        Map<String, Double> hurt = new HashMap<>();
        body.onDamage(this, d -> hurt.merge(d.part(), d.amount(), Double::sum));
        TestPlayer p = t.player(4, 1, 0);
        p.give(new ItemStack(Items.IRON_SWORD));
        sleep(20);
        p.punch(body, "panel");
        t.expect("sword", hurt.getOrDefault("panel", 0.0)).near(6, 0.5);
        t.expect("body untouched", !hurt.containsKey(""));
        hurt.clear();
        BlockPiece top = body.piece(new Pose(new Vec3(-1, 1, -1)));
        top.set(c(0, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        top.set(c(1, 0, 1), Blocks.OBSIDIAN.defaultBlockState());
        sleep(2);
        Vec3 at = body.pose().world(new Vec3(-0.5, 2.6, -0.5));
        t.level().explode(null, at.x, at.y, at.z, 3, net.minecraft.world.level.Level.ExplosionInteraction.TNT);
        sleep(3);
        t.expect("planks blown away", top.get(c(0, 0, 0)).isAir());
        t.expect("obsidian survives", top.get(c(1, 0, 1)).is(Blocks.OBSIDIAN));
        t.expect("explosion hurts both", hurt.size()).is(2);
        body.close();
    }

    /** 挖得动的模型零件：硬度和工具照指定的方块，掉东西；没指定的挖不动。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void breakableParts(TestSite t) {
        RigidBody body = Bodies.create(this, t.level(), new Colliders.Shape(List.of(new Colliders.Box(new Pose(Vec3.ZERO), new Vec3(1, 1, 1))))).mass(5).at(t.at(0, 2, 0)).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        body.mount("lamp", new Pose(new Vec3(0, 1, 0)), p -> p.look(Blocks.STONE.defaultBlockState()).breakable(Blocks.STONE.defaultBlockState(), new ItemStack(Items.EMERALD)).box(Vec3.ZERO, new Vec3(0.4, 1, 0.4), 1));
        body.piece(new Pose(new Vec3(-0.5, 1.5, -0.5))).set(c(0, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        TestPlayer p = t.player(2, 0, 0), other = t.player(-2, 0, 0);
        p.mode(GameType.SURVIVAL);
        other.mode(GameType.SURVIVAL);
        p.give(new ItemStack(Items.IRON_PICKAXE));
        other.give(new ItemStack(Items.NETHERITE_PICKAXE));
        sleep(20);
        other.dig(body, "");
        sleep(40);
        t.expect("body can't be dug", body.active());
        p.dig(body, "lamp");
        sleep(3);
        t.expect("not instant", body.parts().contains("lamp"));
        sleep(30);
        t.expect("lamp dug", body.parts().isEmpty() && body.active());
        t.expect("drops", t.level().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(t.at(0, 2, 0), 8, 8, 8)).stream().anyMatch(i -> i.getItem().is(Items.EMERALD)) || p.raw().getInventory().contains(new ItemStack(Items.EMERALD)) || other.raw().getInventory().contains(new ItemStack(Items.EMERALD)));
        t.expect("deck block stays", body.pieces().size()).is(1);
        body.close();
    }

    /** 站在船上，原版知道脚下是什么：脚步声、踩压力板。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void underFoot(TestSite t) {
        RigidBody ship = ship(t, 3);
        BlockPiece deck = ship.pieces().get(0);
        deck.set(c(-2, 1, -1), Blocks.OAK_PRESSURE_PLATE.defaultBlockState());
        TestPlayer p = t.player(1, 3.6, 0);
        sleep(10);
        t.expect("standing on planks", p.raw().getBlockStateOn().is(Blocks.OAK_PLANKS));
        t.expect("position is aboard", p.raw().getOnPos().equals(deck.at(deck.cell(p.raw().getOnPos()))));
        if (t.eye() != null) {   // 旁边的真客户端听得到脚步
            t.shot("walk", ship.position().add(4, 3, 4), ship.position());
            t.sounds().clear();
            p.look(p.raw().getEyePosition().add(0, 0, -4));
            p.press(TestPlayer.Key.FORWARD);
            sleep(12);
            p.releaseAll();
            sleep(5);
            t.expect("footsteps on wood", t.sounds().contains("minecraft:block.wood.step"));
        }
        p.teleport(deck.world(c(-2, 1, -1)).add(0, -0.4, 0));
        sleep(3);
        t.expect("plate pressed", deck.get(c(-2, 1, -1)).getValue(net.minecraft.world.level.block.PressurePlateBlock.POWERED));
        p.teleport(t.at(9, 0, 9));
        sleep(40);
        t.expect("plate released", !deck.get(c(-2, 1, -1)).getValue(net.minecraft.world.level.block.PressurePlateBlock.POWERED));
    }

    /** 只带一个方块位置就去玩家的世界找方块的代码（模组界面、告示牌），也要找得到船上的。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void foundFromRealWorld(TestSite t) {
        RigidBody ship = ship(t, 3);
        BlockPiece deck = ship.pieces().get(0);
        TestPlayer p = t.player(1, 3.6, 0);
        sleep(5);
        BlockPos chest = deck.at(c(2, 1, 2));
        var real = t.level();
        t.expect("loaded", real.isLoaded(chest));
        t.expect("same block entity", real.getBlockEntity(chest) != null && real.getBlockEntity(chest) == deck.level().getBlockEntity(chest));
        t.expect("reach", p.raw().canInteractWithBlock(chest, 1));
        BlockPos sign = c(-1, 1, 0);
        p.give(new ItemStack(Items.OAK_SIGN));
        p.use(deck, sign.below(), Direction.UP);
        var e = (net.minecraft.world.level.block.entity.SignBlockEntity) deck.level().getBlockEntity(deck.at(sign));
        t.expect("sign placed, player may edit", p.raw().getUUID().equals(e.getPlayerWhoMayEdit()));
        sleep(3);
        t.expect("still editing", e.getPlayerWhoMayEdit() != null);
        p.raw().connection.handleSignUpdate(new net.minecraft.network.protocol.game.ServerboundSignUpdatePacket(deck.at(sign), true, "hello", "", "", ""));
        sleep(3);
        t.expect("text", e.getFrontText().getMessage(0, false).getString().equals("hello"));
        p.teleport(t.at(-11, 0, -11));
        t.expect("too far", !p.raw().canInteractWithBlock(chest, 1));
    }

    /** 退出重进：方块、箱子里的东西、零件、外观都在，机器接着跑。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void savedAndBack(TestSite t) {
        RigidBody ship = ship(t, 4);
        ship.data().putInt("x", 7);
        BlockPiece deck = ship.pieces().get(0);
        BlockPos chest = c(2, 1, 2), furnace = c(0, 1, 0);
        ((Container) deck.level().getBlockEntity(deck.at(chest))).setItem(5, new ItemStack(Items.DIAMOND, 3));
        deck.set(furnace, Blocks.FURNACE.defaultBlockState());
        Container f = (Container) deck.level().getBlockEntity(deck.at(furnace));
        f.setItem(0, new ItemStack(Items.RAW_IRON, 2));
        f.setItem(1, new ItemStack(Items.COAL, 1));
        var spec = Bodies.create(this, t.level(), new Colliders.Shape(List.of(
                new Colliders.Box(new Pose(Vec3.ZERO), new Vec3(1, 1, 1)), new Colliders.Box(new Pose(new Vec3(0.6, 0, 0)), new Vec3(0.2, 1, 1)))));
        spec.parts = new String[]{"", "panel"};
        com.gaodynasty.gdynworld.internal.physics.backend.BodySpec.of(spec).looks.put("panel", com.gaodynasty.gdynworld.internal.physics.backend.PartLook.of(Blocks.GOLD_BLOCK.defaultBlockState()));
        spec.at(t.at(0, 8, 0)).mass(6).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).keep("test:box").spawn();
        sleep(120);
        double mass = ship.mass();
        Vec3 at = ship.position();
        int burn = f.getItem(0).getCount();
        t.reopen();
        t.expect("old handle is dead", !ship.active());
        sleep(15);
        RigidBody back = Bodies.kept(t.level(), "test:ship").stream().filter(b -> b.position().distanceTo(at) < 1).findFirst().get();
        BlockPiece again = back.pieces().get(0);
        t.expect("same mass", back.mass()).near(mass, 1e-3);
        t.expect("same place", back.position().distanceTo(at)).below(0.01);
        t.expect("data", back.data().getInt("x")).is(7);
        t.expect("blocks", again.size()).is(deck().size() + 1);
        t.expect("torch", again.get(c(0, 1, -3)).is(Blocks.WALL_TORCH));
        t.expect("diamonds", ((Container) again.level().getBlockEntity(again.at(chest))).getItem(5).getCount()).is(3);
        t.expect("was smelting", burn).is(2);
        sleep(320);
        t.expect("furnace goes on", ((Container) again.level().getBlockEntity(again.at(furnace))).getItem(2).getCount()).is(2);
        RigidBody box = Bodies.kept(t.level(), "test:box").stream().filter(b -> b.position().distanceTo(t.at(0, 8, 0)) < 1).findFirst().get();
        t.expect("part name", box.parts().equals(List.of("panel")));
        RigidBody off = box.breakOff("panel");
        t.expect("part breaks after reload", off != null && box.parts().isEmpty());
    }

    /** 真客户端的准星和左右键，只在 --view 时跑。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 900)
    @Coroutine
    public void realHands(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        RigidBody ship = ship(t, 3);
        ship.velocity(new Vec3(0.2, 0, 0), Vec3.ZERO);
        BlockPiece deck = ship.pieces().get(0);
        // 船后面放一堵墙：准星要停在船上，不能点到墙
        t.fill(-8, 0, -8, 8, 8, -8, Blocks.STONE.defaultBlockState());
        me.setGameMode(GameType.CREATIVE);
        me.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.GOLD_BLOCK, 9));
        sleep(10);
        Vec3 eye = deck.world(c(1, 3, 1)), top = deck.pose().world(new Vec3(1.5, 1, -1.5));
        t.press(eye, top, false, 1);
        sleep(15);
        t.expect("real right click places", deck.get(c(1, 1, -2)).is(Blocks.GOLD_BLOCK));
        // 中键：没有一行代码是给它写的，准星指得到就行
        t.pick(deck.world(c(-1, 3, 1)), deck.pose().world(new Vec3(-0.5, 1, 0.5)));
        sleep(10);
        t.expect("real middle click picks", me.getMainHandItem().is(Items.OAK_PLANKS));
        t.press(deck.world(c(-2, 3, 1)), deck.pose().world(new Vec3(-1.5, 1.2, 2.5)), false, 1);
        sleep(15);
        t.expect("real right click pulls lever", deck.get(c(-3, 1, 2)).getValue(RedstoneLampBlock.LIT));
        me.setGameMode(GameType.SURVIVAL);
        me.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        ship.velocity(Vec3.ZERO, Vec3.ZERO);
        sleep(5);
        // 悬空挖得慢五倍，和原版一样
        t.press(deck.world(c(0, 3, 0)), deck.world(c(1, 1, -2)), true, 200);
        sleep(8);
        t.shot("cracks", deck.world(c(0, 3, 0)), deck.world(c(1, 1, -2)));
        sleep(200);
        t.expect("real left click digs", deck.get(c(1, 1, -2)).isAir());
        t.expect("wall untouched", t.level().getBlockState(t.block(0, 3, -8)).is(Blocks.STONE));
        // 告示牌：编辑界面在客户端打开
        me.setGameMode(GameType.CREATIVE);
        me.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_SIGN));
        sleep(3);
        t.press(deck.world(c(0, 3, 1)), deck.pose().world(new Vec3(0.5, 1, -0.5)), false, 1);
        sleep(15);
        t.expect("client opened the sign screen", t.screens().stream().anyMatch(x -> x.contains("SignEdit")));
        // 模型零件
        me.setGameMode(GameType.CREATIVE);
        me.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        RigidBody box = Bodies.create(this, t.level(), new Colliders.Shape(List.of(new Colliders.Box(new Pose(Vec3.ZERO), new Vec3(1, 1, 1))))).mass(5).at(t.at(0, 6, 4)).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        int[] touched = new int[2];
        box.onTouch(this, h -> touched[h.attack() ? 0 : 1]++);
        sleep(5);
        t.press(t.at(0, 6, 7), box.position(), true, 2);   // 按住会隔几刻再算一次，和原版一样
        sleep(15);
        t.press(t.at(0, 6, 7), box.position(), false, 2);
        sleep(25);
        t.expect("left once", touched[0]).is(1);
        t.expect("right once", touched[1]).is(1);
        box.close();
        // 挖得动的模型零件：原版黑框、裂纹、中键
        RigidBody pole = Bodies.create(this, t.level(), new Colliders.Shape(List.of(new Colliders.Box(new Pose(Vec3.ZERO, new Quaterniond().rotateZ(0.4)), new Vec3(0.6, 2, 0.6)))))
                .mass(5).at(t.at(6, 3, 6)).gravityScale(0).look(Blocks.STONE.defaultBlockState()).breakable(Blocks.STONE.defaultBlockState(), new ItemStack(Items.DIAMOND)).spawn();
        sleep(5);
        t.pick(t.at(6, 3, 9), pole.position());
        sleep(10);
        t.expect("pick a model", me.getMainHandItem().is(Items.DIAMOND));
        me.setGameMode(GameType.SURVIVAL);
        me.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.WOODEN_PICKAXE));
        t.press(t.at(6, 3, 9), pole.position(), true, 170);
        sleep(75);
        t.shot("model cracks", t.at(6, 3, 9), pole.position());
        sleep(110);
        t.expect("model dug", !pole.active());
        t.expect("model drops", t.level().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(t.at(6, 2, 6), 6, 8, 6)).stream().anyMatch(i -> i.getItem().is(Items.DIAMOND))
                || me.getInventory().contains(new ItemStack(Items.DIAMOND)));
        me.setGameMode(GameType.SPECTATOR);
    }
}
