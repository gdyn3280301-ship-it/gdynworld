package com.gaodynasty.gdynworld.internal.client.far;

import com.gaodynasty.gdynworld.internal.client.fx.PassState;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses;
import com.gaodynasty.gdynworld.internal.client.fx.WorldPass;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 画远景：所有网格在一块大缓冲里，一次多重绘制（OpenGL 3.2 就有，不需要新功能）。
 * 近处原版已经画出来的区块由一张小贴图挡掉，换级和交界用抖动淡入淡出。只在渲染线程用。
 */
final class FarRenderer {
    private static final int VERTEX = 12, UPLOAD = 2 << 20, MASK = 128, MAX_QUADS = 1 << 16;
    private static final long KEEP = 15_000_000_000L, FADE = 350_000_000L;

    private static final class Node {
        final long key;
        final int level, x, z;
        /** 0 没有网格；1 有；2 数据里什么都没有。 */
        int state;
        int first, length, quarters, full;
        int[] quads = new int[6];
        int low, high;
        boolean stale;
        long used, asked, changed;
        /** 开始淡入（{@code shown}）或淡出的时间。 */
        boolean shown;
        long since;
        int frame;

        Node(long key) {
            this.key = key;
            level = FarTile.level(key);
            x = FarTile.x(key);
            z = FarTile.z(key);
        }

        int size() {
            return FarTile.SIZE << level;
        }
    }

    private final Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
    /** 缓冲里空着的地方：从第几个顶点起 → 多少个。 */
    private final TreeMap<Integer, Integer> free = new TreeMap<>();
    private final List<Node> chosen = new ArrayList<>(), fading = new ArrayList<>();
    private int vao, vbo, ibo, capacity, program, maskTexture;
    boolean failed;
    private ByteBuffer scratch;
    private FarMesh waiting;
    // 原版画到哪了
    private final float[] cover = new float[MASK * MASK];
    private final boolean[] covered = new boolean[MASK * MASK];
    /** 原版从上往下建到第几段。再往下还没建，远景要留着。 */
    private final byte[] floor = new byte[MASK * MASK];
    private ByteBuffer maskBytes;
    private int maskX = Integer.MIN_VALUE, maskZ, maskRow;
    private long last;
    private int frame, drawnQuads, drawnTiles;
    // 挑块时用
    private double camX, camY, camZ, limit, detail;
    private long now;
    private FarWorld world;

    String stats(FarWorld w) {
        long used = 0;
        for (Node n : nodes.values()) used += n.length;
        return "tiles %d drawn, %d on the card; %d quads; GPU %.1f of %.1f MB; captured %d, meshed %d, thread %.2f s; disk %.2f MB; queue %d+%d".formatted(
                drawnTiles, nodes.values().stream().filter(n -> n.state == 1).count(), drawnQuads, used * VERTEX / 1048576.0, capacity * (double) VERTEX / 1048576,
                w.captured.get(), w.meshed.get(), w.busyNanos.get() / 1e9, w.diskBytes / 1048576.0, w.backlog(), w.wanted.size());
    }

    void forgetShader() {
        if (program != 0) glDeleteProgram(program);
        program = 0;
        failed = false;
    }

    void close() {
        if (vbo != 0) {
            glDeleteBuffers(vbo);
            glDeleteBuffers(ibo);
            glDeleteVertexArrays(vao);
            glDeleteTextures(maskTexture);
        }
        vbo = ibo = vao = maskTexture = capacity = 0;
        MemoryUtil.memFree(scratch);
        MemoryUtil.memFree(maskBytes);
        scratch = maskBytes = null;
        waiting = null;
        nodes.clear();
        free.clear();
        chosen.clear();
        fading.clear();
        maskX = Integer.MIN_VALUE;
        java.util.Arrays.fill(cover, 0);
        java.util.Arrays.fill(covered, false);
        forgetShader();
        world = null;
    }

    void draw(FarWorld world, RenderLevelStageEvent event, boolean visible) {
        if (failed) return;
        this.world = world;
        now = System.nanoTime();
        frame++;
        try (var state = new PassState(3)) {
            if (vbo == 0) create();
            receive();
            if (visible) render(event);
        } catch (RuntimeException e) {
            failed = true;
            LogUtils.getLogger().error("Far terrain drawing disabled", e);
        }
        last = now;
    }

    // ---- 显存 ----

    private void create() {
        scratch = MemoryUtil.memAlloc(UPLOAD);
        maskBytes = MemoryUtil.memAlloc(MASK * MASK * 2);
        ibo = glGenBuffers();
        glBindBuffer(GL_COPY_WRITE_BUFFER, ibo);
        IntBuffer index = MemoryUtil.memAllocInt(MAX_QUADS * 6);
        for (int i = 0; i < MAX_QUADS * 4; i += 4) index.put(i).put(i + 1).put(i + 2).put(i + 2).put(i + 1).put(i + 3);
        glBufferData(GL_COPY_WRITE_BUFFER, index.flip(), GL_STATIC_DRAW);
        MemoryUtil.memFree(index);
        vao = glGenVertexArrays();
        grow(1 << 20);
        maskTexture = glGenTextures();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, maskTexture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, MASK, MASK, 0, GL_RG, GL_UNSIGNED_BYTE, (ByteBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    }

    private void grow(int vertices) {
        int next = glGenBuffers();
        glBindBuffer(GL_COPY_WRITE_BUFFER, next);
        glBufferData(GL_COPY_WRITE_BUFFER, (long) vertices * VERTEX, GL_DYNAMIC_DRAW);
        if (vbo != 0) {
            glBindBuffer(GL_COPY_READ_BUFFER, vbo);
            glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 0, (long) capacity * VERTEX);
            glBindBuffer(GL_COPY_READ_BUFFER, 0);
            glDeleteBuffers(vbo);
        }
        vbo = next;
        release(capacity, vertices - capacity);
        capacity = vertices;
        glBindVertexArray(vao);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glEnableVertexAttribArray(0);
        glVertexAttribIPointer(0, 2, GL_UNSIGNED_SHORT, VERTEX, 0);
        glEnableVertexAttribArray(1);
        glVertexAttribIPointer(1, 2, GL_SHORT, VERTEX, 4);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, VERTEX, 8);
        glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
    }

    private int allocate(int length) {
        int best = -1, size = Integer.MAX_VALUE;
        for (var e : free.entrySet()) if (e.getValue() >= length && e.getValue() < size) {
            best = e.getKey();
            size = e.getValue();
        }
        if (best < 0) return -1;
        free.remove(best);
        if (size > length) free.put(best + length, size - length);
        return best;
    }

    private void release(int first, int length) {
        if (length <= 0) return;
        var before = free.floorEntry(first);
        if (before != null && before.getKey() + before.getValue() == first) {
            first = before.getKey();
            length += before.getValue();
        }
        Integer after = free.remove(first + length);
        free.put(first, after == null ? length : length + after);
    }

    private void drop(Node n) {
        if (n.state == 1) release(n.first, n.length);
        n.length = 0;
        n.state = 0;
    }

    /** 收网格，每帧上传有上限。 */
    private void receive() {
        for (Long key; (key = world.changed.poll()) != null; ) {
            Node n = nodes.get((long) key);
            if (n != null && !n.stale) {
                n.stale = true;
                n.changed = now;
            }
        }
        boolean pace = GdynClientConfig.terrainBudget();
        long deadline = pace ? System.nanoTime() + 850_000L : Long.MAX_VALUE;
        int allowance = pace && last != 0 && now - last > 20_000_000L ? UPLOAD / 4 : UPLOAD;
        int budget = allowance;
        for (; ; ) {
            FarMesh m = waiting != null ? waiting : world.built.poll();
            waiting = null;
            if (m == null) return;
            Node n = nodes.get(m.key());
            if (n == null) continue;
            int length = m.vertices().length / 3;
            if (budget < allowance && (length * VERTEX > budget || (pace && System.nanoTime() >= deadline))) {
                waiting = m;
                return;
            }
            budget -= length * VERTEX;
            n.asked = 0;
            int first = 0;
            if (length > 0) {
                int most = switch (GdynClientConfig.farQuality()) { case LOW -> 8; case MEDIUM -> 16; case HIGH -> 32; } << 20;   // 顶点数，乘 12 是字节
                while ((first = allocate(length)) < 0) {
                    if (capacity * 2 <= most) grow(capacity * 2);
                    else if (!evict()) break;
                }
                if (first < 0) {   // 放不下：先不画这块
                    n.asked = now;
                    continue;
                }
                glBindBuffer(GL_COPY_WRITE_BUFFER, vbo);
                int[] data = m.vertices();
                for (int at = 0; at < data.length; ) {
                    int part = Math.min(data.length - at, UPLOAD / 4);
                    scratch.clear();
                    scratch.asIntBuffer().put(data, at, part);
                    glBufferSubData(GL_COPY_WRITE_BUFFER, (long) first * VERTEX + at * 4L, scratch.limit(part * 4));
                    at += part;
                }
                glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
            }
            drop(n);
            n.state = length > 0 ? 1 : 2;
            n.first = first;
            n.length = length;
            n.quads = m.quads();
            n.low = m.low();
            n.high = m.high();
            n.quarters = m.quarters();
            n.full = m.full();
        }
    }

    private boolean evict() {
        Node old = null;
        for (Node n : nodes.values()) if (n.state == 1 && n.frame < frame - 1 && (old == null || n.used < old.used)) old = n;
        if (old == null) return false;
        drop(old);
        nodes.remove(old.key);
        return true;
    }

    // ---- 挑哪些块 ----

    private Node node(long key) {
        Node n = nodes.get(key);
        if (n == null) nodes.put(key, n = new Node(key));
        return n;
    }

    private double distance(Node n) {
        double s = n.size(), x0 = n.x * s, z0 = n.z * s;
        double dx = Math.max(0, Math.max(x0 - camX, camX - x0 - s)), dz = Math.max(0, Math.max(z0 - camZ, camZ - z0 - s));
        return Math.sqrt(dx * dx + dz * dz);
    }

    private void ask(Node n, double distance) {
        n.used = now;
        if (n.asked != 0 && now - n.asked < 5_000_000_000L) return;
        if (n.state != 0 && !(n.stale && now - n.changed > 1_500_000_000L)) return;
        n.stale = false;
        n.asked = now;
        world.wanted.put(n.key, distance / n.size());
        world.wake();
    }

    /** 选这一块还是拆成四块；返回这片有没有东西可画。细的没到齐就先画粗的，不露洞。 */
    private void pick(Node n, boolean needed) {
        double d = distance(n);
        if (d > limit) return;
        ask(n, d);
        if (n.level > 0 && d < detail * n.size() / 2 + 1) {
            Node[] four = new Node[4];
            boolean ready = true;
            for (int i = 0; i < 4; i++) {
                Node c = four[i] = node(FarTile.key(n.level - 1, n.x * 2 + (i & 1), n.z * 2 + (i >> 1)));
                if (distance(c) > limit) continue;
                ask(c, distance(c));
                // 细的被磁盘上限删掉了，粗的还在：就画粗的
                if (c.state == 0 || c.state == 2 && n.state == 1 && (n.quarters & 1 << i) != 0) ready = false;
                // 细的只来了一部分，粗的是整片：等它来齐
                else if (c.state == 1 && c.full != 15 && n.state == 1 && (n.full & 1 << i) != 0) ready = false;
            }
            if (ready || n.state != 1) {
                for (Node c : four) pick(c, needed);
                return;
            }
        }
        if (n.state == 1) chosen.add(n);
    }

    // ---- 原版画到哪了 ----

    private void mask(int cx, int cz) {
        var mc = Minecraft.getInstance();
        var area = ((Object) mc.levelRenderer) instanceof WorldPass.TerrainSource s ? s.gdynworld$area() : null;
        int view = Math.min(mc.options.getEffectiveRenderDistance(), MASK / 2 - 2);
        boolean moved = cx != maskX || cz != maskZ;
        if (moved && maskX != Integer.MIN_VALUE) for (int z = 0; z < MASK; z++) for (int x = 0; x < MASK; x++) {
            // 转出去的格子换成了别的区块
            int wx = near(x, cx), wz = near(z, cz);
            if (near(x, maskX) != wx || near(z, maskZ) != wz) cover[z * MASK + x] = 0;
        }
        maskX = cx;
        maskZ = cz;
        int rows = moved ? MASK : MASK / 8;
        boolean changed = moved;
        for (int i = 0; i < rows; i++) {
            int z = maskRow++ & MASK - 1, wz = near(z, cz);
            for (int x = 0; x < MASK; x++) {
                int wx = near(x, cx);
                int at = z * MASK + x, low = area != null && ChunkTrackingView.isInViewDistance(cx, cz, view, wx, wz) ? compiled(area, mc.level, wx, wz) : NONE;
                covered[at] = low != NONE;
                if (low == NONE || floor[at] == (byte) low) continue;
                floor[at] = (byte) low;
                changed = true;
            }
        }
        float step = last == 0 ? 1 : (now - last) / (float) FADE;
        for (int i = 0; i < cover.length; i++) {
            float to = covered[i] ? 1 : 0;
            // 原版没了要马上补上，原版来了慢慢让开
            float v = to == 0 ? 0 : Math.min(1, cover[i] + step);
            if (v != cover[i]) {
                cover[i] = v;
                changed = true;
            }
        }
        if (!changed) return;
        for (int i = 0; i < cover.length; i++) maskBytes.put(i * 2, (byte) Math.round(cover[i] * 255)).put(i * 2 + 1, (byte) (floor[i] + 128));
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, maskTexture);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, MASK, MASK, GL_RG, GL_UNSIGNED_BYTE, maskBytes);
    }

    /** 贴图第 {@code i} 格现在对应哪个区块坐标（离镜头最近的那个）。 */
    private static int near(int i, int center) {
        return center - MASK / 2 + (i - center + MASK / 2 & MASK - 1);
    }

    private static final int NONE = Integer.MIN_VALUE;

    /**
     * 这一列原版从地面往下连着建好到第几段，地面还没建好是 {@link #NONE}。
     * 看不见的段原版不建，所以不能等整列；只看有没有哪一段建好也不行，陡坡上谷底会露出天空。
     */
    private static int compiled(net.minecraft.client.renderer.ViewArea area, net.minecraft.client.multiplayer.ClientLevel level, int cx, int cz) {
        var chunk = level.getChunk(cx, cz);
        int low = NONE;
        int size = area.sections.length, wide = area.getViewDistance() * 2 + 1, tall = size / (wide * wide);
        int x = Math.floorMod(cx, wide), z = Math.floorMod(cz, wide);
        for (int y = tall - 1; y >= 0; y--) {
            var s = area.sections[(z * tall + y) * wide + x];
            if (s.getOrigin().getX() >> 4 != cx || s.getOrigin().getZ() >> 4 != cz) return NONE;
            var c = s.getCompiled();
            if (c == SectionRenderDispatcher.CompiledSection.UNCOMPILED) {
                if (y < chunk.getSectionsCount() && !chunk.getSection(y).hasOnlyAir()) return low;
            } else if (low != NONE || c != SectionRenderDispatcher.CompiledSection.EMPTY && !c.hasNoRenderableLayers()) low = s.getOrigin().getY() >> 4;
        }
        return low;
    }

    // ---- 画 ----

    private void render(RenderLevelStageEvent event) {
        var mc = Minecraft.getInstance();
        Vec3 cam = event.getCamera().getPosition();
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;
        limit = FarTerrain.reach();
        detail = switch (GdynClientConfig.farQuality()) { case LOW -> 1.5; case MEDIUM -> 2.5; case HIGH -> 4; };
        mask(Mth.floor(camX) >> 4, Mth.floor(camZ) >> 4);

        chosen.clear();
        int root = FarTile.SIZE << FarTile.TOP_LEVEL;
        int x0 = Mth.floor((camX - limit) / root), x1 = Mth.floor((camX + limit) / root), z0 = Mth.floor((camZ - limit) / root), z1 = Mth.floor((camZ + limit) / root);
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) pick(node(FarTile.key(FarTile.TOP_LEVEL, x, z)), true);
        fading.clear();
        for (Node n : chosen) {
            if (!n.shown) {
                n.shown = true;
                n.since = now;
            }
            n.frame = frame;
        }
        for (var it = nodes.values().iterator(); it.hasNext(); ) {
            Node n = it.next();
            if (n.shown && n.frame != frame) {   // 刚被换下去
                n.shown = false;
                n.since = now;
            }
            if (!n.shown && n.state == 1 && n.since != 0 && now - n.since < FADE) fading.add(n);
            else if (now - n.used > KEEP) {
                drop(n);
                it.remove();
            }
        }
        if (chosen.isEmpty() && fading.isEmpty()) return;

        if (program == 0) {
            program = PassState.program("far", "far", new String[]{"Column", "Height", "Tint"});
            glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "Lightmap"), 1);
            glUniform1i(glGetUniformLocation(program, "Covered"), 0);
        }
        glUseProgram(program);
        Matrix4f m = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        glUniformMatrix4fv(at("ViewProj"), false, m.get(new float[16]));
        int bx = Mth.floor(camX), by = Mth.floor(camY), bz = Mth.floor(camZ);
        glUniform3i(at("CamBlock"), bx, by, bz);
        glUniform3f(at("CamFrac"), (float) (camX - bx), (float) (camY - by), (float) (camZ - bz));
        glUniform2i(at("CamChunk"), bx >> 4, bz >> 4);
        float[] shade = new float[6];
        for (Direction d : Direction.values()) shade[d.get3DDataValue()] = mc.level.getShade(d, true);
        glUniform1fv(at("Shade"), shade);
        glUniform4fv(at("FogColor"), RenderSystem.getShaderFogColor());
        glUniform2f(at("FogRange"), RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, maskTexture);
        glActiveTexture(GL_TEXTURE1);
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        int light = RenderSystem.getShaderTexture(2);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, light);

        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glDepthMask(true);
        glEnable(GL_POLYGON_OFFSET_FILL);
        glPolygonOffset(0, 8);   // 只整体往后一点，让着原版。不能按坡度推：斜着看的地面会被推到竖着的裙边后面，满地泥土色条纹
        glBindVertexArray(vao);
        var frustum = new FrustumIntersection(m);
        PointerBuffer offsets = MemoryUtil.memCallocPointer(chosen.size() * 6 + 6);
        IntBuffer counts = MemoryUtil.memAllocInt(offsets.capacity()), bases = MemoryUtil.memAllocInt(offsets.capacity());
        drawnQuads = drawnTiles = 0;
        boolean unlit = TerrainPasses.beginFar();
        glUniform1i(at("Unlit"), unlit ? 1 : 0);
        try {
            for (Node n : chosen) if (now - n.since >= FADE) add(n, frustum, counts, bases);
            submit(offsets, counts, bases, 1);
            for (Node n : chosen) if (now - n.since < FADE) {
                add(n, frustum, counts, bases);
                submit(offsets, counts, bases, (now - n.since) / (float) FADE);
            }
            for (Node n : fading) {
                add(n, frustum, counts, bases);
                submit(offsets, counts, bases, -Math.max(1e-4F, (now - n.since) / (float) FADE));
            }
        } finally {
            if (unlit) TerrainPasses.endDraw();
            MemoryUtil.memFree(offsets);
            MemoryUtil.memFree(counts);
            MemoryUtil.memFree(bases);
            glPolygonOffset(0, 0);
            glDisable(GL_POLYGON_OFFSET_FILL);
        }
    }

    private int at(String name) {
        return glGetUniformLocation(program, name);
    }

    private void submit(PointerBuffer offsets, IntBuffer counts, IntBuffer bases, float fade) {
        counts.flip();
        bases.flip();
        if (counts.hasRemaining()) {
            glUniform1f(at("Fade"), fade);
            glMultiDrawElementsBaseVertex(GL_TRIANGLES, counts, GL_UNSIGNED_INT, offsets.limit(counts.remaining()), bases);
        }
        offsets.clear();
        counts.clear();
        bases.clear();
    }

    private void add(Node n, FrustumIntersection frustum, IntBuffer counts, IntBuffer bases) {
        int size = n.size();
        float x0 = (float) (n.x * (double) size - camX), z0 = (float) (n.z * (double) size - camZ), low = (float) (n.low - camY), high = (float) (n.high - camY);
        if (!frustum.testAab(x0 - 1, low - 1, z0 - 1, x0 + size + 1, high + 1, z0 + size + 1)) return;
        if (hidden(n)) return;
        drawnTiles++;
        int first = n.first;
        for (int dir = 0; dir < 6; dir++) {
            int quads = n.quads[dir];
            boolean seen = switch (dir) {   // 整块都背对镜头的朝向不画
                case FarMesh.DOWN -> high > 0;
                case FarMesh.UP -> low < 1;
                case FarMesh.NORTH -> z0 + size > 0;
                case FarMesh.SOUTH -> z0 < 0;
                case FarMesh.WEST -> x0 + size > 0;
                default -> x0 < 0;
            };
            if (seen && quads > 0) {
                counts.put(Math.min(quads, MAX_QUADS) * 6);
                bases.put(first);
                drawnQuads += quads;
            }
            first += quads * 4;
        }
    }

    /** 整块都已经是原版在画。 */
    private boolean hidden(Node n) {
        int chunks = n.size() >> 4, cx = n.x * chunks, cz = n.z * chunks;
        if (chunks >= MASK / 2 || Math.abs(cx - maskX) >= MASK / 2 || Math.abs(cz - maskZ) >= MASK / 2
                || Math.abs(cx + chunks - 1 - maskX) >= MASK / 2 || Math.abs(cz + chunks - 1 - maskZ) >= MASK / 2) return false;
        for (int z = 0; z < chunks; z++) for (int x = 0; x < chunks; x++) {
            int at = (cz + z & MASK - 1) * MASK + (cx + x & MASK - 1);
            if (cover[at] < 1 || floor[at] * 16 > n.low) return false;
        }
        return true;
    }
}
