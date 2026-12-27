package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.gaodynasty.gdynworld.internal.script.ScriptImportPayload;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import com.gaodynasty.gdynworld.internal.slot.SlotAssignments;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import com.gaodynasty.gdynworld.internal.slot.data.DataSlots;
import com.gaodynasty.gdynworld.internal.slot.effect.SlotEffect;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Optional OP channel: the core import reply has no correlation ID. Never accepts commands. */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
final class McpBridge {
    enum Operation { STATUS, SLOTS, IMPORT }
    private static final ConcurrentHashMap<UUID, CompletableFuture<String>> PENDING = new ConcurrentHashMap<>();
    private static final int MAX_REPLY = 256 * 1024;

    record Query(UUID id, Operation operation, List<ScriptImport.Entry> files) implements CustomPacketPayload {
        static final Type<Query> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("lordera_creation","mcp_query"));
        public Type<Query> type() { return TYPE; }
    }

    private record Reply(UUID id, String error, String data) implements CustomPacketPayload {
        static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("lordera_creation","mcp_reply"));
        public Type<Reply> type() { return TYPE; }
    }

    @SubscribeEvent
    static void register(RegisterPayloadHandlersEvent event) {
        var channels = event.registrar("1").optional();
        StreamCodec<FriendlyByteBuf, Query> query = StreamCodec.of((b,q) -> {
            b.writeUUID(q.id());
            b.writeEnum(q.operation());
            ScriptImportPayload.STREAM_CODEC.encode(b, new ScriptImportPayload(q.files()));
        }, b -> new Query(b.readUUID(), b.readEnum(Operation.class), ScriptImportPayload.STREAM_CODEC.decode(b).entries()));
        StreamCodec<FriendlyByteBuf, Reply> reply = StreamCodec.of((b,r) -> {
            b.writeUUID(r.id());
            b.writeUtf(r.error(),32);
            b.writeUtf(r.data(),MAX_REPLY);
        }, b -> new Reply(b.readUUID(), b.readUtf(32), b.readUtf(MAX_REPLY)));
        channels.playToServer(Query.TYPE, query, (q,ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!player.hasPermissions(2)) {
                ctx.reply(new Reply(q.id(),"permission",""));
                return;
            }
            var server = player.server;
            Runnable commit = () -> {
                if (server.getPlayerList().getPlayer(player.getUUID()) != player) return;
                if (!player.hasPermissions(2)) {
                    ctx.reply(new Reply(q.id(),"permission",""));
                    return;
                }
                try {
                    String data = run(server, player, q.operation(), q.files());
                    ctx.reply(data.length() > MAX_REPLY ? new Reply(q.id(),"size","") : new Reply(q.id(),"",data));
                } catch (RuntimeException ignored) {
                    ctx.reply(new Reply(q.id(),"failed",""));
                }
            };
            try { prepare(server, q.operation(), q.files(), commit); }
            catch (RuntimeException ex) { ctx.reply(new Reply(q.id(),"failed","")); }
        }));
        channels.playToClient(Reply.TYPE, reply, (r,ctx) -> ctx.enqueueWork(() -> {
            var pending = PENDING.remove(r.id());
            if (pending == null) return;
            if (r.error().isEmpty()) pending.complete(r.data());
            else pending.completeExceptionally(new McpTools.Failure(switch (r.error()) {
                case "permission", "size" -> r.error();
                default -> "failed";
            }));
        }));
    }

    static void send(Operation op, List<ScriptImport.Entry> files, CompletableFuture<String> future) {
        if (files.size() > ScriptImportPayload.MAX_ENTRIES || files.stream().mapToLong(
                e -> e.content() == null ? 0 : e.content().length).sum() > ScriptImportPayload.MAX_BYTES)
            throw new McpTools.Failure("size");
        UUID id = UUID.randomUUID();
        PENDING.put(id, future);
        future.whenComplete((v,t) -> PENDING.remove(id));
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new Query(id, op, files));
    }

    static void prepare(MinecraftServer server, Operation op, List<ScriptImport.Entry> files, Runnable commit) {
        if (op == Operation.IMPORT && files.stream().anyMatch(e -> e.root() == ScriptImport.Root.SCRIPTS))
            ScriptImport.prepare(server, files, commit);
        else commit.run();
    }

    static String run(MinecraftServer server, @org.jetbrains.annotations.Nullable ServerPlayer actor,
                      Operation op, List<ScriptImport.Entry> files) {
        if (!server.isSameThread()) throw new IllegalStateException();
        var data = new JsonObject();
        switch (op) {
            case STATUS -> {
                data.addProperty("loadedScripts",ScriptRuntime.types().size());
                data.addProperty("errorFiles",ScriptRuntime.errors().size());
                var packs = new JsonArray();
                for (var p : com.gaodynasty.gdynworld.internal.pack.Packs.active()) {
                    packs.add(p.id());
                }
                data.add("packs", packs);
                data.add("errors", collectErrors(20, 5));
            }
            case SLOTS -> {
                var slots = SlotAssignments.get(server);
                for (var pool : SlotPool.all()) {
                    var ids = new JsonObject();
                    slots.used(pool).forEach((index,id) -> {
                        if (bound(pool,index,id)) ids.addProperty(index.toString(),id);
                    });
                    if (ids.size() > 0) data.add(pool.key,ids);
                }
            }
            case IMPORT -> {
                var result = ScriptImport.apply(server, files);
                int loaded = ScriptRuntime.types().size();
                int errFiles = ScriptRuntime.errors().size();
                data.addProperty("ok",result.ok());
                data.addProperty("loadedScripts",loaded);
                data.addProperty("errorFiles",errFiles);
                data.add("errors",McpConfig.JSON.toJsonTree(result.errors()));
                data.add("scriptErrors", collectErrors(20, 5));
                if (actor != null) {
                    var summary = result.ok()
                            ? net.minecraft.network.chat.Component.translatable("settings.lordera_creation.mcp.report.ok",
                                    files.size(), loaded, errFiles)
                                    .withStyle(errFiles == 0 ? net.minecraft.ChatFormatting.GREEN : net.minecraft.ChatFormatting.YELLOW)
                            : net.minecraft.network.chat.Component.translatable("settings.lordera_creation.mcp.report.failed",
                                    files.size())
                                    .withStyle(net.minecraft.ChatFormatting.RED);
                    var details = new java.util.ArrayList<String>(result.errors());
                    ScriptRuntime.errors().forEach((path, list) -> {
                        for (String d : list) details.add(path.getFileName() + ": " + d);
                    });
                    com.gaodynasty.gdynworld.api.script.DevReports.report(actor, summary, details);
                }
            }
        }
        return data.toString();
    }

    private static JsonArray collectErrors(int maxFiles, int maxPerFile) {
        var errors = new JsonArray();
        ScriptRuntime.errors().entrySet().stream().limit(maxFiles).forEach(entry -> {
            var item = new JsonObject();
            item.addProperty("file",entry.getKey().toString());
            item.add("diagnostics",McpConfig.JSON.toJsonTree(entry.getValue().stream().limit(maxPerFile).toList()));
            errors.add(item);
        });
        return errors;
    }

    // Saved assignments persist even after a script is removed. Report live bindings only.
    private static boolean bound(SlotPool<?> pool,int index,String id) {
        if (index < 0 || index >= pool.size()) return false;
        if (pool == DataSlots.ENCHANTS) return DataSlots.enchantHolder(id) != null;
        if (pool == DataSlots.DAMAGES) return DataSlots.damageHolder(id) != null;
        var kind = switch (pool.key) {
            case "attribute" -> AdditionalSlots.Kind.ATTRIBUTE;
            case "potion" -> AdditionalSlots.Kind.POTION;
            case "creative_tab" -> AdditionalSlots.Kind.TAB;
            case "custom_stat" -> AdditionalSlots.Kind.STAT;
            case "sound_event" -> AdditionalSlots.Kind.SOUND;
            case "armor_material" -> AdditionalSlots.Kind.ARMOR;
            case "fluid" -> AdditionalSlots.Kind.FLUID;
            case "mob_creature" -> AdditionalSlots.Kind.CREATURE;
            case "mob_monster" -> AdditionalSlots.Kind.MONSTER;
            case "mob_misc" -> AdditionalSlots.Kind.MISC;
            default -> null;
        };
        if (kind != null) return AdditionalSlots.index(kind,id) == index;
        if (pool.holders().isEmpty()) return false;
        Object value = pool.get(index);
        return id.equals(value instanceof SlotEffect effect ? effect.boundId() : ContentSlots.idOf(value));
    }
}
