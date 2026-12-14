package com.gaodynasty.lordera.creation.agent.llm;

import com.gaodynasty.lordera.creation.agent.tool.AgentTools;
import com.google.gson.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Shared OpenAI-compatible transport. Called only from background workers. */
public final class Completion {
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(12)).build();
    public static final class Endpoint {
        final String base, model, key;
        final int timeout, limit;
        final double temperature;
        public Endpoint(String base,String model,String key,int timeout,int limit,double temperature) {
            this.base=base; this.model=model; this.key=key; this.timeout=timeout; this.limit=limit; this.temperature=temperature;
        }
    }
    public static final class HttpFailure extends IOException {
        public final int status;
        HttpFailure(int status) { this.status=status; }
    }
    public static final class Truncated extends IOException {}
    public record Response(JsonObject message,int tokens) {}
    public static boolean needsDecision(JsonArray messages) {
        int rounds=0;
        for (int i=messages.size()-1;i>=0;i--) {
            var msg=messages.get(i).getAsJsonObject();
            if ("user".equals(str(msg,"role"))) break;
            if (!msg.has("tool_calls") || !msg.get("tool_calls").isJsonArray()) continue;
            for (var item:msg.getAsJsonArray("tool_calls")) {
                String name=str(item.getAsJsonObject().getAsJsonObject("function"),"name");
                if (!Set.of("list_files","search_files","read_file","search_api_docs","inspect_class").contains(name)) return false;
            }
            if (++rounds>=5) return true;
        }
        return false;
    }

    public static String body(Endpoint e, JsonArray messages) throws IOException {
        if (messages.size()>96 || messages.isEmpty()) throw new IOException();
        var body = new JsonObject();
        body.addProperty("model",e.model);
        body.add("messages",messages);
        var menu=AgentTools.schema();
        if (needsDecision(messages)) {
            menu.asList().removeIf(t->!Set.of("write_file","patch_file","upsert_lang","ask_user","delete_file")
                    .contains(str(t.getAsJsonObject().getAsJsonObject("function"),"name")));
            var instruction=new JsonObject();
            instruction.addProperty("role","user");
            instruction.addProperty("content","检索已结束。资料足够就按原需求直接写最小可试编版本；若无法实现，明确说已确认什么、缺什么。不要无关写入，不要声称已经完成。");
            var withDecision=messages.deepCopy();
            withDecision.add(instruction);
            body.add("messages",withDecision);
        }
        boolean naming=messages.size()==2 && str(messages.get(0).getAsJsonObject(),"content")
                .startsWith("Generate a short conversation title");
        if (!naming) body.add("tools",menu);
        boolean gpt = e.model.startsWith("gpt-5");
        body.addProperty(gpt ? "max_completion_tokens" : "max_tokens",naming?Math.min(e.limit,96):e.limit);
        if (!gpt && !e.model.contains("reasoner")) body.addProperty("temperature",e.temperature);
        body.addProperty("stream",true);
        var options = new JsonObject();
        options.addProperty("include_usage",true);
        body.add("stream_options",options);
        return body.toString();
    }

    public static Response send(Endpoint e,String body,Consumer<String> delta) throws Exception {
        return send(e,body,delta,s->{});
    }

    public static Response send(Endpoint e,String body,Consumer<String> delta,Consumer<String> thinking) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(e.base+"/chat/completions"))
                .header("Content-Type","application/json").timeout(Duration.ofSeconds(e.timeout))
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (!e.key.isBlank()) builder.header("Authorization","Bearer "+e.key);
        var res = HTTP.send(builder.build(),HttpResponse.BodyHandlers.ofInputStream());
        try (var in = res.body()) {
            if (res.statusCode()/100!=2) throw new HttpFailure(res.statusCode());
            var guard = new CompletableFuture<Void>();
            guard.orTimeout(e.timeout,TimeUnit.SECONDS).exceptionally(err -> {
                try { in.close(); } catch (IOException ignored) {}
                return null;
            });
            try {
                return parse(in,e.key,delta,thinking);
            } finally { guard.complete(null); }
        }
    }

    static Response parse(InputStream in,String secret,Consumer<String> delta) throws IOException {
        return parse(in,secret,delta,s->{});
    }

    static Response parse(InputStream in,String secret,Consumer<String> delta,Consumer<String> thinking) throws IOException {
        var pendingThought=new StringBuilder();
        var reader = new BufferedReader(new InputStreamReader(new FilterInputStream(in) {
            int budget=2_000_000;
            @Override public int read(byte[] b,int off,int len) throws IOException {
                if (budget<=0) throw new IOException();
                int n=super.read(b,off,Math.min(len,budget));
                if (n>0) budget-=n;
                return n;
            }
        },UTF_8));
        StringBuilder text=new StringBuilder(), json=new StringBuilder();
        var calls=new TreeMap<Integer,JsonObject>();
        int tokens=0, sent=0;
        boolean done=false;
        for (String line; (line=reader.readLine())!=null;) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (!line.startsWith("data:")) {
                if (line.stripLeading().startsWith("{") || !json.isEmpty()) json.append(line);
                continue;
            }
            String data=line.substring(5).strip();
            if (data.equals("[DONE]")) { done=true; break; }
            if (data.isEmpty()) continue;
            var part=JsonParser.parseString(data).getAsJsonObject();
            tokens=Math.max(tokens,usage(part));
            var choices=part.getAsJsonArray("choices");
            if (choices.isEmpty()) continue;
            var choice=choices.get(0).getAsJsonObject();
            if ("length".equals(str(choice,"finish_reason"))) throw new Truncated();
            var d=choice.getAsJsonObject("delta");
            if (d==null) continue;
            pendingThought.append(str(d,"reasoning_content"));
            int safe=pendingThought.length()-secret.length();
            if (safe>=16 || !pendingThought.isEmpty() && d.has("content") && !str(d,"content").isEmpty()) {
                int count=Math.max(0,safe);
                String masked=mask(pendingThought.toString(),secret);
                if (count>0) thinking.accept(masked.substring(0,count));
                pendingThought.setLength(0);
                pendingThought.append(masked.substring(count));
            }
            text.append(str(d,"content"));
            if (text.length()>100000) throw new IOException();
            // Keep a key-length suffix until a split credential can be ruled out.
            int end=text.length()-secret.length();
            if (end-sent>=(sent==0?1:12)) {
                String clean=mask(text.toString(),secret);
                delta.accept(clean.substring(sent,end));
                sent=end;
            }
            if (d.has("tool_calls") && d.get("tool_calls").isJsonArray()) for (var item:d.getAsJsonArray("tool_calls")) {
                var fragment=item.getAsJsonObject();
                int index=fragment.get("index").getAsInt();
                if (index<0 || index>=12) throw new IOException();
                var call=calls.computeIfAbsent(index,k -> {
                    var c=new JsonObject(); c.addProperty("type","function"); c.add("function",new JsonObject()); return c;
                });
                call.addProperty("id",str(call,"id")+str(fragment,"id"));
                var fn=call.getAsJsonObject("function");
                var more=fragment.getAsJsonObject("function");
                if (more!=null) for (String key:List.of("name","arguments")) fn.addProperty(key,str(fn,key)+str(more,key));
            }
        }
        if (!json.isEmpty() && !done) {
            var full=JsonParser.parseString(json.toString()).getAsJsonObject();
            var choice=full.getAsJsonArray("choices").get(0).getAsJsonObject();
            if ("length".equals(str(choice,"finish_reason"))) throw new Truncated();
            var msg=choice.getAsJsonObject("message");
            msg.remove("reasoning_content");
            return new Response(clean(msg,secret),usage(full));
        }
        if (!done) throw new IOException();
        if (!pendingThought.isEmpty()) thinking.accept(mask(pendingThought.toString(),secret));
        if (sent<text.length()) delta.accept(mask(text.toString(),secret).substring(sent));
        var message=new JsonObject();
        message.addProperty("role","assistant");
        message.addProperty("content",text.toString());
        if (!calls.isEmpty()) message.add("tool_calls",new Gson().toJsonTree(calls.values()));
        return new Response(clean(message,secret),tokens);
    }
    private static String mask(String s,String key) { return key.isBlank()?s:s.replace(key,"*".repeat(key.length())); }
    private static JsonObject clean(JsonObject obj,String key) {
        if (key.isBlank()) return obj;
        scrub(obj,key);
        return obj;
    }
    private static void scrub(JsonElement value,String key) {
        if (value.isJsonArray()) value.getAsJsonArray().forEach(v->scrub(v,key));
        if (value.isJsonObject()) for (var entry:value.getAsJsonObject().entrySet()) {
            var v=entry.getValue();
            if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) entry.setValue(new JsonPrimitive(mask(v.getAsString(),key)));
            else scrub(v,key);
        }
    }
    private static int usage(JsonObject obj) {
        return obj.has("usage") && obj.get("usage").isJsonObject() && obj.getAsJsonObject("usage").has("total_tokens")
                ? obj.getAsJsonObject("usage").get("total_tokens").getAsInt() : 0;
    }
    public static String str(JsonObject obj,String k) {
        return obj.has(k) && !obj.get(k).isJsonNull() ? obj.get(k).getAsString() : "";
    }
}
