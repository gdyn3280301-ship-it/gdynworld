package com.gaodynasty.gdynworld.api.ui;

import com.gaodynasty.gdynworld.internal.uikit.net.SessionTable;
import com.gaodynasty.gdynworld.internal.uikit.net.SessionValues;
import com.gaodynasty.gdynworld.internal.uikit.net.UiSessions;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * 数据在服务端的界面。服务端脚本继承它，声明要同步的值和客户端能做的动作：
 * <pre>{@code
 * public class ShopSession extends UiSession {
 *     public final Synced<Integer> money = synced(0);
 *     public ShopSession() { super("mypack:shop"); }
 *     @UiAction public void buy(ServerPlayer who, String id, int count) { ... }   // 价格、库存自己查
 * }
 * new ShopSession().open(player);
 * }</pre>
 * 客户端脚本用 {@code Ui.session("mypack:shop", link -> new ShopView(link))} 接，见 {@link UiLink}。
 * 换维度、死亡、断线、脚本重载、{@link #stillValid} 不成立都会自动关。
 */
public abstract class UiSession {
    public enum Reason {
        /** 玩家自己关的，或者脚本调了 close。 */ NORMAL,
        /** {@link UiSession#stillValid} 不成立。 */ TOO_FAR,
        SCRIPT_RELOAD, REJECTED,
        /** 客户端没有登记这个界面。 */ NO_VIEW,
        /** 同一个界面又开了一次。 */ REPLACED,
        /** 死亡、换维度、断线。 */ GONE,
        /** 动作或回调抛了异常。 */ ERROR
    }

    private final String view;
    private SessionTable.@Nullable Live live;
    private boolean used;

    protected UiSession(String view) { this.view = view; }

    /** 声明一个同步的值，要存进自己的字段，字段名就是客户端用的名字。 */
    protected final <T> Synced<T> synced(T initial) { return new Synced<>(this, initial); }

    /** 还能不能接着开着（距离、方块还在不在）。每 10 刻和每次动作之前查，不成立就关。 */
    protected boolean stillValid(ServerPlayer who) { return true; }

    /** 发给客户端之前，在这里填初值。 */
    protected void onOpen(ServerPlayer who) {}

    protected void onClose(ServerPlayer who, Reason reason) {}

    /** 给这个玩家打开。每个对象只能开一次；这个玩家开着的会话满了返回 false。 */
    public final boolean open(ServerPlayer who) { return UiSessions.open(who, this); }

    public final void close() {
        if (live != null) live.close(Reason.NORMAL);
    }

    public final boolean isOpen() { return live != null; }
    public final @Nullable ServerPlayer player() { return live == null ? null : live.player(); }
    public final String viewId() { return view; }

    // ---- 引擎用 ----

    final void changing(Synced<?> field, Object next) {
        if (live != null) live.checkSize(field, next);
        else SessionValues.kind(next);
    }

    final void changed(Synced<?> field) {
        if (live != null) live.changed(field);
    }

    public final void internalAttach(SessionTable.@Nullable Live next) {
        if (next != null) {
            if (used) throw new IllegalStateException(getClass().getName() + " was already opened once; create a new one");
            used = true;
        }
        live = next;
    }

    public final void internalOpened(ServerPlayer who) { onOpen(who); }
    public final void internalClosed(ServerPlayer who, Reason reason) { onClose(who, reason); }
    public final boolean internalValid(ServerPlayer who) { return stillValid(who); }
}
