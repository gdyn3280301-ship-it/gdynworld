package com.gaodynasty.gdynworld.internal.client.uikit.tree;

import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.UiEvent;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.LayoutBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 长期存在的保留节点（Retained Node）：保存焦点、滚动位置、输入框光标、样式与布局缓存。
 */
public final class UiNode {
    public static final int DIRTY_REBUILD = 1;
    public static final int DIRTY_STYLE   = 1 << 1;
    public static final int DIRTY_LAYOUT  = 1 << 2;
    public static final int DIRTY_PAINT   = 1 << 3;
    public static final int DIRTY_ALL     = DIRTY_REBUILD | DIRTY_STYLE | DIRTY_LAYOUT | DIRTY_PAINT;

    public final String type;
    public String id;
    public Object key;
    public final Set<String> classes = new LinkedHashSet<>();

    public UiNode parent;
    public final List<UiNode> children = new ArrayList<>();

    // Style & Layout
    public final Style inlineStyle = new Style();
    public Style computedStyle = null;
    public final LayoutBox box = new LayoutBox();

    // Dirty flags
    public int dirty = DIRTY_ALL;
    public boolean subtreeDirty = true;
    public boolean disposed = false;

    // Reactive scope
    public Runnable scopeBuilder;
    final Set<UiState<?>> subscribedStates = Collections.newSetFromMap(new IdentityHashMap<>());

    // Interactive state (retained across rebuilds & hot reloads!)
    public boolean enabled = true;
    public boolean focusable = false;
    public boolean hovered = false;
    public boolean pressed = false;
    public boolean focused = false;
    public boolean checked = false;

    // Scroll state
    public float scrollX = 0f;
    public float scrollY = 0f;

    // Text / Button / Input payload
    public String text = "";
    public String placeholder = "";
    public String iconName = "";
    public String imageTex = "";
    public String tooltip = "";
    public String errorText = "";
    public Object richComponent;
    public boolean multiline = false;
    public boolean truncated = false;
    public UiState<String> boundText;
    public UiState<Boolean> boundBool;
    public UiState<Double> boundNumber;
    public double minVal = 0.0;
    public double maxVal = 1.0;
    public double stepVal = 0.0;
    public double progressVal = 0.0;
    public String numberDraft;
    public boolean dropdownOpen = false;
    public List<String> optionLabels;
    public int selectedIndex = -1;
    public java.util.function.IntConsumer onSelectIndex;
    public int caretPos = 0;
    public int selectionStart = 0;
    public Runnable onClick;
    /** 点了文字里的标记先问它，返回 true 就不再找脚本登记的动作。 */
    public java.util.function.Predicate<com.gaodynasty.gdynworld.api.render.InlineText.Tag> onTag;
    public Consumer<com.gaodynasty.gdynworld.api.ui.Drag> onDrag;
    /** 界面自己随便挂的东西。 */
    public Object tag;
    public Runnable onDoubleClick;
    /** 窗口被拖开了多远。 */
    public float moveX, moveY;
    /** 窗口被拉成多大，没拉过是 NaN。 */
    public float sizeW = Float.NaN, sizeH = Float.NaN;
    /** 铺满之前的位置和大小。 */
    public float[] before;
    public boolean placed;
    public com.gaodynasty.gdynworld.api.ui.Cursor cursor;

    /** 文字里写了内联标记时上次画的排版，和它离控件左上角多远；点标记用。 */
    public com.gaodynasty.gdynworld.api.render.InlineLayout inline;
    public float inlineX, inlineY;
    /** 输入框排好的字，内容或大小变了才重排。 */
    public com.gaodynasty.gdynworld.internal.client.uikit.text.TextEdit edit;
    /** 撤销：改之前的字和光标。 */
    public final java.util.ArrayDeque<Object[]> undo = new java.util.ArrayDeque<>(), redo = new java.util.ArrayDeque<>();
    public long undoAt;
    /** 下拉列表画出来多宽、滚到第几行。 */
    public float popupW;
    public int popupTop;
    /** 滚轮要滚到哪，没在滚是 NaN。 */
    public float scrollGoal = Float.NaN;
    public Consumer<UiEvent> onEvent;

    // Virtual list payload
    public List<?> virtualItems;
    public Function<Object, Object> virtualKeyFn;
    public int virtualItemHeight = 24;
    public Consumer<Object> virtualRowBuilder;
    public int virtualStartIndex = 0;

    // Batch 5 preview / editor payloads (pure-Java typed or Object for MC types)
    public Object itemStack;
    public Object previewEntity;
    public UiState<Float> previewYaw;
    public UiState<Float> previewPitch;
    public UiState<Float> previewZoom;
    public UiState<Integer> boundColor;
    public UiState<com.gaodynasty.gdynworld.api.ui.Curve> boundCurve;
    public UiState<com.gaodynasty.gdynworld.api.ui.Gradient> boundGradient;
    public String codeLanguage = "java";
    public List<com.gaodynasty.gdynworld.internal.client.uikit.widgets.CodeHighlighter.Diagnostic> codeDiagnostics;
    public com.gaodynasty.gdynworld.api.ui.Graph graphModel;
    public UiState<String> graphSelectedId;
    public int activeDragIndex = -1;

    // Batch 7 timeline & chart payloads
    public List<com.gaodynasty.gdynworld.api.ui.Build.TimelineTrack> timelineTracks;
    public UiState<Float> timelinePlayhead;
    public float timelineDuration = 5f;
    /** 自己画的控件：怎么画、鼠标来了怎么办、上次画完鼠标停着的地方该提示什么。 */
    public Consumer<com.gaodynasty.gdynworld.api.ui.Paint> paint;
    public java.util.function.Predicate<com.gaodynasty.gdynworld.api.ui.Pointer> pointer;
    public String paintTip = "";
    /** 排完版大小变了就告诉它。 */
    public com.gaodynasty.gdynworld.api.ui.Build.OnSize onSize;
    public java.util.function.Predicate<java.util.List<com.gaodynasty.gdynworld.api.ui.DroppedFile>> onFiles;
    public float toldW = -1, toldH = -1;
    /** 刚出现时从多远的地方滑进来，第一次画的时刻。 */
    public float enterX, enterY;
    public long enterAt;
    /** 焦点是键盘移过来的，要画焦点框；鼠标点的不画。 */
    public boolean ring;
    /** 下拉列表打开时打的字，只留对得上的项。 */
    public String filter = "";

    public UiNode(String type) {
        this.type = type;
    }

    public void markDirty(int flags) {
        this.dirty |= flags;
        UiNode cur = this;
        while (cur != null) {
            cur.subtreeDirty = true;
            if ((flags & DIRTY_LAYOUT) != 0) {
                cur.dirty |= DIRTY_LAYOUT;
            }
            if ((flags & DIRTY_PAINT) != 0) {
                cur.dirty |= DIRTY_PAINT;
            }
            cur = cur.parent;
        }
    }

    public boolean hasClass(String cls) {
        return classes.contains(cls);
    }

    public void setHovered(boolean v) {
        if (this.hovered != v) {
            this.hovered = v;
            markDirty(DIRTY_STYLE | DIRTY_PAINT);
        }
    }

    public void setPressed(boolean v) {
        if (this.pressed != v) {
            this.pressed = v;
            markDirty(DIRTY_STYLE | DIRTY_PAINT);
        }
    }

    public void setFocused(boolean v) {
        if (this.focused != v) {
            this.focused = v;
            markDirty(DIRTY_STYLE | DIRTY_PAINT);
        }
    }

    /** 外层滚动了多少：画在屏幕上的位置 = box - 这个。 */
    public float scrolledX() {
        float sum = 0f;
        for (UiNode p = parent; p != null; p = p.parent) if (p.scrolls()) sum += p.scrollX;
        return sum;
    }

    public float scrolledY() {
        float sum = 0f;
        for (UiNode p = parent; p != null; p = p.parent) if (p.scrolls()) sum += p.scrollY;
        return sum;
    }

    private boolean scrolls() {
        return (computedStyle != null ? computedStyle : inlineStyle).effOverflow() == Style.Overflow.SCROLL;
    }

    public float maxScrollY() {
        return Math.max(0f, box.contentH - box.h);
    }

    public void clampScroll() {
        float maxY = maxScrollY();
        if (scrollY < 0f) scrollY = 0f;
        else if (scrollY > maxY) scrollY = maxY;
        float maxX = Math.max(0f, box.contentW - box.w);
        if (scrollX < 0f) scrollX = 0f;
        else if (scrollX > maxX) scrollX = maxX;
    }

    public void disposeSubtree() {
        disposed = true;
        StateTracker.clearSubscriptions(this);
        for (UiNode c : children) {
            c.disposeSubtree();
        }
        children.clear();
    }

    public int countNodes() {
        int sum = 1;
        for (UiNode c : children) sum += c.countNodes();
        return sum;
    }
}
