package com.gaodynasty.gdynworld.internal.client.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload.Action;
import com.gaodynasty.gdynworld.internal.building.WandState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 将鼠标输入在握着法杖时转换为建筑物宽的动作(而屏幕没有打开)。 Vanilla 的攻击 / 使用 / pick- block 取消用于法杖，因此它从不中断或使用任何东西。
 * 目标被拾到 {@link #REACH} 方块。
 *
 * <pre>
 * 任意模式：Shift + 右键打开法杖窗口，鼠标前进侧键切换到下一模式，中键选取建筑。
 * 选择模式：左键取角点一，右键取角点二，Ctrl + 左键清除，Ctrl + 滚轮沿视线方向扩大或缩小。
 * 放置模式：右键放置，左键选下一个建筑，Ctrl + 左键选上一个，Ctrl + 滚轮旋转，Shift + 滚轮升降。
 * 编辑模式：右键或中键选中建筑，Ctrl + 左键取消选择，在法杖窗口内执行编辑操作。
 * </pre>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class BuildingWandInput {
    public static final double REACH = 64.0;

    private BuildingWandInput() {}

    private static void send(WandActionPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    /** 返回准星指向且在 {@link #REACH} 范围内的方块，没有目标时返回 null。 */
    @Nullable
    static BlockHitResult target() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return null;
        }
        HitResult hit = mc.player.pick(REACH, 1.0F, false);
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block : null;
    }

    /** 在此次撞击时将放置建筑物 (高度抵消之前). */
    static BlockPos placeOrigin(BlockHitResult hit) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos clicked = hit.getBlockPos();
        return mc.level != null && mc.level.getBlockState(clicked).canBeReplaced() ? clicked : clicked.relative(hit.getDirection());
    }

    private static boolean active() {
        return Minecraft.getInstance().screen == null && BuildingWandClient.heldWand() != null;
    }

    @SubscribeEvent
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        ItemStack wand = BuildingWandClient.heldWand();
        if (wand == null || Minecraft.getInstance().screen != null) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        WandState s = BuildingWand.state(wand);
        BlockHitResult hit = target();
        boolean ctrl = Screen.hasControlDown();
        boolean shift = Screen.hasShiftDown();

        if (event.isUseItem() && shift) {
            BuildingWandClient.openScreen();
            return;
        }
        if (event.isPickBlock()) {
            if (hit != null) {
                send(new WandActionPayload(Action.PICK_AT, hit.getBlockPos()));
            }
            return;
        }
        switch (s.mode()) {
            case SELECT -> {
                if (event.isAttack() && ctrl) {
                    send(new WandActionPayload(Action.CLEAR_SELECTION));
                } else if (hit != null) {
                    send(new WandActionPayload(event.isAttack() ? Action.SET_POS1 : Action.SET_POS2, hit.getBlockPos()));
                }
            }
            case PLACE -> {
                if (event.isUseItem()) {
                    if (hit != null) {
                        send(new WandActionPayload(Action.PLACE, placeOrigin(hit)));
                    }
                } else {
                    cycleBuilding(s, ctrl ? -1 : 1);
                }
            }
            case EDIT -> {
                if (event.isAttack() && ctrl) {
                    send(new WandActionPayload(Action.CLEAR_TARGET));
                } else if (event.isUseItem() && hit != null) {
                    send(new WandActionPayload(Action.PICK_AT, hit.getBlockPos()));
                }
            }
        }
    }

    private static void cycleBuilding(WandState s, int step) {
        List<BuildingType> types = ClientBuildings.types();
        if (types.isEmpty()) {
            return;
        }
        int index = -1;
        for (int i = 0; i < types.size(); i++) {
            if (s.building().map(types.get(i).id()::equals).orElse(false)) {
                index = i;
            }
        }
        int next = Math.floorMod(index + step, types.size());
        send(new WandActionPayload(Action.SELECT_TYPE, types.get(next).id().toString(), 0));
    }

    /** 侧键 (前进/鼠标5) 循环模式。 */
    @SubscribeEvent
    static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_5 || event.getAction() != GLFW.GLFW_PRESS || !active()) {
            return;
        }
        WandState s = BuildingWand.state(BuildingWandClient.heldWand());
        send(new WandActionPayload(Action.SET_MODE, s.mode().next().ordinal()));
        event.setCanceled(true);
    }

    /** Ctrl/Shift +滚动：grow/shrink选择，或旋转/升级放置。 */
    @SubscribeEvent
    static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (!active() || !(Screen.hasControlDown() || Screen.hasShiftDown())) {
            return;
        }
        event.setCanceled(true); // 不要改变热巴插位
        int step = event.getScrollDeltaY() > 0 ? 1 : -1;
        WandState s = BuildingWand.state(BuildingWandClient.heldWand());
        switch (s.mode()) {
            case SELECT -> {
                if (Screen.hasControlDown()) {
                    Vec3 look = Minecraft.getInstance().player.getLookAngle();
                    Direction side = Direction.getNearest(look.x, look.y, look.z);
                    send(new WandActionPayload(Action.EXPAND, step > 0 ? "+" : "-", side.get3DDataValue()));
                }
            }
            case PLACE -> send(new WandActionPayload(Screen.hasControlDown() ? Action.ROTATE : Action.OFFSET_Y, step));
            case EDIT -> { }
        }
    }
}
