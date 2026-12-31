package com.gaodynasty.gdynworld.internal.script;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import org.objectweb.asm.ClassReader;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Stream;

/** Whole-library cache after source rewriting and coroutine lowering. No Class, loader,
 * instances, permissions or diagnostics are persisted. Incremental builds bypass it. */
final class ScriptBytecode {
    private static final int FORMAT = 3, MAX = 128 << 20;
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static volatile byte[] environment;

    private static void add(MessageDigest hash, String part) {
        byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
        for (int n=24; n>=0; n-=8) hash.update((byte)(bytes.length >>> n));
        hash.update(bytes);
    }

    private static synchronized byte[] environment() throws Exception {
        if (environment != null) return environment;
        var hash = MessageDigest.getInstance("SHA-256");
        add(hash, Runtime.version().toString());
        add(hash, System.getProperty("java.class.path",""));
        for (var mod : ModList.get().getModFiles()) {
            for (var info : mod.getMods()) {
                add(hash, info.getModId());
                add(hash, info.getVersion().toString());
            }
            Path file = mod.getFile().getFilePath();
            add(hash, file.toString());
            if (Files.isRegularFile(file)) {
                add(hash, Files.size(file)+"/"+Files.getLastModifiedTime(file));
            } else if (Files.isDirectory(file)) {
                // Exploded development mods often retain their version across recompiles.
                try (Stream<Path> tree = Files.walk(file)) {
                    for (Path c : tree.filter(x -> x.toString().endsWith(".class")).sorted().toList()) {
                        add(hash,file.relativize(c).toString());
                        add(hash, Files.size(c)+"/"+Files.getLastModifiedTime(c));
                    }
                }
            }
        }
        for (Class<?> type : List.of(ScriptCompiler.class, ScriptBytecode.class,
                com.gaodynasty.gdynworld.internal.co.CoTransform.class, org.eclipse.jdt.internal.compiler.Compiler.class)) {
            try (var in = type.getResourceAsStream(type.getSimpleName()+".class")) {
                if (in == null) throw new IOException("No compiler fingerprint");
                hash.update(in.readAllBytes());
            }
        }
        return environment = hash.digest();
    }

    static ScriptCompiler.Result compile(List<ScriptCompiler.Unit> units, ClassLoader parent, boolean server) {
        if (Boolean.getBoolean("lordera.noScriptCache")) return ScriptCompiler.compile(units, Map.of(), parent, server);
        Path dir = null;
        byte[] key = null;
        long start = System.nanoTime();
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            hash.update(environment());
            hash.update((byte)FORMAT);
            hash.update((byte)(server ? 1 : 0));
            for (var unit : units.stream().sorted(Comparator.comparing(ScriptCompiler.Unit::id)).toList()) {
                add(hash,unit.id()); add(hash,unit.fileName()); add(hash,unit.text());
            }
            key = hash.digest();
            dir = FMLPaths.GAMEDIR.get().resolve(".lordera-cache").resolve(server ? "server" : "client");
            Path path = dir.resolve(HexFormat.of().formatHex(key)+".bin");
            if (Files.isRegularFile(path)) {
                var result = load(path,key,units);
                LOG.info("Script bytecode hit ({}): {} units, {} ms",server?"server":"client",units.size(),(System.nanoTime()-start)/1_000_000);
                return result;
            }
        } catch (Exception | LinkageError e) {
            LOG.warn("Script cache unavailable, recompiling: {}", e.toString());
        }
        var result = ScriptCompiler.compile(units, Map.of(), parent, server);
        if (key != null && dir != null && result.problems().isEmpty() && !result.classes().isEmpty()) {
            try { store(dir,key,result); }
            catch (Exception e) { LOG.warn("Cannot write script cache: {}", e.toString()); }
        }
        return result;
    }

    private static ScriptCompiler.Result load(Path path, byte[] key, List<ScriptCompiler.Unit> units) throws Exception {
        long size = Files.size(path);
        if (size < 68 || size > MAX) throw new IOException("Invalid cache length");
        var ids = new HashSet<String>();
        for (var u : units) ids.add(u.id());
        var classes = new HashMap<String,Map<String,byte[]>>();
        var hash = MessageDigest.getInstance("SHA-256");
        try (var stream = new java.security.DigestInputStream(new BufferedInputStream(Files.newInputStream(path),65536),hash);
             var in = new DataInputStream(stream)) {
            if (!Arrays.equals(key,in.readNBytes(32))) throw new IOException("Key mismatch");
            int count = in.readInt();
            if (count < 1 || count > ids.size()) throw new IOException("Invalid unit count");
            long remaining = size;
            for (int i=0;i<count;i++) {
                String id = in.readUTF();
                if (!ids.remove(id)) throw new IOException("Unexpected unit");
                int n = in.readInt();
                if (n < 0 || n > 65535) throw new IOException("Invalid class count");
                var map = new HashMap<String,byte[]>();
                classes.put(id,map);
                for (int j=0;j<n;j++) {
                    String type = in.readUTF();
                    int len = in.readInt();
                    if (len < 10 || len > (16<<20) || (remaining-=len)<0) throw new IOException("Invalid bytecode length");
                    byte[] bytes = new byte[len];
                    in.readFully(bytes);
                    if (!new ClassReader(bytes).getClassName().replace('/','.').equals(type) || map.put(type,bytes)!=null)
                        throw new IOException("Invalid class entry");
                }
            }
            stream.on(false);
            if (!Arrays.equals(hash.digest(),in.readNBytes(32)) || in.read()!=-1) throw new IOException("Checksum mismatch");
        }
        return new ScriptCompiler.Result(classes,Map.of());
    }

    private static void store(Path dir, byte[] key, ScriptCompiler.Result result) throws Exception {
        Files.createDirectories(dir);
        Path path = dir.resolve(HexFormat.of().formatHex(key)+".bin");
        Path tmp = Files.createTempFile(dir,"build-", ".tmp");
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            try (var stream = new java.security.DigestOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp),65536),hash);
                 var out = new DataOutputStream(stream)) {
                out.write(key);
                out.writeInt(result.classes().size());
                for (var unit : result.classes().entrySet()) {
                    out.writeUTF(unit.getKey());
                    out.writeInt(unit.getValue().size());
                    for (var c : unit.getValue().entrySet()) {
                        out.writeUTF(c.getKey());
                        out.writeInt(c.getValue().length);
                        out.write(c.getValue());
                    }
                    if (out.size()>MAX-32) return;
                }
                stream.on(false);
                out.write(hash.digest());
            }
            try {
                Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException | java.nio.file.FileAlreadyExistsException unsupported) {
                Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);
            }
            try (var files = Files.list(dir)) {
                var old = files.filter(x -> x.getFileName().toString().matches("[0-9a-f]{64}[.]bin"))
                        .sorted(Comparator.comparingLong((Path x) -> x.toFile().lastModified()).reversed()).skip(3).toList();
                for (Path x : old) if (!x.equals(path)) Files.deleteIfExists(x);
            }
        } finally { Files.deleteIfExists(tmp); }
    }
}
