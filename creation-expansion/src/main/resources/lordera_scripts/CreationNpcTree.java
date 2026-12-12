package creation;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.TreeView;
import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Script(defaultOn = true)
public final class CreationNpcTree extends RuleScript {
    private static final int BRANCH_LIMIT = 64;
    private static final int NODE_LIMIT = 192;
    private static final int PARAM_LIMIT = 4;

    @Override
    public void view(String viewId, ServerPlayer player, ViewTarget target, ViewData out) {
        if (!viewId.equals("lordera_creation:npc_tree")) {
            return;
        }
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc == null || !npc.isAlive()) {
            return;
        }
        out.put("npc", npc.getUUID().toString());
        if (!player.hasPermissions(2) && !NpcCommands.canCommand(player, npc)) {
            out.put("denied", true);
            return;
        }
        var executor = npc.exec();
        Map<UUID, Branch<GdynNpc>> branches = new HashMap<>();
        executor.commands().forEach(b -> branches.put(b.id(), b));
        executor.residents().forEach(b -> branches.put(b.id(), b));
        out.put("commands_total", executor.commands().size())
                .put("residents_total", executor.residents().size());
        writeBranches(out, TreeView.of(npc), branches, executor.current());
    }

    private static void writeBranches(ViewData out, List<TreeView.BranchInfo> snapshot,
                                      Map<UUID, Branch<GdynNpc>> branches, Branch<GdynNpc> current) {
        int commands = 0;
        int residents = 0;
        int remaining = NODE_LIMIT;
        for (var info : snapshot) {
            boolean resident = info.zone().equals("RESIDENT");
            if ((resident ? residents++ : commands++) >= BRANCH_LIMIT) {
                continue;
            }
            var branch = branches.get(info.id());
            String label = info.label();
            if (label.isBlank()) {
                label = info.key().isBlank() ? branch.activity().translationKey() : info.key();
            }
            var row = out.add(resident ? "residents" : "commands");
            row.put("id", info.id().toString())
                    .put("label", bounded(label))
                    .put("state", info.state())
                    .put("phase", info.phase())
                    .put("claim", info.claim())
                    .put("source", branch.origin().source().name())
                    .put("priority", info.priority())
                    .put("current", branch == current)
                    .put("suspended", info.suspended())
                    .put("step", bounded(info.root().phase()))
                    .put("body", Long.toString(info.held()))
                    .put("truncated", remaining == 0);
            writeParams(row, info.params());
            remaining = writeNode(row, info.root(), remaining);
        }
    }

    // Keep the packet flat so recursive UI depth does not consume the NBT nesting limit.
    private static int writeNode(ViewData branch, TreeView.NodeInfo node, int remaining) {
        if (remaining == 0) {
            return 0;
        }
        ViewData row = branch.add("nodes");
        row.put("path", node.path())
                .put("anchor", bounded(node.id()))
                .put("kind", bounded(node.kind()))
                .put("step", bounded(node.phase()))
                .put("state", node.status())
                .put("body", Long.toString(node.body()))
                .put("unexpanded", !node.expanded());
        writeParams(row, node.params());
        remaining--;
        boolean truncated = node.truncated();
        for (var child : node.children()) {
            if (remaining == 0) {
                truncated = true;
                break;
            }
            remaining = writeNode(branch, child, remaining);
        }
        row.put("truncated", truncated);
        return remaining;
    }

    private static void writeParams(ViewData row, Map<String, String> params) {
        params.entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(PARAM_LIMIT)
                .forEach(e -> row.add("params").put("name", bounded(e.getKey())).put("value", bounded(e.getValue())));
        row.put("params_more", Math.max(0, params.size() - PARAM_LIMIT));
    }

    private static String bounded(String value) {
        if (value == null) {
            return "";
        }
        return value.codePointCount(0, value.length()) <= 80 ? value : value.substring(0, value.offsetByCodePoints(0, 80)) + "…";
    }
}
