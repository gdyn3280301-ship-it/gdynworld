package com.gaodynasty.gdynworld.internal.client.uikit.world;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.List;

/** 把世界里的面板画出来，准星指着哪块就把点、拖、滚轮交给它。没有面板时什么都不做。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class WorldUi {
    private static @Nullable WorldUiPanel aimed;
    private static float x, y;
    /** 按着哪个键点的，松开它才算点完。 */
    private static @Nullable KeyMapping held;

    private WorldUi() {}

    /** 准星现在指着的面板。 */
    public static @Nullable WorldUiPanel aimed() { return aimed; }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (var p : WorldUiPanel.activePanels()) safely(p, p::tick);
    }

    @SubscribeEvent
    static void onFrame(RenderFrameEvent.Pre event) {
        var mc = Minecraft.getInstance();
        List<WorldUiPanel> all = WorldUiPanel.activePanels();
        if (all.isEmpty() || mc.level == null || mc.player == null) {
            aimed = null;
            held = null;
            return;
        }
        aim(mc, all);
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        long now = Util.getMillis();
        for (var p : all) {
            var pose = p.samplePose();
            double far = pose == null ? Double.MAX_VALUE : eye.distanceTo(new Vec3(pose.x(), pose.y(), pose.z()));
            if (far > p.renderRange() + 8) p.forget();
            else if (far <= p.renderRange() && faces(pose, eye)) safely(p, () -> p.draw(now, p == aimed, far, p == aimed ? x : -1, p == aimed ? y : -1));
        }
    }

    /** 脚本写的面板出错只关掉这一块，不带着游戏一起退出。 */
    private static void safely(WorldUiPanel p, Runnable what) {
        try {
            what.run();
        } catch (RuntimeException | LinkageError e) {
            LogUtils.getLogger().error("World panel {} failed, closing it", p.viewName(), e);
            if (p == aimed) aimed = null;
            p.close();
        }
    }

    private static boolean faces(WorldUiPanel.Pose p, Vec3 eye) {
        var n = new Vector3f(0, 0, 1).rotate(p.rotation());
        return (eye.x - p.x()) * n.x + (eye.y - p.y()) * n.y + (eye.z - p.z()) * n.z > 0;
    }

    private static void aim(Minecraft mc, List<WorldUiPanel> all) {
        if (held != null) {   // 按着的时候一直归这一块，移出去了停在边上
            var hit = aimed == null || aimed.isClosed() || mc.screen != null ? null : ray(mc, aimed);
            if (hit != null) {
                x = hit.localX();
                y = hit.localY();
                var p = aimed;
                safely(p, () -> p.host().drag(x, y, 0));
            }
            if (aimed != null && !aimed.isClosed() && held.isDown() && mc.screen == null) return;
            if (aimed != null && !aimed.isClosed()) {
                var p = aimed;
                safely(p, () -> p.host().release(x, y, 0, 0));
            }
            held = null;
        }
        WorldUiPanel best = null;
        WorldUiPanel.RayHit at = null;
        if (mc.screen == null && mc.options.getCameraType().isFirstPerson() && !mc.player.isSpectator()) for (var p : all) {
            var hit = ray(mc, p);
            if (hit != null && (at == null || hit.distance() < at.distance())) {
                best = p;
                at = hit;
            }
        }
        if (best != null && blocked(mc, at.distance())) best = null;
        if (aimed != null && aimed != best && !aimed.isClosed()) aimed.host().move(-1, -1);
        aimed = best;
        if (best == null) return;
        x = at.localX();
        y = at.localY();
        best.host().move(x, y);
    }

    private static WorldUiPanel.@Nullable RayHit ray(Minecraft mc, WorldUiPanel p) {
        var camera = mc.gameRenderer.getMainCamera();
        var eye = camera.getPosition();
        var way = camera.getLookVector();
        return p.raycast(eye.x, eye.y, eye.z, way.x, way.y, way.z);
    }

    /** 前面有方块、刚体或生物挡着。面板贴着的那一面离得很近，不算挡。 */
    private static boolean blocked(Minecraft mc, double distance) {
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 eye = camera.getPosition(), way = new Vec3(camera.getLookVector());
        double room = distance - 0.08;
        if (room <= 0) return false;
        if (mc.hitResult instanceof EntityHitResult e && e.getLocation().distanceTo(eye) < room) return true;
        if (mc.level.clip(new ClipContext(eye, eye.add(way.scale(room)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player)).getType() != HitResult.Type.MISS) return true;
        return ClientPhysics.ray(eye, way, room) != null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (aimed == null || event.isPickBlock()) return;
        if (held == null) {
            if (!aimed.host().input.reacts()) return;
            held = event.getKeyMapping();
            var p = aimed;
            safely(p, () -> p.host().press(x, y, 0, 0));
        }
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (aimed != null && Minecraft.getInstance().screen == null && aimed.host().scroll(x, y, event.getScrollDeltaX(), event.getScrollDeltaY(), 0)) event.setCanceled(true);
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || WorldUiPanel.activePanels().isEmpty()) return;
        Vec3 eye = event.getCamera().getPosition();
        boolean ready = false;
        for (var p : WorldUiPanel.activePanels()) {
            var pose = p.samplePose();
            if (p.texture() == 0 || pose == null || !faces(pose, eye) || eye.distanceTo(new Vec3(pose.x(), pose.y(), pose.z())) > p.renderRange()) continue;
            if (!ready) {
                ready = true;
                var stack = RenderSystem.getModelViewStack();
                stack.pushMatrix();
                stack.set(event.getModelViewMatrix());
                RenderSystem.applyModelViewMatrix();
                RenderSystem.enableDepthTest();
                RenderSystem.depthMask(true);
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(1, 771, 1, 771);   // 图里的颜色已经乘过透明度
                RenderSystem.enablePolygonOffset();
                RenderSystem.polygonOffset(-3f, -3f);
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                RenderSystem.setShader(GameRenderer::getPositionTexShader);
            }
            RenderSystem.setShaderTexture(0, p.texture());
            var b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            for (int i = 0; i < 4; i++) {
                boolean left = i < 2, top = i == 0 || i == 3;
                var v = new Vector3f(p.widthBlocks() * (left ? -0.5f : 0.5f), p.heightBlocks() * (top ? 0.5f : -0.5f), 0).rotate(pose.rotation());
                b.addVertex((float) (pose.x() - eye.x) + v.x, (float) (pose.y() - eye.y) + v.y, (float) (pose.z() - eye.z) + v.z).setUv(left ? 0 : 1, top ? 1 : 0);
            }
            BufferUploader.drawWithShader(b.buildOrThrow());
        }
        if (!ready) return;
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
