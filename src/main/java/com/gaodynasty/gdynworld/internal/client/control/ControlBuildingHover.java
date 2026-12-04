package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * 光标下的建筑以及右键单击它与当前选择有关。 将建筑的轮廓绘制为动作颜色，并在光标上加上一个短标签，因此，建筑上的顺序总是显示哪个建筑和会发生什么。
 */
final class ControlBuildingHover {
    enum Action {
        /** 没有单元选择：一个点击选择它。 */
        SELECT(0xFFC7C7CC, null),
        REPAIR(0xFF64B5FF, "repair"),
        DEMOLISH(0xFFFF6A5F, "demolish"),
        /** 瞄准技能 / 巡逻 / 攻击时指着建筑（颜色和文字见 aimColor / aimLabel）。 */
        AIM(0xFFB07CFF, "aim"),
        /** 瞄准移动时：走到这座建筑的入口。 */
        APPROACH(0xFF64D2FF, "approach"),
        /** 建筑的默认交互（脚本交互菜单的第一项：入住、取东西……）。 */
        INTERACT(0xFFE0C36B, "interact"),
        /** 默认交互现在用不了（比如住满了）：右键说原因。 */
        BLOCKED(0xFFFFB347, "blocked"),
        /** 单元选择，但在这里没有什么可做 (e.g.一个已完成的建筑物，没有人可以居住). */
        NONE(0xFFC7C7CC, null);

        final int color;
        @Nullable
        final String key;

        Action(int color, @Nullable String key) {
            this.color = color;
            this.key = key;
        }
    }

    @Nullable
    static ClientBuildings.View building;
    static Action action = Action.NONE;
    /** 与{@link Action#INTERACT}:什么相互作用。 */
    @Nullable
    static com.gaodynasty.gdynworld.internal.building.InteractionInfo interaction;
    /** 瞄准中（移动 / 攻击 / 巡逻 / 技能）指着建筑时的提示和颜色（屏幕每帧设置）。 */
    @Nullable
    static Component aimLabel;
    static int aimColor;

    private ControlBuildingHover() {}

    static void clear() {
        building = null;
    }

    private static final long FLASH_MILLIS = 500;
    @Nullable
    private static ClientBuildings.View flashed;
    private static long flashStart;

    /** 这栋建筑上有一个指令：它的轮廓脉冲一次向外(如一个移动的ping)。 */
    static void flash(ClientBuildings.View view) {
        flashed = view;
        flashStart = net.minecraft.Util.getMillis();
    }

    @Nullable
    static ClientBuildings.View flashing() {
        if (flashed != null && net.minecraft.Util.getMillis() - flashStart > FLASH_MILLIS) {
            flashed = null;
        }
        return flashed;
    }

    static float flashProgress() {
        return Math.min(1.0F, (net.minecraft.Util.getMillis() - flashStart) / (float) FLASH_MILLIS);
    }

    static void update(@Nullable ClientBuildings.View view) {
        building = view;
        action = view != null ? decide(view) : Action.NONE;
        interaction = action == Action.INTERACT && view != null ? defaultInteraction(view) : null;
    }

    /** 默认的交互：脚本交互菜单里对我们这一方显示的第一项（顺序由脚本的 isDefault / order 定）。 */
    @Nullable
    static com.gaodynasty.gdynworld.internal.building.InteractionInfo defaultInteraction(ClientBuildings.View view) {
        for (var info : view.interactions()) {
            if (ClientRelations.shows(view, info)) {
                return info;
            }
        }
        return null;
    }

    /** 光标指着建筑时用的颜色（交互有自己的颜色时用它的）。 */
    static int color() {
        if (action == Action.AIM) {
            return aimColor;
        }
        return action == Action.INTERACT && interaction != null ? interaction.colorOrDefault() : action.color;
    }

    /** 在当前的选择 (和持有修改器) 中，右键在这个建筑上做了什么。 */

    static Action decide(ClientBuildings.View view) {
        if (ControlSelection.isEmpty()) {
            return Action.SELECT;
        }
        if (aimLabel != null) {
            return Action.AIM;
        }
        // 别的方的建筑：拆、修、入住都不行，只有它对我们这一方开放的交互（比如占领、袭扰、对外的商店）。
        var rel = ClientRelations.to(view);
        boolean mine = rel == com.gaodynasty.gdynworld.api.script.Relation.SELF || rel == com.gaodynasty.gdynworld.api.script.Relation.NONE;
        if (!mine) {
            return defaultInteraction(view) != null ? Action.INTERACT : Action.NONE;
        }
        if (ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER)) {
            return Action.DEMOLISH;
        }
        var info = defaultInteraction(view);
        boolean working = view.activated() && !view.demolishing() && view.completeness() >= BuildingInstance.FUNCTIONAL_THRESHOLD;
        if (view.completeness() < 0.9999F && (!working || info == null || ControlModeKeys.isHeld(ControlModeKeys.BUILD_MODIFIER))) {
            return Action.REPAIR;
        }
        if (info != null) {
            return info.usable() ? Action.INTERACT : Action.BLOCKED;
        }
        return Action.NONE;
    }

    @Nullable
    static Component label() {
        if (action == Action.AIM) {
            return aimLabel;
        }
        if (building == null || action.key == null) {
            return null;
        }
        if (action == Action.APPROACH) {
            var t = ClientBuildings.type(building.typeId());
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".building.hover.approach",
                    t != null ? t.displayName() : Component.literal(building.typeId().getPath()));
        }
        if (action == Action.BLOCKED) {
            var info = defaultInteraction(building);
            return info != null && !info.reason().isEmpty() ? Component.translatable(info.reason()) : null;
        }
        if (action == Action.INTERACT && interaction != null) {
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".building.hover.interact",
                    com.gaodynasty.gdynworld.internal.client.script.ScriptText.interaction(interaction));
        }
        var type = ClientBuildings.type(building.typeId());
        int housing = type != null ? type.housing() : 0;
        return Component.translatable("gui." + GdynWorld.MOD_ID + ".building.hover." + action.key,
                building.residents(), housing, Math.round(building.completeness() * 100));
    }
}
