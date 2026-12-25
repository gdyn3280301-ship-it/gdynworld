package com.gaodynasty.gdynworld.internal.client.uikit.world;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.uikit.UiHost;
import com.gaodynasty.gdynworld.internal.client.uikit.input.UiInput;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.LayoutEngine;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.TextMeasure;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiSurface;
import com.gaodynasty.gdynworld.internal.client.uikit.style.StyleResolver;
import com.gaodynasty.gdynworld.internal.client.uikit.style.Themes;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 世界内 3D 交互面板（可贴在方块、物理船仪表盘或 NPC 头顶）：
 * <ul>
 *   <li>画面和准星操作在 {@link WorldUi}；左键、右键都算点，滚轮在能滚的地方滚；</li>
 *   <li>位姿通过 {@link Supplier} 每帧采样，船/实体移动时自动跟随；</li>
 *   <li>射线-平面求交（纯 Java 可离线单测）将玩家准星换算为面板局部逻辑坐标，支持悬停、点击与滚动；</li>
 *   <li>默认 12 格外不响应交互，32 格外不渲染（可按面板自定义）；支持脚本热重载按 {@code owner} 清理。</li>
 * </ul>
 */
public final class WorldUiPanel implements com.gaodynasty.gdynworld.api.ui.WorldPanel {
    public record RayHit(double distance, float u, float v, float localX, float localY) {}

    private static final List<WorldUiPanel> ACTIVE = new CopyOnWriteArrayList<>();

    private final Supplier<Pose> poseSupplier;
    private final float widthBlocks;
    private final float heightBlocks;
    private final int pixelWidth;
    private final int pixelHeight;
    private final View view;
    private final Class<?> owner;
    private final UiHost host;
    private final UiNode root;
    private final UiInput input;
    /** 画好的样子，第一次看见才有。 */
    private @Nullable UiSurface surface;
    private long drawnAt;

    private double interactRange = 12.0;
    private double renderRange = 32.0;
    private boolean closed = false;

    public WorldUiPanel(Supplier<Pose> poseSupplier, float widthBlocks, float heightBlocks,
                        int pixelWidth, int pixelHeight, View view, Class<?> owner) {
        this.poseSupplier = Objects.requireNonNull(poseSupplier, "poseSupplier");
        this.widthBlocks = Math.max(0.1f, widthBlocks);
        this.heightBlocks = Math.max(0.1f, heightBlocks);
        this.pixelWidth = Math.max(32, pixelWidth);
        this.pixelHeight = Math.max(32, pixelHeight);
        this.view = Objects.requireNonNull(view, "view");
        this.owner = owner;
        this.host = new UiHost(this.view::internalBuild).commands(List::of, this.view::internalHistory).sheet(UiHost.parse(this.view));
        this.root = host.root;
        this.input = host.input;
        this.root.inlineStyle.alignItems(Style.Align.STRETCH).justifyContent(Style.Justify.START);
        host.size(this.pixelWidth, this.pixelHeight);
        this.view.internalMount(this::close);
        ACTIVE.add(this);
    }

    public static List<WorldUiPanel> activePanels() { return ACTIVE; }

    public static void purge(Predicate<Class<?>> stale) {
        if (stale == null) return;
        for (WorldUiPanel p : ACTIVE) {
            if (com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, p.owner)) p.close();
        }
    }

    /** 离开世界时全部关掉，不然进别的存档还在。 */
    public static void closeAll() {
        for (WorldUiPanel p : ACTIVE) p.close();
    }

    @Override public WorldUiPanel setRanges(double interactBlocks, double renderBlocks) {
        this.interactRange = Math.max(1.0, interactBlocks);
        this.renderRange = Math.max(this.interactRange, renderBlocks);
        return this;
    }

    public double interactRange() { return interactRange; }
    public double renderRange() { return renderRange; }
    public float widthBlocks() { return widthBlocks; }
    public float heightBlocks() { return heightBlocks; }
    public int pixelWidth() { return pixelWidth; }
    public int pixelHeight() { return pixelHeight; }
    @Override public boolean isClosed() { return closed; }
    UiHost host() { return host; }
    String viewName() { return view.getClass().getName(); }

    void tick() { view.internalTick(); }

    /** 画到自己那张图上。离得远、没人指着就画得稀一点，内容变了马上画。 */
    void draw(long now, boolean aimed, double distance, float mx, float my) {
        if (surface == null) surface = new UiSurface();
        else if (!aimed && !root.subtreeDirty && now - drawnAt < (distance < 6 ? 50 : 150)) return;
        drawnAt = now;
        float scale = Math.min(2f, 2048f / Math.max(pixelWidth, pixelHeight));
        surface.draw(Math.round(pixelWidth * scale), Math.round(pixelHeight * scale), scale, 0, g -> host.frame(g, mx, my));
        surface.mipmaps();
    }

    int texture() { return surface == null ? 0 : surface.target().getColorTextureId(); }

    /** 走远了，图先放掉。 */
    void forget() {
        if (surface != null) surface.close();
        surface = null;
    }

    public UiNode root() { return root; }
    public Pose samplePose() { return poseSupplier.get(); }

    /** 刷新脏节点树与布局（在世界渲染或射线点击前调用）。 */
    public void updateLayout(TextMeasure measure) {
        if (closed) return;
        if (root.subtreeDirty) {
            if ((root.dirty & UiNode.DIRTY_REBUILD) != 0) {
                Build.rebuildScope(root, () -> view.internalBuild(Build.active()));
            } else {
                Build.flushRebuilds(root);
            }
            StyleResolver.resolveTree(root, Themes.active(), Themes.activeSheet(), null, pixelWidth);
            if ((root.dirty & UiNode.DIRTY_LAYOUT) != 0) {
                new LayoutEngine(measure, 1f).layout(root, pixelWidth, pixelHeight);
            }
            clearSubtreeDirty(root);
        }
    }

    /**
     * 纯 Java 射线-面板求交：给定视线起点与单位方向，返回命中距离与面板 UV/局部像素坐标；
     * 若在背面、超交互距离或落在面板外，返回 {@code null}。
     */
    public RayHit raycast(double eyeX, double eyeY, double eyeZ, double dirX, double dirY, double dirZ) {
        if (closed) return null;
        Pose p = poseSupplier.get();
        if (p == null) return null;

        // Local axes of the panel in world space: +X right, +Y up, +Z front normal
        Vector3f right = new Vector3f(1f, 0f, 0f).rotate(p.rotation());
        Vector3f up = new Vector3f(0f, 1f, 0f).rotate(p.rotation());
        Vector3f normal = new Vector3f(0f, 0f, 1f).rotate(p.rotation());

        double denom = dirX * normal.x + dirY * normal.y + dirZ * normal.z;
        // Must face the front of the panel (ray going against normal)
        if (denom > -1e-6) return null;

        double ox = p.x() - eyeX;
        double oy = p.y() - eyeY;
        double oz = p.z() - eyeZ;
        double t = (ox * normal.x + oy * normal.y + oz * normal.z) / denom;
        if (t < 0.0 || t > interactRange) return null;

        double hx = eyeX + dirX * t - p.x();
        double hy = eyeY + dirY * t - p.y();
        double hz = eyeZ + dirZ * t - p.z();

        double localXBlocks = hx * right.x + hy * right.y + hz * right.z;
        double localYBlocks = hx * up.x + hy * up.y + hz * up.z;

        float u = (float) (localXBlocks / widthBlocks + 0.5);
        float v = (float) (0.5 - localYBlocks / heightBlocks); // top-down UI Y
        if (u < 0f || u > 1f || v < 0f || v > 1f) return null;

        return new RayHit(t, u, v, u * pixelWidth, v * pixelHeight);
    }

    /** 将准星射线命中转发为面板内悬停或点击事件。 */
    public boolean dispatchRayClick(double eyeX, double eyeY, double eyeZ, double dirX, double dirY, double dirZ, TextMeasure measure) {
        RayHit hit = raycast(eyeX, eyeY, eyeZ, dirX, dirY, dirZ);
        if (hit == null) return false;
        updateLayout(measure);
        input.mouseDown(root, hit.localX(), hit.localY(), 0, 0);
        input.mouseUp(root, hit.localX(), hit.localY(), 0, 0);
        return true;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        ACTIVE.remove(this);
        view.internalUnmount();
        forget();
        host.close();
    }

    private static void clearSubtreeDirty(UiNode n) {
        n.subtreeDirty = false;
        for (UiNode c : n.children) clearSubtreeDirty(c);
    }
}
