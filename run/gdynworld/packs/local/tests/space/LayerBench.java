package space;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceBlocks;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 1/16 错位的层：附近有很多层时，走路碰撞、准星、找挨着的方块各要多久；很多层一起挂着跑要多久。 */
public class LayerBench extends ScriptTest {
    /** 一层：错开几个 1/16，自己的方块。 */
    static final class Layer {
        final int dx, dy, dz;
        final Long2ObjectOpenHashMap<BlockState> cells = new Long2ObjectOpenHashMap<>();
        int x0 = 1 << 28, y0 = 1 << 28, z0 = 1 << 28, x1 = -1 << 28, y1 = -1 << 28, z1 = -1 << 28;

        Layer(int dx, int dy, int dz) {
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
        }

        void put(int x, int y, int z, BlockState s) {
            cells.put(BlockPos.asLong(x, y, z), s);
            x0 = Math.min(x0, x); y0 = Math.min(y0, y); z0 = Math.min(z0, z);
            x1 = Math.max(x1, x); y1 = Math.max(y1, y); z1 = Math.max(z1, z);
        }
    }

    /** 按世界区段记着附近有哪些层。 */
    static final class Index {
        final Long2ObjectOpenHashMap<List<Layer>> sections = new Long2ObjectOpenHashMap<>();

        void add(Layer l) {
            for (int x = l.x0 >> 4; x <= l.x1 + 1 >> 4; x++) for (int y = l.y0 >> 4; y <= l.y1 + 1 >> 4; y++) for (int z = l.z0 >> 4; z <= l.z1 + 1 >> 4; z++)
                sections.computeIfAbsent(SectionPos.asLong(x, y, z), k -> new ArrayList<>()).add(l);
        }

        List<Layer> near(AABB b) {
            int ax = (int) Math.floor(b.minX) >> 4, ay = (int) Math.floor(b.minY) >> 4, az = (int) Math.floor(b.minZ) >> 4;
            int bx = (int) Math.floor(b.maxX) >> 4, by = (int) Math.floor(b.maxY) >> 4, bz = (int) Math.floor(b.maxZ) >> 4;
            if (ax == bx && ay == by && az == bz) return sections.getOrDefault(SectionPos.asLong(ax, ay, az), List.of());
            var out = new java.util.LinkedHashSet<Layer>();
            for (int x = ax; x <= bx; x++) for (int y = ay; y <= by; y++) for (int z = az; z <= bz; z++) out.addAll(sections.getOrDefault(SectionPos.asLong(x, y, z), List.of()));
            return List.copyOf(out);
        }

        int collide(AABB b, List<VoxelShape> out) {
            for (Layer l : near(b)) {
                double ox = l.dx / 16.0, oy = l.dy / 16.0, oz = l.dz / 16.0;
                int ax = Math.max(l.x0, (int) Math.floor(b.minX - ox)), bx = Math.min(l.x1, (int) Math.floor(b.maxX - ox));
                int ay = Math.max(l.y0, (int) Math.floor(b.minY - oy) - 1), by = Math.min(l.y1, (int) Math.floor(b.maxY - oy));
                int az = Math.max(l.z0, (int) Math.floor(b.minZ - oz)), bz = Math.min(l.z1, (int) Math.floor(b.maxZ - oz));
                for (int x = ax; x <= bx; x++) for (int y = ay; y <= by; y++) for (int z = az; z <= bz; z++) {
                    BlockState s = l.cells.get(BlockPos.asLong(x, y, z));
                    if (s == null) continue;
                    VoxelShape v = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                    if (!v.isEmpty() && v.bounds().move(x + ox, y + oy, z + oz).intersects(b)) out.add(v.move(x + ox, y + oy, z + oz));
                }
            }
            return out.size();
        }

        double ray(Vec3 a, Vec3 b) {
            double best = 1;
            for (Layer l : near(new AABB(a, b))) {
                double ox = l.dx / 16.0, oy = l.dy / 16.0, oz = l.dz / 16.0;
                Vec3 p = a.subtract(ox, oy, oz), q = b.subtract(ox, oy, oz);
                if (new AABB(l.x0, l.y0, l.z0, l.x1 + 1, l.y1 + 1, l.z1 + 1).clip(p, q).isEmpty() && !(p.x >= l.x0 && p.x <= l.x1 + 1 && p.y >= l.y0 && p.y <= l.y1 + 1 && p.z >= l.z0 && p.z <= l.z1 + 1)) continue;
                double t = net.minecraft.world.level.BlockGetter.traverseBlocks(p, q, l, (c, at) -> {
                    BlockState s = c.cells.get(at.asLong());
                    if (s == null) return null;
                    var hit = s.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).clip(p, q, at);
                    return hit == null ? null : hit.getLocation().distanceTo(p) / q.distanceTo(p);
                }, c -> 1.0);
                best = Math.min(best, t);
            }
            return best;
        }

        /** 一格的六面各挨着别的层的哪些格，接触了多少（1/256 面）。 */
        int contacts(Layer me, int x, int y, int z, int[] area) {
            int n = 0;
            int mx = x * 16 + me.dx, my = y * 16 + me.dy, mz = z * 16 + me.dz;
            for (Layer l : near(new AABB(mx / 16.0 - 0.1, my / 16.0 - 0.1, mz / 16.0 - 0.1, mx / 16.0 + 1.1, my / 16.0 + 1.1, mz / 16.0 + 1.1))) {
                if (l == me) continue;
                for (Direction d : Direction.values()) {
                    int cx = mx + d.getStepX() * 16 - l.dx, cy = my + d.getStepY() * 16 - l.dy, cz = mz + d.getStepZ() * 16 - l.dz;
                    // 朝外那个方向要正好贴着，另外两个方向可以错开
                    int out = switch (d.getAxis()) { case X -> cx; case Y -> cy; case Z -> cz; };
                    if ((out & 15) != 0) continue;
                    for (int i = 0; i < 4; i++) {
                        int u = i & 1, v = i >> 1;
                        int gx = d.getAxis() == Direction.Axis.X ? cx >> 4 : (cx >> 4) + u;
                        int gy = d.getAxis() == Direction.Axis.Y ? cy >> 4 : (cy >> 4) + (d.getAxis() == Direction.Axis.X ? u : v);
                        int gz = d.getAxis() == Direction.Axis.Z ? cz >> 4 : (cz >> 4) + v;
                        int wx = d.getAxis() == Direction.Axis.X ? 16 : 16 - Math.abs(cx - gx * 16), wy = d.getAxis() == Direction.Axis.Y ? 16 : 16 - Math.abs(cy - gy * 16), wz = d.getAxis() == Direction.Axis.Z ? 16 : 16 - Math.abs(cz - gz * 16);
                        if (wx <= 0 || wy <= 0 || wz <= 0 || !l.cells.containsKey(BlockPos.asLong(gx, gy, gz))) continue;
                        area[d.ordinal()] += wx * wy * wz / 16;
                        n++;
                    }
                }
            }
            return n;
        }
    }

    interface Work { int run(int i); }

    /** 每次多少微秒：热身后跑 5 遍取中间那遍。 */
    static double micros(int times, Work w) {
        double[] all = new double[5];
        int sum = 0;
        for (int i = 0; i < times * 3; i++) sum += w.run(i % times);
        for (int k = 0; k < 5; k++) {
            long at = System.nanoTime();
            for (int i = 0; i < times; i++) sum += w.run(i);
            all[k] = (System.nanoTime() - at) / 1e3 / times;
        }
        java.util.Arrays.sort(all);
        if (sum == 42424242) System.out.println(sum);
        return all[2];
    }

    @Test(sizeX = 40, sizeZ = 40, timeout = 4000, values = {1, 16, 64, 256, 1024})
    @Coroutine
    public void nearby(TestSite t, double layers) {
        var level = t.level();
        t.fill(-18, -1, -18, 18, -1, 18, Blocks.STONE.defaultBlockState());
        sleep(2);
        BlockPos o = t.block(0, 0, 0);
        BlockState[] kinds = {Blocks.STONE.defaultBlockState(), Blocks.OAK_STAIRS.defaultBlockState(), Blocks.OAK_FENCE.defaultBlockState(), Blocks.CHEST.defaultBlockState()};
        Random r = new Random(5);
        // 平均每个玩家周围 16 格见方里就挤着这么多层，每层一小片 4×4
        Index index = new Index();
        List<Layer> all = new ArrayList<>();
        for (int i = 0; i < layers; i++) {
            int off = 1 + i % 4095;
            Layer l = new Layer(off & 15, off >> 4 & 15, off >> 8 & 15);
            int x = o.getX() + r.nextInt(-8, 5), y = o.getY() + r.nextInt(0, 5), z = o.getZ() + r.nextInt(-8, 5);
            for (int k = 0; k < 16; k++) l.put(x + (k & 3), y, z + (k >> 2), kinds[r.nextInt(4)]);
            index.add(l);
            all.add(l);
        }
        AABB[] boxes = new AABB[2000];
        Vec3[] from = new Vec3[2000], to = new Vec3[2000];
        for (int i = 0; i < 2000; i++) {
            Vec3 p = new Vec3(o.getX() + r.nextDouble(-7, 7), o.getY() - 0.01, o.getZ() + r.nextDouble(-7, 7));
            boxes[i] = new AABB(p.x - 0.3, p.y, p.z - 0.3, p.x + 0.3, p.y + 1.8, p.z + 0.3).expandTowards(0.2, -0.08, 0.1);
            from[i] = p.add(0, 1.62, 0);
            to[i] = from[i].add(Vec3.directionFromRotation(r.nextFloat(-20, 60), r.nextFloat(360)).scale(4.5));
        }
        List<VoxelShape> out = new ArrayList<>();
        t.note("vanilla walk, us", micros(2000, i -> {
            int n = 0;
            for (VoxelShape v : level.getBlockCollisions(null, boxes[i])) n++;
            return n;
        }));
        t.note("layers walk, us", micros(2000, i -> {
            out.clear();
            return index.collide(boxes[i], out);
        }));
        t.note("vanilla aim, us", micros(2000, i -> level.clip(new net.minecraft.world.level.ClipContext(from[i], to[i], net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty())).getBlockPos().getX()));
        t.note("layers aim, us", micros(2000, i -> (int) (index.ray(from[i], to[i]) * 100)));
        int[] area = new int[6];
        t.note("find contacts of one placed block, us", micros(1000, i -> {
            Layer l = all.get(i % all.size());
            return index.contacts(l, l.x0, l.y0, l.z0, area);
        }));
        t.expect("measured", true);
    }

    private static double tick(TestSite t) {
        long[] all = t.level().getServer().getTickTimesNanos().clone();
        java.util.Arrays.sort(all);
        return all[50] / 1e6;
    }

    /** 真的隐藏世界：几百层都挂着，一半有红石时钟在跑。 */
    @Test(timeout = 4000, values = {0, 16, 256, 1024})
    @Coroutine
    public void running(TestSite t, double layers) {
        SpaceLevel hidden = SpaceLevel.of(t.level());
        List<SpaceBlocks> all = new ArrayList<>();
        System.gc();
        sleep(20);
        var rt = Runtime.getRuntime();
        long before = rt.totalMemory() - rt.freeMemory(), at = System.nanoTime();
        for (int i = 0; i < layers; i++) {
            SpaceBlocks s = new SpaceBlocks();
            hidden.attach(s);
            all.add(s);
            BlockPos b = hidden.base(s);
            for (int k = 0; k < 16; k++) hidden.setBlock(b.offset(k & 3, 0, k >> 2), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            if (i % 2 == 0) {
                hidden.setBlock(b.offset(1, 1, 1), Blocks.OBSERVER.defaultBlockState().setValue(net.minecraft.world.level.block.ObserverBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
                hidden.setBlock(b.offset(2, 1, 1), Blocks.OBSERVER.defaultBlockState().setValue(net.minecraft.world.level.block.ObserverBlock.FACING, Direction.WEST), Block.UPDATE_ALL);
            }
            if (i % 128 == 127) sleep(1);
        }
        double made = (System.nanoTime() - at) / 1e6;
        sleep(130);
        t.note("server tick with all attached, ms", tick(t));
        System.gc();
        t.note("memory, KB per layer", layers == 0 ? 0 : (rt.totalMemory() - rt.freeMemory() - before) / 1024 / layers);
        t.note("make, ms per layer (upper bound)", layers == 0 ? 0 : made / layers);
        for (int i = 1; i < all.size(); i += 2) hidden.detach(all.get(i));
        sleep(110);
        t.note("server tick, idle half put away, ms", tick(t));
        for (int i = 0; i < all.size(); i += 2) hidden.detach(all.get(i));
        t.expect("measured", true);
    }
}
