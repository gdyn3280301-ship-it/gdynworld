package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import com.gaodynasty.gdynworld.internal.client.physics.BreakBurst;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 地形合批：不透明的几层不再一个区段一次绘制，而是一个区域（128×64×128 格）一次，背对镜头的面整组跳过。
 * 顶点格式和原版一样，只有位置从「区段里」变成「区域里」，{@code ChunkOffset} 给的就是区域的位置，所以原版的、资源包的、脚本的地形着色器都不用改。
 * 水和玻璃要逐块排序，照原版画。
 */
public final class Regions {
    private static final Long2ObjectOpenHashMap<Region> ALL = new Long2ObjectOpenHashMap<>();
    private static final List<Region> ORDER = new ArrayList<>();
    private static final RenderType[] LAYERS = {RenderType.solid(), RenderType.cutoutMipped(), RenderType.cutout(), RenderType.tripwire()};
    private static volatile boolean on;
    private static int stamp, longest, stage, room;
    private static long counts, firsts, bases;

    private Regions() {}

    /** 区段放着自己那几层，省得每次查表。 */
    public interface Section {
        @Nullable Slice[] gdynworld$slices();
    }

    public static boolean on() { return on; }

    /** 每帧开头：设置变了就整个重建一次。 */
    public static void refresh() {
        boolean want = GdynClientConfig.terrainBatches() && RenderMode.terrainBackend() == RenderMode.TerrainBackend.VANILLA;
        boolean changed = want != on;
        on = want;
        LocalMesh.refresh();
        if (!changed) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level != null) mc.levelRenderer.allChanged();
    }

    private static final net.minecraft.core.Direction[] SIDES = net.minecraft.core.Direction.values();
    private static final ThreadLocal<Visibility> VISIBILITY = ThreadLocal.withInitial(Visibility::new);

    /** One section plus a one-cell border. Never hold a world or a chunk on the worker. */
    private static final class Visibility {
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        final byte[] solid = new byte[18 * 18 * 18];
        int x0, y0, z0;
        boolean active;

        boolean solid(net.minecraft.world.level.BlockGetter level, BlockPos pos,
                      net.minecraft.world.level.block.state.BlockState known) {
            int x = pos.getX()-x0, y = pos.getY()-y0, z = pos.getZ()-z0;
            int cell = active && (x|y|z) >= 0 && x < 18 && y < 18 && z < 18 ? (y*18+z)*18+x : -1;
            if (cell >= 0 && solid[cell] != 0) return solid[cell] == 1;
            var state = known == null ? level.getBlockState(pos) : known;
            boolean opaque = state.isSolidRender(level, pos);
            if (cell >= 0 && !state.getBlock().hasDynamicShape()) solid[cell] = (byte)(opaque ? 1 : 2);
            return opaque;
        }
    }

    public static void beginSection(net.minecraft.core.SectionPos section) {
        if (!on) return;
        Visibility v = VISIBILITY.get();
        v.active = GdynClientConfig.terrainBudget();
        if (!v.active) return;
        v.x0 = section.minBlockX()-1;
        v.y0 = section.minBlockY()-1;
        v.z0 = section.minBlockZ()-1;
        java.util.Arrays.fill(v.solid, (byte)0);
    }

    public static void endSection() {
        if (on) VISIBILITY.get().active = false;
    }

    public static boolean buried(net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (!on) return false;
        Visibility v = VISIBILITY.get();
        if (!v.solid(level, pos, state)) return false;
        for (var way : SIDES) if (!v.solid(level, v.at.setWithOffset(pos, way), null)) return false;
        return true;
    }

    public static int layer(RenderType type) {
        for (int i = 0; i < LAYERS.length; i++) if (LAYERS[i] == type) return i;
        return -1;
    }

    public static Slice[] slices(RenderSection section, java.util.Map<RenderType, VertexBuffer> buffers) {
        Slice[] all = new Slice[LAYERS.length];
        for (int i = 0; i < all.length; i++) {
            all[i] = new Slice(section);
            VertexBuffer old = buffers.put(LAYERS[i], all[i]);
            if (old != null) old.close();
        }
        return all;
    }

    // ---- 存 ----

    static Region of(BlockPos origin) {
        int x = Math.floorDiv(origin.getX() >> 4, Region.X), y = Math.floorDiv(origin.getY() >> 4, Region.Y), z = Math.floorDiv(origin.getZ() >> 4, Region.Z);
        return ALL.computeIfAbsent(BlockPos.asLong(x, y, z), k -> new Region(x, y, z));
    }

    static void remove(Region r) {
        ALL.remove(BlockPos.asLong(r.x, r.y, r.z));
        ORDER.remove(r);
        r.close();
    }

    static void longest(int vertices) { longest = Math.max(longest, vertices); }

    /** 先传进一块临时的，再在显卡里拷过去：不用等正在画的那些。 */
    static void stage(ByteBuffer data) {
        if (stage == 0) stage = glGenBuffers();
        glBindBuffer(GL_COPY_READ_BUFFER, stage);
        glBufferData(GL_COPY_READ_BUFFER, data, GL_STREAM_DRAW);
    }

    public static long bytes() {
        long n = 0;
        for (Region r : ALL.values()) n += r.bytes();
        return n;
    }

    // ---- 画 ----

    /** 开始挑：之后一个个 {@link #add}，再每层 {@link #draw} 一次。 */
    public static int begin() {
        ORDER.clear();
        return ++stamp;
    }

    /** 从那次 {@link #begin} 以后没再重排过。 */
    public static boolean still(int mark) { return mark == stamp; }

    /** 先给的先画，近的先给。 */
    public static void add(RenderSection section) {
        Region last = null;
        for (Slice s : ((Section) section).gdynworld$slices()) {
            if (s.region == null || s.region == last) continue;
            last = s.region;
            if (last.stamp != stamp) {
                last.stamp = stamp;
                last.seen.clear();
                ORDER.add(last);
            }
            last.seen.add(section);
        }
    }

    public interface Offset {
        void set(float x, float y, float z);
    }

    /**
     * 着色器已经套上。
     * @param toward 正交的视图：朝着观察者的方向；null 是从 eye 看出去
     */
    public static void draw(RenderType type, Vec3 eye, @Nullable Vector3f toward, Offset offset) {
        int layer = layer(type);
        if (layer < 0 || longest == 0) return;
        BufferUploader.invalidate();
        var index = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        for (Region r : ORDER) {
            float ox = (float) ((double) r.x * Region.X * 16 - eye.x), oy = (float) ((double) r.y * Region.Y * 16 - eye.y), oz = (float) ((double) r.z * Region.Z * 16 - eye.z);
            int n = fill(r, layer, -ox, -oy, -oz, toward);
            if (n == 0) continue;
            offset.set(ox, oy, oz);
            r.bind();
            index.bind(longest / 4 * 6);
            nglMultiDrawElementsBaseVertex(GL_TRIANGLES, counts, index.type().asGLType, firsts, n, bases);
            RenderProfile.draw();
        }
        VertexBuffer.unbind();
    }

    private static int fill(Region r, int layer, float x, float y, float z, @Nullable Vector3f toward) {
        boolean burst = BreakBurst.active();
        reserve(r.seen.size() * MeshRuns.RUNS);
        int n = 0;
        for (int i = 0, all = r.seen.size(); i < all; i++) {
            RenderSection section = r.seen.get(i);
            Slice s = ((Section) section).gdynworld$slices()[layer];
            if (s.region != r || section.getCompiled().isEmpty(LAYERS[layer])) continue;
            short[] owners = s.runs.owners();
            var gone = burst && owners != null ? BreakBurst.mask(section.getOrigin()) : null;
            int[] ends = s.runs.ends();
            float[] edge = s.runs.edge();
            int from = 0, start = -1;
            for (int run = 0; run < MeshRuns.RUNS; run++) {
                int to = ends[run];
                if (to > from) {
                    boolean show = switch (run) {
                        case 0 -> toward == null ? x < edge[0] : toward.x < 0;
                        case 1 -> toward == null ? y < edge[1] : toward.y < 0;
                        case 2 -> toward == null ? z < edge[2] : toward.z < 0;
                        case 4 -> toward == null ? x > edge[4] : toward.x > 0;
                        case 5 -> toward == null ? y > edge[5] : toward.y > 0;
                        case 6 -> toward == null ? z > edge[6] : toward.z > 0;
                        default -> true;
                    };
                    if (show && gone != null && !gone.isEmpty()) {
                        for (int v = from; v < to; v += 4) {
                            int cell = owners[v >> 2];
                            if (cell >= 0 && gone.get(cell)) {
                                if (start >= 0) command(n++, s.at + start, v - start);
                                start = -1;
                            } else if (start < 0) start = v;
                        }
                    } else if (show && start < 0) start = from;
                    else if (!show && start >= 0) {
                        command(n++, s.at + start, from - start);
                        start = -1;
                    }
                }
                from = to;
            }
            if (start >= 0) command(n++, s.at + start, from - start);
        }
        return n;
    }

    private static void reserve(int most) {
        if (most > room) {
            room = Math.max(256, most + most / 2);
            counts = MemoryUtil.nmemReallocChecked(counts, room * 4L);
            bases = MemoryUtil.nmemReallocChecked(bases, room * 4L);
            if (firsts != 0) MemoryUtil.nmemFree(firsts);
            firsts = MemoryUtil.nmemCallocChecked(room, 8L);
        }
    }

    private static void command(int i, int first, int vertices) {
        if (i >= room) reserve(i+1);
        MemoryUtil.memPutInt(counts + i * 4L, vertices / 4 * 6);
        MemoryUtil.memPutInt(bases + i * 4L, first);
    }
}
