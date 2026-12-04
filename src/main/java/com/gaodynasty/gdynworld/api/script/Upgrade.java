package com.gaodynasty.gdynworld.api.script;

import java.util.List;

/**
 * 建筑的一个升级：稳定 ID、依赖（先完成哪些升级）、显示名（语言键）。建筑脚本在 {@code BuildingScript.upgrades} 里列出来。
 * 只改玩法的（职位容量、技能、配方、产能）脚本自己读 {@code building.hasUpgrade(id)}；改结构的再重写
 * {@code BuildingScript.upgradeShape} 返回相对基础蓝图的格位变化。
 */
public record Upgrade(String id, List<String> requires, String name) {
    public static Upgrade of(String id, String... requires) {
        return new Upgrade(id, List.of(requires), "upgrade." + id.replace(':', '.'));
    }

    public Upgrade name(String langKey) {
        return new Upgrade(id, requires, langKey);
    }
}
