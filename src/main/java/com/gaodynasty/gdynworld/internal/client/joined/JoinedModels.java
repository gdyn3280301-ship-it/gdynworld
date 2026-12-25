package com.gaodynasty.gdynworld.internal.client.joined;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 同种方块挨着时换成去掉边框的贴图（{@link JoinedRule}）。只包住规则里写了的方块的模型，别的方块不经过这里。
 * 哪边挨着随 {@link ModelData} 传给模型，所以凡是按原版流程问 {@code getModelData} 的画法（区块、物理方块片）都一样；
 * 拿在手里、单独画一块的没有邻居，照原样。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class JoinedModels {
    /** 周围哪几格是同种方块：低 6 位是六个面，往上 12 位是 {@link #DIAGONAL} 那些斜角，再往上各 4 位是上、下那格往四边伸没伸。 */
    private static final ModelProperty<Integer> AROUND = new ModelProperty<>();
    private static final int[][] DIAGONAL = new int[6][6];
    private static final int ABOVE = 18, BELOW = 22;
    private static final Direction[] SIDES = Direction.values();
    private static final int STRIDE = 8;

    static {
        int n = 6;
        for (int a = 0; a < 6; a++) for (int b = a + 1; b < 6; b++) if (a / 2 != b / 2) DIAGONAL[a][b] = DIAGONAL[b][a] = n++;
    }

    /** 区块编译线程也看它。 */
    private static volatile boolean on = true;

    private JoinedModels() {}

    @SubscribeEvent
    static void wrap(ModelEvent.ModifyBakingResult event) {
        on = GdynClientConfig.joinedTextures();
        var rules = JoinedRule.read(Minecraft.getInstance().getResourceManager());
        Map<ResourceLocation, JoinedRule> blocks = new HashMap<>();
        Map<TextureAtlasSprite, TextureAtlasSprite[]> cuts = new ConcurrentHashMap<>();
        event.getModels().replaceAll((id, model) -> {
            if (id.variant().equals("inventory") || id.variant().equals("standalone")) return model;
            JoinedRule rule = blocks.computeIfAbsent(id.id(), b -> rules.stream().filter(r -> JoinedRule.any(r.blocks(), b)).findFirst().orElse(NONE));
            return rule == NONE ? model : new Joined(model, rule, cuts, name -> event.getTextureGetter().apply(new Material(TextureAtlas.LOCATION_BLOCKS, name)));
        });
    }

    private static final JoinedRule NONE = new JoinedRule(List.of(), List.of(), 0, 1, 1);

    /** 开关变了：有方块的网格都重做。 */
    public static void refresh() {
        on = GdynClientConfig.joinedTextures();
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        TerrainAtlas.changed();
        mc.levelRenderer.allChanged();
    }

    private interface Sprites {
        TextureAtlasSprite get(ResourceLocation name);
    }

    /** 一个面：贴图的左右上下各朝世界的哪边，和换好各种贴图的样子。 */
    private static final class Face {
        final TextureAtlasSprite[] sprites;
        final Direction left, top;
        /** 细的方块（玻璃板）：在往哪边伸的那一截上，中间的柱子是 null。 */
        final @Nullable Direction arm;
        /** 贴着方块上沿或下沿的横面。 */
        final boolean thin, cap;
        final BakedQuad[] whole = new BakedQuad[16];

        Face(TextureAtlasSprite[] sprites, Direction left, Direction top, @Nullable Direction arm, boolean thin, boolean cap) {
            this.sprites = sprites;
            this.left = left;
            this.top = top;
            this.arm = arm;
            this.thin = thin;
            this.cap = cap;
        }
    }

    private static final Face PLAIN = new Face(new TextureAtlasSprite[0], Direction.UP, Direction.UP, null, false, false);

    private static final class Joined extends BakedModelWrapper<BakedModel> {
        private final JoinedRule rule;
        private final Map<TextureAtlasSprite, TextureAtlasSprite[]> cuts;
        private final Sprites atlas;
        private final Map<BakedQuad, Face> faces = new ConcurrentHashMap<>();

        Joined(BakedModel model, JoinedRule rule, Map<TextureAtlasSprite, TextureAtlasSprite[]> cuts, Sprites atlas) {
            super(model);
            this.rule = rule;
            this.cuts = cuts;
            this.atlas = atlas;
        }

        @Override public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            data = super.getModelData(level, pos, state, data);
            if (!on) return data;
            int around = around(level, pos, state, rule.sides() == JoinedRule.ALL);
            return around == 0 ? data : data.derive().with(AROUND, around).build();
        }

        @Override public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType type) {
            List<BakedQuad> all = super.getQuads(state, side, random, data, type);
            Integer around = data.get(AROUND);
            if (around == null || state == null || all.isEmpty()) return all;
            boolean thin = state.getBlock() instanceof CrossCollisionBlock;
            List<BakedQuad> out = null;
            for (int i = 0, n = all.size(); i < n; i++) {
                BakedQuad q = all.get(i);
                Face f = faces.get(q);
                if (f == null) {
                    f = face(q, thin);
                    if (faces.size() < 4096) faces.put(q, f);   // 每次现做面的模型不留
                }
                int cut = 0, corners = 0;
                boolean hidden = f.thin && f.cap && joined(around, q.getDirection(), f, q);
                if (!hidden && f.sprites.length > 0) {
                    Direction l = f.left, r = l.getOpposite(), t = f.top, b = t.getOpposite();
                    if (joined(around, l, f, q)) cut |= JoinedRule.LEFT;
                    if (joined(around, r, f, q)) cut |= JoinedRule.RIGHT;
                    if (joined(around, t, f, q)) cut |= JoinedRule.TOP;
                    if (joined(around, b, f, q)) cut |= JoinedRule.BOTTOM;
                    cut &= rule.sides();
                    if (rule.sides() == JoinedRule.ALL) {
                        corners = corner(around, cut, JoinedRule.LEFT | JoinedRule.TOP, l, t, 1) | corner(around, cut, JoinedRule.RIGHT | JoinedRule.TOP, r, t, 2)
                                | corner(around, cut, JoinedRule.LEFT | JoinedRule.BOTTOM, l, b, 4) | corner(around, cut, JoinedRule.RIGHT | JoinedRule.BOTTOM, r, b, 8);
                    }
                }
                if (out == null) {
                    if (!hidden && cut == 0) continue;
                    out = new ArrayList<>(n + 3);
                    for (int k = 0; k < i; k++) out.add(all.get(k));
                }
                if (hidden) continue;
                if (cut == 0) out.add(q);
                else if (corners == 0) {
                    BakedQuad made = f.whole[cut];
                    if (made == null) f.whole[cut] = made = part(q, f.sprites[cut], 0, 0, 1, 1);
                    out.add(made);
                } else split(out, q, f, cut, corners);
            }
            return out == null ? all : out;
        }

        private Face face(BakedQuad q, boolean thin) {
            TextureAtlasSprite[] sprites = cuts.computeIfAbsent(q.getSprite(), s -> {
                var name = s.contents().name();
                if (!JoinedRule.any(rule.textures(), name)) return PLAIN.sprites;
                var made = new TextureAtlasSprite[JoinedSprites.CORNERS + 1];
                for (int c = 1; c < made.length; c++) if (JoinedSprites.made(rule, c)) {
                    made[c] = atlas.get(JoinedSprites.name(name, c));
                    if (made[c].contents().name().equals(MissingTextureAtlasSprite.getLocation())) return PLAIN.sprites;
                }
                return made;
            });
            int[] v = q.getVertices();
            Direction left = null, top = null;
            float x = 0, y = 0, z = 0;
            for (int i = 0; i < 4; i++) {
                int a = i * STRIDE, b = (i + 1 & 3) * STRIDE;
                x += f(v, a) / 4;
                y += f(v, a + 1) / 4;
                z += f(v, a + 2) / 4;
                float du = f(v, b + 4) - f(v, a + 4), dv = f(v, b + 5) - f(v, a + 5);
                float dx = f(v, b) - f(v, a), dy = f(v, b + 1) - f(v, a + 1), dz = f(v, b + 2) - f(v, a + 2);
                if (Math.abs(du) > Math.abs(dv)) left = toward(dx, dy, dz, du > 0);
                else if (dv != 0) top = toward(dx, dy, dz, dv > 0);
            }
            boolean cap = q.getDirection().getAxis() == Direction.Axis.Y && (q.getDirection() == Direction.UP ? y > 0.999F : y < 0.001F);
            if (left == null || top == null || left.getAxis() == top.getAxis()) {
                sprites = PLAIN.sprites;
                left = top = Direction.UP;
            }
            Direction arm = null;
            if (thin && Math.max(Math.abs(x - 0.5F), Math.abs(z - 0.5F)) > 0.15F) arm = Direction.getNearest(x - 0.5F, 0, z - 0.5F);
            return new Face(sprites, left, top, arm, thin, cap);
        }
    }

    /** 沿边走过去贴图坐标变大，贴图的零点就在反方向。斜着的边不管。 */
    private static @Nullable Direction toward(float x, float y, float z, boolean back) {
        float len = Math.abs(x) + Math.abs(y) + Math.abs(z);
        if (len < 1.0E-4F || Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) < len * 0.99F) return null;
        Direction d = Direction.getNearest(x, y, z);
        return back ? d.getOpposite() : d;
    }

    private static int around(BlockAndTintGetter level, BlockPos pos, BlockState state, boolean diagonal) {
        var block = state.getBlock();
        var at = new BlockPos.MutableBlockPos();
        int out = 0;
        for (int d = 0; d < 6; d++) {
            BlockState s = level.getBlockState(at.setWithOffset(pos, SIDES[d]));
            if (s.getBlock() != block) continue;
            out |= 1 << d;
            if (d < 2 && block instanceof CrossCollisionBlock) {
                int arms = 0;
                for (int h = 2; h < 6; h++) if (s.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(SIDES[h]))) arms |= 1 << h - 2;
                out |= arms << (d == 1 ? ABOVE : BELOW);
            }
        }
        if ((out & 63) == 63 && !(block instanceof CrossCollisionBlock)) return 0;   // 六面都贴着自己人，一个面也看不见
        if (diagonal) for (int a = 0; a < 6; a++) if ((out >> a & 1) != 0) for (int b = a + 1; b < 6; b++) {
            if (a / 2 != b / 2 && (out >> b & 1) != 0 && level.getBlockState(at.setWithOffset(pos, SIDES[a]).move(SIDES[b])).getBlock() == block) out |= 1 << DIAGONAL[a][b];
        }
        return out;
    }

    /** 这一面往 {@code d} 那边是不是还接着。细的方块上下两格要在同一截上都有面才算。 */
    private static boolean joined(int around, Direction d, Face f, BakedQuad q) {
        if ((around >> d.ordinal() & 1) == 0) return false;
        if (d.getAxis() != Direction.Axis.Y || !f.thin) return true;
        int arms = around >> (d == Direction.UP ? ABOVE : BELOW) & 15;
        if (f.arm != null) return (arms >> f.arm.ordinal() - 2 & 1) != 0;
        return q.getDirection().getAxis() == Direction.Axis.Y || (arms >> q.getDirection().ordinal() - 2 & 1) == 0;
    }

    /** 两边都接着、斜角却不是同种：那一角要留个角点。 */
    private static int corner(int around, int cut, int sides, Direction a, Direction b, int bit) {
        return (cut & sides) == sides && (around >> DIAGONAL[a.ordinal()][b.ordinal()] & 1) == 0 ? bit : 0;
    }

    private static float f(int[] v, int i) {
        return Float.intBitsToFloat(v[i]);
    }

    /** 从贴图中间切开，带角点的那几块换成只有角点的贴图。 */
    private static void split(List<BakedQuad> out, BakedQuad q, Face f, int cut, int corners) {
        int[] v = q.getVertices();
        var s = q.getSprite();
        float u0 = 1, u1 = 0, v0 = 1, v1 = 0;
        for (int i = 0; i < 4; i++) {
            float u = within(f(v, i * STRIDE + 4), s.getU0(), s.getU1()), w = within(f(v, i * STRIDE + 5), s.getV0(), s.getV1());
            u0 = Math.min(u0, u);
            u1 = Math.max(u1, u);
            v0 = Math.min(v0, w);
            v1 = Math.max(v1, w);
        }
        for (int i = 0; i < 4; i++) {
            float a0 = Math.max(u0, (i & 1) * 0.5F), a1 = Math.min(u1, (i & 1) * 0.5F + 0.5F), b0 = Math.max(v0, (i >> 1) * 0.5F), b1 = Math.min(v1, (i >> 1) * 0.5F + 0.5F);
            if (a1 - a0 < 1.0E-3F || b1 - b0 < 1.0E-3F) continue;
            out.add(part(q, f.sprites[(corners >> i & 1) != 0 ? JoinedSprites.CORNERS : cut], (a0 - u0) / (u1 - u0), (b0 - v0) / (v1 - v0), (a1 - u0) / (u1 - u0), (b1 - v0) / (v1 - v0)));
        }
    }

    private static float within(float at, float from, float to) {
        return (at - from) / (to - from);
    }

    /** 这个面里贴图坐标从 {@code (u0, v0)} 到 {@code (u1, v1)} 的一块（按这个面自己的范围，0 到 1），换上另一张贴图。 */
    private static BakedQuad part(BakedQuad q, TextureAtlasSprite to, float u0, float v0, float u1, float v1) {
        int[] v = q.getVertices(), out = v.clone();
        var from = q.getSprite();
        boolean whole = u0 == 0 && v0 == 0 && u1 == 1 && v1 == 1;
        float lowU = Float.MAX_VALUE, lowV = Float.MAX_VALUE, highU = -Float.MAX_VALUE, highV = -Float.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            float u = f(v, i * STRIDE + 4), w = f(v, i * STRIDE + 5);
            lowU = Math.min(lowU, u);
            highU = Math.max(highU, u);
            lowV = Math.min(lowV, w);
            highV = Math.max(highV, w);
        }
        for (int i = 0; i < 4; i++) {
            int p = i * STRIDE;
            float u = f(v, p + 4), w = f(v, p + 5);
            if (!whole) {
                float s = u > (lowU + highU) / 2 ? u1 : u0, t = w > (lowV + highV) / 2 ? v1 : v0;
                u = lowU + (highU - lowU) * s;
                w = lowV + (highV - lowV) * t;
                for (int d = 0; d < 3; d++) {
                    float at = 0;
                    for (int k = 0; k < 4; k++) {
                        int c = k * STRIDE;
                        at += f(v, c + d) * (f(v, c + 4) > (lowU + highU) / 2 ? s : 1 - s) * (f(v, c + 5) > (lowV + highV) / 2 ? t : 1 - t);
                    }
                    out[p + d] = Float.floatToRawIntBits(at);
                }
            }
            out[p + 4] = Float.floatToRawIntBits(to.getU(within(u, from.getU0(), from.getU1())));
            out[p + 5] = Float.floatToRawIntBits(to.getV(within(w, from.getV0(), from.getV1())));
        }
        return new BakedQuad(out, q.getTintIndex(), q.getDirection(), to, q.isShade(), q.hasAmbientOcclusion());
    }
}
