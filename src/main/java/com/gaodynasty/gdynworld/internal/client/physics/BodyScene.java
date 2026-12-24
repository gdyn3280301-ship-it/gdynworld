package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.internal.client.asset.SecondaryBuffers;
import com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 不归区块、也不是实体的几何（刚体、软体、装饰碎块）的统一入口：主画面、阴影和额外视图、光影的对象登记都从这里拿同一份画法。
 * 船身上的方块有自己常驻显卡的网格，见 {@link ClientPieces}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class BodyScene {
    /** 一次收集。画阴影时没有视锥，{@code buffers} 只收位置和贴图。 */
    static final class Frame {
        final PoseStack stack;
        final MultiBufferSource buffers;
        final Vec3 cam;
        final float partial;
        final boolean shadow;
        private final @Nullable Frustum frustum;
        private final double reach;
        private @Nullable WorldDraw models;

        private Frame(PoseStack stack, MultiBufferSource buffers, Vec3 cam, float partial, @Nullable Frustum frustum, double reach) {
            this.stack = stack;
            this.buffers = buffers;
            this.cam = cam;
            this.partial = partial;
            this.frustum = frustum;
            this.reach = reach;
            shadow = frustum == null;
        }

        boolean sees(AABB box) {
            return frustum == null ? box.distanceToSqr(cam) < reach * reach : frustum.isVisible(box);
        }

        /** 画 GLB 模型用的。 */
        WorldDraw models() {
            if (models == null) {
                models = buffers instanceof SecondaryBuffers view ? new WorldDraw(stack, view, cam, partial)
                        : new WorldDraw(stack, Minecraft.getInstance().renderBuffers().bufferSource(), cam, partial, WorldDraw.Stage.ENTITIES);
            }
            return models;
        }
    }

    private BodyScene() {}

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !any()) return;
        var main = Minecraft.getInstance().renderBuffers().bufferSource();
        var buffers = ObjectPasses.beginScene("bodies", main);
        var f = new Frame(event.getPoseStack(), buffers, event.getCamera().getPosition(), event.getPartialTick().getGameTimeDeltaPartialTick(true), event.getFrustum(), 0);
        try {
            draw(f);
        } finally {
            if (buffers != main) ObjectPasses.end();
        }
        if (f.models != null) f.models.flush();
        main.endBatch();
    }

    public static boolean any() {
        return !ClientBodies.BODIES.isEmpty() || ClientSofts.any() || DecorWorld.any();
    }

    private static void draw(Frame f) {
        ClientBodies.draw(f);
        ClientSofts.draw(f);
        DecorWorld.draw(f);
    }

    /** 给阴影和额外视图收一遍，坐标相对 {@code cam}，只要 {@code reach} 格以内的。 */
    public static void collect(SecondaryBuffers view, Vec3 cam, float partial, double reach) {
        draw(new Frame(new PoseStack(), view, cam, partial, null, reach));
    }
}
