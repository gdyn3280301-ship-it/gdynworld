package com.gaodynasty.lordera.creation.vfx;

import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.gaodynasty.gdynworld.internal.fx.VfxDefs;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** 特效编辑器和服务端来回：列出全部特效、取一个的内容、存一个。存的权限和批量导入一样：二级 OP，或者那个包的所有者。 */
public final class VfxFiles {
    private VfxFiles() {}

    private static final int LIMIT = 256 * 1024;

    /** {@code what}：{@code list}、{@code get}（{@code id}）、{@code save}（{@code id} 和内容）。 */
    public record Ask(String what, String id, String json) implements CustomPacketPayload {
        static final Type<Ask> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "vfx_ask"));
        static final StreamCodec<FriendlyByteBuf, Ask> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.what, 8);
            b.writeUtf(p.id, 256);
            b.writeUtf(p.json, LIMIT);
        }, b -> new Ask(b.readUtf(8), b.readUtf(256), b.readUtf(LIMIT)));

        @Override
        public Type<Ask> type() { return TYPE; }
    }

    /** 出错时 {@code error} 说原因。 */
    public record Answer(String what, String id, List<String> lines, String error) implements CustomPacketPayload {
        static final Type<Answer> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "vfx_answer"));
        static final StreamCodec<FriendlyByteBuf, Answer> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.what, 8);
            b.writeUtf(p.id, 256);
            b.writeCollection(p.lines, (o, s) -> o.writeUtf(s, LIMIT));
            b.writeUtf(p.error, 4096);
        }, b -> new Answer(b.readUtf(8), b.readUtf(256), b.readList(i -> i.readUtf(LIMIT)), b.readUtf(4096)));

        @Override
        public Type<Answer> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional()
                .playToServer(Ask.TYPE, Ask.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer who) PacketDistributor.sendToPlayer(who, answer(who, p));
                }))
                .playToClient(Answer.TYPE, Answer.CODEC, (p, ctx) -> ctx.enqueueWork(() -> VfxEditor.receive(p)));
    }

    private static Answer answer(ServerPlayer who, Ask p) {
        try {
            return switch (p.what) {
                case "list" -> new Answer("list", "", VfxDefs.ids(), "");
                case "get" -> new Answer("get", p.id, List.of(read(who, p.id)), "");
                case "save" -> save(who, p);
                default -> new Answer(p.what, p.id, List.of(), "unknown request");
            };
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            return new Answer(p.what, p.id, List.of(), m.substring(0, Math.min(m.length(), 1000)));
        }
    }

    private static String read(ServerPlayer who, String id) throws java.io.IOException {
        ResourceLocation at = ResourceLocation.parse(id);
        for (var root : Packs.roots(Packs.VFX, false)) {
            if (!root.namespace().equals(at.getNamespace())) continue;
            Path file = root.dir().resolve(at.getPath() + ".json").normalize();
            if (file.startsWith(root.dir()) && Files.isRegularFile(file)) return Files.readString(file, StandardCharsets.UTF_8);
        }
        var found = who.server.getResourceManager().getResource(at.withPath(p -> "lordera_vfx/" + p + ".json"));
        if (found.isEmpty()) throw new java.io.IOException("no such effect: " + id);
        try (var in = found.get().open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Answer save(ServerPlayer who, Ask p) {
        ResourceLocation at = ResourceLocation.parse(p.id);
        VfxDefs.Def.parse(JsonParser.parseString(p.json).getAsJsonObject());   // 写错的不让存
        var entry = List.of(new ScriptImport.Entry(ScriptImport.Root.VFX, at.getNamespace() + "/" + at.getPath() + ".json", p.json.getBytes(StandardCharsets.UTF_8)));
        if (!ScriptImport.denied(who, entry).isEmpty()) return new Answer("save", p.id, List.of(), "denied");
        var result = ScriptImport.apply(who.server, entry);
        return new Answer("save", p.id, List.of(), result.ok() ? "" : String.join("\n", result.errors()));
    }
}
