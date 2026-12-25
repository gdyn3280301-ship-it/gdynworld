package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.SpatialData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/** 每种方块大概什么颜色、挡不挡光、发什么光。从地图颜色和贴图算，模组的方块也不用配；只算一次。 */
public final class BlockTones {
    private static final Map<SpriteContents, Integer> GLOW = new WeakHashMap<>();
    private static int[] table = new int[0];

    private BlockTones() {}

    /** 资源重载后贴图可能换了。 */
    public static void clear() {
        table = new int[0];
        GLOW.clear();
    }

    /** 光是什么颜色（0xRRGGBB）：贴图里亮的地方的平均色，提到最亮。 */
    public static int glow(BlockState s) {
        var sprite = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(s).contents();
        return GLOW.computeIfAbsent(sprite, c -> average(c, 6, true));
    }

    private static int average(SpriteContents c, int power, boolean light) {
        var image = c.getOriginalImage();
        double r = 0, g = 0, b = 0, all = 0;
        for (int y = 0; y < c.height(); y++) for (int x = 0; x < c.width(); x++) {
            int v = image.getPixelRGBA(x, y);   // 存的是 ABGR
            double red = v & 255, green = v >> 8 & 255, blue = v >> 16 & 255, w = Math.pow(Math.max(red, Math.max(green, blue)) / 255, power) * (v >>> 24);
            r += red * w;
            g += green * w;
            b += blue * w;
            all += w;
        }
        if (!light) return all <= 0 ? 0x808080 : (int) (r / all) << 16 | (int) (g / all) << 8 | (int) (b / all);
        double top = Math.max(r, Math.max(g, b));
        // 贴图偏艳，光掺一点白才自然
        return top <= 0 ? 0xFFD9A8 : (int) (60 + 195 * r / top) << 16 | (int) (60 + 195 * g / top) << 8 | (int) (60 + 195 * b / top);
    }

    private static int tone(BlockState s) {
        int id = Block.getId(s);
        if (id >= table.length) table = Arrays.copyOf(table, Math.max(id + 1, Block.BLOCK_STATE_REGISTRY.size()));
        int v = table[id];
        if (v != 0) return v == 1 ? 0 : v;
        int emit = s.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), rgb;
        if (emit > 0) rgb = glow(s);
        else {
            int map = s.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
            rgb = map != 0 ? map : average(Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(s).contents(), 0, false);
        }
        int block = s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? 15 : s.getBlock() instanceof LeavesBlock ? 9
                : s.getBlock() instanceof net.minecraft.world.level.block.BeaconBeamBlock ? 3 : 0;
        v = block == 0 && emit == 0 ? 0 : (block << 4 | emit) << 24 | (rgb & 255) << 16 | rgb & 0xFF00 | rgb >> 16 & 255;
        table[id] = v == 0 ? 1 : v;
        return v;
    }

    /** 见 {@link SpatialData#tones}。 */
    @Nullable
    public static int[] section(long key) {
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        LevelChunk chunk = level.getChunkSource().getChunk(SectionPos.x(key), SectionPos.z(key), false);
        int index = level.getSectionIndexFromSectionY(SectionPos.y(key));
        if (chunk == null || index < 0 || index >= chunk.getSectionsCount()) return null;
        LevelChunkSection section = chunk.getSection(index);
        if (section.hasOnlyAir()) return null;
        int[] out = new int[4096];
        for (int i = 0; i < 4096; i++) {
            BlockState s = section.getBlockState(i & 15, i >> 8, i >> 4 & 15);
            if (!s.isAir()) out[i] = tone(s);
        }
        return out;
    }
}
