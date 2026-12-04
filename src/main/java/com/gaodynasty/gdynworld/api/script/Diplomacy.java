package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.faction.Factions;
import net.minecraft.server.MinecraftServer;

/**
 * 外交积分：每一对阵营一个分数（-100～100），关系由分数推出：小于等于 -30 敌对，大于等于 30 同盟，中间中立。
 * 新的一对默认 -50（敌对）。阵营用归属键（{@code npc.ownerKey()}、{@code building.ownerKey(...)}）。计分规则由战斗附属的规则脚本写。
 */
public final class Diplomacy {
    private Diplomacy() {}

    public static int score(MinecraftServer server, String a, String b) {
        return Factions.get(server).score(a, b);
    }

    public static void set(MinecraftServer server, String a, String b, int score) {
        Factions.get(server).setScore(a, b, score);
    }

    public static void add(MinecraftServer server, String a, String b, int delta) {
        Factions.get(server).addScore(a, b, delta);
    }

    public static Relation relation(MinecraftServer server, String a, String b) {
        return Factions.get(server).relation(a, b);
    }
}
