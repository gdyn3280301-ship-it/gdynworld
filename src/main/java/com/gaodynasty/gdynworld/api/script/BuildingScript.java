package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * 建筑脚本基类。脚本以类名命名，用脚本法杖挂到建筑类型上，同类型的每座建筑各有一个实例。引擎只调用已重写的回调。
 */
public abstract class BuildingScript extends ScriptBase {
    /** 脚本挂载时调用，读档或重载后也会调用。 */
    public void onAttach(ServerLevel level, BuildingInstance building) {}

    /** 脚本卸下、重载，或建筑被移除、放弃时调用。 */
    public void onDetach(ServerLevel level, BuildingInstance building) {}

    /** 每个服务端游戏刻调用。周期性操作优先使用带间隔的被动 {@link Effect}。 */
    public void onTick(ServerLevel level, BuildingInstance building) {}

    /** 建筑开始运作时调用，例如首次建成或修复完成。 */
    public void onWorking(ServerLevel level, BuildingInstance building) {}

    /** 建筑停止运作时调用，例如损坏低于门槛或开始拆除。 */
    public void onBroken(ServerLevel level, BuildingInstance building) {}

    /** 判断 NPC 是否允许进入这座建筑（在「哪一方能住」之后再问）。 */
    public boolean canResidentEnter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        return true;
    }

    /**
     * 哪一方的 NPC 能住进来。默认 {@link Use#SELF}：只有这座建筑自己这一方（无主的建筑谁都能住）。
     * 比如中立的旅馆可以返回 {@link Use#ANYONE}。好几个脚本说法不同时取最宽的。
     */
    /** 这座建筑的职位（岗位）表。几个脚本取并集。内置的 core:BuildingBasics 给有住房的建筑一个「住户」职位。 */
    /** 这座建筑能做的升级（带依赖）。几个脚本取并集。 */
    public java.util.List<Upgrade> upgrades(BuildingInstance building) {
        return java.util.List.of();
    }

    /**
     * 结构升级的形状（只读）：相对基础蓝图原点、没旋转的坐标 → 新方块（空气 = 拆掉这一格）。没有结构变化返回空表。
     * 核心负责旋转、占地和冲突校验，生成施工差量；修复时按已完成的升级合成结构。
     */
    public java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> upgradeShape(BuildingInstance building, String upgradeId) {
        return java.util.Map.of();
    }

    /**
     * 完整度：一个格位的得分（默认现在的方块算这个格位就 1，不然 0）。重写它可以给近似的方块部分分、给关键格位加权。
     * 满分按「现在的方块就是预期的方块」算（{@code current == expected} 时的得分），所以加权的格位满分也跟着变。
     */
    public double matches(BuildingInstance building, net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState expected,
                          net.minecraft.world.level.block.state.BlockState current) {
        return com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, expected) ? 1.0 : 0.0;
    }

    public java.util.List<Role> roles(BuildingInstance building) {
        return java.util.List.of();
    }

    public Use residents(BuildingInstance building) {
        return Use.SELF;
    }

    /** 能不能被敌人袭扰（把住户吓出来）。默认能；比如要塞、地堡可以返回 false。 */
    public boolean harassable(BuildingInstance building) {
        return true;
    }

    /** NPC 入住时调用，此时它以存档数据的形式保存。 */
    public void onResidentEnter(ServerLevel level, BuildingInstance building, CompoundTag resident) {}

    /** 住户离开时调用，此时它已恢复为实体。 */
    public void onResidentLeave(ServerLevel level, BuildingInstance building, Entity resident) {}

    // ---- 转换（需求和供给合在一起；状态变了才重算） ----

    /**
     * 这座建筑的转换：吃什么出什么、想做几次、怎么来怎么走（见 {@link Process}）。只有输入就是纯需求，没有输入就是纯供给，
     * 写了 {@code ticks} 的是在这里做的生产。谁去拿、从哪拿由调度决定。依赖库存、住户这些会通知的状态时不用管刷新，
     * 依赖别的（时间、天气）时自己调 {@code SupplyDemand.touch}。
     */
    public void processes(BuildingInstance building, Processes out) {}

    /**
     * 这座建筑仓储里的物品要不要给别人拿（默认要：仓库、能源站的产出都可以被搬走）。
     * 食堂的食物这种「自己要用的」返回 false，就不会被搬走。
     */
    public boolean shareStorage(BuildingInstance building) {
        return true;
    }

    // ---- 界面 ----

    /**
     * 这座建筑的自定义条（单位面板、建筑窗口里显示），用来表示冷却表示不了的属性，比如「能量 37/100」。
     * 有人看着这座建筑时大约每 0.2 秒调用一次，里面别做重活。
     */
    public java.util.List<Bar> bars(BuildingInstance building) {
        return java.util.List.of();
    }

    /**
     * 住户头像外的进度环（比如升级台：每个人各自的进度）。返回 null 不显示。多个脚本都返回时，按挂载顺序取第一个。
     * {@code resident} 是这个住户的存档数据（{@code getUUID("UUID")}、{@code getPersistentData} 存的在 "NeoForgeData" 里）。
     */
    @org.jetbrains.annotations.Nullable
    public Ring residentRing(BuildingInstance building, CompoundTag resident) {
        return null;
    }

    /**
     * 住户在建筑里待的位置（玩家离得近时，用 NPC 模型把住户画在这里）。按住户顺序一人一个，位置不够的不画。
     * 坐标是蓝图里的相对坐标，建筑转了方向会自动跟着转。
     */
    public java.util.List<Spot> residentSpots(BuildingInstance building) {
        return java.util.List.of();
    }
}
