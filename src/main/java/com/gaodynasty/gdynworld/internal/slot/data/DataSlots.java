package com.gaodynasty.gdynworld.internal.slot.data;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Hit;
import com.gaodynasty.gdynworld.api.script.ScriptDamage;
import com.gaodynasty.gdynworld.api.script.ScriptEnchant;
import com.gaodynasty.gdynworld.api.script.TagEdits;
import com.gaodynasty.gdynworld.api.script.PartSet;
import com.gaodynasty.gdynworld.internal.slot.Givables;
import com.gaodynasty.gdynworld.internal.slot.MemoryPack;
import com.gaodynasty.gdynworld.internal.slot.SlotAssignments;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 数据驱动的空位：附魔、伤害类型。原版进世界时从数据包读这些注册表、之后不能加，所以内置一个内存数据包，
 * 按池子数量生成 {@code gdynworld:enchant_slot_N} / {@code gdynworld:damage_slot_N}；脚本按 ID 占位（存档记住），
 * 名字由客户端按绑定指到脚本语言表（{@code ScriptLanguage}），能附在什么上、原版标签走标签（{@code DataEdits} 算标签时加），
 * 效果走我们的受伤事件和挖方块事件。数量在 {@code config/gdynworld-slots.json}，扩容只要重启服务器（客户端跟着服务器的数据包）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class DataSlots {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int ENCHANT_MAX_LEVEL = 5;
    public static final SlotPool<Enchantment> ENCHANTS = SlotPool.data("enchantment", "enchant_slot_", 64);
    public static final SlotPool<DamageType> DAMAGES = SlotPool.data("damage_type", "damage_slot_", 64);

    private static Map<ResourceLocation, byte[]> pack;

    private static final Map<String, ScriptEnchant> ENCHANT_HANDLES = new LinkedHashMap<>();
    private static final Map<String, ScriptDamage> DAMAGE_HANDLES = new LinkedHashMap<>();
    private static Map<String, ScriptEnchant> collectingEnchants;
    private static Map<String, ScriptDamage> collectingDamages;
    /** 绑定后：ID → 原版条目；伤害类型条目 → 语义标签。 */
    private static final Map<String, Holder<Enchantment>> ENCHANT_HOLDERS = new HashMap<>();
    private static final Map<String, Holder<DamageType>> DAMAGE_HOLDERS = new HashMap<>();
    private static final Map<ResourceKey<DamageType>, PartSet> SEMANTIC = new HashMap<>();
    /** 绑定时记下的空位号（算标签时用，那时手上没有服务器）。 */
    private static final Map<String, Integer> ENCHANT_INDEX = new HashMap<>();
    private static final Map<String, Integer> DAMAGE_INDEX = new HashMap<>();
    private static final List<Object[]> ACTIVE_ENCHANTS = new ArrayList<>();   // {ScriptEnchant, Holder}
    private static final Set<String> REPORTED = new HashSet<>();

    /** 客户端：收到绑定后改显示名（客户端设）。参数：种类（0 附魔、1 伤害）、池子大小、空位号 → ID。 */
    public static Consumer<Names> clientNames = n -> {};

    private DataSlots() {}

    static {
        Givables.register("enchanted_book", () -> ENCHANT_HANDLES.keySet(), id -> {
            ScriptEnchant h = ENCHANT_HANDLES.get(id);
            return h != null && h.holder() != null ? h.book(1) : ItemStack.EMPTY;
        });
    }

    // ---- 内存数据包 ----

    @SubscribeEvent
    static void onPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() == PackType.SERVER_DATA) {
            event.addRepositorySource(add -> add.accept(MemoryPack.pack("gdynworld_data_slots", "Lord Era data slots",
                    PackType.SERVER_DATA, DataSlots::content)));
        }
    }

    private static synchronized Map<ResourceLocation, byte[]> content() {
        if (pack == null) {
            Map<ResourceLocation, byte[]> m = new LinkedHashMap<>();
            for (int i = 0; i < ENCHANTS.size(); i++) {
                String name = ENCHANTS.prefix + i;
                put(m, "enchantment/" + name + ".json", """
                        {"description":{"translate":"enchantment.gdynworld.%1$s"},
                         "supported_items":"#gdynworld:enchantable/%1$s","weight":2,"max_level":%2$d,
                         "min_cost":{"base":1,"per_level_above_first":10},"max_cost":{"base":21,"per_level_above_first":10},
                         "anvil_cost":4,"slots":["any"]}""".formatted(name, ENCHANT_MAX_LEVEL));
                put(m, "tags/item/enchantable/" + name + ".json", "{\"values\":[]}");
            }
            for (int i = 0; i < DAMAGES.size(); i++) {
                put(m, "damage_type/" + DAMAGES.prefix + i + ".json",
                        "{\"message_id\":\"gdynworld." + DAMAGES.prefix + i + "\",\"exhaustion\":0.1,\"scaling\":\"when_caused_by_living_non_player\"}");
            }
            pack = m;
        }
        return pack;
    }

    private static void put(Map<ResourceLocation, byte[]> m, String path, String json) {
        m.put(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, path), json.getBytes(StandardCharsets.UTF_8));
    }

    // ---- 收集脚本里的句柄 ----

    public static void beginCollect() {
        collectingEnchants = new LinkedHashMap<>();
        collectingDamages = new LinkedHashMap<>();
    }

    public static void collect(Class<?> cls) {
        if (collectingEnchants == null) {
            return;
        }
        com.gaodynasty.gdynworld.internal.slot.content.StandaloneContent.collectData(cls, collectingEnchants, collectingDamages);
        try {
            for (Field f : cls.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())
                        || !ScriptEnchant.class.isAssignableFrom(f.getType()) && !ScriptDamage.class.isAssignableFrom(f.getType())) {
                    continue;
                }
                f.setAccessible(true);
                Object v = f.get(null);
                if (v instanceof ScriptEnchant e && collectingEnchants.putIfAbsent(e.id(), e) != null
                        || v instanceof ScriptDamage d && collectingDamages.putIfAbsent(d.id(), d) != null) {
                    LOGGER.warn("Script enchantment / damage type in {} is defined twice; the first one is used", cls.getName());
                }
            }
            for (Class<?> inner : cls.getDeclaredClasses()) {
                collect(inner);
            }
        } catch (Throwable t) {
            LOGGER.warn("Could not read script enchantments / damage types of {}", cls.getName(), t);
        }
    }

    public static void finishCollect(MinecraftServer server) {
        if (collectingEnchants == null) {
            return;
        }
        ENCHANT_HANDLES.clear();
        ENCHANT_HANDLES.putAll(collectingEnchants);
        DAMAGE_HANDLES.clear();
        DAMAGE_HANDLES.putAll(collectingDamages);
        collectingEnchants = null;
        collectingDamages = null;
        SlotAssignments a = SlotAssignments.get(server);
        for (String id : ENCHANT_HANDLES.keySet()) {
            if (a.assign(ENCHANTS, id) < 0) {
                reportFull(server, ENCHANTS, id);
            }
        }
        for (String id : DAMAGE_HANDLES.keySet()) {
            if (a.assign(DAMAGES, id) < 0) {
                reportFull(server, DAMAGES, id);
            }
        }
        bindAll(server);
    }

    private static void reportFull(MinecraftServer server, SlotPool<?> pool, String id) {
        int next = pool.nextSize();
        LOGGER.error("Slots {} are all used ({}): {} was not added; {} slots on next start", pool.key, pool.size(), id, next);
        if (!REPORTED.add(pool.key)) {
            return;
        }
        Component msg = Component.translatable("message.gdynworld.content_slots_full", pool.key, pool.size(), id, next).withStyle(ChatFormatting.RED);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) {
                p.sendSystemMessage(msg);
            }
        }
    }

    // ---- 绑定 ----

    private static void bindAll(MinecraftServer server) {
        SlotAssignments a = SlotAssignments.get(server);
        ENCHANT_HOLDERS.clear();
        DAMAGE_HOLDERS.clear();
        SEMANTIC.clear();
        ACTIVE_ENCHANTS.clear();
        ENCHANT_INDEX.clear();
        DAMAGE_INDEX.clear();
        var enchants = server.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var damages = server.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        for (var e : ENCHANT_HANDLES.entrySet()) {
            int i = a.index(ENCHANTS, e.getKey());
            if (i < 0) {
                continue;
            }
            ENCHANT_INDEX.put(e.getKey(), i);
            enchants.getHolder(ResourceKey.create(Registries.ENCHANTMENT, slotId(ENCHANTS, i))).ifPresent(h -> {
                ENCHANT_HOLDERS.put(e.getKey(), h);
                ScriptEnchant s = e.getValue();
                if (s.onDeal != null || s.onDamaged != null || s.onMine != null) {
                    ACTIVE_ENCHANTS.add(new Object[] {s, h});
                }
            });
        }
        for (var e : DAMAGE_HANDLES.entrySet()) {
            int i = a.index(DAMAGES, e.getKey());
            if (i < 0) {
                continue;
            }
            DAMAGE_INDEX.put(e.getKey(), i);
            damages.getHolder(ResourceKey.create(Registries.DAMAGE_TYPE, slotId(DAMAGES, i))).ifPresent(h -> {
                DAMAGE_HOLDERS.put(e.getKey(), h);
                if (!e.getValue().semantic().isEmpty()) {
                    SEMANTIC.put(h.key(), e.getValue().semantic());
                }
            });
        }
        PacketDistributor.sendToAllPlayers(names(server));
    }

    private static ResourceLocation slotId(SlotPool<?> pool, int i) {
        return ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, pool.prefix + i);
    }

    /** 附魔能附在什么上、原版附魔标签、伤害类型的原版标签（{@code DataEdits} 算标签时加上）。 */
    public static void tags(TagEdits t) {
        for (var e : ENCHANT_HANDLES.entrySet()) {
            Integer i = ENCHANT_INDEX.get(e.getKey());
            if (i == null) {
                continue;
            }
            String slot = slotId(ENCHANTS, i).toString();
            if (!e.getValue().itemList().isEmpty()) {
                t.add(Registries.ITEM, "gdynworld:enchantable/" + ENCHANTS.prefix + i, e.getValue().itemList().toArray());
            }
            for (String tag : e.getValue().tagList()) {
                t.add(Registries.ENCHANTMENT, tag, slot);
            }
        }
        for (var e : DAMAGE_HANDLES.entrySet()) {
            Integer i = DAMAGE_INDEX.get(e.getKey());
            if (i == null) {
                continue;
            }
            for (String tag : e.getValue().vanillaTags()) {
                t.add(Registries.DAMAGE_TYPE, tag, slotId(DAMAGES, i).toString());
            }
        }
    }

    @Nullable
    public static Holder<Enchantment> enchantHolder(String id) {
        return ENCHANT_HOLDERS.get(id);
    }

    @Nullable
    public static Holder<DamageType> damageHolder(String id) {
        return DAMAGE_HOLDERS.get(id);
    }

    /** 这种伤害类型自带的语义标签（{@code Damage.tagsOf} 用）。 */
    public static PartSet semantic(DamageSource source) {
        if (SEMANTIC.isEmpty()) {
            return PartSet.EMPTY;
        }
        PartSet t = source.typeHolder().unwrapKey().map(SEMANTIC::get).orElse(null);
        return t != null ? t : PartSet.EMPTY;
    }

    // ---- 附魔效果 ----

    /** 受伤事件里调：攻击者主手、被打者身上的脚本附魔。 */
    @SuppressWarnings("unchecked")
    public static void hit(Hit hit) {
        for (Object[] a : ACTIVE_ENCHANTS) {
            ScriptEnchant s = (ScriptEnchant) a[0];
            Holder<Enchantment> h = (Holder<Enchantment>) a[1];
            try {
                if (s.onDeal != null && hit.attacker != null) {
                    int lv = hit.attacker.getMainHandItem().getEnchantments().getLevel(h);
                    if (lv > 0) {
                        s.onDeal.deal(lv, hit.attacker, hit);
                    }
                }
                if (s.onDamaged != null) {
                    int lv = EnchantmentHelper.getEnchantmentLevel(h, hit.victim);
                    if (lv > 0) {
                        s.onDamaged.damaged(lv, hit.victim, hit);
                    }
                }
            } catch (Throwable t) {
                LOGGER.error("Script enchantment {} failed", s.id(), t);
            }
        }
    }

    @SubscribeEvent
    @SuppressWarnings("unchecked")
    static void onBreak(BlockEvent.BreakEvent event) {
        if (ACTIVE_ENCHANTS.isEmpty()) {
            return;
        }
        ItemStack tool = event.getPlayer().getMainHandItem();
        if (tool.isEmpty() || !tool.isEnchanted()) {
            return;
        }
        for (Object[] a : ACTIVE_ENCHANTS) {
            ScriptEnchant s = (ScriptEnchant) a[0];
            if (s.onMine == null) {
                continue;
            }
            int lv = tool.getEnchantments().getLevel((Holder<Enchantment>) a[1]);
            if (lv > 0) {
                try {
                    s.onMine.mine(lv, event.getPlayer(), event.getPos(), event.getState());
                } catch (Throwable t) {
                    LOGGER.error("Script enchantment {} failed", s.id(), t);
                }
            }
        }
    }

    // ---- 同步名字 ----

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            PacketDistributor.sendToPlayer(p, names(p.getServer()));
        }
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        ENCHANT_HANDLES.clear();
        DAMAGE_HANDLES.clear();
        ENCHANT_HOLDERS.clear();
        DAMAGE_HOLDERS.clear();
        SEMANTIC.clear();
        ACTIVE_ENCHANTS.clear();
        ENCHANT_INDEX.clear();
        DAMAGE_INDEX.clear();
        REPORTED.clear();
    }

    private static Names names(MinecraftServer server) {
        SlotAssignments a = SlotAssignments.get(server);
        return new Names(ENCHANTS.size(), DAMAGES.size(), a.used(ENCHANTS), a.used(DAMAGES));
    }

    /** 绑定的名字：空位号 → 脚本 ID。 */
    public record Names(int enchants, int damages, Map<Integer, String> enchantIds, Map<Integer, String> damageIds) implements CustomPacketPayload {
        public static final Type<Names> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "data_slots"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Names> STREAM_CODEC = StreamCodec.of((buf, n) -> {
            buf.writeVarInt(n.enchants);
            buf.writeVarInt(n.damages);
            writeMap(buf, n.enchantIds);
            writeMap(buf, n.damageIds);
        }, buf -> new Names(buf.readVarInt(), buf.readVarInt(), readMap(buf), readMap(buf)));

        private static void writeMap(RegistryFriendlyByteBuf buf, Map<Integer, String> m) {
            buf.writeVarInt(m.size());
            m.forEach((k, v) -> {
                buf.writeVarInt(k);
                buf.writeUtf(v);
            });
        }

        private static Map<Integer, String> readMap(RegistryFriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), 4096);
            Map<Integer, String> m = new HashMap<>();
            for (int i = 0; i < n; i++) {
                m.put(buf.readVarInt(), buf.readUtf());
            }
            return m;
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Names n, IPayloadContext context) {
            context.enqueueWork(() -> clientNames.accept(n));
        }
    }
}
