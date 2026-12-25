package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 跨执行者的共享资源（每个维度一份）：地图上的法阵、建筑工位这类按实例 ID 预约的东西，每个有容量（默认 1）。
 * <ul>
 *   <li>整组授予：一次要的几个都有空位才给，否则一个都不给、登记等待。</li>
 *   <li>先到先得：等待按登记顺序排；资源放开时只有排在最前面、能一次拿全的等待者拿得到（一次登记全部，所以最早的等待者在它要的每个资源上都排第一，不会死锁、不会饿死）。</li>
 *   <li>等待者不持有任何资源；轮到谁就只叫醒谁（{@link #woken}），由执行器正常推进时再来拿。</li>
 *   <li>不许拿着等：同一个分支已经拿着租约（外层预约）时再要别的（内层），只试一次，拿不到就失败（{@link #tryAcquire}），
 *       不登记等待。要好几样的写在同一个预约里一次申请。这样 A→B 和 B→A 两个实例不会互相等死。</li>
 *   <li>租约带版本：结束、撤销、卸载时放开，过期的租约（版本对不上）放开无效。</li>
 * </ul>
 */
public final class SharedResources {
    private static final Map<ServerLevel, SharedResources> BY_LEVEL = PerLevel.map();

    public static SharedResources get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, l -> new SharedResources());
    }

    private final Map<String, Integer> capacity = new HashMap<>();
    /** 资源 → 持有它的租约。 */
    private final Map<String, List<Lease>> holders = new HashMap<>();
    /** 等待者（申请的节点实例）→ 要的资源。 */
    private final Map<Object, Set<String>> waiting = new HashMap<>();
    /** 资源 → 等它的（按登记顺序）。 */
    private final Map<String, LinkedHashSet<Object>> queues = new HashMap<>();
    /** 现在拿得到、还没来拿的等待者。 */
    private final Set<Object> woken = new HashSet<>();
    /** 分支 → 它拿着的租约数（判断「拿着等」）。 */
    private final Map<UUID, Integer> heldBy = new HashMap<>();
    private long versions;

    /** 一份租约。 */
    public final class Lease {
        private final UUID branch;
        private final Set<String> ids;
        private final long version;
        private boolean released;

        Lease(UUID branch, Set<String> ids, long version) {
            this.branch = branch;
            this.ids = ids;
            this.version = version;
        }

        public long version() {
            return version;
        }

        public Set<String> ids() {
            return ids;
        }

        public boolean valid() {
            return !released;
        }

        public void release() {
            SharedResources.this.release(this);
        }
    }

    /** 设一个资源的容量（法阵 1 个人、工作台 2 个工位）。 */
    public void define(String id, int cap) {
        capacity.put(id, Math.max(0, cap));
        wake(Set.of(id));
    }

    public int capacity(String id) {
        return capacity.getOrDefault(id, 1);
    }

    /** 还有几个空位。 */
    public int free(String id) {
        return capacity(id) - holders.getOrDefault(id, List.of()).size();
    }

    /** 有空位、并且前面没有别人在等：整组拿到；否则登记等待（{@code waiter} 是申请的节点实例，只登记一次），返回 null。 */
    @Nullable
    public Lease acquire(Object waiter, Branch<?> branch, Set<String> ids) {
        Lease l = grant(waiter, branch, ids);
        if (l == null && !waiting.containsKey(waiter)) {
            Set<String> want = Set.copyOf(ids);
            waiting.put(waiter, want);
            for (String id : want) {
                queues.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(waiter);
            }
        }
        return l;
    }

    /** 只试一次，拿不到不登记等待（分支已经拿着别的租约时用）。 */
    @Nullable
    public Lease tryAcquire(Object waiter, Branch<?> branch, Set<String> ids) {
        return grant(waiter, branch, ids);
    }

    /** 这个分支现在拿着租约没有。 */
    public boolean holding(Branch<?> branch) {
        return heldBy.getOrDefault(branch.id(), 0) > 0;
    }

    @Nullable
    private Lease grant(Object waiter, Branch<?> branch, Set<String> ids) {
        UUID who = branch.id();
        if (ids.isEmpty()) {
            return new Lease(who, Set.of(), ++versions);
        }
        for (String id : ids) {
            if (free(id) <= 0 || aheadOf(waiter, id)) {
                return null;
            }
        }
        Set<String> queued = leave(waiter);
        Lease l = new Lease(who, Set.copyOf(ids), ++versions);
        for (String id : ids) {
            holders.computeIfAbsent(id, k -> new ArrayList<>()).add(l);
        }
        heldBy.merge(who, 1, Integer::sum);
        if (queued != null) {
            wake(queued);   // 还有空位的话轮到下一个
        }
        return l;
    }

    /** 有别的等待者排在 {@code who} 前面、也要 {@code id}。 */
    private boolean aheadOf(Object who, String id) {
        LinkedHashSet<Object> q = queues.get(id);
        return q != null && !q.getFirst().equals(who);
    }

    /** 离开队伍，返回它要的（没在等是 null）。 */
    @Nullable
    private Set<String> leave(Object waiter) {
        Set<String> ids = waiting.remove(waiter);
        if (ids != null) {
            woken.remove(waiter);
            for (String id : ids) {
                LinkedHashSet<Object> q = queues.get(id);
                q.remove(waiter);
                if (q.isEmpty()) {
                    queues.remove(id);
                }
            }
        }
        return ids;
    }

    /** 这几个资源有了空位或换了排头：排头要的全都空着、也都排第一的，叫醒它。 */
    private void wake(Set<String> ids) {
        for (String id : ids) {
            LinkedHashSet<Object> q = queues.get(id);
            if (q == null || free(id) <= 0) {
                continue;
            }
            Object head = q.getFirst();
            boolean ready = true;
            for (String need : waiting.get(head)) {
                ready &= free(need) > 0 && !aheadOf(head, need);
            }
            if (ready) {
                woken.add(head);
            }
        }
    }

    /** 不等了（撤令、结束）。 */
    public void cancelWait(Object waiter) {
        Set<String> ids = leave(waiter);
        if (ids != null) {
            wake(ids);   // 它让出了排队位置，后面的可能拿得到了
        }
    }

    private void release(Lease l) {
        if (l.released) {
            return;
        }
        l.released = true;
        if (!l.ids.isEmpty()) {
            heldBy.computeIfPresent(l.branch, (k, n) -> n > 1 ? n - 1 : null);
        }
        for (String id : l.ids) {
            List<Lease> hs = holders.get(id);
            if (hs != null && hs.remove(l) && hs.isEmpty()) {
                holders.remove(id);
            }
        }
        wake(l.ids);
    }

    /** 这个等待者被唤醒过没有（拿过一次就清掉）。 */
    public boolean woken(Object waiter) {
        return woken.remove(waiter);
    }

    /** 这个资源现在的持有者（分支 ID）。 */
    public List<UUID> holders(String id) {
        List<UUID> out = new ArrayList<>();
        for (Lease l : holders.getOrDefault(id, List.of())) {
            out.add(l.branch);
        }
        return out;
    }

    public boolean waitingFor(Object waiter) {
        return waiting.containsKey(waiter);
    }
}
