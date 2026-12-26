package com.gaodynasty.gdynworld.internal.client.portal;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.fx.PassState;
import com.gaodynasty.gdynworld.internal.client.fx.WorldView;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.Way;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 门里看到的画面。主画面开画之前，把镜头照门的换法挪到另一扇后面，请 {@link WorldView} 再画一遍世界，存进和主画面一样大的图；主画面画到门的时候按屏幕位置贴上去。
 * 省的地方：只画屏幕上门框圈住的那一块，挡在出口后面的切掉；门被墙挡住、背对着、排不上名额的不画。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class PortalView {
    private static final double FAR = 96;
    private static final long KEEP = 2_000_000_000L;

    private static final class Image {
        TextureTarget target;
        long used;
    }

    /** 一个机位：从哪看、怎么投到屏幕上，它看得见的门各用哪张图。主画面是一个，门里、门里的门里又各是一个。 */
    private static final class Eye {
        final Vec3 at;
        /** 朝向：水平、俯仰、歪头。 */
        final float[] look;
        /** 相对主画面的镜头一共怎么转、放大多少。 */
        final Matrix4f turn;
        final Matrix4f clip;
        /** 从这扇门里往外看，它后面的看不见；主画面是 null。 */
        final @Nullable Door from;
        final Map<Integer, Image> doors = new HashMap<>();

        Eye(Vec3 at, float[] look, Matrix4f turn, Matrix4f clip, @Nullable Door from) {
            this.at = at;
            this.look = look;
            this.turn = turn;
            this.clip = clip;
            this.from = from;
        }
    }

    private record Pick(Door in, Door out, int[] rect, double area) {}

    private static final List<Image> IMAGES = new ArrayList<>();
    private static @Nullable Eye main;
    /** 现在正在画的是谁。 */
    private static @Nullable Eye current;
    private static int used, left, program, vao, vbo;
    private static int locScene, locTime, locClip, locFrom, locFog, locLive;
    private static boolean failed;

    private PortalView() {}

    @SubscribeEvent
    static void setup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> WorldView.before(PortalView::before));
    }

    public static @Nullable String unavailable() { return failed ? "failed" : WorldView.unavailable(); }


    // ---- 挑门 ----

    /** 门在屏幕上占的那一块（像素，左下角起）和裁剪坐标的范围；看不见是 null。 */
    private static @Nullable Pick pick(Door in, Door out, Eye look, int[] within, int width, int height) {
        Vec3 eye = look.at;
        List<Vector4f> shape = new ArrayList<>(), cut = new ArrayList<>();
        for (Vec3 p : in.outline(0)) shape.add(look.clip.transform(new Vector4f((float) (p.x - eye.x), (float) (p.y - eye.y), (float) (p.z - eye.z), 1)));
        final float near = 0.02F;
        for (int i = 0; i < shape.size(); i++) {
            Vector4f a = shape.get(i), b = shape.get((i + 1) % shape.size());
            if (a.w >= near) cut.add(a);
            if (a.w >= near != b.w >= near) cut.add(new Vector4f(a).lerp(b, (near - a.w) / (b.w - a.w)));
        }
        if (cut.isEmpty()) return null;
        float x0 = 1, y0 = 1, x1 = -1, y1 = -1;
        for (Vector4f p : cut) {
            x0 = Math.min(x0, p.x / p.w);
            x1 = Math.max(x1, p.x / p.w);
            y0 = Math.min(y0, p.y / p.w);
            y1 = Math.max(y1, p.y / p.w);
        }
        if (in.front(eye) < 0.4) x0 = y0 = -(x1 = y1 = 1);   // 贴着门：整个屏幕都算
        int left = Math.max(within[0], (int) Math.floor((x0 + 1) / 2 * width) - 1), low = Math.max(within[1], (int) Math.floor((y0 + 1) / 2 * height) - 1),
                right = Math.min(within[0] + within[2], (int) Math.ceil((x1 + 1) / 2 * width) + 1), top = Math.min(within[1] + within[3], (int) Math.ceil((y1 + 1) / 2 * height) + 1);
        return left >= right || low >= top ? null : new Pick(in, out, new int[]{left, low, right - left, top - low}, (double) (right - left) * (top - low));
    }

    /** 门上挑几个点查，全被方块挡着。从门里往外看的，从那扇门的门面开始查。 */
    private static boolean covered(Door d, Eye look) {
        Vec3 eye = look.at;
        var mc = Minecraft.getInstance();
        if (d.at().distanceTo(eye) < 3) return false;
        Vec3 c = d.at().add(d.normal().scale(0.05));
        var edge = d.outline(-0.05);
        int step = Math.max(1, edge.length / 12), most = d.rect() ? 9 : edge.length / step + 1;
        for (int i = 0; i < most; i++) {
            Vec3 to = d.rect() ? c.add(d.side().scale((i % 3 - 1) * d.width() * 0.47)).add(d.up().scale((i / 3 - 1) * d.height() * 0.47))
                    : c.lerp(edge[(i * step) % edge.length], i == most - 1 ? 0 : 0.93);
            Vec3 start = eye;
            if (look.from != null) {
                double a = look.from.front(eye), b = look.from.front(to);
                if (b <= 0) continue;
                if (a < 0) start = eye.lerp(to, Math.min(1, a / (a - b) + 1e-3));
            }
            if (mc.level.clip(new ClipContext(start, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS) return false;
        }
        return true;
    }

    // ---- 画 ----

    /** 主画面的世界开画之前。 */
    private static void before(WorldView.Main world) {
        main = current = new Eye(world.camera().getPosition(), new float[]{world.camera().getYRot(), world.camera().getXRot(), world.camera().getRoll()}, new Matrix4f(), new Matrix4f(world.projection()).mul(world.view()), null);
        var doors = ClientDoors.shown();
        if (doors.isEmpty() && IMAGES.isEmpty()) return;
        long now = System.nanoTime();
        IMAGES.removeIf(i -> {
            if (now - i.used < KEEP) return false;
            i.target.destroyBuffers();
            return true;
        });
        used = 0;
        int most = GdynClientConfig.portalViews();
        if (doors.isEmpty() || most == 0 || GdynClientConfig.portalDepth() == 0 || unavailable() != null || com.gaodynasty.gdynworld.internal.client.control.ControlCamera.isActive()) return;
        var target = Minecraft.getInstance().getMainRenderTarget();
        try {
            look(world, main, new int[]{0, 0, target.width, target.height}, most, true);
        } catch (RuntimeException e) {
            failed = true;
            LogUtils.getLogger().error("Portal views disabled", e);
        } finally {
            current = main;
        }
    }

    /** 把 eye 看得见的门里的画面都备好。门里还看得见门，就先备里面那层；主画面上每扇门最多往里 {@link GdynClientConfig#portalDepth} 张图。 */
    private static void look(WorldView.Main world, Eye eye, int[] within, int most, boolean outer) {
        var size = Minecraft.getInstance().getMainRenderTarget();
        List<Pick> picks = new ArrayList<>();
        var doors = ClientDoors.shown();
        for (Door in : doors) {
            Door out = ClientDoors.exit(doors, in);
            if (out == null || in.front(eye.at) <= 0 || in.at().distanceTo(eye.at) > FAR || eye.from != null && behind(in, eye.from)) continue;
            var p = pick(in, out, eye, within, size.width, size.height);
            if (p != null && p.area >= 16) picks.add(p);
        }
        picks.sort((a, b) -> Double.compare(b.area, a.area));
        int done = 0;
        for (Pick p : picks) {
            if (done == most || !outer && left <= 0) break;
            if (covered(p.in, eye)) continue;
            done++;
            if (outer) left = GdynClientConfig.portalDepth();
            left--;
            Image image = image(size.width, size.height);
            var way = new Way(p.in, p.out);
            var turn = new Matrix4f(eye.turn).mul(way.back());
            var next = new Eye(way.point(eye.at), way.look(eye.look[0], eye.look[1], eye.look[2]), turn, new Matrix4f(world.projection()).mul(world.view()).mul(turn), p.out);
            if (left > 0) look(world, next, p.rect, most, false);
            current = next;
            Vec3 n = p.out.normal();
            WorldView.draw(world, new WorldView.Shot(next.at, next.look, turn, p.out.bounds().move(n.scale(0.3)), p.out.at(), n, p.rect), image.target);
            eye.doors.put(p.in.id(), image);
        }
    }

    private static boolean behind(Door d, Door plane) {
        for (Vec3 c : d.outline(0)) if (plane.front(c) > 0.01) return false;
        return true;
    }

    private static Image image(int width, int height) {
        if (used == IMAGES.size()) IMAGES.add(new Image());
        Image i = IMAGES.get(used++);
        if (i.target == null) i.target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
        else if (i.target.width != width || i.target.height != height) i.target.resize(width, height, Minecraft.ON_OSX);
        i.used = System.nanoTime();
        return i;
    }

    // ---- 贴到门面上 ----

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void stage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || current == null) return;
        var doors = ClientDoors.shown();
        if (doors.isEmpty()) return;
        Vec3 eye = event.getCamera().getPosition();
        Matrix4f clip = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        BufferUploader.reset();
        try (var state = new PassState(1); var memory = MemoryStack.stackPush()) {
            if (program == 0) {
                program = PassState.program("portal", "portal");
                locScene = glGetUniformLocation(program, "scene");
                locTime = glGetUniformLocation(program, "time");
                locClip = glGetUniformLocation(program, "clip");
                locFrom = glGetUniformLocation(program, "from");
                locFog = glGetUniformLocation(program, "fog");
                locLive = glGetUniformLocation(program, "live");
                vao = glGenVertexArrays();
                vbo = glGenBuffers();
                glBindVertexArray(vao);
                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 12, 0);
            }
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glEnable(GL_DEPTH_TEST);
            glDepthMask(true);
            glUniform1i(locScene, 0);
            glUniform1f(locTime, (System.nanoTime() / 1_000_000L % 3_600_000L) / 1000F);
            glUniformMatrix4fv(locClip, false, clip.get(memory.mallocFloat(16)));
            // 门里的图是照主画面的机位存的；镜片放大时投影不同，位置还是按主画面算
            Vec3 shift = eye.subtract(current.at);
            glUniformMatrix4fv(locFrom, false, new Matrix4f(current.clip).translate((float) shift.x, (float) shift.y, (float) shift.z).get(memory.mallocFloat(16)));
            boolean off = GdynClientConfig.portalViews() == 0 || GdynClientConfig.portalDepth() == 0;
            float[] fog = RenderSystem.getShaderFogColor();
            glUniform3f(locFog, fog[0], fog[1], fog[2]);
            for (Door d : doors) {
                double front = d.front(eye);
                if (front <= 0 || d.at().distanceTo(eye) > 256) continue;
                Image image = failed ? null : current.doors.get(d.id());
                boolean live = image != null;
                boolean close = front < 0.4 && d.bounds().inflate(0.4).contains(eye);
                glDepthFunc(close ? GL_ALWAYS : GL_LEQUAL);   // 脸贴着门：把门面往后推，不让近平面切穿
                Vec3[] a = d.outline(0), z = close ? d.outline(0.5) : a;
                int[] cut = d.triangles();
                int need = (cut.length + a.length * 6) * 3;
                if (points == null || points.capacity() < need) points = org.lwjgl.BufferUtils.createFloatBuffer(need * 2);
                points.clear();
                for (int i : cut) put(points, eye, z[i]);
                if (close) for (int i = 0, n = a.length; i < n; i++) for (Vec3 p : new Vec3[]{a[i], a[(i + 1) % n], z[(i + 1) % n], a[i], z[(i + 1) % n], z[i]}) put(points, eye, p);
                points.flip();
                glBufferData(GL_ARRAY_BUFFER, points, GL_STREAM_DRAW);
                glUniform1i(locLive, live ? 1 : d.to() == 0 ? 0 : off ? 3 : 2);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, live ? image.target.getColorTextureId() : 0);
                glDrawArrays(GL_TRIANGLES, 0, points.limit() / 3);
            }
        }
    }

    private static java.nio.@Nullable FloatBuffer points;

    private static void put(java.nio.FloatBuffer to, Vec3 eye, Vec3 p) {
        to.put((float) (p.x - eye.x)).put((float) (p.y - eye.y)).put((float) (p.z - eye.z));
    }

    public static long bytes() {
        long sum = 0;
        for (Image i : IMAGES) if (i.target != null) sum += 8L * i.target.width * i.target.height;
        return sum;
    }

    /** 这一帧另画了几遍，测试用。 */
    public static int views() { return used; }

    @SubscribeEvent
    static void left(ClientPlayerNetworkEvent.LoggingOut event) {
        Minecraft.getInstance().execute(() -> {
            for (Image i : IMAGES) if (i.target != null) i.target.destroyBuffers();
            IMAGES.clear();
            failed = false;
            main = current = null;
        });
    }
}
