package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.physics.air.AirMap;
import com.gaodynasty.gdynworld.internal.physics.air.AirView;
import com.gaodynasty.gdynworld.internal.physics.air.Waters;
import com.gaodynasty.gdynworld.internal.physics.space.PieceSync;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/** 客户端船里的房间：站在里面不算泡在水里，外面的水面不画进来，漏进来的水画出来。只有碰着水的船才找房间。 */
final class ClientAir implements AirView {
    private final ClientPieces.Piece piece;
    private PieceSync.@Nullable Air told;
    private @Nullable AirMap map;
    private int version = -1, up = -1;
    private @Nullable CompletableFuture<AirMap> making;
    private double[] water = {}, surface = {};
    private @Nullable Waters waters;
    private boolean wet;

    ClientAir(ClientPieces.Piece piece) {
        this.piece = piece;
    }

    void receive(PieceSync.Air p) {
        told = p;
        match();
    }

    private void match() {
        if (map == null || told == null) return;
        water = new double[map.rooms()];
        surface = new double[map.rooms()];
        java.util.Arrays.fill(surface, Double.NEGATIVE_INFINITY);
        for (int i = 0; i < told.rooms().length; i++) {
            BlockPos c = BlockPos.of(told.rooms()[i]);
            int r = map.at(c.getX(), c.getY(), c.getZ());
            if (r >= 0) water[r] += told.water()[i];
        }
    }

    void tick() {
        var e = piece.entry();
        if (told == null || e == null || e.surface == null) return;
        boolean any = false;
        for (float w : told.water()) any |= w > 0;
        waters = Waters.of(Minecraft.getInstance().level, e.surface.bounds());
        any |= waters != null;
        if (any != wet) AirView.wet(Minecraft.getInstance().level, this, wet = any);
        if (making != null && making.isDone()) {
            map = making.join();
            making = null;
            match();
        }
        if (!any) return;
        if (making == null && (version != piece.shape.version || up != told.up())) {
            version = piece.shape.version;
            up = told.up();
            var source = AirMap.Source.of(piece.shape, up, map);
            making = Workers.async(() -> AirMap.build(source));
        }
        if (map != null) for (int r = 0; r < water.length; r++) surface[r] = water[r] > 0.01 ? map.level(r, piece.pose(), water[r]) : Double.NEGATIVE_INFINITY;
    }

    void close() {
        if (wet) AirView.wet(Minecraft.getInstance().level, this, wet = false);
    }

    @Override public Pose pose() { return piece.pose(); }
    @Override public Vec3 middle() { return piece.middle(); }
    @Override public double radius() { return piece.radius(); }
    @Override public @Nullable AirMap map() { return map; }
    @Override public double surface(int room) { return room < surface.length ? surface[room] : Double.NEGATIVE_INFINITY; }

    /** 先画里面的水面，再把外面的水面挖掉一块（和原版船底用的一样，只写深度）。 */
    void render(Pose pose, Vec3 cam, PoseStack stack, MultiBufferSource.BufferSource buffers) {
        if (!wet || map == null || surface.length != map.rooms()) return;
        var level = Minecraft.getInstance().level;
        var fluid = IClientFluidTypeExtensions.of(Fluids.WATER);
        var sprite = Minecraft.getInstance().getTextureAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).apply(fluid.getStillTexture());
        var at = BlockPos.containing(pose.position());
        int color = 0xCC000000 | BiomeColors.getAverageWaterColor(level, at) & 0xFFFFFF;
        var m = stack.last().pose();
        for (int r = 0; r < surface.length; r++) {
            double h = surface[r];
            if (h == Double.NEGATIVE_INFINITY) continue;
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(pose.position().x, h + 1, pose.position().z));
            VertexConsumer out = buffers.getBuffer(RenderType.translucentMovingBlock());
            boolean above = cam.y > h;
            map.slice(r, pose, (x, z) -> h, (p, n) -> quads(p, n, above, (x, z) -> {
                float u = (float) (x - Math.floor(x / 4) * 4) / 4, v = (float) (z - Math.floor(z / 4) * 4) / 4;
                out.addVertex(m, (float) (x - cam.x), (float) (h - cam.y), (float) (z - cam.z)).setColor(color).setUv(sprite.getU(u), sprite.getV(v)).setLight(light).setNormal(0, 1, 0);
            }));
        }
        buffers.endBatch(RenderType.translucentMovingBlock());
        if (waters == null) return;
        Waters w = waters;
        VertexConsumer mask = buffers.getBuffer(RenderType.waterMask());
        for (int r = 0; r < surface.length; r++) {
            double own = surface[r];
            map.slice(r, pose, (x, z) -> {
                double h = w.at(x, z);
                return Double.isNaN(h) || own >= h - 0.05 ? Double.NaN : h;
            }, (p, n) -> {
                double h = p[n * 2];
                boolean above = cam.y > h;
                double y = h + (above ? 0.01 : -0.01) - cam.y;
                quads(p, n, above, (x, z) -> mask.addVertex(m, (float) (x - cam.x), (float) y, (float) (z - cam.z)));
            });
        }
        buffers.endBatch(RenderType.waterMask());
    }

    private interface Corner {
        void at(double x, double z);
    }

    /** 从上往下看逆时针的多边形拆成四边形。 */
    private static void quads(double[] p, int n, boolean above, Corner out) {
        for (int i = 1; i + 1 < n; i += 2) {
            int[] k = {0, i, i + 1, Math.min(i + 2, n - 1)};
            for (int j = 0; j < 4; j++) {
                int c = k[above ? j : 3 - j];
                out.at(p[c * 2], p[c * 2 + 1]);
            }
        }
    }
}
