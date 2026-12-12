package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.mojang.logging.LogUtils;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.UUID;

/**
 * 界面视图的数据请求：客户端的面板显示时按间隔要数据，服务端按顺序问规则脚本（{@link RuleScript#view}）填好发回来。
 * 看实体、建筑时先查距离（和下令同一个范围），看什么内容由脚本按关系定。
 */
public final class ViewNet {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_VIEW_ID = 128;

    private ViewNet() {}

    /** 客户端 → 服务端：要一份数据。 */
    /** {@code action} 非空：先让规则脚本处理这个界面操作（{@code RuleScript.viewAction}），再回一份新数据。 */
    public record Request(String view, int entity, Optional<UUID> building, String action) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "view_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_VIEW_ID), Request::view,
                ByteBufCodecs.VAR_INT, Request::entity,
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Request::building,
                ByteBufCodecs.stringUtf8(MAX_VIEW_ID), Request::action,
                Request::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 服务端 → 客户端：一份数据。 */
    public record Reply(String view, int entity, Optional<UUID> building, CompoundTag data) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "view_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_VIEW_ID), Reply::view,
                ByteBufCodecs.VAR_INT, Reply::entity,
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Reply::building,
                ByteBufCodecs.COMPOUND_TAG, Reply::data,
                Reply::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void onRequest(Request req, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            ViewTarget target = new ViewTarget(req.entity(), req.building().orElse(null));
            var level = player.serverLevel();
            double range = NpcCommands.COMMAND_RANGE;
            if (target.entity() >= 0) {
                var e = level.getEntity(target.entity());
                if (e == null || e.distanceToSqr(player) > range * range) {
                    return;
                }
            }
            if (target.building() != null) {
                var b = target.building(level);
                if (b == null || b.bounds().getCenter().distSqr(player.blockPosition()) > range * range) {
                    return;
                }
            }
            if (!req.action().isEmpty()) {
                ScriptRuntime.viewAction(req.view(), player, target, req.action());
            }
            ViewData out = new ViewData();
            ScriptRuntime.fillView(req.view(), player, target, out);
            PacketDistributor.sendToPlayer(player, new Reply(req.view(), req.entity(), req.building(), out.tag()));
        });
    }

    public static void onReply(Reply reply, IPayloadContext context) {
        context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientViews.receive(reply.view(),
                new ViewTarget(reply.entity(), reply.building().orElse(null)), new ViewData(reply.data())));
    }

    static void logFailure(String script, Throwable t) {
        LOGGER.error("Rule script {} failed in view", script, t);
    }
}
