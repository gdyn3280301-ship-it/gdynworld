package com.gaodynasty.gdynworld.internal.client.reload;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.obj.ObjModel;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * 单独烘焙几个模型：从现在的资源里读、解析、烘焙，规则和原版 {@link ModelBakery} 一样，不动它的表。
 * 一批共用一个，父模型只读一次，用完就扔。
 */
public final class HotModels implements ModelBaker {
    /** 后台烘焙时要看一张正在用的贴图的像素：那张图随时可能被渲染线程换掉、放掉，留给渲染线程烘焙。 */
    public static final class Later extends RuntimeException {
        private Later() { super(null, null, false, false); }
    }

    private final Function<Material, TextureAtlasSprite> sprites;
    /** 要看像素的烘焙用这个取贴图。 */
    private final Function<Material, TextureAtlasSprite> pixels;

    private static final net.minecraft.client.renderer.block.model.ItemModelGenerator FLAT = new net.minecraft.client.renderer.block.model.ItemModelGenerator();

    private final Map<ResourceLocation, UnbakedModel> raw = new HashMap<>();

    /** 在渲染线程用，按现在的图集。 */
    public HotModels() {
        sprites = m -> Minecraft.getInstance().getModelManager().getAtlas(m.atlasLocation()).getSprite(m.texture());
        pixels = null;
    }

    /** 在后台用：{@code fresh} 是刚读好、还没进图集的，{@code atlas} 是当时方块图集的贴图表（只用它们的位置）。 */
    public HotModels(Map<ResourceLocation, TextureAtlasSprite> fresh, Map<ResourceLocation, TextureAtlasSprite> atlas) {
        sprites = m -> {
            if (!m.atlasLocation().equals(TextureAtlas.LOCATION_BLOCKS)) throw new Later();
            TextureAtlasSprite s = fresh.get(m.texture());
            if (s == null) s = atlas.get(m.texture());
            return s != null ? s : atlas.get(MissingTextureAtlasSprite.getLocation());
        };
        pixels = m -> {
            TextureAtlasSprite s = m.atlasLocation().equals(TextureAtlas.LOCATION_BLOCKS) ? fresh.get(m.texture()) : null;
            if (s == null) throw new Later();
            return s;
        };
    }

    /** 读不了、写错了会抛；在后台做不了抛 {@link Later}。 */
    public BakedModel bake(ResourceLocation model) {
        UnbakedModel u = getModel(model);
        u.resolveParents(this::getModel);
        BakedModel out = bakeUncached(u, BlockModelRotation.X0_Y0, sprites);
        if (out == null) throw new IllegalStateException("Model " + model + " baked to nothing");
        return out;
    }

    @Override public UnbakedModel getModel(ResourceLocation id) {
        UnbakedModel known = raw.get(id);
        if (known == null) raw.put(id, known = read(id));
        return known;
    }

    private static UnbakedModel read(ResourceLocation id) {
        String path = id.getPath();
        if (path.equals("builtin/generated")) return ModelBakery.GENERATION_MARKER;
        if (path.equals("builtin/entity")) return ModelBakery.BLOCK_ENTITY_MARKER;
        try {
            BlockModel m;
            if (path.equals("builtin/missing")) m = BlockModel.fromStream(new StringReader(ModelBakery.MISSING_MODEL_MESH));
            else try (var in = Minecraft.getInstance().getResourceManager().openAsReader(id.withPath(p -> "models/" + p + ".json"))) {
                m = BlockModel.fromStream(in);
            }
            m.name = id.toString();
            return m;
        } catch (IOException e) {
            throw new IllegalStateException("Model " + id + " could not be read", e);
        }
    }

    @Override public BakedModel bake(ResourceLocation id, ModelState state) {
        return bake(id, state, sprites);
    }

    @Override public BakedModel bake(ResourceLocation id, ModelState state, Function<Material, TextureAtlasSprite> sprites) {
        UnbakedModel u = getModel(id);
        u.resolveParents(this::getModel);
        return bakeUncached(u, state, sprites);
    }

    @Override public @Nullable BakedModel bakeUncached(UnbakedModel u, ModelState state, Function<Material, TextureAtlasSprite> sprites) {
        // 平面物品按像素轮廓做厚度，别的加载器不知道看不看；普通方块和 OBJ 只用贴图的位置
        if (pixels != null && u instanceof BlockModel b && (b.getRootModel() == ModelBakery.GENERATION_MARKER
                || b.customData.hasCustomGeometry() && !(b.customData.getCustomGeometry() instanceof ObjModel))) sprites = pixels;
        if (u instanceof BlockModel b && b.getRootModel() == ModelBakery.GENERATION_MARKER)
            return FLAT.generateBlockModel(sprites, b).bake(this, b, sprites, state, false);
        return u.bake(this, sprites, state);
    }

    @Override public @Nullable UnbakedModel getTopLevelModel(ModelResourceLocation location) {
        return null;
    }

    @Override public Function<Material, TextureAtlasSprite> getModelTextureGetter() {
        return sprites;
    }
}
