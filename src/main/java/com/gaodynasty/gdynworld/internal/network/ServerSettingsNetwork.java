package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.ApplyResult;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Change;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Conflict;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Field;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.FieldKind;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Page;
import com.gaodynasty.gdynworld.internal.config.ServerSettingsManager;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

import static com.gaodynasty.gdynworld.internal.config.ServerSettingsManager.*;

public final class ServerSettingsNetwork {
    private ServerSettingsNetwork() {}

    public record ServerSettingsReq() implements CustomPacketPayload {
        public static final Type<ServerSettingsReq> TYPE = payload("server_settings_req");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerSettingsReq> CODEC = StreamCodec.unit(new ServerSettingsReq());

        @Override public Type<ServerSettingsReq> type() { return TYPE; }

        public static void handle(ServerSettingsReq request, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                context.enqueueWork(() -> PacketDistributor.sendToPlayer(player, new ServerSettingsSnapshot(snapshot(player.server))));
            }
        }
    }

    public record ServerSettingsSnapshot(List<Page> pages) implements CustomPacketPayload {
        public static final Type<ServerSettingsSnapshot> TYPE = payload("server_settings_snapshot");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerSettingsSnapshot> CODEC = StreamCodec.of(
                (buf, packet) -> writeList(buf, packet.pages(), MAX_PAGES, ServerSettingsNetwork::writePage),
                buf -> new ServerSettingsSnapshot(readList(buf, MAX_PAGES, ServerSettingsNetwork::readPage)));

        @Override public Type<ServerSettingsSnapshot> type() { return TYPE; }

        public static void handle(ServerSettingsSnapshot packet, IPayloadContext context) {
            context.enqueueWork(() -> ClientServerSettings.receive(packet, context));
        }
    }

    public record ServerSettingsApplyReq(List<Change> changes, boolean force) implements CustomPacketPayload {
        public static final Type<ServerSettingsApplyReq> TYPE = payload("server_settings_apply_req");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerSettingsApplyReq> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeBoolean(packet.force());
                    writeList(buf, packet.changes(), MAX_CHANGES, (b, change) -> {
                        b.writeUtf(change.key(), MAX_KEY_LENGTH);
                        b.writeUtf(change.expectedValue(), MAX_VALUE_LENGTH);
                        b.writeVarLong(change.expectedRev());
                        b.writeUtf(change.newValue(), MAX_VALUE_LENGTH);
                    });
                },
                buf -> {
                    boolean force = buf.readBoolean();
                    return new ServerSettingsApplyReq(readList(buf, MAX_CHANGES, b -> new Change(
                            b.readUtf(MAX_KEY_LENGTH), b.readUtf(MAX_VALUE_LENGTH), b.readVarLong(), b.readUtf(MAX_VALUE_LENGTH))), force);
                });

        @Override public Type<ServerSettingsApplyReq> type() { return TYPE; }

        public static void handle(ServerSettingsApplyReq packet, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                context.enqueueWork(() -> {
                    ApplyResult result = ServerSettingsManager.apply(player, packet.changes(), packet.force());
                    PacketDistributor.sendToPlayer(player, new ServerSettingsApplyResp(result));
                });
            }
        }
    }

    public record ServerSettingsApplyResp(ApplyResult result) implements CustomPacketPayload {
        public static final Type<ServerSettingsApplyResp> TYPE = payload("server_settings_apply_resp");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerSettingsApplyResp> CODEC = StreamCodec.of(
                (buf, packet) -> {
                    buf.writeBoolean(packet.result().ok());
                    writeOptionalComponent(buf, packet.result().message());
                    writeList(buf, packet.result().conflicts(), MAX_CHANGES, (b, conflict) -> {
                        b.writeUtf(conflict.key(), MAX_KEY_LENGTH);
                        b.writeUtf(conflict.yourValue(), MAX_VALUE_LENGTH);
                        b.writeUtf(conflict.serverValue(), MAX_VALUE_LENGTH);
                        b.writeVarLong(conflict.serverRev());
                        b.writeBoolean(conflict.modifiedBy() != null);
                        if (conflict.modifiedBy() != null) b.writeUtf(conflict.modifiedBy(), 64);
                    });
                },
                buf -> {
                    boolean ok = buf.readBoolean();
                    Component message = readOptionalComponent(buf);
                    return new ServerSettingsApplyResp(new ApplyResult(ok, readList(buf, MAX_CHANGES, b -> new Conflict(
                            b.readUtf(MAX_KEY_LENGTH), b.readUtf(MAX_VALUE_LENGTH), b.readUtf(MAX_VALUE_LENGTH),
                            b.readVarLong(), b.readBoolean() ? b.readUtf(64) : null)), message));
                });

        @Override public Type<ServerSettingsApplyResp> type() { return TYPE; }

        public static void handle(ServerSettingsApplyResp packet, IPayloadContext context) {
            context.enqueueWork(() -> ClientServerSettings.receive(packet, context));
        }
    }

    public static void broadcast(MinecraftServer server) {
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        var packet = new ServerSettingsSnapshot(snapshot(server));
        for (ServerPlayer player : players) PacketDistributor.sendToPlayer(player, packet);
    }

    private static void writePage(RegistryFriendlyByteBuf buf, Page page) {
        buf.writeUtf(page.id(), MAX_KEY_LENGTH);
        ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, page.title());
        buf.writeVarInt(page.order());
        writeList(buf, page.fields(), MAX_FIELDS, (b, field) -> {
            b.writeUtf(field.key(), MAX_KEY_LENGTH);
            writeOptionalComponent(b, field.section());
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, field.label());
            writeOptionalComponent(b, field.hint());
            // FieldKind 两端共用，SECRET 追加在末尾，原有序号不变。
            b.writeEnum(field.kind());
            b.writeUtf(field.kind().visibleValue(field.value()), MAX_VALUE_LENGTH);
            b.writeVarLong(field.rev());
            b.writeDouble(field.min());
            b.writeDouble(field.max());
            b.writeDouble(field.step());
            writeList(b, field.options(), MAX_OPTIONS, (options, option) -> options.writeUtf(option, MAX_VALUE_LENGTH));
            b.writeVarInt(field.maxLength());
            b.writeBoolean(field.requiresRestart());
        });
    }

    private static Page readPage(RegistryFriendlyByteBuf buf) {
        String id = buf.readUtf(MAX_KEY_LENGTH);
        Component title = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
        int order = buf.readVarInt();
        return new Page(id, title, order, readList(buf, MAX_FIELDS, b -> new Field(
                b.readUtf(MAX_KEY_LENGTH), readOptionalComponent(b), ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                readOptionalComponent(b), b.readEnum(FieldKind.class), b.readUtf(MAX_VALUE_LENGTH), b.readVarLong(),
                b.readDouble(), b.readDouble(), b.readDouble(), readList(b, MAX_OPTIONS, options -> options.readUtf(MAX_VALUE_LENGTH)),
                b.readVarInt(), b.readBoolean())));
    }

    private static void writeOptionalComponent(RegistryFriendlyByteBuf buf, @Nullable Component component) {
        buf.writeBoolean(component != null);
        if (component != null) ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, component);
    }

    @Nullable
    private static Component readOptionalComponent(RegistryFriendlyByteBuf buf) {
        return buf.readBoolean() ? ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf) : null;
    }

    private static <T> void writeList(RegistryFriendlyByteBuf buf, List<T> items, int max, BiConsumer<RegistryFriendlyByteBuf, T> writer) {
        if (items.size() > max) throw new EncoderException("Server settings entry limit exceeded");
        buf.writeVarInt(items.size());
        for (T item : items) writer.accept(buf, item);
    }

    private static <T> List<T> readList(RegistryFriendlyByteBuf buf, int max, Function<RegistryFriendlyByteBuf, T> reader) {
        int count = buf.readVarInt();
        if (count < 0 || count > max) throw new DecoderException("Invalid server settings entry count");
        var result = new ArrayList<T>(count);
        for (int i = 0; i < count; i++) result.add(reader.apply(buf));
        return result;
    }

    private static <T extends CustomPacketPayload> Type<T> payload(String name) {
        return new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, name));
    }
}
