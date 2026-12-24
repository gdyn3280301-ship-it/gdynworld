package com.gaodynasty.gdynworld.api.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.tree.Reconciler;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.StateTracker;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 声明式界面构建器：在 {@link View#build(Build)} 中描述节点树。
 * <p>每个 {@code .build(() -> ...)} 都是一个独立响应式作用域，状态变更只重跑读过该状态的段落。
 */
public final class Build {
    private static final ThreadLocal<Deque<List<Reconciler.Spec>>> ACTIVE_SPECS =
            ThreadLocal.withInitial(ArrayDeque::new);
    private static final Build SHARED = new Build();

    public static Build active() {
        return SHARED;
    }

    private static List<Reconciler.Spec> currentSpecs() {
        List<Reconciler.Spec> top = ACTIVE_SPECS.get().peek();
        if (top == null) {
            throw new IllegalStateException("Build methods can only be called inside View.build() or a .build(() -> ...) scope");
        }
        return top;
    }

    public NodeBuilder window(Component title) {
        NodeBuilder b = container("window").cls("window");
        b.spec.text = title == null ? "" : title.getString();
        return b;
    }

    public NodeBuilder window(String title) {
        NodeBuilder b = container("window").cls("window");
        b.spec.text = title == null ? "" : title;
        return b;
    }

    public NodeBuilder box() {
        return container("box");
    }

    public NodeBuilder row() {
        NodeBuilder b = container("row");
        b.spec.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.ROW);
        return b;
    }

    public NodeBuilder column() {
        NodeBuilder b = container("column");
        b.spec.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.COLUMN);
        return b;
    }

    public NodeBuilder stack() {
        NodeBuilder b = container("stack");
        b.spec.inlineStyle.display(Style.Display.STACK);
        return b;
    }

    public NodeBuilder grid(Style.Length... columns) {
        NodeBuilder b = container("grid");
        b.spec.inlineStyle.display(Style.Display.GRID).gridColumns(columns);
        return b;
    }

    public NodeBuilder scroll() {
        NodeBuilder b = container("scroll").cls("scroll");
        b.spec.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.COLUMN).overflow(Style.Overflow.SCROLL);
        return b;
    }

    public NodeBuilder text(Component text) {
        return text(text == null ? "" : text.getString());
    }

    public NodeBuilder text(String text) {
        NodeBuilder b = leaf("text");
        b.spec.text = text == null ? "" : text;
        return b;
    }

    public NodeBuilder button(Component label, Runnable onClick) {
        return button(label == null ? "" : label.getString(), onClick);
    }

    public NodeBuilder button(String label, Runnable onClick) {
        NodeBuilder b = leaf("button");
        b.spec.text = label == null ? "" : label;
        b.spec.onClick = onClick;
        b.spec.focusable = true;
        return b;
    }

    public NodeBuilder iconButton(String icon, Runnable onClick) {
        NodeBuilder b = leaf("button").cls("icon-button");
        b.spec.iconName = icon == null ? "" : icon;
        b.spec.onClick = onClick;
        b.spec.focusable = true;
        return b;
    }

    public NodeBuilder textField(UiState<String> state) {
        Objects.requireNonNull(state, "state");
        NodeBuilder b = leaf("textfield");
        b.spec.boundText = state;
        b.spec.text = state.peek() == null ? "" : state.peek();
        b.spec.focusable = true;
        return b;
    }

    public NodeBuilder textArea(UiState<String> state) {
        Objects.requireNonNull(state, "state");
        NodeBuilder b = leaf("textarea").cls("textarea");
        b.spec.boundText = state;
        b.spec.text = state.peek() == null ? "" : state.peek();
        b.spec.multiline = true;
        b.spec.focusable = true;
        b.spec.inlineStyle.overflow(Style.Overflow.SCROLL).minHeight(64);
        return b;
    }

    public NodeBuilder richText(Component component) {
        NodeBuilder b = leaf("text").cls("rich-text");
        b.spec.richComponent = component;
        b.spec.text = component == null ? "" : com.gaodynasty.gdynworld.api.render.InlineText.escape(component.getString());
        return b;
    }

    public NodeBuilder icon(String name) {
        NodeBuilder b = leaf("icon").cls("icon");
        b.spec.iconName = name == null ? "" : name;
        b.spec.inlineStyle.width(16).height(16);
        return b;
    }

    public NodeBuilder image(String textureId) {
        NodeBuilder b = leaf("image").cls("image");
        b.spec.imageTex = textureId == null ? "" : textureId;
        return b;
    }

    public NodeBuilder toggle(UiState<Boolean> state) {
        Objects.requireNonNull(state, "state");
        boolean on = Boolean.TRUE.equals(state.get());
        NodeBuilder b = leaf("toggle").cls("toggle");
        b.spec.boundBool = state;
        b.spec.checked = on;
        b.spec.focusable = true;
        b.spec.inlineStyle.width(36).height(20);
        return b;
    }

    public NodeBuilder checkbox(UiState<Boolean> state, Component label) {
        return checkbox(state, label == null ? "" : label.getString());
    }

    public NodeBuilder checkbox(UiState<Boolean> state, String label) {
        Objects.requireNonNull(state, "state");
        boolean on = Boolean.TRUE.equals(state.get());
        NodeBuilder b = leaf("checkbox").cls("checkbox");
        b.spec.boundBool = state;
        b.spec.checked = on;
        b.spec.text = label == null ? "" : label;
        b.spec.focusable = true;
        return b;
    }

    public <T> NodeBuilder radio(UiState<T> state, T value, Component label) {
        return radio(state, value, label == null ? "" : label.getString());
    }

    public <T> NodeBuilder radio(UiState<T> state, T value, String label) {
        Objects.requireNonNull(state, "state");
        boolean selected = Objects.equals(state.get(), value);
        NodeBuilder b = leaf("radio").cls("radio");
        b.spec.checked = selected;
        b.spec.text = label == null ? "" : label;
        b.spec.focusable = true;
        b.spec.onClick = () -> state.set(value);
        return b;
    }

    public NodeBuilder slider(UiState<Double> state, double min, double max, double step) {
        Objects.requireNonNull(state, "state");
        double val = state.get() == null ? min : state.get();
        NodeBuilder b = leaf("slider").cls("slider");
        b.spec.boundNumber = state;
        b.spec.minVal = min;
        b.spec.maxVal = Math.max(min + 1e-6, max);
        b.spec.stepVal = Math.max(0.0, step);
        b.spec.progressVal = (val - min) / (b.spec.maxVal - min);
        b.spec.focusable = true;
        b.spec.inlineStyle.minWidth(80).height(20);
        return b;
    }

    public NodeBuilder numberField(UiState<Double> state, double min, double max, double step) {
        Objects.requireNonNull(state, "state");
        double val = state.get() == null ? min : state.get();
        NodeBuilder b = leaf("numberfield").cls("numberfield");
        b.spec.boundNumber = state;
        b.spec.minVal = min;
        b.spec.maxVal = max;
        b.spec.stepVal = Math.max(0.0, step);
        b.spec.text = formatNumber(val);
        b.spec.focusable = true;
        return b;
    }

    public <T> NodeBuilder dropdown(UiState<T> state, List<T> options, Function<T, String> labelFn) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(options, "options");
        T cur = state.get();
        List<String> labels = new ArrayList<>(options.size());
        int sel = -1;
        for (int i = 0; i < options.size(); i++) {
            T opt = options.get(i);
            labels.add(labelFn == null ? String.valueOf(opt) : labelFn.apply(opt));
            if (Objects.equals(opt, cur)) sel = i;
        }
        NodeBuilder b = leaf("dropdown").cls("dropdown");
        b.spec.optionLabels = labels;
        b.spec.selectedIndex = sel;
        b.spec.text = sel >= 0 ? labels.get(sel) : "";
        b.spec.focusable = true;
        b.spec.onSelectIndex = idx -> {
            if (idx >= 0 && idx < options.size()) state.set(options.get(idx));
        };
        return b;
    }

    public <T> NodeBuilder segmented(UiState<T> state, List<T> options, Function<T, String> labelFn) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(options, "options");
        T cur = state.get();
        List<String> labels = new ArrayList<>(options.size());
        int sel = -1;
        for (int i = 0; i < options.size(); i++) {
            T opt = options.get(i);
            labels.add(labelFn == null ? String.valueOf(opt) : labelFn.apply(opt));
            if (Objects.equals(opt, cur)) sel = i;
        }
        NodeBuilder b = leaf("segmented").cls("segmented");
        b.spec.optionLabels = labels;
        b.spec.selectedIndex = sel;
        b.spec.focusable = true;
        b.spec.onSelectIndex = idx -> {
            if (idx >= 0 && idx < options.size()) state.set(options.get(idx));
        };
        return b;
    }

    public NodeBuilder tabs(UiState<String> activeTab, List<String> tabIds, Function<String, String> labelFn) {
        Objects.requireNonNull(activeTab, "activeTab");
        Objects.requireNonNull(tabIds, "tabIds");
        String cur = activeTab.get();
        List<String> labels = new ArrayList<>(tabIds.size());
        int sel = 0;
        for (int i = 0; i < tabIds.size(); i++) {
            String id = tabIds.get(i);
            labels.add(labelFn == null ? id : labelFn.apply(id));
            if (Objects.equals(id, cur)) sel = i;
        }
        NodeBuilder b = leaf("tabs").cls("tabs");
        b.spec.optionLabels = labels;
        b.spec.selectedIndex = sel;
        b.spec.focusable = true;
        b.spec.onSelectIndex = idx -> {
            if (idx >= 0 && idx < tabIds.size()) activeTab.set(tabIds.get(idx));
        };
        return b;
    }

    public NodeBuilder collapsible(Component title, UiState<Boolean> open) {
        return collapsible(title == null ? "" : title.getString(), open);
    }

    public NodeBuilder collapsible(String title, UiState<Boolean> open) {
        Objects.requireNonNull(open, "open");
        boolean isOpen = Boolean.TRUE.equals(open.get());
        NodeBuilder b = container("collapsible").cls("collapsible");
        b.spec.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.COLUMN).gap(4);
        b.spec.text = title == null ? "" : title;
        b.spec.boundBool = open;
        b.spec.checked = isOpen;
        b.spec.focusable = true;
        return b;
    }

    public NodeBuilder progress(double value) {
        NodeBuilder b = leaf("progress").cls("progress");
        b.spec.progressVal = value;
        b.spec.inlineStyle.height(6).minWidth(60);
        return b;
    }

    public NodeBuilder badge(Component text) {
        return badge(text == null ? "" : text.getString());
    }

    public NodeBuilder badge(String text) {
        NodeBuilder b = leaf("badge").cls("badge");
        b.spec.text = text == null ? "" : text;
        return b;
    }

    public NodeBuilder skeleton(float width, float height) {
        NodeBuilder b = leaf("skeleton").cls("skeleton");
        b.spec.inlineStyle.width(width).height(height).radius(4);
        return b;
    }

    /** 空状态卡片：必须说明「为什么空、怎么办」，不能只留白。 */
    public NodeBuilder emptyState(String icon, String title, String hint, Runnable action, String actionLabel) {
        NodeBuilder b = container("empty-state").cls("empty-state");
        b.spec.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.COLUMN)
                .alignItems(Style.Align.CENTER).justifyContent(Style.Justify.CENTER).gap(6).padding(16);
        b.build(() -> {
            if (icon != null && !icon.isEmpty()) icon(icon).muted();
            text(title == null ? "" : title).fontSize(13);
            if (hint != null && !hint.isEmpty()) text(hint).muted().fontSize(11);
            if (action != null && actionLabel != null && !actionLabel.isEmpty()) {
                button(actionLabel, action).primary();
            }
        });
        return b;
    }

    public NodeBuilder dialog(Component title) {
        return dialog(title == null ? "" : title.getString());
    }

    public NodeBuilder dialog(String title) {
        NodeBuilder b = container("dialog").cls("dialog");
        b.spec.text = title == null ? "" : title;
        b.spec.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.COLUMN).padding(16).gap(12);
        return b;
    }

    /** 层级树控件。 */
    public <T> void tree(List<T> roots, Function<T, Object> keyFn, Function<T, String> labelFn,
                         Function<T, List<T>> childrenFn, UiState<java.util.Set<Object>> expanded, UiState<Object> selected) {
        com.gaodynasty.gdynworld.internal.client.uikit.widgets.EditorWidgets.buildTree(
                this, roots, keyFn, labelFn, childrenFn, expanded, selected);
    }

    /** 可排序表格控件。 */
    public <T> void table(List<com.gaodynasty.gdynworld.internal.client.uikit.widgets.EditorWidgets.TableColumn<T>> cols,
                          List<T> rows, Function<T, Object> keyFn, UiState<String> sortCol, UiState<Boolean> sortAsc) {
        com.gaodynasty.gdynworld.internal.client.uikit.widgets.EditorWidgets.buildTable(
                this, cols, rows, keyFn, sortCol, sortAsc);
    }

    /** 属性检查器（自动生成控件、支持多选混合、校验红字与统一撤销栈）。 */
    public void inspector(List<Field<?>> fields, EditHistory history, Runnable onMutated) {
        com.gaodynasty.gdynworld.internal.client.uikit.widgets.EditorWidgets.buildInspector(
                this, fields, history, onMutated);
    }

    /** 停靠分栏工作区。 */
    public void dock(Dock dock, UiState<Integer> revision) {
        com.gaodynasty.gdynworld.internal.client.uikit.dock.DockRenderer.render(this, dock, revision);
    }

    // ---- Batch 5: Preview, Color, Curve, Gradient, Code Editor & Node Graph ----

    /** 原版物品图标（含堆叠数量与悬停提示）。 */
    public NodeBuilder item(net.minecraft.world.item.ItemStack stack) {
        NodeBuilder b = leaf("item").cls("item");
        b.spec.itemStack = stack;
        b.spec.inlineStyle.width(20).height(20);
        return b;
    }

    /** 可拖动旋转与滚轮缩放的实体 3D 预览窗。 */
    public NodeBuilder entityPreview(net.minecraft.world.entity.LivingEntity entity,
                                     UiState<Float> yaw, UiState<Float> pitch, UiState<Float> zoom) {
        NodeBuilder b = leaf("entity-preview").cls("entity-preview");
        b.spec.previewEntity = entity;
        b.spec.previewYaw = yaw;
        b.spec.previewPitch = pitch;
        b.spec.previewZoom = zoom;
        b.spec.inlineStyle.minWidth(96).minHeight(120).radius(6);
        return b;
    }

    /** ARGB 颜色选择器（饱和度/明度色块 + 色相条 + 透明度条）。 */
    public NodeBuilder colorPicker(UiState<Integer> argb) {
        Objects.requireNonNull(argb, "argb");
        argb.get();
        NodeBuilder b = leaf("colorpicker").cls("colorpicker");
        b.spec.boundColor = argb;
        b.spec.focusable = true;
        b.spec.inlineStyle.minWidth(140).minHeight(110).radius(6);
        return b;
    }

    /** 曲线编辑器（左键加点/拖动，右键删点）。 */
    public NodeBuilder curveEditor(UiState<Curve> curve) {
        Objects.requireNonNull(curve, "curve");
        curve.get();
        NodeBuilder b = leaf("curve-editor").cls("curve-editor");
        b.spec.boundCurve = curve;
        b.spec.focusable = true;
        b.spec.inlineStyle.minWidth(160).minHeight(96).radius(6);
        return b;
    }

    /** 渐变编辑器（色条预览 + 可拖动色标）。 */
    public NodeBuilder gradientEditor(UiState<Gradient> gradient) {
        Objects.requireNonNull(gradient, "gradient");
        gradient.get();
        NodeBuilder b = leaf("gradient-editor").cls("gradient-editor");
        b.spec.boundGradient = gradient;
        b.spec.focusable = true;
        b.spec.inlineStyle.minWidth(160).minHeight(40).radius(4);
        return b;
    }

    /** 代码编辑器（行号、Java/GLSL 语法高亮、报错红线、滚动）。 */
    public NodeBuilder codeEditor(UiState<String> code, String language,
                                  List<com.gaodynasty.gdynworld.internal.client.uikit.widgets.CodeHighlighter.Diagnostic> diagnostics) {
        Objects.requireNonNull(code, "code");
        NodeBuilder b = leaf("code-editor").cls("code-editor");
        b.spec.boundText = code;
        b.spec.text = code.peek() == null ? "" : code.peek();
        b.spec.multiline = true;
        b.spec.codeLanguage = language == null ? "java" : language;
        b.spec.codeDiagnostics = diagnostics;
        b.spec.focusable = true;
        b.spec.inlineStyle.overflow(Style.Overflow.SCROLL).minWidth(200).minHeight(120).radius(6);
        return b;
    }

    /** 节点图画布（平移缩放、端口连线、分组框、小地图；只负责显示与编辑，不执行）。 */
    public NodeBuilder graphView(Graph graph, UiState<String> selectedNodeId) {
        Objects.requireNonNull(graph, "graph");
        if (selectedNodeId != null) selectedNodeId.get();
        NodeBuilder b = leaf("graph-view").cls("graph-view");
        b.spec.graphModel = graph;
        b.spec.graphSelectedId = selectedNodeId;
        b.spec.focusable = true;
        b.spec.inlineStyle.overflow(Style.Overflow.HIDDEN).minWidth(240).minHeight(160).radius(6);
        return b;
    }

    // ---- Batch 7: Timeline & Charts ----

    public record TimelineTrack(String id, String label, float delaySec, float durationSec, int color) {}

    /** 时间轴控件（每层一条色带 + 可点击/拖动的播放头，供特效与过场编辑器使用）。 */
    public NodeBuilder timeline(List<TimelineTrack> tracks, UiState<Float> playheadSec, float totalDurationSec) {
        Objects.requireNonNull(tracks, "tracks");
        if (playheadSec != null) playheadSec.get();
        NodeBuilder b = leaf("timeline").cls("timeline");
        b.spec.timelineTracks = tracks;
        b.spec.timelinePlayhead = playheadSec;
        b.spec.timelineDuration = Math.max(0.1f, totalDurationSec);
        b.spec.focusable = true;
        b.spec.inlineStyle.minWidth(220).minHeight(72).radius(6);
        return b;
    }

    /** 折线图。多条线、鼠标读数见 {@link Widgets#plot}。 */
    public NodeBuilder lineChart(String title, float[] values, float minY, float maxY, int lineColor) {
        return Widgets.plot(this, title, minY, maxY, new Widgets.Series(title, values == null ? new float[0] : values, lineColor | 0xFF000000));
    }

    @FunctionalInterface
    public interface OnSize { void sized(float w, float h); }

    /**
     * 自己画的控件，每帧调一次。没有自带大小，要写 {@code width}、{@code height} 或 {@code grow}。
     * 鼠标用 {@link NodeBuilder#onPointer}，键盘用 {@code focusable().onEvent(...)}；{@link Widgets} 里的都是这么写的。
     */
    public NodeBuilder canvas(Consumer<Paint> paint) {
        NodeBuilder b = leaf("canvas").cls("canvas");
        b.spec.paint = Objects.requireNonNull(paint, "paint");
        return b;
    }

    private static String formatNumber(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-6) return Long.toString(Math.round(v));
        String s = String.format(java.util.Locale.ROOT, "%.3f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    public NodeBuilder divider() {
        return leaf("divider").cls("divider");
    }

    public NodeBuilder spacer() {
        return leaf("spacer").grow();
    }

    /**
     * 虚拟滚动列表：仅构建可视区域内的行，支持万行不掉帧。
     * 每行必须通过 {@code keyFn} 提供唯一键，漏键在开发模式下会直接报错。
     */
    @SuppressWarnings("unchecked")
    public <T> NodeBuilder list(List<T> items, Function<T, Object> keyFn, int itemHeight, Consumer<T> rowBuilder) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(keyFn, "keyFn");
        Objects.requireNonNull(rowBuilder, "rowBuilder");
        NodeBuilder b = leaf("list").cls("list");
        b.spec.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.COLUMN).overflow(Style.Overflow.SCROLL);
        b.spec.virtualItems = items;
        b.spec.virtualKeyFn = (Function<Object, Object>) keyFn;
        b.spec.virtualItemHeight = Math.max(8, itemHeight);
        b.spec.virtualRowBuilder = (Consumer<Object>) rowBuilder;
        return b;
    }

    private NodeBuilder container(String type) {
        Reconciler.Spec spec = new Reconciler.Spec(type);
        currentSpecs().add(spec);
        return new NodeBuilder(spec);
    }

    private NodeBuilder leaf(String type) {
        Reconciler.Spec spec = new Reconciler.Spec(type);
        currentSpecs().add(spec);
        return new NodeBuilder(spec);
    }

    // ---- Internal reconciliation driver ----

    public static void rebuildScope(UiNode node, Runnable scopeBuilder) {
        List<Reconciler.Spec> specs = new ArrayList<>();
        Deque<List<Reconciler.Spec>> stack = ACTIVE_SPECS.get();
        stack.push(specs);
        StateTracker.pushScope(node);
        try {
            scopeBuilder.run();
        } finally {
            StateTracker.popScope();
            stack.pop();
        }
        List<UiNode> children = Reconciler.reconcile(node, specs, false);
        node.dirty &= ~UiNode.DIRTY_REBUILD;
        for (UiNode child : children) {
            if (child.scopeBuilder != null) {
                rebuildScope(child, child.scopeBuilder);
            } else if ("list".equals(child.type) && child.virtualItems != null) {
                rebuildVirtualList(child);
            }
        }
    }

    /** 根据当前滚动位置和可视高度，仅构建可见行（+2 行缓冲）。 */
    public static void rebuildVirtualList(UiNode listNode) {
        List<?> items = listNode.virtualItems;
        if (items == null) return;
        int total = items.size();
        int rowH = Math.max(8, listNode.virtualItemHeight);
        float viewH = listNode.box.h > 1f ? listNode.box.h : 240f;
        int first = Math.max(0, (int) Math.floor(listNode.scrollY / rowH) - 1);
        int visibleCount = (int) Math.ceil(viewH / rowH) + 3;
        int last = Math.min(total, first + visibleCount);
        listNode.virtualStartIndex = first;

        List<Reconciler.Spec> rowSpecs = new ArrayList<>(Math.max(0, last - first));
        for (int i = first; i < last; i++) {
            Object item = items.get(i);
            Object key = listNode.virtualKeyFn.apply(item);
            if (key == null) {
                throw new IllegalStateException("Virtual list keyFn returned null for item index " + i);
            }
            Reconciler.Spec rowSpec = new Reconciler.Spec("list-row");
            rowSpec.key = key;
            rowSpec.classes.add("list-row");
            rowSpec.inlineStyle.display(Style.Display.FLEX)
                    .direction(Style.Direction.ROW)
                    .height(rowH)
                    .width(Style.Length.percent(100));
            final Object capturedItem = item;
            final Consumer<Object> builder = listNode.virtualRowBuilder;
            rowSpec.scopeBuilder = () -> builder.accept(capturedItem);
            rowSpecs.add(rowSpec);
        }

        List<UiNode> rows = Reconciler.reconcile(listNode, rowSpecs, true);
        listNode.dirty &= ~UiNode.DIRTY_REBUILD;
        for (UiNode row : rows) {
            if (row.scopeBuilder != null) {
                rebuildScope(row, row.scopeBuilder);
            }
        }
    }

    /** 递归重建所有标脏的子节点（仅重建脏段）。 */
    public static int flushRebuilds(UiNode root) {
        if (!root.subtreeDirty) return 0;
        int count = 0;
        if ((root.dirty & UiNode.DIRTY_REBUILD) != 0) {
            if (root.scopeBuilder != null) {
                rebuildScope(root, root.scopeBuilder);
                return 1;
            } else if ("list".equals(root.type) && root.virtualItems != null) {
                rebuildVirtualList(root);
                return 1;
            }
        }
        for (UiNode c : root.children) {
            count += flushRebuilds(c);
        }
        return count;
    }

    // ---- Fluent NodeBuilder ----

    public final class NodeBuilder {
        final Reconciler.Spec spec;

        NodeBuilder(Reconciler.Spec spec) {
            this.spec = spec;
        }

        public NodeBuilder id(String id) { spec.id = id; return this; }
        public NodeBuilder key(Object key) { spec.key = key; return this; }
        public NodeBuilder cls(String cls) { if (cls != null && !cls.isEmpty()) spec.classes.add(cls); return this; }
        public NodeBuilder primary() { return cls("primary"); }
        public NodeBuilder muted() { return cls("muted"); }
        public NodeBuilder good() { return cls("good"); }
        public NodeBuilder warn() { return cls("warn"); }
        public NodeBuilder bad() { return cls("bad"); }
        public NodeBuilder accent() { return cls("accent"); }
        public NodeBuilder enabled(boolean v) { spec.enabled = v; return this; }
        public NodeBuilder placeholder(Component c) { spec.placeholder = c == null ? "" : c.getString(); return this; }
        public NodeBuilder placeholder(String s) { spec.placeholder = s == null ? "" : s; return this; }
        public NodeBuilder tooltip(Component c) { spec.tooltip = c == null ? "" : c.getString(); return this; }
        public NodeBuilder tooltip(String s) { spec.tooltip = s == null ? "" : s; return this; }
        public NodeBuilder error(Component c) { return error(c == null ? "" : c.getString()); }
        public NodeBuilder error(String msg) {
            spec.errorText = msg == null ? "" : msg;
            if (!spec.errorText.isEmpty()) spec.classes.add("error");
            return this;
        }
        public NodeBuilder fontSize(int px) { spec.inlineStyle.fontSize(px); return this; }

        public NodeBuilder width(float px) { spec.inlineStyle.width(px); return this; }
        public NodeBuilder widthPercent(float pct) { spec.inlineStyle.width(Style.Length.percent(pct)); return this; }
        public NodeBuilder height(float px) { spec.inlineStyle.height(px); return this; }
        public NodeBuilder heightPercent(float pct) { spec.inlineStyle.height(Style.Length.percent(pct)); return this; }
        public NodeBuilder minWidth(float px) { spec.inlineStyle.minWidth(px); return this; }
        public NodeBuilder maxWidth(float px) { spec.inlineStyle.maxWidth(px); return this; }
        public NodeBuilder minHeight(float px) { spec.inlineStyle.minHeight(px); return this; }
        public NodeBuilder maxHeight(float px) { spec.inlineStyle.maxHeight(px); return this; }
        public NodeBuilder gap(float px) { spec.inlineStyle.gap(px); return this; }
        public NodeBuilder padding(float all) { spec.inlineStyle.padding(all); return this; }
        public NodeBuilder padding(float x, float y) { spec.inlineStyle.padding(x, y); return this; }
        public NodeBuilder margin(float all) { spec.inlineStyle.margin(all); return this; }
        public NodeBuilder grow() { spec.inlineStyle.grow(1f); return this; }
        public NodeBuilder grow(float weight) { spec.inlineStyle.grow(weight); return this; }
        public NodeBuilder center() { spec.inlineStyle.alignItems(Style.Align.CENTER); return this; }
        public NodeBuilder wrap() { spec.inlineStyle.wrap(true); return this; }
        public NodeBuilder background(int argb) { spec.inlineStyle.background(argb); return this; }
        public NodeBuilder color(int argb) { spec.inlineStyle.color(argb); return this; }
        public NodeBuilder radius(float px) { spec.inlineStyle.radius(px); return this; }
        public NodeBuilder ellipsis() { spec.inlineStyle.ellipsis(true); return this; }
        public NodeBuilder style(Consumer<Style> fn) { fn.accept(spec.inlineStyle); return this; }
        public NodeBuilder onClick(Runnable r) { spec.onClick = r; return this; }
        public NodeBuilder onEvent(Consumer<UiEvent> h) { spec.onEvent = h; return this; }

        /** 点了文字里 {@code [button:名字 …]} 这种标记时先问它，返回 true 表示处理了，否则找脚本登记的动作。 */
        public NodeBuilder onTag(java.util.function.Predicate<com.gaodynasty.gdynworld.api.render.InlineText.Tag> h) { spec.onTag = h; return this; }

        /** 按住拖。拖过的这一下不算点击。 */
        public NodeBuilder onDrag(Consumer<Drag> h) { spec.onDrag = h; return this; }

        /** 文字原样显示，里面的方括号不当内联标记。别人写的字、代码用它。 */
        public NodeBuilder plain() { spec.text = com.gaodynasty.gdynworld.api.render.InlineText.escape(spec.text); return this; }

        /** 能拿到键盘焦点，按键从 {@link #onEvent} 来。 */
        public NodeBuilder focusable() { spec.focusable = true; return this; }

        /** 双击。单击的事照常先做。 */
        public NodeBuilder onDoubleClick(Runnable r) { spec.onDoubleClick = r; return this; }

        /** 鼠标停上来变成什么样。 */
        public NodeBuilder cursor(Cursor c) { spec.cursor = c; return this; }

        /** 鼠标按下、拖、松开、滚轮，按下马上就来。返回 true 表示用掉了。 */
        public NodeBuilder onPointer(java.util.function.Predicate<Pointer> h) { spec.pointer = h; return this; }

        /** 排版后大小变了告诉它，要按实际宽度决定放几列时用。 */
        public NodeBuilder onSize(OnSize h) { spec.onSize = h; return this; }
        /** 有文件拖到这个控件（或它里面）上。返回 false 就往外层找，最后给 {@link View#onFilesDrop}。 */
        public NodeBuilder onFiles(java.util.function.Predicate<List<DroppedFile>> h) { spec.onFiles = h; return this; }

        /** 第一次出现时从这么远的地方滑进来。 */
        public NodeBuilder enter(float dx, float dy) { spec.enterX = dx; spec.enterY = dy; return this; }

        public NodeBuilder tag(Object any) { spec.tag = any; return this; }

        /** 声明子节点段落（同时作为独立的响应式更新单元）。 */
        public void build(Runnable children) {
            spec.scopeBuilder = children;
        }
    }
}
