package world;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.*;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import java.io.*;
import java.util.*;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 闲着的漏斗、读写存档里的大数组、成堆的经验球和掉落物。 */
public class IdleTest extends ScriptTest {
    private static double hoppers(TestSite t, List<BlockPos> at, int rounds) {
        long before = System.nanoTime();
        for (int i = 0; i < rounds; i++) for (BlockPos p : at)
            if (t.level().getBlockEntity(p) instanceof HopperBlockEntity h) HopperBlockEntity.pushItemsTick(t.level(), p, h.getBlockState(), h);
        return (System.nanoTime() - before) / 1e6 / rounds;
    }

    @Test(sizeX = 40, sizeZ = 40, timeout = 1000)
    @Coroutine
    public void idleHoppers(TestSite t) {
        var at = new ArrayList<BlockPos>();
        for (int x = -15; x < 15; x++) for (int z = -15; z < 15; z++) {
            t.set(x, 1, z, Blocks.HOPPER.defaultBlockState());
            at.add(t.block(x, 1, z));
        }
        sleep(5);
        hoppers(t, at, 60);
        t.note("900 empty hoppers, ms", hoppers(t, at, 60));
        for (int i = 0; i < 200; i++) {
            Mob m = t.spawn(EntityType.PIG, i % 20 - 10, 2, i / 20 * 2 - 10);
            m.setNoAi(true);
        }
        sleep(5);
        t.note("with 200 pigs around, ms", hoppers(t, at, 60));
    }

    @Test
    public void arrays(TestSite t) throws IOException {
        CompoundTag tag = new CompoundTag();
        var r = new Random(1);
        for (int i = 0; i < 24; i++) {
            tag.putLongArray("s" + i, r.longs(i % 2 == 0 ? 256 : 1024).toArray());
            tag.putIntArray("i" + i, r.ints(64).toArray());
        }
        double[] ms = new double[2];
        for (int round = 0; round < 400; round++) {
            var out = new ByteArrayOutputStream();
            long a = System.nanoTime();
            NbtIo.write(tag, new DataOutputStream(new BufferedOutputStream(out)));
            var o = new ByteArrayOutputStream();
            var d = new DataOutputStream(new BufferedOutputStream(o));
            NbtIo.write(tag, d);
            d.flush();
            long b = System.nanoTime();
            CompoundTag back = NbtIo.read(new DataInputStream(new BufferedInputStream(new ByteArrayInputStream(o.toByteArray()))));
            long c = System.nanoTime();
            if (round == 0) t.expect("reads back the same", back.equals(tag) ? 1 : 0).is(1);
            if (round >= 200) {
                ms[0] += (b - a) / 1e6 / 400;
                ms[1] += (c - b) / 1e6 / 200;
            }
        }
        t.note("write / read one chunk's arrays, ms", String.format("%.3f / %.3f", ms[0], ms[1]));
    }

    @Test(sizeX = 24, sizeZ = 24, timeout = 1000)
    @Coroutine
    public void heaps(TestSite t) {
        int total = 0;
        var r = new Random(2);
        for (int i = 0; i < 1200; i++) {
            int v = 1 + r.nextInt(7);
            total += v;
            var e = new ExperienceOrb(t.level(), t.at(r.nextDouble() * 10 - 5, 1.5, r.nextDouble() * 10 - 5).x, t.at(0, 1.5, 0).y, t.at(0, 0, r.nextDouble() * 10 - 5).z, v);
            t.level().addFreshEntity(e);
        }
        Item[] kinds = {Items.DIRT, Items.COBBLESTONE, Items.OAK_LOG, Items.IRON_INGOT};
        for (int i = 0; i < 1200; i++) {
            var p = t.at(r.nextDouble() * 10 - 5, 1.5, r.nextDouble() * 10 - 5);
            t.level().addFreshEntity(new ItemEntity(t.level(), p.x, p.y, p.z, new ItemStack(kinds[i % 4])));
        }
        sleep(120);
        var orbs = t.level().getEntitiesOfClass(ExperienceOrb.class, new net.minecraft.world.phys.AABB(t.block(0, 0, 0)).inflate(14));
        var items = t.level().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(t.block(0, 0, 0)).inflate(14));
        t.note("orbs, items left of 1200 each", orbs.size() + ", " + items.size());
        int sum = 0, pieces = 0;
        for (var o : orbs) {
            var c = new CompoundTag();
            o.addAdditionalSaveData(c);
            sum += c.getShort("Value") * c.getInt("Count");
        }
        for (var i : items) pieces += i.getItem().getCount();
        t.expect("experience", sum).between(total, total);
        t.expect("pieces", pieces).between(1200, 1200);
        orbs.forEach(Entity::discard);
        items.forEach(Entity::discard);
    }

    /** 漏斗照样从上面的运输矿车、掉落物里拿。 */
    @Test(timeout = 400)
    @Coroutine
    public void hopperStillWorks(TestSite t) {
        t.set(0, 0, 0, Blocks.HOPPER.defaultBlockState());
        t.set(4, 0, 0, Blocks.HOPPER.defaultBlockState());
        var cart = t.spawn(EntityType.CHEST_MINECART, 0, 1, 0);
        cart.setNoGravity(true);
        cart.setItem(3, new ItemStack(Items.DIRT, 5));
        var p = t.at(4, 1.2, 0);
        t.level().addFreshEntity(new ItemEntity(t.level(), p.x, p.y, p.z, new ItemStack(Items.COBBLESTONE, 7)));
        sleep(80);
        int[] got = new int[2];
        for (int k = 0; k < 2; k++) if (t.level().getBlockEntity(t.block(k * 4, 0, 0)) instanceof HopperBlockEntity h)
            for (int i = 0; i < h.getContainerSize(); i++) got[k] += h.getItem(i).getCount();
        t.expect("from the cart", got[0]).is(5);
        t.expect("from the ground", got[1]).is(7);
    }

    // GameTestServer.waitUntilNextTick 只执行任务。按实际服务端截止时间等待，
    // 不能固定睡 50 ms，否则会把要测的补刻也一起抹掉。
    private static void waitForDeadline(net.minecraft.server.MinecraftServer server) {
        long deadline = server.getNextTickTime();
        server.managedBlock(() -> net.minecraft.Util.getNanos() >= deadline);
    }

    /** 卡一秒以后，接下来 600 ms 里跑了几刻。 */
    @Test(timeout = 400)
    @Coroutine
    public void stutter(TestSite t) {
        int original = GdynServerConfig.catchUp();
        own(() -> GdynServerConfig.setCatchUp(original));
        var server = t.level().getServer();
        // 快跑的测试服积累了未来的截止时间。原版 sprint 的第一刻会重新对时。
        server.tickRateManager().requestGameToSprint(1);
        sleep(1);
        int[] ran = new int[2];
        for (int k = 0; k < 2; k++) {
            GdynServerConfig.setCatchUp(k == 0 ? 20 : 5);
            for (int i = 0; i < 20; i++) {
                waitForDeadline(server);
                sleep(1);
            }
            try { Thread.sleep(1000); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            long until = System.nanoTime() + 600_000_000L;
            while (System.nanoTime() < until) {
                waitForDeadline(server);
                sleep(1);
                ran[k]++;
            }
        }
        t.note("ticks in the 0.6 s after a stutter, 20 / 5", ran[0] + " / " + ran[1]);
        t.expect("fewer", ran[0] - ran[1]).above(8);
    }
}
