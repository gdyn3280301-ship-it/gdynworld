package com.gaodynasty.gdynworld.internal.client.reload;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinWorkerThread;

/**
 * 图集里的贴图原版是一张一张传给显卡的（每张还要乘 mipmap 层数），几千次。这里先在内存里拼好，每层只传一次。
 * 后台换资源（{@link QuietReload}）时连拼也提前在后台做完，换上去那一下只剩上传。
 */
public final class AtlasUpload {
    /** 比这还大的图集照原版传，免得一下多占太多内存（拼的时候每像素 4 字节）。 */
    private static final long LARGEST = 8192L * 4096;

    private static final List<TextureAtlasSprite> WAITING = new ArrayList<>();

    /** 后台拼好、等着上传的：图集里的贴图表 → 每层 mipmap 一张。 */
    private static final Map<Map<?, ?>, NativeImage[]> READY = new IdentityHashMap<>();

    private AtlasUpload() {}

    /** 后台换资源时，mipmap 算好以后接着把整张拼好。原版等这个做完才开始换。 */
    public static SpriteLoader.Preparations ahead(SpriteLoader.Preparations p, Executor executor) {
        // 传进来的 executor 被原版包了一层，认不出来；看现在在哪个线程池里
        if (!(Thread.currentThread() instanceof ForkJoinWorkerThread t) || t.getPool() != QuietReload.workers() || (long) p.width() * p.height() > LARGEST) return p;
        var done = p.readyForUpload().thenRunAsync(() -> {
            NativeImage[] images = levels(p.regions().values(), p.width(), p.height());
            synchronized (READY) {
                READY.put(p.regions(), images);
            }
        }, executor);
        return new SpriteLoader.Preparations(p.width(), p.height(), p.mipLevel(), p.missing(), p.regions(), done);
    }

    /** 这次换资源结束了（也可能换失败了）：没用上的放掉。 */
    static void drop() {
        synchronized (READY) {
            for (NativeImage[] images : READY.values()) close(images);
            READY.clear();
        }
    }

    private static void close(NativeImage[] images) {
        for (NativeImage i : images) if (i != null) i.close();
    }

    private static NativeImage[] levels(Collection<TextureAtlasSprite> sprites, int width, int height) {
        int n = 0;
        for (TextureAtlasSprite s : sprites) n = Math.max(n, s.contents().byMipLevel.length);
        while (n > 0 && (width >> n - 1 <= 0 || height >> n - 1 <= 0)) n--;
        NativeImage[] out = new NativeImage[n];
        try {
            for (int level = 0; level < n; level++) {
                out[level] = new NativeImage(width >> level, height >> level, true);
                for (TextureAtlasSprite s : sprites) put(out[level], s, level);
            }
            return out;
        } catch (Throwable t) {
            close(out);
            throw t;
        }
    }

    /** 先记下来，等 {@link #flush}。不归这里管的返回 false，调用方照原版传。 */
    public static boolean later(TextureAtlas atlas, TextureAtlasSprite sprite) {
        if (!GdynClientConfig.quietReload() || (long) atlas.width * atlas.height > LARGEST) return false;
        WAITING.add(sprite);
        return true;
    }

    /** 图集已经绑好。 */
    public static void flush(TextureAtlas atlas, Map<?, ?> regions) {
        NativeImage[] images;
        synchronized (READY) {
            images = READY.remove(regions);
        }
        try {
            if (WAITING.isEmpty()) return;
            if (images == null) images = levels(WAITING, atlas.width, atlas.height);
            for (int level = 0; level < images.length; level++) {
                images[level].upload(level, 0, 0, 0, 0, images[level].getWidth(), images[level].getHeight(), images.length > 1, false);
            }
        } finally {
            WAITING.clear();
            if (images != null) close(images);
        }
    }

    private static void put(NativeImage all, TextureAtlasSprite s, int level) {
        SpriteContents c = s.contents();
        int w = c.width() >> level, h = c.height() >> level;
        if (level >= c.byMipLevel.length || w <= 0 || h <= 0) return;
        int fx = 0, fy = 0;
        if (c.animatedTexture != null) {
            int first = c.animatedTexture.frames.get(0).index;
            fx = c.animatedTexture.getFrameX(first) * c.width() >> level;
            fy = c.animatedTexture.getFrameY(first) * c.height() >> level;
        }
        NativeImage from = c.byMipLevel[level];
        int x = s.getX() >> level, y = s.getY() >> level;
        if (x + w > all.getWidth() || y + h > all.getHeight() || fx + w > from.getWidth() || fy + h > from.getHeight()) return;
        from.checkAllocated();
        for (int row = 0; row < h; row++) {
            MemoryUtil.memCopy(from.pixels + ((long) (fy + row) * from.getWidth() + fx) * 4,
                    all.pixels + ((long) (y + row) * all.getWidth() + x) * 4, w * 4L);
        }
    }
}
