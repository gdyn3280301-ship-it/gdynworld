package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 公开上报（每个维度一份）：执行实例把「我缺食物」这类事发布出来，上层调度者按类型查、按变化处理。
 * 和私有黑板（分支自己的运行状态）、分组（归类）分开：上报有自己的公开 ID。
 * <ul>
 *   <li>一个发布者的一种上报只保留一条有效的：再发布就替换（{@link #publish}），满足、撤销或失效时撤回（{@link #withdraw}）。</li>
 *   <li>每种上报有版本号（{@link #version}），上层可以没变就不重新匹配。</li>
 *   <li>脚本可以声明新的上报类型（就是一个字符串 ID），给上层的树加处理节点。核心的 {@link #NEED} 由主调度器（{@code core:BasicDispatch}）接：
 *       数据是一条只有输入的转换（{@code Process}），按转换图配对。</li>
 * </ul>
 */
public final class Reports {
    /** 需求上报：数据是一条转换（{@code Process}），发布者是 NPC（UUID）。 */
    public static final String NEED = "lordera:need";

    private static final Map<ServerLevel, Reports> BY_LEVEL = PerLevel.map();

    public static Reports get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, l -> new Reports());
    }

    /** 一条上报。 */
    public record Report(UUID id, String type, UUID owner, Object data, long since) {}

    private final Map<String, LinkedHashMap<UUID, Report>> byType = new HashMap<>();
    /** (发布者, 类型) → 上报 ID。 */
    private final Map<UUID, Map<String, UUID>> byOwner = new HashMap<>();
    private final Map<String, Long> versions = new HashMap<>();

    /** 发布（同一个发布者的同一种上报替换旧的）。 */
    public Report publish(UUID owner, String type, Object data, long now) {
        Map<String, UUID> mine = byOwner.computeIfAbsent(owner, k -> new HashMap<>());
        UUID old = mine.get(type);
        LinkedHashMap<UUID, Report> list = byType.computeIfAbsent(type, k -> new LinkedHashMap<>());
        if (old != null) {
            Report r = list.get(old);
            if (r != null && r.data().equals(data)) {
                return r;   // 没变：不动版本
            }
            list.remove(old);
        }
        Report r = new Report(UUID.randomUUID(), type, owner, data, now);
        list.put(r.id(), r);
        mine.put(type, r.id());
        versions.merge(type, 1L, Long::sum);
        return r;
    }

    /** 撤回这个发布者的这种上报。 */
    public void withdraw(UUID owner, String type) {
        Map<String, UUID> mine = byOwner.get(owner);
        UUID id = mine != null ? mine.remove(type) : null;
        if (id == null) {
            return;
        }
        if (mine.isEmpty()) {
            byOwner.remove(owner);
        }
        LinkedHashMap<UUID, Report> list = byType.get(type);
        if (list != null && list.remove(id) != null) {
            versions.merge(type, 1L, Long::sum);
        }
    }

    /** 这个发布者的全部上报撤回（NPC 没了、进屋了）。 */
    public void withdrawAll(UUID owner) {
        Map<String, UUID> mine = byOwner.get(owner);
        if (mine != null) {
            for (String type : List.copyOf(mine.keySet())) {
                withdraw(owner, type);
            }
        }
    }

    public List<Report> of(String type) {
        LinkedHashMap<UUID, Report> list = byType.get(type);
        return list != null ? new ArrayList<>(list.values()) : List.of();
    }

    @Nullable
    public Report mine(UUID owner, String type) {
        Map<String, UUID> m = byOwner.get(owner);
        UUID id = m != null ? m.get(type) : null;
        LinkedHashMap<UUID, Report> list = id != null ? byType.get(type) : null;
        return list != null ? list.get(id) : null;
    }

    /** 这种上报的版本（有发布、替换、撤回就加一）。 */
    public long version(String type) {
        return versions.getOrDefault(type, 0L);
    }
}
