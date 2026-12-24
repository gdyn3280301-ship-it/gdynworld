package com.gaodynasty.gdynworld.internal.client.far;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** 一种方块远看顶上和侧面平均什么颜色（算不算实心见 FarScan.kind）。贴图只能在主线程读，远景线程碰到没见过的就排队等。 */
final class FarBlocks {
    /** 颜色是 RGB；{@code *Tint} 是要再乘生物群系颜色的编号，-1 不用。 */
    record Look(int top, int side, int topTint, int sideTint) {}

    private static final Look NONE = new Look(0, 0, -1, -1);

    private volatile AtomicReferenceArray<Look> looks = new AtomicReferenceArray<>(Block.BLOCK_STATE_REGISTRY.size());
    private final Queue<BlockState> missing = new ConcurrentLinkedQueue<>();
    private final Map<TextureAtlasSprite, Integer> sprites = new IdentityHashMap<>();

    /** 还没算过返回 null，下一刻主线程会算好。 */
    @Nullable
    Look of(BlockState state) {
        int id = Block.BLOCK_STATE_REGISTRY.getId(state);
        if (id < 0) return NONE;
        Look l = looks.get(id);
        if (l == null) missing.add(state);
        return l;
    }

    void forget() {
        sprites.clear();
        looks = new AtomicReferenceArray<>(looks.length());
    }

    void tick() {
        for (BlockState s; (s = missing.poll()) != null; ) {
            int id = Block.BLOCK_STATE_REGISTRY.getId(s);
            if (looks.get(id) == null) looks.set(id, look(s));
        }
    }

    private Look look(BlockState s) {
        try {
            var fluid = s.getFluidState();
            if (s.getBlock() instanceof LiquidBlock && !fluid.isEmpty()) {
                var sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(IClientFluidTypeExtensions.of(fluid).getStillTexture());
                int c = average(sprite);
                return new Look(c, c, fluid.is(FluidTags.WATER) ? 0 : -1, -1);
            }
            if (s.isAir() || s.getRenderShape() == net.minecraft.world.level.block.RenderShape.INVISIBLE) return NONE;
            var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(s);
            BakedQuad up = quad(model.getQuads(s, Direction.UP, RandomSource.create(42), ModelData.EMPTY, null), null);
            BakedQuad side = quad(model.getQuads(s, Direction.NORTH, RandomSource.create(42), ModelData.EMPTY, null), null);
            var loose = model.getQuads(s, null, RandomSource.create(42), ModelData.EMPTY, null);
            if (up == null) up = quad(loose, Direction.UP);
            if (side == null) side = quad(loose, Direction.NORTH);
            int any = average(model.getParticleIcon(ModelData.EMPTY));
            return new Look(up == null ? any : average(up.getSprite()), side == null ? any : average(side.getSprite()),
                    up == null || !up.isTinted() ? -1 : up.getTintIndex(), side == null || !side.isTinted() ? -1 : side.getTintIndex());
        } catch (RuntimeException e) {
            return NONE;   // 别的模组的方块离开世界就报错：远处不画它
        }
    }

    private static @Nullable BakedQuad quad(List<BakedQuad> quads, @Nullable Direction facing) {
        for (BakedQuad q : quads) if (facing == null || q.getDirection() == facing) return q;
        return null;
    }

    /** 不透明的像素平均，按亮度平均不按数值平均，和贴图缩小时一样。 */
    private int average(TextureAtlasSprite sprite) {
        return sprites.computeIfAbsent(sprite, t -> {
            double r = 0, g = 0, b = 0, n = 0;
            int w = t.contents().width(), h = t.contents().height();
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int p = t.getPixelRGBA(0, x, y);
                if (p >>> 24 < 26) continue;
                r += (p & 255) * (p & 255);
                g += (p >> 8 & 255) * (p >> 8 & 255);
                b += (p >> 16 & 255) * (p >> 16 & 255);
                n++;
            }
            return n == 0 ? 0x808080 : (int) Math.sqrt(r / n) << 16 | (int) Math.sqrt(g / n) << 8 | (int) Math.sqrt(b / n);
        });
    }
}
