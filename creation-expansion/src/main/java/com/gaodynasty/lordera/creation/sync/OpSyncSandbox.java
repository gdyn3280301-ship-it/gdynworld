package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptValidation;
import com.google.gson.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;

/** One task, one immutable server identity. No filesystem path is returned to a model. */
public final class OpSyncSandbox {
    private static final Set<String> ROOTS = Set.of("server_scripts","client_scripts","assets","shaders");
    private static final Pattern RESERVED = Pattern.compile("(?i)(con|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³])(?:\\..*)?");
    private static final Object COMMIT = new Object();
    private final Path root;
    private final Map<String,String> original = new LinkedHashMap<>(), edits = new LinkedHashMap<>();

    private final Map<String,OpSyncFiles.FileMeta> integrated=new HashMap<>();
    private final Map<String,String> imported=new HashMap<>();
    private final Map<String,JsonObject> requested=new HashMap<>();


    public static String currentKey() {
        return OpSyncState.serverKey(net.minecraft.client.Minecraft.getInstance());
    }

    public static OpSyncSandbox open(String key) throws IOException {
        Path base = OpSyncFiles.gameRoot().resolve("op_sync");
        if (key == null || !OpSyncFiles.check(base,true)) throw new IOException();
        var box=new OpSyncSandbox(OpSyncState.workspace(base,key));
        if ("local".equals(key)) box.snapshotLocal(OpSyncFiles.gameRoot());
        return box;
    }

    // Only integrated games have a local authoritative script tree. Never mix multiplayer mirrors.
    private Path source;
    void snapshotLocal(Path base) throws IOException {
        source=base;
        for (var meta:OpSyncFiles.scan(base,k->switch(k.root()) {
            case SCRIPTS, CLIENT_SCRIPTS, LANG -> true;
            default -> false;
        }).values()) {
            String path=base.relativize(OpSyncFiles.file(base,meta.key())).toString().replace('\\','/');
            try { validateName(path,false); } catch (IOException invalid) { continue; }
            integrated.put(path,meta);
        }
    }

    private String sourceText(String file) throws IOException {
        var meta=integrated.get(file);
        String text=UTF_8.newDecoder().decode(ByteBuffer.wrap(OpSyncFiles.readMatching(source,meta))).toString();
        checkText(file,text);
        return text;
    }

    OpSyncSandbox(Path root) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        for (String dir : ROOTS) if (!OpSyncFiles.check(this.root.resolve(dir),true)) throw new IOException();
    }

    static void validateName(String name, boolean directory) throws IOException {
        String[] parts = name.split("/",-1);
        if (name.length() > 240 || !ROOTS.contains(parts[0])) throw new IOException();
        for (String p : parts) {
            if (!p.matches("[\\p{L}\\p{N}_$-][\\p{L}\\p{N}_.$-]*") || p.contains("..")
                    || RESERVED.matcher(p).matches() || p.endsWith(".")) throw new IOException();
        }
        if (!directory && !switch (parts[0]) {
            case "assets" -> name.matches(".+\\.(png|mcmeta|json|obj|mtl|glb|ogg)");
            case "shaders" -> name.matches(".+\\.(fsh|vsh|glsl|json)");
            case "server_scripts" -> parts.length > 2 && parts[1].equalsIgnoreCase("lang")
                    ? parts[1].equals("lang") && name.endsWith(".json") : name.endsWith(".java");
            default -> name.endsWith(".java");
        }) throw new IOException();
        if (!directory) {
            var top = switch(parts[0]) {
                case "assets" -> com.gaodynasty.gdynworld.api.script.ScriptImport.Root.ASSETS;
                case "shaders" -> com.gaodynasty.gdynworld.api.script.ScriptImport.Root.SHADERS;
                case "client_scripts" -> com.gaodynasty.gdynworld.api.script.ScriptImport.Root.CLIENT_SCRIPTS;
                default -> name.startsWith("server_scripts/lang/") ? com.gaodynasty.gdynworld.api.script.ScriptImport.Root.LANG
                        : com.gaodynasty.gdynworld.api.script.ScriptImport.Root.SCRIPTS;
            };
            try { new OpSyncFiles.Key(top,name.substring(top.name().equals("LANG") ? 20 : parts[0].length()+1)); }
            catch (IllegalArgumentException ex) { throw new IOException(); }
        }
    }

    private Path path(String name, boolean directory) throws IOException {
        validateName(name,directory);
        Path target = root.resolve(name).normalize();
        if (!target.startsWith(root)) throw new IOException();
        OpSyncFiles.check(target,directory);
        return target;
    }

    public Map<String,Long> list(String dir) throws IOException {
        var out = new TreeMap<String,Long>();
        for (String top : dir.isEmpty() ? ROOTS : Set.of(dir)) {
            Path folder = path(top,true);
            if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) continue;
            Files.walkFileTree(folder,new SimpleFileVisitor<>() {
                private String relative(Path p) { return root.relativize(p).toString().replace('\\','/'); }
                @Override public FileVisitResult preVisitDirectory(Path p, java.nio.file.attribute.BasicFileAttributes a) {
                    try { path(relative(p),true); } catch (IOException e) { return FileVisitResult.SKIP_SUBTREE; }
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path p, java.nio.file.attribute.BasicFileAttributes a) throws IOException {
                    if (out.size() >= 8192) throw new IOException();
                    if (a.isRegularFile()) {
                        try { path(relative(p),false); out.put(relative(p),a.size()); } catch (IOException ignored) {}
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        integrated.forEach((k,v)->{
            if (dir.isEmpty() || k.startsWith(dir+"/")) out.putIfAbsent(k,(long)v.sizeBytes());
        });
        edits.forEach((k,v) -> { if (v==null) out.remove(k); else if (dir.isEmpty() || k.startsWith(dir+"/")) out.put(k,(long)v.getBytes(UTF_8).length); });
        return out;
    }

    static void checkText(String file, String text) throws IOException {
        if (text.startsWith("\ufeff") || text.indexOf(0) >= 0 || !UTF_8.newEncoder().canEncode(text)
                || text.getBytes(UTF_8).length > 524288 || file.startsWith("shaders/") && text.length() > 65536)
            throw new IOException();
    }

    private String disk(String file) throws IOException {
        if (file.endsWith(".png") || file.endsWith(".glb") || file.endsWith(".ogg") || file.endsWith(".wav")) throw new IOException();
        byte[] bytes = OpSyncFiles.read(path(file,false),524288);
        if (bytes == null) return null;
        String s = UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        checkText(file,s);
        return s;
    }

    // A search must not consume the bounded cache of files explicitly opened for editing.
    public String searchText(String file) throws IOException {
        if (original.containsKey(file)) return read(file);
        String local=disk(file);
        return local==null && integrated.containsKey(file) ? sourceText(file) : local;
    }

    public String read(String file) throws IOException {
        if (edits.containsKey(file)) return edits.get(file);
        if (!original.containsKey(file)) {
            if (original.size() >= 128) throw new IOException("open_limit");
            String local=disk(file);
            if (local==null && integrated.containsKey(file)) imported.put(file,sourceText(file));
            original.put(file,local);
        }
        return imported.getOrDefault(file,original.get(file));
    }

    public void write(String file, String text) throws IOException {
        if (file.endsWith(".glb")) throw new IOException("binary");
        if (file.startsWith("server_scripts/lang/")) throw new IOException("use_lang");
        if (file.endsWith(".java")) {
            if (text.isBlank()) throw new IOException("empty_script");
            var match = Pattern.compile("\\bpublic\\s+(?:(?:final|abstract|sealed)\\s+)*class\\s+([\\p{L}\\p{N}_$]+)").matcher(text);
            if (match.find() && !file.endsWith("/"+match.group(1)+".java")) throw new IOException("class_mismatch");
        }
        stage(file,text);
    }

    public void deleteScript(String file) throws IOException {
        validateName(file,false);
        if (!file.endsWith(".java") || read(file)==null || edits.size()>=24 && !edits.containsKey(file))
            throw new IOException();
        if (before(file)==null) edits.remove(file);
        else edits.put(file,null);
    }

    private void stage(String file,String text) throws IOException {
        checkText(file,text);
        if (file.endsWith(".json") || file.endsWith(".mcmeta")) JsonParser.parseString(text).getAsJsonObject();
        read(file);
        if (edits.size() >= 24 && !edits.containsKey(file)) throw new IOException();
        for (String other : edits.keySet()) if (!other.equals(file) && other.equalsIgnoreCase(file)) throw new IOException();
        if (Objects.equals(before(file),text)) edits.remove(file);
        else edits.put(file,text);
    }

    public void language(String locale, JsonObject entries) throws IOException {
        if (!locale.matches("[a-z]{2,3}_[a-z]{2,4}")) throw new IOException("wrong_locale");
        String file = "server_scripts/lang/"+locale+".json";
        String old = read(file);
        var merged = old == null ? new JsonObject() : JsonParser.parseString(old).getAsJsonObject();
        if (integrated.containsKey(file)) {
            var live=JsonParser.parseString(sourceText(file)).getAsJsonObject();
            for (var e:live.entrySet()) if (!merged.has(e.getKey())) merged.add(e.getKey(),e.getValue());
            for (var e:entries.entrySet()) if (live.has(e.getKey()) && !live.get(e.getKey()).equals(e.getValue()))
                throw new IOException("translation_conflict");
        }
        for (var e : entries.entrySet()) {
            if (!e.getValue().getAsJsonPrimitive().isString() || merged.has(e.getKey())
                    && !merged.get(e.getKey()).equals(e.getValue())) throw new IOException("translation_conflict");
            merged.add(e.getKey(),e.getValue());
        }
        stage(file,new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(merged)+"\n");
        var keys=requested.computeIfAbsent(file,k->new JsonObject());
        entries.entrySet().forEach(e->keys.add(e.getKey(),e.getValue()));
    }

    Map<String,JsonObject> additions() {
        var result=new HashMap<String,JsonObject>();
        for (String file:changes()) if (file.startsWith("server_scripts/lang/")) {
            result.put(file,requested.get(file).deepCopy());
        }
        return result;
    }

    public List<ScriptValidation.Diagnostic> validate(String file) throws IOException {
        if (!file.endsWith(".java") || read(file)==null && !edits.containsKey(file)) throw new IOException();
        String top = file.split("/")[0];
        var sources = new TreeMap<String,String>();
        long total = 0;
        for (String key : list(top).keySet()) if (key.endsWith(".java")) {
            String text = edits.containsKey(key) ? edits.get(key) : disk(key);
            if (text==null && integrated.containsKey(key)) text=sourceText(key);
            if (text == null || (total += text.length()) > 8_000_000 || sources.size() >= 1024) throw new IOException();
            sources.put(key,text);
        }
        if (!top.equals("server_scripts")) return ScriptValidation.validate(ScriptValidation.Side.CLIENT,sources).diagnostics();
        var strict=ScriptValidation.validate(ScriptValidation.Side.SERVER,sources).diagnostics();
        if (source==null || strict.isEmpty()) return strict;
        // Integrated games can already run client-only screens in existing scripts. Never relax
        // the dedicated-server check for the requested file, drafts or mirror-only code.
        for (var d:strict) {
            String path=d.path();
            if (file.equals(path) || edits.containsKey(path) || !integrated.containsKey(path)
                    || !sourceText(path).equals(sources.get(path))) return strict;
        }
        var runtime=ScriptValidation.validate(ScriptValidation.Side.CLIENT,sources).diagnostics();
        if (!runtime.isEmpty()) return runtime;
        var baseline=new TreeMap<>(sources);
        for (String path:edits.keySet()) if (path.startsWith(top+"/") && path.endsWith(".java")) {
            // Keep the same compilation-unit order. ECJ attributes an indirect
            // dependency error to whichever referencing unit it visits first.
            if (before(path)==null) baseline.put(path,"");
            else baseline.put(path,before(path));
        }
        var existing=new ArrayList<>(ScriptValidation.validate(ScriptValidation.Side.SERVER,baseline).diagnostics());
        return strict.stream().filter(d->!existing.remove(d)).toList();
    }

    public record Receipt(boolean ok,int revision,String code,List<String> errors) {}
    public void pushTask(java.util.concurrent.CompletableFuture<Receipt> ack) {
        var player=net.minecraft.client.Minecraft.getInstance().player;
        if (player==null || !player.hasPermissions(2) || edits.isEmpty()) {
            ack.complete(new Receipt(false,0,"denied",List.of()));
            return;
        }
        if (OpSyncClient.start(OpSyncClient.Action.PUSH,false,edits.containsValue(null),"",0,task(ack))!=1)
            ack.complete(new Receipt(false,0,"not_started",List.of()));
    }

    OpSyncClient.Task task(java.util.concurrent.CompletableFuture<Receipt> ack) {
        var hashes=new HashMap<String,String>();
        edits.forEach((path,text)->hashes.put(path,text==null?"-":OpSyncFiles.hash(text.getBytes(UTF_8))));
        var bases=new HashMap<String,String>();
        imported.keySet().forEach(path->bases.put(path,integrated.get(path).sha256()));
        edits.forEach((path,text)->{
            if (text==null && integrated.containsKey(path))
                bases.put(path,OpSyncFiles.hash(before(path).getBytes(UTF_8)));
        });
        return new OpSyncClient.Task(Map.copyOf(hashes),Map.copyOf(bases),additions(),ack);
    }

    public boolean unchanged(String path) throws IOException {
        return edits.containsKey(path) && Objects.equals(edits.get(path),disk(path));
    }

    public static void confirmedSync(String action,String path) {
        var mc=net.minecraft.client.Minecraft.getInstance();
        if (mc.player==null || !mc.player.hasPermissions(2)) return;
        if (action.equals("status")) {
            OpSyncClient.start(OpSyncClient.Action.STATUS,false,false,"",0);
            return;
        }
        try { validateName(path,false); } catch (IOException e) { return; }
        switch (action) {
            case "pull" -> OpSyncClient.start(OpSyncClient.Action.PULL,false,false,path,0);
            case "push" -> OpSyncClient.start(OpSyncClient.Action.PUSH,false,false,path,0);
        }
    }

    public Set<String> changes() { return Set.copyOf(edits.keySet()); }
    public String before(String file) { return imported.getOrDefault(file,original.get(file)); }
    public String after(String file) { return edits.get(file); }

    public void commit(boolean undo) throws IOException {
        synchronized (COMMIT) {
            var from = undo ? edits : original;
            var to = undo ? original : edits;
            for (String file : edits.keySet()) if (!Objects.equals(disk(file),from.get(file))) throw new IOException();
            var done = new ArrayList<String>();
            try {
                for (String file : edits.keySet()) {
                    if (!Objects.equals(disk(file),from.get(file))) throw new IOException();
                    save(file,to.get(file));
                    done.add(file);
                }
            } catch (IOException failure) {
                for (String file : done.reversed()) try {
                    if (Objects.equals(disk(file),to.get(file))) save(file,from.get(file));
                } catch (IOException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        }
    }

    private void save(String file,String text) throws IOException {
        OpSyncFiles.write(path(file,false),text == null ? null : text.getBytes(UTF_8));
    }
}
