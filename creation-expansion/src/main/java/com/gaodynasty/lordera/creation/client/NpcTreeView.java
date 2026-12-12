package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientViews;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.view.InspectorView;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TreeList;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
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
import java.util.function.BooleanSupplier;

final class NpcTreeView extends View {
    private static final String VIEW_ID = "lordera_creation:npc_tree";
    private static final String PREFIX = "gui.lordera_creation.tree.";
    private static final List<String> ZONES = List.of("commands", "residents");

    private record Row(Component title, @Nullable ViewData data) {}

    private final InspectorView inspector;
    private final Runnable onInspect;
    private final BooleanSupplier previewOwnsInspector;
    private final Label heading = label(text("target_prompt"));
    private final TreeList<TreeNode<String, Row>> tree = new TreeList<TreeNode<String, Row>>()
            .setFlattenRoot(true)
            .setStaticTree(true)
            .setClickToExpand(true)
            .setClickToExpandFilter(node -> node.getContent().data() == null)
            .setRightClickToExpand(true)
            .setSelectableNodeFilter(node -> node.getContent().data() != null)
            .setNodeUISupplier(TreeList.textTemplate(node -> node.getContent().title()));
    private final Map<String, TreeNode<String, Row>> rows = new HashMap<>();
    @Nullable
    private GdynNpc npc;
    private ViewData last = ViewData.EMPTY;
    private String selected = "";
    private boolean wasSelected;
    private long openedAt;

    NpcTreeView(InspectorView inspector, Runnable onInspect, BooleanSupplier previewOwnsInspector) {
        super(PREFIX + "title");
        this.inspector = inspector;
        this.onInspect = onInspect;
        this.previewOwnsInspector = previewOwnsInspector;
        setCanRemove(false);
        layout(l -> l.paddingAll(8).gapAll(5).flexDirection(FlexDirection.COLUMN));
        var scroll = new ScrollerView();
        scroll.layout(l -> l.flex(1));
        scroll.addScrollViewChild(tree);
        addChildren(heading, scroll);
        tree.setOnSelectedChanged(nodes -> {
            var node = nodes.stream().findFirst().orElse(null);
            selected = node == null ? "" : node.getKey();
            showInspector(node == null ? null : node.getContent().data());
        });
        addEventListener(UIEvents.TICK, event -> refresh());
    }

    void inspectNpc(@Nullable GdynNpc target) {
        npc = target;
        last = ViewData.EMPTY;
        selected = "";
        wasSelected = false;
        openedAt = Util.getMillis();
        rows.clear();
        tree.setRoot(null);
        heading.setValue(target == null ? text("target_prompt") : text("waiting", target.getDisplayName()));
        heading.setDisplay(true);
        if (getViewContainer() != null) {
            getViewContainer().selectView(this);
        }
        showInspector(null);
    }

    private void refresh() {
        var container = getViewContainer();
        boolean visible = container != null && container.isViewSelected(this);
        if (!visible) {
            wasSelected = false;
            return;
        }
        if (!wasSelected || previewOwnsInspector.getAsBoolean()) {
            wasSelected = true;
            showInspector(selectedRow());
        }
        if (npc == null) {
            return;
        }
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
                tree.setRoot(null);
                showInspector(null);
            }
            heading.setDisplay(true);
            heading.setValue(Util.getMillis() - openedAt < 2000
                    ? text("waiting", npc.getDisplayName()) : text("unavailable"));
            return;
        }
        heading.setDisplay(data.flag("denied"));
        if (data.flag("denied")) {
            heading.setValue(text("denied"));
        }
        if (data.tag().equals(last.tag())) {
            return;
        }
        last = data;
        if (data.flag("denied")) {
            rows.clear();
            tree.setRoot(null);
        } else {
            rebuildTree(data, npc);
        }
        showInspector(selectedRow());
    }

    private void clearTarget(Component message) {
        npc = null;
        last = ViewData.EMPTY;
        selected = "";
        rows.clear();
        heading.setValue(message);
        heading.setDisplay(true);
        tree.setRoot(null);
        showInspector(null);
    }

    private void rebuildTree(ViewData data, GdynNpc npc) {
        Set<String> expanded = new HashSet<>();
        boolean firstSnapshot = tree.getRoot() == null;
        for (var node : tree.getExpandedNodes()) {
            expanded.add(node.getKey());
        }
        String selection = selected;
        rows.clear();
        var model = new TreeNode<String, Row>("tree");
        model.addContent("npc", new Row(text("root", npc.getDisplayName()), null));
        var root = model.getOrCreateChild("npc");
        for (String zone : ZONES) {
            addZone(data, root, zone, expanded, firstSnapshot);
        }
        tree.setRoot(model);
        if (firstSnapshot) {
            expanded.add("npc");
            expanded.addAll(ZONES);
        }
        restoreExpansion(root, expanded);
        var row = rows.get(selection);
        selected = row == null ? "" : selection;
        if (row != null) {
            tree.setSelected(List.of(row), false);
        }
    }

    private void restoreExpansion(TreeNode<String, Row> node, Set<String> expanded) {
        if (expanded.contains(node.getKey()) && !node.getChildren().isEmpty()) {
            tree.expandNode(node);
            node.getChildren().forEach(child -> restoreExpansion(child, expanded));
        }
    }

    private void addZone(ViewData data, TreeNode<String, Row> root, String zone, Set<String> expanded, boolean firstSnapshot) {
        var branches = data.list(zone);
        int total = data.integer(zone + "_total");
        root.addContent(zone, new Row(text(zone, total).withStyle(ChatFormatting.AQUA), null));
        var parent = root.getOrCreateChild(zone);
        if (branches.isEmpty()) {
            parent.addContent(zone + "_empty", new Row(text("empty").withStyle(ChatFormatting.GRAY), null));
        }
        for (var row : branches) {
            Component title = Component.translatable(row.text("label"));
            Component name = text(row.flag("current") ? "current" : "branch", title, state(row)).withStyle(stateColor(row));
            String id = row.text("id");
            var branch = addRow(parent, id, name, row);
            addNodes(branch, row);
            if (firstSnapshot && row.flag("current")) {
                expanded.add(id);
                expanded.add(id + "/0");
            }
        }
        if (total > branches.size()) {
            parent.addContent(zone + "_more", new Row(text("more", total - branches.size()).withStyle(ChatFormatting.GRAY), null));
        }
    }

    private void addNodes(TreeNode<String, Row> branch, ViewData row) {
        var nodes = row.list("nodes");
        for (var node : nodes) {
            String path = node.text("path");
            int split = path.lastIndexOf('/');
            String id = branch.getKey() + "/" + path;
            var parent = split < 0 ? branch : rows.get(branch.getKey() + "/" + path.substring(0, split));
            if (parent != null) {
                Component title = text("branch", nodeTitle(node), state(node)).withStyle(stateColor(node));
                addRow(parent, id, title, node);
            }
        }
        for (var node : nodes) {
            if (node.flag("truncated")) {
                addTruncation(rows.get(branch.getKey() + "/" + node.text("path")));
            }
        }
        if (row.flag("truncated")) {
            addTruncation(branch);
        }
    }

    private TreeNode<String, Row> addRow(TreeNode<String, Row> parent, String id, Component title, ViewData data) {
        parent.addContent(id, new Row(title, data));
        var child = parent.getOrCreateChild(id);
        rows.put(id, child);
        return child;
    }

    private static void addTruncation(@Nullable TreeNode<String, Row> parent) {
        if (parent != null) {
            parent.addContent(parent.getKey() + "/more", new Row(text("truncated").withStyle(ChatFormatting.GRAY), null));
        }
    }

    @Nullable
    private ViewData selectedRow() {
        var row = rows.get(selected);
        return row == null ? null : row.getContent().data();
    }

    private void showInspector(@Nullable ViewData row) {
        onInspect.run();
        inspector.inspect(IConfigurable.create(group -> group.configuratorContainer(content -> populate(content, row))));
    }

    private void populate(UIElement content, @Nullable ViewData row) {
        if (row == null) {
            content.addChild(label(text("select_node")));
            return;
        }
        boolean node = row.has("path");
        content.addChildren(label((node ? nodeTitle(row) : Component.translatable(row.text("label"))).copy().withStyle(ChatFormatting.BOLD)),
                label(text("inspect_state", state(row)).withStyle(stateColor(row))));
        if (node) {
            content.addChildren(label(text("inspect_kind", kind(row))), label(text("inspect_path", row.text("path"))));
            if (!row.text("anchor").isBlank()) {
                content.addChild(label(text("inspect_anchor", row.text("anchor"))));
            }
            if (row.flag("unexpanded")) {
                content.addChild(label(text("unexpanded").withStyle(ChatFormatting.GRAY)));
            }
        } else {
            content.addChildren(label(text("inspect_phase", enumName("phase", row))), label(text("inspect_claim", enumName("claim", row))),
                    label(text("inspect_source", enumName("source", row))), label(text("inspect_priority", row.integer("priority"))));
        }
        if (row.has("body")) {
            content.addChild(label(text(node ? "inspect_required_body" : "inspect_held_body", body(row))));
        }
        if (!row.text("step").isBlank()) {
            content.addChild(label(text("inspect_step", Component.translatable(row.text("step")))));
        }
        var params = row.list("params");
        if (!params.isEmpty()) {
            content.addChild(label(text("inspect_params").withStyle(ChatFormatting.AQUA)));
            for (var param : params) {
                content.addChild(label(text("inspect_param", param.text("name"), param.text("value"))));
            }
            if (row.integer("params_more") > 0) {
                content.addChild(label(text("params_more", row.integer("params_more"))));
            }
        }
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

    private static ChatFormatting stateColor(ViewData row) {
        if (row.flag("suspended") || row.text("phase").equals("WAITING")) {
            return ChatFormatting.YELLOW;
        }
        return switch (row.text("state")) {
            case "RUNNING" -> ChatFormatting.GREEN;
            case "SUCCESS" -> ChatFormatting.AQUA;
            case "FAILURE", "ABORTED" -> ChatFormatting.RED;
            default -> ChatFormatting.GRAY;
        };
    }

    private static Component body(ViewData row) {
        long mask = Long.parseLong(row.text("body"));
        if (mask == 0) {
            return text("body.none");
        }
        if (row.has("path") && mask == -1L) {
            return text("body.inherit");
        }
        var parts = new ArrayList<Component>();
        if ((mask & BodyParts.HANDS.bit()) != 0) {
            parts.add(text("body.hands"));
        }
        if ((mask & BodyParts.LEGS.bit()) != 0) {
            parts.add(text("body.legs"));
        }
        long custom = mask & ~BodyParts.whole();
        if (custom != 0) {
            parts.add(text("body.custom", Long.toUnsignedString(custom, 16)));
        }
        MutableComponent result = Component.empty();
        for (var part : parts) {
            if (result.getSiblings().size() > 0) {
                result.append(" · ");
            }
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

    private static Label label(Component text) {
        return new Label().setValue(text);
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }
}
