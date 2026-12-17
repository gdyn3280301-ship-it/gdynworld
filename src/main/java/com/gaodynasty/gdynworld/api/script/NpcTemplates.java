package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * NPC 模板：包里的 {@code npcs/<路径>.nbt}，ID 是 {@code 包:路径}（比如 {@code bandits:archer}）。内容就是复制库的一条记录
 * （装备、背包、属性、挂的脚本和参数、外观、名字、标签），用 {@code /lordera templates publish} 从复制库发布进包。
 * <pre>{@code
 * NpcSpawn.at(level, pos).template("bandits:archer").faction(DyeColor.RED).spawn();
 * }</pre>
 * 文件改了自动重读。只在服务端。
 */
public final class NpcTemplates {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    private record Entry(Path file, long modified, @Nullable CompoundTag data) {}

    private static final Map<String, Entry> CACHE = new HashMap<>();
    private static final Packs.Watcher WATCH = Packs.watcher();
    private static long stamp = Long.MIN_VALUE;

    private NpcTemplates() {}

    /** 所有模板 ID（排好序）。 */
    public static synchronized List<String> ids() {
        refresh();
        return List.copyOf(new TreeSet<>(CACHE.keySet()));
    }

    public static synchronized boolean exists(String id) {
        refresh();
        return CACHE.containsKey(id);
    }

    /** 模板内容的一份拷贝，没有返回 null。 */
    @Nullable
    public static synchronized CompoundTag record(String id) {
        refresh();
        Entry e = CACHE.get(id);
        if (e == null) return null;
        if (e.data == null) {
            try {
                e = new Entry(e.file, e.modified, NbtIo.readCompressed(e.file, NbtAccounter.create(MAX_BYTES)));
                CACHE.put(id, e);
            } catch (IOException | RuntimeException ex) {
                LOGGER.warn("Could not read NPC template {} ({})", id, e.file, ex);
                return null;
            }
        }
        return e.data.copy();
    }

    /** 一个模板在包里的文件位置（发布用）：{@code 包/路径} 或 {@code 包:路径} 都行。 */
    public static Path file(Path packRoot, String path) {
        return packRoot.resolve(Packs.NPCS).resolve(path + ".nbt");
    }

    private static void refresh() {
        long s = Packs.stamp(Packs.NPCS, false, ".nbt");
        if (s == stamp && !WATCH.changed()) return;
        stamp = s;
        Map<String, Entry> next = new HashMap<>();
        for (var root : Packs.roots(Packs.NPCS, false)) {
            if (!Files.isDirectory(root.dir())) continue;
            try (var walk = Files.walk(root.dir())) {
                for (Path f : (Iterable<Path>) walk::iterator) {
                    String name = f.getFileName().toString();
                    if (!Files.isRegularFile(f) || !name.endsWith(".nbt") || Packs.ignored(root.dir(), f)) continue;
                    String rel = root.dir().relativize(f).toString().replace('\\', '/');
                    String id = root.namespace() + ":" + rel.substring(0, rel.length() - 4);
                    long m = Files.getLastModifiedTime(f).toMillis();
                    Entry old = CACHE.get(id);
                    next.put(id, old != null && old.file.equals(f) && old.modified == m ? old : new Entry(f, m, null));
                }
            } catch (IOException e) {
                LOGGER.warn("Could not scan NPC templates in {}", root.dir(), e);
            }
        }
        CACHE.clear();
        CACHE.putAll(next);
    }
}
