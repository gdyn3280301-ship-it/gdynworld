package com.gaodynasty.gdynworld.internal.pack;

import com.gaodynasty.gdynworld.internal.concurrent.FileWatch;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 脚本包：外置的脚本、着色器、素材、语言、蓝图和特效都按包放。
 * <ul>
 * <li>全局包在 {@code <游戏目录>/gdynworld/packs/}，所有世界都有；世界包在 {@code <存档>/gdynworld/packs/}，只在这个世界有，
 *     和全局包同 ID 时用世界里的。</li>
 * <li>一个包是一个带 {@code pack.json} 的文件夹，或一个 zip（根目录或唯一的顶层文件夹里有 {@code pack.json}），直接拖进去就行。
 *     zip 解到 {@code gdynworld/.pack_cache/} 里用，只读。</li>
 * <li>包里按种类分子目录：{@code server_scripts/ client_scripts/ shaders/ assets/ lang/ blueprints/ vfx/}；
 *     里面的东西 ID 都是 {@code 包ID:相对路径}。</li>
 * <li>依赖缺失、版本不对、成环的包整个不加载，原因在 {@link #problems()} 和 {@code /lordera packs}。</li>
 * <li>游戏里写文件（OP 上传、法杖存蓝图、下载素材）默认写进可写包 {@link #LOCAL}，没有就自动建。</li>
 * </ul>
 */
public final class Packs {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 包要求的脚本 API 版本（主.次）。0.x 时次版本变了就可能不兼容。 */
    public static final String API_VERSION = "0.3";
    public static final String LOCAL = "local";
    public static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_.-]{0,47}");
    private static final Set<String> RESERVED = Set.of("core", "minecraft", "gdynworld", "neoforge", "c", "server", "realms");

    /** 包里的子目录。 */
    public static final String SERVER_SCRIPTS = "server_scripts", CLIENT_SCRIPTS = "client_scripts", SHADERS = "shaders",
            ASSETS = "assets", LANG = "lang", BLUEPRINTS = "blueprints", VFX = "vfx",
            TESTS = "tests", NPCS = "npcs", SPAWNS = "spawns", STRUCTURES = "structures";

    public record Dep(String id, String range) {}

    public record Pack(String id, String version, String name, String side, Path root, boolean world, boolean zipped,
                       List<Dep> depends, List<Dep> optional, List<String> after,
                       @Nullable List<String> exports, List<String> permissions) {
        public Path dir(String kind) {
            return root.resolve(kind);
        }

        /** 客户端那一半（客户端脚本、着色器、素材）要不要发给客户端。 */
        public boolean client() {
            return !side.equals("server");
        }

        /**
         * 别的包能不能用这个包里的一样东西。{@code what} 是类的全名，或 {@code shaders/路径.glsl}。
         * 没写 {@code exports} 时全部开放；写了就只开放列出来的，末尾的 {@code *} 表示下面的全部。类名连它的内部类一起算。
         */
        public boolean exported(String what) {
            if (exports == null) return true;
            for (String e : exports) {
                if (e.endsWith("*") ? what.startsWith(e.substring(0, e.length() - 1)) : what.equals(e) || what.startsWith(e + "$")) return true;
            }
            return false;
        }
    }

    private static List<Pack> active = List.of();
    private static Map<String, Pack> byId = Map.of();
    private static Map<String, Set<String>> visible = Map.of();
    private static List<String> problems = List.of();
    private static long stamp = Long.MIN_VALUE;
    private static long lastScanMs;
    @Nullable private static Path worldRoot;
    @Nullable private static FileWatch globalWatch, worldWatch;
    private static long changes;

    private Packs() {}

    public static Path globalRoot() {
        if (com.gaodynasty.gdynworld.internal.testing.TestMode.PACKS != null) return com.gaodynasty.gdynworld.internal.testing.TestMode.PACKS;
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("packs");
    }

    private static Path cacheRoot() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve(".pack_cache");
    }

    /** 世界包目录（服务端开着时）。 */
    @Nullable
    public static synchronized Path worldRoot() {
        return worldRoot;
    }

    /** 服务端开服 / 关服时调：换世界包目录。 */
    public static synchronized void setWorld(@Nullable Path worldDir) {
        Path next = worldDir == null ? null : worldDir.resolve("gdynworld").resolve("packs").toAbsolutePath().normalize();
        if (java.util.Objects.equals(next, worldRoot)) return;
        worldRoot = next;
        if (worldWatch != null) worldWatch.close();
        worldWatch = next == null ? null : FileWatch.of("world packs", next);
        stamp = Long.MIN_VALUE;
        lastScanMs = 0L;
        changes++;
    }

    // ---- 查询 ----

    /** 按依赖排好序的有效包（被依赖的在前）。 */
    public static synchronized List<Pack> active() {
        refreshIfChanged();
        return active;
    }

    @Nullable
    public static synchronized Pack get(String id) {
        refreshIfChanged();
        return byId.get(id);
    }

    /** 这个命名空间是不是一个有效包（外置内容）。 */
    public static synchronized boolean has(String namespace) {
        refreshIfChanged();
        return byId.containsKey(namespace);
    }

    /** 这个包的代码能用到哪些包：自己、硬依赖和装了的可选依赖（传递）。 */
    public static synchronized Set<String> visibleFrom(String id) {
        refreshIfChanged();
        return visible.getOrDefault(id, Set.of(id));
    }

    /** 这个包能用到什么的规则，写成一串字：变了说明它的脚本要按新规则重查一遍。 */
    public static synchronized String rules(String id) {
        refreshIfChanged();
        StringBuilder out = new StringBuilder();
        for (String v : new java.util.TreeSet<>(visible.getOrDefault(id, Set.of(id)))) {
            Pack p = byId.get(v);
            out.append(v).append(v.equals(id) || p == null ? "" : String.valueOf(p.exports())).append(';');
        }
        return out.toString();
    }

    public static synchronized List<String> problems() {
        refreshIfChanged();
        return problems;
    }

    // Add-ons may ship the same formats as script packs (including GLB and streamed audio).
    // Keep these IDs distinct from vanilla resource locations. Discover each jar only once.
    private static final class Bundled {
        static final List<Root> ASSETS = discover();

        private static List<Root> discover() {
            List<Root> roots = new ArrayList<>();
            for (var file : ModList.get().getModFiles()) {
                if (file.getMods().isEmpty()) continue;
                Path dir = file.getFile().findResource("lordera_assets");
                if (Files.isDirectory(dir)) roots.add(new Root(file.getMods().get(0).getModId()+".builtin",dir));
            }
            return List.copyOf(roots);
        }
    }

    public static boolean bundled(String namespace) {
        return namespace.endsWith(".builtin") && Bundled.ASSETS.stream().anyMatch(r -> r.namespace().equals(namespace));
    }

    /** 有效包里所有这一种子目录（存在的），按包顺序。 */
    public static List<Root> roots(String kind, boolean clientSide) {
        List<Root> out = new ArrayList<>();
        if (ASSETS.equals(kind)) out.addAll(Bundled.ASSETS);
        for (Pack p : active()) {
            if (clientSide && !p.client()) continue;
            Path d = p.dir(kind);
            if (Files.isDirectory(d)) out.add(new Root(p.id(), d));
        }
        return out;
    }

    public record Root(String namespace, Path dir) {}

    /**
     * 一个文件属于哪个包、在包的这一种子目录里的相对路径（斜杠分隔）。不在任何有效包里返回 null。
     */
    @Nullable
    public static Located locate(Path file, String kind) {
        Path f = file.toAbsolutePath().normalize();
        for (Pack p : active()) {
            Path d = p.dir(kind).toAbsolutePath().normalize();
            if (f.startsWith(d)) return new Located(p.id(), d.relativize(f).toString().replace('\\', '/'));
        }
        return null;
    }

    public record Located(String pack, String path) {}

    /** 可写包的根目录（全局的 {@code packs/local/}），没有就建一个。 */
    public static Path writable() {
        Path root = globalRoot().resolve(LOCAL);
        Path manifest = root.resolve("pack.json");
        if (!Files.exists(manifest)) {
            try {
                Files.createDirectories(root);
                Files.writeString(manifest, """
                        {
                          "id": "local",
                          "version": "1.0.0",
                          "apiVersion": "%s",
                          "name": "Local"
                        }
                        """.formatted(API_VERSION), StandardCharsets.UTF_8);
                synchronized (Packs.class) {
                    stamp = Long.MIN_VALUE;
                    lastScanMs = 0L;
                }
            } catch (IOException e) {
                LOGGER.error("Could not create the local script pack", e);
            }
        }
        return root;
    }

    /** 可写包里这一种子目录。 */
    public static Path writable(String kind) {
        return writable().resolve(kind);
    }

    /** 测试进程没装、但把脚本带进来了的那个附属，当装了看。 */
    private static final String TEST_MOD = com.gaodynasty.gdynworld.internal.testing.TestMode.ON ? System.getProperty("lordera.extraScripts", "").split("=")[0] : "";

    /** 外置（脚本包）的命名空间：不是原版、不是装了的模组、不是内置的 core。两端都能用（客户端不知道服务端有哪些包）。 */
    public static boolean externalNamespace(String namespace) {
        return !namespace.equals("minecraft") && !namespace.equals("core") && !namespace.equals(TEST_MOD) && !ModList.get().isLoaded(namespace);
    }

    /** {@code 包ID:路径} 形式的外置引用。 */
    public static boolean externalRef(String ref) {
        int colon = ref.indexOf(':');
        return colon > 0 && externalNamespace(ref.substring(0, colon));
    }

    /** 外置引用在素材清单里的路径：{@code 包ID/路径}。 */
    public static String refKey(String ref) {
        return ref.replaceFirst(":", "/");
    }

    // ---- 文件变化 ----

    /** 包目录（全局或世界）里有文件变过就加一。 */
    public static synchronized long changes() {
        if (globalWatch == null) globalWatch = FileWatch.of("packs", globalRoot());
        if (globalWatch.changed() | (worldWatch != null && worldWatch.changed())) changes++;
        return changes;
    }

    /** 各子系统各拿一个：问过以后包目录又变了才返回 true。 */
    public static Watcher watcher() {
        return new Watcher();
    }

    public static final class Watcher {
        private long seen = -1;

        public boolean changed() {
            long c = changes();
            if (c == seen) return false;
            seen = c;
            return true;
        }
    }

    /**
     * 包目录下所有这一种文件的指纹（修改时间、大小、路径）：脚本、语言变了才重载。
     */
    public static long stamp(String kind, boolean clientSide, String... exts) {
        long h = 17;
        for (Root r : roots(kind, clientSide)) {
            h = h * 31 + r.namespace().hashCode();
            try (var walk = Files.walk(r.dir())) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    String s = p.toString();
                    for (String ext : exts) {
                        if (s.endsWith(ext)) {
                            h = h * 31 + Files.getLastModifiedTime(p).toMillis() + Files.size(p) * 7 + s.hashCode();
                            break;
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return h;
    }

    /** 跳过隐藏目录和工具输出目录。 */
    public static boolean ignored(Path root, Path file) {
        for (Path part : root.relativize(file)) {
            String s = part.toString();
            if (s.startsWith(".") || s.equals("out") || s.equals("build")) return true;
        }
        return false;
    }

    // ---- 发现与解析 ----

    /** 马上重新扫（命令、重载前调）。 */
    public static synchronized void refresh() {
        stamp = Long.MIN_VALUE;
        lastScanMs = 0L;
        refreshIfChanged();
    }

    private static void refreshIfChanged() {
        long nowMs = System.currentTimeMillis();
        if (stamp != Long.MIN_VALUE && nowMs - lastScanMs < 500L) return;
        lastScanMs = nowMs;
        long now = topStamp();
        if (now == stamp) return;
        stamp = now;
        resolve();
    }

    /** 只看两层目录的顶层和 pack.json / zip 的修改时间，便宜。 */
    private static long topStamp() {
        long h = 1 + (worldRoot == null ? 0 : worldRoot.hashCode());
        for (Path base : bases()) {
            if (!Files.isDirectory(base)) continue;
            try (var list = Files.list(base)) {
                for (Path p : (Iterable<Path>) list::iterator) {
                    Path m = Files.isDirectory(p) ? p.resolve("pack.json") : p;
                    if (Files.exists(m)) h = h * 31 + m.hashCode() + Files.getLastModifiedTime(m).toMillis() + Files.size(m);
                }
            } catch (IOException ignored) {
            }
            Path cfg = base.resolve("packs.json");
            try {
                if (Files.exists(cfg)) h = h * 31 + Files.getLastModifiedTime(cfg).toMillis();
            } catch (IOException ignored) {
            }
        }
        return h;
    }

    private static List<Path> bases() {
        List<Path> out = new ArrayList<>(2);
        out.add(globalRoot());
        if (worldRoot != null) out.add(worldRoot);
        return out;
    }

    private static void resolve() {
        List<String> bad = new ArrayList<>();
        Map<String, Pack> found = new TreeMap<>();
        Set<String> disabled = new HashSet<>();
        Set<String> modIds = new HashSet<>();
        try {
            ModList.get().getMods().forEach(m -> modIds.add(m.getModId()));
        } catch (RuntimeException ignored) {
        }
        for (Path base : bases()) {
            boolean world = base.equals(worldRoot);
            disabled.addAll(readDisabled(base));
            if (!Files.isDirectory(base)) continue;
            List<Path> entries = new ArrayList<>();
            try (var list = Files.list(base)) {
                list.sorted().forEach(entries::add);
            } catch (IOException e) {
                bad.add(base + ": " + e.getMessage());
            }
            for (Path p : entries) {
                String name = p.getFileName().toString();
                if (name.startsWith(".")) continue;
                Path root;
                boolean zipped = false;
                if (Files.isDirectory(p)) {
                    if (!Files.exists(p.resolve("pack.json"))) continue;
                    root = p;
                } else if (name.endsWith(".zip")) {
                    root = unzip(p, bad);
                    zipped = true;
                    if (root == null) continue;
                } else {
                    continue;
                }
                Pack pack = read(root, world, zipped, name, modIds, bad);
                if (pack == null) continue;
                Pack prev = found.get(pack.id());
                if (prev != null && prev.world() == world) {
                    bad.add(problem(pack.id(), "duplicate", name + " / " + prev.root().getFileName()));
                    continue;
                }
                found.put(pack.id(), pack);   // 世界目录后扫：同 ID 用世界的
            }
        }
        found.keySet().removeAll(disabled);
        // 依赖：缺的、版本不对的去掉，直到不再变
        boolean again = true;
        Map<String, String> why = new LinkedHashMap<>();
        while (again) {
            again = false;
            for (var it = found.values().iterator(); it.hasNext(); ) {
                Pack p = it.next();
                for (Dep d : p.depends()) {
                    Pack q = found.get(d.id());
                    String reason = q == null ? (disabled.contains(d.id()) ? "dependency disabled: " : "missing dependency: ") + d.id() + " " + d.range()
                            : !Semver.matches(q.version(), d.range()) ? "dependency " + d.id() + " is " + q.version() + ", needs " + d.range() : null;
                    if (reason != null) {
                        why.put(p.id(), reason);
                        it.remove();
                        again = true;
                        break;
                    }
                }
            }
        }
        for (Pack p : found.values()) {
            for (Dep d : p.optional()) {
                Pack q = found.get(d.id());
                if (q != null && !Semver.matches(q.version(), d.range())) {
                    bad.add(problem(p.id(), "optional", d.id() + " is " + q.version() + ", wants " + d.range() + " (ignored)"));
                }
            }
        }
        why.forEach((id, r) -> bad.add(problem(id, "not loaded", r)));
        // 排序：硬依赖、装了且版本对的可选依赖、after
        List<Pack> order = new ArrayList<>();
        Set<String> done = new HashSet<>();
        Set<String> cyclic = new LinkedHashSet<>();
        for (String id : new ArrayList<>(found.keySet())) visit(id, found, done, new LinkedHashSet<>(), order, cyclic);
        if (!cyclic.isEmpty()) {
            // 成环的和依赖它们的都不加载
            Set<String> drop = new HashSet<>(cyclic);
            boolean grew = true;
            while (grew) {
                grew = false;
                for (Pack p : order) {
                    if (!drop.contains(p.id()) && p.depends().stream().anyMatch(d -> drop.contains(d.id()))) grew |= drop.add(p.id());
                }
            }
            for (String id : drop) bad.add(problem(id, "not loaded", cyclic.contains(id) ? "dependency cycle: " + String.join(" -> ", cyclic) : "depends on a pack in a cycle"));
            order.removeIf(p -> drop.contains(p.id()));
        }
        Map<String, Pack> ids = new LinkedHashMap<>();
        order.forEach(p -> ids.put(p.id(), p));
        Map<String, Set<String>> vis = new HashMap<>();
        for (Pack p : order) {
            Set<String> v = new LinkedHashSet<>();
            v.add(p.id());
            for (Dep d : p.depends()) v.addAll(vis.getOrDefault(d.id(), Set.of(d.id())));
            for (Dep d : p.optional()) {
                Pack q = ids.get(d.id());
                if (q != null && Semver.matches(q.version(), d.range())) v.addAll(vis.getOrDefault(d.id(), Set.of(d.id())));
            }
            vis.put(p.id(), Set.copyOf(v));
        }
        active = List.copyOf(order);
        byId = Collections.unmodifiableMap(ids);
        visible = vis;
        problems = List.copyOf(bad);
        bad.forEach(b -> LOGGER.warn("Script pack: {}", b));
        LOGGER.info("Script packs: {}", order.stream().map(p -> p.id() + "@" + p.version() + (p.world() ? " (world)" : "")).toList());
    }

    private static void visit(String id, Map<String, Pack> all, Set<String> done, LinkedHashSet<String> path, List<Pack> order, Set<String> cyclic) {
        if (done.contains(id)) return;
        Pack p = all.get(id);
        if (p == null) return;
        if (!path.add(id)) {
            boolean in = false;
            for (String s : path) {
                if (s.equals(id)) in = true;
                if (in) cyclic.add(s);
            }
            return;
        }
        List<String> before = new ArrayList<>();
        p.depends().forEach(d -> before.add(d.id()));
        p.optional().forEach(d -> before.add(d.id()));
        before.addAll(p.after());
        for (String b : before) visit(b, all, done, path, order, cyclic);
        path.remove(id);
        if (done.add(id)) order.add(p);
    }

    private static String problem(String id, String kind, String detail) {
        return id + ": " + kind + " (" + detail + ")";
    }

    @Nullable
    private static Pack read(Path root, boolean world, boolean zipped, String file, Set<String> modIds, List<String> bad) {
        JsonObject o;
        try {
            o = JsonParser.parseString(Files.readString(root.resolve("pack.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            bad.add(problem(file, "bad pack.json", e.getMessage()));
            return null;
        }
        String id = str(o, "id");
        String version = str(o, "version");
        String api = str(o, "apiVersion");
        if (id == null || !ID.matcher(id).matches()) {
            bad.add(problem(file, "bad id", String.valueOf(id) + " (lowercase letters, digits, _ . -)"));
            return null;
        }
        if (RESERVED.contains(id) || modIds.contains(id) || bundled(id)) {
            bad.add(problem(id, "reserved id", "same as a mod or built-in namespace"));
            return null;
        }
        if (version == null || Semver.parse(version) == null) {
            bad.add(problem(id, "bad version", String.valueOf(version)));
            return null;
        }
        if (api == null || !api.equals(API_VERSION)) {
            bad.add(problem(id, "not loaded", "apiVersion " + api + ", this game provides " + API_VERSION));
            return null;
        }
        String side = str(o, "side");
        if (side == null) side = "both";
        if (!Set.of("both", "server", "client").contains(side)) {
            bad.add(problem(id, "bad side", side));
            return null;
        }
        String name = str(o, "name");
        try {
            for (String p : list(o, "permissions")) {
                if (!com.gaodynasty.gdynworld.internal.script.ScriptAudit.KNOWN.contains(p)) bad.add(problem(id, "unknown permission", p));
            }
            return new Pack(id, version, name == null ? id : name, side, root, world, zipped,
                    deps(o, "depends", id, bad), deps(o, "optionalDepends", id, bad), list(o, "after"),
                    o.has("exports") ? list(o, "exports") : null, list(o, "permissions"));
        } catch (RuntimeException e) {   // 该写列表的写成了别的
            bad.add(problem(id, "bad pack.json", e.getMessage()));
            return null;
        }
    }

    @Nullable
    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static List<Dep> deps(JsonObject o, String key, String id, List<String> bad) {
        if (!o.has(key)) return List.of();
        List<Dep> out = new ArrayList<>();
        for (var e : o.getAsJsonObject(key).entrySet()) {
            String range = e.getValue().getAsString();
            if (!Semver.validRange(range)) bad.add(problem(id, "bad version range", e.getKey() + " " + range));
            out.add(new Dep(e.getKey(), range));
        }
        return List.copyOf(out);
    }

    private static List<String> list(JsonObject o, String key) {
        if (!o.has(key)) return List.of();
        List<String> out = new ArrayList<>();
        JsonArray a = o.getAsJsonArray(key);
        a.forEach(x -> out.add(x.getAsString()));
        return List.copyOf(out);
    }

    private static Set<String> readDisabled(Path base) {
        Path cfg = base.resolve("packs.json");
        if (!Files.exists(cfg)) return Set.of();
        try {
            JsonObject o = JsonParser.parseString(Files.readString(cfg, StandardCharsets.UTF_8)).getAsJsonObject();
            return new HashSet<>(list(o, "disabled"));
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", cfg, e);
            return Set.of();
        }
    }

    /** 开 / 关一个包（记在全局或世界目录的 packs.json）。 */
    public static synchronized void setEnabled(String id, boolean enabled, boolean world) {
        Path base = world && worldRoot != null ? worldRoot : globalRoot();
        Set<String> d = new java.util.TreeSet<>(readDisabled(base));
        if (enabled) d.remove(id);
        else d.add(id);
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        d.forEach(a::add);
        o.add("disabled", a);
        try {
            Files.createDirectories(base);
            Files.writeString(base.resolve("packs.json"), o.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Could not write " + base.resolve("packs.json"), e);
        }
        stamp = Long.MIN_VALUE;
        lastScanMs = 0L;
        changes++;
    }

    // ---- 所有者：谁能改这个包（OP 什么都能改）。存在包所在目录（全局或世界）的 owners.json，不影响加载，改了不重载脚本 ----

    /** 能不能改这个包的文件：OP（二级）都能，其余只有登记为所有者的玩家。 */
    public static boolean mayEdit(net.minecraft.server.level.ServerPlayer player, String id) {
        return player.hasPermissions(2) || owners(id).contains(player.getUUID());
    }

    /** 这个包的所有者（全局和本世界两份 owners.json 合起来）。 */
    public static synchronized Set<java.util.UUID> owners(String id) {
        Set<java.util.UUID> out = new HashSet<>();
        for (Path base : bases()) {
            JsonObject o = readOwners(base);
            if (o.has(id) && o.get(id).isJsonArray()) {
                for (var e : o.getAsJsonArray(id)) {
                    try {
                        out.add(java.util.UUID.fromString(e.getAsString()));
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return out;
    }

    /** 这个玩家是哪些包的所有者。 */
    public static synchronized List<String> ownedBy(java.util.UUID who) {
        Set<String> out = new java.util.TreeSet<>();
        String w = who.toString();
        for (Path base : bases()) {
            for (var e : readOwners(base).entrySet()) {
                if (e.getValue().isJsonArray()) {
                    for (var x : e.getValue().getAsJsonArray()) if (x.getAsString().equals(w)) out.add(e.getKey());
                }
            }
        }
        return List.copyOf(out);
    }

    /** 加 / 去掉一个所有者，记在包所在的目录（世界包记在世界里）。 */
    public static synchronized void setOwner(String id, java.util.UUID who, boolean add) {
        Pack pack = get(id);
        boolean world = pack != null ? pack.world() : worldRoot != null && Files.isDirectory(worldRoot.resolve(id));
        Path base = world ? worldRoot : globalRoot();
        // 两份里都可能有（之前在别处登记过），去掉时两份都去
        for (Path b : add ? List.of(base) : bases()) {
            JsonObject o = readOwners(b);
            JsonArray a = o.has(id) && o.get(id).isJsonArray() ? o.getAsJsonArray(id) : new JsonArray();
            JsonArray next = new JsonArray();
            String w = who.toString();
            for (var x : a) if (!x.getAsString().equals(w)) next.add(x);
            if (add) next.add(w);
            if (next.isEmpty()) o.remove(id);
            else o.add(id, next);
            try {
                Files.createDirectories(b);
                Files.writeString(b.resolve("owners.json"), o.toString(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("Could not write " + b.resolve("owners.json"), e);
            }
        }
    }

    private static JsonObject readOwners(Path base) {
        Path f = base.resolve("owners.json");
        if (!Files.exists(f)) return new JsonObject();
        try {
            return JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", f, e);
            return new JsonObject();
        }
    }

    /** 新包的 ID 能不能用，能用返回 null，否则返回原因。 */
    @Nullable
    public static synchronized String checkNewId(String id, boolean world) {
        if (!ID.matcher(id).matches()) return "bad id (lowercase letters, digits, _ . -, at most 48)";
        if (RESERVED.contains(id) || ModList.get().isLoaded(id) || bundled(id)) return "reserved id";
        if (world && worldRoot == null) return "no world is open";
        Path base = world ? worldRoot : globalRoot();
        if (Files.exists(base.resolve(id)) || Files.exists(base.resolve(id + ".zip"))) return "already exists";
        return null;
    }

    /** 建一个空的文件夹包（全局或本世界），可选登记所有者。ID 先用 {@link #checkNewId} 查。 */
    public static synchronized void create(String id, String name, boolean world, @Nullable java.util.UUID owner) throws IOException {
        String bad = checkNewId(id, world);
        // 世界包会盖掉同名的全局包：不是 OP 的人不能借新建拿到别人的包
        if (bad == null && owner != null && (has(id) || checkNewId(id, !world) != null && worldRoot != null || !owners(id).isEmpty())) bad = "already exists";
        if (bad != null) throw new IOException(bad);
        Path root = (world ? worldRoot : globalRoot()).resolve(id);
        Files.createDirectories(root.resolve(SERVER_SCRIPTS));
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("version", "0.1.0");
        o.addProperty("apiVersion", API_VERSION);
        o.addProperty("name", name);
        Files.writeString(root.resolve("pack.json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
        stamp = Long.MIN_VALUE;
        if (owner != null) setOwner(id, owner, true);
    }

    /** 某个目录（全局或世界）里关掉的包。 */
    public static synchronized Set<String> disabled(boolean world) {
        Path base = world && worldRoot != null ? worldRoot : globalRoot();
        return readDisabled(base);
    }

    /** zip 解到缓存目录（按文件名、大小、修改时间区分，已经解过直接用），返回 pack.json 所在的目录。 */
    @Nullable
    private static Path unzip(Path zip, List<String> bad) {
        try {
            String key = zip.getFileName().toString().replaceAll("[^A-Za-z0-9_.-]", "_") + "-"
                    + Long.toHexString(Files.size(zip) * 31 + Files.getLastModifiedTime(zip).toMillis());
            Path dest = cacheRoot().resolve(key);
            if (!Files.exists(dest.resolve(".done"))) {
                Path tmp = cacheRoot().resolve(key + ".part");
                deleteTree(tmp);
                Files.createDirectories(tmp);
                try (ZipFile z = new ZipFile(zip.toFile())) {
                    var en = z.entries();
                    long total = 0;
                    while (en.hasMoreElements()) {
                        ZipEntry e = en.nextElement();
                        Path out = tmp.resolve(e.getName()).normalize();
                        if (!out.startsWith(tmp)) throw new IOException("entry outside the pack: " + e.getName());
                        if (e.isDirectory()) {
                            Files.createDirectories(out);
                            continue;
                        }
                        Files.createDirectories(out.getParent());
                        try (InputStream in = z.getInputStream(e)) {
                            total += Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                        }
                        if (total > 256L << 20) throw new IOException("pack is larger than 256 MiB unpacked");
                    }
                }
                Files.writeString(tmp.resolve(".done"), zip.toString());
                deleteTree(dest);
                Files.move(tmp, dest);
            }
            if (Files.exists(dest.resolve("pack.json"))) return dest;
            try (var list = Files.list(dest)) {
                List<Path> dirs = list.filter(Files::isDirectory).toList();
                if (dirs.size() == 1 && Files.exists(dirs.get(0).resolve("pack.json"))) return dirs.get(0);
            }
            bad.add(problem(zip.getFileName().toString(), "bad zip", "no pack.json at the top"));
        } catch (IOException e) {
            bad.add(problem(zip.getFileName().toString(), "bad zip", e.getMessage()));
        }
        return null;
    }

    private static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) return;
        try (var walk = Files.walk(p)) {
            for (Path x : walk.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(x);
        }
    }
}
