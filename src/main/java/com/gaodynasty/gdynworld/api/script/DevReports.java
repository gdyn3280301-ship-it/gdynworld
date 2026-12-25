package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * 服务端开发报告公共 API：供附属模组（如创造附属的同步、MCP 等）与服务端脚本统一发送开发状态与报错报告。
 * <p>默认仅发送给发起操作的玩家本人；当服务端核心设置开启「开发观测模式（{@code gdynworld:dev.observeMode}）」时，
 * 报告会同步抄送给所有在线 OP（显示在右上角小窗里，日志仍归各自个人）。
 */
public final class DevReports {
    private static final int MAX_DETAIL_LINES = 8;

    private DevReports() {}

    /** 当前服务端是否开启了开发观测模式。 */
    public static boolean observeEnabled() {
        return GdynServerConfig.devObserveMode();
    }

    /** 向发起者发送一条开发报告；观测模式开启时同步抄送给其他所有在线 OP。 */
    public static void send(ServerPlayer actor, Component message) {
        send(actor, message, false);
    }

    /** 向发起者发送一条开发报告；观测模式开启时同步抄送给其他所有在线 OP。 */
    public static void send(ServerPlayer actor, Component message, boolean overlay) {
        if (actor == null || message == null) return;
        tell(actor, message, overlay);
        notifyObservers(actor, message, overlay);
    }

    private static void tell(ServerPlayer to, Component message, boolean overlay) { tell(to, message, overlay, Notices.level(message)); }

    private static void tell(ServerPlayer to, Component message, boolean overlay, Notices.Level level) {
        if (overlay) to.sendSystemMessage(message, true);
        else Notices.send(to, Notices.REPORTS, level, message);
    }

    /** 向发起者发送多行开发报告；观测模式开启时逐行抄送给其他所有在线 OP。 */
    public static void send(ServerPlayer actor, List<? extends Component> messages) {
        if (actor == null || messages == null || messages.isEmpty()) return;
        for (Component msg : messages) {
            if (msg != null) send(actor, msg, false);
        }
    }

    /**
     * 发送一条带明细的开发报告（如同步/MCP 推送汇总 + 编译报错行）。
     * 最多展示 {@value #MAX_DETAIL_LINES} 条明细，避免刷屏。
     */
    public static void report(ServerPlayer actor, Component summary, List<String> details) {
        if (actor == null || summary == null) return;
        send(actor, summary, false);
        if (details == null || details.isEmpty()) return;
        int limit = Math.min(details.size(), MAX_DETAIL_LINES);
        for (int i = 0; i < limit; i++) {
            String line = details.get(i);
            if (line == null || line.isBlank()) continue;
            send(actor, Component.literal("  • " + line).withStyle(ChatFormatting.RED), false);
        }
        if (details.size() > limit) {
            send(actor, Component.translatable("message.gdynworld.dev_report.more", details.size() - limit)
                    .withStyle(ChatFormatting.GRAY), false);
        }
    }

    /**
     * 仅向其他在线 OP 抄送一条观测消息（观测模式关闭时什么也不做）。
     * 适合发起者本人已通过客户端专用回包收到完整报告、但其他 OP 仍需看到详情的场景。
     */
    public static void notifyObservers(ServerPlayer actor, Component message, boolean overlay) {
        if (actor == null || message == null || !observeEnabled()) return;
        var server = actor.getServer();
        if (server == null) return;
        Component prefix = Component.translatable("message.gdynworld.dev_report.observe_prefix", actor.getScoreboardName())
                .withStyle(ChatFormatting.DARK_AQUA);
        Component copy = prefix.copy().append(message);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p != actor && p.hasPermissions(2)) {
                tell(p, copy, overlay, Notices.level(message));
            }
        }
    }

    /** 仅向其他在线 OP 抄送多条文本明细（观测模式关闭时什么也不做）。 */
    public static void notifyObserversDetails(ServerPlayer actor, List<String> details) {
        if (actor == null || details == null || details.isEmpty() || !observeEnabled()) return;
        int limit = Math.min(details.size(), MAX_DETAIL_LINES);
        for (int i = 0; i < limit; i++) {
            String line = details.get(i);
            if (line == null || line.isBlank()) continue;
            notifyObservers(actor, Component.literal("  • " + line).withStyle(ChatFormatting.RED), false);
        }
        if (details.size() > limit) {
            notifyObservers(actor, Component.translatable("message.gdynworld.dev_report.more", details.size() - limit)
                    .withStyle(ChatFormatting.GRAY), false);
        }
    }
}
