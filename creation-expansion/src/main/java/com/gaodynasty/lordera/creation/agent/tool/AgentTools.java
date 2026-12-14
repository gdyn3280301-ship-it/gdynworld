package com.gaodynasty.lordera.creation.agent.tool;

import com.gaodynasty.lordera.creation.sync.OpSyncSandbox;
import com.google.gson.*;
import com.gaodynasty.lordera.creation.api.agent.AgentRegistry;
import java.io.*;
import java.util.*;
import java.util.stream.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class AgentTools {
    private final OpSyncSandbox box;
    private boolean researched;
    private final Map<String,String> errors = new HashMap<>();
    private final Map<String,Integer> streak = new HashMap<>();
    private final Map<String,String> lastSource=new HashMap<>();
    public String diagnostic="";
    public boolean blocked;
    public AgentTools(OpSyncSandbox box) { this.box = box; }
    public static JsonArray schema() {
        var tools = new JsonArray();
        add(tools,"ask_user","Ask one essential design question with 2-4 choices. Wait for the player.","question","options","allowMultiple?","allowCustom?");
        add(tools,"delete_file","Delete one existing .java script only on explicit user request. Requires OP and a confirmation card.","relativePath");
        add(tools,"list_files","List workspace files, empty dir for all","dir");
        add(tools,"read_file","Read numbered lines","relativePath","startLine?","endLine?");
        add(tools,"search_files","Find text in scripts and server_scripts/lang translations","keyword");
        add(tools,"search_api_docs","Search bundled script manual before editing","keyword");
        add(tools,"inspect_class","Public API signatures. Script API short name, GdynNpc or fully qualified class","className");
        add(tools,"write_file","Stage full UTF-8 file and compile Java","relativePath","content");
        add(tools,"patch_file","Stage unique replacement and compile Java","relativePath","oldText","newText");
        add(tools,"upsert_lang","Merge new translations without replacing existing keys","locale","entries");
        add(tools,"validate_script","Check Java with its workspace dependencies","relativePath");
        AgentRegistry.tools().forEach((name,tool)->{
            try {
                var descriptor=new JsonObject();
                descriptor.addProperty("type","function");
                var fn=new JsonObject();
                fn.addProperty("name",name);
                fn.addProperty("description",tool.description());
                fn.add("parameters",tool.parametersSchema().deepCopy());
                descriptor.add("function",fn);
                tools.add(descriptor);
            } catch (RuntimeException | LinkageError ignored) {}
        });
        return tools;
    }

    private static void add(JsonArray tools,String name,String desc,String... fields) {
        var tool = new JsonObject();
        var fn = new JsonObject();
        var params = new JsonObject();
        var props = new JsonObject();
        var required = new JsonArray();
        for (String field : fields) {
            var prop = new JsonObject();
            String key = field.replace("?","");
            prop.addProperty("type",field.endsWith("?") ? "integer" : key.equals("entries") ? "object" : "string");
            if (key.equals("options")) {
                prop.addProperty("type","array");
                prop.addProperty("minItems",2);
                prop.addProperty("maxItems",4);
                var items=new JsonObject();
                items.addProperty("type","string");
                prop.add("items",items);
            } else if (key.startsWith("allow")) prop.addProperty("type","boolean");
            props.add(key,prop);
            if (!field.endsWith("?")) required.add(key);
        }
        params.addProperty("type","object");
        params.add("properties",props);
        params.add("required",required);
        params.addProperty("additionalProperties",false);
        fn.addProperty("name",name);
        fn.addProperty("description",desc);
        fn.add("parameters",params);
        tool.addProperty("type","function");
        tool.add("function",fn);
        tools.add(tool);
    }

    public String execute(String name,JsonObject args) {
        try {
            String path = args.has("relativePath") ? args.get("relativePath").getAsString() : "";
            String result = switch (name) {
                case "list_files" -> {
                    String dir=args.has("dir") ? args.get("dir").getAsString().strip() : "";
                    if (dir.equals(".")) dir="";
                    if (dir.length()>1 && dir.endsWith("/")) dir=dir.substring(0,dir.length()-1);
                    var files=box.list(dir);
                    yield files.isEmpty() ? "EMPTY: no matching files in this server mirror. Start from search_api_docs. New files go under server_scripts/friends/<author>/ or client_scripts/friends/<author>/." : new Gson().toJson(files);
                }
                case "read_file" -> {
                    String text = box.read(path);
                    if (text==null) yield "NOT_FOUND";
                    int start = args.has("startLine") ? Math.max(1,args.get("startLine").getAsInt()) : 1;
                    int end = args.has("endLine") ? args.get("endLine").getAsInt() : Integer.MAX_VALUE;
                    yield lines(text,start,end);
                }
                case "search_files" -> {
                    String q = args.get("keyword").getAsString();
                    var matches = new StringBuilder();
                    for (String file : box.list("").keySet()) {
                        if (!file.endsWith(".java") && !file.startsWith("server_scripts/lang/")) continue;
                        String text=box.searchText(file);
                        if (text==null) continue;
                        String[] lines = text.split("\\R");
                        for (int i=0;i<lines.length && matches.length()<6500;i++)
                            if (lines[i].contains(q)) matches.append(file).append(':').append(i+1).append(' ').append(lines[i]).append('\n');
                        if (matches.length()>=6500) break;
                    }
                    yield matches.isEmpty()?"NO_FILE_MATCH":matches.toString();
                }
                case "search_api_docs" -> {
                    String q = args.get("keyword").getAsString().strip().toLowerCase(Locale.ROOT);
                    String docs = manual();
                    int index = docs.toLowerCase(Locale.ROOT).indexOf(q);
                    if (index<0 && !q.isBlank()) {
                        for (String term:q.split("[\\s,，/]+")) {
                            if (term.length()<2) continue;
                            index=docs.toLowerCase(Locale.ROOT).indexOf(term);
                            if (index>=0) break;
                        }
                    }
                    if (index<0 || q.isBlank()) yield "NO_MATCH: try RuleScript, BlockScript, ItemScript, NpcScript or ClientScript. Use inspect_class for signatures.";
                    researched = true;
                    int from = Math.max(0,Math.max(index-1400,docs.lastIndexOf("\n## ",index)));
                    yield docs.substring(from,Math.min(docs.length(),from+7400));
                }
                case "inspect_class" -> inspect(args.get("className").getAsString());
                case "write_file","patch_file" -> {
                    if (!researched) yield "Search API docs first";
                    if (name.equals("write_file")) box.write(path,args.get("content").getAsString());
                    else {
                        String text = box.read(path), old = args.get("oldText").getAsString();
                        if (text==null || old.isEmpty() || text.indexOf(old)<0 || text.indexOf(old)!=text.lastIndexOf(old))
                            yield "Expected a unique match; re-read file";
                        box.write(path,text.replace(old,args.get("newText").getAsString()));
                    }
                    yield path.endsWith(".java") ? check(path) : "STAGED";
                }
                case "upsert_lang" -> {
                    box.language(args.get("locale").getAsString(),args.getAsJsonObject("entries"));
                    yield "STAGED";
                }
                case "validate_script" -> check(path);
                default -> {
                    var extra=AgentRegistry.tools().get(name);
                    yield extra==null ? "UNKNOWN_TOOL" : extra.execute(args.deepCopy());
                }
            };
            return result.length()>7600 ? result.substring(0,7600)+" [truncated]" : result;
        } catch (ClassNotFoundException e) { return "CLASS_NOT_FOUND: try BlockScript, RuleScript or client.ClientScript with full package"; }
        catch (LinkageError e) { return "Rejected: class dependency unavailable"; }
        catch (IOException e) {
            String reason=String.valueOf(e.getMessage());
            if (Set.of("translation_conflict","use_lang","wrong_locale","class_mismatch","open_limit").contains(reason))
                return "Rejected: "+reason;
            return switch (name) {
                case "list_files","read_file","search_files" -> "Rejected: invalid or inaccessible mirror path. Use server_scripts/, client_scripts/, shaders/ or assets/. No top-level friends/.";
                case "validate_script" -> "Rejected: cannot validate this Java path in the current mirror";
                default -> "Rejected: check workspace path, allowed extension, size and file format";
            };
        } catch (Exception e) { return "Rejected: bad_arguments. Check tool arguments and required fields"; }
    }

    private static String manual() {
        {
            var docs=new StringBuilder("""
                    ## ServerScript 服务端入口
                    No universal ServerScript class. Choose RuleScript for world rules, PlayerScript for players,
                    BlockScript for custom blocks, ItemScript for items. Package com.gaodynasty.gdynworld.api.script.
                    Empty mirrors are valid. Create files in server_scripts/friends/<author>/.
                    ## BlockScript 自定义方块 light 光照 tick 昼夜
                    import com.gaodynasty.gdynworld.api.script.BlockScript;
                    import com.gaodynasty.gdynworld.api.script.ScriptBlock;
                    public class Lamp extends BlockScript {
                        @Override public String id() { return "example:lamp"; }
                        @Override public void configure(ScriptBlock def) { def.light(15); }
                    }
                    light(int) sets constant emission, not a per-position switch. For periodic logic override
                    public int tickInterval() and public void onTick(BlockState state, ServerLevel level, BlockPos pos, CompoundTag data).
                    Inspect BlockScript and ScriptBlock for full types. ServerLevel.isDay() checks daytime.
                    ## GUI UI 界面 面板 菜单 容器 格子 单格 背包 物品槽 兑换 MenuProvider
                    BlockScript.onUse can initiate interactions. Inspect RuleScript.view/viewAction for server validation,
                    ClientUi.panel and ClientViews.act for custom panels, ClientScript for rendering and input.
                    A panel does not implement inventory transfer. For real slots inspect net.minecraft.server.level.ServerPlayer,
                    net.minecraft.world.MenuProvider, net.minecraft.world.inventory.AbstractContainerMenu and Slot.
                    Validate ownership, range, item counts and all changes on the server. Verify client registration and
                    networking availability before claiming a custom container works. Search the workspace for examples.
                    ## NpcScript (server_scripts/Helper.java)
                    import com.gaodynasty.gdynworld.api.script.NpcScript;
                    public class Helper extends NpcScript {}
                    ## ItemScript (server_scripts/Lantern.java)
                    import com.gaodynasty.gdynworld.api.script.ItemScript;
                    public class Lantern extends ItemScript {
                        @Override public String id() { return "example:lantern"; }
                    }
                    ## ClientScript (client_scripts/Overlay.java)
                    import com.gaodynasty.gdynworld.api.script.client.ClientScript;
                    public class Overlay extends ClientScript {}
                    """);
            // Look up the manual in the owning mod, not the addon's module.
            try (var in=com.gaodynasty.gdynworld.api.script.ScriptValidation.class.getResourceAsStream("/gdynworld_scripts/README.md")) {
                if (in!=null) docs.append(new String(in.readNBytes(2_000_000),UTF_8));
                else docs.append("\nFull manual unavailable. Use inspect_class for exact signatures.\n");
            } catch (IOException ignored) { docs.append("\nManual read failed. Use inspect_class.\n"); }
            for (var loc:AgentRegistry.docs()) {
                if (docs.length()>3_000_000) break;
                try (var doc=AgentTools.class.getResourceAsStream("/assets/"+loc.getNamespace()+"/"+loc.getPath())) {
                    if (doc!=null) docs.append("\n## ").append(loc).append("\n").append(new String(doc.readNBytes(256000),UTF_8));
                } catch (IOException ignored) {}
            }
            return docs.toString();
        }
    }

    private static String lines(String text,int start,int end) {
        var data = text.split("\\R",-1);
        var out = new StringBuilder();
        for (int i=start-1;i<Math.min(end,data.length) && out.length()<7600;i++)
            out.append(i+1).append(" | ").append(data[i]).append('\n');
        return out.toString();
    }

    private static String inspect(String id) throws Exception {
        id=id.strip();
        String npc="com.gaodynasty.gdynworld.internal.npc.GdynNpc";
        if (id.equals("GdynNpc")) id=npc;
        if (id.matches("[A-Za-z_][A-Za-z0-9_$]*")) {
            String base="com.gaodynasty.gdynworld.api.script.";
            try { return inspect(base+id); }
            catch (ClassNotFoundException missing) { return inspect(base+"client."+id); }
        }
        if (!(id.equals(npc) || id.startsWith("com.gaodynasty.gdynworld.api.") || id.startsWith("net.minecraft.") || AgentRegistry.allows(id))
                || !id.matches("[a-zA-Z0-9_.$]+")) return "Rejected: API_SCOPE. Only script API, GdynNpc, net.minecraft and registered packages are allowed.";
        var cls = Class.forName(id,false,AgentTools.class.getClassLoader());
        return cls.getName()+"\n"+Stream.concat(Arrays.stream(cls.getMethods()),Arrays.stream(cls.getFields()))
                .filter(m -> m.getDeclaringClass()!=Object.class)
                .sorted(Comparator.comparing((java.lang.reflect.Member m)->m.getDeclaringClass()!=cls)
                        .thenComparing(Object::toString)).map(Object::toString).collect(Collectors.joining("\n"));
    }

    public String check(String path) throws IOException {
        var diagnostics = box.validate(path);
        if (diagnostics.isEmpty()) {
            String side=path.split("/")[0];
            errors.remove(side);
            streak.remove(side);
            lastSource.remove(side);
            diagnostic="";
            blocked=false;
            return "COMPILE_OK";
        }
        var first = diagnostics.getFirst();
        String key = first.path()+first.message();
        String side=path.split("/")[0];
        String source=first.path().startsWith(side+"/") ? box.read(first.path()) : null;
        if (!key.equals(errors.put(side,key))) streak.put(side,1);
        else if (source!=null && !Objects.equals(source,lastSource.get(side)))
            streak.merge(side,1,Integer::sum);
        lastSource.put(side,source);
        blocked=streak.get(side)>=3;
        diagnostic=first.path()+":"+first.line()+":"+first.column()+" "+first.message();
        var out = new StringBuilder();
        for (var d : diagnostics) {
            out.append(d.path()).append(':').append(d.line()).append(':').append(d.column()).append(' ').append(d.message()).append('\n');
            if (d==first && source!=null) out.append(lines(source,Math.max(1,d.line()-3),d.line()+3));
            if (out.length()>6400) break;
        }
        return out.toString();
    }
}
