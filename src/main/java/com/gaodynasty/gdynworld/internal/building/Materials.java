package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 建筑材料列表：需要什么与建筑者携带什么。 */
public final class Materials {
    private Materials() {}

    /** 一个材料：物品，需要多少，建造者携带多少。 */
    public record Entry(Item item, int need, int have) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.registry(Registries.ITEM), Entry::item,
                ByteBufCodecs.VAR_INT, Entry::need,
                ByteBufCodecs.VAR_INT, Entry::have,
                Entry::new);

        public boolean short_() {
            return have < need;
        }

        public ItemStack stack() {
            return new ItemStack(item);
        }
    }

    public static Map<Item, Integer> required(Collection<BlockState> states) {
        Map<Item, Integer> need = new LinkedHashMap<>();
        for (BlockState s : states) {
            if (BlueprintCells.isSecondary(s)) {
                continue; // 带着第一半球
            }
            Item item = s.getBlock().asItem();
            if (item != Items.AIR) {
                need.merge(item, 1, Integer::sum);
            }
        }
        return need;
    }

    public static Map<Item, Integer> carried(Collection<GdynNpc> npcs) {
        Map<Item, Integer> have = new HashMap<>();
        for (GdynNpc npc : npcs) {
            for (int i = 0; i < npc.backpack().getSlots(); i++) {
                ItemStack stack = npc.backpack().getStackInSlot(i);
                if (!stack.isEmpty()) {
                    have.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }
        }
        return have;
    }

    /** 列出所需材料与携带量，缺少的材料排在前面。 */
    public static List<Entry> compare(Map<Item, Integer> need, Map<Item, Integer> have) {
        List<Entry> out = new ArrayList<>();
        need.forEach((item, n) -> {
            // 颜色类型 (羊毛...):任何颜色都会被运输。
            String family = Dyeables.family(item);
            int carried = family == null ? have.getOrDefault(item, 0)
                    : have.entrySet().stream().filter(e -> family.equals(Dyeables.family(e.getKey()))).mapToInt(Map.Entry::getValue).sum();
            out.add(new Entry(item, n, Math.min(n, carried)));
        });
        out.sort((a, b) -> Boolean.compare(b.short_(), a.short_()));
        return out;
    }

    // ---- 配置预览：询问服务器所选的NPC带有什么 ----

    /** 客户端 →服务器：这种建筑类型的材料与这些NPC的背包。 */
    public record QueryPayload(ResourceLocation typeId, BlockPos origin, int rotation, List<Integer> npcIds) implements CustomPacketPayload {
        public static final Type<QueryPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "material_query"));
        public static final StreamCodec<RegistryFriendlyByteBuf, QueryPayload> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, QueryPayload::typeId,
                BlockPos.STREAM_CODEC, QueryPayload::origin,
                ByteBufCodecs.VAR_INT, QueryPayload::rotation,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(NpcCommandPayload.MAX_NPCS)), QueryPayload::npcIds,
                QueryPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 服务器 →客户端：对 {@link QueryPayload}的答案。 */
    public record ReportPayload(ResourceLocation typeId, List<Entry> entries) implements CustomPacketPayload {
        public static final Type<ReportPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "material_report"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ReportPayload> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, ReportPayload::typeId,
                Entry.STREAM_CODEC.apply(ByteBufCodecs.list()), ReportPayload::entries,
                ReportPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 最新报告，由客户阅读 UI (简单数据). */
    public static volatile ReportPayload lastReport = new ReportPayload(ResourceLocation.withDefaultNamespace("air"), List.of());

    public static void onQuery(QueryPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        BuildingType type = BuildingTypes.get(player.server).get(payload.typeId());
        StructureTemplate template = type != null ? Blueprints.get(player.serverLevel(), type.structure()) : null;
        if (template == null) {
            return;
        }
        var level = player.serverLevel();
        var rotation = net.minecraft.world.level.block.Rotation.values()[Math.floorMod(payload.rotation(), 4)];
        List<BlockState> todo = new ArrayList<>();
        BlueprintCells.placed(BlueprintCells.of(template), payload.origin(), rotation).forEach((pos, state) -> {
            if (!level.isLoaded(pos) || !com.gaodynasty.gdynworld.internal.building.Dyeables.matches(level.getBlockState(pos), state)) {
                todo.add(state);
            }
        });
        List<GdynNpc> npcs = NpcCommands.commandable(player, payload.npcIds());
        PacketDistributor.sendToPlayer(player, new ReportPayload(payload.typeId(), compare(required(todo), carried(npcs))));
    }

    public static void onReport(ReportPayload payload, IPayloadContext context) {
        lastReport = payload;
    }
}
