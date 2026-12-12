package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.exec.Executor;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 行为树的只读快照（服务端）：一个 NPC（或任何执行器）现在的命令区、常驻区，每个分支下面的整棵树。
 * 给创造附属的调试界面、OP 工具用（{@code RuleScript.view} 里按需取，打开界面期间才取）。
 * <ul>
 *   <li>只读：不展开没展开的子树（懒展开的移动子树只报一个壳子，{@code expanded = false}），不调 start / tick / stop。</li>
 *   <li>节点：位置路径（"0/2/1"，父子顺序）、稳定 ID（{@code Nodes.id} 包过的）、种类、阶段、状态、这一刻要的身体部位、自己的参数表。</li>
 *   <li>状态：{@code RUNNING} 在跑、{@code SUCCESS} 做完了、{@code SKIPPED} 不用做、{@code FAILURE} 没做成、{@code IDLE} 还没轮到。</li>
 *   <li>分支：执行状态、阶段、资源申请状态（{@code GRANTED} 拿到 / {@code WAITING} 等别人放 / {@code RELEASED} 暂停交出 / …）、拿着的部位、分支参数表。</li>
 * </ul>
 * 防止太大：最多 {@value #MAX_NODES} 个节点、{@value #MAX_DEPTH} 层，超出的标 {@code truncated}。
 */
public final class TreeView {
    public static final int MAX_NODES = 1024, MAX_DEPTH = 48;

    public record NodeInfo(String path, @Nullable String id, String kind, String phase, String status, long body,
                           boolean expanded, Map<String, String> params, List<NodeInfo> children, boolean truncated) {}

    public record BranchInfo(UUID id, String zone, String key, int priority, boolean order, String state, String phase,
                             String claim, long held, boolean suspended, String label, Map<String, String> params, NodeInfo root) {}

    private TreeView() {}

    public static List<BranchInfo> of(GdynNpc npc) {
        return of(npc.exec());
    }

    public static <A> List<BranchInfo> of(Executor<A> exec) {
        List<BranchInfo> out = new ArrayList<>();
        int[] budget = {MAX_NODES};
        for (Branch<A> b : exec.commands()) {
            out.add(branch(b, budget));
        }
        for (Branch<A> b : exec.residents()) {
            out.add(branch(b, budget));
        }
        return out;
    }

    private static <A> BranchInfo branch(Branch<A> b, int[] budget) {
        String status = b.started() ? "RUNNING" : "IDLE";
        NodeInfo root = node(b.node(), "0", status, 0, budget);
        return new BranchInfo(b.id(), b.zone().name(), b.key() != null ? b.key() : "", b.priority(), b.isOrder(),
                b.state().name(), b.phase().name(), b.claim().name(), b.held(), b.suspended(), safe(b::label),
                strings(b.board().ownValues()), root);
    }

    private static <A> NodeInfo node(Behavior<A> n, String path, String status, int depth, int[] budget) {
        budget[0]--;
        List<NodeInfo> kids = new ArrayList<>();
        boolean truncated = false;
        List<? extends Behavior<A>> children = safeChildren(n);
        if (depth >= MAX_DEPTH || budget[0] <= 0) {
            truncated = !children.isEmpty();
        } else {
            for (int i = 0; i < children.size(); i++) {
                if (budget[0] <= 0) {
                    truncated = true;
                    break;
                }
                Behavior<A> c = children.get(i);
                kids.add(node(c, path + "/" + i, childStatus(c, status), depth + 1, budget));
            }
        }
        long body;
        try {
            body = n.body();
        } catch (RuntimeException e) {
            body = Behavior.INHERIT;
        }
        return new NodeInfo(path, n.nodeId(), n.kind(), safe(n::phase), status, body, n.expanded(), strings(n.params()), kids, truncated);
    }

    /** 子节点的状态：组合节点里的子节点都带「开始过、上一刻结果」，没有的（单个子节点的包装）跟父节点一样。 */
    private static String childStatus(Behavior<?> c, String parent) {
        String s = com.gaodynasty.gdynworld.internal.exec.Behaviors.statusOf(c);
        return s != null ? s : parent;
    }

    private static <A> List<? extends Behavior<A>> safeChildren(Behavior<A> n) {
        try {
            return n.children();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static String safe(java.util.function.Supplier<String> s) {
        try {
            String v = s.get();
            return v != null ? v : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static Map<String, String> strings(Map<String, Object> m) {
        Map<String, String> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, String.valueOf(v)));
        return out;
    }
}
