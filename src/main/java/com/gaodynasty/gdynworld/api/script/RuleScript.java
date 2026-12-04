package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.MinecraftServer;

/**
 * 规则脚本：改全局规则（你可以叫它世界脚本）。全服一份宿主，优先级最高：它的钩子和改写对所有 NPC、建筑生效，
 * 排在维度、建筑、NPC 脚本的外层。数据列（{@code NpcData.register}）、阵营规则、默认玩法一般都写在这里。
 */
public abstract class RuleScript extends ScriptBase {
    /** 挂上时调用（服务器启动、重载、第一次启用）。 */
    public void onAttach(MinecraftServer server) {}

    /** 卸下时调用（重载、停用、服务器关闭）。 */
    public void onDetach(MinecraftServer server) {}

    /**
     * 每次玩家下令前调：可以改入队方式、加修饰（比如「Shift 追加时自动加上攻击移动」）。好几个规则脚本按优先级依次改。
     */
    public Command prepareCommand(Command command) {
        return command;
    }

    /**
     * 建造资格：这个玩家（他的阵营）现在能不能放这种建筑（科技没研究、阵营条件不够……）。不行就 {@code Usable.disabled("语言键")}，
     * 建造菜单显示原因，提交时也复核。好几个规则脚本有一个说不行就不行。
     */
    public Usable buildable(net.minecraft.server.level.ServerPlayer player, com.gaodynasty.gdynworld.internal.building.BuildingType type) {
        return Usable.READY;
    }

    /** 只读的解锁查询：这一方（归属键）有没有解锁 {@code id}（科技、建筑、技能……）。战斗附属的科技树实现它。好几个规则脚本有一个说解锁就算。 */
    public boolean unlocked(String side, String id) {
        return false;
    }

    /** 寻路事件：一个移动节点开始寻路时调（带命令修饰），可以改这一次允许的动作和代价。好几个规则脚本按优先级依次改。 */
    public void onPath(PathRequest request) {}

    /**
     * 界面视图的数据：玩家打开（或正开着）界面 {@code viewId} 看 {@code target} 时，服务端按顺序问每个规则脚本，大家往 {@code out} 里填，
     * 再发给客户端由排版脚本（{@code ClientUi.panel}）排版。只填这个玩家该看的（先用 {@code Relation} 判断）。界面开着时大约每半秒问一次。
     */
    public void view(String viewId, net.minecraft.server.level.ServerPlayer player, ViewTarget target, ViewData out) {}

    /** NPC 死了（原版死亡流程之后、清理之前）：要不要留死亡记录（以后能复活）。好几个规则脚本有一个说留就留。默认不留。 */
    public boolean keepRecord(com.gaodynasty.gdynworld.internal.npc.GdynNpc npc, net.minecraft.world.damagesource.DamageSource source) {
        return false;
    }
}
