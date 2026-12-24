package space;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceBlocks;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 船上的方块挂到隐藏世界里跑：同一套机器在地面和隐藏世界各放一份，每刻比对每一格方块和方块实体，要完全一样。 */
public class HiddenWorldTest extends ScriptTest {
    // 机器占的范围，跨过船内 0 这条区块边
    private static final BlockPos LOW = new BlockPos(-8, -1, -4), HIGH = new BlockPos(12, 5, 7);

    private static void put(ServerLevel l, BlockPos o, int x, int y, int z, BlockState s) {
        l.setBlockAndUpdate(o.offset(x, y, z), s);
    }

    private static void fill(ServerLevel l, BlockPos o, int x, int y, int z, ItemStack... items) {
        Container c = (Container) l.getBlockEntity(o.offset(x, y, z));
        for (int i = 0; i < items.length; i++) c.setItem(i, items[i]);
    }

    /** 箱子 → 漏斗 → 熔炉 → 漏斗 → 箱子；红石时钟带活塞；水沿槽流；互看的观察者。 */
    private static void build(ServerLevel l, BlockPos o) {
        for (BlockPos p : BlockPos.betweenClosed(LOW.atY(-1), HIGH.atY(-1))) put(l, o, p.getX(), p.getY(), p.getZ(), Blocks.STONE.defaultBlockState());
        // 冶炼线（x 从 -5 到 -1，挨着区块边）
        BlockState down = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN);
        put(l, o, -1, 0, -2, Blocks.CHEST.defaultBlockState());
        put(l, o, -1, 1, -2, down);
        put(l, o, -1, 2, -2, Blocks.FURNACE.defaultBlockState());
        put(l, o, -1, 3, -2, down);
        put(l, o, -1, 4, -2, Blocks.CHEST.defaultBlockState());
        put(l, o, 0, 2, -2, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST));   // 燃料从另一个区块送过来
        put(l, o, 0, 3, -2, Blocks.BARREL.defaultBlockState());
        fill(l, o, -1, 4, -2, new ItemStack(Items.RAW_IRON, 5), new ItemStack(Items.COBBLESTONE, 2));
        fill(l, o, 0, 3, -2, new ItemStack(Items.COAL, 3));
        // 时钟：火把 → 红石线 → 四档中继器 → 熄灭火把
        put(l, o, 2, 0, 0, Blocks.REDSTONE_WIRE.defaultBlockState());
        put(l, o, 2, 0, 1, Blocks.REDSTONE_WIRE.defaultBlockState());
        put(l, o, 2, 0, 2, Blocks.REDSTONE_WIRE.defaultBlockState());
        put(l, o, 1, 0, 2, Blocks.REDSTONE_WIRE.defaultBlockState());
        put(l, o, 0, 0, 2, Blocks.REDSTONE_WIRE.defaultBlockState());
        put(l, o, 3, 0, 2, Blocks.REDSTONE_WIRE.defaultBlockState());
        put(l, o, 4, 0, 2, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.UP));
        put(l, o, 4, 1, 2, Blocks.SLIME_BLOCK.defaultBlockState());
        put(l, o, 5, 1, 2, Blocks.GOLD_BLOCK.defaultBlockState());
        put(l, o, 0, 0, 0, Blocks.IRON_BLOCK.defaultBlockState());
        put(l, o, 0, 0, 1, Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.FACING, Direction.SOUTH).setValue(RepeaterBlock.DELAY, 4));
        // 水槽
        for (int x = -7; x <= 8; x++) {
            put(l, o, x, 0, 4, Blocks.GLASS.defaultBlockState());
            put(l, o, x, 0, 6, Blocks.GLASS.defaultBlockState());
        }
        put(l, o, -7, 0, 5, Blocks.GLASS.defaultBlockState());
        put(l, o, 8, 0, 5, Blocks.GLASS.defaultBlockState());
        // 互看的观察者，一动就停不下来
        put(l, o, 9, 0, 0, Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, Direction.EAST));
        put(l, o, 10, 0, 0, Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, Direction.WEST));
        // 最后一起开动
        put(l, o, -6, 0, 5, Blocks.WATER.defaultBlockState());
        put(l, o, 1, 0, 0, Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(RedstoneWallTorchBlock.FACING, Direction.EAST));
    }

    /** 每格一行：方块状态，加上方块实体的内容（不含坐标）。 */
    private static List<String> look(ServerLevel l, BlockPos o) {
        List<String> out = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(LOW, HIGH)) {
            BlockPos at = o.offset(p);
            BlockState s = l.getBlockState(at);
            BlockEntity e = s.hasBlockEntity() ? l.getBlockEntity(at) : null;
            out.add(p.toShortString() + " " + s + (e == null ? "" : " " + e.saveWithoutMetadata(l.registryAccess())));
        }
        return out;
    }

    private static String diff(List<String> a, List<String> b) {
        for (int i = 0; i < a.size(); i++) if (!a.get(i).equals(b.get(i))) return "ground: " + a.get(i) + "\n hidden: " + b.get(i);
        return null;
    }

    private static int count(ServerLevel l, BlockPos at, Item item) {
        return ((Container) l.getBlockEntity(at)).countItem(item);
    }

    @Test(sizeX = 48, sizeZ = 32, timeout = 2000)
    @Coroutine
    public void sameAsGround(TestSite t) {
        ServerLevel ground = t.level();
        SpaceLevel hidden = SpaceLevel.of(ground);
        SpaceBlocks ship = new SpaceBlocks();
        hidden.attach(ship);
        BlockPos g = t.block(0, 1, 0), h = hidden.base(ship);
        build(ground, g);
        build(hidden, h);
        int moves = 0, blinks = 0;
        BlockState slime = null, seen = null;
        String wrong = null;
        for (int i = 0; i < 1500 && wrong == null; i++) {
            sleep(1);
            wrong = diff(look(ground, g), look(hidden, h));
            BlockState now = hidden.getBlockState(h.offset(4, 2, 2)), eye = hidden.getBlockState(h.offset(9, 0, 0));
            if (now != slime) moves++;
            if (eye != seen) blinks++;
            slime = now;
            seen = eye;
        }
        t.note("piston changes", moves);
        t.note("observer changes", blinks);
        if (wrong != null) t.note("first difference at tick " + t.ticks(), wrong);
        t.expect("same as ground", wrong == null);
        // 两边一样还不够，要真的跑过
        t.expect("iron made", count(hidden, h.offset(-1, 0, -2), Items.IRON_INGOT)).is(5);
        t.expect("stone made", count(hidden, h.offset(-1, 0, -2), Items.STONE)).is(2);
        t.expect("piston moved", moves).above(20);
        t.expect("water flowed", !hidden.getFluidState(h.offset(0, 0, 5)).isEmpty());
        // 船身上那份就是同一份，不用复制回来
        t.expect("ship sees the same", ship.get(new BlockPos(0, 0, 5)) == hidden.getBlockState(h.offset(0, 0, 5)));
        t.expect("spilled", hidden.spilled()).is(0);
        hidden.detach(ship);
    }

    /** 跑到一半收回、停一阵再挂上，要从停下的那一刻接着走，和没停过的一模一样。 */
    @Test(sizeX = 48, sizeZ = 32, timeout = 1200)
    @Coroutine
    public void stopAndGoOn(TestSite t) {
        SpaceLevel hidden = SpaceLevel.of(t.level());
        SpaceBlocks steady = new SpaceBlocks(), stopped = new SpaceBlocks();
        hidden.attach(steady);
        hidden.attach(stopped);
        build(hidden, hidden.base(steady));
        build(hidden, hidden.base(stopped));
        List<List<String>> want = new ArrayList<>();
        String wrong = null;
        int ran = 0, stops = 0;
        for (int i = 0; ran < 700 && wrong == null; i++) {
            sleep(1);
            want.add(look(hidden, hidden.base(steady)));
            List<String> now = look(hidden, hidden.base(stopped));
            wrong = diff(want.get(ran), now);
            ran++;
            // 活塞正在动的那几刻不停：原版自己存盘再读也会差一刻
            if (ran % 90 == 45 + stops && now.stream().noneMatch(s -> s.contains("moving_piston"))) {
                hidden.detach(stopped);
                for (int k = 0; k < 7 + stops; k++) {
                    sleep(1);
                    want.add(look(hidden, hidden.base(steady)));
                }
                hidden.attach(stopped);
                stops++;
            }
        }
        t.note("stops", stops);
        if (wrong != null) t.note("first difference after " + ran, wrong);
        t.expect("goes on where it stopped", wrong == null);
        t.expect("stops", stops).above(2);
        t.expect("iron made", count(hidden, hidden.base(stopped).offset(-1, 0, -2), Items.IRON_INGOT)).above(2);
        hidden.detach(steady);
        hidden.detach(stopped);
    }

    /** 活塞把方块推出原来的范围，船自己跟着长出一段；收回后空的段不留。作物靠随机刻长。 */
    @Test(timeout = 600)
    @Coroutine
    public void growsAndSpreads(TestSite t) {
        SpaceLevel hidden = SpaceLevel.of(t.level());
        SpaceBlocks ship = new SpaceBlocks();
        hidden.attach(ship);
        BlockPos h = hidden.base(ship);
        put(hidden, h, 14, 0, 3, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        put(hidden, h, 15, 0, 3, Blocks.DIAMOND_BLOCK.defaultBlockState());
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            put(hidden, h, x, 8, z, Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
            hidden.setBlock(h.offset(x, 9, z), Blocks.WHEAT.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        put(hidden, h, 14, 1, 3, Blocks.REDSTONE_BLOCK.defaultBlockState());
        sleep(10);
        t.expect("pushed out", ship.get(new BlockPos(16, 0, 3)).is(Blocks.DIAMOND_BLOCK));
        // 测试服默认关掉随机刻，借用一下
        var speed = t.level().getGameRules().getRule(GameRules.RULE_RANDOMTICKING);
        int before = speed.get();
        speed.set(3, null);
        sleep(400);
        speed.set(before, null);
        int grown = 0;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            BlockState s = ship.get(new BlockPos(x, 9, z));
            if (s.is(Blocks.WHEAT) && s.getValue(CropBlock.AGE) > 0) grown++;
        }
        t.expect("wheat grown", grown).above(3);
        hidden.detach(ship);
        t.expect("sections kept", ship.sectionCount()).is(2);
        t.expect("still there", ship.get(new BlockPos(16, 0, 3)).is(Blocks.DIAMOND_BLOCK));
    }

    /** 频繁挂上、收回，和一次改很多格要多久。只记数，门槛等接上刚体后再定。 */
    @Test(timeout = 900)
    @Coroutine
    public void cost(TestSite t) {
        long a = System.nanoTime();
        SpaceLevel hidden = SpaceLevel.of(t.level());
        t.note("get level ms (first test only builds it)", (System.nanoTime() - a) / 1e6);
        List<SpaceBlocks> ships = new ArrayList<>();
        List<Double> on = new ArrayList<>(), off = new ArrayList<>(), again = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            SpaceBlocks s = new SpaceBlocks();
            long t0 = System.nanoTime();
            hidden.attach(s);
            on.add((System.nanoTime() - t0) / 1e6);
            BlockPos h = hidden.base(s);
            for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) hidden.setBlock(h.offset(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
            put(hidden, h, 1, 1, 1, Blocks.CHEST.defaultBlockState());
            put(hidden, h, 2, 1, 1, Blocks.FURNACE.defaultBlockState());
            put(hidden, h, 3, 1, 1, Blocks.HOPPER.defaultBlockState());
            ships.add(s);
        }
        sleep(2);
        for (int round = 0; round < 10; round++) {   // 前几轮 Java 还没热起来，只记最后一轮
            off.clear();
            again.clear();
            for (SpaceBlocks s : ships) {
                long t0 = System.nanoTime();
                hidden.detach(s);
                off.add((System.nanoTime() - t0) / 1e6);
            }
            sleep(1);
            for (SpaceBlocks s : ships) {
                long t0 = System.nanoTime();
                hidden.attach(s);
                again.add((System.nanoTime() - t0) / 1e6);
            }
            sleep(1);
        }
        note(t, "attach new", on);
        note(t, "detach", off);
        note(t, "attach 8x8 deck", again);
        // 一艘船里每刻改 64 格
        BlockPos h = hidden.base(ships.getFirst());
        List<Double> edits = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            BlockState s = (i % 2 == 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
            long t0 = System.nanoTime();
            for (int k = 0; k < 64; k++) hidden.setBlock(h.offset(k % 8, 4 + k / 8, 5), s, 3);
            edits.add((System.nanoTime() - t0) / 1e6);
            sleep(1);
        }
        note(t, "64 edits", edits);
        for (SpaceBlocks s : ships) hidden.detach(s);
        t.expect("contents kept", ships.stream().allMatch(s -> s.entityCount() == 3));
    }

    private static void note(TestSite t, String name, List<Double> ms) {
        var s = ms.stream().sorted().toList();
        t.note(name + " ms, median", s.get(s.size() / 2));
        t.note(name + " ms, worst", s.getLast());
    }
}
