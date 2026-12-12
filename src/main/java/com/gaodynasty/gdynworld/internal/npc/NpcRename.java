package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 拿空白命名牌右键 NPC：打开改名输入框（带着它现在的名字），确认后走原版命名牌的做法（设自定义名、不会被清掉、生存模式消耗一张）。
 * 写了名字的命名牌照原版直接用（原版 {@code NameTagItem}）。服务端确认时复核 NPC、距离、权限和手里那张命名牌。
 */
public final class NpcRename {
    /** 和原版铁砧一样的名字长度上限。 */
    public static final int MAX_LENGTH = 50;

    private NpcRename() {}

    /** 空白命名牌（没写名字）。 */
    public static boolean blankTag(ItemStack stack) {
        return stack.is(Items.NAME_TAG) && !stack.has(DataComponents.CUSTOM_NAME);
    }

    /** 能不能改这个 NPC 的名字：和能不能指挥它一样（OP、无主的、同一方的）。 */
    public static boolean allowed(ServerPlayer player, GdynNpc npc) {
        return NpcCommands.canCommand(player, npc);
    }

    /** 右键时（服务端）：能改就让客户端打开输入框。 */
    public static void request(ServerPlayer player, GdynNpc npc, InteractionHand hand) {
        String current = npc.hasCustomName() ? npc.getCustomName().getString() : "";
        PacketDistributor.sendToPlayer(player, new Open(npc.getId(), current, hand.ordinal()));
    }

    /** 服务端 → 客户端：打开改名框。 */
    public record Open(int npc, String name, int hand) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "rename_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Open::npc,
                ByteBufCodecs.stringUtf8(256), Open::name,
                ByteBufCodecs.VAR_INT, Open::hand,
                Open::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Open p, IPayloadContext context) {
            com.gaodynasty.gdynworld.internal.client.ui.NpcRenameScreen.open(p.npc(), p.name(), p.hand());
        }
    }

    /** 客户端 → 服务端：确认改名。 */
    public record Submit(int npc, String name, int hand) implements CustomPacketPayload {
        public static final Type<Submit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "rename_submit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Submit> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Submit::npc,
                ByteBufCodecs.stringUtf8(256), Submit::name,
                ByteBufCodecs.VAR_INT, Submit::hand,
                Submit::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Submit p, IPayloadContext context) {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()
                    || p.hand() < 0 || p.hand() >= InteractionHand.values().length) {
                return;
            }
            if (!(player.level().getEntity(p.npc()) instanceof GdynNpc npc) || !npc.isAlive()
                    || !player.canInteractWithEntity(npc, 4.0) || !allowed(player, npc)) {
                return;
            }
            InteractionHand hand = InteractionHand.values()[p.hand()];
            ItemStack stack = player.getItemInHand(hand);
            if (!blankTag(stack)) {
                return;   // 手里那张已经不是空白命名牌了：不改、不消耗
            }
            String name = StringUtil.filterText(p.name()).trim();
            if (name.isEmpty() || name.length() > MAX_LENGTH) {
                return;
            }
            apply(player, npc, stack, Component.literal(name));
        }
    }

    /** 原版命名牌的做法（{@code NameTagItem.interactLivingEntity}）：设名字、标记不被清掉、生存模式消耗一张。 */
    static void apply(Player player, GdynNpc npc, ItemStack stack, Component name) {
        npc.setCustomName(name);
        npc.setPersistenceRequired();
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
    }
}
