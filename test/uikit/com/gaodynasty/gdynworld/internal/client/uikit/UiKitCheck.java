package com.gaodynasty.gdynworld.internal.client.uikit;

import com.gaodynasty.gdynworld.api.render.InlineText;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Dock;
import com.gaodynasty.gdynworld.api.ui.EditHistory;
import com.gaodynasty.gdynworld.api.ui.Field;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.gaodynasty.gdynworld.api.ui.Graph;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Style.Align;
import com.gaodynasty.gdynworld.api.ui.Style.Direction;
import com.gaodynasty.gdynworld.api.ui.Style.Display;
import com.gaodynasty.gdynworld.api.ui.Style.Justify;
import com.gaodynasty.gdynworld.api.ui.Style.Length;
import com.gaodynasty.gdynworld.api.ui.Style.Position;
import com.gaodynasty.gdynworld.api.ui.Theme;
import com.gaodynasty.gdynworld.api.ui.UiBlueprint;
import com.gaodynasty.gdynworld.api.ui.UiCommand;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.uikit.world.WorldUiPanel;
import org.joml.Quaternionf;
import com.gaodynasty.gdynworld.internal.client.uikit.input.UiInput;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.LayoutBox;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.LayoutEngine;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.TextMeasure;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiAnimator;
import com.gaodynasty.gdynworld.internal.client.uikit.style.StyleResolver;
import com.gaodynasty.gdynworld.internal.client.uikit.style.Themes;
import com.gaodynasty.gdynworld.internal.client.uikit.style.UssParser;
import com.gaodynasty.gdynworld.internal.client.uikit.text.ExprEval;
import com.gaodynasty.gdynworld.internal.client.uikit.text.TextLayout;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.Reconciler;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import com.gaodynasty.gdynworld.internal.client.uikit.widgets.CodeHighlighter;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 离线 UI Kit 单元测试（不启动 Minecraft、不依赖 JUnit，纯 Java 可直接跑）。
 * 覆盖：45+ 精确坐标布局用例（Flex / Grid / Stack / Absolute / 像素对齐 / 增量重算 / 虚拟列表）、
 * USS 解析与报错行号、层叠优先级、暮色主题 WCAG 对比度、UiState 响应式与构树期禁改、Reconciler 与热重载。
 */
public final class UiKitCheck {
    private static int passed = 0;
    private static int failed = 0;
    private static final float EPS = 0.01f;
    private static final TextMeasure MONO = TextMeasure.monospace(6f, 10f);

    public static void main(String[] args) throws Exception {
        // ---- Layout tests (47 cases) ----
        testFlexRowBasic();
        testFlexColBasic();
        testFlexRowGap();
        testFlexColGap();
        testFlexPadding();
        testFlexMargin();
        testFlexGrowSingle();
        testFlexGrowWeighted();
        testFlexColGrow();
        testFlexShrink();
        testFlexShrinkZero();
        testFlexBasis();
        testFlexWrapTwoLines();
        testFlexWrapThreeLinesWithGaps();
        testJustifyStart();
        testJustifyCenter();
        testJustifyEnd();
        testJustifySpaceBetween();
        testJustifySpaceAround();
        testJustifySpaceEvenly();
        testAlignItemsStart();
        testAlignItemsCenter();
        testAlignItemsEnd();
        testAlignItemsStretch();
        testAlignSelfOverride();
        testMinWidthClamp();
        testMaxWidthClamp();
        testMinMaxHeightClamp();
        testPercentSize();
        testAspectRatioFromWidth();
        testAspectRatioFromHeight();
        testDisplayNoneSkipped();
        testNestedFlex();
        testGridFixedColumns();
        testGridFrColumns();
        testGridMixedColumns();
        testGridAutoColumn();
        testGridAutoMinFit();
        testGridRowColGap();
        testStackOverlap();
        testAbsoluteLeftTop();
        testAbsoluteRightBottom();
        testAbsoluteLeftRightStretch();
        testAbsoluteTopBottomStretch();
        testPixelSnapScales1To6();
        testIncrementalDirtySubtreeLayout();
        testVirtualList10kItems();

        // ---- Style & Theme tests ----
        testUssParseAndCombinators();
        testUssWidthMediaRule();
        testUssErrorLineReporting();
        testCascadeSpecificityAndInline();
        testHoverColorDoesNotMarkLayoutDirty();
        testDuskThemeContrastWcagAA();

        // ---- Reactive State & Reconciler tests ----
        testScopedReactiveRebuild();
        testMutateStateDuringBuildThrows();
        testReconcilerPreservesNodeAndState();
        testReconcilerRejectsDuplicateAndMissingKeys();
        testHotReloadMigratesViewState();

        // ---- Batch 2: Animator, ExprEval, TextLayout, Tier-1 Controls & Leak check ----
        testAnimatorFloatColorAndReducedMotion();
        testExprEvalMathExpressions();
        testTextLayoutCjkAndEnglishWrapAndEllipsis();
        testTier1ControlInteractions();
        testDuskBadgeContrastWcagAA();
        testRepeatedOpenDispose200NoLeak();

        // ---- Batch 3: EditHistory, Field/Inspector, Dock, UiCommand fuzzy search ----
        testEditHistoryUndoRedoMerge();
        testFieldValidationMultiAndUndo();
        testDockSplitTabsSerializeReset();
        testCommandPaletteFuzzySearch();

        // ---- Batch 5: Curve, Gradient, CodeHighlighter, Graph auto-layout ----
        testCurveEvaluateAndEdit();
        testGradientSampling();
        testCodeHighlighterJavaAndGlsl();
        testGraphLayeredAutoLayoutNoOverlap();

        // ---- Batch 7: Paper/Vanilla contrast, WorldUiPanel raycast, UiBlueprint .ui.json, Timeline ----
        testPaperAndVanillaThemesContrastWcagAA();
        testWorldUiPanelRaycastAndClick();
        testUiBlueprintJsonRoundtripAndBind();
        testTimelineScrubPlayhead();
        SessionCheck.run(UiKitCheck::check);
        com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterCheck.run(UiKitCheck::check);
        Graph deep = new Graph();
        for (int i = 0; i < 30; i++) {
            deep.addNode("n" + i, "n", "", 0);
            if (i > 0) deep.connect("n" + (i - 1), "", "n" + i, "");
        }
        deep.autoLayoutTree(18, 24);
        deep.fit(400, 200);
        float top = deep.node("n0").y * deep.zoom + deep.panY;
        check("graph-fit-deep", deep.zoom >= 0.6f && top >= 0 && top < 60, "zoom " + deep.zoom + ", first node at " + top);

        // ---- 手势、编辑、停靠、标记 ----
        testTextEditing();
        testWheelPageAndWindowDrag();
        testDockMoveAndTake();
        testTreeKeys();
        testMarkup();
        testWidgets();
        testGlassContrast();

        System.out.println("UiKitCheck: " + passed + " passed, " + failed + " failed.");
        if (failed > 0) System.exit(1);
    }

    // ---- Helpers ----

    private static UiNode box(float w, float h) {
        UiNode n = new UiNode("box");
        if (!Float.isNaN(w)) n.inlineStyle.width(w);
        if (!Float.isNaN(h)) n.inlineStyle.height(h);
        return n;
    }

    private static UiNode row(float w, float h) {
        UiNode n = box(w, h);
        n.inlineStyle.display(Display.FLEX).direction(Direction.ROW);
        return n;
    }

    private static UiNode col(float w, float h) {
        UiNode n = box(w, h);
        n.inlineStyle.display(Display.FLEX).direction(Direction.COLUMN);
        return n;
    }

    private static UiNode add(UiNode parent, UiNode child) {
        child.parent = parent;
        parent.children.add(child);
        return child;
    }

    private static int runLayout(UiNode root, float w, float h, float scale) {
        return new LayoutEngine(MONO, scale).layout(root, w, h);
    }

    private static void runLayout(UiNode root, float w, float h) {
        runLayout(root, w, h, 1f);
    }

    private static void check(String name, boolean cond, String detail) {
        if (cond) {
            passed++;
        } else {
            failed++;
            System.err.println("FAIL [" + name + "]: " + detail);
        }
    }

    private static void checkBox(String name, UiNode n, float x, float y, float w, float h) {
        boolean ok = Math.abs(n.box.x - x) <= EPS
                && Math.abs(n.box.y - y) <= EPS
                && Math.abs(n.box.w - w) <= EPS
                && Math.abs(n.box.h - h) <= EPS;
        check(name, ok, String.format("expected (%.2f, %.2f, %.2f, %.2f) got (%.2f, %.2f, %.2f, %.2f)",
                x, y, w, h, n.box.x, n.box.y, n.box.w, n.box.h));
    }

    // ---- 1..33 Flex tests ----

    private static void testFlexRowBasic() {
        UiNode r = row(200, 40);
        UiNode a = add(r, box(30, 20));
        UiNode b = add(r, box(50, 20));
        UiNode c = add(r, box(40, 20));
        runLayout(r, 200, 40);
        checkBox("flex-row-a", a, 0, 0, 30, 20);
        checkBox("flex-row-b", b, 30, 0, 50, 20);
        checkBox("flex-row-c", c, 80, 0, 40, 20);
    }

    private static void testFlexColBasic() {
        UiNode r = col(100, 200);
        UiNode a = add(r, box(40, 20));
        UiNode b = add(r, box(40, 35));
        UiNode c = add(r, box(40, 15));
        runLayout(r, 100, 200);
        checkBox("flex-col-a", a, 0, 0, 40, 20);
        checkBox("flex-col-b", b, 0, 20, 40, 35);
        checkBox("flex-col-c", c, 0, 55, 40, 15);
    }

    private static void testFlexRowGap() {
        UiNode r = row(200, 40);
        r.inlineStyle.gap(10);
        UiNode a = add(r, box(30, 20));
        UiNode b = add(r, box(30, 20));
        UiNode c = add(r, box(30, 20));
        runLayout(r, 200, 40);
        checkBox("flex-row-gap-a", a, 0, 0, 30, 20);
        checkBox("flex-row-gap-b", b, 40, 0, 30, 20);
        checkBox("flex-row-gap-c", c, 80, 0, 30, 20);
    }

    private static void testFlexColGap() {
        UiNode r = col(100, 200);
        r.inlineStyle.gap(8);
        UiNode a = add(r, box(50, 20));
        UiNode b = add(r, box(50, 20));
        runLayout(r, 100, 200);
        checkBox("flex-col-gap-a", a, 0, 0, 50, 20);
        checkBox("flex-col-gap-b", b, 0, 28, 50, 20);
    }

    private static void testFlexPadding() {
        UiNode r = row(200, 60);
        r.inlineStyle.padding(10, 12, 14, 8);
        UiNode a = add(r, box(40, 20));
        runLayout(r, 200, 60);
        checkBox("flex-padding-a", a, 8, 10, 40, 20);
    }

    private static void testFlexMargin() {
        UiNode r = row(200, 60);
        UiNode a = add(r, box(40, 20));
        a.inlineStyle.margin(5, 6, 7, 4);
        UiNode b = add(r, box(30, 20));
        b.inlineStyle.margin(0, 0, 0, 10);
        runLayout(r, 200, 60);
        checkBox("flex-margin-a", a, 4, 5, 40, 20);
        checkBox("flex-margin-b", b, 60, 0, 30, 20);
    }

    private static void testFlexGrowSingle() {
        UiNode r = row(200, 40);
        UiNode a = add(r, box(50, 20));
        UiNode b = add(r, box(0, 20));
        b.inlineStyle.grow(1);
        UiNode c = add(r, box(30, 20));
        runLayout(r, 200, 40);
        checkBox("flex-grow-single-a", a, 0, 0, 50, 20);
        checkBox("flex-grow-single-b", b, 50, 0, 120, 20);
        checkBox("flex-grow-single-c", c, 170, 0, 30, 20);
    }

    private static void testFlexGrowWeighted() {
        UiNode r = row(400, 40);
        UiNode a = add(r, box(0, 20)); a.inlineStyle.grow(1);
        UiNode b = add(r, box(0, 20)); b.inlineStyle.grow(2);
        UiNode c = add(r, box(0, 20)); c.inlineStyle.grow(1);
        runLayout(r, 400, 40);
        checkBox("flex-grow-w-a", a, 0, 0, 100, 20);
        checkBox("flex-grow-w-b", b, 100, 0, 200, 20);
        checkBox("flex-grow-w-c", c, 300, 0, 100, 20);
    }

    private static void testFlexColGrow() {
        UiNode r = col(100, 150);
        UiNode a = add(r, box(100, 30));
        UiNode b = add(r, box(100, 0)); b.inlineStyle.grow(1);
        runLayout(r, 100, 150);
        checkBox("flex-col-grow-a", a, 0, 0, 100, 30);
        checkBox("flex-col-grow-b", b, 0, 30, 100, 120);
    }

    private static void testFlexShrink() {
        UiNode r = row(100, 40);
        UiNode a = add(r, box(100, 20));
        UiNode b = add(r, box(100, 20));
        runLayout(r, 100, 40);
        checkBox("flex-shrink-a", a, 0, 0, 50, 20);
        checkBox("flex-shrink-b", b, 50, 0, 50, 20);
    }

    private static void testFlexShrinkZero() {
        UiNode r = row(100, 40);
        UiNode a = add(r, box(60, 20)); a.inlineStyle.shrink(0);
        UiNode b = add(r, box(80, 20)); b.inlineStyle.shrink(1);
        runLayout(r, 100, 40);
        checkBox("flex-shrink0-a", a, 0, 0, 60, 20);
        checkBox("flex-shrink0-b", b, 60, 0, 40, 20);
    }

    private static void testFlexBasis() {
        UiNode r = row(200, 40);
        UiNode a = add(r, box(30, 20)); a.inlineStyle.basis(Length.px(80));
        UiNode b = add(r, box(50, 20));
        runLayout(r, 200, 40);
        checkBox("flex-basis-a", a, 0, 0, 80, 20);
        checkBox("flex-basis-b", b, 80, 0, 50, 20);
    }

    private static void testFlexWrapTwoLines() {
        UiNode r = row(100, 100);
        r.inlineStyle.wrap(true);
        UiNode a = add(r, box(60, 20));
        UiNode b = add(r, box(60, 25));
        runLayout(r, 100, 100);
        checkBox("flex-wrap2-a", a, 0, 0, 60, 20);
        checkBox("flex-wrap2-b", b, 0, 20, 60, 25);
    }

    private static void testFlexWrapThreeLinesWithGaps() {
        UiNode r = row(100, 120);
        r.inlineStyle.wrap(true).rowGap(5).colGap(10);
        UiNode a = add(r, box(45, 20));
        UiNode b = add(r, box(45, 20));
        UiNode c = add(r, box(60, 15));
        UiNode d = add(r, box(60, 10));
        runLayout(r, 100, 120);
        checkBox("flex-wrap3-a", a, 0, 0, 45, 20);
        checkBox("flex-wrap3-b", b, 55, 0, 45, 20);
        checkBox("flex-wrap3-c", c, 0, 25, 60, 15);
        checkBox("flex-wrap3-d", d, 0, 45, 60, 10);
    }

    private static void testJustifyStart() {
        UiNode r = row(200, 40);
        r.inlineStyle.justifyContent(Justify.START);
        UiNode a = add(r, box(40, 20));
        runLayout(r, 200, 40);
        checkBox("justify-start", a, 0, 0, 40, 20);
    }

    private static void testJustifyCenter() {
        UiNode r = row(200, 40);
        r.inlineStyle.justifyContent(Justify.CENTER);
        UiNode a = add(r, box(40, 20));
        UiNode b = add(r, box(40, 20));
        runLayout(r, 200, 40);
        checkBox("justify-center-a", a, 60, 0, 40, 20);
        checkBox("justify-center-b", b, 100, 0, 40, 20);
    }

    private static void testJustifyEnd() {
        UiNode r = row(200, 40);
        r.inlineStyle.justifyContent(Justify.END);
        UiNode a = add(r, box(40, 20));
        runLayout(r, 200, 40);
        checkBox("justify-end", a, 160, 0, 40, 20);
    }

    private static void testJustifySpaceBetween() {
        UiNode r = row(200, 40);
        r.inlineStyle.justifyContent(Justify.SPACE_BETWEEN);
        UiNode a = add(r, box(20, 20));
        UiNode b = add(r, box(20, 20));
        UiNode c = add(r, box(20, 20));
        runLayout(r, 200, 40);
        checkBox("justify-sb-a", a, 0, 0, 20, 20);
        checkBox("justify-sb-b", b, 90, 0, 20, 20);
        checkBox("justify-sb-c", c, 180, 0, 20, 20);
    }

    private static void testJustifySpaceAround() {
        UiNode r = row(200, 40);
        r.inlineStyle.justifyContent(Justify.SPACE_AROUND);
        UiNode a = add(r, box(40, 20));
        UiNode b = add(r, box(40, 20));
        runLayout(r, 200, 40);
        // leftover=120, slot=60, start=30, step=40+60=100
        checkBox("justify-sa-a", a, 30, 0, 40, 20);
        checkBox("justify-sa-b", b, 130, 0, 40, 20);
    }

    private static void testJustifySpaceEvenly() {
        UiNode r = row(200, 40);
        r.inlineStyle.justifyContent(Justify.SPACE_EVENLY);
        UiNode a = add(r, box(40, 20));
        UiNode b = add(r, box(40, 20));
        runLayout(r, 200, 40);
        // leftover=120, slot=40 -> 40, 120
        checkBox("justify-se-a", a, 40, 0, 40, 20);
        checkBox("justify-se-b", b, 120, 0, 40, 20);
    }

    private static void testAlignItemsStart() {
        UiNode r = row(200, 60);
        r.inlineStyle.alignItems(Align.START);
        UiNode a = add(r, box(40, 20));
        runLayout(r, 200, 60);
        checkBox("align-start", a, 0, 0, 40, 20);
    }

    private static void testAlignItemsCenter() {
        UiNode r = row(200, 60);
        r.inlineStyle.alignItems(Align.CENTER);
        UiNode a = add(r, box(40, 20));
        runLayout(r, 200, 60);
        checkBox("align-center", a, 0, 20, 40, 20);
    }

    private static void testAlignItemsEnd() {
        UiNode r = row(200, 60);
        r.inlineStyle.alignItems(Align.END);
        UiNode a = add(r, box(40, 20));
        runLayout(r, 200, 60);
        checkBox("align-end", a, 0, 40, 40, 20);
    }

    private static void testAlignItemsStretch() {
        UiNode r = row(200, 60);
        r.inlineStyle.alignItems(Align.STRETCH);
        UiNode a = add(r, box(40, Float.NaN));
        runLayout(r, 200, 60);
        checkBox("align-stretch", a, 0, 0, 40, 60);
    }

    private static void testAlignSelfOverride() {
        UiNode r = row(200, 60);
        r.inlineStyle.alignItems(Align.START);
        UiNode a = add(r, box(40, 20));
        UiNode b = add(r, box(40, 20)); b.inlineStyle.alignSelf(Align.END);
        runLayout(r, 200, 60);
        checkBox("align-self-a", a, 0, 0, 40, 20);
        checkBox("align-self-b", b, 40, 40, 40, 20);
    }

    private static void testMinWidthClamp() {
        UiNode r = row(100, 40);
        UiNode a = add(r, box(80, 20)); a.inlineStyle.minWidth(60);
        UiNode b = add(r, box(80, 20));
        runLayout(r, 100, 40);
        checkBox("min-width-a", a, 0, 0, 60, 20);
    }

    private static void testMaxWidthClamp() {
        UiNode r = row(300, 40);
        UiNode a = add(r, box(0, 20)); a.inlineStyle.grow(1).maxWidth(100);
        runLayout(r, 300, 40);
        checkBox("max-width-a", a, 0, 0, 100, 20);
    }

    private static void testMinMaxHeightClamp() {
        UiNode r = col(100, 200);
        UiNode a = add(r, box(50, 10)); a.inlineStyle.minHeight(25);
        UiNode b = add(r, box(50, 120)); b.inlineStyle.maxHeight(40);
        runLayout(r, 100, 200);
        checkBox("min-height-a", a, 0, 0, 50, 25);
        checkBox("max-height-b", b, 0, 25, 50, 40);
    }

    private static void testPercentSize() {
        UiNode r = row(200, 100);
        UiNode a = add(r, box(Float.NaN, Float.NaN));
        a.inlineStyle.width(Length.percent(25)).height(Length.percent(50));
        runLayout(r, 200, 100);
        checkBox("percent-size", a, 0, 0, 50, 50);
    }

    private static void testAspectRatioFromWidth() {
        UiNode r = row(200, 200);
        UiNode a = add(r, box(100, Float.NaN));
        a.inlineStyle.aspectRatio(2f);
        runLayout(r, 200, 200);
        checkBox("aspect-from-w", a, 0, 0, 100, 50);
    }

    private static void testAspectRatioFromHeight() {
        UiNode r = row(200, 200);
        UiNode a = add(r, box(Float.NaN, 40));
        a.inlineStyle.aspectRatio(1.5f);
        runLayout(r, 200, 200);
        checkBox("aspect-from-h", a, 0, 0, 60, 40);
    }

    private static void testDisplayNoneSkipped() {
        UiNode r = row(200, 40);
        UiNode a = add(r, box(40, 20));
        UiNode hidden = add(r, box(50, 20)); hidden.inlineStyle.display(Display.NONE);
        UiNode b = add(r, box(40, 20));
        runLayout(r, 200, 40);
        checkBox("display-none-hidden", hidden, 0, 0, 0, 0);
        checkBox("display-none-b", b, 40, 0, 40, 20);
    }

    private static void testNestedFlex() {
        UiNode root = col(300, 200);
        root.inlineStyle.padding(10).gap(10);
        UiNode header = add(root, row(Float.NaN, 30));
        header.inlineStyle.width(Length.percent(100)).justifyContent(Justify.SPACE_BETWEEN);
        UiNode title = add(header, box(80, 30));
        UiNode close = add(header, box(20, 30));
        UiNode body = add(root, box(Float.NaN, 0));
        body.inlineStyle.width(Length.percent(100)).grow(1);
        runLayout(root, 300, 200);
        checkBox("nested-header", header, 10, 10, 280, 30);
        checkBox("nested-title", title, 10, 10, 80, 30);
        checkBox("nested-close", close, 270, 10, 20, 30);
        checkBox("nested-body", body, 10, 50, 280, 140);
    }

    // ---- 34..39 Grid tests ----

    private static void testGridFixedColumns() {
        UiNode g = box(200, 100);
        g.inlineStyle.display(Display.GRID).gridColumns(Length.px(60), Length.px(80));
        UiNode a = add(g, box(Float.NaN, 20));
        UiNode b = add(g, box(Float.NaN, 30));
        UiNode c = add(g, box(Float.NaN, 25));
        UiNode d = add(g, box(Float.NaN, 25));
        runLayout(g, 200, 100);
        checkBox("grid-fixed-a", a, 0, 0, 60, 20);
        checkBox("grid-fixed-b", b, 60, 0, 80, 30);
        checkBox("grid-fixed-c", c, 0, 30, 60, 25);
        checkBox("grid-fixed-d", d, 60, 30, 80, 25);
    }

    private static void testGridFrColumns() {
        UiNode g = box(300, 100);
        g.inlineStyle.display(Display.GRID).gridColumns(Length.fr(1), Length.fr(2));
        UiNode a = add(g, box(Float.NaN, 20));
        UiNode b = add(g, box(Float.NaN, 20));
        runLayout(g, 300, 100);
        checkBox("grid-fr-a", a, 0, 0, 100, 20);
        checkBox("grid-fr-b", b, 100, 0, 200, 20);
    }

    private static void testGridMixedColumns() {
        UiNode g = box(400, 100);
        g.inlineStyle.display(Display.GRID).gridColumns(Length.px(50), Length.percent(25), Length.fr(1));
        UiNode a = add(g, box(Float.NaN, 20));
        UiNode b = add(g, box(Float.NaN, 20));
        UiNode c = add(g, box(Float.NaN, 20));
        runLayout(g, 400, 100);
        // 50, 100, 250
        checkBox("grid-mix-a", a, 0, 0, 50, 20);
        checkBox("grid-mix-b", b, 50, 0, 100, 20);
        checkBox("grid-mix-c", c, 150, 0, 250, 20);
    }

    private static void testGridAutoColumn() {
        UiNode g = box(200, 100);
        g.inlineStyle.display(Display.GRID).gridColumns(Length.AUTO, Length.fr(1));
        UiNode label = new UiNode("text"); label.text = "Hello"; // 5 * 6 = 30px
        add(g, label);
        UiNode field = add(g, box(Float.NaN, 20));
        runLayout(g, 200, 100);
        checkBox("grid-auto-label", label, 0, 0, 30, 20);
        checkBox("grid-auto-field", field, 30, 0, 170, 20);
    }

    private static void testGridAutoMinFit() {
        UiNode g = box(250, 100);
        g.inlineStyle.display(Display.GRID).gridAutoMin(80).colGap(10);
        // floor((250 + 10) / (80 + 10)) = floor(260 / 90) = 2 cols -> each (250-10)/2 = 120
        UiNode a = add(g, box(Float.NaN, 20));
        UiNode b = add(g, box(Float.NaN, 20));
        UiNode c = add(g, box(Float.NaN, 20));
        runLayout(g, 250, 100);
        checkBox("grid-autofit-a", a, 0, 0, 120, 20);
        checkBox("grid-autofit-b", b, 130, 0, 120, 20);
        checkBox("grid-autofit-c", c, 0, 20, 120, 20);
    }

    private static void testGridRowColGap() {
        UiNode g = box(210, 100);
        g.inlineStyle.display(Display.GRID).gridColumns(Length.fr(1), Length.fr(1)).colGap(10).rowGap(8);
        UiNode a = add(g, box(Float.NaN, 20));
        UiNode b = add(g, box(Float.NaN, 20));
        UiNode c = add(g, box(Float.NaN, 20));
        runLayout(g, 210, 100);
        checkBox("grid-gap-a", a, 0, 0, 100, 20);
        checkBox("grid-gap-b", b, 110, 0, 100, 20);
        checkBox("grid-gap-c", c, 0, 28, 100, 20);
    }

    // ---- 40..44 Stack & Absolute tests ----

    private static void testStackOverlap() {
        UiNode s = box(100, 100);
        s.inlineStyle.display(Display.STACK).padding(5);
        UiNode a = add(s, box(40, 40));
        UiNode b = add(s, box(20, 10));
        runLayout(s, 100, 100);
        checkBox("stack-a", a, 5, 5, 40, 40);
        checkBox("stack-b", b, 5, 5, 20, 10);
    }

    private static void testAbsoluteLeftTop() {
        UiNode p = box(200, 100);
        UiNode c = add(p, box(30, 20));
        c.inlineStyle.position(Position.ABSOLUTE).left(12).top(15);
        runLayout(p, 200, 100);
        checkBox("abs-lt", c, 12, 15, 30, 20);
    }

    private static void testAbsoluteRightBottom() {
        UiNode p = box(200, 100);
        UiNode c = add(p, box(30, 20));
        c.inlineStyle.position(Position.ABSOLUTE).right(10).bottom(5);
        runLayout(p, 200, 100);
        checkBox("abs-rb", c, 160, 75, 30, 20);
    }

    private static void testAbsoluteLeftRightStretch() {
        UiNode p = box(200, 100);
        UiNode c = add(p, box(Float.NaN, 20));
        c.inlineStyle.position(Position.ABSOLUTE).left(20).right(30).top(10);
        runLayout(p, 200, 100);
        checkBox("abs-lr-stretch", c, 20, 10, 150, 20);
    }

    private static void testAbsoluteTopBottomStretch() {
        UiNode p = box(200, 100);
        UiNode c = add(p, box(25, Float.NaN));
        c.inlineStyle.position(Position.ABSOLUTE).left(5).top(10).bottom(15);
        runLayout(p, 200, 100);
        checkBox("abs-tb-stretch", c, 5, 10, 25, 75);
    }

    // ---- 45..47 Pixel snap, incremental layout, virtual list ----

    private static void testPixelSnapScales1To6() {
        for (int scale = 1; scale <= 6; scale++) {
            UiNode r = row(100, 30);
            UiNode a = add(r, box(0, 20)); a.inlineStyle.grow(1);
            UiNode b = add(r, box(0, 20)); b.inlineStyle.grow(1);
            UiNode c = add(r, box(0, 20)); c.inlineStyle.grow(1);
            runLayout(r, 100, 30, scale);
            // Every snapped coordinate * scale must be an exact integer
            boolean aligned = isInt(a.box.x * scale) && isInt(a.box.w * scale)
                    && isInt(b.box.x * scale) && isInt(b.box.w * scale)
                    && isInt(c.box.x * scale) && isInt(c.box.w * scale)
                    && Math.abs((a.box.w + b.box.w + c.box.w) - 100f) <= (1f / scale) + 0.001f;
            check("pixel-snap-scale-" + scale, aligned,
                    "widths=" + a.box.w + "," + b.box.w + "," + c.box.w + " at scale=" + scale);
        }
        // Verify 1px snap helper
        check("pixel-snap-helper-scale3", Math.abs(LayoutBox.snap(10.34f, 3f) - (31f / 3f)) < 0.001f,
                "got " + LayoutBox.snap(10.34f, 3f));
    }

    private static boolean isInt(float v) {
        return Math.abs(v - Math.round(v)) < 0.002f;
    }

    private static void testIncrementalDirtySubtreeLayout() {
        UiNode root = row(200, 100);
        UiNode left = add(root, col(100, 100));
        UiNode l1 = add(left, box(50, 20));
        UiNode l2 = add(left, box(50, 20));
        UiNode right = add(root, col(100, 100));
        UiNode r1 = add(right, box(50, 20));
        UiNode r2 = add(right, box(50, 20));

        int first = runLayout(root, 200, 100, 1f);
        clearSubtreeDirty(root);
        // Dirty only r1
        r1.inlineStyle.height(30);
        r1.markDirty(UiNode.DIRTY_LAYOUT);
        int second = runLayout(root, 200, 100, 1f);
        check("incremental-layout-skips-clean", first == 7 && second < first,
                "first=" + first + ", second=" + second);
        checkBox("incremental-r2-shifted", r2, 100, 30, 50, 20);
        checkBox("incremental-l1-intact", l1, 0, 0, 50, 20);
        checkBox("incremental-l2-intact", l2, 0, 20, 50, 20);
    }

    private static void clearSubtreeDirty(UiNode n) {
        n.subtreeDirty = false;
        for (UiNode c : n.children) clearSubtreeDirty(c);
    }

    private static void testVirtualList10kItems() {
        List<String> items = new ArrayList<>(10_000);
        for (int i = 0; i < 10_000; i++) items.add("Item #" + i);

        UiNode root = new UiNode("root");
        root.inlineStyle.width(200).height(100);
        Build.rebuildScope(root, () -> {
            Build.active().list(items, s -> s, 20, item -> Build.active().box().id(item))
                    .width(200).height(100);
        });
        UiNode list = root.children.get(0);
        runLayout(root, 200, 100);

        check("vlist-content-height", Math.abs(list.box.contentH - 200_000f) < EPS,
                "contentH=" + list.box.contentH);
        check("vlist-only-visible-built", list.children.size() > 0 && list.children.size() <= 20,
                "built=" + list.children.size());

        // Scroll to row 500 (y = 10000) and rebuild visible window
        list.scrollY = 10_000f;
        Build.rebuildVirtualList(list);
        runLayout(root, 200, 100);
        UiNode firstRow = list.children.get(0);
        float expectedY = list.virtualStartIndex * 20f;
        check("vlist-scrolled-start", list.virtualStartIndex == 499,
                "startIndex=" + list.virtualStartIndex);
        check("vlist-scrolled-row-y", Math.abs(firstRow.box.y - expectedY) < EPS,
                "rowY=" + firstRow.box.y + " expected=" + expectedY);
    }

    // ---- Style & Theme tests ----

    private static void testUssParseAndCombinators() {
        String css = """
                /* header comment */
                :root { --accent: #38bdf8; }
                window > row .tag, button.primary {
                    background: var(--accent);
                    padding: 4px 8px;
                    border-radius: 6px;
                }
                """;
        UssParser.Sheet sheet = UssParser.parse("test.uss", css);
        check("uss-no-errors", sheet.errors().isEmpty(), "errors=" + sheet.errors());
        check("uss-var-parsed", "#38bdf8".equals(sheet.vars().get("--accent")), "vars=" + sheet.vars());

        UiNode win = new UiNode("window");
        UiNode r = add(win, new UiNode("row"));
        UiNode tag = add(r, new UiNode("box")); tag.classes.add("tag");
        Theme theme = new Theme("test", sheet.vars());
        StyleResolver.resolveTree(win, theme, sheet, null, 400);

        check("uss-combinator-match",
                tag.computedStyle.background != null && tag.computedStyle.background == 0xFF38BDF8,
                "bg=" + tag.computedStyle.background);
        check("uss-padding-shorthand",
                tag.computedStyle.padding != null && tag.computedStyle.padding.top() == 4f && tag.computedStyle.padding.left() == 8f,
                "pad=" + tag.computedStyle.padding);
    }

    private static void testUssWidthMediaRule() {
        String css = """
                box { width: 200px; }
                @width < 360px {
                    box { width: 120px; }
                }
                """;
        UssParser.Sheet sheet = UssParser.parse("media.uss", css);
        UiNode n = new UiNode("box");
        StyleResolver.resolveTree(n, Themes.dusk(), sheet, null, 500);
        check("uss-media-wide", n.computedStyle.width != null && n.computedStyle.width.value() == 200f,
                "wide=" + n.computedStyle.width);
        n.markDirty(UiNode.DIRTY_STYLE);
        StyleResolver.resolveTree(n, Themes.dusk(), sheet, null, 300);
        check("uss-media-narrow", n.computedStyle.width != null && n.computedStyle.width.value() == 120f,
                "narrow=" + n.computedStyle.width);
    }

    private static void testUssErrorLineReporting() {
        String bad = "box {\n  unknown-prop: 12px;\n  color: notacolor;\n}\n";
        UssParser.Sheet sheet = UssParser.parse("bad.uss", bad);
        check("uss-error-count", sheet.errors().size() >= 2, "errors=" + sheet.errors());
        boolean hasLine2 = sheet.errors().stream().anyMatch(e -> e.line() == 2 && "bad.uss".equals(e.source()));
        boolean hasLine3 = sheet.errors().stream().anyMatch(e -> e.line() == 3 && "bad.uss".equals(e.source()));
        check("uss-error-lines", hasLine2 && hasLine3, "errors=" + sheet.errors());
    }

    private static void testCascadeSpecificityAndInline() {
        String css = """
                button { background: #111111; }
                button.primary { background: #222222; }
                #ok { background: #333333; }
                """;
        UssParser.Sheet sheet = UssParser.parse("spec.uss", css);
        UiNode b1 = new UiNode("button");
        UiNode b2 = new UiNode("button"); b2.classes.add("primary");
        UiNode b3 = new UiNode("button"); b3.classes.add("primary"); b3.id = "ok";
        UiNode b4 = new UiNode("button"); b4.classes.add("primary"); b4.id = "ok";
        b4.inlineStyle.background(0xFF444444);

        UiNode root = new UiNode("root");
        add(root, b1); add(root, b2); add(root, b3); add(root, b4);
        StyleResolver.resolveTree(root, Themes.dusk(), sheet, null, 400);

        check("spec-type", b1.computedStyle.background == 0xFF111111, "b1=" + b1.computedStyle.background);
        check("spec-class", b2.computedStyle.background == 0xFF222222, "b2=" + b2.computedStyle.background);
        check("spec-id", b3.computedStyle.background == 0xFF333333, "b3=" + b3.computedStyle.background);
        check("spec-inline", b4.computedStyle.background == 0xFF444444, "b4=" + b4.computedStyle.background);
    }

    private static void testHoverColorDoesNotMarkLayoutDirty() {
        String css = """
                button { width: 80px; height: 24px; background: #222222; }
                button:hover { background: #444444; }
                """;
        UssParser.Sheet sheet = UssParser.parse("hover.uss", css);
        UiNode b = new UiNode("button");
        StyleResolver.resolveTree(b, Themes.dusk(), sheet, null, 400);
        b.dirty = 0;

        b.hovered = true;
        b.markDirty(UiNode.DIRTY_STYLE);
        StyleResolver.resolveTree(b, Themes.dusk(), sheet, null, 400);
        check("hover-no-layout-dirty",
                (b.dirty & UiNode.DIRTY_LAYOUT) == 0 && (b.dirty & UiNode.DIRTY_PAINT) != 0,
                "dirty=" + b.dirty);
    }

    private static void testDuskThemeContrastWcagAA() {
        Theme dusk = Themes.dusk();
        int text = dusk.color("--text", 0);
        int bg = dusk.color("--bg", 0);
        int surface = dusk.color("--surface", 0);
        int raised = dusk.color("--surface-raised", 0);
        int hover = dusk.color("--surface-hover", 0);
        int accent = dusk.color("--accent", 0);
        int onAccent = dusk.color("--on-accent", 0);

        check("dusk-contrast-bg", Theme.contrastRatio(text, bg) >= 4.5, "ratio=" + Theme.contrastRatio(text, bg));
        check("dusk-contrast-surface", Theme.contrastRatio(text, surface) >= 4.5, "ratio=" + Theme.contrastRatio(text, surface));
        check("dusk-contrast-raised", Theme.contrastRatio(text, raised) >= 4.5, "ratio=" + Theme.contrastRatio(text, raised));
        check("dusk-contrast-hover", Theme.contrastRatio(text, hover) >= 4.5, "ratio=" + Theme.contrastRatio(text, hover));
        check("dusk-contrast-accent", Theme.contrastRatio(onAccent, accent) >= 4.5, "ratio=" + Theme.contrastRatio(onAccent, accent));
    }

    // ---- Reactive State & Reconciler tests ----

    private static void testScopedReactiveRebuild() {
        UiState<Integer> count = new UiState<>(0);
        AtomicInteger leftRuns = new AtomicInteger();
        AtomicInteger rightRuns = new AtomicInteger();

        UiNode root = new UiNode("root");
        Build.rebuildScope(root, () -> {
            Build ui = Build.active();
            ui.row().build(() -> {
                ui.column().key("left").build(() -> {
                    leftRuns.incrementAndGet();
                    ui.box().id("count-" + count.get());
                });
                ui.column().key("right").build(() -> {
                    rightRuns.incrementAndGet();
                    ui.box().id("static");
                });
            });
        });

        check("reactive-initial", leftRuns.get() == 1 && rightRuns.get() == 1,
                "left=" + leftRuns.get() + " right=" + rightRuns.get());

        // Mutate state -> only left scope should rebuild
        count.set(1);
        int rebuilt = Build.flushRebuilds(root);
        check("reactive-scoped-only", rebuilt == 1 && leftRuns.get() == 2 && rightRuns.get() == 1,
                "rebuilt=" + rebuilt + " left=" + leftRuns.get() + " right=" + rightRuns.get());
    }

    private static void testMutateStateDuringBuildThrows() {
        UiState<Integer> s = new UiState<>(0);
        UiNode root = new UiNode("root");
        boolean threw = false;
        try {
            Build.rebuildScope(root, () -> {
                s.set(42);
            });
        } catch (IllegalStateException ex) {
            threw = ex.getMessage() != null && ex.getMessage().contains("build()");
        }
        check("mutate-in-build-throws", threw, "expected IllegalStateException during build()");
    }

    private static void testReconcilerPreservesNodeAndState() {
        UiNode parent = new UiNode("column");
        Reconciler.Spec a = new Reconciler.Spec("textfield"); a.key = "a"; a.text = "hello";
        Reconciler.Spec b = new Reconciler.Spec("scroll"); b.key = "b";
        List<UiNode> first = Reconciler.reconcile(parent, List.of(a, b), true);
        UiNode nodeA = first.get(0);
        UiNode nodeB = first.get(1);
        nodeA.caretPos = 3;
        nodeA.focused = true;
        nodeB.scrollY = 128f;

        // Reorder b before a and insert c
        Reconciler.Spec c = new Reconciler.Spec("box"); c.key = "c";
        List<UiNode> second = Reconciler.reconcile(parent, List.of(b, c, a), true);
        check("reconcile-identity", second.get(0) == nodeB && second.get(2) == nodeA,
                "identity not preserved");
        check("reconcile-state-kept", nodeA.caretPos == 3 && nodeA.focused && nodeB.scrollY == 128f,
                "caret=" + nodeA.caretPos + " focused=" + nodeA.focused + " scrollY=" + nodeB.scrollY);
    }

    private static void testReconcilerRejectsDuplicateAndMissingKeys() {
        UiNode parent = new UiNode("list");
        Reconciler.Spec a = new Reconciler.Spec("box"); a.key = "dup";
        Reconciler.Spec b = new Reconciler.Spec("box"); b.key = "dup";
        boolean dupThrew = false;
        try {
            Reconciler.reconcile(parent, List.of(a, b), true);
        } catch (IllegalStateException expected) {
            dupThrew = true;
        }
        check("reconcile-reject-dup-key", dupThrew, "duplicate key did not throw");

        Reconciler.Spec noKey = new Reconciler.Spec("box");
        boolean missThrew = false;
        try {
            Reconciler.reconcile(parent, List.of(noKey), true);
        } catch (IllegalStateException expected) {
            missThrew = true;
        }
        check("reconcile-reject-missing-key", missThrew, "missing key did not throw");
    }

    private static void testHotReloadMigratesViewState() {
        class CounterView extends View {
            final UiState<Integer> count = state(0);
            final UiState<String> name = state("init");
            @Override protected void build(Build ui) {}
        }
        CounterView v1 = new CounterView();
        v1.count.set(99);
        v1.name.set("updated");

        CounterView v2 = new CounterView();
        v2.internalMigrateStatesFrom(v1);
        check("hot-reload-migrates-state", v2.count.peek() == 99 && "updated".equals(v2.name.peek()),
                "count=" + v2.count.peek() + " name=" + v2.name.peek());
    }

    // ---- Batch 2 tests ----

    private static void testAnimatorFloatColorAndReducedMotion() {
        UiAnimator anim = new UiAnimator();
        UiAnimator.setReducedMotion(false);
        float v0 = anim.animateFloat("x", 0f, 120, 0);
        float vMid = anim.animateFloat("x", 100f, 120, 0); // starts transition at t=0
        float vHalf = anim.animateFloat("x", 100f, 120, 60);
        float vEnd = anim.animateFloat("x", 100f, 120, 120);
        check("anim-float-curve", v0 == 0f && vMid == 0f && vHalf > 50f && vHalf < 100f && vEnd == 100f,
                "v0=" + v0 + " half=" + vHalf + " end=" + vEnd);

        int c0 = anim.animateColor("c", 0xFF000000, 100, 0);
        anim.animateColor("c", 0xFFFFFFFF, 100, 0);
        int cHalf = anim.animateColor("c", 0xFFFFFFFF, 100, 50);
        int cEnd = anim.animateColor("c", 0xFFFFFFFF, 100, 100);
        check("anim-color-lerp", c0 == 0xFF000000 && ((cHalf >>> 16) & 0xFF) > 128 && cEnd == 0xFFFFFFFF,
                String.format("cHalf=0x%08X cEnd=0x%08X", cHalf, cEnd));

        // Reduced motion completes immediately
        UiAnimator.setReducedMotion(true);
        try {
            anim.animateFloat("rm", 0f, 240, 0);
            float snap = anim.animateFloat("rm", 100f, 240, 1);
            check("anim-reduced-motion-instant", snap == 100f && !anim.hasActive(), "snap=" + snap);
        } finally {
            UiAnimator.setReducedMotion(false);
        }
    }

    private static void testExprEvalMathExpressions() {
        check("expr-basic", Math.abs(ExprEval.eval("16*4") - 64.0) < 1e-6, "got=" + ExprEval.eval("16*4"));
        check("expr-parens", Math.abs(ExprEval.eval("(10 + 5) / 2") - 7.5) < 1e-6, "got=" + ExprEval.eval("(10 + 5) / 2"));
        check("expr-unary", Math.abs(ExprEval.eval("-3.5 + 10 * 2") - 16.5) < 1e-6, "got=" + ExprEval.eval("-3.5 + 10 * 2"));
        check("expr-div-zero", Double.isNaN(ExprEval.eval("5 / 0")), "expected NaN");
        check("expr-invalid", Double.isNaN(ExprEval.eval("abc + 1")), "expected NaN");
    }

    private static void testTextLayoutCjkAndEnglishWrapAndEllipsis() {
        // 5 font sizes & 1.4x line height
        check("font-snap-5", TextLayout.snapFontSize(10) == 11
                && TextLayout.snapFontSize(12) == 12
                && TextLayout.snapFontSize(13) == 13
                && TextLayout.snapFontSize(16) == 16
                && TextLayout.snapFontSize(22) == 20, "snap failed");
        check("font-line-height", TextLayout.lineHeight(20) == 28f, "lh=" + TextLayout.lineHeight(20));

        // CJK no leading punctuation: "你好世界，测试" with 4 chars/line (24px at 6px/char)
        // Raw cut at 4 would put '，' at start of line 2 -> must pull '界' to line 2 so '，' is never at line start!
        List<String> cjkLines = TextLayout.wrap("你好世界，测试", 12, 24f, MONO);
        boolean noLeadingPunct = cjkLines.size() >= 2 && !TextLayout.isNoLineStart(cjkLines.get(1).charAt(0));
        check("text-cjk-no-leading-punct", noLeadingPunct, "lines=" + cjkLines);

        // English word wrap: "hello world test" with 10 chars/line (60px) -> "hello", "world test"
        List<String> enLines = TextLayout.wrap("hello world test", 12, 60f, MONO);
        check("text-en-word-wrap", enLines.size() == 2 && "hello".equals(enLines.get(0)) && "world test".equals(enLines.get(1)),
                "lines=" + enLines);

        // Ellipsis truncation flag
        TextLayout.EllipsisResult e1 = TextLayout.ellipsis("Short", 12, 60f, MONO);
        TextLayout.EllipsisResult e2 = TextLayout.ellipsis("VeryLongStringHere", 12, 36f, MONO);
        check("text-ellipsis", !e1.truncated() && e2.truncated() && e2.text().endsWith("…"),
                "e1=" + e1 + " e2=" + e2);
    }

    private static void testTier1ControlInteractions() {
        UiState<Boolean> tog = new UiState<>(false);
        UiState<Boolean> chk = new UiState<>(false);
        UiState<String> rad = new UiState<>("A");
        UiState<Double> sld = new UiState<>(20.0);
        UiState<Double> num = new UiState<>(10.0);
        UiState<String> drop = new UiState<>("Low");
        UiState<String> tab = new UiState<>("t1");
        UiState<Boolean> colOpen = new UiState<>(true);

        UiNode root = new UiNode("root");
        root.inlineStyle.width(300).height(300);
        Runnable buildFn = () -> {
            Build ui = Build.active();
            ui.column().width(280).gap(4).build(() -> {
                ui.toggle(tog);
                ui.checkbox(chk, "Opt");
                ui.radio(rad, "B", "Choice B");
                ui.slider(sld, 0, 100, 5).width(100);
                ui.numberField(num, 0, 200, 1).width(80);
                ui.dropdown(drop, List.of("Low", "High"), s -> s).width(100);
                ui.tabs(tab, List.of("t1", "t2"), s -> s).width(100);
                ui.collapsible("Sec", colOpen).build(() -> ui.box().height(20));
            });
        };
        Build.rebuildScope(root, buildFn);
        runLayout(root, 300, 300);

        UiNode col = root.children.get(0);
        UiNode nTog = col.children.get(0);
        UiNode nChk = col.children.get(1);
        UiNode nRad = col.children.get(2);
        UiNode nSld = col.children.get(3);
        UiNode nNum = col.children.get(4);
        UiNode nDrop = col.children.get(5);
        UiNode nTabs = col.children.get(6);
        UiNode nColl = col.children.get(7);

        UiInput input = new UiInput();
        // Click toggle
        input.mouseDown(root, nTog.box.x + 5, nTog.box.y + 5, 0, 0);
        input.mouseUp(root, nTog.box.x + 5, nTog.box.y + 5, 0, 0);
        check("ctrl-toggle", Boolean.TRUE.equals(tog.peek()), "tog=" + tog.peek());

        // Click checkbox
        input.mouseDown(root, nChk.box.x + 5, nChk.box.y + 5, 0, 0);
        input.mouseUp(root, nChk.box.x + 5, nChk.box.y + 5, 0, 0);
        check("ctrl-checkbox", Boolean.TRUE.equals(chk.peek()), "chk=" + chk.peek());

        // Click radio B
        input.mouseDown(root, nRad.box.x + 5, nRad.box.y + 5, 0, 0);
        input.mouseUp(root, nRad.box.x + 5, nRad.box.y + 5, 0, 0);
        check("ctrl-radio", "B".equals(rad.peek()), "rad=" + rad.peek());

        // Drag slider to 75%
        input.mouseDown(root, nSld.box.x + 50, nSld.box.y + 5, 0, 0);
        input.mouseDrag(root, nSld.box.x + 75, nSld.box.y + 5, 0);
        input.mouseUp(root, nSld.box.x + 75, nSld.box.y + 5, 0, 0);
        check("ctrl-slider", Math.abs(sld.peek() - 75.0) < 1e-6, "sld=" + sld.peek());

        // Type math expression "16*4" into numberField and press Enter
        input.mouseDown(root, nNum.box.x + 10, nNum.box.y + 5, 0, 0);
        input.mouseUp(root, nNum.box.x + 10, nNum.box.y + 5, 0, 0);
        nNum.numberDraft = "16*4";
        input.keyDown(root, GLFW.GLFW_KEY_ENTER, 0);
        check("ctrl-numberfield-expr", Math.abs(num.peek() - 64.0) < 1e-6, "num=" + num.peek());

        // Open dropdown and click 2nd option ("High")
        input.mouseDown(root, nDrop.box.x + 10, nDrop.box.y + 5, 0, 0);
        input.mouseUp(root, nDrop.box.x + 10, nDrop.box.y + 5, 0, 0);
        check("ctrl-dropdown-open", nDrop.dropdownOpen, "dropdown did not open");
        input.mouseDown(root, nDrop.box.x + 10, nDrop.box.y + nDrop.box.h + 2 + 25, 0, 0);
        check("ctrl-dropdown-select", "High".equals(drop.peek()) && !nDrop.dropdownOpen, "drop=" + drop.peek());

        // Click 2nd tab
        input.mouseDown(root, nTabs.box.x + 75, nTabs.box.y + 5, 0, 0);
        input.mouseUp(root, nTabs.box.x + 75, nTabs.box.y + 5, 0, 0);
        check("ctrl-tabs", "t2".equals(tab.peek()), "tab=" + tab.peek());

        // Click collapsible header to collapse
        input.mouseDown(root, nColl.box.x + 10, nColl.box.y + 5, 0, 0);
        input.mouseUp(root, nColl.box.x + 10, nColl.box.y + 5, 0, 0);
        check("ctrl-collapsible", Boolean.FALSE.equals(colOpen.peek()), "colOpen=" + colOpen.peek());
    }

    private static void testDuskBadgeContrastWcagAA() {
        Theme dusk = Themes.dusk();
        int onAccent = dusk.color("--on-accent", 0);
        check("dusk-contrast-good", Theme.contrastRatio(onAccent, dusk.color("--good", 0)) >= 4.5,
                "ratio=" + Theme.contrastRatio(onAccent, dusk.color("--good", 0)));
        check("dusk-contrast-warn", Theme.contrastRatio(onAccent, dusk.color("--warn", 0)) >= 4.5,
                "ratio=" + Theme.contrastRatio(onAccent, dusk.color("--warn", 0)));
        check("dusk-contrast-bad", Theme.contrastRatio(onAccent, dusk.color("--bad", 0)) >= 4.5,
                "ratio=" + Theme.contrastRatio(onAccent, dusk.color("--bad", 0)));
    }

    private static void testRepeatedOpenDispose200NoLeak() {
        UiState<Integer> shared = new UiState<>(0);
        for (int i = 0; i < 200; i++) {
            UiNode root = new UiNode("root");
            Build.rebuildScope(root, () -> {
                Build ui = Build.active();
                ui.column().build(() -> {
                    ui.box().id("v-" + shared.get());
                });
            });
            root.disposeSubtree();
        }
        // After 200 cycles of build + dispose, all subscriptions must be cleaned up (0 leaked!)
        check("no-leak-200-cycles", shared.subscriberCount() == 0,
                "leaked subscribers=" + shared.subscriberCount());
    }

    // ---- Batch 3 tests ----

    private static void testEditHistoryUndoRedoMerge() {
        EditHistory h = new EditHistory(50, 600L);
        int[] val = {10};
        // Continuous drag: 3 updates within 200ms with same mergeKey -> collapses to 1 undo entry!
        h.execute(new EditHistory.ValueEdit<>("Speed", "field:speed", 10, 20, v -> val[0] = v), 1000L);
        h.execute(new EditHistory.ValueEdit<>("Speed", "field:speed", 20, 30, v -> val[0] = v), 1100L);
        h.execute(new EditHistory.ValueEdit<>("Speed", "field:speed", 30, 45, v -> val[0] = v), 1200L);
        check("history-merge-slider", val[0] == 45 && h.size() == 1 && h.cursor() == 1,
                "val=" + val[0] + " size=" + h.size());

        // Separate edit after merge window
        h.execute(new EditHistory.ValueEdit<>("Speed", "field:speed", 45, 80, v -> val[0] = v), 2500L);
        check("history-separate", val[0] == 80 && h.size() == 2, "val=" + val[0] + " size=" + h.size());

        // Undo twice -> returns cleanly to 10
        h.undo();
        check("history-undo-1", val[0] == 45 && h.canRedo(), "val=" + val[0]);
        h.undo();
        check("history-undo-2", val[0] == 10 && !h.canUndo(), "val=" + val[0]);

        // Redo -> 45, then new edit truncates redo branch
        h.redo();
        check("history-redo", val[0] == 45, "val=" + val[0]);
        h.execute(new EditHistory.ValueEdit<>("Branch", "other", 45, 99, v -> val[0] = v), 3000L);
        check("history-truncate-redo", val[0] == 99 && !h.canRedo() && h.size() == 2,
                "val=" + val[0] + " size=" + h.size());
    }

    private static void testFieldValidationMultiAndUndo() {
        EditHistory h = new EditHistory();
        double[] hpA = {20.0};
        double[] hpB = {50.0};
        List<double[]> targets = List.of(hpA, hpB);
        Field<Double> multiHp = Field.multi("HP", Field.Kind.NUMBER, targets, a -> a[0], (a, v) -> a[0] = v)
                .range(1, 500)
                .validate(v -> v < 1 || v > 500 ? "Out of range" : null);

        check("field-multi-mixed", multiHp.isMixed(), "expected mixed when 20 vs 50");
        boolean rejected = !multiHp.write(-5.0, h);
        check("field-validate-reject", rejected && "Out of range".equals(multiHp.lastError()) && hpA[0] == 20.0,
                "err=" + multiHp.lastError() + " hpA=" + hpA[0]);

        boolean ok = multiHp.write(100.0, h);
        check("field-multi-write", ok && !multiHp.isMixed() && hpA[0] == 100.0 && hpB[0] == 100.0,
                "hpA=" + hpA[0] + " hpB=" + hpB[0]);

        // Conditional visibility
        boolean[] show = {false};
        Field<Boolean> cond = Field.bool("Flag", () -> false, v -> {}).when(() -> show[0]);
        check("field-when-hidden", !cond.isVisible(), "expected hidden");
        show[0] = true;
        check("field-when-visible", cond.isVisible(), "expected visible");
    }

    private static void testDockSplitTabsSerializeReset() {
        Dock dock = new Dock(Dock.splitH(0.3f, Dock.tabs("tree"), Dock.splitV(0.6f, Dock.tabs("inspector", "history"), Dock.tabs("log"))));
        ((Dock.SplitNode) dock.root()).ratio = 0.42f;
        String saved = dock.serializeLayout();

        Dock restored = new Dock(Dock.tabs("fallback"));
        boolean ok = restored.restoreLayout(saved);
        Dock.SplitNode rootSplit = (Dock.SplitNode) restored.root();
        check("dock-serialize-roundtrip", ok && Math.abs(rootSplit.ratio - 0.42f) < 0.002f,
                "ok=" + ok + " saved=" + saved + " ratio=" + rootSplit.ratio);

        dock.toggleMaximize("inspector");
        check("dock-maximize-on", "inspector".equals(dock.maximizedPanelId()), "max=" + dock.maximizedPanelId());
        dock.toggleMaximize("inspector");
        check("dock-maximize-off", dock.maximizedPanelId() == null, "max=" + dock.maximizedPanelId());

        dock.resetLayout();
        check("dock-reset-default", Math.abs(((Dock.SplitNode) dock.root()).ratio - 0.3f) < 0.002f,
                "ratio=" + ((Dock.SplitNode) dock.root()).ratio);
    }

    private static void testCommandPaletteFuzzySearch() {
        List<UiCommand> cmds = List.of(
                new UiCommand("undo", "撤销上一步", "cx undo", "Ctrl+Z", () -> {}),
                new UiCommand("reset_layout", "恢复默认布局", "hfmr layout reset", "", () -> {}),
                new UiCommand("open_gallery", "Open Control Gallery", "ocg", "", () -> {})
        );
        List<UiCommand> r1 = UiCommand.filter(cmds, "hfmr");
        List<UiCommand> r2 = UiCommand.filter(cmds, "ocg");
        List<UiCommand> r3 = UiCommand.filter(cmds, "gal");
        List<UiCommand> r4 = UiCommand.filter(cmds, "zzzzzz");
        check("cmd-fuzzy-pinyin", r1.size() == 1 && "reset_layout".equals(r1.get(0).id()), "r1=" + r1);
        check("cmd-fuzzy-initials", r2.size() == 1 && "open_gallery".equals(r2.get(0).id()), "r2=" + r2);
        check("cmd-fuzzy-sub", r3.size() == 1 && "open_gallery".equals(r3.get(0).id()), "r3=" + r3);
        check("cmd-fuzzy-none", r4.isEmpty(), "r4=" + r4);
    }

    // ---- Batch 5 tests ----

    private static void testCurveEvaluateAndEdit() {
        Curve c = Curve.linear();
        check("curve-linear-mid", Math.abs(c.evaluate(0.5f) - 0.5f) < 1e-4f, "mid=" + c.evaluate(0.5f));
        Curve c2 = c.withAdded(0.5f, 1.0f);
        check("curve-add-point", c2.size() == 3 && Math.abs(c2.evaluate(0.5f) - 1.0f) < 1e-4f
                && Math.abs(c2.evaluate(0.25f) - 0.5f) < 1e-4f, "v025=" + c2.evaluate(0.25f));
        Curve c3 = c2.withRemoved(1);
        check("curve-remove-point", c3.size() == 2 && Math.abs(c3.evaluate(0.5f) - 0.5f) < 1e-4f,
                "size=" + c3.size());
    }

    private static void testGradientSampling() {
        Gradient g = new Gradient(List.of(
                new Gradient.Stop(0f, 0xFF000000),
                new Gradient.Stop(1f, 0xFFFFFFFF)
        ));
        int mid = g.sample(0.5f);
        int r = (mid >>> 16) & 0xFF;
        check("gradient-mid", r >= 127 && r <= 128, String.format("mid=0x%08X", mid));
        Gradient fire = Gradient.fire();
        check("gradient-fire-alpha", ((fire.sample(0f) >>> 24) & 0xFF) == 255
                && ((fire.sample(1f) >>> 24) & 0xFF) == 0, "fire ends");
    }

    private static void testCodeHighlighterJavaAndGlsl() {
        var jSpans = CodeHighlighter.tokenizeLine("@Override public int count = 42; // ok", "java");
        boolean hasAnno = jSpans.stream().anyMatch(s -> s.kind() == CodeHighlighter.TokenKind.ANNOTATION);
        boolean hasKw = jSpans.stream().anyMatch(s -> s.kind() == CodeHighlighter.TokenKind.KEYWORD);
        boolean hasType = jSpans.stream().anyMatch(s -> s.kind() == CodeHighlighter.TokenKind.TYPE);
        boolean hasNum = jSpans.stream().anyMatch(s -> s.kind() == CodeHighlighter.TokenKind.NUMBER);
        boolean hasComment = jSpans.stream().anyMatch(s -> s.kind() == CodeHighlighter.TokenKind.COMMENT);
        check("code-java-tokens", hasAnno && hasKw && hasType && hasNum && hasComment, "spans=" + jSpans);

        var gSpans = CodeHighlighter.tokenizeLine("uniform vec4 ColorModulator; // tint", "glsl");
        boolean gKw = gSpans.stream().anyMatch(s -> s.kind() == CodeHighlighter.TokenKind.KEYWORD);
        boolean gType = gSpans.stream().anyMatch(s -> s.kind() == CodeHighlighter.TokenKind.TYPE);
        check("code-glsl-tokens", gKw && gType, "spans=" + gSpans);
    }

    private static void testGraphLayeredAutoLayoutNoOverlap() {
        Graph g = new Graph();
        g.addNode("root", "Root", "", 0xFF6C9EF8).out("o", "out", "flow", 0xFF6C9EF8);
        g.addNode("a", "Child A", "", 0xFF5FBF8A).in("i", "in", "flow", 0xFF6C9EF8).out("o", "out", "flow", 0xFF5FBF8A);
        g.addNode("b", "Child B", "", 0xFFE0B050).in("i", "in", "flow", 0xFF6C9EF8);
        g.addNode("leaf", "Leaf", "", 0xFFE5686A).in("i", "in", "flow", 0xFF5FBF8A);
        g.connect("root", "o", "a", "i")
         .connect("root", "o", "b", "i")
         .connect("a", "o", "leaf", "i");
        g.autoLayoutLayered(40f, 16f);

        Graph.Node r = g.node("root"), a = g.node("a"), b = g.node("b"), l = g.node("leaf");
        check("graph-layer-order", r.x < a.x && a.x == b.x && a.x < l.x,
                "x=" + r.x + "," + a.x + "," + b.x + "," + l.x);
        check("graph-no-vertical-overlap", a.y + a.height + 16f <= b.y + 0.01f,
                "a.y=" + a.y + " a.h=" + a.height + " b.y=" + b.y);
        g.setZoom(2f);
        g.panX = 10f;
        check("graph-coord-transform", Math.abs(g.toGraphX(50f, 0f) - 20f) < 1e-4f,
                "gx=" + g.toGraphX(50f, 0f));
    }

    // ---- Batch 7 tests ----

    private static void testPaperAndVanillaThemesContrastWcagAA() {
        for (String id : List.of("paper", "vanilla")) {
            Theme t = Themes.byId(id);
            int text = t.color("--text", 0);
            int onAccent = t.color("--on-accent", 0);
            check(id + "-contrast-bg", Theme.contrastRatio(text, t.color("--bg", 0)) >= 4.5,
                    "ratio=" + Theme.contrastRatio(text, t.color("--bg", 0)));
            check(id + "-contrast-surface", Theme.contrastRatio(text, t.color("--surface", 0)) >= 4.5,
                    "ratio=" + Theme.contrastRatio(text, t.color("--surface", 0)));
            check(id + "-contrast-raised", Theme.contrastRatio(text, t.color("--surface-raised", 0)) >= 4.5,
                    "ratio=" + Theme.contrastRatio(text, t.color("--surface-raised", 0)));
            check(id + "-contrast-accent", Theme.contrastRatio(onAccent, t.color("--accent", 0)) >= 4.5,
                    "ratio=" + Theme.contrastRatio(onAccent, t.color("--accent", 0)));
            check(id + "-contrast-good", Theme.contrastRatio(onAccent, t.color("--good", 0)) >= 4.5,
                    "ratio=" + Theme.contrastRatio(onAccent, t.color("--good", 0)));
            check(id + "-contrast-bad", Theme.contrastRatio(onAccent, t.color("--bad", 0)) >= 4.5,
                    "ratio=" + Theme.contrastRatio(onAccent, t.color("--bad", 0)));
        }
    }

    private static void testWorldUiPanelRaycastAndClick() {
        boolean[] clicked = {false};
        View panelView = new View() {
            @Override protected void build(Build ui) {
                ui.button("Fire", () -> clicked[0] = true).width(200).height(100);
            }
        };
        WorldUiPanel.Pose pose = new WorldUiPanel.Pose(0, 2, 0, new Quaternionf()); // faces +Z
        WorldUiPanel panel = new WorldUiPanel(() -> pose, 2.0f, 1.0f, 200, 100, panelView, null);

        // Ray from (0, 2, 5) looking -Z hits dead center (u=0.5, v=0.5, dist=5)
        WorldUiPanel.RayHit center = panel.raycast(0, 2, 5, 0, 0, -1);
        check("world-ray-center", center != null
                && Math.abs(center.distance() - 5.0) < 1e-4
                && Math.abs(center.u() - 0.5f) < 1e-4f
                && Math.abs(center.v() - 0.5f) < 1e-4f, "hit=" + center);

        // Off-panel miss (x=2 > halfWidth=1)
        check("world-ray-miss-edge", panel.raycast(2, 2, 5, 0, 0, -1) == null, "expected miss");

        // Back-face miss (from z=-5 looking +Z)
        check("world-ray-miss-back", panel.raycast(0, 2, -5, 0, 0, 1) == null, "expected back miss");

        // Beyond 12m interact range miss
        check("world-ray-miss-range", panel.raycast(0, 2, 15, 0, 0, -1) == null, "expected range miss");

        // Dispatch click at center -> fires button!
        boolean hitClick = panel.dispatchRayClick(0, 2, 5, 0, 0, -1, MONO);
        check("world-ray-click-button", hitClick && clicked[0], "hitClick=" + hitClick + " clicked=" + clicked[0]);
        panel.close();
        check("world-panel-closed", panel.isClosed(), "panel not closed");
    }

    private static void testUiBlueprintJsonRoundtripAndBind() {
        UiBlueprint bp = new UiBlueprint();
        bp.name = "test_shop";
        bp.root.text = "Shop";
        UiBlueprint.NodeDef btn = new UiBlueprint.NodeDef("button", "Buy");
        btn.width = 100f;
        btn.height = 30f;
        btn.bindClick = "buy";
        bp.root.children.add(btn);

        String json = bp.toJson();
        boolean[] bought = {false};
        UiBlueprint loaded = UiBlueprint.fromJson(json).bind("buy", () -> bought[0] = true);

        UiNode root = new UiNode("root");
        root.inlineStyle.width(320).height(220);
        Build.rebuildScope(root, () -> loaded.renderInto(Build.active(), () -> {}));
        runLayout(root, 320, 220);

        UiNode win = root.children.get(0);
        UiNode buttonNode = win.children.get(0);
        UiInput input = new UiInput();
        input.mouseDown(root, buttonNode.box.x + 10, buttonNode.box.y + 10, 0, 0);
        input.mouseUp(root, buttonNode.box.x + 10, buttonNode.box.y + 10, 0, 0);
        check("blueprint-roundtrip-bind", bought[0] && "test_shop".equals(loaded.name),
                "bought=" + bought[0] + " name=" + loaded.name);
    }

    private static void testTextEditing() {
        UiState<String> text = new UiState<>("one two\nthree");
        UiNode root = new UiNode("root");
        root.inlineStyle.width(300).height(120);
        Build.rebuildScope(root, () -> Build.active().textArea(text).width(280).height(80));
        runLayout(root, 300, 120);
        UiNode n = root.children.get(0);
        UiInput in = new UiInput();
        in.setFocus(n);
        n.caretPos = n.selectionStart = 0;
        int ctrl = GLFW.GLFW_MOD_CONTROL, shift = GLFW.GLFW_MOD_SHIFT;
        in.keyDown(root, GLFW.GLFW_KEY_RIGHT, ctrl | shift);
        check("edit-word-select", n.selectionStart == 0 && n.caretPos == 3, n.selectionStart + ".." + n.caretPos);
        in.charTyped('X', 0);
        check("edit-replace-selection", "X two\nthree".equals(text.peek()), text.peek());
        in.keyDown(root, GLFW.GLFW_KEY_Z, ctrl);
        check("edit-undo", "one two\nthree".equals(text.peek()), text.peek());
        in.keyDown(root, GLFW.GLFW_KEY_Y, ctrl);
        check("edit-redo", "X two\nthree".equals(text.peek()), text.peek());
        in.keyDown(root, GLFW.GLFW_KEY_END, ctrl);
        in.keyDown(root, GLFW.GLFW_KEY_BACKSPACE, ctrl);
        check("edit-delete-word", "X two\n".equals(text.peek()), text.peek());
        in.keyDown(root, GLFW.GLFW_KEY_A, ctrl);
        in.keyDown(root, GLFW.GLFW_KEY_DELETE, 0);
        check("edit-select-all-delete", "".equals(text.peek()), text.peek());
    }

    private static void testWheelPageAndWindowDrag() {
        UiNode root = new UiNode("root");
        root.inlineStyle.width(400).height(300);
        Build.rebuildScope(root, () -> Build.active().window("T").width(200).height(150).build(() -> {
            Build ui = Build.active();
            ui.scroll().widthPercent(100).grow().build(() -> { for (int i = 0; i < 40; i++) ui.text("row " + i); });
        }));
        runLayout(root, 400, 300);
        UiNode win = root.children.get(0), list = win.children.get(0);
        UiInput in = new UiInput();
        double x = list.box.x + 20, y = list.box.y + 20;
        in.mouseMove(root, x, y);
        in.keyDown(root, GLFW.GLFW_KEY_PAGE_DOWN, 0);
        check("page-down", list.scrollY > list.box.h / 2, "y=" + list.scrollY);
        in.keyDown(root, GLFW.GLFW_KEY_END, 0);
        check("end-key", Math.abs(list.scrollY - list.maxScrollY()) < 0.01f, "y=" + list.scrollY);
        in.keyDown(root, GLFW.GLFW_KEY_HOME, 0);
        float[] t = UiInput.thumb(list);
        in.mouseDown(root, list.box.x + list.box.w - 3, t[0] + 2, 0, 0);
        in.mouseDrag(root, 0, list.box.y + list.box.h + 50, 0);
        in.mouseUp(root, 0, 0, 0, 0);
        check("scrollbar-drag", Math.abs(list.scrollY - list.maxScrollY()) < 0.01f, "y=" + list.scrollY);
        in.mouseDown(root, x, y, 2, 0);
        boolean on = in.autoScroll() != null;
        in.keyDown(root, GLFW.GLFW_KEY_ESCAPE, 0);
        check("middle-button-scroll", on && in.autoScroll() == null, "on=" + on);
        float bx = win.box.x;
        in.mouseDown(root, win.box.x + 30, win.box.y + 8, 0, 0);
        in.mouseDrag(root, win.box.x + 60, win.box.y + 8, 0);
        runLayout(root, 400, 300);
        check("window-drag", Math.abs(win.box.x - bx - 30) < 1.01f, "x " + bx + " -> " + win.box.x);
        in.mouseDrag(root, 5000, 5000, 0);
        runLayout(root, 400, 300);
        check("window-stays-inside", win.box.x + win.box.w <= 400.01f && win.box.y + win.box.h <= 300.01f, win.box.x + "," + win.box.y);
    }

    private static void testDockMoveAndTake() {
        Dock.TabGroup a = Dock.tabs("a"), b = Dock.tabs("b", "c");
        Dock dock = new Dock(Dock.splitH(0.5f, a, b));
        for (String id : List.of("a", "b", "c")) dock.panel(id, id, ui -> {});
        String start = dock.serializeLayout();
        Runnable back = dock.take("a");
        check("dock-take-prunes", dock.root() instanceof Dock.TabGroup, dock.serializeLayout());
        back.run();
        check("dock-put-back", start.equals(dock.serializeLayout()), dock.serializeLayout());
        dock.move("c", (Dock.TabGroup) ((Dock.SplitNode) dock.root()).first, Dock.Side.BOTTOM);
        check("dock-split-side", dock.serializeLayout().equals("H(0.500,V(0.500,T(0,a),T(0,c)),T(0,b))"), dock.serializeLayout());
        dock.move("c", (Dock.TabGroup) ((Dock.SplitNode) dock.root()).second, Dock.Side.CENTER);
        check("dock-merge", dock.serializeLayout().equals("H(0.500,T(0,a),T(1,b,c))"), dock.serializeLayout());
        dock.restoreLayout("T(0,a)");
        check("dock-restore-missing", dock.serializeLayout().equals("T(0,a,b,c)"), dock.serializeLayout());
    }

    private static void testTreeKeys() {
        UiState<java.util.Set<Object>> open = new UiState<>(java.util.Set.of());
        UiState<Object> picked = new UiState<>("p");
        UiNode root = new UiNode("root");
        root.inlineStyle.width(200).height(200);
        Runnable build = () -> Build.active().tree(List.of("p", "q"), k -> k, k -> k, k -> k.equals("p") ? List.of("p1") : List.<String>of(), open, picked);
        Build.rebuildScope(root, build);
        runLayout(root, 200, 200);
        UiInput in = new UiInput();
        int[] keys = {GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_DOWN};
        String[] want = {"p[p]", "p1[p]", "p[p]", "p[]", "q[]"};
        for (int i = 0; i < keys.length; i++) {
            in.setFocus(root.children.get(0));
            in.keyDown(root, keys[i], 0);
            check("tree-key-" + i, want[i].equals(picked.peek() + open.peek().toString()), picked.peek() + " " + open.peek());
            Build.rebuildScope(root, build);
        }
    }

    private static void mouse(UiInput in, UiNode root, UiNode n, float x0, float y0, float x1, float y1) {
        in.mouseDown(root, n.box.x + x0, n.box.y + y0, 0, 0);
        in.mouseDrag(root, n.box.x + x1, n.box.y + y1, 0);
        in.mouseUp(root, n.box.x + x1, n.box.y + y1, 0, 0);
    }

    private static void settle(UiNode n) {
        n.dirty = 0;
        n.subtreeDirty = false;
        for (UiNode c : n.children) settle(c);
    }

    private static void testWidgets() {
        var range = new UiState<>(new com.gaodynasty.gdynworld.api.ui.Range(20, 60));
        var deg = new UiState<>(0.0);
        var x = new UiState<>(0.0);
        var y = new UiState<>(0.0);
        var a = new UiState<>(1.0);
        var b = new UiState<>(2.0);
        var c = new UiState<>(4.0);
        var lock = new UiState<>(true);
        var color = new UiState<>(0xFF808080);
        var pick = new UiState<>("beta");
        float[] size = new float[2];
        UiNode root = new UiNode("root");
        root.inlineStyle.width(400).height(700);
        Build.rebuildScope(root, () -> {
            Build ui = Build.active();
            ui.column().width(212).build(() -> {
                com.gaodynasty.gdynworld.api.ui.Widgets.rangeSlider(ui, range, 0, 100, 1).width(212).onSize((w, h) -> size[0] = w);
                com.gaodynasty.gdynworld.api.ui.Widgets.dial(ui, deg);
                com.gaodynasty.gdynworld.api.ui.Widgets.xyPad(ui, x, y, -1, 1, -1, 1);
                com.gaodynasty.gdynworld.api.ui.Widgets.vec3(ui, a, b, c, -100, 100, 0.5, lock).widthPercent(100);
                com.gaodynasty.gdynworld.api.ui.Widgets.colorWheel(ui, color, null);
                ui.dropdown(pick, List.of("alpha", "beta", "平原"), s -> s).width(100);
            });
        });
        runLayout(root, 400, 700);
        var col = root.children.get(0);
        UiInput in = new UiInput();
        mouse(in, root, col.children.get(0), 46, 10, 16, 10);
        check("widget-range-low", range.peek().low() == 5 && range.peek().high() == 60, range.peek().toString());
        mouse(in, root, col.children.get(0), 66, 10, 86, 10);
        check("widget-range-move", range.peek().low() == 15 && range.peek().high() == 70, range.peek().toString());
        mouse(in, root, col.children.get(1), 36, 5, 70, 36);
        check("widget-dial", Math.abs(deg.peek() - 90) < 1, "deg=" + deg.peek());
        mouse(in, root, col.children.get(2), 48, 48, 300, -50);
        check("widget-pad", x.peek() == 1 && y.peek() == 1, x.peek() + "," + y.peek());
        UiNode label = col.children.get(3).children.get(0).children.get(0);
        mouse(in, root, label, 5, 10, 9, 10);
        check("widget-vec3-lock", a.peek() == 2 && b.peek() == 4 && c.peek() == 8, a.peek() + "," + b.peek() + "," + c.peek());
        UiNode wheel = col.children.get(4).children.get(0);
        mouse(in, root, wheel, 75, 8, 142, 75);   // 顶上拖到右边：红 -> 90 度
        in.mouseDown(root, wheel.box.x + 75, wheel.box.y + 75, 0, 0);
        in.mouseUp(root, wheel.box.x + 75, wheel.box.y + 75, 0, 0);
        int got = color.peek();
        check("widget-wheel", (got >> 8 & 255) > (got & 255) && (got >> 8 & 255) >= (got >> 16 & 255), Integer.toHexString(got));
        UiNode drop = col.children.get(5);
        in.mouseDown(root, drop.box.x + 9, drop.box.y + 5, 0, 0);
        in.mouseUp(root, drop.box.x + 9, drop.box.y + 5, 0, 0);
        in.charTyped('p', 0);
        in.charTyped('y', 0);
        in.keyDown(root, GLFW.GLFW_KEY_ENTER, 0);
        check("dropdown-pinyin", "平原".equals(pick.peek()) && !drop.dropdownOpen, pick.peek());
        check("pinyin-initials", com.gaodynasty.gdynworld.api.ui.UiCommand.initials("撤销上一步").equals("cxsyb"), com.gaodynasty.gdynworld.api.ui.UiCommand.initials("撤销上一步"));
        var smooth = com.gaodynasty.gdynworld.api.ui.Curve.presets().get("bell");
        check("curve-smooth", Math.abs(smooth.evaluate(0.5f) - 1) < 1e-4 && smooth.evaluate(0.45f) > 0.93f && smooth.evaluate(0.45f) <= 1f, "v=" + smooth.evaluate(0.45f));
        var rows = new UiState<>(List.of("a", "b", "c"));
        UiNode shrinking = new UiNode("root");
        Runnable fill = () -> Build.rebuildScope(shrinking, () -> {
            Build ui = Build.active();
            ui.row().build(() -> {
                for (String k : rows.peek()) ui.box().key(k).width(20).height(10);
            });
        });
        fill.run();
        runLayout(shrinking, 200, 50);
        settle(shrinking);
        rows.set(List.of("c"));
        fill.run();
        check("removed-child-relayout", (shrinking.dirty & UiNode.DIRTY_LAYOUT) != 0, "dirty=" + shrinking.dirty);
        in.setFocus(drop);
        check("focus-ring-mouse", !drop.ring, "ring after click");
        in.keyDown(root, GLFW.GLFW_KEY_TAB, 0);
        check("focus-ring-tab", in.focused() != null && in.focused().ring, "no ring after tab");
    }

    private static void testMarkup() {
        var scope = new InlineText.Scope();
        scope.pair("hot", (tag, look) -> look.bold(true));
        scope.macro("two", tag -> "[hot]a[/hot]b");
        check("markup-nest", InlineText.parse("x[hot]y[hot]z[/hot][/hot]").size() == 2 && InlineText.plain("x[hot]y[hot]z[/hot][/hot]").equals("xyz"), InlineText.parse("x[hot]y[hot]z[/hot][/hot]").toString());
        check("markup-macro", InlineText.plain("[two]").equals("ab"), InlineText.plain("[two]"));
        for (String raw : List.of("[hot]", "a [b] c", "[[", "x[/hot]", "[hot]open")) check("markup-escape " + raw, InlineText.plain(InlineText.escape(raw)).equals(raw), InlineText.plain(InlineText.escape(raw)));
        for (String raw : List.of("a [nope] c", "x[/hot]", "[hot]open", "[")) check("markup-literal " + raw, InlineText.plain(raw).equals(raw), InlineText.plain(raw));
        check("markup-raw", InlineText.plain("[raw][hot]q[/hot][/raw]").equals("[hot]q[/hot]"), InlineText.plain("[raw][hot]q[/hot][/raw]"));
        scope.close();
        check("markup-closed", InlineText.plain("[hot]q[/hot]").equals("[hot]q[/hot]"), InlineText.plain("[hot]q[/hot]"));
    }

    /** 玻璃后面最亮是纯白，这时候字也要看得清。 */
    private static void testGlassContrast() {
        Theme t = Themes.byId("glass");
        float fill = t.number("--glass", 0);
        int s = t.color("--surface", 0), worst = 0xFF000000;
        for (int i = 0; i < 24; i += 8) worst |= Math.round((s >> i & 255) * fill + 255 * (1 - fill)) << i;
        for (String v : List.of("--text", "--text-muted")) {
            double r = Theme.contrastRatio(t.color(v, 0), worst);
            check("glass-contrast" + v, r >= 4.5, "ratio=" + r);
        }
        check("glass-parses", Themes.sheetById("glass").errors().isEmpty() && Themes.sheetById("dusk").errors().isEmpty(), Themes.sheetById("glass").errors().toString());
    }

    private static void testTimelineScrubPlayhead() {
        UiState<Float> head = new UiState<>(0f);
        List<Build.TimelineTrack> tracks = List.of(
                new Build.TimelineTrack("t1", "Sparks", 0f, 2f, 0xFFE0B050),
                new Build.TimelineTrack("t2", "Smoke", 0.5f, 3f, 0xFF6C9EF8)
        );
        UiNode root = new UiNode("root");
        root.inlineStyle.width(280).height(100);
        Build.rebuildScope(root, () -> Build.active().timeline(tracks, head, 4.0f).width(280));
        runLayout(root, 280, 100);

        UiNode tl = root.children.get(0);
        UiInput input = new UiInput();
        // trackX = 72, trackW = 280 - 80 = 200; clicking at x = 72 + 100 = 172 -> frac 0.5 -> 2.0s!
        input.mouseDown(root, tl.box.x + 172, tl.box.y + 30, 0, 0);
        check("timeline-scrub", Math.abs(head.peek() - 2.0f) < 0.05f, "head=" + head.peek());
    }
}
