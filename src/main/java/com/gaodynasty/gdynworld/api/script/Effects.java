package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * 直接调用效果（{@code @Effect}）：调度器、任务里套任务、世界脚本用，带好参数直接执行，
 * <b>不走选择树、不查阵营权限</b>（这些只管玩家提交）。只有服务端代码能调，不开放到网络。
 * <p>
 * {@code charge = true} 时照常检查冷却和消耗、成功才扣；{@code false} 时都不管（调度派的活不占玩家的技能冷却）。
 * <pre>{@code
 * Node t = Effects.task(npc, "Smith.Forge", SkillTarget.none(npc.position()), false);
 * if (t != null) npc.runConcurrent(t, Autonomy.WORK);          // 或者交给任务、排进队列
 * String why = Effects.cast(level, forge, "Forge.Smelt", SkillTarget.none(center), true);
 * }</pre>
 * 效果的键是「脚本名.技能名」（和按钮、语言键一样）。
 */
public final class Effects {
    private Effects() {}

    /** NPC 的效果包成任务（要走过去、要占身体部位的都在里面）。没有这个效果返回 null。 */
    @Nullable
    public static Node task(GdynNpc npc, String key, SkillTarget target, boolean charge) {
        return ScriptRuntime.effectTask(npc, key, target, charge);
    }

    /** 建筑的效果当场放，要做一会儿的排进建筑自己的命令区。不行返回原因（语言键），放了返回 null。 */
    @Nullable
    public static String cast(ServerLevel level, BuildingInstance building, String key, SkillTarget target, boolean charge) {
        return ScriptRuntime.effectCast(level, building, key, target, charge);
    }
}
