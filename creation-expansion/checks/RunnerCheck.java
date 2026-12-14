package com.gaodynasty.lordera.creation.ai;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Run with assertions enabled against a loopback-only, deterministic model. */
public class RunnerCheck {
    public static void main(String[] args) throws Exception {
        assert AgentRunner.toolStatus("patch_file","Expected a unique match; re-read file").equals("patch_miss");
        assert AgentRunner.toolStatus("upsert_lang","Rejected: translation_conflict").equals("translation_conflict");
        var rounds=new ArrayList<List<UUID>>();
        var first=List.of(UUID.randomUUID());
        var second=List.of(UUID.randomUUID());
        for (var round:List.of(first,second,first,second,first)) assert !AgentRunner.looping(rounds,round);
        assert AgentRunner.looping(rounds,second);
        var root=Files.createTempDirectory("agent-loop");
        net.neoforged.fml.loading.FMLPaths.loadAbsolutePaths(root);
        var mirror=root.resolve("gdynworld/op_sync");
        for (String dir:List.of("server_scripts","client_scripts","assets","shaders")) Files.createDirectories(mirror.resolve(dir));
        var http=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var step=new AtomicInteger();
        var png=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2,3,1),"png",png);
        var image=new AgentAttachment("test.png",png.toByteArray(),2,3);
        http.createContext("/v1/chat/completions",exchange->{
            try (exchange) {
                var body=JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(),UTF_8)).getAsJsonObject();
                assert body.getAsJsonArray("tools").size()>=9;
                var history=body.getAsJsonArray("messages");
                var blocks=history.get(1).getAsJsonObject().getAsJsonArray("content");
                assert blocks.get(1).getAsJsonObject().getAsJsonObject("image_url").get("url").getAsString().equals(image.payload());
                assert !history.toString().contains("[image omitted]");
                var answer=new JsonObject();
                var fn=new JsonObject();
                var params=new JsonObject();
                String path="server_scripts/Demo.java";
                int i=step.getAndIncrement();
                if (i>=17) {
                    if (i==17 || i==19 || i==21) {
                        boolean delete=i==19;
                        fn.addProperty("name",delete?"delete_file":"ask_user");
                        if (delete) params.addProperty("relativePath",path);
                        else {
                            params.addProperty("question","Pick a color");
                            params.add("options",JsonParser.parseString("[\"red\",\"blue\"]"));
                            params.addProperty("allowMultiple",true);
                        }
                        fn.addProperty("arguments",params.toString());
                        var call=new JsonObject();
                        call.addProperty("id","ask"+i);
                        call.addProperty("index",0);
                        call.add("function",fn);
                        var calls=new JsonArray();
                        calls.add(call);
                        answer.add("tool_calls",calls);
                    } else {
                        var last=history.get(history.size()-1).getAsJsonObject();
                        assert last.get("role").getAsString().equals("tool");
                        assert last.get("content").getAsString().equals(i==18?"red / blue":"COMPILE_OK");
                        answer.addProperty("content","<title>Colors</title>\ndone\n<<<SUGGESTIONS:[\"test\",\"change color\",\"more\"]>>>");
                    }
                    byte[] response=("data: {\"choices\":[{\"delta\":"+answer+"}]}\n\ndata: [DONE]\n").getBytes(UTF_8);
                    exchange.sendResponseHeaders(200,response.length);
                    exchange.getResponseBody().write(response);
                    return;
                }
                if (i>=14) {
                    byte[] data="data: {\"choices\":[{\"delta\":{\"content\":\"新建了 server_scripts/Phantom.java，编译通过\"}}]}\n\ndata: [DONE]\n".getBytes(UTF_8);
                    exchange.sendResponseHeaders(200,data.length);
                    exchange.getResponseBody().write(data);
                    return;
                }
                if (i==7) { exchange.sendResponseHeaders(429,-1); return; }
                boolean repair=i==12;
                if (i>=8) i=repair?2:i==13?3:i-8;
                else if (i>=4) i=0;
                switch(i) {
                    case 0 -> {
                        fn.addProperty("name","search_api_docs");
                        params.addProperty("keyword","NpcScript");
                    }
                    case 1 -> {
                        assert history.toString().contains("NpcScript");
                        fn.addProperty("name","write_file");
                        params.addProperty("relativePath",path);
                        params.addProperty("content","public class Demo { Missing field; }");
                    }
                    case 2 -> {
                        String diagnostic=history.get(history.size()-1).getAsJsonObject().get("content").getAsString();
                        assert diagnostic.contains("Demo.java:1:") : diagnostic;
                        if (repair) assert diagnostic.contains("server-only error");
                        fn.addProperty("name","patch_file");
                        params.addProperty("relativePath",path);
                        params.addProperty("oldText",repair?"String":"Missing");
                        params.addProperty("newText",repair?"Integer":"String");
                    }
                    case 3 -> {
                        assert history.toString().contains("COMPILE_OK");
                        answer.addProperty("content","<title>Demo title</title>\ndone");
                    }
                    default -> throw new AssertionError();
                }
                if(i<3) {
                    answer.addProperty("content","I will check the next step.");
                    var call=new JsonObject();
                    fn.addProperty("arguments",params.toString());
                    call.addProperty("id","call"+i);
                    call.addProperty("index",0);
                    call.add("function",fn);
                    var calls=new JsonArray();
                    calls.add(call);
                    answer.add("tool_calls",calls);
                }
                byte[] resp=("data: {\"choices\":[{\"delta\":"+answer+"}]}\n\ndata: [DONE]\n\n").getBytes(UTF_8);
                exchange.sendResponseHeaders(200,resp.length);
                exchange.getResponseBody().write(resp);
            }
        });
        http.start();
        try {
            var c=AiConfig.load(root.resolve("test.json"));
            assert c.maxAgentSteps==32;
            c.maxAgentSteps=999;
            c.save();
            assert AiConfig.load(root.resolve("test.json")).maxAgentSteps==128;
            c.maxAgentSteps=2;
            c.localAgent=true;
            c.provider=AiProvider.OLLAMA;
            c.baseUrl="http://127.0.0.1:"+http.getAddress().getPort()+"/v1";
            var runner=new AgentRunner(c,List.of(new AiClient.ChatMessage("user","Demo")),List.of(image),m->{},m->{},"local","");
            var paused=runner.run();
            assert "steps".equals(paused.error()) && step.get()==2;
            assert Files.notExists(mirror.resolve("server_scripts/Demo.java"));
            c.maxAgentSteps=4;
            var result=runner.resume(c,m->{},m->{}).run();
            assert runner.limit()==4 && step.get()==4;
            assert runner.suggestedTitle.equals("Demo title");
            assert "done".equals(result.reply()) : result.error()+" step="+step.get();
            assert Files.notExists(mirror.resolve("server_scripts/Demo.java"));
            result.draft().commit(false);
            assert Files.readString(mirror.resolve("server_scripts/Demo.java")).contains("String field");
            c.maxAgentSteps=128;
            var loop=new AgentRunner(c,List.of(new AiClient.ChatMessage("user","Demo")),List.of(image),m->{},m->{},"local","");
            assert "repeat_pause".equals(loop.run().error()) && step.get()==7;
            var limited=loop.resume(c,m->{},m->{}).run();
            assert "http_error".equals(limited.error()) && loop.stopped(limited.error()).toString().contains("429");
            Files.delete(mirror.resolve("server_scripts/Demo.java"));
            var publish=new AgentRunner(c,List.of(new AiClient.ChatMessage("user","Demo")),List.of(image),m->{},m->{},"local","");
            var pushes=new AtomicInteger();
            var outcome=publish.run(box->{
                assert publish.publishedRevision<0;
                box.commit(false);
                if (pushes.incrementAndGet()==1) {
                    box.commit(true);
                    return new com.gaodynasty.lordera.creation.sync.OpSyncSandbox.Receipt(false,3,"",List.of("Demo.java:1: server-only error"));
                }
                assert box.after("server_scripts/Demo.java").contains("Integer field");
                return new com.gaodynasty.lordera.creation.sync.OpSyncSandbox.Receipt(true,4,"",List.of());
            });
            var summary=publish.timeline(true);
            assert summary.steps().stream().anyMatch(s->s.toString().contains("check the next step"));
            assert summary.steps().size()>=6 && summary.body().isEmpty() && summary.thinking().isEmpty();
            assert pushes.get()==2 && publish.publishedRevision==4 && "done".equals(outcome.reply()) : outcome;
            var phantom=new AgentRunner(c,List.of(new AiClient.ChatMessage("user","帮我做一个脚本")),List.of(image),m->{},m->{},"local","");
            var rejected=phantom.run();
            assert "no_draft".equals(rejected.error()) && rejected.reply()==null && step.get()==17 : rejected;
            assert Files.notExists(mirror.resolve("server_scripts/Phantom.java"));
            String marker="<<<SUGGESTIONS:[\"test\"]>>>";
            for(int n=1;n<=marker.length();n++) assert AgentRunner.visibleText("done"+marker.substring(0,n)).equals("done");
            for(int mode=0;mode<3;mode++) {
                var run=new AgentRunner(c,List.of(new AiClient.ChatMessage("user","Demo")),List.of(image),m->{},m->{},"local","");
                var job=java.util.concurrent.CompletableFuture.supplyAsync(()->run.run(box->{
                    box.commit(false);
                    return new com.gaodynasty.lordera.creation.sync.OpSyncSandbox.Receipt(true,5,"",List.of());
                }));
                for(int wait=0;wait<500 && run.session.pending()==null && !job.isDone();wait++) Thread.sleep(10);
                var card=run.session.pending();
                assert card!=null && !job.isDone();
                if (mode==2) {
                    run.session.cancel();
                    assert card.answer().isCancelled();
                    assert job.get(5,java.util.concurrent.TimeUnit.SECONDS).reply()==null;
                    break;
                }
                assert card.deletion()==(mode==1);
                card.answer().complete(mode==1?"delete":"red / blue");
                var outcome2=job.get(15,java.util.concurrent.TimeUnit.SECONDS);
                assert "done".equals(outcome2.reply()):outcome2;
                assert run.suggestions.equals(List.of("test","change color","more"));
                if (mode==1) {
                    assert Files.notExists(mirror.resolve("server_scripts/Demo.java"));
                    outcome2.draft().commit(true);
                    assert Files.exists(mirror.resolve("server_scripts/Demo.java"));
                }
            }
            System.out.println("PASS ask_user tool reply, suggestions, cancellation, delete and undo");
            System.out.println("PASS false creation claims rejected");
            System.out.println("PASS server rejection -> repair -> confirmed revision");
            System.out.println("PASS repeat pause and HTTP 429");
            System.out.println("PASS step limit, pause/resume, image retained across all four calls, model -> docs -> create -> diagnostic -> repair -> draft -> save");
        } finally {http.stop(0);}
    }
}
