package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.MobSpawnType;

import java.util.Locale;

/**
 * NPC 是怎么来的。带命名空间的 ID，附属可以自己起（{@link #of}）。原版途径（刷怪蛋、{@code /summon}、刷怪笼……）是
 * {@code minecraft:<原版类型>}，见 {@link #vanilla}。
 */
public record SpawnReason(String id) {
    /** 玩家命令或 OP 操作（粘贴、命令）。 */
    public static final SpawnReason COMMAND = new SpawnReason("lordera:command");
    /** 从 NPC 复制库放出。 */
    public static final SpawnReason LIBRARY = new SpawnReason("lordera:library");
    /** 脚本直接生成。 */
    public static final SpawnReason SCRIPT = new SpawnReason("lordera:script");
    /** 召唤（小弟、分身、幻影）。 */
    public static final SpawnReason SUMMON = new SpawnReason("lordera:summon");
    /** 从墓档复活。 */
    public static final SpawnReason REVIVE = new SpawnReason("lordera:revive");
    /** 建筑产出（直接住进去，或者从里面出来）。 */
    public static final SpawnReason BUILDING = new SpawnReason("lordera:building");
    /** 只有数据的 NPC 被放进世界（{@link NpcData#materialize}）。 */
    public static final SpawnReason MATERIALIZE = new SpawnReason("lordera:materialize");

    /** 按包里的刷怪规则自然刷出来（{@code spawns/}）。 */
    public static final SpawnReason NATURAL = new SpawnReason("lordera:natural");
    /** 随包里的野外结构生成的驻守（{@code structures/}）。 */
    public static final SpawnReason STRUCTURE = new SpawnReason("lordera:structure");

    public static SpawnReason of(String id) {
        return new SpawnReason(id);
    }

    public static SpawnReason vanilla(MobSpawnType type) {
        return new SpawnReason("minecraft:" + type.name().toLowerCase(Locale.ROOT));
    }

    public boolean isVanilla() {
        return id.startsWith("minecraft:");
    }
}
