package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.LootEdit;
import com.gaodynasty.gdynworld.api.script.RecipeEdits;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.TagEdits;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagNetworkSerialization;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 规则脚本改数据：配方、标签按「数据包原来的 + 脚本的改动」重新算（数据包加载完、脚本重载后），掉落每次现改。
 * <p>
 * 配方：数据包加载时我们的重载监听排在原版配方后面，记下原来的配方，在新的配方表上直接改，原版随后发给玩家。
 * 脚本重载时从记下的原来的配方重新算、发给玩家。
 * 标签：原版绑好标签后（{@code TagsUpdatedEvent}）作废记下的原来的标签；要改哪个注册表时先记下它原来的，改完绑回去。
 * 掉落：一个全局战利品修改器 {@code gdynworld:script_loot}，没有规则脚本写 {@code loot} 时直接返回。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class DataEdits {
    private static final Logger LOGGER = LogUtils.getLogger();

    private DataEdits() {}

    // ---- 配方 ----

    private static List<RecipeHolder<?>> baseRecipes;
    private static boolean recipesEdited;
    /** 上次换上去的配方表（脚本重载时和它比，没变就不换、不发包）。 */
    private static List<RecipeHolder<?>> appliedRecipes;

    @SubscribeEvent
    static void onAddReload(AddReloadListenerEvent event) {
        RecipeManager manager = event.getServerResources().getRecipeManager();
        RegistryAccess access = event.getRegistryAccess();
        event.addListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager resources, ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Void nothing, ResourceManager resources, ProfilerFiller profiler) {
                baseRecipes = List.copyOf(manager.getRecipes());   // 原版配方刚读完
                recipesEdited = false;
                appliedRecipes = null;   // 新表，必须换
                editRecipes(manager, access);   // 第一次加载时脚本还没编译，这里什么都不做；之后的 /reload 直接改新表
            }
        });
    }

    /** 在 {@code manager} 上按脚本改（从原来的配方算）。返回有没有动过（这次或者上次）。 */
    private static boolean editRecipes(RecipeManager manager, RegistryAccess access) {
        List<RuleScript> scripts = ScriptRuntime.rules(ScriptType.RECIPES);
        if (baseRecipes == null || scripts.isEmpty() && !recipesEdited) {
            return false;
        }
        RecipeEdits edits = new RecipeEdits(access, baseRecipes);
        for (RuleScript s : scripts) {
            try {
                s.recipes(edits);
            } catch (Throwable t) {
                LOGGER.error("Rule script {} failed in recipes", s.getClass().getSimpleName(), t);
            }
        }
        List<RecipeHolder<?>> result = edits.isEmpty() ? baseRecipes : edits.result();
        recipesEdited = !edits.isEmpty();
        if (appliedRecipes != null && sameRecipes(appliedRecipes, result, access)) {
            return false;   // 和上次一样：不换表、不发包（客户端也不用重建配方书）
        }
        manager.replaceRecipes(result);
        appliedRecipes = List.copyOf(result);
        return true;
    }

    /**
     * 两张配方表一样不一样：数据包原来的配方每次都是同一个对象，比引用；脚本加的每次是新对象，按编码比。
     */
    private static boolean sameRecipes(List<RecipeHolder<?>> a, List<RecipeHolder<?>> b, RegistryAccess access) {
        if (a.size() != b.size()) return false;
        var ops = access.createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
        for (int i = 0; i < a.size(); i++) {
            RecipeHolder<?> x = a.get(i), y = b.get(i);
            if (!x.id().equals(y.id())) return false;
            if (x.value() == y.value()) continue;
            var ex = net.minecraft.world.item.crafting.Recipe.CODEC.encodeStart(ops, x.value()).result();
            var ey = net.minecraft.world.item.crafting.Recipe.CODEC.encodeStart(ops, y.value()).result();
            if (ex.isEmpty() || !ex.equals(ey)) return false;
        }
        return true;
    }

    // ---- 标签 ----

    /** 每个改过的注册表原来的标签（数据包加载后作废）。 */
    private static final Map<ResourceKey<? extends Registry<?>>, Map<?, ?>> BASE_TAGS = new HashMap<>();
    private static final Set<ResourceKey<? extends Registry<?>>> TOUCHED = new HashSet<>();
    /** 每个注册表上次绑上去的标签（脚本重载时和它比，没变就不绑、不发包）。 */
    private static final Map<ResourceKey<? extends Registry<?>>, Map<?, ?>> BOUND = new HashMap<>();
    private static boolean binding;

    @SubscribeEvent
    static void onTags(TagsUpdatedEvent event) {
        if (binding || event.getUpdateCause() != TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            return;
        }
        BASE_TAGS.clear();   // 刚从数据包绑好的就是原来的
        TOUCHED.clear();
        BOUND.clear();
        if (editTags(event.getRegistryAccess())) {
            // 数据包重载：原版随后会把标签发给玩家，不用我们发
            Blocks.rebuildCache();
        }
    }

    /** 按脚本改标签。返回有没有重新绑过（算出来和上次绑的一样就不绑）。 */
    private static boolean editTags(RegistryAccess access) {
        List<RuleScript> scripts = ScriptRuntime.rules(ScriptType.TAGS);
        TagEdits edits = new TagEdits();
        com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.miningTags(edits);   // 脚本方块用什么工具挖
        com.gaodynasty.gdynworld.internal.slot.data.DataSlots.tags(edits);                // 脚本附魔、伤害类型的标签
        if (scripts.isEmpty() && edits.isEmpty() && TOUCHED.isEmpty()) {
            return false;
        }
        for (RuleScript s : scripts) {
            try {
                s.tags(edits);
            } catch (Throwable t) {
                LOGGER.error("Rule script {} failed in tags", s.getClass().getSimpleName(), t);
            }
        }
        Set<ResourceKey<? extends Registry<?>>> now = edits.registries();
        Set<ResourceKey<? extends Registry<?>>> all = new HashSet<>(now);
        all.addAll(TOUCHED);   // 上次改过、这次不改了的要还原
        boolean changed = false;
        binding = true;
        try {
            for (ResourceKey<? extends Registry<?>> key : all) {
                try {
                    changed |= rebind(TagEdits.registry(access, key), edits);
                } catch (Throwable t) {
                    LOGGER.error("Script tag edits for {} failed; kept the data pack tags", key.location(), t);
                    changed |= rebind(TagEdits.registry(access, key), new TagEdits());
                }
            }
        } finally {
            binding = false;
        }
        TOUCHED.clear();
        TOUCHED.addAll(now);
        if (changed) AbstractFurnaceBlockEntity.invalidateCache();
        return changed;
    }

    @SuppressWarnings("unchecked")
    private static <T> boolean rebind(Registry<T> registry, TagEdits edits) {
        Map<TagKey<T>, List<Holder<T>>> base = (Map<TagKey<T>, List<Holder<T>>>) BASE_TAGS.computeIfAbsent(registry.key(), k -> {
            Map<TagKey<T>, List<Holder<T>>> m = new IdentityHashMap<>();
            registry.getTags().forEach(p -> m.put(p.getFirst(), p.getSecond().stream().toList()));
            return m;
        });
        Map<TagKey<T>, List<Holder<T>>> tags = new HashMap<>(base);
        TagEdits.apply(registry, edits.ops(), tags);
        // 绑过一次以后，算出来一样就不绑（持有者是注册表里的同一批对象，可以直接比）
        Map<?, ?> last = BOUND.get(registry.key());
        if (last == null ? tags.equals(base) && !TOUCHED.contains(registry.key()) : tags.equals(last)) {
            BOUND.put(registry.key(), tags);
            return false;
        }
        registry.bindTags(tags);
        BOUND.put(registry.key(), tags);
        return true;
    }

    // ---- 脚本重载 ----

    /** 脚本重载以后：重新算配方和标签，有变化就发给所有玩家（和原版 {@code /reload} 发的一样）。 */
    static void reapply(MinecraftServer server) {
        RegistryAccess access = server.registryAccess();
        boolean recipes = editRecipes(server.getRecipeManager(), access);
        boolean tags = editTags(access);
        if (tags) {
            Blocks.rebuildCache();
            server.getPlayerList().broadcastAll(new ClientboundUpdateTagsPacket(TagNetworkSerialization.serializeTagsToNetwork(server.registries())));
        }
        if (recipes) {
            var packet = new ClientboundUpdateRecipesPacket(server.getRecipeManager().getOrderedRecipes());
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                p.connection.send(packet);
                p.getRecipeBook().sendInitialRecipeBook(p);
            }
        }
    }

    // ---- 掉落 ----

    public static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> LOOT_MODIFIERS =
            DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, GdynWorld.MOD_ID);

    static {
        LOOT_MODIFIERS.register("script_loot", () -> ScriptLoot.CODEC);
    }

    /** 全局战利品修改器：交给写了 {@code loot} 的规则脚本。 */
    static final class ScriptLoot extends LootModifier {
        static final MapCodec<ScriptLoot> CODEC = RecordCodecBuilder.mapCodec(i -> codecStart(i).apply(i, ScriptLoot::new));

        ScriptLoot(LootItemCondition[] conditions) {
            super(conditions);
        }

        @Override
        protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            List<RuleScript> scripts = ScriptRuntime.rules(ScriptType.LOOT);
            if (scripts.isEmpty()) {
                return loot;
            }
            LootEdit edit = new LootEdit(loot, context);
            for (RuleScript s : scripts) {
                try {
                    s.loot(edit);
                } catch (Throwable t) {
                    LOGGER.error("Rule script {} failed in loot", s.getClass().getSimpleName(), t);
                }
            }
            loot.removeIf(ItemStack::isEmpty);
            return loot;
        }

        @Override
        public MapCodec<? extends IGlobalLootModifier> codec() {
            return CODEC;
        }
    }
}
