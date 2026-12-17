package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.lordera.creation.blueprint.BlueprintCodegen;
import com.gaodynasty.lordera.creation.blueprint.BlueprintGraph;
import com.gaodynasty.lordera.creation.blueprint.BlueprintNodes;
import com.gaodynasty.lordera.creation.blueprint.BlueprintService;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.view.InspectorView;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.GraphView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 创造附属 · UE 风格 NPC 蓝图可视化编辑器页签（内嵌于 NPC 可视化编辑工作台）。
 * <p>
 * 基于 LDLib2 {@link GraphView} 提供可平移缩放网格画布、可拖拽双引脚节点卡片（白色执行流 + 彩色数据流）、
 * 贝塞尔连线渲染、右侧参数检查器与一键转译热重载为标准 {@code NpcScript}。
 */
final class NpcBlueprintView extends View {
    private static final String PREFIX = "gui.lordera_creation.blueprint.";
    private static final float NODE_WIDTH = 158.0F;

    private final InspectorView inspector;
    private final Runnable onFocus;
    private final BlueprintService service;

    private @Nullable GdynNpc npc;
    private BlueprintGraph graph = BlueprintGraph.sample("npc_counter_bp");
    private @Nullable String selectedNodeId;

    // 正在拉线的起点（点击输出引脚 -> 点击输入引脚完成连线）
    private @Nullable String linkingNodeId;
    private @Nullable String linkingPinId;

    // 正在拖拽移动的节点
    private @Nullable String draggingNodeId;
    private float dragStartMouseX, dragStartMouseY;
    private float dragStartNodeX, dragStartNodeY;

    // 节点与引脚控件索引（用于实时计算贝塞尔连线端点）
    private final Map<String, UIElement> nodeCards = new HashMap<>();
    private final Map<String, UIElement> pinWidgets = new HashMap<>();

    private final TextField idField = new TextField();
    private final Label statusLabel = new Label();
    private final ScrollerView palette = new ScrollerView();
    private boolean paletteOpen = false;

    private final BlueprintCanvas canvas = new BlueprintCanvas();

    NpcBlueprintView(InspectorView inspector, Runnable onFocus) {
        this(inspector, onFocus, BlueprintService.localDefault());
    }

    NpcBlueprintView(InspectorView inspector, Runnable onFocus, BlueprintService service) {
        super(PREFIX + "tab");
        this.inspector = inspector;
        this.onFocus = onFocus;
        this.service = service;
        setCanRemove(false);
        layout(l -> l.paddingAll(6).gapAll(5).flexDirection(FlexDirection.COLUMN));

        // 顶部工具栏
        idField.setText(graph.id);
        idField.setTextValidator(s -> s.length() <= 40 && s.chars().noneMatch(Character::isISOControl));
        idField.layout(l -> l.width(120).height(18));

        Button addBtn = toolBtn("add_node", this::togglePalette);
        Button saveBtn = toolBtn("save", this::saveGraph);
        Button loadBtn = toolBtn("load", this::loadGraph);
        Button compileBtn = toolBtn("compile", this::compileAndReload);
        Button deleteBtn = toolBtn("delete", this::deleteSelectedNode);
        Button fitBtn = toolBtn("fit", () -> canvas.fitToChildren(24, 1.0F));

        UIElement toolbar = new UIElement()
                .layout(l -> l.flexDirection(FlexDirection.ROW).height(22).flexShrink(0)
                        .gapAll(4).alignItems(AlignItems.CENTER))
                .addChildren(new Label().setValue(text("id")), idField, addBtn, saveBtn, loadBtn, compileBtn, deleteBtn, fitBtn);

        // 左侧可折叠节点库面板
        palette.layout(l -> l.width(142).heightPercent(100).flexShrink(0));
        palette.style(s -> s.background(new ColorRectTexture(0xFF171920)));
        buildPalette();
        palette.setDisplay(false);

        // 中央可缩放网格画布
        canvas.layout(l -> l.flex(1).heightPercent(100));
        canvas.style(s -> s.background(new ColorRectTexture(0xFF12141A)));
        canvas.addEventListener(UIEvents.MOUSE_MOVE, e -> {
            if (draggingNodeId != null) {
                BlueprintGraph.Node n = graph.findNode(draggingNodeId);
                UIElement card = nodeCards.get(draggingNodeId);
                if (n != null && card != null) {
                    float scale = Math.max(0.25F, canvas.getScale());
                    n.x = dragStartNodeX + (e.x - dragStartMouseX) / scale;
                    n.y = dragStartNodeY + (e.y - dragStartMouseY) / scale;
                    card.layout(l -> l.left(n.x).top(n.y));
                    e.stopPropagation();
                }
            }
        });
        canvas.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (draggingNodeId != null) {
                draggingNodeId = null;
                e.stopPropagation();
            }
        });
        canvas.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1 && linkingNodeId != null) {
                linkingNodeId = null;
                linkingPinId = null;
                statusLabel.setValue(text("hint"));
                rebuildCanvas();
            }
        });

        UIElement workspace = new UIElement()
                .layout(l -> l.flexDirection(FlexDirection.ROW).flex(1).gapAll(4))
                .addChildren(palette, canvas);

        statusLabel.setValue(text("hint"));
        statusLabel.layout(l -> l.height(14).flexShrink(0));

        addChildren(toolbar, workspace, statusLabel);
        rebuildCanvas();
    }

    void inspectNpc(@Nullable GdynNpc target) {
        this.npc = target;
        if (target != null) {
            String suggested = BlueprintGraph.sanitizeId("npc_" + target.getUUID().toString().substring(0, 6));
            graph = service.loadOrSample(suggested);
            idField.setText(graph.id);
            selectedNodeId = graph.nodes.isEmpty() ? null : graph.nodes.get(0).id;
            rebuildCanvas();
        }
    }

    private void buildPalette() {
        BlueprintNodes.Category lastCat = null;
        for (BlueprintNodes.Def def : BlueprintNodes.all()) {
            if (def.category() != lastCat) {
                lastCat = def.category();
                Label catLabel = new Label().setValue(Component.literal(categoryName(lastCat)).withStyle(ChatFormatting.GOLD));
                UIElement header = new UIElement()
                        .layout(l -> l.height(16).paddingHorizontal(4).alignItems(AlignItems.CENTER))
                        .style(s -> s.background(new ColorRectTexture(def.category().headerColor)))
                        .addChild(catLabel);
                palette.addScrollViewChild(header);
            }
            Button item = new Button().setText(Component.literal("+ " + def.title())).setOnClick(e -> {
                float x = 40 + (graph.nodes.size() % 4) * 185;
                float y = 30 + (graph.nodes.size() / 4) * 125;
                BlueprintGraph.Node created = graph.addNode(def.type(), x, y);
                selectedNodeId = created.id;
                rebuildCanvas();
                showNodeInspector(created);
                statusLabel.setValue(Component.literal("已添加节点：" + def.title()).withStyle(ChatFormatting.GREEN));
            });
            item.layout(l -> l.height(18).widthPercent(98));
            palette.addScrollViewChild(item);
        }
    }

    private static String categoryName(BlueprintNodes.Category cat) {
        return switch (cat) {
            case EVENT -> "事件入口 (Event)";
            case FLOW -> "流程控制 (Flow)";
            case ACTION -> "动作执行 (Action)";
            case PURE -> "数据与计算 (Pure)";
        };
    }

    private void togglePalette() {
        paletteOpen = !paletteOpen;
        palette.setDisplay(paletteOpen);
    }

    private void deleteSelectedNode() {
        if (selectedNodeId == null) return;
        graph.removeNode(selectedNodeId);
        selectedNodeId = null;
        linkingNodeId = null;
        linkingPinId = null;
        rebuildCanvas();
        statusLabel.setValue(Component.literal("已删除选中节点").withStyle(ChatFormatting.YELLOW));
    }

    private void rebuildCanvas() {
        canvas.clearAllContentChildren();
        nodeCards.clear();
        pinWidgets.clear();
        for (BlueprintGraph.Node n : graph.nodes) {
            UIElement card = buildNodeCard(n);
            nodeCards.put(n.id, card);
            canvas.addContentChild(card);
        }
    }

    private UIElement buildNodeCard(BlueprintGraph.Node node) {
        BlueprintNodes.Def def = BlueprintNodes.get(node.type);
        String title = def != null ? def.title() : node.type;
        int headerCol = def != null ? def.category().headerColor : 0xFF3A3F4B;
        boolean selected = node.id.equals(selectedNodeId);

        UIElement card = new UIElement();
        card.layout(l -> l.positionType(TaffyPosition.ABSOLUTE)
                .left(node.x).top(node.y)
                .width(NODE_WIDTH)
                .flexDirection(FlexDirection.COLUMN)
                .paddingAll(2).gapAll(2));
        card.style(s -> s.background(new ColorRectTexture(selected ? 0xFF2D3446 : 0xFF1E222B)));

        // 节点标题栏（支持点击选中 + 拖拽移动节点位置）
        Label titleLbl = new Label().setValue(Component.literal(title + " [" + node.id + "]").withStyle(ChatFormatting.WHITE));
        UIElement header = new UIElement()
                .layout(l -> l.height(17).paddingHorizontal(5).alignItems(AlignItems.CENTER).flexDirection(FlexDirection.ROW))
                .style(s -> s.background(new ColorRectTexture(headerCol)))
                .addChild(titleLbl);

        header.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            selectedNodeId = node.id;
            draggingNodeId = node.id;
            dragStartMouseX = e.x;
            dragStartMouseY = e.y;
            dragStartNodeX = node.x;
            dragStartNodeY = node.y;
            onFocus.run();
            showNodeInspector(node);
            e.stopPropagation();
        });
        header.addEventListener(UIEvents.MOUSE_MOVE, e -> {
            if (node.id.equals(draggingNodeId)) {
                float scale = Math.max(0.25F, canvas.getScale());
                node.x = dragStartNodeX + (e.x - dragStartMouseX) / scale;
                node.y = dragStartNodeY + (e.y - dragStartMouseY) / scale;
                card.layout(l -> l.left(node.x).top(node.y));
                e.stopPropagation();
            }
        });
        header.addEventListener(UIEvents.MOUSE_UP, e -> {
            if (node.id.equals(draggingNodeId)) {
                draggingNodeId = null;
                e.stopPropagation();
            }
        });
        card.addChild(header);

        // 引脚区：左输入、右输出
        if (def != null) {
            UIElement body = new UIElement()
                    .layout(l -> l.flexDirection(FlexDirection.ROW).paddingAll(3).gapAll(4));
            UIElement inCol = new UIElement().layout(l -> l.flex(1).flexDirection(FlexDirection.COLUMN).gapAll(2));
            UIElement outCol = new UIElement().layout(l -> l.flex(1).flexDirection(FlexDirection.COLUMN).gapAll(2));

            for (BlueprintNodes.Pin pin : def.inputs()) {
                UIElement row = buildPinButton(node, pin, true);
                pinWidgets.put(pinKey(node.id, pin.id(), true), row);
                inCol.addChild(row);
            }
            for (BlueprintNodes.Pin pin : def.outputs()) {
                UIElement row = buildPinButton(node, pin, false);
                pinWidgets.put(pinKey(node.id, pin.id(), false), row);
                outCol.addChild(row);
            }
            body.addChildren(inCol, outCol);
            card.addChild(body);
        }

        return card;
    }

    private UIElement buildPinButton(BlueprintGraph.Node node, BlueprintNodes.Pin pin, boolean isInput) {
        String icon = pin.type() == BlueprintNodes.PinType.EXEC ? "▷ " : "● ";
        boolean isLinkSrc = !isInput && node.id.equals(linkingNodeId) && pin.id().equals(linkingPinId);
        int textColor = isLinkSrc ? 0xFFFFD60A : pin.type().color;
        String label = isInput ? (icon + pin.label()) : (pin.label() + " " + icon.trim());

        Button btn = new Button().setText(Component.literal(label).withColor(textColor));
        btn.layout(l -> l.height(15).widthPercent(100));
        btn.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1) {
                // 右键引脚：断开该引脚的连线
                graph.disconnectPin(node.id, pin.id(), isInput);
                linkingNodeId = null;
                linkingPinId = null;
                statusLabel.setValue(Component.literal("已断开引脚：" + pin.label()).withStyle(ChatFormatting.YELLOW));
                e.stopPropagation();
                return;
            }
            if (!isInput) {
                // 左键输出引脚：选为拉线起点
                linkingNodeId = node.id;
                linkingPinId = pin.id();
                statusLabel.setValue(Component.literal("已选中起点 [" + node.id + "." + pin.label() + "]，请点击目标节点的输入引脚连线")
                        .withStyle(ChatFormatting.AQUA));
                rebuildCanvas();
            } else if (linkingNodeId != null && linkingPinId != null) {
                // 左键输入引脚：完成连线
                boolean ok = graph.connect(linkingNodeId, linkingPinId, node.id, pin.id());
                statusLabel.setValue(Component.literal(ok ? "连线成功！" : "引脚类型不兼容，无法连接")
                        .withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED));
                linkingNodeId = null;
                linkingPinId = null;
                rebuildCanvas();
            } else {
                selectedNodeId = node.id;
                showNodeInspector(node);
            }
            e.stopPropagation();
        });
        return btn;
    }

    void showInspector() {
        BlueprintGraph.Node n = selectedNodeId != null ? graph.findNode(selectedNodeId) : null;
        if (n != null) {
            showNodeInspector(n);
        } else {
            showCodeInspector();
        }
    }

    private void showNodeInspector(BlueprintGraph.Node node) {
        BlueprintNodes.Def def = BlueprintNodes.get(node.type);
        if (def == null) return;
        inspector.inspect(IConfigurable.create(group -> group.configuratorContainer(content -> {
            content.addChild(new Label().setValue(Component.literal(def.title() + " (" + node.id + ")").withStyle(ChatFormatting.GOLD)));
            for (BlueprintNodes.Pin pin : def.inputs()) {
                if (pin.type() == BlueprintNodes.PinType.EXEC) continue;
                content.addChild(new Label().setValue(Component.literal(pin.label() + " (" + pin.type().name() + ")").withColor(pin.type().color)));
                BlueprintGraph.Wire incoming = graph.incoming(node.id, pin.id());
                if (incoming != null) {
                    content.addChild(new Label().setValue(Component.literal("← 已连线: " + incoming.fromNode + "." + incoming.fromPin)
                            .withStyle(ChatFormatting.AQUA)));
                } else {
                    TextField tf = new TextField();
                    tf.setText(node.values.getOrDefault(pin.id(), pin.defaultValue() != null ? pin.defaultValue() : ""));
                    tf.setTextResponder(val -> node.values.put(pin.id(), val));
                    tf.layout(l -> l.height(17).widthPercent(98));
                    content.addChild(tf);
                }
            }
            Button previewBtn = new Button().setText(Component.literal("查看生成 Java 代码"))
                    .setOnClick(e -> showCodeInspector());
            previewBtn.layout(l -> l.height(18).widthPercent(98));
            content.addChild(previewBtn);
        })));
    }

    private void showCodeInspector() {
        BlueprintCodegen.Result res = BlueprintCodegen.generate(graph);
        inspector.inspect(IConfigurable.create(group -> group.configuratorContainer(content -> {
            content.addChild(new Label().setValue(Component.literal("生成源码：" + res.relativePath()).withStyle(ChatFormatting.GOLD)));
            for (String line : res.source().split("\n")) {
                content.addChild(new Label().setValue(Component.literal(line).withStyle(ChatFormatting.GRAY)));
            }
        })));
    }

    private void saveGraph() {
        try {
            graph.id = BlueprintGraph.sanitizeId(idField.getText());
            idField.setText(graph.id);
            String savedName = service.save(graph);
            statusLabel.setValue(Component.literal("已保存蓝图：" + savedName).withStyle(ChatFormatting.GREEN));
        } catch (Exception ex) {
            statusLabel.setValue(Component.literal("保存失败：" + ex.getMessage()).withStyle(ChatFormatting.RED));
        }
    }

    private void loadGraph() {
        try {
            String id = BlueprintGraph.sanitizeId(idField.getText());
            graph = service.load(id);
            selectedNodeId = graph.nodes.isEmpty() ? null : graph.nodes.get(0).id;
            rebuildCanvas();
            statusLabel.setValue(Component.literal("已加载蓝图：" + graph.id).withStyle(ChatFormatting.GREEN));
        } catch (Exception ex) {
            statusLabel.setValue(Component.literal("加载失败：" + ex.getMessage()).withStyle(ChatFormatting.RED));
        }
    }

    private void compileAndReload() {
        try {
            graph.id = BlueprintGraph.sanitizeId(idField.getText());
            idField.setText(graph.id);
            BlueprintService.DeployResult res = service.deploy(graph);
            statusLabel.setValue(Component.literal(res.summary()).withStyle(ChatFormatting.GREEN));
            showCodeInspector();
        } catch (Exception ex) {
            statusLabel.setValue(Component.literal("编译导出失败：" + ex.getMessage()).withStyle(ChatFormatting.RED));
        }
    }

    private static String pinKey(String nodeId, String pinId, boolean isInput) {
        return nodeId + ":" + (isInput ? "in:" : "out:") + pinId;
    }

    private static Button toolBtn(String key, Runnable action) {
        Button b = new Button().setText(text(key)).setOnClick(e -> action.run());
        b.layout(l -> l.height(18).paddingHorizontal(6));
        return b;
    }

    private static Component text(String key) {
        return Component.translatable(PREFIX + key);
    }

    /** 继承 LDLib2 {@link GraphView}：在网格背景上按画布平移/缩放变换绘制平滑连续彩色贝塞尔蓝图连线。 */
    private final class BlueprintCanvas extends GraphView {
        @Override
        protected void onMouseWheel(UIEvent event) {
            if (!getGraphViewStyle().allowZoom() || event.target != this || !isSelfOrChildHover()
                    || !isMouseOverContent(event.x, event.y)) {
                return;
            }
            float oldScale = getScale();
            float newScale = Mth.clamp(oldScale + event.deltaY * 0.1F,
                    getGraphViewStyle().minScale(), getGraphViewStyle().maxScale());
            if (newScale == oldScale) return;
            // 以画布中心为缩放锚点，不参照鼠标指针位置偏移
            float halfW = getContentWidth() * 0.5F;
            float halfH = getContentHeight() * 0.5F;
            float centerGraphX = getOffsetX() + halfW / oldScale;
            float centerGraphY = getOffsetY() + halfH / oldScale;
            setScale(newScale);
            setOffsetX(centerGraphX - halfW / newScale);
            setOffsetY(centerGraphY - halfH / newScale);
            event.stopPropagation();
        }

        @Override
        public void drawBackgroundAdditional(GUIContext ctx) {
            super.drawBackgroundAdditional(ctx);
            float cw = getContentWidth(), ch = getContentHeight();
            if (cw <= 0 || ch <= 0) return;

            float cx = getContentX(), cy = getContentY();
            float scale = getScale();

            ctx.graphics.enableScissor(
                    Math.round(cx), Math.round(cy),
                    Math.round(cx + cw), Math.round(cy + ch));
            try {
                for (BlueprintGraph.Wire w : graph.wires) {
                    UIElement fromEl = pinWidgets.get(pinKey(w.fromNode, w.fromPin, false));
                    UIElement toEl = pinWidgets.get(pinKey(w.toNode, w.toPin, true));
                    if (fromEl == null || toEl == null) continue;

                    // 使用 LDLib2 UIElement.localToWorld -> canvas.worldToLocal 精确换算，避免手算 Transform2D 矩阵顺序偏差
                    Vector2f p1 = worldToLocal(fromEl.localToWorld(new Vector2f(
                            fromEl.getPositionX() + fromEl.getSizeWidth(),
                            fromEl.getPositionY() + fromEl.getSizeHeight() * 0.5F)));
                    Vector2f p2 = worldToLocal(toEl.localToWorld(new Vector2f(
                            toEl.getPositionX(),
                            toEl.getPositionY() + toEl.getSizeHeight() * 0.5F)));

                    int color = 0xFFF2F2F2;
                    boolean isExec = true;
                    BlueprintGraph.Node fn = graph.findNode(w.fromNode);
                    if (fn != null) {
                        BlueprintNodes.Def def = BlueprintNodes.get(fn.type);
                        BlueprintNodes.Pin pin = def != null ? def.output(w.fromPin) : null;
                        if (pin != null) {
                            color = pin.type().color;
                            isExec = pin.type() == BlueprintNodes.PinType.EXEC;
                        }
                    }
                    float width = (isExec ? 2.6F : 1.9F) * Math.max(0.65F, Math.min(1.5F, scale));
                    drawBezierWire(ctx, p1.x, p1.y, p2.x, p2.y, color, width);
                    drawPinSocket(ctx, p1.x, p1.y, color);
                    drawPinSocket(ctx, p2.x, p2.y, color);
                }

                // 正在拉线时：绘制从起点输出引脚跟随鼠标的实时预览贝塞尔连线
                if (linkingNodeId != null && linkingPinId != null) {
                    UIElement srcEl = pinWidgets.get(pinKey(linkingNodeId, linkingPinId, false));
                    if (srcEl != null) {
                        Vector2f p1 = worldToLocal(srcEl.localToWorld(new Vector2f(
                                srcEl.getPositionX() + srcEl.getSizeWidth(),
                                srcEl.getPositionY() + srcEl.getSizeHeight() * 0.5F)));
                        Vector2f mouseLocal = worldToLocal(new Vector2f(ctx.mouseX, ctx.mouseY));
                        drawBezierWire(ctx, p1.x, p1.y, mouseLocal.x, mouseLocal.y, 0xFFFFD60A, 2.2F);
                        drawPinSocket(ctx, p1.x, p1.y, 0xFFFFD60A);
                    }
                }
            } finally {
                ctx.graphics.disableScissor();
            }
        }

        private void drawPinSocket(GUIContext ctx, float x, float y, int color) {
            int ix = Math.round(x), iy = Math.round(y);
            ctx.graphics.fill(ix - 3, iy - 3, ix + 3, iy + 3, 0xCC0A0D12);
            ctx.graphics.fill(ix - 2, iy - 2, ix + 2, iy + 2, color);
        }

        private void drawBezierWire(GUIContext ctx, float x1, float y1, float x2, float y2, int color, float width) {
            float dx = Math.max(36.0F * getScale(), Math.abs(x2 - x1) * 0.45F);
            float cx1 = x1 + dx, cy1 = y1;
            float cx2 = x2 - dx, cy2 = y2;
            int steps = 28;
            List<Vector2f> points = new ArrayList<>(steps + 1);
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                float u = 1.0F - t;
                float px = u * u * u * x1 + 3 * u * u * t * cx1 + 3 * u * t * t * cx2 + t * t * t * x2;
                float py = u * u * u * y1 + 3 * u * u * t * cy1 + 3 * u * t * t * cy2 + t * t * t * y2;
                points.add(new Vector2f(px, py));
            }
            // 先画柔和暗色描边，再画彩色平滑主线，提升 UE 蓝图对比度
            DrawerHelper.drawLines(ctx.graphics, points, 0xAA080A0F, 0xAA080A0F, width + 1.8F);
            DrawerHelper.drawLines(ctx.graphics, points, color, color, width);
        }
    }
}
