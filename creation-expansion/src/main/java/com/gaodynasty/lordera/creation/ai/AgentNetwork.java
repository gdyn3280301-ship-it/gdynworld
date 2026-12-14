package com.gaodynasty.lordera.creation.ai;

import com.gaodynasty.lordera.creation.agent.llm.Completion;
import com.gaodynasty.lordera.creation.agent.server.QuotaManager;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Only data crosses the proxy. The server never executes a tool or accepts a model URL. */
@EventBusSubscriber(modid="lordera_creation")
public final class AgentNetwork {
    public record Frame(UUID id,String kind,String data) implements CustomPacketPayload {
        static final Type<Frame> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("lordera_creation","agent_v1"));
        static final StreamCodec<FriendlyByteBuf,Frame> CODEC=StreamCodec.of(
                (b,p)->{ b.writeUUID(p.id); b.writeUtf(p.kind,16); b.writeUtf(p.data,7600); },
                b->new Frame(b.readUUID(),b.readUtf(16),b.readUtf(7600)));
        @Override public Type<Frame> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("4").optional().playBidirectional(Frame.TYPE,Frame.CODEC,(p,ctx)->ctx.enqueueWork(()->{
            if (ctx.player() instanceof ServerPlayer sp) receive(sp,p);
            else if (p.kind.startsWith("review")) ClientAgent.receiveReview(p);
            else AgentChannel.receive(p);
        }));
    }

    static void chunks(UUID id,String body,java.util.function.Consumer<Frame> send) {
        for (int i=0;i<body.length();) {
            int end=Math.min(i+7500,body.length());
            if (end<body.length() && Character.isHighSurrogate(body.charAt(end-1))) end--;
            send.accept(new Frame(id,end==body.length()?"end":"part",body.substring(i,end)));
            i=end;
        }
    }

    private static final Map<ServerPlayer,Job> ACTIVE=new IdentityHashMap<>();
    private static final Map<MinecraftServer,QuotaManager> QUOTAS=new WeakHashMap<>();
    private static final ExecutorService POOL=Executors.newFixedThreadPool(4,Thread.ofPlatform().daemon().name("agent-proxy-",0).factory());
    private static final class Job {
        final UUID id;
        final StringBuilder data=new StringBuilder();
        final long start=System.nanoTime();
        Future<?> task;
        int count;
        Job(UUID id) { this.id=id; }
    }

    @SubscribeEvent
    static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) { cancel(sp); AgentSubmissions.logout(sp); }
    }
    private static void cancel(ServerPlayer sp) {
        Job job=ACTIVE.remove(sp);
        if (job!=null && job.task!=null) job.task.cancel(true);
    }
    private static void error(ServerPlayer sp,UUID id,String code) {
        PacketDistributor.sendToPlayer(sp,new Frame(id,"error",code));
    }
    private static void receive(ServerPlayer sp,Frame p) {
        if (Set.of("submit","upload","queue","review","archive").contains(p.kind)) {
            AgentSubmissions.receive(sp,p);
            return;
        }
        var server=sp.server;
        var c=ServerAiConfig.get(server);
        Job previous=ACTIVE.get(sp);
        if (p.kind.equals("cancel")) {
            if (previous!=null && previous.id.equals(p.id)) cancel(sp);
            return;
        }
        if (!p.kind.equals("part") && !p.kind.equals("end")) return;
        if (!c.enabled || (c.provider!=AiProvider.OPENAI_COMPATIBLE && c.provider!=AiProvider.OLLAMA)
                || c.provider.requiresApiKey() && c.resolvedApiKey().isBlank()) {
            error(sp,p.id,"disabled");
            return;
        }
        if (previous!=null && previous.task==null && System.nanoTime()-previous.start>15_000_000_000L) cancel(sp);
        if (ACTIVE.size()>=32 && !ACTIVE.containsKey(sp)) { error(sp,p.id,"quota"); return; }
        Job job=ACTIVE.computeIfAbsent(sp,k->new Job(p.id));
        if (!job.id.equals(p.id) || job.task!=null) { error(sp,p.id,"busy"); return; }
        if (++job.count>16 || job.data.length()+p.data.length()>96000) {
            cancel(sp); error(sp,p.id,"limit"); return;
        }
        job.data.append(p.data);
        if (!p.kind.equals("end")) return;
        UUID player=sp.getUUID();
        String messages=job.data.toString();
        var quota=QUOTAS.computeIfAbsent(server,s->new QuotaManager(s.getServerDirectory()));
        var limits=new QuotaManager.Limits(c.maxRequestsPerMinute,c.dailyRequests,c.dailyPlayerTokens,c.dailyServerTokens);
        var endpoint=new Completion.Endpoint(c.resolvedBaseUrl(),c.resolvedModel(),c.resolvedApiKey(),c.timeoutSeconds,c.maxTokens,c.temperature);
        int output=c.maxTokens;
        job.task=POOL.submit(()->{
            String result=null, failure="failed";
            try {
                var history=JsonParser.parseString(messages).getAsJsonArray();
                for (var entry:history) {
                    var msg=entry.getAsJsonObject();
                    if (!Set.of("system","assistant","user","tool").contains(Completion.str(msg,"role"))
                            || msg.has("content") && !(msg.get("content").isJsonPrimitive() || msg.get("content").isJsonNull()))
                        throw new IllegalArgumentException();
                    for (var field:msg.keySet()) if (!Set.of("role","content","tool_calls","tool_call_id").contains(field))
                        throw new IllegalArgumentException();
                }
                String body=Completion.body(endpoint,history);
                var ticket=quota.reserve(player,limits,body.getBytes(UTF_8).length+output+1024);
                if (ticket==null) failure="quota";
                else {
                    var response=Completion.send(endpoint,body,delta->{
                        if (delta.length()<=7500) server.execute(()->{
                            if (ACTIVE.get(sp)==job) PacketDistributor.sendToPlayer(sp,new Frame(job.id,"delta",delta));
                        });
                    },thought->{
                        if (thought.length()<=7500) server.execute(()->{
                            if (ACTIVE.get(sp)==job) PacketDistributor.sendToPlayer(sp,new Frame(job.id,"thought",thought));
                        });
                    });
                    quota.settle(ticket,response.tokens());
                    String text=response.message().toString();
                    if (text.length()<=96000) result=text;
                }
            } catch (Exception | StackOverflowError ignored) {}
            String data=result, code=failure;
            server.execute(()->{
                if (!ACTIVE.remove(sp,job)) return;
                if (data==null) error(sp,job.id,code);
                else chunks(job.id,data,frame->PacketDistributor.sendToPlayer(sp,frame));
            });
        });
    }
}
