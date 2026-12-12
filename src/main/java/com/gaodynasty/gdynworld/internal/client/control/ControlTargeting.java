package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * 技能瞄准：点了要选目标的技能后进入，左键选目标并放，右键 / Esc 取消（取消什么都不扣）。
 * 瞄准时点建筑只当作选目标，绝不会选中建筑或打开它（巡逻瞄准同理）。按住 Shift / 多步模式时放完不退出，可以连着点。
 */
public final class ControlTargeting {
    /** 正在瞄准什么。 */
    enum Mode { NONE, SKILL, PATROL }

    static Mode mode = Mode.NONE;
    /** 技能的 key、目标类型、施法距离、颜色。 */
    static String skillKey = "";
    static TargetType target = TargetType.NONE;
    static double range;
    static int color = 0xFFB07CFF;
    /** 是建筑在放技能（选中的是建筑）。 */
    static boolean byBuildings;
    /** 准星的样子（点技能时设置；巡逻用十字）。 */
    static String reticle = com.gaodynasty.gdynworld.api.script.Fx.RETICLE_BRACKETS;
    /** 开始瞄准的时间（准星动画用）。 */
    static long aimStart;
    /** 光标下的地面点（屏幕每帧更新，画范围圈用）。 */
    @Nullable
    static Vec3 cursorGround;
    /** 正在瞄准的技能的模式（←/→ 切换），没有模式就是空列表。 */
    static List<String> modes = List.of();
    /** 每个技能上次用的模式（这一局游戏里记着）。 */
    private static final java.util.Map<String, String> LAST_MODE = new java.util.HashMap<>();

    /** 当前选的模式 id（没有模式就是空字符串）。 */
    static String currentMode() {
        if (modes.isEmpty()) {
            return "";
        }
        String m = LAST_MODE.get(skillKey);
        return m != null && modes.contains(m) ? m : modes.get(0);
    }

    /** ←/→：换到上一个 / 下一个模式。返回有没有换（没有模式时不吃这个键）。 */
    static boolean cycleMode(int step) {
        if (mode != Mode.SKILL || modes.size() < 2) {
            return false;
        }
        int i = Math.max(0, modes.indexOf(currentMode()));
        LAST_MODE.put(skillKey, modes.get(Math.floorMod(i + step, modes.size())));
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.4F));
        return true;
    }

    /** 当前模式的显示名（语言键 effect.<脚本>.<技能>.mode.<id>）。 */
    static Component modeName() {
        Component ask = SelectionSession.askModeName(currentMode());
        if (ask != null) {
            return ask;
        }
        return Component.translatable("effect." + skillKey + ".mode." + currentMode());
    }

    private ControlTargeting() {}

    public static boolean armed() {
        return mode != Mode.NONE;
    }

    static void cancel() {
        mode = Mode.NONE;
        SelectionSession.cancel();
    }

    /** 选择树的一个节点：按节点的种类瞄准（结果交给选择会话）。 */
    static void armForSelection(String key, TargetType type, List<String> nodeModes, int skillColor, boolean buildings,
                                double nodeRange) {
        skillKey = key;
        modes = nodeModes;
        mode = Mode.SKILL;
        aimStart = net.minecraft.Util.getMillis();
        target = type;
        range = nodeRange;
        color = skillColor != 0 ? skillColor : 0xFFB07CFF;
        byBuildings = buildings;
    }

    /** 点了一个技能：有选择树的走选择会话，否则按单目标瞄准。 */
    static void begin(String key, TargetType type, double skillRange, int skillColor, boolean buildings, List<String> skillModes,
                      net.minecraft.nbt.CompoundTag selection) {
        if (!selection.isEmpty()) {
            SelectionSession.begin(key, selection, buildings, skillColor, skillRange);
            return;
        }
        begin(key, type, skillRange, skillColor, buildings, skillModes);
    }

    static void armPatrol() {
        mode = Mode.PATROL;
        reticle = com.gaodynasty.gdynworld.api.script.Fx.RETICLE_CROSS;
        aimStart = net.minecraft.Util.getMillis();
        color = com.gaodynasty.gdynworld.internal.npc.task.PatrolTask.COLOR;
        target = TargetType.POINT;
        range = 0;
    }

    /** 点了一个技能：不用选目标的马上放，要选的进入瞄准。 */
    static void begin(String key, TargetType type, double skillRange, int skillColor, boolean buildings, List<String> skillModes) {
        SelectionSession.cancel();   // 正在答询问或别的选择树：当取消
        skillKey = key;
        modes = skillModes;
        if (!type.needsAim() && skillModes.size() < 2) {
            send(key, buildings, type, Vec3.ZERO, -1, null);
            return;
        }
        // 要选目标，或者有几种模式要选（无目标但有模式的：左键确认放）。
        mode = Mode.SKILL;
        aimStart = net.minecraft.Util.getMillis();
        target = type;
        range = skillRange;
        color = skillColor != 0 ? skillColor : 0xFFB07CFF;
        byBuildings = buildings;
    }

    /**
     * 左键确认。{@code hovered} 是光标下的单位（可能 null），{@code building} 是光标下的建筑，{@code ground} 是光标下的地面点。
     * 返回 true 表示处理了这次点击（不管成没成功）。
     */
    static boolean confirm(@Nullable Entity hovered, @Nullable ClientBuildings.View building, @Nullable Vec3 ground) {
        if (mode == Mode.PATROL) {
            if (ground != null) {
                ControlCommands.patrol(ground);
            }
            if (!ControlCommands.queued()) {
                cancel();
            }
            return true;
        }
        if (mode != Mode.SKILL) {
            return false;
        }
        if (SelectionSession.active()) {
            return SelectionSession.pick(hovered, building, ground);   // 选择树：交给会话
        }
        Vec3 pos = ground;
        int entity = -1;
        UUID buildingId = null;
        switch (target) {
            case UNIT -> {
                if (!(hovered instanceof LivingEntity)) {
                    ControlToasts.local("fail.gdynworld.need_unit");
                    return true;
                }
                entity = hovered.getId();
                pos = hovered.position();
            }
            case BUILDING -> {
                if (building == null) {
                    ControlToasts.local("fail.gdynworld.need_building");
                    return true;
                }
                buildingId = building.id();
                pos = Vec3.atCenterOf(building.bounds().getCenter());
            }
            case NONE -> pos = Vec3.ZERO; // 无目标、有模式：哪里点都行
            case POINT, BUILDING_OR_POINT, CHUNK -> {
                if (building != null && target == TargetType.BUILDING_OR_POINT) {
                    buildingId = building.id(); // 「建筑或地点」点在建筑上：服务端取它的入口
                    pos = Vec3.atCenterOf(building.bounds().getCenter());
                }
                if (pos == null) {
                    ControlToasts.local("fail.gdynworld.need_point");
                    return true;
                }
            }
            default -> {
            }
        }
        send(skillKey, byBuildings, target, pos, entity, buildingId);
        if (target != TargetType.NONE) {
            ControlWorldMarkers.ping(pos);
        }
        if (!ControlCommands.queued()) {
            cancel();
        }
        return true;
    }

    private static void send(String key, boolean buildings, TargetType type, Vec3 pos, int entity, @Nullable UUID building) {
        List<Integer> ids = buildings ? List.of() : cap(ControlSelection.ids());
        List<UUID> bs = buildings ? ControlSelection.buildingViews().stream().map(ClientBuildings.View::id).limit(ScriptNet.MAX_WATCH).toList() : List.of();
        ControlCommands.sendOrder(new ScriptNet.CastPayload(key, ids, bs, (byte) type.ordinal(), pos, entity,
                building != null ? building : ScriptNet.CastPayload.NONE, currentMode()));
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    private static List<Integer> cap(List<Integer> ids) {
        return ids.size() > ScriptNet.MAX_WATCH ? ids.subList(0, ScriptNet.MAX_WATCH) : ids;
    }

    /** 瞄准时这个技能接不接受建筑当目标（决定指着建筑时显示什么）。 */
    static boolean acceptsBuilding() {
        // 只有「要选建筑」的技能才管建筑；选位置的一律当没有建筑。
        return mode == Mode.SKILL && (target == TargetType.BUILDING || target == TargetType.BUILDING_OR_POINT);
    }

    /** 瞄准时指着建筑的提示。 */
    static Component buildingLabel(ClientBuildings.View view) {
        var t = ClientBuildings.type(view.typeId());
        Component name = t != null ? t.displayName() : Component.literal(view.typeId().getPath());
        if (mode == Mode.PATROL) {
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".aim.patrol_building", name);
        }
        if (SelectionSession.asking()) {
            return name;   // 行为树的询问：只显示建筑名
        }
        return Component.translatable("gui." + GdynWorld.MOD_ID + ".aim.skill_building",
                com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillName(skillKey), name);
    }

    /** 光标旁的提示（瞄准中一直显示）。 */
    static Component hint() {
        Component sel = SelectionSession.hint();
        if (sel != null) {
            return sel;
        }
        if (mode == Mode.PATROL) {
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".aim.patrol");
        }
        return Component.translatable("gui." + GdynWorld.MOD_ID + ".aim.skill." + target.name().toLowerCase(java.util.Locale.ROOT),
                com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillName(skillKey));
    }

    /** 画范围圈用：离光标最近的那个施法者。 */
    @Nullable
    static GdynNpc rangeCaster(@Nullable Vec3 cursor) {
        if (mode != Mode.SKILL || range <= 0 || byBuildings) {
            return null;
        }
        GdynNpc best = null;
        double bestD = Double.MAX_VALUE;
        for (GdynNpc npc : ControlSelection.npcs()) {
            double d = cursor != null ? npc.position().distanceToSqr(cursor) : 0;
            if (d < bestD) {
                bestD = d;
                best = npc;
            }
        }
        return best;
    }
}
