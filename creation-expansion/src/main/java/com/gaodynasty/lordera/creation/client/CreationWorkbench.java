package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Dock;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 创造附属 · 工作台与 NPC 可视化编辑器。
 */
public final class CreationWorkbench extends View {
    private static final String PREFIX = "gui.lordera_creation.workbench.";
    private static final List<String> NPC_TABS = List.of("stats", "display", "inventory", "blueprint", "tree");
    private static final List<String> WORKBENCH_TABS = List.of("preview", "tree");

    private final boolean npcMode;
    private final UiState<Integer> rev = state(0);
    private final UiState<String> activeTab;
    private final UiState<String> panelTitle = state(text("sample_title").getString());
    private final UiState<String> buttonText = state(text("sample_button").getString());
    private final UiState<String> previewResult = state("");

    private final NpcStatsView statsView;
    private final NpcDisplayView displayView;
    private final NpcInventoryView inventoryView;
    private final NpcBlueprintView blueprintView;
    private final NpcTreeView treeView;
    private final Dock dock;

    private CreationWorkbench(@Nullable GdynNpc npc) {
        this.npcMode = npc != null;
        this.activeTab = state(npcMode ? "stats" : "preview");
        Runnable bump = () -> rev.update(v -> v + 1);
        this.statsView = npcMode ? new NpcStatsView(bump) : null;
        this.displayView = npcMode ? new NpcDisplayView(bump) : null;
        this.inventoryView = npcMode ? new NpcInventoryView(bump) : null;
        this.blueprintView = npcMode ? new NpcBlueprintView(bump) : null;
        this.treeView = new NpcTreeView(bump);

        this.dock = new Dock(Dock.splitH(0.70f, Dock.tabs("main"), Dock.tabs("inspector"))).remember("workbench");
        dock.panel("main", npcMode ? npc.getDisplayName().getString() : text("preview").getString(), this::buildMainPane)
            .panel("inspector", text("properties").getString(), this::buildInspectorPane);

        treeView.inspectNpc(npc);
        if (npc != null) {
            statsView.inspectNpc(npc);
            displayView.inspectNpc(npc);
            inventoryView.inspectNpc(npc);
            blueprintView.inspectNpc(npc);
        }
    }

    public static void openAgent() {
        if (Minecraft.getInstance().player == null) return;
        com.gaodynasty.lordera.creation.ai.ClientAgent.select();
        com.gaodynasty.lordera.creation.api.hub.Hub.open("agent");
    }

    public static void open(@Nullable GdynNpc npc) {
        Ui.open(new CreationWorkbench(npc));
    }

    @Override
    protected void onTick() {
        String tab = activeTab.peek();
        if (npcMode) {
            statsView.tick("stats".equals(tab));
            displayView.tick("display".equals(tab));
            inventoryView.tick("inventory".equals(tab));
        }
        treeView.tick("tree".equals(tab));
    }

    @Override
    protected void build(Build ui) {
        ui.window(text("title")).width(860).height(500).build(() -> {
            ui.row().widthPercent(100).gap(8).center().build(() -> {
                List<String> tabs = npcMode ? NPC_TABS : WORKBENCH_TABS;
                ui.tabs(activeTab, tabs, this::tabLabel).grow();
            });
            ui.divider();
            ui.column().widthPercent(100).grow().build(() -> ui.dock(dock, rev));
        });
    }

    private void buildMainPane(Build ui) {
        rev.get();
        String tab = activeTab.get();
        if (npcMode) {
            switch (tab) {
                case "stats" -> statsView.buildMain(ui);
                case "display" -> displayView.buildMain(ui);
                case "inventory" -> {
                    inventoryView.onSelected();
                    inventoryView.buildMain(ui);
                }
                case "blueprint" -> blueprintView.buildMain(ui);
                case "tree" -> treeView.buildMain(ui);
                default -> statsView.buildMain(ui);
            }
            return;
        }
        if ("tree".equals(tab)) {
            treeView.buildMain(ui);
            return;
        }
        ui.column().widthPercent(100).grow().gap(8).padding(10).build(() -> {
            ui.button(com.gaodynasty.lordera.creation.ai.ClientAgent.label("title"), CreationWorkbench::openAgent).primary();
            ui.column().width(180).padding(8).gap(6).build(() -> {
                ui.text(panelTitle.get()).fontSize(13);
                ui.button(buttonText.get(), () -> previewResult.set(text("preview_clicked").getString()));
                ui.text(previewResult.get()).muted();
            });
            ui.button(text("reset"), () -> {
                panelTitle.set(text("sample_title").getString());
                buttonText.set(text("sample_button").getString());
                previewResult.set("");
            });
        });
    }

    private void buildInspectorPane(Build ui) {
        rev.get();
        String tab = activeTab.get();
        if (npcMode) {
            switch (tab) {
                case "stats" -> statsView.buildInspector(ui);
                case "display" -> displayView.buildInspector(ui);
                case "inventory" -> inventoryView.buildInspector(ui);
                case "blueprint" -> blueprintView.buildInspector(ui);
                case "tree" -> treeView.buildInspector(ui);
                default -> statsView.buildInspector(ui);
            }
            return;
        }
        if ("tree".equals(tab)) {
            treeView.buildInspector(ui);
            return;
        }
        ui.column().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            ui.text(text("title_field")).muted().fontSize(11);
            ui.textField(panelTitle).widthPercent(100);
            ui.text(text("button_field")).muted().fontSize(11);
            ui.textField(buttonText).widthPercent(100);
        });
    }

    private String tabLabel(String id) {
        return switch (id) {
            case "stats" -> Component.translatable("gui.lordera_creation.editor.stats").getString();
            case "display" -> Component.translatable("gui.lordera_creation.editor.display").getString();
            case "inventory" -> Component.translatable("gui.lordera_creation.editor.inventory").getString();
            case "blueprint" -> Component.translatable("gui.lordera_creation.blueprint.tab").getString();
            case "tree" -> Component.translatable("gui.lordera_creation.tree.title").getString();
            default -> text("preview").getString();
        };
    }

    private static Component text(String key) {
        return Component.translatable(PREFIX + key);
    }
}
