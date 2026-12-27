package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSpec;
import com.gaodynasty.gdynworld.internal.slot.content.SlotBlock;
import com.gaodynasty.gdynworld.internal.slot.content.SlotItem;
import com.gaodynasty.gdynworld.internal.slot.content.SpecialItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Transformation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 脚本物品和方块的模型按<b>内容 ID</b>烘焙（{@code item/script/…}、{@code block/script/…}），空位自己的模型只是占位：
 * 烘焙完以后把空位的模型换成转发层，画的时候按这个空位现在绑定的 ID 找那份模型。换世界、换绑定只换转发目标，不重载资源。
 * 方块的朝向在转发层里转（模型按北烘焙一份）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class SlotModels {
    private static final String NS = GdynWorld.MOD_ID;
    /** 绑定或模型变了加一；转发层按它作废缓存的目标。 */
    private static volatile int generation;

    private SlotModels() {}

    static void invalidate() {
        generation++;
    }

    /** 上次重载以后单独烘焙的，盖在原版那份表上面。整个重载一次就清空。 */
    private static final Map<String, BakedModel> HOT = new ConcurrentHashMap<>();

    static void hot(Map<String, BakedModel> models) {
        HOT.putAll(models);
        invalidate();
    }

    /** 资源包里的这份文件是哪个按内容 ID 的模型，不是返回 null。 */
    @Nullable
    static String standaloneName(ResourceLocation key) {
        String path = key.getPath();
        if (key.getNamespace().equals(NS) && path.endsWith(".json"))
            for (String prefix : STANDALONE) if (path.startsWith(prefix)) return path.substring("models/".length(), path.length() - ".json".length());
        return null;
    }

    // ---- 按内容 ID 的模型名（资源包和转发层共用） ----

    /** {@code 命名空间/路径}；不是合法 ID 返回 null。 */
    @Nullable
    static String idPath(@Nullable String id) {
        ResourceLocation rl = id == null ? null : ResourceLocation.tryParse(id);
        return rl == null ? null : rl.getNamespace() + "/" + rl.getPath();
    }

    static boolean custom(@Nullable ContentSpec s) {
        return s != null && (s.look() == ContentSpec.GEO || !s.shader().isEmpty());
    }

    static String itemBase(String idPath) { return "item/script/item/" + idPath; }
    static String itemFx(String idPath) { return "item/script_fx/item/" + idPath; }
    static String blockModel(String idPath) { return "block/script/" + idPath; }
    /** 第 {@code stage} 个状态的方块模型（状态 0 就是 {@link #blockModel(String)}）。 */
    static String blockModel(String idPath, int stage) {
        return stage == 0 ? blockModel(idPath) : "block/script_stage/" + stage + "/" + idPath;
    }
    static String blockItemFx(String idPath) { return "item/script_fx/block/" + idPath; }
    static String special(SpecialItems.Kind kind, String idPath) {
        return "item/script/" + kind.name().toLowerCase(java.util.Locale.ROOT) + "/" + idPath;
    }

    private static ModelResourceLocation standalone(String path) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(NS, path));
    }

    /** 烘焙好的那份；没有（还没进资源包）返回 null。 */
    @Nullable
    static BakedModel baked(@Nullable String path) {
        if (path == null) return null;
        BakedModel hot = HOT.get(path);
        if (hot != null) return hot;
        var manager = Minecraft.getInstance().getModelManager();
        BakedModel m = manager.getModel(standalone(path));
        return m == manager.getMissingModel() ? null : m;
    }

    /** 脚本物品不带特效的那份（{@link SlotItemRenderer} 叠特效用）。 */
    @Nullable
    static BakedModel itemBaseModel(SlotItem item) {
        String p = idPath(item.boundId);
        return p == null ? null : baked(itemBase(p));
    }

    // ---- 登记 ----

    private static final String[] STANDALONE = {"models/item/script/", "models/item/script_fx/", "models/block/script/",
            "models/block/script_stage/"};

    @SubscribeEvent
    static void onAdditional(ModelEvent.RegisterAdditional event) {
        for (ResourceLocation key : SlotAssets.content().keySet()) {
            String name = standaloneName(key);
            if (name != null) event.register(standalone(name));
        }
    }

    @SubscribeEvent
    static void onBaked(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        for (SlotItem item : ContentSlots.items()) {
            wrapItem(models, item);
        }
        for (SpecialItems.Kind kind : SpecialItems.Kind.values()) {
            for (int i = 0; i < kind.pool.size(); i++) {
                wrapItem(models, kind.pool.get(i));
            }
        }
        for (SlotBlock block : ContentSlots.blocks()) {
            wrapItem(models, block.asItem());
            BlockDelegate delegate = null;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                ModelResourceLocation mrl = BlockModelShaper.stateToModelLocation(state);
                BakedModel placeholder = models.get(mrl);
                if (placeholder == null) continue;
                if (delegate == null) delegate = new BlockDelegate(block, placeholder);
                models.put(mrl, delegate);
            }
        }
    }

    /** 新的表换上去了（主线程）。 */
    @SubscribeEvent
    static void onDone(ModelEvent.BakingCompleted event) {
        HOT.clear();
        invalidate();
    }

    private static void wrapItem(Map<ModelResourceLocation, BakedModel> models, Item item) {
        ModelResourceLocation mrl = ModelResourceLocation.inventory(BuiltInRegistries.ITEM.getKey(item));
        BakedModel placeholder = models.get(mrl);
        if (placeholder != null) models.put(mrl, new ItemDelegate(item, placeholder));
    }

    /** 物品现在该用哪份模型（按 ID）；没绑定返回 null。 */
    @Nullable
    private static String itemTarget(Item item) {
        if (item instanceof SlotItem si) {
            String p = idPath(si.boundId);
            return p == null ? null : custom(si.spec) ? itemFx(p) : itemBase(p);
        }
        if (item instanceof BlockItem bi && bi.getBlock() instanceof SlotBlock b) {
            String p = idPath(b.boundId);
            return p == null ? null : custom(b.spec) ? blockItemFx(p) : blockModel(p);
        }
        SpecialItems.Binding binding = SpecialItems.binding(item);
        String p = binding == null ? null : idPath(binding.id());
        return p == null ? null : special(binding.kind(), p);
    }

    // ---- 转发层 ----

    /** 什么都转给 {@link #target()}。 */
    private abstract static class Delegate implements BakedModel {
        final BakedModel placeholder;

        Delegate(BakedModel placeholder) { this.placeholder = placeholder; }

        abstract BakedModel target();

        @Override public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
            return getQuads(state, side, rand, ModelData.EMPTY, null);
        }
        @Override public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
                                                  ModelData data, @Nullable RenderType renderType) {
            return target().getQuads(state, side, rand, data, renderType);
        }
        @Override public boolean useAmbientOcclusion() { return target().useAmbientOcclusion(); }
        @Override public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType renderType) {
            return target().useAmbientOcclusion(state, data, renderType);
        }
        @Override public boolean isGui3d() { return target().isGui3d(); }
        @Override public boolean usesBlockLight() { return target().usesBlockLight(); }
        @Override public boolean isCustomRenderer() { return target().isCustomRenderer(); }
        @Override public TextureAtlasSprite getParticleIcon() { return target().getParticleIcon(); }
        @Override public TextureAtlasSprite getParticleIcon(ModelData data) { return target().getParticleIcon(data); }
        @Override public ItemTransforms getTransforms() { return target().getTransforms(); }
        @Override public ItemOverrides getOverrides() { return target().getOverrides(); }
        @Override public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean leftHand) {
            return target().applyTransform(context, pose, leftHand);
        }
        @Override public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            return target().getModelData(level, pos, state, data);
        }
        @Override public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
            return target().getRenderTypes(state, rand, data);
        }
        @Override public List<RenderType> getRenderTypes(ItemStack stack, boolean fabulous) {
            return target().getRenderTypes(stack, fabulous);
        }
        @Override public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
            return target().getRenderPasses(stack, fabulous);
        }
    }

    /** 物品：原版画之前先 {@code getOverrides().resolve}，在这里换成绑定的那份（它自己的覆盖，比如拉弓，接着套）。 */
    private static final class ItemDelegate extends Delegate {
        private final Item item;
        private BakedModel cached;
        private int cachedGen = -1;
        private final ItemOverrides overrides = new ItemOverrides() {
            @Override
            public BakedModel resolve(BakedModel model, ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity entity, int seed) {
                BakedModel t = target();
                return t.getOverrides().resolve(t, stack, level, entity, seed);
            }
        };

        ItemDelegate(Item item, BakedModel placeholder) {
            super(placeholder);
            this.item = item;
        }

        @Override
        BakedModel target() {
            int g = generation;
            if (cachedGen != g) {
                BakedModel m = baked(itemTarget(item));
                cached = m != null ? m : placeholder;
                cachedGen = g;
            }
            return cached;
        }

        @Override public ItemOverrides getOverrides() { return overrides; }
    }

    /** 方块：按状态选那份模型、按朝向转。区块编译线程也会来，目标连同转好的面一起换。 */
    private static final class BlockDelegate extends Delegate {
        private static final Object NO_TYPE = new Object();
        private static final Transformation[] ROTATIONS = new Transformation[4];
        private static final Direction[][] TO_LOCAL = new Direction[4][6];
        private static final Direction[][] TO_WORLD = new Direction[4][6];

        static {
            for (int r = 0; r < 4; r++) {
                Transformation rot = BlockModelRotation.by(0, r * 90).getRotation();
                ROTATIONS[r] = rot.blockCenterToCorner();
                for (Direction local : Direction.values()) {
                    Direction world = rot.rotateTransform(local);
                    TO_WORLD[r][local.ordinal()] = world;
                    TO_LOCAL[r][world.ordinal()] = local;
                }
            }
        }

        /** {@code targets[状态]}，没有的状态用第 0 个。 */
        private record Resolved(int gen, BakedModel[] targets, boolean rotates, Map<Object, List<BakedQuad>[]> rotated) {
            BakedModel target(int stage) {
                return targets[stage < targets.length ? stage : 0];
            }
        }

        private final SlotBlock block;
        private volatile Resolved resolved;

        BlockDelegate(SlotBlock block, BakedModel placeholder) {
            super(placeholder);
            this.block = block;
        }

        private Resolved resolved() {
            Resolved r = resolved;
            int g = generation;
            if (r == null || r.gen != g) {
                String p = idPath(block.boundId);
                ContentSpec spec = block.spec;
                BakedModel base = p == null ? null : baked(blockModel(p));
                BakedModel[] targets = new BakedModel[spec == null || base == null ? 1 : Math.max(1, spec.stages().size())];
                targets[0] = base != null ? base : placeholder;
                for (int i = 1; i < targets.length; i++) {
                    BakedModel m = baked(blockModel(p, i));
                    targets[i] = m != null ? m : targets[0];
                }
                r = new Resolved(g, targets, base != null && spec != null && spec.facing(), new ConcurrentHashMap<>());
                resolved = r;
            }
            return r;
        }

        @Override BakedModel target() { return resolved().targets[0]; }

        @Override public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
            var surface=data.get(com.gaodynasty.gdynworld.internal.slot.content.SlotBlockEntity.SURFACE);
            var hull=block.hull(state);
            if (surface==null && hull==null) return super.getModelData(level,pos,state,data);
            var mesh=new SurfaceMesh(level,pos,state,this,surface,hull);
            return data.derive().with(SurfaceMesh.KEY,mesh).build();
        }

        @Override
        public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
            var mesh=data.get(SurfaceMesh.KEY);
            return mesh!=null ? mesh.types : resolved().target(stageOf(state)).getRenderTypes(state, rand, data);
        }

        @Override
        public TextureAtlasSprite getParticleIcon(ModelData data) {
            return target().getParticleIcon(data);
        }

        private static int stageOf(@Nullable BlockState state) {
            return state != null && state.hasProperty(SlotBlock.STAGE) ? state.getValue(SlotBlock.STAGE) : 0;
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
                                        ModelData data, @Nullable RenderType renderType) {
            var mesh=data.get(SurfaceMesh.KEY);
            if (mesh!=null) return mesh.quads(side,renderType);
            Resolved r = resolved();
            int stage = Math.min(stageOf(state), r.targets.length - 1);
            BakedModel target = r.targets[stage];
            int rot = r.rotates && state != null && state.hasProperty(SlotBlock.FACING)
                    ? switch (state.getValue(SlotBlock.FACING)) { case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0; } : 0;
            if (rot == 0) {
                return target.getQuads(state, side, rand, data, renderType);
            }
            @SuppressWarnings("unchecked")
            List<BakedQuad>[] lists = r.rotated.computeIfAbsent(renderType != null ? renderType : NO_TYPE,
                    k -> new List[r.targets.length * 4 * 7]);
            int slot = (stage * 4 + rot) * 7 + (side == null ? 6 : side.ordinal());
            List<BakedQuad> out = lists[slot];
            if (out == null) {
                Direction local = side == null ? null : TO_LOCAL[rot][side.ordinal()];
                var transform = QuadTransformers.applying(ROTATIONS[rot]);
                List<BakedQuad> src = target.getQuads(state, local, rand, data, renderType);
                List<BakedQuad> list = new ArrayList<>(src.size());
                for (BakedQuad q : src) {
                    BakedQuad nq = new BakedQuad(q.getVertices().clone(), q.getTintIndex(), TO_WORLD[rot][q.getDirection().ordinal()],
                            q.getSprite(), q.isShade(), q.hasAmbientOcclusion());
                    transform.processInPlace(nq);
                    list.add(nq);
                }
                out = List.copyOf(list);
                lists[slot] = out;
            }
            return out;
        }
    }
}
