package com.gaodynasty.lordera.creation.ai;

import com.gaodynasty.lordera.creation.agent.llm.Completion;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One model round per channel, with explicit remote cancellation. */
final class AgentChannel {
    private static volatile AgentChannel current;
    private final Completion.Endpoint local;
    private final Consumer<String> delta,thinking;
    private volatile UUID id;
    private final StringBuilder buffer=new StringBuilder();
    private CompletableFuture<JsonObject> reply;
    volatile String error="failed";

    AgentChannel(AiConfig c,Consumer<String> delta,Consumer<String> thinking) {
        this.thinking=thinking;
        this.delta=delta;
        if (c.localAgent) {
            if (c.provider!=AiProvider.OPENAI_COMPATIBLE && c.provider!=AiProvider.OLLAMA
                    || c.provider.requiresApiKey() && c.resolvedApiKey().isBlank()) throw new IllegalArgumentException();
            local=new Completion.Endpoint(c.resolvedBaseUrl(),c.resolvedModel(),c.resolvedApiKey(),
                    c.timeoutSeconds,c.maxTokens,c.temperature);
        } else local=null;
    }

    JsonObject request(JsonArray messages) throws Exception {
        if (local!=null) return Completion.send(local,Completion.body(local,messages),delta,thinking).message();
        String payload=messages.toString();
        if (payload.length()>96000) { error="limit"; throw new IllegalStateException(); }
        buffer.setLength(0);
        reply=new CompletableFuture<>();
        id=UUID.randomUUID();
        var token=id;
        current=this;
        var mc=Minecraft.getInstance();
        mc.execute(()->{
            if (id!=token) return;
            try {
                if (mc.getConnection()==null || !mc.getConnection().hasChannel(AgentNetwork.Frame.TYPE)) {
                    error="disabled"; reply.completeExceptionally(new IllegalStateException()); return;
                }
                AgentNetwork.chunks(token,payload,frame->PacketDistributor.sendToServer(frame));
            } catch (RuntimeException e) { reply.completeExceptionally(e); }
        });
        try { return reply.get(210,TimeUnit.SECONDS); }
        finally {
            id=null;
            if (current==this) current=null;
            if (!reply.isDone()) mc.execute(()->{
                if (mc.getConnection()!=null && mc.getConnection().hasChannel(AgentNetwork.Frame.TYPE))
                    PacketDistributor.sendToServer(new AgentNetwork.Frame(token,"cancel",""));
            });
        }
    }

    static void receive(AgentNetwork.Frame frame) {
        var c=current;
        if (c==null || !frame.id().equals(c.id)) return;
        try {
            switch (frame.kind()) {
                case "error" -> {
                    c.error=switch(frame.data()) { case "quota","limit","disabled","busy" -> frame.data(); default -> "failed"; };
                    c.reply.completeExceptionally(new IllegalStateException());
                }
                case "thought" -> c.thinking.accept(frame.data());
                case "delta" -> c.delta.accept(frame.data());
                case "part","end" -> {
                    if (c.buffer.length()+frame.data().length()>96000) throw new IllegalArgumentException();
                    c.buffer.append(frame.data());
                    if (frame.kind().equals("end")) c.reply.complete(JsonParser.parseString(c.buffer.toString()).getAsJsonObject());
                }
            }
        } catch (RuntimeException ex) { c.reply.completeExceptionally(ex); }
    }
}
