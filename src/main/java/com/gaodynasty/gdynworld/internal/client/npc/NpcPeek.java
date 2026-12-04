package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 观察模式可从 NPC 的视角看世界。使用原版旁观者也用的摄像机实体机制，玩家身体留在原地，仍可能受伤。此模式仅在本地处理，按 Shift、NPC 死亡或卸载，以及进入控制模式都会结束观察。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class NpcPeek {
    @Nullable
    private static GdynNpc target;

    private NpcPeek() {}

    public static boolean isActive() {
        return target != null;
    }

    @Nullable
    public static GdynNpc target() {
        return target;
    }

    /** 从右键点击的间谍镜中调用。如果偷看开始，返回 true。 */
    public static boolean tryStartFromCrosshair() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || isActive()) {
            return false;
        }
        GdynNpc npc = NpcTargeting.lookedAt(mc.player, NpcTargeting.SPYGLASS_RANGE, 1.0F);
        if (npc == null) {
            return false;
        }
        target = npc;
        mc.setCameraEntity(npc);
        mc.gui.setOverlayMessage(Component.translatable("gui." + GdynWorld.MOD_ID + ".peek.hint"), false);
        return true;
    }

    public static void stop() {
        if (target == null) {
            return;
        }
        target = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.setCameraEntity(mc.player);
        }
    }

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        if (target == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean gone = mc.player == null || mc.level == null || target.isRemoved() || !target.isAlive()
                || target.level() != mc.level;
        if (gone || mc.options.keyShift.isDown() || ControlCamera.isActive() || mc.getCameraEntity() != target) {
            stop();
        }
    }

    /** 在观察时，attack/use/pick-block不能从 NPC的角度对世界产生影响。 */
    @SubscribeEvent
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (isActive()) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }
}
