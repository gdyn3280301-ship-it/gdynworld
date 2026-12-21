package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.TagEdits;
import com.gaodynasty.gdynworld.internal.slot.SlotAssignments;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 物品、方块的空位池（脚本的 {@link ScriptItem} / {@link ScriptBlock}）。
 * <ul>
 *   <li>物品池 {@code gdynworld:item_slot_N}（默认 256）；</li>
 *   <li>方块四池（原版启动时按方块定死的性质分开）：实心 {@code block_solid_N}（128）、透明 {@code block_clear_N}（64）、
 *       无碰撞 {@code block_ghost_N}（64）、自定义形状 {@code block_shaped_N}（64），每个方块配一个同名方块物品。</li>
 * </ul>
 * 脚本重载时扫描每个脚本类的静态句柄，按 ID 占位并绑定；绑定（{@link ContentSpec}）发给客户端，客户端生成内存资源包画出来。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ContentSlots {
    static {
        com.gaodynasty.gdynworld.internal.slot.Givables.register("item", ContentSlots::boundIds, id -> {
            var item = itemOf(id);
            return item != null ? new net.minecraft.world.item.ItemStack(item) : net.minecraft.world.item.ItemStack.EMPTY;
        });
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, GdynWorld.MOD_ID);
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, GdynWorld.MOD_ID);
    public static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, GdynWorld.MOD_ID);
    /** 所有方块空位共用一个方块实体类型（只有需要的才真的建）。 */
    public static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<SlotBlockEntity>> BLOCK_ENTITY =
            BLOCK_ENTITIES.register("script_block", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(SlotBlockEntity::new, blocks().toArray(Block[]::new)).build(null));

    public static final SlotPool<Item> ITEM_POOL = SlotPool.create(ITEMS, "item", "item_slot_", 256, SlotItem::new);

    public enum BlockPool {
        SOLID("block_solid", 128), CLEAR("block_clear", 64), GHOST("block_ghost", 64), SHAPED("block_shaped", 64);

        public final SlotPool<Block> slots;

        BlockPool(String key, int size) {
            this.slots = SlotPool.create(BLOCKS, key, key + "_", size, i -> new SlotBlock(this, i, properties(this)));
        }

        public SlotBlock block(int i) {
            return (SlotBlock) slots.get(i);
        }

        public String prefix() {
            return slots.prefix;
        }
    }

    private static BlockBehaviour.Properties properties(BlockPool pool) {
        BlockBehaviour.Properties p = BlockBehaviour.Properties.of().strength(1.5F, 6.0F);
        switch (pool) {
            case CLEAR -> p.noOcclusion().isValidSpawn((s, l, pos, t) -> false).isRedstoneConductor((s, l, pos) -> false)
                    .isSuffocating((s, l, pos) -> false).isViewBlocking((s, l, pos) -> false);
            case GHOST -> p.noCollission().noOcclusion().isValidSpawn((s, l, pos, t) -> false).isRedstoneConductor((s, l, pos) -> false)
                    .isSuffocating((s, l, pos) -> false).isViewBlocking((s, l, pos) -> false);
            case SHAPED -> p.noOcclusion().dynamicShape().isRedstoneConductor((s, l, pos) -> false)
                    .isSuffocating((s, l, pos) -> false).isViewBlocking((s, l, pos) -> false);
            default -> {}
        }
        return p;
    }

    static {
        for (BlockPool pool : BlockPool.values()) {
            for (DeferredHolder<Block, Block> h : pool.slots.holders()) {
                ITEMS.register(h.getId().getPath(), () -> new SlotBlockItem((SlotBlock) h.get()));
            }
        }
    }

    private ContentSlots() {}

    /** 在物品注册表绑定事件总线前，预登记各个原版物品子类。 */
    public static void registerSpecialItems() {
        SpecialItems.Kind.values();
    }

    // ---- 查询（两端） ----

    private static final Map<String, Item> ITEM_BY_ID = new HashMap<>();
    private static final Map<String, SlotBlock> BLOCK_BY_ID = new HashMap<>();

    @Nullable
    public static Item itemOf(String id) {
        Item i = ITEM_BY_ID.get(id);
        if (i != null) {
            return i;
        }
        SlotBlock b = BLOCK_BY_ID.get(id);
        return b != null ? b.asItem() : null;
    }

    @Nullable
    public static Block blockOf(String id) {
        return BLOCK_BY_ID.get(id);
    }

    /** 脚本物品 / 方块物品 / 方块的 ID，不是返回 null。 */
    @Nullable
    public static String idOf(Object itemOrBlock) {
        if (itemOrBlock instanceof SlotItem i) {
            return i.boundId;
        }
        if (itemOrBlock instanceof Item item) {
            var binding = SpecialItems.binding(item);
            if (binding != null) {
                return binding.id();
            }
        }
        if (itemOrBlock instanceof SlotBlockItem bi) {
            return bi.slot().boundId;
        }
        return itemOrBlock instanceof SlotBlock b ? b.boundId : null;
    }

    /** 全部物品空位。 */
    public static List<SlotItem> items() {
        List<SlotItem> out = new ArrayList<>(ITEM_POOL.size());
        for (int i = 0; i < ITEM_POOL.size(); i++) {
            out.add((SlotItem) ITEM_POOL.get(i));
        }
        return out;
    }

    /** 全部方块空位。 */
    public static List<SlotBlock> blocks() {
        List<SlotBlock> out = new ArrayList<>();
        for (BlockPool p : BlockPool.values()) {
            for (int i = 0; i < p.slots.size(); i++) {
                out.add(p.block(i));
            }
        }
        return out;
    }

    /** 绑定了的 ID（给命令补全、创造栏）。 */
    public static List<String> boundIds() {
        List<String> out = new ArrayList<>(ITEM_BY_ID.keySet());
        out.addAll(BLOCK_BY_ID.keySet());
        out.sort(null);
        return out;
    }

    // ---- 收集脚本里的句柄 ----

    private static final Map<String, ScriptItem> ITEM_HANDLES = new LinkedHashMap<>();
    private static final Map<String, ScriptBlock> BLOCK_HANDLES = new LinkedHashMap<>();
    private static Map<String, ScriptItem> collectingItems;
    private static Map<String, ScriptBlock> collectingBlocks;
    private static Map<String, java.util.Set<String>> collectingParts;
    private static Map<String, com.gaodynasty.gdynworld.api.script.ScriptBase> collectingScripts;
    private static Map<String, Map<String, java.util.function.BiConsumer<net.minecraft.server.level.ServerPlayer, net.minecraft.world.item.ItemStack>>> collectingActions;

    /** 脚本重载开始。 */
    public static void beginCollect() {
        VanillaContentHooks.begin();
        collectingItems = new LinkedHashMap<>();
        collectingBlocks = new LinkedHashMap<>();
        collectingParts = new LinkedHashMap<>();
        collectingScripts = new LinkedHashMap<>();
        collectingActions = new LinkedHashMap<>();
    }

    /** 读一个脚本类（和它的内部类）里的静态句柄。 */
    public static void collect(Class<?> cls) {
        if (collectingItems == null) {
            return;
        }
        if (!Modifier.isAbstract(cls.getModifiers()) && cls.getEnclosingClass() == null) {
            ContentDefinitions.collect(cls, collectingItems, collectingBlocks, collectingParts, collectingScripts, collectingActions);
        }
        try {
            for (Field f : cls.getDeclaredFields()) {
                boolean item = ScriptItem.class.isAssignableFrom(f.getType()), block = ScriptBlock.class.isAssignableFrom(f.getType());
                if (!item && !block || !Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                f.setAccessible(true);
                Object v = f.get(null);
                if (v instanceof ScriptItem si && collectingItems.putIfAbsent(si.id(), si) != null) {
                    LOGGER.warn("Script item {} is defined twice; the first one is used", si.id());
                } else if (v instanceof ScriptBlock sb && collectingBlocks.putIfAbsent(sb.id(), sb) != null) {
                    LOGGER.warn("Script block {} is defined twice; the first one is used", sb.id());
                }
            }
            for (Class<?> inner : cls.getDeclaredClasses()) {
                collect(inner);
            }
        } catch (Throwable t) {
            LOGGER.warn("Could not read script items / blocks of {}", cls.getName(), t);
        }
    }

    /** 脚本重载结束：按收集到的句柄占位、绑定，发给所有人。 */
    public static void finishCollect(MinecraftServer server) {
        if (collectingItems == null) {
            return;
        }
        com.gaodynasty.gdynworld.api.script.Parts.engineItems(collectingParts, collectingScripts);   // 物品身上的组件
        Map<String, java.util.Set<String>> actionNames = new LinkedHashMap<>();
        collectingActions.forEach((item, m) -> actionNames.put(item, java.util.Set.copyOf(m.keySet())));
        com.gaodynasty.gdynworld.api.script.Parts.engineActions(actionNames, collectingActions);
        collectingActions = null;
        com.gaodynasty.gdynworld.internal.script.IntentNet.broadcastParts(server);
        collectingParts = null;
        collectingScripts = null;
        ITEM_HANDLES.clear();
        ITEM_HANDLES.putAll(collectingItems);
        BLOCK_HANDLES.clear();
        BLOCK_HANDLES.putAll(collectingBlocks);
        collectingItems = null;
        collectingBlocks = null;
        SlotAssignments a = SlotAssignments.get(server);
        for (ScriptItem h : ITEM_HANDLES.values()) {
            var kind = h.specialKind();
            var pool = kind == null ? ITEM_POOL : kind.pool;
            if (a.index(ITEM_POOL, h.id()) >= 0 && pool != ITEM_POOL || java.util.Arrays.stream(SpecialItems.Kind.values())
                    .anyMatch(k -> k.pool != pool && a.index(k.pool, h.id()) >= 0)) {
                LOGGER.error("Script item {} cannot change vanilla item class after its slot was saved", h.id());
            } else if (a.assign(pool, h.id()) < 0) {
                reportFull(server, pool, h.id());
            }
        }
        for (ScriptBlock h : BLOCK_HANDLES.values()) {
            SlotPool<Block> pool = BlockPool.values()[h.pool()].slots;
            if (a.assign(pool, h.id()) < 0) {
                reportFull(server, pool, h.id());
            }
        }
        bindAll(server);
        VanillaContentHooks.publish();
    }

    private static final Set<String> REPORTED = new HashSet<>();

    private static void reportFull(MinecraftServer server, SlotPool<?> pool, String id) {
        int next = pool.nextSize();
        LOGGER.error("Slots {} are all used ({}): {} was not added; {} slots on next start", pool.key, pool.size(), id, next);
        if (!REPORTED.add(pool.key)) {
            return;
        }
        Component msg = Component.translatable("message.gdynworld.content_slots_full", pool.key, pool.size(), id, next)
                .withStyle(ChatFormatting.RED);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) {
                p.sendSystemMessage(msg);
            }
        }
    }

    /** 引擎用：这个 ID 的句柄（服务端，脚本还没加载时是 null）。 */
    @Nullable
    public static ScriptItem itemHandle(String id) {
        return ITEM_HANDLES.get(id);
    }

    @Nullable
    static ScriptBlock blockHandle(String id) {
        return BLOCK_HANDLES.get(id);
    }

    // ---- 绑定 ----

    /** 按存档填全部绑定（读档、脚本重载后），发给所有人。 */
    public static void bindAll(MinecraftServer server) {
        SlotAssignments a = SlotAssignments.get(server);
        ITEM_BY_ID.clear();
        BLOCK_BY_ID.clear();
        for (int i = 0; i < ITEM_POOL.size(); i++) {
            SlotItem item = (SlotItem) ITEM_POOL.get(i);
            String id = a.idAt(ITEM_POOL, i);
            ScriptItem h = id != null ? ITEM_HANDLES.get(id) : null;
            item.bind(id, h != null && h.specialKind() == null ? h.spec() : null);
            if (id != null && h != null && h.specialKind() == null) {
                ITEM_BY_ID.put(id, item);
            }
        }
        for (SpecialItems.Kind kind : SpecialItems.Kind.values()) {
            for (int i = 0; i < kind.pool.size(); i++) {
                String id = a.idAt(kind.pool, i);
                ScriptItem h = id != null ? ITEM_HANDLES.get(id) : null;
                if (h != null && h.specialKind() != kind) {
                    h = null;
                }
                var item = SpecialItems.bind(kind, i, id, h == null ? null : h.spec(),
                        h == null ? new net.minecraft.nbt.CompoundTag() : h.specialData());
                if (id != null && h != null) {
                    ITEM_BY_ID.put(id, item);
                }
            }
        }
        for (BlockPool p : BlockPool.values()) {
            for (int i = 0; i < p.slots.size(); i++) {
                SlotBlock b = p.block(i);
                String id = a.idAt(p.slots, i);
                ScriptBlock h = id != null ? BLOCK_HANDLES.get(id) : null;
                b.bind(id, h != null ? h.spec() : null);
                if (id != null && h != null && (h.pool() == p.ordinal() || !BLOCK_BY_ID.containsKey(id))) {
                    BLOCK_BY_ID.put(id, b);   // 换过池子的：查到的是现在声明的那个池子里的
                }
            }
        }
        broadcast(server);
    }

    private static void unbindAll() {
        ITEM_BY_ID.clear();
        BLOCK_BY_ID.clear();
        items().forEach(i -> i.bind(null, null));
        for (var kind : SpecialItems.Kind.values()) {
            for (int i = 0; i < kind.pool.size(); i++) {
                SpecialItems.bind(kind, i, null, null, new net.minecraft.nbt.CompoundTag());
            }
        }
        blocks().forEach(b -> b.bind(null, null));
        REPORTED.clear();
    }

    /** 挖掘工具标签（{@code DataEdits} 算标签时加上）。 */
    public static void miningTags(TagEdits t) {
        for (SlotBlock b : blocks()) {
            ContentSpec s = b.spec;
            if (s == null) {
                continue;
            }
            if (!s.tool().isEmpty()) {
                t.add(Registries.BLOCK, "minecraft:mineable/" + s.tool(), b);
            }
        }
    }

    // ---- 声音 ----

    private static final Map<String, SoundType> SOUNDS = new HashMap<>();

    static SoundType sound(String name) {
        if (SOUNDS.isEmpty()) {
            for (Field f : SoundType.class.getFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == SoundType.class) {
                    try {
                        SOUNDS.put(f.getName().toLowerCase(Locale.ROOT), (SoundType) f.get(null));
                    } catch (IllegalAccessException ignored) {
                    }
                }
            }
        }
        return SOUNDS.getOrDefault(name, SoundType.STONE);
    }

    // ---- 事件 ----

    @SubscribeEvent
    static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            bindAll(level.getServer());   // 区块里的方块、读档的物品先认出是谁（外观和行为等脚本加载完再补上）
        }
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        VanillaContentHooks.clear();
        collectingItems = null;
        collectingBlocks = null;
        ITEM_HANDLES.clear();
        BLOCK_HANDLES.clear();
        unbindAll();
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            PacketDistributor.sendToPlayer(p, payload());
        }
    }

    private static void broadcast(MinecraftServer server) {
        if (server.getPlayerCount() > 0) {
            PacketDistributor.sendToAllPlayers(payload());
        } else {
            clientRefresh.run();   // 单人游戏刚开：客户端也要按新绑定生成资源包（发包时也会叫）
        }
    }

    /** 客户端登记：绑定变了以后重新生成资源包（专用服务器上是空的）。 */
    public static Runnable clientRefresh = () -> {};

    private static Sync payload() {
        List<Sync.Entry> list = new ArrayList<>();
        for (int i = 0; i < ITEM_POOL.size(); i++) {
            SlotItem it = (SlotItem) ITEM_POOL.get(i);
            if (it.boundId != null) {
                list.add(new Sync.Entry(-1, i, it.boundId, it.spec));
            }
        }
        for (BlockPool p : BlockPool.values()) {
            for (int i = 0; i < p.slots.size(); i++) {
                SlotBlock b = p.block(i);
                if (b.boundId != null) {
                    list.add(new Sync.Entry(p.ordinal(), i, b.boundId, b.spec));
                }
            }
        }
        for (var binding : SpecialItems.bindings()) {
            if (binding.id() != null) {
                list.add(new Sync.Entry(binding.kind().wire(), binding.index(), binding.id(), binding.spec(), binding.data()));
            }
        }
        return new Sync(list);
    }

    /** 服务端 → 客户端：全部绑定（每次都是完整的）。{@code pool} = -1 是物品，其余是方块池。 */
    public record Sync(List<Entry> entries) implements CustomPacketPayload {
        public record Entry(int pool, int index, String id, @Nullable ContentSpec spec, @Nullable net.minecraft.nbt.CompoundTag data) {
            Entry(int pool, int index, String id, @Nullable ContentSpec spec) { this(pool, index, id, spec, null); }
        }

        public static final Type<Sync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "content_slots"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Sync> STREAM_CODEC = StreamCodec.of((buf, s) -> {
            buf.writeVarInt(s.entries.size());
            for (Entry e : s.entries) {
                buf.writeByte(e.pool);
                buf.writeVarInt(e.index);
                buf.writeUtf(e.id);
                buf.writeBoolean(e.spec != null);
                if (e.spec != null) {
                    ContentSpec.write(buf, e.spec);
                }
                if (e.pool < -1) {
                    buf.writeNbt(e.data);
                }
            }
        }, buf -> {
            int n = buf.readVarInt();
            List<Entry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                int pool = buf.readByte(), index = buf.readVarInt();
                String id = buf.readUtf();
                ContentSpec spec = buf.readBoolean() ? ContentSpec.read(buf) : null;
                list.add(new Entry(pool, index, id, spec, pool < -1 ? buf.readNbt() : null));
            }
            return new Sync(list);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Sync s, IPayloadContext context) {
            boolean local = context.connection().isMemoryConnection();
            context.enqueueWork(() -> {
                if (!local) {   // 单人游戏：两端是同一批对象，服务端已经填好了
                    unbindAll();
                    BlockPool[] pools = BlockPool.values();
                    for (Entry e : s.entries) {
                        if (e.index < 0) {
                            continue;
                        }
                        if (e.pool < -1) {
                            var kind = SpecialItems.Kind.fromWire(e.pool);
                            if (kind != null && e.index < kind.pool.size()) {
                                var bound = SpecialItems.bind(kind, e.index, e.id, e.spec,
                                        e.data == null ? new net.minecraft.nbt.CompoundTag() : e.data);
                                if (e.spec != null) ITEM_BY_ID.put(e.id, bound);
                            }
                        } else if (e.pool == -1) {
                            if (e.index < ITEM_POOL.size()) {
                                SlotItem it = (SlotItem) ITEM_POOL.get(e.index);
                                it.bind(e.id, e.spec);
                                if (e.spec != null) ITEM_BY_ID.put(e.id, it);
                            }
                        } else if (e.pool < pools.length && e.index < pools[e.pool].slots.size()) {
                            SlotBlock b = pools[e.pool].block(e.index);
                            b.bind(e.id, e.spec);
                            if (e.spec != null) BLOCK_BY_ID.put(e.id, b);
                        }
                    }
                }
                clientRefresh.run();
            });
        }
    }

    /** 客户端断开（连的是别人的服务器时）：清掉绑定。 */
    public static void clientLoggedOut() {
        unbindAll();
    }

    /** 给一段代码用全部方块（客户端登记渲染时）。 */
    public static void forEachBlock(Consumer<SlotBlock> f) {
        blocks().forEach(f);
    }
}
