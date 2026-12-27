package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderSupport;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 最底层的口子：换个机位，用原版那一套把世界再画一遍，存进别的图。谁要画、画给谁看它都不管（传送门见 {@code internal/client/portal}）。
 * 在主画面的世界开画之前做：主画面随后会把镜头、雾、光照全部重新摆一遍，不会被带歪。
 * 画的时候 {@link ZoomPass#active} 也是 true，后处理、地形换程序、脚本画的东西照样让开。
 */
public final class WorldView {
    /** LevelRenderer 自己的几样东西，画完要原样放回去。 */
    public interface Host {
        List<RenderSection> gdynworld$visible();

        ViewArea gdynworld$sections();

        @Nullable Frustum gdynworld$frustum();

        void gdynworld$frustum(@Nullable Frustum to);

        /** 水面排序是按哪儿排的。 */
        double[] gdynworld$sorted();

        void gdynworld$sorted(double[] to);

        void gdynworld$recull();
    }

    public interface Draw {
        void world(Camera camera, Matrix4f view, Matrix4f projection);
    }

    /** 主画面这一帧的镜头，和再画一遍世界的办法。 */
    public record Main(Host host, Camera camera, Matrix4f view, Matrix4f projection, Draw draw) {}

    /**
     * 一个机位。
     * @param eye 眼睛在哪
     * @param look 朝向：水平、俯仰、歪头（度），认镜头朝向的东西（名牌、粒子）用
     * @param turn 接在主画面的视图矩阵后面，可以带缩放
     * @param start 从哪儿开始往外找看得见的区段：眼睛能在墙里，这里不能
     * @param at 只画这个面前面的；{@code normal} 是朝前的方向，null 就都画
     * @param rect 只画图上这一块（像素，左下角起：x、y、宽、高）
     */
    public record Shot(Vec3 eye, float[] look, Matrix4f turn, AABB start, Vec3 at, @Nullable Vec3 normal, int[] rect) {}

    private static final List<Consumer<Main>> BEFORE = new ArrayList<>();
    private static final Eye EYE = new Eye();
    private static @Nullable Shot current;
    private static @Nullable Frustum frustum;
    private static @Nullable Vec3 lastEye;
    private static long jumped;

    private WorldView() {}

    /** 主画面每帧开画之前叫一次，要另画的在这时画。 */
    public static void before(Consumer<Main> action) { BEFORE.add(action); }

    /** 正在画另一个机位。 */
    public static boolean drawing() { return current != null; }
    public static @Nullable Vec3 clipOrigin() { return current==null ? null : current.at(); }
    public static @Nullable Vec3 clipNormal() { return current==null ? null : current.normal(); }

    /** 正在画的这个机位就在自己脑袋里（刚过门的那几帧）：第一人称本来就看不见自己，画了就是一张贴在眼前的脸。 */
    public static boolean inside(net.minecraft.world.entity.Entity e) {
        var mc = Minecraft.getInstance();
        return current != null && e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()
                && e.getEyePosition(EYE.getPartialTickTime()).distanceToSqr(EYE.getPosition()) < 0.5;
    }

    /** 现在画不了的原因，能画是 null。 */
    public static @Nullable String unavailable() {
        if (Minecraft.getInstance().options.graphicsMode().get() == GraphicsStatus.FABULOUS) return "fabulous_graphics";
        return RenderCapabilities.first(RenderSupport.Feature.RENDER_VIEWS);
    }

    /** 眼睛可能落在墙里、水里，雾按开始看的那个地方算。 */
    private static final class Eye extends Camera {
        private Vec3 front = Vec3.ZERO;

        void place(Camera main, Shot s) {
            initialized = true;
            level = Minecraft.getInstance().level;
            entity = main.getEntity();
            detached = true;   // 自己的身子也要画
            partialTickTime = main.getPartialTickTime();
            setRotation(s.look[0], s.look[1], s.look[2]);
            setPosition(s.eye);
            front = s.start.getCenter();
        }

        @Override public FogType getFluidInCamera() {
            var state = Minecraft.getInstance().level.getFluidState(net.minecraft.core.BlockPos.containing(front));
            return state.is(net.minecraft.tags.FluidTags.WATER) ? FogType.WATER : state.is(net.minecraft.tags.FluidTags.LAVA) ? FogType.LAVA : FogType.NONE;
        }
    }

    /** 主画面的世界开画之前，由挂点调。 */
    public static void begin(Main main) {
        Vec3 eye = main.camera.getPosition();
        if (lastEye != null && lastEye.distanceToSqr(eye) > 64) jumped = System.nanoTime();
        lastEye = eye;
        for (var a : BEFORE) a.accept(main);
    }

    /** 照这个机位画进 to。to 要和主画面一样大。 */
    public static void draw(Main main, Shot s, RenderTarget to) {
        EYE.place(main.camera, s);
        Host host = main.host;
        Matrix4f projection = main.projection, turned = new Matrix4f(main.view).mul(s.turn);
        // 视锥只留 rect 那一块，区段和生物跟着少挑很多
        float x0 = 2F * s.rect[0] / to.width - 1, y0 = 2F * s.rect[1] / to.height - 1, x1 = 2F * (s.rect[0] + s.rect[2]) / to.width - 1, y1 = 2F * (s.rect[1] + s.rect[3]) / to.height - 1;
        var narrow = new Frustum(turned, new Matrix4f().scaling(2 / (x1 - x0), 2 / (y1 - y0), 1).translate(-(x0 + x1) / 2, -(y0 + y1) / 2, 0).mul(projection));
        narrow.prepare(s.eye.x, s.eye.y, s.eye.z);

        List<RenderSection> visible = host.gdynworld$visible(), saved = new ArrayList<>(visible);
        Frustum before = host.gdynworld$frustum();
        double[] sorted = host.gdynworld$sorted();
        var matrix = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var stack = RenderSystem.getModelViewStack();
        Matrix4f cut = s.normal == null ? projection : oblique(projection, turned, s);
        ZoomPass.target = to;
        current = s;
        frustum = narrow;
        stack.pushMatrix();
        try {
            to.bindWrite(true);
            RenderSystem.enableScissor(s.rect[0], s.rect[1], s.rect[2], s.rect[3]);
            RenderSystem.setProjectionMatrix(cut, sorting);
            RenderSystem.applyModelViewMatrix();
            host.gdynworld$frustum(narrow);
            host.gdynworld$sorted(new double[]{s.eye.x, s.eye.y, s.eye.z});   // 不为这个机位重排水面，不然两边每帧来回排
            main.draw.world(EYE, turned, cut);
        } finally {
            RenderSystem.disableScissor();
            ZoomPass.target = null;
            current = null;
            frustum = null;
            stack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(matrix, sorting);
            visible.clear();
            visible.addAll(saved);
            host.gdynworld$frustum(before);
            host.gdynworld$sorted(sorted);
            ZoomPass.defaults(Minecraft.getInstance());
        }
    }

    /** 近平面换成要切的那个面，后面的东西就没了。留一点点余量，贴着面的地面不会缺一条缝。 */
    private static Matrix4f oblique(Matrix4f projection, Matrix4f view, Shot s) {
        Vec3 n = s.normal;
        double off = s.eye.subtract(s.at).dot(n) + 0.01;
        if (off > -0.06) return new Matrix4f(projection);   // 几乎贴在面上，普通的近平面就够
        Matrix4f clip = new Matrix4f(projection);
        Vector4f plane = new Matrix4f(view).invert().transpose().transform(new Vector4f((float) n.x, (float) n.y, (float) n.z, (float) off));
        // 裁剪空间里离这个面最远的那个角，保证远处还在深度范围里
        Vector4f inClip = new Matrix4f(projection).invert().transpose().transform(new Vector4f(plane));
        Vector4f corner = new Matrix4f(projection).invert().transform(new Vector4f(Math.signum(inClip.x), Math.signum(inClip.y), 1, 1));
        Vector4f last = new Vector4f(projection.m03(), projection.m13(), projection.m23(), projection.m33());
        plane.mul(2 * last.dot(corner) / plane.dot(corner));
        clip.m02(plane.x - last.x);
        clip.m12(plane.y - last.y);
        clip.m22(plane.z - last.z);
        clip.m32(plane.w - last.w);
        return clip;
    }

    /** 原版要挑区段的时候：另一个机位的自己挑，返回 true。 */
    public static boolean sections(Host host) {
        if (current == null) return false;
        Shot s = current;
        Vec3 n = s.normal;
        Sight.collect(host.gdynworld$sections(), s.start, frustum, box -> n == null
                || new Vec3(n.x > 0 ? box.maxX : box.minX, n.y > 0 ? box.maxY : box.minY, n.z > 0 ? box.maxZ : box.minZ).subtract(s.at).dot(n) > 0, host.gdynworld$visible());
        return true;
    }

    /** 主画面挑完之后：镜头刚跳到远处，原版要过几帧才算出新地方看得见哪些，这几帧自己补上，不然会露出一片空。 */
    public static void settled(Host host, Camera camera) {
        if (jumped == 0 || current != null) return;
        if (System.nanoTime() - jumped > 700_000_000L) jumped = 0;
        else if (host.gdynworld$frustum() != null) Sight.collect(host.gdynworld$sections(), AABB.ofSize(camera.getPosition(), 0, 0, 0), host.gdynworld$frustum(), b -> true, host.gdynworld$visible());
        host.gdynworld$recull();
    }

}
