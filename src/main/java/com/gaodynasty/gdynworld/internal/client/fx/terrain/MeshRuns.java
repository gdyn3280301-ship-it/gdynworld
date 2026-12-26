package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.SectionPos;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Map;

/**
 * 一层区段网格按朝向排好以后的样子：七段，中间那段是斜的面，前后各三段正对坐标轴的面。区块编译线程算，放在 {@link MeshData} 上带到画面线程。
 * @param ends 每段到第几个顶点为止
 * @param edge 每个朝向最靠后的那个面在哪（区域内坐标）：镜头不在它前面，整段都看不见
 */
public record MeshRuns(int[] ends, float[] edge, short[] owners) {
    public MeshRuns(int[] ends, float[] edge) { this(ends,edge,null); }
    public static final int RUNS = 7, SLANTED = 3, STRIDE = 32;

    /** 挂在 {@link MeshData} 上。 */
    public interface Holder {
        MeshRuns gdynworld$runs();

        void gdynworld$runs(MeshRuns runs);
    }

    private static final ThreadLocal<ByteBuffer> SCRATCH = ThreadLocal.withInitial(() -> MemoryUtil.memAlloc(1 << 18));

    /** 区块编译线程：不透明的几层按朝向重排，位置换成区域内的。 */
    public static void prepare(SectionPos section, Map<RenderType, MeshData> layers) {
        if (!Regions.on()) return;
        int ox = (section.x() & Region.X - 1) << 4, oy = (section.y() & Region.Y - 1) << 4, oz = (section.z() & Region.Z - 1) << 4;
        for (var e : layers.entrySet()) {
            if (e.getKey() == RenderType.translucent() || e.getValue().drawState().format().getVertexSize() != STRIDE) continue;
            ((Holder) (Object) e.getValue()).gdynworld$runs(sort(e.getValue().vertexBuffer(), ox, oy, oz));
        }
    }

    static MeshRuns sort(ByteBuffer mesh, float ox, float oy, float oz) {
        int quads = mesh.remaining() / (4 * STRIDE), bytes = quads * 4 * STRIDE;
        long from = MemoryUtil.memAddress(mesh);
        byte[] at = new byte[quads];
        int[] ends = new int[RUNS];
        float[] edge = {Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, 0, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        for (int q = 0; q < quads; q++) {
            long p = from + (long) q * 4 * STRIDE;
            for (int v = 0; v < 4; v++) {
                long a = p + (long) v * STRIDE;
                MemoryUtil.memPutFloat(a, MemoryUtil.memGetFloat(a) + ox);
                MemoryUtil.memPutFloat(a + 4, MemoryUtil.memGetFloat(a + 4) + oy);
                MemoryUtil.memPutFloat(a + 8, MemoryUtil.memGetFloat(a + 8) + oz);
            }
            int run = facing(p);
            if (run != SLANTED) {
                float d = MemoryUtil.memGetFloat(p + 4L * (run % 4));
                edge[run] = run < SLANTED ? Math.max(edge[run], d) : Math.min(edge[run], d);
            }
            at[q] = (byte) run;
            ends[run]++;
        }
        int[] next = new int[RUNS];
        for (int r = 1; r < RUNS; r++) next[r] = next[r - 1] + ends[r - 1];
        for (int r = 0; r < RUNS; r++) ends[r] = (next[r] + ends[r]) * 4;
        ByteBuffer scratch = SCRATCH.get();
        if (scratch.capacity() < bytes) SCRATCH.set(scratch = MemoryUtil.memRealloc(scratch, bytes + bytes / 2));
        long copy = MemoryUtil.memAddress0(scratch);
        MemoryUtil.memCopy(from, copy, bytes);
        short[] owners = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.burstUpdates() ? new short[quads] : null;
        for (int q = 0; q < quads; q++) {
            long p = copy + (long) q * 4 * STRIDE;
            int dest = next[at[q]]++;
            MemoryUtil.memCopy(p, from + (long) dest * 4 * STRIDE, 4 * STRIDE);
            if (owners != null) owners[dest] = owner(p,at[q],ox,oy,oz);
        }
        return new MeshRuns(ends, edge, owners);
    }

    // Only mask faces lying within one voxel. Keep slanted or spanning geometry until rebuild.
    private static short owner(long p, int run, float ox, float oy, float oz) {
        if (run == SLANTED) return -1;
        int key = 0;
        for (int d = 0; d < 3; d++) {
            float lo = get(p,0,d), hi = lo;
            for (int v = 1; v < 4; v++) {
                float x = get(p,v,d);
                lo = Math.min(lo,x);
                hi = Math.max(hi,x);
            }
            float origin = d == 0 ? ox : d == 1 ? oy : oz;
            float nudge = (run & 3) != d ? 0 : run < SLANTED ? .001F : -.001F;
            int cell = (int)Math.floor((lo+hi)*.5F-origin+nudge);
            if (cell < 0 || cell > 15 || lo-origin < cell-.0001F || hi-origin > cell+1.0001F) return -1;
            key |= cell << (d == 0 ? 0 : d == 1 ? 8 : 4);
        }
        return (short)key;
    }

    /** 0～2 朝 -x -y -z，4～6 朝 +x +y +z，3 是斜的。看四个角真的在不在一个面上，不信模型写的朝向。 */
    private static int facing(long p) {
        for (int axis = 0; axis < 3; axis++) {
            float d = MemoryUtil.memGetFloat(p + 4L * axis);
            if (d != MemoryUtil.memGetFloat(p + STRIDE + 4L * axis) || d != MemoryUtil.memGetFloat(p + 2 * STRIDE + 4L * axis) || d != MemoryUtil.memGetFloat(p + 3 * STRIDE + 4L * axis)) continue;
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            float turn = (get(p, 2, u) - get(p, 0, u)) * (get(p, 3, v) - get(p, 1, v)) - (get(p, 2, v) - get(p, 0, v)) * (get(p, 3, u) - get(p, 1, u));
            return turn > 0 ? axis + 4 : turn < 0 ? axis : SLANTED;
        }
        return SLANTED;
    }

    private static float get(long p, int vertex, int axis) { return MemoryUtil.memGetFloat(p + (long) vertex * STRIDE + 4L * axis); }
}
