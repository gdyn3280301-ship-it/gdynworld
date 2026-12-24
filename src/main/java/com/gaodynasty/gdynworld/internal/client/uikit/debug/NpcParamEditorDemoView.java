package com.gaodynasty.gdynworld.internal.client.uikit.debug;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Dock;
import com.gaodynasty.gdynworld.api.ui.EditHistory;
import com.gaodynasty.gdynworld.api.ui.Field;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiCommand;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;

import java.util.List;
import java.util.Set;

/**
 * 第 3 批验收示例：「改 NPC 参数」小型编辑器工具。
 * 演示 Dock 停靠布局（含布局记忆/重置）、层级树、属性检查器（校验 + 统一撤销栈）、命令面板（Ctrl+P）与调试检查器（Ctrl+Shift+I）。
 */
public final class NpcParamEditorDemoView extends View {
    public record NpcEntry(String id, String name, List<NpcEntry> children) {
        public static final class Stats {
            public String displayName;
            public double maxHealth = 20.0;
            public double moveSpeed = 1.0;
            public boolean invincible = false;
            public String role = "Guard";
            public Stats(String name) { this.displayName = name; }
        }
    }

    private static String rememberedLayout = null;

    private final List<NpcEntry> roots = List.of(
            new NpcEntry("squad_a", tr("ui.gdynworld.npc_demo.squad_a").getString(), List.of(
                    new NpcEntry("npc_1", tr("ui.gdynworld.npc_demo.heavy").getString(), List.of()),
                    new NpcEntry("npc_2", tr("ui.gdynworld.npc_demo.archer").getString(), List.of())
            )),
            new NpcEntry("squad_b", tr("ui.gdynworld.npc_demo.squad_b").getString(), List.of(
                    new NpcEntry("npc_3", tr("ui.gdynworld.npc_demo.smith").getString(), List.of())
            ))
    );

    private final NpcEntry.Stats stats = new NpcEntry.Stats(tr("ui.gdynworld.npc_demo.heavy").getString());
    private final EditHistory history = new EditHistory();
    private final UiState<Set<Object>> expanded = state(Set.of("squad_a", "squad_b"));
    private final UiState<Object> selected = state("npc_1");
    private final UiState<Integer> dockRev = state(0);
    private final UiState<Integer> inspectorRev = state(0);
    private final Dock dock;

    public NpcParamEditorDemoView() {
        this.dock = new Dock(Dock.splitH(0.35f, Dock.tabs("hierarchy"), Dock.tabs("inspector", "history")));
        if (rememberedLayout != null) {
            dock.restoreLayout(rememberedLayout);
        }
        dock.panel("hierarchy", tr("ui.gdynworld.npc_demo.tree").getString(), this::buildHierarchy)
            .panel("inspector", tr("ui.gdynworld.npc_demo.props").getString(), this::buildInspector)
            .panel("history", tr("ui.gdynworld.npc_demo.history").getString(), this::buildHistory);
        history.onChange(() -> inspectorRev.update(v -> v + 1));
    }

    @Override
    protected EditHistory history() {
        return history;
    }

    @Override
    protected List<UiCommand> commands() {
        return List.of(
                new UiCommand("undo", tr("ui.gdynworld.npc_demo.undo_last").getString(), "cx undo", "Ctrl+Z", history::undo),
                new UiCommand("redo", tr("ui.gdynworld.npc_demo.redo").getString(), "cz redo", "Ctrl+Y", history::redo),
                new UiCommand("reset_layout", tr("ui.gdynworld.npc_demo.reset").getString(), "hfmr layout reset", "", () -> {
                    dock.resetLayout();
                    rememberedLayout = null;
                    dockRev.update(v -> v + 1);
                    Ui.toast(tr("ui.gdynworld.npc_demo.reset_done").getString(), Ui.ToastKind.INFO);
                }),
                new UiCommand("save_layout", tr("ui.gdynworld.npc_demo.save").getString(), "bc layout save", "", () -> {
                    rememberedLayout = dock.serializeLayout();
                    Ui.toast(tr("ui.gdynworld.npc_demo.saved").getString(), Ui.ToastKind.GOOD);
                })
        );
    }

    @Override
    protected void onUnmount() {
        rememberedLayout = dock.serializeLayout();
    }

    @Override
    protected void build(Build ui) {
        ui.window(tr("ui.gdynworld.npc_demo.title").getString()).width(520).height(340).build(() -> {
            ui.row().gap(6).center().build(() -> {
                inspectorRev.get();
                ui.button(tr("ui.gdynworld.npc_demo.undo").getString(), history::undo).enabled(history.canUndo());
                ui.button(tr("ui.gdynworld.npc_demo.redo").getString(), history::redo).enabled(history.canRedo());
                ui.spacer();
                ui.text(tr("ui.gdynworld.npc_demo.hint").getString()).muted().fontSize(11);
            });
            ui.divider();
            ui.column().widthPercent(100).grow().build(() -> ui.dock(dock, dockRev));
        });
    }

    private void buildHierarchy(Build ui) {
        ui.tree(roots, NpcEntry::id, NpcEntry::name, NpcEntry::children, expanded, selected);
    }

    private void buildInspector(Build ui) {
        inspectorRev.get();
        List<Field<?>> fields = List.of(
                Field.text(tr("ui.gdynworld.npc_demo.name").getString(), () -> stats.displayName, v -> stats.displayName = v)
                        .validate(v -> v == null || v.isBlank() ? tr("ui.gdynworld.npc_demo.name_empty").getString() : null),
                Field.number(tr("ui.gdynworld.npc_demo.health").getString(), () -> stats.maxHealth, v -> stats.maxHealth = v)
                        .range(1, 500).step(1).hint(tr("ui.gdynworld.npc_demo.health_hint").getString()),
                Field.number(tr("ui.gdynworld.npc_demo.speed").getString(), () -> stats.moveSpeed, v -> stats.moveSpeed = v)
                        .range(0.1, 3.0).step(0.1),
                Field.bool(tr("ui.gdynworld.npc_demo.god").getString(), () -> stats.invincible, v -> stats.invincible = v),
                Field.choice(tr("ui.gdynworld.npc_demo.role").getString(), () -> stats.role, v -> stats.role = v, List.of("Guard", "Archer", "Smith", "Scout"))
        );
        ui.inspector(fields, history, () -> inspectorRev.update(v -> v + 1));
    }

    private void buildHistory(Build ui) {
        inspectorRev.get();
        ui.column().padding(8).gap(6).build(() -> {
            ui.text(tr("ui.gdynworld.npc_demo.steps", history.cursor(), history.size()).getString());
            ui.text(tr("ui.gdynworld.npc_demo.next_undo", (history.canUndo() ? history.nextUndoLabel() : tr("ui.gdynworld.npc_demo.none").getString())).getString()).muted();
            ui.text(tr("ui.gdynworld.npc_demo.next_redo", (history.canRedo() ? history.nextRedoLabel() : tr("ui.gdynworld.npc_demo.none").getString())).getString()).muted();
        });
    }
}
