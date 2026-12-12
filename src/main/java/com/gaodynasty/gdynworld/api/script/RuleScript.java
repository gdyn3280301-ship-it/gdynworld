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


    /**
     * 界面视图的数据：玩家打开（或正开着）界面 {@code viewId} 看 {@code target} 时，服务端按顺序问每个规则脚本，大家往 {@code out} 里填，
     * 再发给客户端由排版脚本（{@code ClientUi.panel}）排版。只填这个玩家该看的（先用 {@code Relation} 判断）。界面开着时大约每半秒问一次。
     */
    public void view(String viewId, net.minecraft.server.level.ServerPlayer player, ViewTarget target, ViewData out) {}

    /**
     * 界面上点了一个操作（客户端 {@code ClientViews.act(viewId, action)}，比如 I 详情里锁定职业）。服务端已经查过距离；
     * 权限自己判断（{@code Relation}）。处理完引擎马上回一份新数据。
     */
    public void viewAction(String viewId, net.minecraft.server.level.ServerPlayer player, ViewTarget target, String action) {}

    /** NPC 死了（原版死亡流程之后、清理之前）：要不要留死亡记录（以后能复活）。好几个规则脚本有一个说留就留。默认不留。 */
    public boolean keepRecord(com.gaodynasty.gdynworld.internal.npc.GdynNpc npc, net.minecraft.world.damagesource.DamageSource source) {
        return false;
    }

    /**
     * 改配方：数据包加载完（包括 {@code /reload}）、脚本重载后，按脚本顺序调一次。每次都从数据包原来的配方重新算，见 {@link RecipeEdits}。
     */
    public void recipes(RecipeEdits recipes) {}

    /** 改标签：时机同 {@link #recipes}，见 {@link TagEdits}。 */
    public void tags(TagEdits tags) {}

    /** 每次掉落（怪物、箱子、方块、钓鱼……）：战利品表算完以后改掉落，见 {@link LootEdit}。只有写了它的脚本才会被调。 */
    public void loot(LootEdit loot) {}
}
