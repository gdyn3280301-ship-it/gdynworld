package com.gaodynasty.gdynworld.internal.pack;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * {@code /lordera packs diff [包ID]}：对比本机全局包目录与服务端当前活跃包的差异。
 * 服务端在后台扫描后发一份摘要快照给请求玩家，客户端在后台扫描本机包目录并把差异打印到聊天栏。
 */
public final class PackDiff {
    private static final int MAX_PACKS = 256;
    private static final int MAX_FILES = 4096;
    private static final int MAX_SHOW = 30;
    private static final String[] KINDS = {
            Packs.SERVER_SCRIPTS, Packs.CLIENT_SCRIPTS, Packs.ASSETS, Packs.SHADERS, Packs.LANG
    };

    /** 有界面开着就把结果给它，不打到聊天栏。客户端线程读写。 */
    private static @Nullable java.util.function.Consumer<List<Component>> viewer;

    private PackDiff() {}

    /** 界面打开时传收结果的函数，关掉时传 null。结果由 {@code /lordera packs diff} 触发。 */
    public static void viewer(@Nullable java.util.function.Consumer<List<Component>> to) { viewer = to; }

    public record PackSummary(String id, String version, List<String> deps,
                              int serverScripts, int clientScripts, int assets, int shaders, int lang) {
        static void write(RegistryFriendlyByteBuf buf, PackSummary p) {
            buf.writeUtf(p.id, 64);
            buf.writeUtf(p.version, 64);
            buf.writeVarInt(p.deps.size());
            for (String d : p.deps) buf.writeUtf(d, 128);
            buf.writeVarInt(p.serverScripts);
            buf.writeVarInt(p.clientScripts);
            buf.writeVarInt(p.assets);
            buf.writeVarInt(p.shaders);
            buf.writeVarInt(p.lang);
        }

        static PackSummary read(RegistryFriendlyByteBuf buf) {
            String id = buf.readUtf(64);
            String ver = buf.readUtf(64);
            int dn = Math.min(buf.readVarInt(), 64);
            List<String> deps = new ArrayList<>(dn);
            for (int i = 0; i < dn; i++) deps.add(buf.readUtf(128));
            return new PackSummary(id, ver, deps,
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        }
    }

    public record FileHash(String path, String sha1, long size) {
        static void write(RegistryFriendlyByteBuf buf, FileHash f) {
            buf.writeUtf(f.path, 256);
            buf.writeUtf(f.sha1, 64);
            buf.writeVarLong(f.size);
        }

        static FileHash read(RegistryFriendlyByteBuf buf) {
            return new FileHash(buf.readUtf(256), buf.readUtf(64), buf.readVarLong());
        }
    }

    public record Snapshot(String targetPack, List<PackSummary> packs, List<FileHash> files) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "pack_diff"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> STREAM_CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeUtf(s.targetPack, 64);
                    buf.writeVarInt(s.packs.size());
                    for (PackSummary p : s.packs) PackSummary.write(buf, p);
                    buf.writeVarInt(s.files.size());
                    for (FileHash f : s.files) FileHash.write(buf, f);
                },
                buf -> {
                    String target = buf.readUtf(64);
                    int pn = Math.min(buf.readVarInt(), MAX_PACKS);
                    List<PackSummary> packs = new ArrayList<>(pn);
                    for (int i = 0; i < pn; i++) packs.add(PackSummary.read(buf));
                    int fn = Math.min(buf.readVarInt(), MAX_FILES);
                    List<FileHash> files = new ArrayList<>(fn);
                    for (int i = 0; i < fn; i++) files.add(FileHash.read(buf));
                    return new Snapshot(target, packs, files);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Snapshot snapshot, IPayloadContext context) {
            context.enqueueWork(() -> Workers.io(() -> computeReport(snapshot))
                    .whenComplete((lines, err) -> net.minecraft.client.Minecraft.getInstance().execute(() -> {
                        var mc = net.minecraft.client.Minecraft.getInstance();
                        if (mc.gui == null) return;
                        List<Component> out = err == null ? lines : List.of(Component.translatable("message.gdynworld.packs.diff.error",
                                String.valueOf(err.getMessage())).withStyle(ChatFormatting.RED));
                        if (viewer != null) {
                            viewer.accept(out);
                            return;
                        }
                        for (Component line : out) {
                            mc.gui.getChat().addMessage(line);
                        }
                    })));
        }
    }

    /** 服务端入口：在后台线程收集服务端活跃包摘要（以及单包文件哈希），回到主线程发给玩家。 */
    public static void sendTo(ServerPlayer player, @Nullable String targetPack) {
        String target = targetPack == null ? "" : targetPack.trim().toLowerCase(Locale.ROOT);
        Workers.io(() -> buildServerSnapshot(target)).whenComplete((snap, err) -> Workers.onServer(() -> {
            if (err != null || snap == null) {
                player.sendSystemMessage(Component.translatable("message.gdynworld.packs.diff.error",
                        err == null ? "unknown" : String.valueOf(err.getMessage())).withStyle(ChatFormatting.RED));
                return;
            }
            if (player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                PacketDistributor.sendToPlayer(player, snap);
            }
        }));
    }

    private static Snapshot buildServerSnapshot(String target) {
        List<PackSummary> summaries = new ArrayList<>();
        List<FileHash> files = new ArrayList<>();
        for (var p : Packs.active()) {
            if (!target.isEmpty() && !p.id().equals(target)) continue;
            List<String> deps = new ArrayList<>();
            p.depends().forEach(d -> deps.add(d.id() + " " + d.range()));
            deps.sort(String::compareTo);
            int[] counts = countKinds(p.root());
            summaries.add(new PackSummary(p.id(), p.version().toString(), deps,
                    counts[0], counts[1], counts[2], counts[3], counts[4]));
            if (!target.isEmpty()) {
                files.addAll(hashFiles(p.root()));
            }
        }
        return new Snapshot(target, summaries, files);
    }

    private static List<Component> computeReport(Snapshot remote) {
        List<Component> out = new ArrayList<>();
        Path localRoot = Packs.globalRoot();
        Map<String, PackSummary> localPacks = scanLocalPacks(localRoot, remote.targetPack());
        Map<String, PackSummary> serverPacks = new TreeMap<>();
        for (PackSummary p : remote.packs()) serverPacks.put(p.id(), p);

        if (!remote.targetPack().isEmpty()) {
            String id = remote.targetPack();
            out.add(Component.translatable("message.gdynworld.packs.diff.header_one", id).withStyle(ChatFormatting.AQUA));
            PackSummary lp = localPacks.get(id);
            PackSummary sp = serverPacks.get(id);
            if (lp == null && sp == null) {
                out.add(Component.translatable("message.gdynworld.packs.diff.missing_both", id).withStyle(ChatFormatting.RED));
                return out;
            }
            if (lp == null) {
                out.add(Component.translatable("message.gdynworld.packs.diff.only_server", id, sp.version()).withStyle(ChatFormatting.YELLOW));
                return out;
            }
            if (sp == null) {
                out.add(Component.translatable("message.gdynworld.packs.diff.only_local", id, lp.version()).withStyle(ChatFormatting.YELLOW));
                return out;
            }
            boolean anyDiff = appendMetaDiff(out, lp, sp);
            Map<String, FileHash> localFiles = new TreeMap<>();
            Path localPackDir = localRoot.resolve(id);
            if (Files.isDirectory(localPackDir)) {
                for (FileHash f : hashFiles(localPackDir)) localFiles.put(f.path(), f);
            }
            Map<String, FileHash> serverFiles = new TreeMap<>();
            for (FileHash f : remote.files()) serverFiles.put(f.path(), f);

            Set<String> allPaths = new TreeSet<>(localFiles.keySet());
            allPaths.addAll(serverFiles.keySet());
            int shown = 0, hidden = 0;
            for (String p : allPaths) {
                FileHash lf = localFiles.get(p);
                FileHash sf = serverFiles.get(p);
                if (lf != null && sf != null && lf.sha1().equals(sf.sha1())) continue;
                anyDiff = true;
                if (shown < MAX_SHOW) {
                    if (lf != null && sf == null) {
                        out.add(Component.translatable("message.gdynworld.packs.diff.file_local", p).withStyle(ChatFormatting.GREEN));
                    } else if (lf == null) {
                        out.add(Component.translatable("message.gdynworld.packs.diff.file_server", p).withStyle(ChatFormatting.RED));
                    } else {
                        out.add(Component.translatable("message.gdynworld.packs.diff.file_changed", p).withStyle(ChatFormatting.YELLOW));
                    }
                    shown++;
                } else {
                    hidden++;
                }
            }
            if (hidden > 0) {
                out.add(Component.translatable("message.gdynworld.packs.diff.more", hidden).withStyle(ChatFormatting.GRAY));
            }
            if (!anyDiff) {
                out.add(Component.translatable("message.gdynworld.packs.diff.same").withStyle(ChatFormatting.GREEN));
            }
            return out;
        }

        out.add(Component.translatable("message.gdynworld.packs.diff.header").withStyle(ChatFormatting.AQUA));
        Set<String> allIds = new TreeSet<>(localPacks.keySet());
        allIds.addAll(serverPacks.keySet());
        boolean anyDiff = false;
        for (String id : allIds) {
            PackSummary lp = localPacks.get(id);
            PackSummary sp = serverPacks.get(id);
            if (lp == null) {
                anyDiff = true;
                out.add(Component.translatable("message.gdynworld.packs.diff.only_server", id, sp.version()).withStyle(ChatFormatting.RED));
            } else if (sp == null) {
                anyDiff = true;
                out.add(Component.translatable("message.gdynworld.packs.diff.only_local", id, lp.version()).withStyle(ChatFormatting.GREEN));
            } else {
                if (appendMetaDiff(out, lp, sp)) anyDiff = true;
            }
        }
        if (!anyDiff) {
            out.add(Component.translatable("message.gdynworld.packs.diff.same").withStyle(ChatFormatting.GREEN));
        }
        return out;
    }

    private static boolean appendMetaDiff(List<Component> out, PackSummary lp, PackSummary sp) {
        List<String> diffs = new ArrayList<>();
        if (!lp.version().equals(sp.version())) {
            diffs.add("v" + lp.version() + " != server v" + sp.version());
        }
        if (!lp.deps().equals(sp.deps())) {
            diffs.add("deps(" + lp.deps().size() + " vs " + sp.deps().size() + ")");
        }
        addCountDiff(diffs, "server_scripts", lp.serverScripts(), sp.serverScripts());
        addCountDiff(diffs, "client_scripts", lp.clientScripts(), sp.clientScripts());
        addCountDiff(diffs, "assets", lp.assets(), sp.assets());
        addCountDiff(diffs, "shaders", lp.shaders(), sp.shaders());
        addCountDiff(diffs, "lang", lp.lang(), sp.lang());
        if (diffs.isEmpty()) return false;
        out.add(Component.translatable("message.gdynworld.packs.diff.pack_changed",
                lp.id(), String.join(", ", diffs)).withStyle(ChatFormatting.YELLOW));
        return true;
    }

    private static void addCountDiff(List<String> diffs, String label, int local, int server) {
        if (local != server) diffs.add(label + ": " + local + " vs " + server);
    }

    private static Map<String, PackSummary> scanLocalPacks(Path root, String target) {
        Map<String, PackSummary> map = new TreeMap<>();
        if (!Files.isDirectory(root)) return map;
        try (var stream = Files.list(root)) {
            for (Path entry : stream.toList()) {
                if (!Files.isDirectory(entry)) continue;
                String id = entry.getFileName().toString().toLowerCase(Locale.ROOT);
                if (id.startsWith(".") || (!target.isEmpty() && !id.equals(target))) continue;
                Path metaFile = entry.resolve("pack.json");
                if (!Files.isRegularFile(metaFile)) continue;
                String version = "1.0.0";
                List<String> deps = new ArrayList<>();
                try {
                    JsonObject obj = JsonParser.parseString(Files.readString(metaFile, StandardCharsets.UTF_8)).getAsJsonObject();
                    if (obj.has("version") && obj.get("version").isJsonPrimitive()) {
                        version = obj.get("version").getAsString();
                    }
                    if (obj.has("depends") && obj.get("depends").isJsonObject()) {
                        for (var e : obj.getAsJsonObject("depends").entrySet()) {
                            deps.add(e.getKey() + " " + e.getValue().getAsString());
                        }
                    } else if (obj.has("depends") && obj.get("depends").isJsonArray()) {
                        JsonArray arr = obj.getAsJsonArray("depends");
                        for (JsonElement el : arr) {
                            if (el.isJsonPrimitive()) deps.add(el.getAsString() + " *");
                        }
                    }
                    deps.sort(String::compareTo);
                } catch (Exception ignored) {}
                int[] counts = countKinds(entry);
                map.put(id, new PackSummary(id, version, deps, counts[0], counts[1], counts[2], counts[3], counts[4]));
            }
        } catch (IOException ignored) {}
        return map;
    }

    private static int[] countKinds(Path packDir) {
        int[] counts = new int[KINDS.length];
        for (int i = 0; i < KINDS.length; i++) {
            Path sub = packDir.resolve(KINDS[i]);
            if (!Files.isDirectory(sub)) continue;
            try (var walk = Files.walk(sub)) {
                counts[i] = (int) walk.filter(Files::isRegularFile)
                        .filter(p -> !p.getFileName().toString().startsWith("."))
                        .count();
            } catch (IOException ignored) {}
        }
        return counts;
    }

    private static List<FileHash> hashFiles(Path packDir) {
        Map<String, FileHash> out = new LinkedHashMap<>();
        for (String kind : KINDS) {
            Path sub = packDir.resolve(kind);
            if (!Files.isDirectory(sub)) continue;
            try (var walk = Files.walk(sub)) {
                List<Path> list = walk.filter(Files::isRegularFile)
                        .filter(p -> !p.getFileName().toString().startsWith("."))
                        .sorted().toList();
                for (Path p : list) {
                    if (out.size() >= MAX_FILES) break;
                    String rel = packDir.relativize(p).toString().replace('\\', '/');
                    long size = Files.size(p);
                    String sha1 = size <= 32L * 1024 * 1024 ? AssetSync.hashOf(Files.readAllBytes(p)) : ("size:" + size);
                    out.put(rel, new FileHash(rel, sha1, size));
                }
            } catch (IOException ignored) {}
        }
        return new ArrayList<>(out.values());
    }
}
