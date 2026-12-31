package com.gaodynasty.gdynworld.api.script;

/** Common resource lifetime for a server attachment or client script instance. Owner thread only. */
public abstract class ManagedScript extends ParamHolder {
    /** Listen synchronously on the game bus until this instance is detached. */
    protected final <E extends net.neoforged.bus.api.Event> Subscription listen(
            Class<E> type, java.util.function.Consumer<? super E> handler) {
        return own(VanillaEvents.on(type, handler));
    }

    /** 跟着这份挂载走的东西（订阅、协程）：挂载摘掉时关掉。 */
    private java.util.List<AutoCloseable> owned;
    private java.util.Set<QueryBatch.Ticket> pending;

    public final int pendingQueries() { return pending==null ? 0 : pending.size(); }

    /**
     * 让 {@code thing} 跟着这份挂载走：挂载摘掉（脚本卸下、NPC 卸载或死亡、热重载换掉这个脚本）时关掉。
     * 典型用法 {@code own(Skills.USED.on(e -> ...))}。返回原对象。
     */
    public final <T extends AutoCloseable> T own(T thing) {
        java.util.Objects.requireNonNull(thing);
        if (thing instanceof QueryBatch.Ticket ticket) {
            if (ticket.manager!=null && ticket.manager!=this) throw new IllegalStateException("Query already owned");
            if (ticket.owner==null) return thing;
            if (pending==null) pending=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            ticket.manager=this;
            pending.add(ticket);
            return thing;
        }
        if (thing instanceof Signal.Sub<?> sub) {
            if (sub.closed || sub.manager==this) return thing;
            if (sub.manager!=null) throw new IllegalStateException("Subscription already owned");
            sub.manager=this;
        }
        if (owned == null) owned = new java.util.ArrayList<>();
        owned.add(thing);
        return thing;
    }

    /** 提前结束的东西（协程做完了）从这份挂载上撤掉，不再拉着它。 */
    public final void disown(AutoCloseable thing) {
        if (thing instanceof Signal.Sub<?> sub && sub.manager==this) sub.manager=null;
        if (thing instanceof QueryBatch.Ticket t && t.manager==this) {
            t.manager=null;
            if (pending!=null) pending.remove(t);
            return;
        }
        java.util.List<AutoCloseable> list = owned;
        if (list == null) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i) == thing) {
                list.remove(i);
                return;
            }
        }
    }

    /** 供脚本引擎内部使用：挂载摘掉了。 */
    public final void engineCloseOwned() {
        if (pending!=null) {
            var requests=pending;
            pending=null;
            for (var ticket:requests) ticket.close();
        }
        java.util.List<AutoCloseable> list = owned;
        owned = null;
        if (list == null) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            try {
                list.get(i).close();
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().error("Closing a resource owned by script {} failed", getClass().getName(), t);
            }
        }
    }
}
