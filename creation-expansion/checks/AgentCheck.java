package com.gaodynasty.lordera.creation.sync;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import com.gaodynasty.lordera.creation.agent.server.QuotaManager;
import com.gaodynasty.lordera.creation.agent.tool.AgentTools;
import com.google.gson.*;
class AgentCheck {
 public static void main(String[] args)throws Exception{
  Path root=Files.createTempDirectory("agent");
  OpSyncFiles.init(root);
  var box=new OpSyncSandbox(root);
  for(String p:List.of("server_scripts/../mods/A.java","server_scripts/.sync_state/Test.java","server_scripts/AUX.java","client_scripts/x:pass.java","assets/test.ogg","assets/test.png","server_scripts/.backup/a.java","shaders/.x.fsh","C:/x.java","/server_scripts/a.java")){
   try{box.read(p);throw new AssertionError(p);}catch(IOException ok){}
  }
  var tool=new AgentTools(box);
  String path="server_scripts/A.java";
  var a=new JsonObject();a.addProperty("relativePath",path);a.addProperty("content","public class A {}");
  assert tool.execute("write_file",a).contains("Search");
  a.addProperty("keyword","NpcScript");
  String docs=tool.execute("search_api_docs",a);
  assert docs.contains("NpcScript"):docs;
  for(String keyword:List.of("block","light","tick","ServerScript","方块")){
   a.addProperty("keyword",keyword);
   assert tool.execute("search_api_docs",a).contains("extends BlockScript"):keyword;
  }
  a.addProperty("dir","server_scripts/");
  assert tool.execute("list_files",a).startsWith("EMPTY:");
  a.addProperty("dir","friends/");
  assert tool.execute("list_files",a).startsWith("Rejected:");
  a.addProperty("className","ClientScript");
  String client=tool.execute("inspect_class",a);
  assert client.contains("ClientScript.init("):client;
  for(String id:List.of("GdynNpc","com.gaodynasty.gdynworld.internal.npc.GdynNpc")){
   a.addProperty("className",id);
   String signatures=tool.execute("inspect_class",a);
   assert signatures.startsWith("com.gaodynasty.gdynworld.internal.npc.GdynNpc"):signatures;
  }
  a.addProperty("className","com.gaodynasty.gdynworld.internal.script.ScriptRuntime");
  assert tool.execute("inspect_class",a).contains("API_SCOPE");
  a.addProperty("className","java.lang.Runtime");
  assert tool.execute("inspect_class",a).startsWith("Rejected:");
  String source="public class A { static { System.setProperty(\"AGENT_RAN\",\"yes\"); } }";
  a.addProperty("content",source);
  String result=tool.execute("write_file",a);
  assert result.equals("COMPILE_OK"):result;
  assert System.getProperty("AGENT_RAN")==null;
  assert Files.notExists(root.resolve(path));
  box.write(path,"public class A {\n   Missing value;\n}");
  var d=box.validate(path).getFirst();
  assert d.line()==2 && d.column()==4:d;
  for(int i=0;i<3;i++) {
   assert tool.check(path).contains("Missing");
   assert !tool.blocked && tool.diagnostic.contains(":2:4");
  }
  box.write(path,"public class A { Missing other; }");
  tool.check(path);
  assert !tool.blocked;
  box.write(path,"public class A { Missing third; }");
  tool.check(path);
  assert tool.blocked : d;
  box.write(path,source);
  assert tool.check(path).equals("COMPILE_OK") && !tool.blocked && tool.diagnostic.isEmpty();
  System.out.println("PASS repeated checks vs distinct failed revisions");
  box.write(path,"public class A { net.minecraft.client.Minecraft client; }");
  assert !box.validate(path).isEmpty();
  box.write(path,source);
  var lang=new JsonObject();lang.addProperty("a","b");
  box.language("zh_cn",lang);
  lang.addProperty("a","bad");
  try{box.language("zh_cn",lang);throw new AssertionError();}catch(IOException ok){}
  var author=UUID.randomUUID();
  var ticket=SubmissionStore.process(root,author,"submit",UUID.randomUUID(),SubmissionStore.encode(box,"Demo",""));
  assert Files.notExists(root.resolve(path));
  String data=SubmissionStore.process(root,author,"review",UUID.fromString(ticket),"");
  assert data.contains("AGENT_RAN");
  SubmissionStore.process(root,author,"archive",UUID.fromString(ticket),"");
  assert SubmissionStore.process(root,author,"queue",UUID.randomUUID(),"").isEmpty();
  box.commit(false);
  assert Files.readString(root.resolve(path)).equals(source);
  Files.writeString(root.resolve(path),"changed");
  try{box.commit(true);throw new AssertionError();}catch(IOException ok){}
  Files.writeString(root.resolve(path),source);
  box.commit(true);
  assert Files.notExists(root.resolve(path));
  var q=new QuotaManager(root);var limits=new QuotaManager.Limits(5,1,1000,1000);var id=UUID.randomUUID();
  var t=q.reserve(id,limits,950);assert t!=null;
  q.settle(t,500);
  q=new QuotaManager(root);
  assert q.reserve(id,limits,50)==null;
  assert q.reserve(UUID.randomUUID(),limits,501)==null;
  assert q.reserve(UUID.randomUUID(),limits,500)!=null;
  var live=Files.createTempDirectory("integrated");
  OpSyncFiles.init(live);
  Files.writeString(live.resolve("server_scripts/Found.java"),"public class Found {}");
  Files.writeString(live.resolve("server_scripts/lang/en_us.json"),"{\"server\":\"original\"}");
  var copy=Files.createTempDirectory("isolated");
  OpSyncFiles.init(copy);
  Files.writeString(copy.resolve("server_scripts/lang/en_us.json"),"{\"pending\":\"unpublished\"}");
  var onlyLive=new OpSyncSandbox(copy);
  onlyLive.snapshotLocal(live);
  String removal="server_scripts/Found.java";
  onlyLive.deleteScript(removal);
  assert onlyLive.read(removal)==null && !onlyLive.list("").containsKey(removal);
  assert onlyLive.validate(removal).isEmpty();
  onlyLive.commit(false);
  var plan=onlyLive.task(new java.util.concurrent.CompletableFuture<>());
  assert plan.hashes().equals(Map.of(removal,"-"));
  assert plan.bases().get(removal).equals(OpSyncFiles.hash(Files.readAllBytes(live.resolve(removal))));
  assert Files.exists(live.resolve(removal));
  try {onlyLive.deleteScript("server_scripts/lang/en_us.json");throw new AssertionError();} catch(IOException expected) {}
  System.out.println("PASS integrated-only deletion plan and language guard");
  var integrated=new OpSyncSandbox(copy);
  integrated.snapshotLocal(live);
  assert integrated.list("").containsKey("server_scripts/Found.java");
  assert integrated.read("server_scripts/Found.java").contains("class Found");
  integrated.write("server_scripts/Found.java","public class Found { int changed; }");
  integrated.language("en_us",JsonParser.parseString("{\"new\":\"added\"}").getAsJsonObject());
  integrated.commit(false);
  assert !Files.readString(live.resolve("server_scripts/Found.java")).contains("changed");
  var remote=Files.readAllBytes(live.resolve("server_scripts/lang/en_us.json"));
  var patch=integrated.additions().get("server_scripts/lang/en_us.json");
  String combined=new String(OpSyncClient.mergeTranslations(remote,patch));
  assert combined.contains("original") && combined.contains("added") && !combined.contains("pending");
  assert OpSyncClient.containsLocalTranslations(combined.getBytes(),patch.toString().getBytes());
  assert !OpSyncClient.containsLocalTranslations(combined.getBytes(),"{\"unrelated\":\"pending\"}".getBytes());
  patch.addProperty("server","different");
  assert OpSyncClient.mergeTranslations(remote,patch)==null;
  for (int i=0;i<135;i++) Files.writeString(copy.resolve("server_scripts/Test"+i+".java"),"class Test"+i+" {}");
  var search=new AgentTools(integrated);
  a.addProperty("keyword","unpublished");
  assert search.execute("search_files",a).contains("lang/en_us.json");
  assert integrated.read("server_scripts/Test134.java")!=null;
  System.out.println("PASS NPC lookup, restricted classes, search across 135 files and translations");
  System.out.println("PASS integrated snapshot and language merge");
  System.out.println("PASS sandbox, tools, manual, compilation, no execution, diagnostics, draft conflict, undo, quotas");
 }
}


