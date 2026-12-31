package creation.aviation;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 创造附属公共分层底座：物理结构 BFS 自动收集与子刚体切割/还原工具。
 * <p>
 * 任何轴承、扭簧、活塞、炮塔或外部脚本均可直接调用：
 * <ul>
 *   <li>{@link #collectFront}：从锚点朝向前方 1 格出发做 6 邻接 BFS，严格限制在朝向半空间内，避免误吸底座与地面；</li>
 *   <li>{@link #assembleFront}：一键把前方相连方块切割成独立可动物理子刚体（兼容普通世界与母船体 {@code SpaceLevel}）；</li>
 *   <li>{@link #disassemble}：一键还原回静态世界方块。</li>
 * </ul>
 */
public final class AssemblyUtil {
    public static final int DEFAULT_MAX_BLOCKS = 256;

    private AssemblyUtil() {}

    /**
     * 从 {@code anchorPos.relative(facing)} 出发做 6 邻接 BFS，收集所有与前方相连的可移动方块。
     * <p>
     * 约束：只扩展满足 {@code dot(p - start, facing) >= 0} 的前方半空间，绝不越过锚点平面吞掉底座或地面。
     */
    public static List<BlockPos> collectFront(ServerLevel level, BlockPos anchorPos, Direction facing, int maxBlocks) {
        BlockPos start = anchorPos.relative(facing);
        if (!isMovable(level, start)) return List.of();

        int fx = facing.getStepX(), fy = facing.getStepY(), fz = facing.getStepZ();
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();

        visited.add(anchorPos.immutable());
        visited.add(start.immutable());
        queue.add(start.immutable());

        while (!queue.isEmpty() && out.size() < maxBlocks) {
            BlockPos cur = queue.poll();
            out.add(cur);
            for (Direction d : Direction.values()) {
                BlockPos nb = cur.relative(d);
                if (visited.contains(nb)) continue;
                int dx = nb.getX() - start.getX();
                int dy = nb.getY() - start.getY();
                int dz = nb.getZ() - start.getZ();
                if (dx * fx + dy * fy + dz * fz < 0) continue; // 不越过锚点平面往后扩
                if (!isMovable(level, nb)) continue;
                BlockPos imm = nb.immutable();
                visited.add(imm);
                queue.add(imm);
            }
        }
        return out;
    }

    public static boolean isMovable(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        BlockState st = level.getBlockState(pos);
        if (st.isAir() || !st.getFluidState().isEmpty()) return false;
        return st.getDestroySpeed(level, pos) >= 0;
    }

    /** 切割结果：新建的子刚体 + 切割的方块数。 */
    public record AssemblyResult(RigidBody body, int blocks) {}

    /**
     * 一键将 {@code anchorPos} 朝向 {@code facing} 前方相连的方块切割成独立物理子刚体。
     * 自动适配普通静态世界与物理母刚体（{@code SpaceLevel}）两种层级。
     */
    public static AssemblyResult assembleFront(ScriptBase owner, ServerLevel level, BlockPos anchorPos,
                                               Direction facing, int maxBlocks) {
        List<BlockPos> cells = collectFront(level, anchorPos, facing, maxBlocks);
        if (cells.isEmpty()) return null;

        BlockPiece parentPiece = BlockPiece.of(level, anchorPos);
        if (parentPiece == null) {
            // 普通静态世界：直接用核心 Bodies.lift 原位升格为可动刚体
            List<RigidBody> lifted = Bodies.lift(owner, level, cells, b -> b.keep("lordera_creation:sub_assembly"));
            if (lifted.isEmpty()) return null;
            return new AssemblyResult(lifted.get(0), cells.size());
        }

        // 母刚体（SpaceLevel）内部：先收集相对方块映射，再通过 Builder.blocks 一次性生成有效物理子刚体
        ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(level);
        RigidBody parentBody = parentPiece.body();
        BlockPos start = anchorPos.relative(facing);
        Vec3 worldOrigin = BlockPiece.real(level, start);

        java.util.Map<BlockPos, BlockState> relMap = new java.util.HashMap<>();
        for (BlockPos p : cells) {
            BlockPos rel = new BlockPos(p.getX() - start.getX(), p.getY() - start.getY(), p.getZ() - start.getZ());
            relMap.put(rel, level.getBlockState(p));
        }

        RigidBody child = Bodies.create(owner, realLevel)
                .blocks(new Colliders.Pose(Vec3.ZERO), relMap)
                .at(worldOrigin)
                .rotation(parentBody.pose().rotation())
                .keep("lordera_creation:sub_assembly")
                .spawn();
        if (child == null || !child.active()) return null;

        for (BlockPos p : cells) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        return new AssemblyResult(child, cells.size());
    }

    /** 将子刚体还原回静态世界方块。 */
    public static int disassemble(RigidBody subBody) {
        if (subBody == null || !subBody.active()) return 0;
        int[] count = {0};
        for (BlockPiece p : subBody.pieces()) p.each((c, s) -> count[0]++);
        Bodies.land(subBody);
        return count[0];
    }
}
