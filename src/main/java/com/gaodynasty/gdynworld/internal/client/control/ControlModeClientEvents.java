package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.npc.NpcPeek;
import net.minecraft.client.Minecraft;
import com.gaodynasty.gdynworld.internal.network.ControlListenerPayload;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.Set;

/** 用于控制模式的Game-bus悬钩：拖拽，以及隐藏第一人称独占视觉。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ControlModeClientEvents {
    /** 设置当 NPC细节屏幕消失时。参见 {@link #onClientTick}. */
    static boolean returnToMapPending;

    private ControlModeClientEvents() {}

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (ControlModeKeys.TOGGLE.consumeClick()) {
            if (mc.screen == null && mc.player != null && mc.level != null) {
                NpcPeek.stop();
                mc.setScreen(ControlModeScreen.map(mc.player));
            }
        }
        // 服务器关闭了一个 NPC详细容器：回到地图，而不是离开控制模式。
        if (returnToMapPending) {
            returnToMapPending = false;
            if (ControlCamera.isActive() && mc.screen == null && mc.player != null && mc.player.isAlive()) {
                mc.setScreen(ControlModeScreen.map(mc.player));
            }
        }
        // 安全网：控制模式只能在其中一个屏幕开放时使用 (死亡屏幕，断电...).
        // 在控制模式屏幕之间切换 (e.g.到物品栏) 保持其活跃。
        if (ControlCamera.isActive() && (!(mc.screen instanceof ControlLayer) || mc.player == null)) {
            exitControlMode();
        }
        syncListener(mc);
    }

    /** 最后的焦点发送到服务器 (null = 告诉它我们不在控制模式). */
    @Nullable
    private static Vec3 sentFocus;

    /** 在控制模式下告诉服务器我们在哪里倾听， */
    private static void syncListener(Minecraft mc) {
        if (mc.getConnection() == null) {
            sentFocus = null;
            return;
        }
        if (ControlCamera.isActive()) {
            Vec3 focus = ControlCamera.listenerPosition();
            if (sentFocus == null || (mc.player.tickCount % 4 == 0 && sentFocus.distanceToSqr(focus) > 1.0)) {
                PacketDistributor.sendToServer(new ControlListenerPayload(true, focus));
                sentFocus = focus;
            }
        } else if (sentFocus != null) {
            PacketDistributor.sendToServer(new ControlListenerPayload(false, Vec3.ZERO));
            sentFocus = null;
        }
    }

    /** 在控制模式中(只看世界，不看手)时，缩小 RTS 视图域。 */
    @SubscribeEvent
    static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (ControlCamera.isActive() && event.usedConfiguredFov()) {
            event.setFOV(ControlCamera.fov());
        }
    }

    @SubscribeEvent
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        // 每次都采集这项轻量数据，控制模式和建筑法杖都需要投影世界坐标。
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            ViewProjector.capture(event.getProjectionMatrix(), event.getCamera());
        }
    }

    /** 生存HUD,对于指挥官来说毫无意义。聊天，效果，老板酒吧，爵位等等都留下。 */
    private static final Set<ResourceLocation> HIDDEN_LAYERS = Set.of(
            VanillaGuiLayers.CROSSHAIR,
            VanillaGuiLayers.HOTBAR,
            VanillaGuiLayers.SELECTED_ITEM_NAME,
            VanillaGuiLayers.PLAYER_HEALTH,
            VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.FOOD_LEVEL,
            VanillaGuiLayers.AIR_LEVEL,
            VanillaGuiLayers.VEHICLE_HEALTH,
            VanillaGuiLayers.JUMP_METER,
            VanillaGuiLayers.EXPERIENCE_BAR,
            VanillaGuiLayers.EXPERIENCE_LEVEL,
            VanillaGuiLayers.SPECTATOR_TOOLTIP);

    /** 退出控制模式，并清理摄像机、选择和悬停状态。 */
    static void exitControlMode() {
        ControlCamera.exit();
        ControlSelection.clear();
        ControlHover.clear();
    }

    /** 正确，而视图不是玩家自己的眼睛( 控制模式或偷看 NPC)。 */
    public static boolean isRemoteView() {
        return ControlCamera.isActive() || NpcPeek.isActive();
    }

    @SubscribeEvent
    static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (isRemoteView() && HIDDEN_LAYERS.contains(event.getName())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onRenderHand(RenderHandEvent event) {
        if (isRemoteView()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onRenderBlockHighlight(RenderHighlightEvent.Block event) {
        // 原版的亮点跟随身体的十字架，这在控制模式中毫无意义。
        if (ControlCamera.isActive()) {
            event.setCanceled(true);
        }
    }
}
