package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端触发 NPC 头顶的短时图标（拾取、升级、得到奖励……），发给看得见这个 NPC 的玩家。
 * 持续状态（饥饿、残血）由客户端脚本按同步数据自己算，见 {@code NpcBadges.status}。
 * <pre>{@code
 * Badges.flash(npc, new ItemStack(Items.BREAD), 40);
 * Badges.flash(npc, ResourceLocation.withDefaultNamespace("hud/heart/full"), 40);
 * }</pre>
 */
public final class Badges {
    private Badges() {}

    public static void flash(GdynNpc npc, ItemStack icon, int ticks) {
        if (!icon.isEmpty()) {
            PacketDistributor.sendToPlayersTrackingEntity(npc, new Payload(npc.getId(), icon.copyWithCount(1), "", ticks));
        }
    }

    public static void flash(GdynNpc npc, ResourceLocation sprite, int ticks) {
        PacketDistributor.sendToPlayersTrackingEntity(npc, new Payload(npc.getId(), ItemStack.EMPTY, sprite.toString(), ticks));
    }

    /** 服务端 → 客户端。 */
    public record Payload(int entity, ItemStack item, String sprite, int ticks) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "badge"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.entity);
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.item);
                    buf.writeUtf(p.sprite);
                    buf.writeVarInt(p.ticks);
                },
                buf -> new Payload(buf.readVarInt(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readUtf(), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.NpcBadges.flash(p.entity(),
                    p.sprite().isEmpty() ? com.gaodynasty.gdynworld.api.script.client.NpcBadges.Icon.item(p.item())
                            : com.gaodynasty.gdynworld.api.script.client.NpcBadges.Icon.sprite(ResourceLocation.parse(p.sprite())),
                    p.ticks()));
        }
    }
}
