package com.gaodynasty.lordera.creation.sound;

import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.sound.MusicDef;
import com.gaodynasty.gdynworld.internal.sound.SoundDef;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 声音编辑器和服务端来回：列出、取一个、存一个、传一个音频文件（分片）。存的权限和批量导入一样：二级 OP，或者那个包的所有者。 */
public final class SoundFiles {
    private SoundFiles() {}

    static final String END = ".sound.json";
    private static final int PART = 900 * 1024, TEXT = 256 * 1024;

    /** {@code what}：{@code list}、{@code get}、{@code save}（内容是文字）、{@code file}（内容是音频的一片，{@code id} 带扩展名）。 */
    public record Ask(String what, String id, byte[] data, int part, int parts) implements CustomPacketPayload {
        static final Type<Ask> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "sound_ask"));
        static final StreamCodec<FriendlyByteBuf, Ask> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.what, 8);
            b.writeUtf(p.id, 256);
            b.writeByteArray(p.data);
            b.writeVarInt(p.part);
            b.writeVarInt(p.parts);
        }, b -> new Ask(b.readUtf(8), b.readUtf(256), b.readByteArray(PART), b.readVarInt(), b.readVarInt()));

        static Ask of(String what, String id, String text) { return new Ask(what, id, text.getBytes(StandardCharsets.UTF_8), 0, 1); }

        @Override
        public Type<Ask> type() { return TYPE; }
    }

    /** 出错时 {@code error} 说原因。 */
    public record Answer(String what, String id, List<String> lines, String error) implements CustomPacketPayload {
        static final Type<Answer> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "sound_answer"));
        static final StreamCodec<FriendlyByteBuf, Answer> CODEC = StreamCodec.of((b, p) -> {
            b.writeUtf(p.what, 8);
            b.writeUtf(p.id, 256);
            b.writeCollection(p.lines, (o, s) -> o.writeUtf(s, TEXT));
            b.writeUtf(p.error, 4096);
        }, b -> new Answer(b.readUtf(8), b.readUtf(256), b.readList(i -> i.readUtf(TEXT)), b.readUtf(4096)));

        @Override
        public Type<Answer> type() { return TYPE; }
    }

    /** 传到一半的，一人一个。 */
    private static final Map<UUID, ByteArrayOutputStream> COMING = new ConcurrentHashMap<>();

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional()
                .playToServer(Ask.TYPE, Ask.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
                    if (!(ctx.player() instanceof ServerPlayer who)) return;
                    Answer a = answer(who, p);
                    if (a != null) PacketDistributor.sendToPlayer(who, a);
                }))
                .playToClient(Answer.TYPE, Answer.CODEC, (p, ctx) -> ctx.enqueueWork(() -> SoundEditor.receive(p)));
    }

    public static void left(PlayerEvent.PlayerLoggedOutEvent e) { COMING.remove(e.getEntity().getUUID()); }

    /** 客户端：把一个音频文件切开发上去。 */
    static void send(String id, byte[] data) {
        int n = Math.max(1, (data.length + PART - 1) / PART);
        for (int i = 0; i < n; i++) PacketDistributor.sendToServer(new Ask("file", id, java.util.Arrays.copyOfRange(data, i * PART, Math.min(data.length, (i + 1) * PART)), i, n));
    }

    private static Answer answer(ServerPlayer who, Ask p) {
        try {
            return switch (p.what) {
                case "list" -> new Answer("list", "", list(), "");
                case "get" -> new Answer("get", p.id, List.of(read(who, p.id)), "");
                case "save" -> {
                    JsonObject o = JsonParser.parseString(new String(p.data, StandardCharsets.UTF_8)).getAsJsonObject();
                    if (MusicDef.parse(o) == null) SoundDef.parse(o);   // 写错的不让存
                    yield store(who, "save", p.id, p.id + END, p.data);
                }
                case "file" -> file(who, p);
                default -> new Answer(p.what, p.id, List.of(), "unknown request");
            };
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            return new Answer(p.what, p.id, List.of(), m.substring(0, Math.min(m.length(), 1000)));
        }
    }

    private static Answer file(ServerPlayer who, Ask p) throws IOException {
        if (!p.id.endsWith(".ogg") && !p.id.endsWith(".wav")) throw new IOException("not a sound file");
        if (!ScriptImport.denied(who, List.of(entry(p.id, new byte[0]))).isEmpty()) return p.part == 0 ? new Answer("file", p.id, List.of(), "denied") : null;
        var all = p.part == 0 ? new ByteArrayOutputStream() : COMING.get(who.getUUID());
        if (all == null) return null;
        COMING.put(who.getUUID(), all);
        all.write(p.data);
        if (all.size() > AssetSync.MAX_SOUND_BYTES) {
            COMING.remove(who.getUUID());
            throw new IOException("too big");
        }
        if (p.part + 1 < p.parts) return null;
        COMING.remove(who.getUUID());
        return store(who, "file", p.id, p.id, all.toByteArray());
    }

    private static ScriptImport.Entry entry(String id, byte[] data) {
        ResourceLocation at = ResourceLocation.parse(id);
        return new ScriptImport.Entry(ScriptImport.Root.ASSETS, at.getNamespace() + "/" + at.getPath(), data);
    }

    private static Answer store(ServerPlayer who, String what, String id, String file, byte[] data) {
        if (!ResourceLocation.parse(id).getPath().startsWith("sounds/")) return new Answer(what, id, List.of(), "the name starts with sounds/");
        var entry = List.of(entry(file, data));
        if (!ScriptImport.denied(who, entry).isEmpty()) return new Answer(what, id, List.of(), "denied");
        var result = ScriptImport.apply(who.server, entry);
        return new Answer(what, id, List.of(), result.ok() ? "" : String.join("\n", result.errors()));
    }

    private static List<String> list() throws IOException {
        var out = new TreeSet<String>();
        for (var root : Packs.roots(Packs.ASSETS, false)) {
            Path at = root.dir().resolve("sounds");
            if (!Files.isDirectory(at)) continue;
            try (var all = Files.walk(at)) {
                all.filter(f -> f.toString().endsWith(END)).forEach(f -> {
                    String s = root.dir().relativize(f).toString().replace('\\', '/');
                    out.add(root.namespace() + ":" + s.substring(0, s.length() - END.length()));
                });
            }
        }
        return List.copyOf(out);
    }

    private static String read(ServerPlayer who, String id) throws IOException {
        ResourceLocation at = ResourceLocation.parse(id);
        for (var root : Packs.roots(Packs.ASSETS, false)) {
            if (!root.namespace().equals(at.getNamespace())) continue;
            Path f = root.dir().resolve(at.getPath() + END).normalize();
            if (f.startsWith(root.dir()) && Files.isRegularFile(f)) return Files.readString(f, StandardCharsets.UTF_8);
        }
        throw new IOException("no such sound: " + id);
    }
}
