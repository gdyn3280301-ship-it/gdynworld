package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 有效踏面：脚下方块的实际碰撞顶面（半砖 0.5、楼梯、耕地 0.9375、土径……），不是方块格子的整数高度。
 * 鼠标落点、移动目标、排队路点都用同一个规则复核，规划和执行对得上。
 * 栏杆、墙这种碰撞高于一格的不算踏面（原版也跳不上去）；头顶要留出一个人的高度。
 */
public final class Footing {
    /** 站人要的净空（格）。 */
    public static final double HEADROOM = 1.8;
    /** 往上下找踏面的范围（格）。 */
    private static final int SEARCH = 3;

    private Footing() {}

    /** 这一格的碰撞顶面高度（世界 Y）；没碰撞返回 NaN；顶面高于一格（栏杆、墙）也返回 NaN。 */
    public static double top(BlockGetter level, BlockPos pos) {
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return Double.NaN;
        }
        double max = shape.max(Direction.Axis.Y);
        return max > 1.0 + 1e-6 ? Double.NaN : pos.getY() + max;
    }

    /** 站在 {@code feet}（世界坐标）头顶有没有空：从脚往上 HEADROOM 格都没有碰撞。 */
    public static boolean clear(BlockGetter level, Vec3 feet) {
        int x = net.minecraft.util.Mth.floor(feet.x), z = net.minecraft.util.Mth.floor(feet.z);
        for (int y = net.minecraft.util.Mth.floor(feet.y + 1e-3); y < feet.y + HEADROOM; y++) {
            BlockPos p = new BlockPos(x, y, z);
            VoxelShape s = level.getBlockState(p).getCollisionShape(level, p);
            if (!s.isEmpty() && p.getY() + s.max(Direction.Axis.Y) > feet.y + 1e-3 && p.getY() + s.min(Direction.Axis.Y) < feet.y + HEADROOM) {
                return false;
            }
        }
        return true;
    }

    /**
     * 把一个点（鼠标落点、命令目标）落到最近的有效踏面上：同一列从这个点往下找碰撞顶面，找不到就往上找；
     * 头顶不够高的跳过。都没有返回 null。
     */
    @Nullable
    public static Vec3 snap(BlockGetter level, Vec3 at) {
        int x = net.minecraft.util.Mth.floor(at.x), z = net.minecraft.util.Mth.floor(at.z);
        int y0 = net.minecraft.util.Mth.floor(at.y - 0.02);   // 顶面上的点（可能往上挪过一点）从它下面那格开始找
        for (int d = 0; d <= SEARCH * 2; d++) {
            int y = d % 2 == 0 ? y0 - d / 2 : y0 + (d + 1) / 2;   // 先往下，再往上，交替
            double top = top(level, new BlockPos(x, y, z));
            if (!Double.isNaN(top)) {
                Vec3 feet = new Vec3(at.x, top, at.z);
                if (clear(level, feet)) {
                    return feet;
                }
            }
        }
        return null;
    }
}
