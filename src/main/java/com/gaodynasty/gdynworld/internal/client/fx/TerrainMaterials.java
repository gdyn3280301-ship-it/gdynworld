package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.slf4j.Logger;

import net.minecraft.core.Direction;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.jetbrains.annotations.Nullable;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * 地形材质 ID：脚本按方块 ID / 方块标签 / 流体 ID 声明材质键，客户端在主线程编成按方块状态编号查的只读表（每代最多 255 种，0 = 没声明）。
 * 区块编译线程只读表，把编号写进原版 {@code BLOCK} 顶点格式最后那个空字节（{@link com.gaodynasty.gdynworld.internal.mixin.client.BufferBuilderMixin}）。
 * 规则或标签变了，下一个客户端刻重编表并重建区块网格。没有规则时不写。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class TerrainMaterials {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int MAX = 255;

    private static final class Rule implements RenderHooks.Binding {
        final String key;
        final List<String> blocks, fluids;
        final boolean waterlogged;
        int faces;
        List<String> sprites = List.of();
        boolean perFace;
        final Class<?> owner = ScriptOwner.caller();
        boolean closed;

        Rule(String key, List<String> blocks, List<String> fluids, boolean waterlogged) {
            this.key = key;
            this.blocks = blocks;
            this.fluids = fluids;
            this.waterlogged = waterlogged;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            var next = new ArrayList<>(rules);
            next.remove(this);
            rules = List.copyOf(next);
            dirty = true;
        }
    }

    /** 逐面 / 逐贴图规则：面掩码（6 位，0 = 所有面）、贴图匹配（空 = 不限），命中时写 value。 */
    private record FaceRule(int faces, List<String> sprites, byte value) {
        boolean matches(Direction face, @Nullable TextureAtlasSprite sprite) {
            if (faces != 0 && (face == null || (faces & (1 << face.get3DDataValue())) == 0)) return false;
            if (sprites.isEmpty()) return true;
            if (sprite == null) return false;
            String name = com.gaodynasty.gdynworld.internal.client.joined.JoinedSprites.base(sprite.contents().name()).toString();
            for (String p : sprites) {
                if (p.endsWith("*") ? name.startsWith(p.substring(0, p.length() - 1)) : name.equals(p)) return true;
            }
            return false;
        }
    }

    private record Tables(byte[] blocks, byte[] fluids, byte[] waterlogged, FaceRule[][] faces, List<String> keys) {}

    private static List<Rule> rules = List.of();
    private static volatile Tables tables;
    private static boolean dirty;
    private static int version;

    private TerrainMaterials() {}

    public static RenderHooks.Binding define(String key, List<String> blocks, List<String> fluids, boolean waterlogged) {
        ResourceLocation.parse(Objects.requireNonNull(key));
        var rule = new Rule(key, List.copyOf(blocks), List.copyOf(fluids), waterlogged);
        var next = new ArrayList<>(rules);
        next.add(rule);
        rules = List.copyOf(next);
        dirty = true;
        return rule;
    }

    /** 逐面 / 逐贴图材质：这些方块里朝 {@code faces}（空 = 所有面）、贴图匹配 {@code sprites}（ID 或前缀*，空 = 不限）的面用这个键，盖过整块的材质。 */
    public static RenderHooks.Binding defineFaces(String key, List<String> blocks, Set<Direction> faces, List<String> sprites) {
        ResourceLocation.parse(Objects.requireNonNull(key));
        var rule = new Rule(key, List.copyOf(blocks), List.of(), false);
        for (Direction d : faces) rule.faces |= 1 << d.get3DDataValue();
        rule.sprites = List.copyOf(sprites);
        rule.perFace = true;
        var next = new ArrayList<>(rules);
        next.add(rule);
        rules = List.copyOf(next);
        dirty = true;
        return rule;
    }

    /** 有没有逐面规则（没有时区块编译不必逐面问）。 */
    public static boolean hasFaceRules() {
        Tables t = current();
        return t != null && t.faces != null;
    }

    /** 区块编译线程：这一面的覆盖编号，-1 = 不覆盖。 */
    public static int face(BlockState state, @Nullable Direction face, @Nullable TextureAtlasSprite sprite) {
        Tables t = current();
        if (t == null || t.faces == null) return -1;
        int id = Block.getId(state);
        if (id < 0 || id >= t.faces.length || t.faces[id] == null) return -1;
        FaceRule[] list = t.faces[id];
        for (int i = list.length - 1; i >= 0; i--) if (list[i].matches(face, sprite)) return list[i].value & 0xFF;   // 后登记的优先
        return -1;
    }

    /** 当前这一代里材质键的编号（1～255）；没声明或还没编好返回 0。 */
    public static int index(String key) {
        Tables t = tables;
        if (t == null) return 0;
        int i = t.keys.indexOf(key);
        return i < 0 ? 0 : i + 1;
    }

    private static final ThreadLocal<Tables> PINNED = new ThreadLocal<>();

    /** 区块编译开始：整个区段用同一代表（中途换代时这一段整段按旧代写，换代后的 allChanged 会丢掉它）。 */
    public static void pin() {
        PINNED.set(tables);
    }

    public static void unpin() {
        PINNED.remove();
    }

    private static Tables current() {
        Tables t = PINNED.get();
        return t != null ? t : tables;
    }

    /** 区块编译线程：-1 = 不写。 */
    public static int of(BlockState state) {
        Tables t = current();
        if (t == null) return -1;
        int id = Block.getId(state);
        return id >= 0 && id < t.blocks.length ? t.blocks[id] & 0xFF : 0;
    }

    /** {@code inBlock}：流体在非流体方块里（含水方块），有含水专用材质时用它。 */
    public static int of(FluidState state, boolean inBlock) {
        Tables t = current();
        if (t == null) return -1;
        int id = BuiltInRegistries.FLUID.getId(state.getType());
        if (id < 0 || id >= t.fluids.length) return 0;
        if (inBlock && t.waterlogged[id] != 0) return t.waterlogged[id] & 0xFF;
        return t.fluids[id] & 0xFF;
    }

    /** 换过几次编号表。自己存着带编号的网格的（船身方块）看它变了就重建。 */
    public static int version() {
        return version;
    }

    public static boolean active() {
        return tables != null;
    }

    public static void clear() {
        for (Rule r : rules) r.closed = true;
        if (!rules.isEmpty()) dirty = true;
        rules = List.of();
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (Rule r : rules) if (ScriptOwner.stale(stale, r.owner)) r.close();
    }

    @SubscribeEvent
    static void onTags(TagsUpdatedEvent event) {
        if (!rules.isEmpty()) dirty = true;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (!dirty) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            if (rules.isEmpty()) {
                tables = null;
                dirty = false;
            }
            return;
        }
        dirty = false;
        Tables before = tables;
        tables = rules.isEmpty() ? null : build(rules);
        version++;
        if (before != null || tables != null) mc.levelRenderer.allChanged();
    }

    private static Tables build(List<Rule> rules) {
        List<String> keys = new ArrayList<>();
        byte[] blocks = new byte[Block.BLOCK_STATE_REGISTRY.size()];
        byte[] fluids = new byte[BuiltInRegistries.FLUID.size()];
        byte[] waterlogged = new byte[fluids.length];
        FaceRule[][] faces = null;
        for (Rule r : rules) {   // 后登记的覆盖先登记的
            int index = keys.indexOf(r.key);
            if (index < 0) {
                if (keys.size() >= MAX) {
                    LOGGER.warn("Terrain material {} skipped: more than {} materials", r.key, MAX);
                    continue;
                }
                keys.add(r.key);
                index = keys.size() - 1;
            }
            byte value = (byte) (index + 1);
            if (r.perFace) {
                if (faces == null) faces = new FaceRule[blocks.length][];
                var face = new FaceRule(r.faces, r.sprites, value);
                for (BlockState s : states(r.key, r.blocks)) {
                    int id = Block.getId(s);
                    FaceRule[] old = faces[id];
                    FaceRule[] grown = old == null ? new FaceRule[1] : java.util.Arrays.copyOf(old, old.length + 1);
                    grown[grown.length - 1] = face;
                    faces[id] = grown;
                }
                continue;
            }
            for (String entry : r.blocks) {
                if (entry.startsWith("#")) {
                    var tag = TagKey.create(Registries.BLOCK, ResourceLocation.parse(entry.substring(1)));
                    for (BlockState s : Block.BLOCK_STATE_REGISTRY) {
                        if (s.is(tag)) blocks[Block.getId(s)] = value;
                    }
                } else {
                    var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(entry)).orElse(null);
                    if (block == null) {
                        LOGGER.warn("Terrain material {}: unknown block {}", r.key, entry);
                        continue;
                    }
                    for (BlockState s : block.getStateDefinition().getPossibleStates()) blocks[Block.getId(s)] = value;
                }
            }
            for (String entry : r.fluids) {
                Fluid fluid = BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse(entry)).orElse(null);
                if (fluid == null) {
                    LOGGER.warn("Terrain material {}: unknown fluid {}", r.key, entry);
                    continue;
                }
                for (Fluid f : BuiltInRegistries.FLUID) {
                    if (f.isSame(fluid)) (r.waterlogged ? waterlogged : fluids)[BuiltInRegistries.FLUID.getId(f)] = value;   // 静止和流动算一种
                }
            }
        }
        return new Tables(blocks, fluids, waterlogged, faces, List.copyOf(keys));
    }

    private static List<BlockState> states(String key, List<String> entries) {
        List<BlockState> out = new ArrayList<>();
        for (String entry : entries) {
            if (entry.startsWith("#")) {
                var tag = TagKey.create(Registries.BLOCK, ResourceLocation.parse(entry.substring(1)));
                for (BlockState s : Block.BLOCK_STATE_REGISTRY) if (s.is(tag)) out.add(s);
            } else {
                var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(entry)).orElse(null);
                if (block == null) LOGGER.warn("Terrain material {}: unknown block {}", key, entry);
                else out.addAll(block.getStateDefinition().getPossibleStates());
            }
        }
        return out;
    }
}
