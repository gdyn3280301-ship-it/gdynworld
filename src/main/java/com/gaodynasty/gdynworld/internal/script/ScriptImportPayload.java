package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.gaodynasty.gdynworld.api.script.ScriptImport.Entry;
import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

public record ScriptImportPayload(List<Entry> entries) implements CustomPacketPayload {
    public static final Type<ScriptImportPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_import"));
    // 为 NeoForge 已注册载荷留出路径和协议开销。
    public static final int MAX_BYTES = 960 * 1024;
    public static final int MAX_ENTRIES = 64;
    public static final StreamCodec<FriendlyByteBuf, ScriptImportPayload> STREAM_CODEC = StreamCodec.of(
            ScriptImportPayload::write, ScriptImportPayload::read);

    private static void write(FriendlyByteBuf buf, ScriptImportPayload payload) {
        if (payload.entries().size() > MAX_ENTRIES) throw new EncoderException("Too many import entries");
        long bytes = 0;
        for (Entry entry : payload.entries()) {
            if (entry.content() != null) bytes += entry.content().length;
        }
        if (bytes > MAX_BYTES) throw new EncoderException("Import payload exceeds " + MAX_BYTES + " bytes");
        buf.writeVarInt(payload.entries().size());
        for (Entry entry : payload.entries()) {
            buf.writeEnum(entry.root());
            buf.writeUtf(entry.path(), 240);
            buf.writeBoolean(entry.content() != null);
            if (entry.content() != null) buf.writeByteArray(entry.content());
        }
    }

    private static ScriptImportPayload read(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) throw new DecoderException("Invalid import entry count " + count);
        var entries = new ArrayList<Entry>(count);
        int remaining = MAX_BYTES;
        for (int i = 0; i < count; i++) {
            int rootIndex = buf.readVarInt();
            if (rootIndex < 0 || rootIndex >= Root.values().length) throw new DecoderException("Invalid import root");
            String path = buf.readUtf(240);
            byte[] content = buf.readBoolean() ? buf.readByteArray(remaining) : null;
            if (content != null) remaining -= content.length;
            entries.add(new Entry(Root.values()[rootIndex], path, content));
        }
        return new ScriptImportPayload(entries);
    }

    @Override
    public Type<ScriptImportPayload> type() {
        return TYPE;
    }

    public static void handle(ScriptImportPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        context.enqueueWork(() -> {
            var denied = ScriptImport.denied(player, payload.entries());
            if (!denied.isEmpty()) {
                com.gaodynasty.gdynworld.api.script.Notices.send(player, com.gaodynasty.gdynworld.api.script.Notices.SCRIPTS, com.gaodynasty.gdynworld.api.script.Notices.Level.BAD, Component.translatable("message.gdynworld.packs.denied", String.join(", ", denied)));
                return;
            }
            var result = ScriptImport.apply(player.server, payload.entries());
            com.gaodynasty.gdynworld.api.script.Notices.send(player, com.gaodynasty.gdynworld.api.script.Notices.SCRIPTS, result.ok() ? com.gaodynasty.gdynworld.api.script.Notices.Level.GOOD : com.gaodynasty.gdynworld.api.script.Notices.Level.BAD, Component.translatable(result.ok()
                    ? "message.gdynworld.script_import.ok" : "message.gdynworld.script_import.failed"));
            // 客户端工具可直接接收结构化结果，小窗里也能看见详细诊断。
            PacketDistributor.sendToPlayer(player, new Reply(result));
        });
    }

    public record Reply(ScriptImport.Result result) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_import_reply"));
        public static final StreamCodec<FriendlyByteBuf, Reply> STREAM_CODEC = StreamCodec.of(
                (buf, packet) -> {
                    var errors = packet.result().errors();
                    buf.writeBoolean(packet.result().ok());
                    buf.writeVarInt(Math.min(errors.size(), MAX_ENTRIES));
                    for (String error : errors.subList(0, Math.min(errors.size(), MAX_ENTRIES))) {
                        buf.writeUtf(error.substring(0, Math.min(error.length(), 2048)), 2048);
                    }
                },
                buf -> {
                    boolean ok = buf.readBoolean();
                    int count = buf.readVarInt();
                    if (count < 0 || count > MAX_ENTRIES) throw new DecoderException("Invalid import error count");
                    var errors = new ArrayList<String>(count);
                    for (int i = 0; i < count; i++) errors.add(buf.readUtf(2048));
                    return new Reply(new ScriptImport.Result(ok, errors));
                });

        @Override
        public Type<Reply> type() {
            return TYPE;
        }

        public static void handle(Reply reply, IPayloadContext context) {
            context.enqueueWork(() -> reply.result().errors().forEach(error ->
                    com.gaodynasty.gdynworld.api.script.client.ClientNotices.say(com.gaodynasty.gdynworld.api.script.Notices.SCRIPTS, com.gaodynasty.gdynworld.api.script.Notices.Level.BAD, Component.literal(error))));
        }
    }
}
