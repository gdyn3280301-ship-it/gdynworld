package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientViews;
import com.gaodynasty.gdynworld.api.render.InlineText;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Graph;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.internal.client.uikit.text.Labels;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** NPC 行为树查看页签：从上往下的树，加右边的检查器。双击节点收起或展开它的子树。 */
final class NpcTreeView {
    private static final String VIEW_ID = "lordera_creation:npc_tree";
    private static final String PREFIX = "gui.lordera_creation.tree.";
    private static final List<String> ZONES = List.of("commands", "residents");

    private static final class TreeItem {
        final String id;
        final String title, state;
        final int color;
        final @Nullable ViewData data;
        final List<TreeItem> children = new ArrayList<>();

        TreeItem(String id, Component title, @Nullable ViewData data) {
            this.id = id;
            this.title = title.getString();
            state = data == null ? "" : state(data).getString();
            color = data == null ? 0xFF6C9EF8 : data.flag("suspended") ? 0xFFE0B050 : switch (data.text("state").toLowerCase(Locale.ROOT)) {
                case "running" -> 0xFF5FBF8A;
                case "success" -> 0xFF4FA6B8;
                case "failure", "aborted" -> 0xFFE5686A;
                default -> 0xFF7A7F8C;
            };
            this.data = data;
        }
    }

    private final Runnable onChanged;
    private final Map<String, TreeItem> rows = new HashMap<>();
    private List<TreeItem> roots = List.of();
    private final Set<String> closed = new HashSet<>();
    private final UiState<String> selected = new UiState<>(null);
    private Graph graph = new Graph();
    private float viewW, viewH;
    private boolean fitted;
    private float fitX, fitY, fitZoom;

    @Nullable private GdynNpc npc;
    private ViewData last = ViewData.EMPTY;
    private Component headingText = text("target_prompt");
    private boolean showHeading = true;
    private long openedAt;

    NpcTreeView(Runnable onChanged) {
        this.onChanged = onChanged;
    }

    void inspectNpc(@Nullable GdynNpc target) {
        npc = target;
        last = ViewData.EMPTY;
        selected.set(null);
        closed.clear();
        fitted = false;
        openedAt = Util.getMillis();
        rows.clear();
        roots = List.of();
        headingText = target == null ? text("target_prompt") : text("waiting", target.getDisplayName());
        showHeading = true;
        notifyChanged();
    }

    void tick(boolean visible) {
        if (!visible || npc == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != npc.level() || !npc.isAlive() || npc.isRemoved()) {
            clearTarget(text("target_gone"));
            return;
        }
        if (mc.player == null || mc.player.distanceToSqr(npc) > 64 * 64) {
            clearTarget(text("target_out_of_range"));
            return;
        }
        var data = ClientViews.get(VIEW_ID, ViewTarget.of(npc));
        if (!npc.getUUID().toString().equals(data.text("npc"))) {
            if (!last.isEmpty()) {
                last = ViewData.EMPTY;
                rows.clear();
                roots = List.of();
            }
            showHeading = true;
            headingText = Util.getMillis() - openedAt < 2000
                    ? text("waiting", npc.getDisplayName()) : text("unavailable");
            notifyChanged();
            return;
        }
        showHeading = data.flag("denied");
        if (data.flag("denied")) {
            headingText = text("denied");
        }
        if (data.tag().equals(last.tag())) return;
        last = data;
        if (data.flag("denied")) {
            rows.clear();
            roots = List.of();
        } else {
            rebuildTree(data, npc);
        }
        notifyChanged();
    }

    void buildMain(Build ui) {
        ui.column().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            if (showHeading) {
                ui.text(headingText).muted();
            }
            if (!roots.isEmpty()) {
                ui.row().widthPercent(100).gap(6).center().build(() -> {
                    ui.button(text("fit"), () -> {
                        fitted = false;
                        fit();
                    });
                    ui.text(text("hint")).muted().grow().ellipsis();
                });
                ui.graphView(graph, selected).widthPercent(100).grow().onDoubleClick(this::fold).onSize((w, h) -> {
                    viewW = w;
                    viewH = h;
                    fit();
                });
            }
        });
    }

    void buildInspector(Build ui) {
        String sel = selected.get();
        TreeItem item = sel == null ? null : rows.get(sel);
        ViewData row = item == null ? null : item.data;
        ui.scroll().widthPercent(100).grow().gap(4).padding(8).build(() -> {
            if (row == null) {
                ui.text(text("select_node")).muted();
                return;
            }
            boolean isNode = row.has("path");
            ui.text((isNode ? nodeTitle(row) : Component.translatable(row.text("label")))).fontSize(13);
            ui.text(text("inspect_state", state(row)));
            if (isNode) {
                ui.text(text("inspect_kind", kind(row))).muted();
                ui.text(text("inspect_path", row.text("path"))).muted();
                if (!row.text("anchor").isBlank()) ui.text(text("inspect_anchor", row.text("anchor"))).muted();
                if (row.flag("unexpanded")) ui.text(text("unexpanded")).muted();
            } else {
                ui.text(text("inspect_phase", enumName("phase", row))).muted();
                ui.text(text("inspect_claim", enumName("claim", row))).muted();
                ui.text(text("inspect_source", enumName("source", row))).muted();
                ui.text(text("inspect_priority", row.integer("priority"))).muted();
            }
            if (row.has("body")) {
                ui.text(text(isNode ? "inspect_required_body" : "inspect_held_body", body(row))).muted();
            }
            if (!row.text("step").isBlank()) {
                ui.text(text("inspect_step", Component.translatable(row.text("step")))).muted();
            }
            var params = row.list("params");
            if (!params.isEmpty()) {
                ui.divider();
                ui.text(text("inspect_params")).fontSize(12);
                for (var param : params) {
                    ui.text(text("inspect_param", param.text("name"), param.text("value"))).muted();
                }
                if (row.integer("params_more") > 0) {
                    ui.text(text("params_more", row.integer("params_more"))).muted();
                }
            }
        });
    }

    private void clearTarget(Component message) {
        npc = null;
        last = ViewData.EMPTY;
        selected.set(null);
        rows.clear();
        roots = List.of();
        headingText = message;
        showHeading = true;
        notifyChanged();
    }

    private void rebuildTree(ViewData data, GdynNpc target) {
        rows.clear();
        TreeItem root = new TreeItem("npc", target.getDisplayName(), null);
        rows.put("npc", root);
        for (String zone : ZONES) {
            addZone(data, root, zone);
        }
        roots = List.of(root);
        layout();
    }

    /** 按现在的数据重新排，镜头不动。 */
    private void layout() {
        Graph fresh = new Graph();
        for (TreeItem root : roots) place(fresh, root, null);
        fresh.autoLayoutTree(18f, 24f);
        fresh.panX = graph.panX;
        fresh.panY = graph.panY;
        fresh.zoom = graph.zoom;
        graph = fresh;
        if (fitted && graph.panX == fitX && graph.panY == fitY && graph.zoom == fitZoom) fitted = false;   // 玩家没动过镜头，树变大了跟着看全
        fit();
    }

    private void place(Graph g, TreeItem item, @Nullable TreeItem parent) {
        var n = g.addNode(item.id, InlineText.escape(item.title), InlineText.escape(item.state), item.color);
        n.width = Math.clamp(Math.max(Labels.width(n.title, 12), Labels.width(n.subtitle, 11)) + 38, 84, 200);
        n.height = item.state.isEmpty() ? 24 : 42;
        if (parent != null) g.connect(parent.id, "", item.id, "");
        if (closed.contains(item.id)) n.folded = count(item);
        else for (TreeItem c : item.children) place(g, c, item);
    }

    private static int count(TreeItem item) {
        int n = item.children.size();
        for (TreeItem c : item.children) n += count(c);
        return n;
    }

    private void fold() {
        TreeItem item = selected.peek() == null ? null : rows.get(selected.peek());
        if (item == null || item.children.isEmpty()) return;
        if (!closed.remove(item.id)) closed.add(item.id);
        layout();
        notifyChanged();
    }

    /** 整棵放进来；玩家动过镜头以后归玩家管。 */
    private void fit() {
        if (fitted || roots.isEmpty() || viewW < 10) return;
        fitted = true;
        graph.fit(viewW, viewH);
        fitX = graph.panX;
        fitY = graph.panY;
        fitZoom = graph.zoom;
    }

    private void addZone(ViewData data, TreeItem root, String zone) {
        var branches = data.list(zone);
        int total = data.integer(zone + "_total");
        TreeItem zoneItem = new TreeItem(zone, text(zone, total), null);
        root.children.add(zoneItem);
        rows.put(zone, zoneItem);
        if (branches.isEmpty()) {
            zoneItem.children.add(new TreeItem(zone + "_empty", text("empty"), null));
        }
        for (var row : branches) {
            Component name = Component.translatable(row.text("label"));
            String id = row.text("id");
            TreeItem branch = new TreeItem(id, name, row);
            zoneItem.children.add(branch);
            rows.put(id, branch);
            addNodes(branch, row);
        }
        if (total > branches.size()) {
            zoneItem.children.add(new TreeItem(zone + "_more", text("more", total - branches.size()), null));
        }
    }

    private void addNodes(TreeItem branch, ViewData row) {
        var nodes = row.list("nodes");
        for (var node : nodes) {
            String path = node.text("path");
            int split = path.lastIndexOf('/');
            String id = branch.id + "/" + path;
            TreeItem parent = split < 0 ? branch : rows.get(branch.id + "/" + path.substring(0, split));
            if (parent != null) {
                TreeItem item = new TreeItem(id, nodeTitle(node), node);
                parent.children.add(item);
                rows.put(id, item);
            }
        }
        for (var node : nodes) {
            if (node.flag("truncated")) {
                TreeItem p = rows.get(branch.id + "/" + node.text("path"));
                if (p != null) p.children.add(new TreeItem(p.id + "/more", text("truncated"), null));
            }
        }
        if (row.flag("truncated")) {
            branch.children.add(new TreeItem(branch.id + "/more", text("truncated"), null));
        }
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    private static Component nodeTitle(ViewData row) {
        String anchor = row.text("anchor");
        Component title = anchor.isBlank() ? kind(row) : Component.literal(anchor.substring(anchor.lastIndexOf('/') + 1));
        return row.flag("unexpanded") ? text("collapsed_node", title) : title;
    }

    private static Component kind(ViewData row) {
        String kind = row.text("kind");
        return Component.translatableWithFallback(PREFIX + "kind." + kind, kind);
    }

    private static Component body(ViewData row) {
        long mask = Long.parseLong(row.text("body"));
        if (mask == 0) return text("body.none");
        if (row.has("path") && mask == -1L) return text("body.inherit");
        var parts = new ArrayList<Component>();
        if ((mask & BodyParts.HANDS.bit()) != 0) parts.add(text("body.hands"));
        if ((mask & BodyParts.LEGS.bit()) != 0) parts.add(text("body.legs"));
        long custom = mask & ~BodyParts.whole();
        if (custom != 0) parts.add(text("body.custom", Long.toUnsignedString(custom, 16)));
        MutableComponent result = Component.empty();
        for (var part : parts) {
            if (!result.getSiblings().isEmpty()) result.append(" · ");
            result.append(part);
        }
        return result;
    }

    private static Component state(ViewData row) {
        return row.flag("suspended") ? text("suspended") : enumName("state", row);
    }

    private static Component enumName(String field, ViewData row) {
        return text(field + "." + row.text(field).toLowerCase(Locale.ROOT));
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }
}
