package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

public final class CreationWorkbench extends Editor {
    private static final String PREFIX = "gui.lordera_creation.workbench.";
    private static final ResourceLocation WINDOW_ID =
            ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "workbench");

    private static final ResourceLocation NPC_WINDOW_ID =
            ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "npc_editor");
    private final NpcStatsView stats;
    private final NpcDisplayView displayView;
    private final NpcInventoryView inventoryView;
    private final NpcBlueprintView blueprintView;

    private final String defaultTitle = text("sample_title").getString();
    private final String defaultButton = text("sample_button").getString();
    private final Label previewTitle = new Label();
    private final Label previewResult = new Label();
    private final Button previewButton = new Button().setOnClick(event -> previewResult.setValue(text("preview_clicked")));
    private String panelTitle = defaultTitle;
    private String buttonText = defaultButton;
    private boolean primaryInspector;
    private int activeNpcTab = 0; // 0=stats, 1=display, 2=inventory, 3=blueprint, 4=tree
    private final NpcTreeView treeView = new NpcTreeView(inspectorView, () -> { primaryInspector = false; activeNpcTab = 4; }, () -> primaryInspector);

    private CreationWorkbench(boolean npcMode) {
        removeUnusedPane(leftWindow);
        removeUnusedPane(bottomWindow);

        inspectorView.setCanRemove(false);
        stats = npcMode ? new NpcStatsView() : null;
        displayView = npcMode ? new NpcDisplayView() : null;
        inventoryView = npcMode ? new NpcInventoryView() : null;
        blueprintView = npcMode ? new NpcBlueprintView(inspectorView, () -> { primaryInspector = false; activeNpcTab = 3; }) : null;
        if (stats != null) {
            placeView(stats, () -> centerWindow.getLeftTop());
            placeView(displayView, () -> centerWindow.getLeftTop());
            placeView(inventoryView, () -> centerWindow.getLeftTop());
            placeView(blueprintView, () -> centerWindow.getLeftTop());
            placeView(treeView, () -> centerWindow.getLeftTop());
            stats.addEventListener(UIEvents.TICK, event -> {
                var container = stats.getViewContainer();
                if (container == null) return;
                if (container.isViewSelected(stats) && activeNpcTab != 0) {
                    primaryInspector = true;
                    activeNpcTab = 0;
                    stats.showInspector(inspectorView);
                } else if (container.isViewSelected(displayView) && activeNpcTab != 1) {
                    primaryInspector = false;
                    activeNpcTab = 1;
                    displayView.showInspector(inspectorView);
                } else if (container.isViewSelected(inventoryView) && activeNpcTab != 2) {
                    primaryInspector = false;
                    activeNpcTab = 2;
                    inventoryView.showInspector(inspectorView);
                } else if (container.isViewSelected(blueprintView) && activeNpcTab != 3) {
                    primaryInspector = false;
                    activeNpcTab = 3;
                    blueprintView.showInspector();
                }
            });
            return;
        }

        var sample = new UIElement()
                .layout(layout -> layout.width(150).paddingAll(8).gapAll(6).flexDirection(FlexDirection.COLUMN))
                .style(style -> style.background(Sprites.BORDER))
                .addChildren(previewTitle, previewButton, previewResult);
        var reset = new Button().setText(text("reset")).setOnClick(event -> reset());
        reset.layout(layout -> layout.width(56));
        var preview = new View(PREFIX + "preview");
        preview.setCanRemove(false);
        preview.layout(layout -> layout.paddingAll(10).gapAll(8).flexDirection(FlexDirection.COLUMN));
        preview.addEventListener(UIEvents.TICK, event -> {
            var container = preview.getViewContainer();
            if (!primaryInspector && container != null && container.isViewSelected(preview)) {
                showPreviewProperties();
            }
        });
        var assistant = new Button().setText(com.gaodynasty.lordera.creation.ai.ClientAgent.label("title"))
                .setOnClick(e -> openAgent());
        assistant.layout(l -> l.width(110).height(20));
        preview.addChildren(assistant, sample, reset);
        placeView(preview, () -> centerWindow.getLeftTop());
        placeView(treeView, () -> centerWindow.getLeftTop());

        reset();
    }

    public static void openAgent() {
        if (net.minecraft.client.Minecraft.getInstance().player == null) return;
        com.gaodynasty.lordera.creation.ai.ClientAgent.select();
        AgentView.open();
    }

    static void open(@Nullable GdynNpc npc) {
        var window = EditorWindow.open(npc == null ? WINDOW_ID : NPC_WINDOW_ID, () -> new CreationWorkbench(npc != null));
        if (window.getCurrentEditor() instanceof CreationWorkbench workbench) {
            workbench.treeView.inspectNpc(npc);
            if (npc != null && workbench.stats != null) {
                workbench.stats.inspectNpc(npc);
                if (workbench.displayView != null) workbench.displayView.inspectNpc(npc);
                if (workbench.inventoryView != null) workbench.inventoryView.inspectNpc(npc);
                if (workbench.blueprintView != null) workbench.blueprintView.inspectNpc(npc);
            }
        }
        window.hostAsScreen();
    }

    @Override
    protected Editor createNewEditorInstance() {
        return new CreationWorkbench(stats != null);
    }

    @Override
    public Component getTitle() {
        return text("title");
    }

    @Override
    protected void onPrepareHistoryView() {}

    @Override
    protected void onPrepareResourceView() {}

    private static void removeUnusedPane(SplittableWindow pane) {
        pane.setDisplay(false);
        pane.getParentWindow().removeSplitWindow(pane);
    }

    private void reset() {
        panelTitle = defaultTitle;
        buttonText = defaultButton;
        previewTitle.setValue(Component.literal(panelTitle));
        previewButton.setText(Component.literal(buttonText));
        previewResult.setValue(text("preview_idle"));
        showPreviewProperties();
    }

    private void showPreviewProperties() {
        primaryInspector = true;
        inspectorView.inspect(IConfigurable.create(group -> group.addConfigurators(
                new StringConfigurator(PREFIX + "title_field", () -> panelTitle, value -> {
                    panelTitle = value;
                    previewTitle.setValue(Component.literal(value));
                }, defaultTitle, false).setTextValidator(value -> value.length() <= 28),
                new StringConfigurator(PREFIX + "button_field", () -> buttonText, value -> {
                    buttonText = value;
                    previewButton.setText(Component.literal(value));
                }, defaultButton, false).setTextValidator(value -> value.length() <= 18))));
    }

    private static Component text(String key) {
        return Component.translatable(PREFIX + key);
    }
}
