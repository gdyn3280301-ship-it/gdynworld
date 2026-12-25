package com.gaodynasty.gdynworld.internal.client.reload;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 不重拼图集就加贴图：内存资源包里放一张空白的大图（{@link #PAGE}），原版拼图集时给它留出地方，以后新贴图直接写在这块地方里，
 * 登记成图集里的一张普通贴图。会动的贴图也行。图集重拼一次，这块地方就空出来（那些贴图由原版自己排进去了）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class HotSprites {
    /** 空白页的贴图名和边长。512 能放一千张 16×16 的，显存 1.3 MB。 */
    public static final ResourceLocation PAGE = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "item/slot_page");
    public static final int SIZE = 512;

    /** 一排格子：同一排里的高度差不多，从左往右放。 */
    private static final class Row {
        final int y, height;
        int x;

        Row(int y, int height) {
            this.y = y;
            this.height = height;
        }
    }

    private static List<Row> rows = new ArrayList<>();
    private static int below, placed, stitches;

    private HotSprites() {}

    /** 那张空白图，给内存资源包用。 */
    public static byte[] page() {
        try (NativeImage img = new NativeImage(SIZE, SIZE, true)) {
            return img.asByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @SubscribeEvent
    static void onStitched(TextureAtlasStitchedEvent event) {
        if (!TextureAtlas.LOCATION_BLOCKS.equals(event.getAtlas().location())) return;
        rows = new ArrayList<>();
        below = placed = 0;
        stitches++;
    }

    /** 方块图集重拼过几次：中间变过，后台按旧图集准备的就不能用了。 */
    public static int stitches() { return stitches; }

    /** 上次重拼以后加了几张。 */
    public static int placed() { return placed; }

    /** 空白页现在的样子，抄一份给后台排位置用。 */
    public static final class Room {
        private final int x, y, width, height, mip;
        private final List<Row> rows = new ArrayList<>();
        private int below = HotSprites.below;

        private Room(TextureAtlas atlas, TextureAtlasSprite page) {
            x = page.getX();
            y = page.getY();
            width = atlas.width;
            height = atlas.height;
            mip = page.contents().byMipLevel.length - 1;
            for (Row r : HotSprites.rows) {
                Row copy = new Row(r.y, r.height);
                copy.x = r.x;
                rows.add(copy);
            }
        }

        /** 占一块地方，返回在页里的 x | y << 16，放不下是 -1。 */
        private int take(int w, int h, int align) {
            w = (w + align - 1) / align * align;
            h = (h + align - 1) / align * align;
            Row best = null;
            for (Row r : rows) if (r.height >= h && r.height <= h * 2 && r.x + w <= SIZE && (best == null || r.height < best.height)) best = r;
            if (best == null) {
                if (w > SIZE || below + h > SIZE) return -1;
                rows.add(best = new Row(below, h));
                below += h;
            }
            int x = best.x;
            best.x += w;
            return x | best.y << 16;
        }
    }

    /** 渲染线程调。图集里没有空白页是 null。 */
    public static @Nullable Room room() {
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite page = atlas.texturesByName.get(PAGE);
        return page == null || page.contents().width() != SIZE ? null : new Room(atlas, page);
    }

    /**
     * 按名字从现在的资源里读这些贴图，解码、算 mipmap、排好位置，还没进图集。后台线程调。
     *
     * @return 放不下、读不了、比 mipmap 还小：null，调用方走整个重载
     */
    public static @Nullable Map<ResourceLocation, TextureAtlasSprite> load(Room room, Collection<ResourceLocation> names) {
        int align = Math.max(16, 1 << room.mip);
        SpriteResourceLoader loader = SpriteResourceLoader.create(SpriteLoader.DEFAULT_METADATA_SECTIONS);
        var resources = Minecraft.getInstance().getResourceManager();
        Map<ResourceLocation, TextureAtlasSprite> fresh = new LinkedHashMap<>();
        List<SpriteContents> loaded = new ArrayList<>();
        boolean ok = false;
        try {
            for (ResourceLocation name : names) {
                var file = resources.getResource(name.withPath(p -> "textures/" + p + ".png"));
                SpriteContents c = file.isEmpty() ? null : loader.loadSprite(name, file.get());
                if (c == null) return null;
                loaded.add(c);
                if (c.width() >> room.mip == 0 || c.height() >> room.mip == 0) return null;   // 原版遇到这种会把整个图集的 mipmap 降级
                int at = room.take(c.width(), c.height(), align);
                if (at < 0) return null;
                c.increaseMipLevel(room.mip);
                fresh.put(name, new TextureAtlasSprite(TextureAtlas.LOCATION_BLOCKS, c, room.width, room.height,
                        room.x + (at & 0xFFFF), room.y + (at >> 16)));
            }
            ok = true;
            return fresh;
        } finally {
            if (!ok) loaded.forEach(SpriteContents::close);
        }
    }

    /** 把 {@link #load} 好的写进方块图集，同名的换掉。渲染线程调。 */
    public static void place(Room room, Map<ResourceLocation, TextureAtlasSprite> fresh) {
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        atlas.bind();
        var all = new HashMap<>(atlas.texturesByName);
        var contents = new ArrayList<>(atlas.sprites);
        var moving = new ArrayList<>(atlas.animatedTextures);
        for (var e : fresh.entrySet()) {
            TextureAtlasSprite s = e.getValue();
            s.uploadFirstFrame();
            all.put(e.getKey(), s);   // 被换掉的那张还登记在 contents 里，图集重拼时一起关
            contents.add(s.contents());
            var ticker = s.createTicker();
            if (ticker != null) moving.add(ticker);
        }
        atlas.texturesByName = Map.copyOf(all);
        atlas.sprites = List.copyOf(contents);
        atlas.animatedTextures = List.copyOf(moving);
        rows = room.rows;
        below = room.below;
        placed += fresh.size();
    }

    /** 图集里现在有没有这张。 */
    static @Nullable TextureAtlasSprite find(ResourceLocation name) {
        return Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).texturesByName.get(name);
    }
}
