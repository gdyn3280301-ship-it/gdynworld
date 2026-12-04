package com.gaodynasty.gdynworld.api.script;

/**
 * 只读的解锁查询（科技、建筑、技能……）：问规则脚本（战斗附属的科技树实现 {@code RuleScript.unlocked}）。
 * 别的脚本用它决定开不开技能、能不能建：{@code if (Unlocks.has(npc.ownerKey(), "lordera_combat:recruit")) ...}。
 */
public final class Unlocks {
    private Unlocks() {}

    /** 这一方（归属键）解锁了没有。 */
    public static boolean has(String side, String id) {
        return com.gaodynasty.gdynworld.internal.script.ScriptRuntime.unlocked(side, id);
    }
}
