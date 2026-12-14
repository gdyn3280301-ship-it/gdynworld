package com.gaodynasty.lordera.creation.ai;

import com.gaodynasty.lordera.creation.sync.SubmissionStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import java.util.concurrent.*;

/** Only players can request these operations. Registration is separate from LLM tools. */
final class AgentSubmissions {
    private static final Map<ServerPlayer,Incoming> uploads=new IdentityHashMap<>();
    private static final Map<ServerPlayer,Long> cooldown=new WeakHashMap<>();
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("agent-submissions").factory());
    private static final class Incoming {
        final UUID id;
        final StringBuilder data=new StringBuilder();
        final long start=System.nanoTime();
        int count;
        Incoming(UUID id) { this.id=id; }
    }
    static void logout(ServerPlayer player) { uploads.remove(player); cooldown.remove(player); }
    static void receive(ServerPlayer player,AgentNetwork.Frame frame) {
        var server=player.server;
        var user=player.getUUID();
        var dir=server.getServerDirectory();
        String kind=frame.kind();
        long now=System.nanoTime();
        if (now<cooldown.getOrDefault(player,Long.MIN_VALUE)) return;
        String body="";
        if (kind.equals("submit") || kind.equals("upload")) {
            if (!uploads.containsKey(player) && uploads.size()>=16) return;
            Incoming upload=uploads.computeIfAbsent(player,k->new Incoming(frame.id()));
            if (!frame.id().equals(upload.id) || ++upload.count>145 || now-upload.start>30_000_000_000L) {
                uploads.remove(player); return;
            }
            upload.data.append(frame.data());
            if (kind.equals("upload")) return;
            uploads.remove(player);
            body=upload.data.toString();
        } else if (!player.hasPermissions(2) || !Set.of("queue","review","archive").contains(kind)) return;
        cooldown.put(player,now+1_000_000_000L);
        String payload=body;
        IO.execute(()->{
            try {
                String result=SubmissionStore.process(dir,user,kind,frame.id(),payload);
                server.execute(()->{
                    if (server.getPlayerList().getPlayer(user)!=player || !kind.equals("submit") && !player.hasPermissions(2)) return;
                    if (kind.equals("review")) {
                        AgentNetwork.chunks(frame.id(),result,p->PacketDistributor.sendToPlayer(player,
                                new AgentNetwork.Frame(frame.id(),p.kind().equals("end")?"reviewEnd":"reviewPart",p.data())));
                    } else if (kind.equals("queue")) {
                        if (result.isEmpty()) say(player,"queue_empty","");
                        else for (String id:result.split("\n")) say(player,"queue_entry",id);
                    } else if (kind.equals("submit")) {
                        say(player,"submitted",result);
                        for (var op:server.getPlayerList().getPlayers()) if (op.hasPermissions(2)) say(op,"queue_entry",result);
                    } else say(player,"archived",result);
                });
            } catch (Exception | StackOverflowError ignored) {
                server.execute(()->say(player,"submission_error",""));
            }
        });
    }
    private static void say(ServerPlayer p,String key,String value) {
        p.sendSystemMessage(Component.translatable("gui.lordera_creation.agent."+key,value));
    }
}
