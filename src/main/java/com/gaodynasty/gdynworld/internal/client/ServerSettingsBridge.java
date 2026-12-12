package com.gaodynasty.gdynworld.internal.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 服务端可视化设置的前后端桥接契约：
 * <ul>
 *   <li>前端（{@link GdynSettingsScreen}）只读取快照、维护本地草稿与冲突展示；</li>
 *   <li>后端（网络同步与服务端配置注册表）只需调用 {@link #installBackend}、{@link #onSnapshot}、{@link #onApplyResult}，无需碰任何 UI 代码。</li>
 * </ul>
 */
public final class ServerSettingsBridge {
    public enum FieldKind {
        BOOL, INT, DOUBLE, ENUM, STRING, SECRET;

        public static final String MASK = "********";

        /** SECRET 的下行表示只保留是否已设置，不暴露内容和长度。 */
        public String visibleValue(String value) {
            return this == SECRET && !value.isEmpty() ? MASK : value;
        }
    }

    /** 一个服务端设置字段的完整描述与当前权威值。 */
    public record Field(
            String key,
            @Nullable Component section,
            Component label,
            @Nullable Component hint,
            FieldKind kind,
            String value,
            long rev,
            double min,
            double max,
            double step,
            List<String> options,
            int maxLength,
            boolean requiresRestart) {
        public Field {
            value = kind.visibleValue(value);
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    /** 一个侧边栏分类页下的服务端设置（id 与客户端页一致时自动共用同一侧边栏项，例如 gdynworld:core / gdynworld:external_scripts / 附属 ID）。 */
    public record Page(String id, Component title, int order, List<Field> fields) {
        public Page {
            fields = fields == null ? List.of() : List.copyOf(fields);
        }
    }

    /** 单字段提交项（携带本地基线值与版本号，用于服务端单字段级乐观锁校验）。 */
    public record Change(String key, String expectedValue, long expectedRev, String newValue) {
        // 网络请求可能出现在诊断信息里。字段类型由服务端确认，任何值都不在这里打印。
        @Override public String toString() { return "Change[key=" + key + ", expectedRev=" + expectedRev + "]"; }
    }

    /** 单字段并发冲突信息。 */
    public record Conflict(String key, String yourValue, String serverValue, long serverRev, @Nullable String modifiedBy) {}

    /** 提交结果。 */
    public record ApplyResult(boolean ok, List<Conflict> conflicts, @Nullable Component message) {
        public ApplyResult {
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }
    }

    /** 后端网络层需实现的极简接口。 */
    public interface Backend {
        /** 请求服务端下发最新全部服务端设置页快照（服务端应通过 {@link #onSnapshot} 回调）。 */
        void requestSnapshot();

        /** 提交本次修改的字段列表（{@code force = true} 时跳过乐观锁直接覆盖）。 */
        void submitChanges(List<Change> changes, boolean force);

        /** 可选：请求服务端回滚上一次设置变更。默认不支持。 */
        default boolean supportsRollback() {
            return false;
        }

        default void requestRollback() {}
    }

    @Nullable
    private static volatile Backend backend;
    private static volatile List<Page> snapshot = List.of();
    @Nullable
    private static volatile ApplyResult lastResult;
    private static volatile long revision;

    private ServerSettingsBridge() {}

    /** 后端初始化时注入网络实现。 */
    public static void installBackend(@Nullable Backend impl) {
        backend = impl;
    }

    public static boolean hasBackend() {
        return backend != null;
    }

    /** 当前是否已进入世界（主菜单未进世界时不可读服务端设置）。 */
    public static boolean inWorld() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null;
    }

    /** 当前客户端玩家是否拥有 OP 编辑权限（≥ 2）。 */
    public static boolean canEdit() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.hasPermissions(2);
    }

    public static List<Page> pages() {
        return snapshot;
    }

    @Nullable
    public static ApplyResult lastResult() {
        return lastResult;
    }

    public static long revision() {
        return revision;
    }

    public static boolean supportsRollback() {
        Backend b = backend;
        return b != null && b.supportsRollback();
    }

    /** 前端打开服务端页或点击刷新时调用。 */
    public static void requestSnapshot() {
        Backend b = backend;
        if (b != null && inWorld()) {
            b.requestSnapshot();
        }
    }

    /** 前端点击「应用」或「强制覆盖」时调用。 */
    public static void submitChanges(List<Change> changes, boolean force) {
        Backend b = backend;
        if (b != null && inWorld() && canEdit() && !changes.isEmpty()) {
            b.submitChanges(List.copyOf(changes), force);
        }
    }

    /** 前端点击「撤销上次」时调用。 */
    public static void requestRollback() {
        Backend b = backend;
        if (b != null && inWorld() && canEdit() && b.supportsRollback()) {
            b.requestRollback();
        }
    }

    /** 后端收到服务端快照包后在客户端主线程调用。 */
    public static void onSnapshot(List<Page> pages) {
        List<Page> sorted = new ArrayList<>(pages);
        sorted.sort(Comparator.comparingInt(Page::order).thenComparing(Page::id));
        snapshot = List.copyOf(sorted);
        revision++;
        notifyOpenScreen(true);
    }

    /** 后端收到服务端应用回包后在客户端主线程调用。 */
    public static void onApplyResult(ApplyResult result) {
        lastResult = Objects.requireNonNull(result);
        revision++;
        notifyOpenScreen(false);
    }

    /** 退出世界/断线时清理旧服快照。 */
    public static void clear() {
        snapshot = List.of();
        lastResult = null;
        revision++;
    }

    private static void notifyOpenScreen(boolean snapshotUpdated) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof GdynSettingsScreen screen) {
            screen.onServerUpdate(snapshotUpdated);
        }
    }
}
