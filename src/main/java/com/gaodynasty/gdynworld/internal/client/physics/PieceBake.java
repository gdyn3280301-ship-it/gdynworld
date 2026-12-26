package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.client.fx.MaterialSink;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.gaodynasty.gdynworld.internal.physics.space.PieceLight;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** 一份 16³ 的独立建网输入，四周多留一格给剔面和 AO。没有世界、实体和 GPU 资源的引用。 */
final class PieceBake implements BlockAndTintGetter {
    private static final AtomicInteger ACTIVE = new AtomicInteger();
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private record Model(BakedModel baked, int material) {}
    record Data(byte[] vertices, byte[] indices, MeshData.DrawState draw) {}
    final Map<RenderType,Data> layers = new IdentityHashMap<>();
    final int[] low = {15,15,15}, high = {0,0,0};
    private final BlockState[] blocks = new BlockState[18*18*18];
    private final Map<BlockState,Model> models = new IdentityHashMap<>();
    private final float[] shades = new float[12];
    private final BlockPos origin, base;
    private final PieceLight light;
    private final int height, minY;
    private final Vec3 eye;
    private final ModelBlockRenderer renderer;

    static boolean available() { return ACTIVE.get() < 3; }

    private PieceBake(ClientSpace space, ClientPieces.Piece piece, BlockPos section, Vec3 eye) {
        this.eye = eye;
        base = piece.skin == null ? piece.base : piece.skin;
        origin = base.offset(section);
        light = piece.light;
        minY = space.real.getMinBuildHeight();
        height = space.real.getHeight();
        renderer = Minecraft.getInstance().getBlockRenderer().getModelRenderer();
        for (Direction d : DIRECTIONS) {
            shades[d.ordinal()] = space.getShade(d, false);
            shades[d.ordinal()+6] = space.getShade(d, true);
        }
    }

    static CompletableFuture<PieceBake> start(ClientSpace space, ClientPieces.Piece piece, BlockPos section, Vec3 eye) {
        var snapshot = new PieceBake(space, piece, section, eye);
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        var pos = new BlockPos.MutableBlockPos();
        int sx = section.getX(), sy = section.getY(), sz = section.getZ();
        for (int y=-1; y<=16; y++) for (int z=-1; z<=16; z++) for (int x=-1; x<=16; x++) {
            if (!piece.cells.contains(BlockPos.asLong(sx+x, sy+y, sz+z))) continue;
            pos.set(piece.base.getX()+sx+x, piece.base.getY()+sy+y, piece.base.getZ()+sz+z);
            BlockState state = space.getBlockState(pos);
            if (state.isAir()) continue;
            var data = space.getModelData(pos);
            if (state.hasBlockEntity() || !state.getFluidState().isEmpty() || state.getBlock().hasDynamicShape()
                    || state.getRenderShape() != RenderShape.MODEL || (data != null && data != ModelData.EMPTY)
                    || !state.getBlock().getClass().getName().startsWith("net.minecraft.world.level.block.")) return null;
            if (!snapshot.models.containsKey(state)) {
                var model = dispatcher.getBlockModel(state);
                if (!(model instanceof net.minecraft.client.resources.model.SimpleBakedModel
                        || model instanceof net.minecraft.client.resources.model.WeightedBakedModel)) return null;
                snapshot.models.put(state, new Model(model, TerrainMaterials.of(state)));
            }
            snapshot.blocks[index(x,y,z)] = state;
        }
        ACTIVE.incrementAndGet();
        try {
            return CompletableFuture.supplyAsync(() -> {
                try { snapshot.build(); return snapshot; }
                finally { ACTIVE.decrementAndGet(); }
            }, net.minecraft.Util.backgroundExecutor());
        } catch (RuntimeException e) {
            ACTIVE.decrementAndGet();
            return null;
        }
    }

    private void build() {
        var memory = new IdentityHashMap<RenderType,ByteBufferBuilder>();
        var builders = new IdentityHashMap<RenderType,BufferBuilder>();
        var pose = new PoseStack();
        var random = RandomSource.create();
        try {
            for (int y=0; y<16; y++) for (int z=0; z<16; z++) for (int x=0; x<16; x++) {
                BlockState state = blocks[index(x,y,z)];
                if (state == null) continue;
                low[0]=Math.min(low[0],x); low[1]=Math.min(low[1],y); low[2]=Math.min(low[2],z);
                high[0]=Math.max(high[0],x); high[1]=Math.max(high[1],y); high[2]=Math.max(high[2],z);
                var model = models.get(state);
                BlockPos at = origin.offset(x,y,z);
                long seed = state.getSeed(at);
                random.setSeed(seed);
                for (var type : model.baked.getRenderTypes(state,random,ModelData.EMPTY)) {
                    var out = builders.computeIfAbsent(type, t -> {
                        var mem = new ByteBufferBuilder(65536);
                        memory.put(t,mem);
                        return new BufferBuilder(mem,VertexFormat.Mode.QUADS,DefaultVertexFormat.BLOCK);
                    });
                    pose.pushPose();
                    pose.translate(x,y,z);
                    ((MaterialSink)out).gdynworld$material(model.material);
                    renderer.tesselateBlock(this,model.baked,state,at,pose,out,true,random,seed,
                            OverlayTexture.NO_OVERLAY,ModelData.EMPTY,type);
                    ((MaterialSink)out).gdynworld$material(-1);
                    pose.popPose();
                }
            }
            for (var entry : builders.entrySet()) {
                try (var sorted = entry.getKey() == RenderType.translucent() ? new ByteBufferBuilder(4096) : null;
                     var mesh = entry.getValue().build()) {
                    if (mesh == null) continue;
                    if (sorted != null) mesh.sortQuads(sorted,VertexSorting.byDistance((float)eye.x,(float)eye.y,(float)eye.z));
                    var indices=mesh.indexBuffer();
                    layers.put(entry.getKey(),new Data(PieceMesh.bytes(mesh.vertexBuffer()),
                            indices==null ? null : PieceMesh.bytes(indices),mesh.drawState()));
                }
            }
        } finally {
            memory.values().forEach(ByteBufferBuilder::close);
        }
    }

    private static int index(int x,int y,int z) { return ((y+1)*18+z+1)*18+x+1; }
    @Override public BlockState getBlockState(BlockPos pos) {
        int x=pos.getX()-origin.getX(), y=pos.getY()-origin.getY(), z=pos.getZ()-origin.getZ();
        if (x < -1 || x > 16 || y < -1 || y > 16 || z < -1 || z > 16) return AIR;
        var state=blocks[index(x,y,z)];
        return state==null ? AIR : state;
    }
    @Override public int getBrightness(LightLayer layer,BlockPos at) {
        var local=at.subtract(base);
        return layer==LightLayer.SKY ? light.sky(local) : light.block(local);
    }
    @Override public int getRawBrightness(BlockPos at,int darken) {
        return Math.max(getBrightness(LightLayer.BLOCK,at),getBrightness(LightLayer.SKY,at)-darken);
    }
    @Override public int getHeight() { return height; }
    @Override public int getMinBuildHeight() { return minY; }
    @Override public float getShade(Direction d,boolean shade) { return shades[d.ordinal()+(shade?6:0)]; }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public ModelData getModelData(BlockPos pos) { return ModelData.EMPTY; }
    // 依赖实时世界的模型走主线程回退，绝不在线程池里访问客户端区块。
    @Override public LevelLightEngine getLightEngine() { throw new UnsupportedOperationException(); }
    @Override public int getBlockTint(BlockPos pos,ColorResolver resolver) { throw new UnsupportedOperationException(); }
}
