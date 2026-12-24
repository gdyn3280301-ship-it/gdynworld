package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Graph;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.lordera.creation.blueprint.BlueprintCodegen;
import com.gaodynasty.lordera.creation.blueprint.BlueprintGraph;
import com.gaodynasty.lordera.creation.blueprint.BlueprintNodes;
import com.gaodynasty.lordera.creation.blueprint.BlueprintService;
import com.gaodynasty.lordera.creation.blueprint.BlueprintText;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 创造附属 · UE 风格 NPC 蓝图可视化编辑器页签（自有 UIKit {@link Graph} + {@code ui.graphView} 实现）。
 */
final class NpcBlueprintView {
    private static final String PREFIX = "gui.lordera_creation.blueprint.";

    private final Runnable onChanged;
    private final BlueprintService service;

    private BlueprintGraph bpGraph = BlueprintGraph.sample("npc_counter_bp");
    private Graph uiGraph = new Graph();
    private float viewW = 300, viewH = 200;
    private boolean fitted;
    private final UiState<String> idState = new UiState<>(bpGraph.id);
    private final UiState<String> selectedNodeId = new UiState<>(null);
    private final UiState<Boolean> paletteOpen = new UiState<>(false);
    private final UiState<Boolean> showCode = new UiState<>(false);
    private String statusMessage = text("hint").getString();

    NpcBlueprintView(Runnable onChanged) {
        this(onChanged, BlueprintService.localDefault());
    }

    NpcBlueprintView(Runnable onChanged, BlueprintService service) {
        this.onChanged = onChanged;
        this.service = service;
        syncToUiGraph();
    }

    void inspectNpc(@Nullable GdynNpc target) {
        if (target != null) {
            String suggested = BlueprintGraph.sanitizeId("npc_" + target.getUUID().toString().substring(0, 6));
            bpGraph = service.loadOrSample(suggested);
            idState.set(bpGraph.id);
            selectedNodeId.set(bpGraph.nodes.isEmpty() ? null : bpGraph.nodes.get(0).id);
            syncToUiGraph();
            notifyChanged();
        }
    }

    void buildMain(Build ui) {
        ui.column().widthPercent(100).grow().gap(5).padding(6).build(() -> {
            // Toolbar
            ui.row().widthPercent(100).gap(4).center().wrap().build(() -> {
                ui.textField(idState).placeholder(text("id")).width(110);
                ui.button(text("add_node"), () -> paletteOpen.set(!Boolean.TRUE.equals(paletteOpen.peek())));
                ui.iconButton("save", this::saveGraph).tooltip(text("save"));
                ui.iconButton("folder", this::loadGraph).tooltip(text("load"));
                ui.button(text("compile"), this::compileAndReload).primary();
                ui.iconButton("trash", this::deleteSelectedNode).tooltip(text("delete"));
                ui.button(text("fit"), () -> {
                    uiGraph.autoLayoutLayered(44f, 18f);
                    uiGraph.fit(viewW, viewH);
                    syncPositionsBack();
                    notifyChanged();
                });
            });

            // Workspace: optional left node palette + GraphView canvas
            ui.row().widthPercent(100).grow().gap(6).build(() -> {
                if (Boolean.TRUE.equals(paletteOpen.get())) {
                    ui.scroll().width(140).heightPercent(100).gap(3).padding(4).build(() -> {
                        for (BlueprintNodes.Def def : BlueprintNodes.all()) {
                            ui.button("+ " + BlueprintText.title(def), () -> {
                                float x = 40 + (bpGraph.nodes.size() % 4) * 185;
                                float y = 30 + (bpGraph.nodes.size() / 4) * 125;
                                syncPositionsBack();
                                BlueprintGraph.Node created = bpGraph.addNode(def.type(), x, y);
                                selectedNodeId.set(created.id);
                                showCode.set(false);
                                syncToUiGraph();
                                notifyChanged();
                            }).widthPercent(100);
                        }
                    });
                }
                ui.graphView(uiGraph, selectedNodeId).grow().heightPercent(100).onSize((w, h) -> {
                    viewW = w;
                    viewH = h;
                    if (!fitted) uiGraph.fit(w, h);
                    fitted = true;
                });
            });

            ui.text(statusMessage).muted().fontSize(11).ellipsis();
        });
    }

    void buildInspector(Build ui) {
        if (Boolean.TRUE.equals(showCode.get())) {
            String src = BlueprintCodegen.generate(bpGraph).source();
            UiState<String> codeState = new UiState<>(src);
            ui.column().widthPercent(100).grow().gap(6).padding(8).build(() -> {
                ui.row().widthPercent(100).center().build(() -> {
                    ui.text(text("code")).fontSize(12).grow();
                    ui.button(text("node_page"), () -> showCode.set(false));
                });
                ui.codeEditor(codeState, "java", List.of()).widthPercent(100).grow();
            });
            return;
        }
        String sel = selectedNodeId.get();
        BlueprintGraph.Node n = sel == null ? null : bpGraph.findNode(sel);
        ui.scroll().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            if (n == null) {
                ui.text(text("hint")).muted();
                return;
            }
            BlueprintNodes.Def def = BlueprintNodes.get(n.type);
            ui.text(def != null ? BlueprintText.title(def) : n.type).plain().fontSize(13);
            ui.text("ID: " + n.id).muted().fontSize(11);
            if (def != null) {
                for (BlueprintNodes.Pin p : def.inputs()) {
                    if (p.type() == BlueprintNodes.PinType.EXEC) continue;
                    String cur = n.values.getOrDefault(p.id(), p.defaultValue());
                    UiState<String> ps = new UiState<>(cur);
                    ui.column().key("bp:" + n.id + ":" + p.id()).widthPercent(100).gap(2).build(() -> {
                        ui.text(BlueprintText.pin(def, p)).muted().fontSize(11);
                        ui.textField(ps).widthPercent(100).onEvent(ev -> {
                            String v = ps.peek();
                            if (v != null) n.values.put(p.id(), v);
                        });
                    });
                }
            }
        });
    }

    private void syncToUiGraph() {
        Graph g = new Graph();
        for (BlueprintGraph.Node bn : bpGraph.nodes) {
            BlueprintNodes.Def def = BlueprintNodes.get(bn.type);
            String title = def != null ? BlueprintText.title(def) : bn.type;
            int color = def != null ? def.category().headerColor : 0xFF6C9EF8;
            Graph.Node gn = g.addNode(bn.id, title, bn.type, color);
            gn.x = bn.x;
            gn.y = bn.y;
            if (def != null) {
                for (BlueprintNodes.Pin pin : def.inputs()) {
                    gn.in(pin.id(), BlueprintText.pin(def, pin), pin.type().name(), pin.type().color);
                }
                for (BlueprintNodes.Pin pin : def.outputs()) {
                    gn.out(pin.id(), BlueprintText.pin(def, pin), pin.type().name(), pin.type().color);
                }
            }
        }
        for (BlueprintGraph.Wire w : bpGraph.wires) {
            g.connect(w.fromNode, w.fromPin, w.toNode, w.toPin);
        }
        g.onConnect = (from, to) -> bpGraph.connect(from.node().id, from.port().id(), to.node().id, to.port().id());
        g.onChanged = this::takeWires;
        g.panX = uiGraph.panX;
        g.panY = uiGraph.panY;
        g.setZoom(uiGraph.zoom);
        this.uiGraph = g;
    }

    /** 玩家在图上接线、拔线以后写回蓝图。一个执行出口只能接一根，蓝图那边顶掉的线图上也要去掉。 */
    private void takeWires() {
        syncPositionsBack();
        bpGraph.wires.removeIf(w -> uiGraph.edges().stream().noneMatch(e -> e.fromNode().equals(w.fromNode) && e.fromPort().equals(w.fromPin)
                && e.toNode().equals(w.toNode) && e.toPort().equals(w.toPin)));
        syncToUiGraph();
        notifyChanged();
    }

    private void syncPositionsBack() {
        for (BlueprintGraph.Node bn : bpGraph.nodes) {
            Graph.Node gn = uiGraph.node(bn.id);
            if (gn != null) {
                bn.x = gn.x;
                bn.y = gn.y;
            }
        }
    }

    private void deleteSelectedNode() {
        String sel = selectedNodeId.peek();
        if (sel == null) return;
        syncPositionsBack();
        bpGraph.removeNode(sel);
        selectedNodeId.set(null);
        syncToUiGraph();
        notifyChanged();
    }

    private void saveGraph() {
        try {
            syncPositionsBack();
            bpGraph.id = BlueprintGraph.sanitizeId(idState.peek() == null ? "" : idState.peek());
            idState.set(bpGraph.id);
            String savedName = service.save(bpGraph);
            statusMessage = BlueprintText.of("saved", savedName).getString();
        } catch (Exception ex) {
            statusMessage = BlueprintText.of("save_failed", ex.getMessage()).getString();
        }
        notifyChanged();
    }

    private void loadGraph() {
        try {
            String id = BlueprintGraph.sanitizeId(idState.peek() == null ? "" : idState.peek());
            bpGraph = service.load(id);
            fitted = false;
            idState.set(bpGraph.id);
            selectedNodeId.set(bpGraph.nodes.isEmpty() ? null : bpGraph.nodes.get(0).id);
            syncToUiGraph();
            statusMessage = BlueprintText.of("loaded", bpGraph.id).getString();
        } catch (Exception ex) {
            statusMessage = BlueprintText.of("load_failed", ex.getMessage()).getString();
        }
        notifyChanged();
    }

    private void compileAndReload() {
        try {
            syncPositionsBack();
            bpGraph.id = BlueprintGraph.sanitizeId(idState.peek() == null ? "" : idState.peek());
            idState.set(bpGraph.id);
            BlueprintService.DeployResult res = service.deploy(bpGraph);
            statusMessage = res.summary();
            showCode.set(true);
        } catch (Exception ex) {
            statusMessage = BlueprintText.of("compile_failed", ex.getMessage()).getString();
        }
        notifyChanged();
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    private static Component text(String key) {
        return Component.translatable(PREFIX + key);
    }
}
