package com.gaodynasty.gdynworld.internal.client.joined;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.MapCodec;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterSpriteSourceTypesEvent;

import java.util.HashSet;
import java.util.List;

/** 拼方块图集时，用当前资源包的原贴图算出去掉各边边框的样子，名字是 {@code gdynworld:joined/<去掉哪几边>/<命名空间>/<路径>}。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class JoinedSprites implements SpriteSource {
    /** 四边都去掉、只留四个角点。 */
    static final int CORNERS = 16;
    private static final String PREFIX = "joined/";
    private static final SpriteSourceType TYPE = new SpriteSourceType(MapCodec.unit(new JoinedSprites()));

    @SubscribeEvent
    static void register(RegisterSpriteSourceTypesEvent event) {
        event.register(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "joined"), TYPE);
    }

    static ResourceLocation name(ResourceLocation base, int cut) {
        return ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, PREFIX + cut + "/" + base.getNamespace() + "/" + base.getPath());
    }

    /** 是从哪张贴图算出来的；不是算出来的就是它自己。按贴图名找东西的地方用。 */
    public static ResourceLocation base(ResourceLocation name) {
        if (!name.getNamespace().equals(GdynWorld.MOD_ID) || !name.getPath().startsWith(PREFIX)) return name;
        String[] p = name.getPath().split("/", 4);
        return ResourceLocation.fromNamespaceAndPath(p[2], p[3]);
    }

    /** 上次拼图集用的规则。 */
    private static volatile List<JoinedRule> rules = List.of();

    /** 原贴图的配套图（法线那些）照 {@code name} 这张的去法也去一遍。{@code image} 归它关。 */
    public static NativeImage follow(ResourceLocation name, NativeImage image, int w, int h) {
        var base = base(name);
        if (base == name) return image;
        for (JoinedRule r : rules) if (JoinedRule.any(r.textures(), base)) try (image) {
            return cut(image, image.getWidth(), Math.min(image.getHeight(), Math.max(1, image.getWidth() * h / w)), r, Integer.parseInt(name.getPath().split("/", 3)[1]));
        }
        return image;
    }

    /** 去掉的边能不能是这几边。 */
    static boolean made(JoinedRule r, int cut) {
        return cut == CORNERS ? r.sides() == JoinedRule.ALL : cut > 0 && (cut & ~r.sides()) == 0;
    }

    @Override public void run(ResourceManager manager, Output output) {
        var done = new HashSet<ResourceLocation>();
        rules = JoinedRule.read(manager);
        for (JoinedRule r : rules) {
            manager.listResources("textures/block", p -> p.getPath().endsWith(".png") && JoinedRule.any(r.textures(), TEXTURE_ID_CONVERTER.fileToId(p))).forEach((file, resource) -> {
                var id = TEXTURE_ID_CONVERTER.fileToId(file);
                if (!done.add(id)) return;
                for (int c = 1; c <= CORNERS; c++) if (made(r, c)) {
                    int cut = c;
                    var name = name(id, cut);
                    output.add(name, loader -> loader.loadSprite(name, resource, (n, size, image, meta) -> {
                        try (image) {
                            return new SpriteContents(n, size, cut(image, size.width(), size.height(), r, cut), meta);
                        }
                    }));
                }
            });
        }
    }

    /** 动画的每一帧各算各的。 */
    private static NativeImage cut(NativeImage from, int w, int h, JoinedRule r, int cut) {
        var out = new NativeImage(from.format(), from.getWidth(), from.getHeight(), false);
        int sides = cut == CORNERS ? JoinedRule.ALL : cut;
        for (int y = 0; y < from.getHeight(); y++) for (int x = 0; x < from.getWidth(); x++) {
            int fx = x % w, fy = y % h;
            int sx = inward(fx, w, r, (sides & JoinedRule.LEFT) != 0, (sides & JoinedRule.RIGHT) != 0);
            int sy = inward(fy, h, r, (sides & JoinedRule.TOP) != 0, (sides & JoinedRule.BOTTOM) != 0);
            if (cut == CORNERS && sx != fx && sy != fy) {
                sx = fx;
                sy = fy;
            }
            out.setPixelRGBA(x, y, from.getPixelRGBA(x - fx + sx, y - fy + sy));
        }
        return out;
    }

    private static int inward(int at, int size, JoinedRule r, boolean low, boolean high) {
        int border = Math.max(1, Math.round(size * r.border() / 16F)), from = Math.max(1, Math.round(size * r.from() / 16F));
        if (low && at < border) at += from;
        else if (high && at >= size - border) at -= from;
        return Math.clamp(at, 0, size - 1);
    }

    @Override public SpriteSourceType type() { return TYPE; }
}
