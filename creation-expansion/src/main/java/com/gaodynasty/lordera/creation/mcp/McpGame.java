package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.gaodynasty.lordera.creation.mcp.McpBridge.Operation;

/** One deadline across the client queue, integrated server queue or remote OP reply. */
final class McpGame {
    private McpGame() {}

    static String invoke(McpConfig config, AtomicBoolean active, Operation op, List<ScriptImport.Entry> files,
                         String command) throws Exception {
        var result = new CompletableFuture<String>().orTimeout(60,TimeUnit.SECONDS);
        var status = new JsonObject();
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (result.isDone() || !active.get()) return;
            try {
                var player = mc.player;
                var server = mc.getSingleplayerServer();
                boolean inGame = player != null && mc.level != null && mc.getConnection() != null;
                if (op == Operation.STATUS) {
                    status.addProperty("inGame",inGame);
                    status.addProperty("worldType",!inGame ? "none" : server != null ? "singleplayer" : "multiplayer");
                    if (inGame) {
                        status.addProperty("dimension",player.level().dimension().location().toString());
                        status.add("position",McpConfig.JSON.toJsonTree(List.of(player.getX(),player.getY(),player.getZ())));
                    }
                }
                if (!inGame) {
                    if (op != Operation.STATUS) throw new McpTools.Failure("world");
                    result.complete("{\"loadedScripts\":0,\"errors\":[]}");
                    return;
                }
                if (server == null) {
                    if (command != null) throw new McpTools.Failure("singleplayer");
                    if (!player.hasPermissions(2) || !mc.getConnection().hasChannel(McpBridge.Query.TYPE)) {
                        if (op != Operation.STATUS) throw new McpTools.Failure(
                                !player.hasPermissions(2) ? "permission" : "channel");
                        result.complete("{\"serverDetailsAvailable\":false}");
                    } else McpBridge.send(op,files,result);
                    return;
                }
                var uuid = player.getUUID();
                server.execute(() -> {
                    if (result.isDone() || !active.get()) return;
                    try {
                        ServerPlayer actor = server.getPlayerList().getPlayer(uuid);
                        if (actor == null || !server.isRunning()) throw new McpTools.Failure("world");
                        if (command != null) {
                            if (!config.allowRunCommand) throw new McpTools.Failure("disabled");
                            var output = new Feedback();
                            server.getCommands().performPrefixedCommand(actor.createCommandSourceStack().withSource(output),command);
                            result.complete(output.text.toString());
                        } else McpBridge.prepare(server,op,files,() -> {
                            if (result.isDone()) return;
                            if (!active.get() || server.getPlayerList().getPlayer(uuid) != actor) {
                                result.completeExceptionally(new McpTools.Failure("stopped"));
                                return;
                            }
                            try { result.complete(McpBridge.run(server,actor,op,files)); }
                            catch (RuntimeException ex) { result.completeExceptionally(ex); }
                        });
                    } catch (Exception e) { result.completeExceptionally(e); }
                });
            } catch (Exception e) { result.completeExceptionally(e); }
        });
        try {
            String raw = result.get();
            if (op != Operation.STATUS) return raw;
            JsonParser.parseString(raw).getAsJsonObject().entrySet().forEach(e -> status.add(e.getKey(),e.getValue()));
            return status.toString();
        } catch (InterruptedException ex) {
            result.cancel(false);
            throw ex;
        }
    }

    private static final class Feedback implements CommandSource {
        final StringBuilder text = new StringBuilder();
        public void sendSystemMessage(Component message) {
            if (text.length() < 65536) text.append(message.getString()).append('\n');
        }
        public boolean acceptsSuccess() { return true; }
        public boolean acceptsFailure() { return true; }
        public boolean shouldInformAdmins() { return false; }
    }
}
