package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.*;

/**
 * 关着的箱子、床、潜影盒、饰纹陶罐：每个区段画一次存下来，以后直接重画那一份，不用每帧一个角一个角重算。
 * 打开、晃动、正在挖的照原版画。区段重新编译（方块、光照变了）时那一份作废。
 */
public final class StillBlocks {
    private static final Map<CompiledSection, Baked> ALL = new Reference2ObjectOpenHashMap<>();
    private static final ReferenceOpenHashSet<BlockEntity> DONE = new ReferenceOpenHashSet<>();
    private static final double FAR = 72;
    private static int frame;
    private static boolean on, failed;

    private StillBlocks() {}

    private static final class Baked {
        /** 存进去的那些，和当时的样子。 */
        final List<BlockEntity> blocks = new ArrayList<>();
        final List<Object> looks = new ArrayList<>();
        final Map<ResourceLocation, VertexBuffer> meshes = new HashMap<>();
        double x, y, z;
        int seen, touched;
        long checked = Long.MIN_VALUE;

        void close() {
            meshes.values().forEach(VertexBuffer::close);
            meshes.clear();
        }
    }

    /** 每帧画方块实体之前：看得见的区段都存好。 */
    public static void prepare(List<RenderSection> visible, Vec3 eye) {
        frame++;
        DONE.clear();
        on = !failed && GdynClientConfig.stillBlocks() && RenderMode.custom() && !ObjectPasses.active();
        if (!on) {
            if (!ALL.isEmpty()) clear();
            return;
        }
        var level = Minecraft.getInstance().level;
        long now = level.getGameTime();
        int budget = 6;   // 一帧最多新存几个区段，其余先照原版画
        for (RenderSection section : visible) {
            CompiledSection compiled = section.getCompiled();
            List<BlockEntity> list = compiled.getRenderableBlockEntities();
            if (list.isEmpty()) continue;
            var o = section.getOrigin();
            if (eye.distanceToSqr(o.getX() + 8, o.getY() + 8, o.getZ() + 8) > FAR * FAR) continue;
            Baked b = ALL.get(compiled);
            if (b != null && b.checked != now) {
                b.checked = now;
                if (!same(b, list)) {
                    b.close();
                    ALL.remove(compiled);
                    b = null;
                }
            }
            if (b == null) {
                if (budget-- <= 0) continue;
                ALL.put(compiled, b = bake(list, o.getX(), o.getY(), o.getZ()));
                b.checked = now;
            }
            b.touched = frame;
            DONE.addAll(b.blocks);
            // 合批网格不可拆画，只有整批都被挡住才跳过。
            for (BlockEntity block : b.blocks) {
                if (!Unseen.hidesBlock(block, eye)) {
                    b.seen = frame;
                    break;
                }
            }
        }
        if (frame % 64 == 0) ALL.values().removeIf(b -> {
            if (frame - b.touched < 256) return false;
            b.close();
            return true;
        });
    }

    private static boolean same(Baked b, List<BlockEntity> list) {
        int n = 0;
        for (BlockEntity e : list) {
            Object look = look(e);
            if (look == null) continue;
            if (n >= b.blocks.size() || b.blocks.get(n) != e || !b.looks.get(n).equals(look)) return false;
            n++;
        }
        return n == b.blocks.size();
    }

    /** 现在不动，返回它的样子；在动或者不认识，返回 null。只认原版自己的画法，被换掉的不管。 */
    @Nullable
    private static Object look(BlockEntity e) {
        BlockEntityRenderer<?> r = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(e);
        if (r == null || e.isRemoved()) return null;
        Class<?> how = r.getClass();
        if (how == ChestRenderer.class) return shut(e) ? e.getBlockState() : null;
        if (how == BedRenderer.class) return e.getBlockState();
        if (how == ShulkerBoxRenderer.class && e instanceof ShulkerBoxBlockEntity box) return box.getProgress(0) == 0 && box.getProgress(1) == 0 ? box.getBlockState() : null;
        if (how == DecoratedPotRenderer.class && e instanceof DecoratedPotBlockEntity pot)
            return pot.lastWobbleStyle != null && e.getLevel().getGameTime() - pot.wobbleStartedAtTick <= pot.lastWobbleStyle.duration ? null : List.of(pot.getBlockState(), pot.getDecorations());
        return null;
    }

    private static boolean shut(BlockEntity e) {
        if (!(e instanceof LidBlockEntity lid) || lid.getOpenNess(0) != 0 || lid.getOpenNess(1) != 0) return false;
        var state = e.getBlockState();
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return true;
        return !(e.getLevel().getBlockEntity(e.getBlockPos().relative(ChestBlock.getConnectedDirection(state))) instanceof LidBlockEntity other)
                || other.getOpenNess(0) == 0 && other.getOpenNess(1) == 0;
    }

    private static Baked bake(List<BlockEntity> list, int ox, int oy, int oz) {
        Baked b = new Baked();
        b.x = ox;
        b.y = oy;
        b.z = oz;
        Map<ResourceLocation, Recorder> to = new HashMap<>();
        List<ByteBufferBuilder> memory = new ArrayList<>();
        try {
            var dispatcher = Minecraft.getInstance().getBlockEntityRenderDispatcher();
            PoseStack pose = new PoseStack();
            MultiBufferSource record = type -> to.computeIfAbsent(texture(type), k -> {
                var bytes = new ByteBufferBuilder(1 << 14);
                memory.add(bytes);
                return new Recorder(new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK));
            });
            for (BlockEntity e : list) {
                Object look = look(e);
                if (look == null) continue;
                pose.pushPose();
                pose.translate(e.getBlockPos().getX() - ox, e.getBlockPos().getY() - oy, e.getBlockPos().getZ() - oz);
                draw(dispatcher.getRenderer(e), e, pose, record);
                pose.popPose();
                b.blocks.add(e);
                b.looks.add(look);
            }
            for (var m : to.entrySet()) {
                MeshData mesh = m.getValue().out.build();
                if (mesh == null) continue;
                VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind();
                buffer.upload(mesh);
                b.meshes.put(m.getKey(), buffer);
            }
            VertexBuffer.unbind();
        } catch (RuntimeException error) {
            failed = true;
            b.close();
            b.blocks.clear();
            com.mojang.logging.LogUtils.getLogger().warn("Still block entities go back to vanilla", error);
        } finally {
            memory.forEach(ByteBufferBuilder::close);
        }
        return b;
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> void draw(BlockEntityRenderer<?> r, T e, PoseStack pose, MultiBufferSource to) {
        ((BlockEntityRenderer<T>) r).render(e, 0, pose, to, net.minecraft.client.renderer.LevelRenderer.getLightColor(e.getLevel(), e.getBlockPos()), net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
    }

    private static ResourceLocation texture(RenderType type) {
        if (type instanceof RenderType.CompositeRenderType c) {
            var t = c.state().textureState.cutoutTexture();
            if (t.isPresent()) return t.get();
        }
        throw new IllegalStateException("no texture in " + type);
    }

    /** 已经在存好的那份里，这帧不用再画。 */
    public static boolean done(BlockEntity e) { return on && DONE.contains(e); }

    public static void draw(RenderLevelStageEvent event) {
        if (!on || ALL.isEmpty()) return;
        RenderType like = RenderType.cutout();
        like.setupRenderState();
        RenderSystem.disableCull();
        var shader = RenderSystem.getShader();
        Vec3 eye = event.getCamera().getPosition();
        Matrix4f view = event.getModelViewMatrix();
        Set<ResourceLocation> textures = new LinkedHashSet<>();
        for (Baked b : ALL.values()) if (b.seen == frame) textures.addAll(b.meshes.keySet());
        for (ResourceLocation texture : textures) {
            RenderSystem.setShaderTexture(0, texture);
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, view, event.getProjectionMatrix(), Minecraft.getInstance().getWindow());
            shader.apply();
            for (Baked b : ALL.values()) {
                VertexBuffer mesh = b.seen == frame ? b.meshes.get(texture) : null;
                if (mesh == null) continue;
                if (shader.CHUNK_OFFSET != null) {
                    shader.CHUNK_OFFSET.set((float) (b.x - eye.x), (float) (b.y - eye.y), (float) (b.z - eye.z));
                    shader.CHUNK_OFFSET.upload();
                }
                mesh.bind();
                mesh.draw();
                RenderProfile.draw();
            }
            shader.clear();
        }
        if (shader.CHUNK_OFFSET != null) shader.CHUNK_OFFSET.set(0f, 0f, 0f);
        VertexBuffer.unbind();
        RenderSystem.enableCull();
        like.clearRenderState();
    }

    public static void clear() {
        ALL.values().forEach(Baked::close);
        ALL.clear();
        DONE.clear();
    }

    /** 重新加载资源以后再试。 */
    public static void reset() {
        clear();
        failed = false;
    }

    /** 实体的顶点换成方块的：两盏灯按朝向算好，写进颜色里。 */
    private static final class Recorder implements VertexConsumer {
        final BufferBuilder out;
        private final Vector3f a, b;
        private float x, y, z, u, v;
        private int color = -1, light;

        Recorder(BufferBuilder out) {
            this.out = out;
            boolean nether = Minecraft.getInstance().level.effects().constantAmbientLight();
            a = new Vector3f(0.2f, 1, -0.7f).normalize();
            b = nether ? new Vector3f(-0.2f, -1, 0.7f).normalize() : new Vector3f(-0.2f, 1, 0.7f).normalize();
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) { this.x = x; this.y = y; this.z = z; return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { color = a << 24 | r << 16 | g << 8 | b; return this; }
        @Override public VertexConsumer setUv(float u, float v) { this.u = u; this.v = v; return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { light = u & 0xFFFF | v << 16; return this; }

        /** 朝向总是最后给。 */
        @Override public VertexConsumer setNormal(float nx, float ny, float nz) {
            float lit = Math.min(1, (Math.max(0, a.dot(nx, ny, nz)) + Math.max(0, b.dot(nx, ny, nz))) * 0.6f + 0.4f);
            out.addVertex(x, y, z).setColor((int) ((color >> 16 & 255) * lit), (int) ((color >> 8 & 255) * lit), (int) ((color & 255) * lit), color >>> 24).setUv(u, v).setLight(light).setNormal(nx, ny, nz);
            return this;
        }
    }
}
