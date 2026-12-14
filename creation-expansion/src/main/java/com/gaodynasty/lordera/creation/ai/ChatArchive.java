package com.gaodynasty.lordera.creation.ai;

import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Only completed turns. Never serialize credentials, tool output, images or executable drafts. */
final class ChatArchive {
    record Entry(String title, boolean creative, boolean local, List<AiClient.ChatMessage> turns,int privateMessages,boolean manualTitle) {}
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("agent-history").factory());
    private static final Gson JSON=new Gson();
    private static Path file;
    private static long generation;

    static void open(String server,Consumer<Entry> restore) {
        var mc=Minecraft.getInstance();
        if (server==null || mc.player==null) return;
        var c=AiConfig.get();
        String endpoint=c.provider.name()+"|"+c.resolvedBaseUrl()+"|"+c.resolvedModel()+"|"+c.localAgent;
        var id=UUID.nameUUIDFromBytes(endpoint.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Path next=FMLPaths.GAMEDIR.get().resolve("gdynworld/agent_history").resolve(server+"-"+mc.player.getUUID()+"-"+id+".json");
        open(next,mc,restore);
    }

    static void open(Path next,Executor client,Consumer<Entry> restore) {
        if (next.equals(file)) return;
        file=next;
        long ticket=++generation;
        IO.execute(()->{
            try {
                if (!Files.isRegularFile(next,LinkOption.NOFOLLOW_LINKS) || Files.size(next)>12_000_000) return;
                var entries=JSON.fromJson(Files.readString(next),Entry[].class);
                client.execute(()->{
                    if (ticket!=generation || entries==null) return;
                    for (var e:entries) {
                        if (e==null || e.title==null || e.turns==null || e.turns.size()>20 || e.turns.size()%2!=0) continue;
                        boolean valid=true;
                        for(int i=0;i<e.turns.size();i++) {
                            var m=e.turns.get(i);
                            if (m==null || !(i%2==0?"user":"assistant").equals(m.role())) valid=false;
                        }
                        if (valid) restore.accept(e);
                    }
                });
            } catch (Exception ignored) {}
        });
    }
    static void save(List<Entry> entries) {
        var path=file;
        if (path==null) return;
        IO.execute(()->{
            try {
                Files.createDirectories(path.getParent());
                Path tmp=Files.createTempFile(path.getParent(),".history-",".tmp");
                try {
                    Files.writeString(tmp,JSON.toJson(entries));
                    Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(tmp); }
            } catch (Exception ignored) { com.mojang.logging.LogUtils.getLogger().warn("Unable to save local agent history"); }
        });
    }
    static void close() { generation++; file=null; }
}
