package com.gaodynasty.gdynworld.internal.client.uikit.tree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 节点树协调器：
 * <ul>
 *   <li>新旧同层子节点按「类型 + 可选 key」或「类型 + 顺序」对上；</li>
 *   <li>对上的保留原 {@link UiNode} 实例（滚动位置、焦点、输入框光标不丢）；</li>
 *   <li>未复用的旧子树彻底释放订阅；列表重复 key 或漏 key 时立刻报错。</li>
 * </ul>
 */
public final class Reconciler {
    private Reconciler() {}

    /** 一个待协调的子节点描述（由 {@link com.gaodynasty.gdynworld.api.ui.Build} 产生）。 */
    public static final class Spec {
        public final String type;
        public Object key;
        public String id;
        public final Set<String> classes = new HashSet<>();
        public final com.gaodynasty.gdynworld.api.ui.Style inlineStyle = new com.gaodynasty.gdynworld.api.ui.Style();
        public boolean enabled = true;
        public boolean focusable = false;
        public String text = "";
        public String placeholder = "";
        public String iconName = "";
        public String imageTex = "";
        public String tooltip = "";
        public String errorText = "";
        public Object richComponent;
        public boolean multiline = false;
        public boolean checked = false;
        public com.gaodynasty.gdynworld.api.ui.UiState<String> boundText;
        public com.gaodynasty.gdynworld.api.ui.UiState<Boolean> boundBool;
        public com.gaodynasty.gdynworld.api.ui.UiState<Double> boundNumber;
        public double minVal = 0.0;
        public double maxVal = 1.0;
        public double stepVal = 0.0;
        public double progressVal = 0.0;
        public List<String> optionLabels;
        public int selectedIndex = -1;
        public java.util.function.IntConsumer onSelectIndex;
        public Runnable onClick;
        public java.util.function.Consumer<com.gaodynasty.gdynworld.api.ui.UiEvent> onEvent;
        public java.util.function.Predicate<com.gaodynasty.gdynworld.api.render.InlineText.Tag> onTag;
        public java.util.function.Consumer<com.gaodynasty.gdynworld.api.ui.Drag> onDrag;
        public Object tag;
        public Runnable onDoubleClick;
        public com.gaodynasty.gdynworld.api.ui.Cursor cursor;
        public Runnable scopeBuilder;

        public List<?> virtualItems;
        public java.util.function.Function<Object, Object> virtualKeyFn;
        public int virtualItemHeight = 24;
        public java.util.function.Consumer<Object> virtualRowBuilder;

        // Batch 5 payloads
        public Object itemStack;
        public Object previewEntity;
        public com.gaodynasty.gdynworld.api.ui.UiState<Float> previewYaw;
        public com.gaodynasty.gdynworld.api.ui.UiState<Float> previewPitch;
        public com.gaodynasty.gdynworld.api.ui.UiState<Float> previewZoom;
        public com.gaodynasty.gdynworld.api.ui.UiState<Integer> boundColor;
        public com.gaodynasty.gdynworld.api.ui.UiState<com.gaodynasty.gdynworld.api.ui.Curve> boundCurve;
        public com.gaodynasty.gdynworld.api.ui.UiState<com.gaodynasty.gdynworld.api.ui.Gradient> boundGradient;
        public String codeLanguage = "java";
        public List<com.gaodynasty.gdynworld.internal.client.uikit.widgets.CodeHighlighter.Diagnostic> codeDiagnostics;
        public com.gaodynasty.gdynworld.api.ui.Graph graphModel;
        public com.gaodynasty.gdynworld.api.ui.UiState<String> graphSelectedId;
        public List<com.gaodynasty.gdynworld.api.ui.Build.TimelineTrack> timelineTracks;
        public com.gaodynasty.gdynworld.api.ui.UiState<Float> timelinePlayhead;
        public float timelineDuration = 5f;
        public java.util.function.Consumer<com.gaodynasty.gdynworld.api.ui.Paint> paint;
        public java.util.function.Predicate<com.gaodynasty.gdynworld.api.ui.Pointer> pointer;
        public com.gaodynasty.gdynworld.api.ui.Build.OnSize onSize;
        public java.util.function.Predicate<java.util.List<com.gaodynasty.gdynworld.api.ui.DroppedFile>> onFiles;
        public float enterX, enterY;

        public Spec(String type) {
            this.type = type;
        }
    }

    /** 将 {@code specs} 协调进 {@code parent.children}，返回最终对齐后的子节点列表。 */
    public static List<UiNode> reconcile(UiNode parent, List<Spec> specs, boolean requireKeys) {
        Map<Object, UiNode> oldByKey = new HashMap<>();
        List<UiNode> oldUnkeyed = new ArrayList<>();
        for (UiNode old : parent.children) {
            if (old.key != null) {
                oldByKey.put(old.key, old);
            } else {
                oldUnkeyed.add(old);
            }
        }

        Set<Object> seenKeys = new HashSet<>();
        List<UiNode> next = new ArrayList<>(specs.size());
        int unkeyedCursor = 0;

        for (Spec spec : specs) {
            if (requireKeys && spec.key == null) {
                throw new IllegalStateException("List item of type '" + spec.type + "' is missing a required key");
            }
            UiNode node = null;
            if (spec.key != null) {
                if (!seenKeys.add(spec.key)) {
                    throw new IllegalStateException("Duplicate UI key '" + spec.key + "' under parent '" + parent.type + "'");
                }
                UiNode candidate = oldByKey.remove(spec.key);
                if (candidate != null && candidate.type.equals(spec.type)) {
                    node = candidate;
                } else if (candidate != null) {
                    candidate.disposeSubtree();
                }
            } else {
                while (unkeyedCursor < oldUnkeyed.size()) {
                    UiNode candidate = oldUnkeyed.get(unkeyedCursor++);
                    if (candidate.type.equals(spec.type)) {
                        node = candidate;
                        oldUnkeyed.set(unkeyedCursor - 1, null);
                        break;
                    }
                }
            }

            boolean created = (node == null);
            if (created) {
                node = new UiNode(spec.type);
            }
            applySpec(node, spec, parent, created);
            next.add(node);
        }

        // Dispose any leftover old nodes
        for (UiNode leftover : oldByKey.values()) {
            leftover.disposeSubtree();
        }
        for (UiNode leftover : oldUnkeyed) {
            if (leftover != null) leftover.disposeSubtree();
        }

        if (!parent.children.equals(next)) parent.markDirty(UiNode.DIRTY_LAYOUT | UiNode.DIRTY_PAINT);   // 少了、换了顺序，剩下的要重新排
        parent.children.clear();
        parent.children.addAll(next);
        return next;
    }

    private static void applySpec(UiNode node, Spec spec, UiNode parent, boolean created) {
        node.parent = parent;
        node.key = spec.key;
        node.id = spec.id;
        boolean classesChanged = !node.classes.equals(spec.classes);
        if (classesChanged) {
            node.classes.clear();
            node.classes.addAll(spec.classes);
        }
        boolean layoutStyleChanged = created || !node.inlineStyle.layoutEquals(spec.inlineStyle);
        node.inlineStyle.mergeFrom(new com.gaodynasty.gdynworld.api.ui.Style());
        // Replace inlineStyle cleanly
        resetStyle(node.inlineStyle, spec.inlineStyle);

        boolean textChanged = !node.text.equals(spec.text)
                || !node.errorText.equals(spec.errorText)
                || node.checked != spec.checked
                || node.selectedIndex != spec.selectedIndex;
        node.text = spec.text;
        node.placeholder = spec.placeholder;
        node.iconName = spec.iconName;
        node.imageTex = spec.imageTex;
        node.tooltip = spec.tooltip;
        node.errorText = spec.errorText;
        node.richComponent = spec.richComponent;
        node.multiline = spec.multiline;
        node.checked = spec.checked;
        node.boundText = spec.boundText;
        node.boundBool = spec.boundBool;
        node.boundNumber = spec.boundNumber;
        node.minVal = spec.minVal;
        node.maxVal = spec.maxVal;
        node.stepVal = spec.stepVal;
        node.progressVal = spec.progressVal;
        node.optionLabels = spec.optionLabels;
        node.selectedIndex = spec.selectedIndex;
        node.onSelectIndex = spec.onSelectIndex;
        node.enabled = spec.enabled;
        node.focusable = spec.focusable;
        node.onClick = spec.onClick;
        node.onEvent = spec.onEvent;
        node.onTag = spec.onTag;
        node.onDrag = spec.onDrag;
        node.tag = spec.tag;
        node.onDoubleClick = spec.onDoubleClick;
        node.cursor = spec.cursor;
        node.scopeBuilder = spec.scopeBuilder;
        node.virtualItems = spec.virtualItems;
        node.virtualKeyFn = spec.virtualKeyFn;
        node.virtualItemHeight = spec.virtualItemHeight;
        node.virtualRowBuilder = spec.virtualRowBuilder;
        node.itemStack = spec.itemStack;
        node.previewEntity = spec.previewEntity;
        node.previewYaw = spec.previewYaw;
        node.previewPitch = spec.previewPitch;
        node.previewZoom = spec.previewZoom;
        node.boundColor = spec.boundColor;
        node.boundCurve = spec.boundCurve;
        node.boundGradient = spec.boundGradient;
        node.codeLanguage = spec.codeLanguage;
        node.codeDiagnostics = spec.codeDiagnostics;
        node.graphModel = spec.graphModel;
        node.graphSelectedId = spec.graphSelectedId;
        node.timelineTracks = spec.timelineTracks;
        node.timelinePlayhead = spec.timelinePlayhead;
        node.timelineDuration = spec.timelineDuration;
        node.paint = spec.paint;
        node.pointer = spec.pointer;
        node.onSize = spec.onSize;
        node.onFiles = spec.onFiles;
        node.enterX = spec.enterX;
        node.enterY = spec.enterY;

        if (node.boundText != null) {
            String cur = node.boundText.peek();
            if (cur == null) cur = "";
            if (node.caretPos > cur.length()) node.caretPos = cur.length();
            if (node.selectionStart > cur.length()) node.selectionStart = cur.length();
        }

        if (created || classesChanged || layoutStyleChanged || textChanged) {
            node.markDirty(UiNode.DIRTY_STYLE | UiNode.DIRTY_LAYOUT | UiNode.DIRTY_PAINT);
        } else {
            node.markDirty(UiNode.DIRTY_STYLE | UiNode.DIRTY_PAINT);
        }
    }

    private static void resetStyle(com.gaodynasty.gdynworld.api.ui.Style dst, com.gaodynasty.gdynworld.api.ui.Style src) {
        dst.display = src.display;
        dst.direction = src.direction;
        dst.wrap = src.wrap;
        dst.alignItems = src.alignItems;
        dst.alignSelf = src.alignSelf;
        dst.justifyContent = src.justifyContent;
        dst.position = src.position;
        dst.overflow = src.overflow;
        dst.width = src.width;
        dst.height = src.height;
        dst.minWidth = src.minWidth;
        dst.maxWidth = src.maxWidth;
        dst.minHeight = src.minHeight;
        dst.maxHeight = src.maxHeight;
        dst.basis = src.basis;
        dst.top = src.top;
        dst.right = src.right;
        dst.bottom = src.bottom;
        dst.left = src.left;
        dst.grow = src.grow;
        dst.shrink = src.shrink;
        dst.gap = src.gap;
        dst.rowGap = src.rowGap;
        dst.colGap = src.colGap;
        dst.aspectRatio = src.aspectRatio;
        dst.padding = src.padding;
        dst.margin = src.margin;
        dst.gridColumns = src.gridColumns == null ? null : src.gridColumns.clone();
        dst.gridAutoMin = src.gridAutoMin;
        dst.zIndex = src.zIndex;
        dst.background = src.background;
        dst.backgroundEnd = src.backgroundEnd;
        dst.gradientHorizontal = src.gradientHorizontal;
        dst.borderColor = src.borderColor;
        dst.borderWidth = src.borderWidth;
        dst.radius = src.radius;
        dst.shadow = src.shadow;
        dst.color = src.color;
        dst.opacity = src.opacity;
        dst.fontSize = src.fontSize;
        dst.transitionMs = src.transitionMs;
        dst.ellipsis = src.ellipsis;
        dst.backgroundVar = src.backgroundVar;
        dst.borderColorVar = src.borderColorVar;
        dst.colorVar = src.colorVar;
        dst.radiusVar = src.radiusVar;
    }
}
