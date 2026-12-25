package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.ChatFormatting;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 加载、上传、编译这类「正在做什么、做得怎么样」的消息。显示在玩家右上角自己的小窗里，不进聊天栏，按键（默认 F9）打开看全部。
 * 客户端那边直接用 {@code api.script.client.ClientNotices}。
 * <p>{@code source} 是哪一类事的语言键，比如 {@link #SCRIPTS}，同一类只占一行，新的盖掉旧的。
 */
public final class Notices {
    public static final String SCRIPTS = "notice.gdynworld.scripts", CLIENT_SCRIPTS = "notice.gdynworld.client_scripts",
            ASSETS = "notice.gdynworld.assets", SHADERS = "notice.gdynworld.shaders", RESOURCES = "notice.gdynworld.resources",
            REPORTS = "notice.gdynworld.reports";

    /** BUSY 是还在做，等同一类的下一条来结束它。 */
    public enum Level { BUSY, INFO, GOOD, WARN, BAD }

    private Notices() {}

    public static void send(ServerPlayer to, String source, Level level, Component text) {
        PacketDistributor.sendToPlayer(to, new Payload(source, level, text));
    }

    /** 轻重按文字颜色：红、黄、绿，其余是普通。 */
    public static void send(ServerPlayer to, String source, Component text) {
        send(to, source, level(text), text);
    }

    public static Level level(Component text) {
        TextColor c = text.getStyle().getColor();
        if (c == null) return Level.INFO;
        if (c.equals(TextColor.fromLegacyFormat(ChatFormatting.RED))) return Level.BAD;
        if (c.equals(TextColor.fromLegacyFormat(ChatFormatting.YELLOW))) return Level.WARN;
        return c.equals(TextColor.fromLegacyFormat(ChatFormatting.GREEN)) ? Level.GOOD : Level.INFO;
    }

    public record Payload(String source, Level level, Component text) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "notice"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), Payload::source,
                ByteBufCodecs.idMapper(i -> Level.values()[Math.floorMod(i, Level.values().length)], Level::ordinal), Payload::level,
                ComponentSerialization.STREAM_CODEC, Payload::text, Payload::new);

        @Override public Type<Payload> type() { return TYPE; }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientNotices.say(p.source, p.level, p.text));
        }
    }
}
