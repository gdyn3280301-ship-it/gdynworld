package com.gaodynasty.gdynworld.internal.client.uikit.debug;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Dock;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiBlueprint;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;

import java.util.List;

/**
 * 第 7 批可视化界面编辑器（四区停靠布局：左控件库、中实时画布、右属性面板、下 {@code .ui.json} 源码）。
 * 支持实时切换三套主题（暮色/浅色纸/原版方角）、超长文本压力测试，以及一键打开脚本可直接加载的 {@code .ui.json} 预览。
 */
public final class VisualUiEditorView extends View {
    private static final List<String> PALETTE = List.of("text", "button", "textfield", "toggle", "slider", "badge", "progress", "divider", "row", "column");

    private final UiBlueprint blueprint = new UiBlueprint();
    private final UiState<Integer> rev = state(0);
    private final UiState<String> activeTheme = state(Ui.theme());
    private final UiState<Boolean> stressLongText = state(false);
    private UiBlueprint.NodeDef selected;
    private final Dock dock;

    private static String text(String key) { return net.minecraft.network.chat.Component.translatable("ui.gdynworld.editor." + key).getString(); }

    public VisualUiEditorView() {
        blueprint.name = "shop_panel";
        blueprint.root.text = text("sample");
        blueprint.root.children.add(new UiBlueprint.NodeDef("text", text("welcome")));
        UiBlueprint.NodeDef btn = new UiBlueprint.NodeDef("button", text("buy"));
        btn.classes.add("primary");
        btn.bindClick = "buy";
        blueprint.root.children.add(btn);
        this.selected = btn;

        this.dock = new Dock(Dock.splitV(0.72f,
                Dock.splitH(0.22f, Dock.tabs("palette"),
                        Dock.splitH(0.65f, Dock.tabs("canvas"), Dock.tabs("props"))),
                Dock.tabs("json")));
        dock.panel("palette", text("palette"), this::buildPalette)
            .panel("canvas", text("canvas"), this::buildCanvas)
            .panel("props", text("props"), this::buildProps)
            .panel("json", ".ui.json", this::buildJsonPane);
    }

    @Override
    protected void build(Build ui) {
        rev.get();
        ui.window(text("title")).width(620).height(380).build(() -> {
            ui.row().widthPercent(100).gap(6).center().build(() -> {
                ui.segmented(activeTheme, Ui.themes(), s -> s).onEvent(ev -> Ui.setTheme(activeTheme.peek()));
                ui.checkbox(stressLongText, text("stress"));
                ui.spacer();
                ui.button(text("run"), () -> {
                    UiBlueprint loaded = Ui.loadJson(blueprint.toJson())
                            .bind("buy", () -> Ui.toast(text("ran"), Ui.ToastKind.GOOD));
                    Ui.open(loaded.toView());
                }).primary();
            });
            ui.divider();
            ui.column().widthPercent(100).grow().build(() -> ui.dock(dock, rev));
        });
    }

    private void buildPalette(Build ui) {
        ui.scroll().widthPercent(100).grow().gap(4).padding(6).build(() -> {
            for (String kind : PALETTE) {
                ui.button("+ " + kind, () -> {
                    UiBlueprint.NodeDef node = new UiBlueprint.NodeDef(kind, kind.equals("button") ? text("button") : (kind.equals("text") ? text("label") : ""));
                    blueprint.root.children.add(node);
                    selected = node;
                    rev.update(v -> v + 1);
                }).widthPercent(100);
            }
        });
    }

    private void buildCanvas(Build ui) {
        boolean stress = Boolean.TRUE.equals(stressLongText.get());
        ui.scroll().widthPercent(100).grow().padding(10).center().build(() -> {
            if (stress) {
                ui.text(text("long")).muted().fontSize(11);
            }
            blueprint.renderInto(ui, () -> {});
        });
    }

    private void buildProps(Build ui) {
        ui.scroll().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            if (selected == null) {
                ui.text(text("pick")).muted();
                return;
            }
            UiState<String> textSt = new UiState<>(selected.text == null ? "" : selected.text);
            UiState<String> clickSt = new UiState<>(selected.bindClick == null ? "" : selected.bindClick);
            ui.text(tr("ui.gdynworld.editor.type", selected.type)).fontSize(12);
            ui.text(text("text")).muted().fontSize(11);
            ui.textField(textSt).widthPercent(100).onEvent(ev -> {
                selected.text = textSt.peek();
                rev.update(v -> v + 1);
            });
            ui.text(text("bind")).muted().fontSize(11);
            ui.textField(clickSt).widthPercent(100).onEvent(ev -> {
                selected.bindClick = clickSt.peek();
                rev.update(v -> v + 1);
            });
            ui.button(text("delete"), () -> {
                blueprint.root.children.remove(selected);
                selected = blueprint.root.children.isEmpty() ? null : blueprint.root.children.get(0);
                rev.update(v -> v + 1);
            });
        });
    }

    private void buildJsonPane(Build ui) {
        UiState<String> json = new UiState<>(blueprint.toJson());
        ui.codeEditor(json, "java", List.of()).widthPercent(100).grow();
    }
}
