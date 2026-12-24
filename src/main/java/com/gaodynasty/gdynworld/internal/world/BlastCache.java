package com.gaodynasty.gdynworld.internal.world;

import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * 一次爆炸要从中心往外打一千多条射线，周围每个实体再打几十条，反复问同一小片方块。这里把那一小片记下来，结果和原版完全一样。
 * 爆炸途中有方块变了（炸死的生物又引爆了别的）就全部重新问。
 */
public final class BlastCache {
    private static final int MOST = 80;
    private static final byte UNKNOWN = 0, EMPTY = 1, FULL = 2, ODD = 3;
    // 只在服务端主线程
    private static final ArrayDeque<BlastCache> IDLE = new ArrayDeque<>();
    private static @Nullable BlastCache current;
    private static int changes;

    private ServerLevel level;
    private int x0, y0, z0, side, seen;
    private BlockState[] states = new BlockState[0];
    private byte[] shapes = new byte[0];
    private @Nullable BlastCache outer;
    private boolean ships;
    // 同一个实体露出多少，原版算伤害、算击退各问一次
    private @Nullable Entity last;
    private @Nullable AABB lastBox;
    private float lastSeen;

    private BlastCache() {}

    /** 方块变了。 */
    public static void changed() {
        changes++;
    }

    public static void begin(Level level, double x, double y, double z, float radius) {
        if (!(level instanceof ServerLevel s) || Thread.currentThread() != s.getServer().getRunningThread()) return;
        int half = (int) Math.ceil(radius * 2) + 3, side = half * 2 + 1;
        BlastCache c = IDLE.isEmpty() ? new BlastCache() : IDLE.pop();
        c.outer = current;
        current = c;
        c.level = s;
        c.side = side > MOST || side < 0 ? 0 : side;
        c.x0 = (int) Math.floor(x) - half;
        c.y0 = (int) Math.floor(y) - half;
        c.z0 = (int) Math.floor(z) - half;
        int n = c.side * c.side * c.side;
        if (c.shapes.length < n) {
            c.shapes = new byte[n];
            c.states = new BlockState[n];
        }
        c.ships = !FarZone.ships(s).isEmpty() || !FarZone.bodies(s).isEmpty();
        c.clear();
    }

    public static void end(Level level) {
        BlastCache c = current;
        if (c == null || c.level != level || Thread.currentThread() != c.level.getServer().getRunningThread()) return;
        current = c.outer;
        c.outer = null;
        c.level = null;
        c.last = null;
        if (c.shapes.length > 40 * 40 * 40) return;   // 特大的不留
        Arrays.fill(c.states, null);
        if (IDLE.size() < 4) IDLE.push(c);
    }

    private void clear() {
        int n = side * side * side;
        Arrays.fill(states, 0, n, null);
        Arrays.fill(shapes, 0, n, UNKNOWN);
        last = null;
        seen = changes;
    }

    private static @Nullable BlastCache of(Level level) {
        BlastCache c = current;
        if (c == null || c.level != level || c.side == 0) return null;
        if (c.seen != changes) c.clear();
        return c;
    }

    private int index(BlockPos p) {
        int x = p.getX() - x0, y = p.getY() - y0, z = p.getZ() - z0;
        return x < 0 || y < 0 || z < 0 || x >= side || y >= side || z >= side ? -1 : (y * side + z) * side + x;
    }

    private BlockState at(int i, BlockPos p) {
        BlockState s = states[i];
        return s != null ? s : (states[i] = level.getBlockState(p));
    }

    /** 没在爆炸里、超出记的范围返回 null。 */
    public static @Nullable BlockState state(Level level, BlockPos p) {
        BlastCache c = of(level);
        int i = c == null ? -1 : c.index(p);
        return i < 0 ? null : c.at(i, p);
    }

    private byte shape(BlockPos p) {
        int i = index(p);
        if (i < 0) return ODD;
        byte b = shapes[i];
        if (b != UNKNOWN) return b;
        BlockState s = at(i, p);
        if (s.isAir()) b = EMPTY;
        else if (s.getBlock().hasDynamicShape()) b = ODD;
        else if (s.isCollisionShapeFullBlock(level, p)) b = FULL;
        else b = s.getCollisionShape(level, p).isEmpty() ? EMPTY : ODD;
        return shapes[i] = b;
    }

    /** 挡住 1，没挡 0，要按原版细算 -1。 */
    public static int blocked(Level level, ClipContext ray) {
        BlastCache c = of(level);
        if (c == null) return -1;
        int r = BlockGetter.traverseBlocks(ray.getFrom(), ray.getTo(), c, (k, p) -> {
            byte b = k.shape(p);
            return b == EMPTY ? null : b == FULL ? 1 : -1;
        }, k -> 0);
        return r == 0 && c.ships ? -1 : r;
    }

    /** 刚算过的同一个实体，没有返回 -1。 */
    public static float remembered(Entity e, Vec3 from) {
        BlastCache c = of(e.level());
        return c != null && c.last == e && e.getBoundingBox().equals(c.lastBox) && from.equals(c.lastFrom) ? c.lastSeen : -1;
    }

    private @Nullable Vec3 lastFrom;

    public static void remember(Entity e, Vec3 from, float seen) {
        BlastCache c = of(e.level());
        if (c == null) return;
        c.last = e;
        c.lastBox = e.getBoundingBox();
        c.lastFrom = from;
        c.lastSeen = seen;
    }
}
