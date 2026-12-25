package com.gaodynasty.gdynworld.internal.client.joined;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 哪些方块的贴图连成一片、去掉哪几边的边框。每份 {@code assets/<命名空间>/joined/<名字>.json} 一条，资源包放同名文件就能改，放新文件就能加：
 * <ul>
 *   <li>{@code blocks}：方块 ID，{@code *} 代表任意一段。挨着的是同一种方块才连。</li>
 *   <li>{@code textures}：要处理的贴图，同样能写 {@code *}；这些方块上别的贴图不动。</li>
 *   <li>{@code sides}：能去掉哪几边，{@code left right top bottom}，按贴图的方向；不写是四边。</li>
 *   <li>{@code border}：边框多宽，{@code from}：用往里多远的像素来补，都按贴图的十六分之一算；{@code from} 不写和边框一样宽。</li>
 * </ul>
 */
record JoinedRule(List<Pattern> blocks, List<Pattern> textures, int sides, int border, int from) {
    static final int LEFT = 1, RIGHT = 2, TOP = 4, BOTTOM = 8, ALL = 15;
    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Codec<Pattern> GLOB = Codec.STRING.xmap(
            s -> Pattern.compile("\\Q" + (s.contains(":") ? s : "minecraft:" + s).replace("*", "\\E.*\\Q") + "\\E"), Pattern::pattern);
    private static final Codec<Integer> SIDE = Codec.STRING.xmap(s -> switch (s) {
        case "left" -> LEFT;
        case "right" -> RIGHT;
        case "top" -> TOP;
        case "bottom" -> BOTTOM;
        default -> throw new IllegalArgumentException("unknown side " + s);
    }, String::valueOf);
    private static final Codec<JoinedRule> CODEC = RecordCodecBuilder.create(i -> i.group(
            GLOB.listOf().fieldOf("blocks").forGetter(JoinedRule::blocks),
            GLOB.listOf().fieldOf("textures").forGetter(JoinedRule::textures),
            SIDE.listOf().xmap(l -> l.stream().reduce(0, (a, b) -> a | b), List::of).optionalFieldOf("sides", ALL).forGetter(JoinedRule::sides),
            Codec.intRange(1, 8).optionalFieldOf("border", 1).forGetter(JoinedRule::border),
            Codec.intRange(0, 15).optionalFieldOf("from", 0).forGetter(JoinedRule::from)
    ).apply(i, (b, t, s, w, f) -> new JoinedRule(b, t, s, w, f == 0 ? w : f)));

    static List<JoinedRule> read(ResourceManager manager) {
        var out = new ArrayList<JoinedRule>();
        manager.listResources("joined", p -> p.getPath().endsWith(".json")).forEach((file, resource) -> {
            try (var in = resource.openAsReader()) {
                out.add(CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(in)).getOrThrow());
            } catch (Exception e) {
                LOGGER.error("Joined textures {} unreadable: {}", file, e.toString());
            }
        });
        return out;
    }

    static boolean any(List<Pattern> list, ResourceLocation id) {
        String s = id.toString();
        for (Pattern p : list) if (p.matcher(s).matches()) return true;
        return false;
    }
}
