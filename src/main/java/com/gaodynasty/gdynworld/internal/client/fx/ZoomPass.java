package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.RenderSupport;
import com.gaodynasty.gdynworld.api.render.ZoomView;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleSupplier;
import java.util.function.Predicate;

/**
 * 同机位第二份画面（{@link ZoomView}）。主画面的世界画完、画手之前，把主画面目标换成自己的图，再调一次原版 {@code LevelRenderer.renderLevel}。
 * 机位没变，所以区块列表、光照、透明排序都是现成的，只按窄视野重筛一次。
 * 画的时候 {@link #active} 是 true：后处理、地形换程序、对象记录、脚本画的东西都看它让开。
 */
public final class ZoomPass {
    private static final long KEEP = 2_000_000_000L;
    private static final List<View> VIEWS = new ArrayList<>();
    private static final Matrix4f VIEW = new Matrix4f(), PROJECTION = new Matrix4f();
    static @Nullable RenderTarget target;
    private static boolean remembered, failed;
    private static long frame;
    private static int serial;

    private ZoomPass() {}

    private static final class View extends AbstractTexture implements ZoomView {
        final Class<?> owner = ScriptOwner.caller();
        final ResourceLocation id;
        final int size;
        final DoubleSupplier fov;
        final ResourceLocation texture;
        TextureTarget image;
        long used, drawn = -1;
        Object level;
        boolean closed;

        View(ResourceLocation id, int size, DoubleSupplier fov) {
            this.id = id;
            this.size = size;
            this.fov = fov;
            texture = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "zoom/" + id.getNamespace() + "/" + id.getPath() + "/" + serial++);
        }

        @Override public boolean ready() {
            return image != null && drawn == frame;
        }

        @Override public ResourceLocation texture() {
            return texture;
        }

        @Override public int getId() {
            return image == null ? 0 : image.getColorTextureId();
        }

        @Override public void load(ResourceManager from) {}

        /** 图归 {@link #image} 管。 */
        @Override public void releaseId() {}

        @Override public void setFilter(boolean blur, boolean mipmap) {}

        void drop() {
            if (image != null) image.destroyBuffers();
            image = null;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            VIEWS.remove(this);
            Runnable free = () -> {
                drop();
                Minecraft.getInstance().getTextureManager().release(texture);
            };
            if (RenderSystem.isOnRenderThread()) free.run();
            else RenderSystem.recordRenderCall(free::run);
        }
    }

    public static ZoomView open(String id, int size, DoubleSupplier fov) {
        if (size < 64 || size > 2048) throw new IllegalArgumentException("size 64..2048");
        View v = new View(ResourceLocation.parse(id), size, Objects.requireNonNull(fov));
        VIEWS.add(v);
        return v;
    }

    /** 正在画第二份画面。 */
    public static boolean active() {
        return target != null;
    }

    /** 这时候该往哪张图上画（原版问主画面目标时）。 */
    public static RenderTarget target(RenderTarget original) {
        return target == null ? original : target;
    }

    @Nullable
    public static String unavailable() {
        if (failed) return "failed";
        if (Minecraft.getInstance().options.graphicsMode().get() == GraphicsStatus.FABULOUS) return "fabulous_graphics";
        return RenderCapabilities.first(RenderSupport.Feature.RENDER_VIEWS);
    }

    /** 主画面这一帧用的两个矩阵。 */
    public static void remember(Matrix4f view, Matrix4f projection) {
        VIEW.set(view);
        PROJECTION.set(projection);
        remembered = true;
        frame++;
    }

    /** 世界画完、画手之前。 */
    public static void render(DeltaTracker delta) {
        if (VIEWS.isEmpty() || active() || !remembered) return;
        remembered = false;
        var mc = Minecraft.getInstance();
        long now = System.nanoTime();
        View pick = null;
        double degrees = 0;
        for (int i = VIEWS.size() - 1; i >= 0; i--) {
            View v = VIEWS.get(i);
            double d = 0;
            if (pick == null) try {
                d = v.fov.getAsDouble();
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Zoom view {} asked a broken fov", v.id, e);
                v.close();
                continue;
            }
            if (d > 0 && Double.isFinite(d)) {
                pick = v;
                degrees = Math.clamp(d, 0.5, 120);
            } else if (v.image != null && (now - v.used > KEEP || v.level != mc.level)) v.drop();
        }
        if (pick == null || mc.level == null || unavailable() != null) return;
        pick.used = now;
        pick.level = mc.level;
        try {
            draw(mc, pick, degrees, delta);
            pick.drawn = frame;
        } catch (RuntimeException e) {
            failed = true;
            com.mojang.logging.LogUtils.getLogger().error("Zoom view disabled", e);
        }
    }

    /** 主投影左乘一个缩放：深度、走路晃动都不变，只取中间那一块方的。 */
    static Matrix4f narrow(Matrix4f main, double degrees) {
        double want = 1 / Math.tan(Math.toRadians(degrees) / 2);
        double x = Math.sqrt(main.m00() * main.m00() + main.m10() * main.m10() + main.m20() * main.m20());
        double y = Math.sqrt(main.m01() * main.m01() + main.m11() * main.m11() + main.m21() * main.m21());
        return new Matrix4f().scaling((float) (want / x), (float) (want / y), 1).mul(main);
    }

    private static void draw(Minecraft mc, View v, double degrees, DeltaTracker delta) {
        if (v.image == null) {
            v.image = new TextureTarget(v.size, v.size, true, Minecraft.ON_OSX);
            v.image.setFilterMode(org.lwjgl.opengl.GL11.GL_LINEAR);
            mc.getTextureManager().register(v.texture, v);
        }
        var game = mc.gameRenderer;
        var camera = game.getMainCamera();
        var projection = narrow(PROJECTION, degrees);
        var before = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var stack = RenderSystem.getModelViewStack();
        float viewScale = (float) net.minecraft.world.entity.Entity.getViewScale();
        target = v.image;
        stack.pushMatrix();
        try {
            v.image.bindWrite(true);
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.applyModelViewMatrix();
            mc.levelRenderer.prepareCullFrustum(camera.getPosition(), VIEW, projection);
            ((Culling) mc.levelRenderer).gdynworld$recull();
            mc.levelRenderer.renderLevel(delta, false, camera, game, game.lightTexture(), VIEW, projection);
        } finally {
            target = null;
            stack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(before, sorting);
            net.minecraft.world.entity.Entity.setViewScale(viewScale);
            mc.levelRenderer.prepareCullFrustum(camera.getPosition(), VIEW, PROJECTION);
            ((Culling) mc.levelRenderer).gdynworld$recull();
            defaults(mc);
        }
    }

    /** 另画了一份世界以后，把各种开关放回主画面要的样子。 */
    static void defaults(Minecraft mc) {
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        FogRenderer.setupNoFog();
        if (mc.level.effects().constantAmbientLight()) Lighting.setupNetherLevel();
        else Lighting.setupLevel();
        mc.getMainRenderTarget().bindWrite(true);
    }

    /** 让原版下一次重新按视锥挑区块。 */
    public interface Culling {
        void gdynworld$recull();
    }

    public static long bytes() {
        long sum = 0;
        for (View v : VIEWS) if (v.image != null) sum += 8L * v.size * v.size;
        return sum;
    }

    /** 让出世界渲染：图放掉，登记留着。 */
    static void release() {
        for (View v : VIEWS) v.drop();
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (View v : List.copyOf(VIEWS)) if (ScriptOwner.stale(stale, v.owner)) v.close();
    }

    public static void clear() {
        for (View v : List.copyOf(VIEWS)) v.close();
        failed = false;
    }
}
