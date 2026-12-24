package com.gaodynasty.gdynworld.api.ui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 声明式 {@code .ui.json} 界面蓝图（纯数据，不含任何代码）：
 * <p>可视化界面编辑器导出的 {@code .ui.json} 可被脚本一行加载并绑定回调：
 * <pre>{@code
 * Ui.open(UiBlueprint.fromJson(json).bind("buy", this::buy).toView());
 * }</pre>
 */
public final class UiBlueprint {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class NodeDef {
        public String type = "column";
        public String id = "";
        public List<String> classes = new ArrayList<>();
        public String text = "";
        public Float width;
        public Float height;
        public Float gap;
        public Float padding;
        public Boolean grow;
        public String bindClick = "";
        public String bindText = "";
        public String bindBool = "";
        public String bindNumber = "";
        public List<NodeDef> children = new ArrayList<>();

        public NodeDef() {}

        public NodeDef(String type, String text) {
            this.type = type;
            this.text = text == null ? "" : text;
        }
    }

    public String name = "untitled";
    public NodeDef root = new NodeDef("window", "New Window");

    private transient final Map<String, Runnable> clickBindings = new LinkedHashMap<>();
    private transient final Map<String, UiState<String>> textBindings = new LinkedHashMap<>();
    private transient final Map<String, UiState<Boolean>> boolBindings = new LinkedHashMap<>();
    private transient final Map<String, UiState<Double>> numberBindings = new LinkedHashMap<>();

    public UiBlueprint() {
        root.width = 320f;
        root.height = 220f;
        root.gap = 8f;
        root.padding = 12f;
    }

    public UiBlueprint bind(String actionName, Runnable action) {
        if (actionName != null && action != null) clickBindings.put(actionName, action);
        return this;
    }

    public UiBlueprint bindText(String name, UiState<String> state) {
        if (name != null && state != null) textBindings.put(name, state);
        return this;
    }

    public UiBlueprint bindBool(String name, UiState<Boolean> state) {
        if (name != null && state != null) boolBindings.put(name, state);
        return this;
    }

    public UiBlueprint bindNumber(String name, UiState<Double> state) {
        if (name != null && state != null) numberBindings.put(name, state);
        return this;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static UiBlueprint fromJson(String json) {
        UiBlueprint bp = GSON.fromJson(json, UiBlueprint.class);
        if (bp == null) bp = new UiBlueprint();
        if (bp.root == null) bp.root = new NodeDef("window", bp.name);
        return bp;
    }

    /** 将此蓝图直接包装为可打开的 {@link View}（支持脚本直接 {@code Ui.open(bp.toView())}）。 */
    public View toView() {
        return new View() {
            @Override protected void build(Build ui) {
                emit(ui, root, this::close);
            }
        };
    }

    public void renderInto(Build ui, Runnable onClose) {
        emit(ui, root, onClose);
    }

    private void emit(Build ui, NodeDef n, Runnable onClose) {
        if (n == null) return;
        Runnable click = resolveClick(n.bindClick, onClose);
        Build.NodeBuilder b = switch (n.type == null ? "box" : n.type) {
            case "window" -> ui.window(n.text);
            case "row" -> ui.row();
            case "column" -> ui.column();
            case "stack" -> ui.stack();
            case "scroll" -> ui.scroll();
            case "text" -> ui.text(n.text);
            case "button" -> ui.button(n.text, click);
            case "badge" -> ui.badge(n.text);
            case "divider" -> ui.divider();
            case "spacer" -> ui.spacer();
            case "progress" -> ui.progress(0.5);
            case "textfield" -> ui.textField(textBindings.computeIfAbsent(n.bindText, k -> new UiState<>(n.text)));
            case "toggle" -> ui.toggle(boolBindings.computeIfAbsent(n.bindBool, k -> new UiState<>(false)));
            case "slider" -> ui.slider(numberBindings.computeIfAbsent(n.bindNumber, k -> new UiState<>(50.0)), 0, 100, 1);
            default -> ui.box();
        };
        if (n.id != null && !n.id.isEmpty()) b.id(n.id);
        if (n.classes != null) for (String c : n.classes) b.cls(c);
        if (n.width != null) b.width(n.width);
        if (n.height != null) b.height(n.height);
        if (n.gap != null) b.gap(n.gap);
        if (n.padding != null) b.padding(n.padding);
        if (Boolean.TRUE.equals(n.grow)) b.grow();

        if (n.children != null && !n.children.isEmpty()) {
            b.build(() -> {
                for (NodeDef child : n.children) {
                    emit(ui, child, onClose);
                }
            });
        }
    }

    private Runnable resolveClick(String key, Runnable onClose) {
        if (key == null || key.isEmpty()) return () -> {};
        if ("close".equals(key)) return onClose != null ? onClose : () -> {};
        return clickBindings.getOrDefault(key, () -> {});
    }
}
