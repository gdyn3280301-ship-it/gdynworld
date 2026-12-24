package com.gaodynasty.gdynworld.internal.client.uikit.debug;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.gaodynasty.gdynworld.api.ui.Graph;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;

import java.util.List;

/**
 * 第 5 批验收示例：行为树只读节点图查看器 + 颜色/曲线/渐变/代码框展示。
 */
public final class BehaviorTreeGraphDemoView extends View {
    private final Graph treeGraph;
    private final UiState<String> selectedNode = state("root");
    private final UiState<Integer> color = state(0xFF6C9EF8);
    private final UiState<Curve> curve = state(Curve.bell());
    private final UiState<Gradient> gradient = state(Gradient.fire());
    private final UiState<String> code = state("""
            // 示例脚本片段
            public void onTick(Npc npc) {
                if (npc.health() < 10) return;
                npc.moveTo(targetPos);
            }""");

    public BehaviorTreeGraphDemoView() {
        this.treeGraph = buildSampleBehaviorTree();
        treeGraph.onConnect = (from, to) -> true;
        treeGraph.panX = 14;
        treeGraph.panY = 14;
        treeGraph.setZoom(0.75f);
    }

    private static String label(String k) { return net.minecraft.client.Minecraft.getInstance() == null ? k : net.minecraft.network.chat.Component.translatable("ui.gdynworld.graph.demo." + k).getString(); }

    public static Graph buildSampleBehaviorTree() {
        Graph g = new Graph();
        g.addNode("root", label("root"), label("root_hint"), 0xFF6C9EF8)
                .out("c1", label("urgent"), "flow", 0xFFE5686A)
                .out("c2", label("fight"), "flow", 0xFFE0B050)
                .out("c3", label("daily"), "flow", 0xFF5FBF8A);
        g.addNode("heal", label("heal"), "HP < 40%", 0xFFE5686A)
                .in("in", label("in"), "flow", 0xFFE5686A);
        g.addNode("combat", label("seq"), label("seq_hint"), 0xFFE0B050)
                .in("in", label("in"), "flow", 0xFFE0B050)
                .out("a1", label("near"), "flow", 0xFFE0B050)
                .out("a2", label("hit"), "flow", 0xFFE0B050);
        g.addNode("approach", label("approach"), label("approach_hint"), 0xFF7AA2F7)
                .in("in", label("in"), "flow", 0xFFE0B050);
        g.addNode("strike", label("strike"), "CD 1.0s", 0xFF7AA2F7)
                .in("in", label("in"), "flow", 0xFFE0B050);
        g.addNode("patrol", label("patrol"), label("patrol_hint"), 0xFF5FBF8A)
                .in("in", label("in"), "flow", 0xFF5FBF8A);

        g.connect("root", "c1", "heal", "in")
         .connect("root", "c2", "combat", "in")
         .connect("root", "c3", "patrol", "in")
         .connect("combat", "a1", "approach", "in")
         .connect("combat", "a2", "strike", "in");
        g.autoLayoutLayered(44f, 18f);
        return g;
    }

    @Override
    protected void build(Build ui) {
        ui.window(tr("ui.gdynworld.graph.title")).width(540).height(360).build(() -> {
            ui.row().gap(8).center().build(() -> {
                ui.button(tr("ui.gdynworld.graph.layout"), () -> treeGraph.autoLayoutLayered(44f, 18f));
                ui.text(tr("ui.gdynworld.graph.picked", selectedNode.get() == null ? tr("ui.gdynworld.graph.none") : selectedNode.get())).muted();
                ui.spacer();
            });
            ui.divider();
            ui.row().widthPercent(100).grow().gap(8).build(() -> {
                ui.graphView(treeGraph, selectedNode).grow().heightPercent(100);
                ui.column().width(176).heightPercent(100).gap(6).build(() -> {
                    ui.colorPicker(color).widthPercent(100);
                    ui.curveEditor(curve).widthPercent(100);
                    ui.gradientEditor(gradient).widthPercent(100);
                    ui.codeEditor(code, "java", List.of()).widthPercent(100).grow();
                });
            });
        });
    }
}
