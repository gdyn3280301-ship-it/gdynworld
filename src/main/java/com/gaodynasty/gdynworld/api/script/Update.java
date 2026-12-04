package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 定时逻辑，交给脚本管理器调度：每隔 {@link #interval} 刻调用一次（不同实例自动错开，不会都挤在同一刻）。
 * <pre>{@code
 * @Update(interval = 20)                       // 每秒，每个 NPC 各一次
 * public void tick(GdynNpc npc) { ... }
 *
 * @Update(interval = 40, region = 4)            // 每 2 秒，每 4×4 区块的一片只有一个负责人运行，拿到这片所有挂了这个脚本的
 * public void area(List<GdynNpc> group) { ... }
 *
 * @Update(interval = 200, state = Update.State.BOTH)   // 住在建筑里的（数据状态）也算
 * public void slowRegen(NpcData npc) { npc.setHealth(npc.health() + 1); }
 * }</pre>
 * 方法参数：
 * <ul>
 *   <li>NPC 脚本，{@code state = ENTITY}（默认，只有在世界里的实体）：{@code (GdynNpc)}，有 {@code region} 时 {@code (List<GdynNpc>)}；</li>
 *   <li>NPC 脚本，{@code state = DATA}（只有住在建筑里的）或 {@code BOTH}（两种都要）：{@code (NpcData)}，有 {@code region} 时 {@code (List<NpcData>)}；</li>
 *   <li>建筑脚本：{@code (BuildingInstance)}，有 {@code region} 时 {@code (List<BuildingInstance>)}。</li>
 * </ul>
 * 方法可以在最后多收一个 {@code int deltaTime}：这个回调上次实际执行到这次隔了多少刻（降频、跳过的都算；第一次是配置的间隔）。
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Update {
    /** NPC 是实例化的实体，还是住在建筑里的存档数据。 */
    enum State {
        /** 只对世界里的 NPC 实体运行（默认）。 */
        ENTITY,
        /** 只对住在建筑里的 NPC（存档数据状态）运行。 */
        DATA,
        /** 两种都运行。 */
        BOTH
    }

    /** 间隔（刻，20 = 1 秒）。 */
    int interval() default 20;

    /**
     * 区域大小（区块边长）。0 = 每个各跑各的；大于 0 时，同一片 N×N 区块里挂了这个脚本的只有一个负责人运行，方法拿到这一片的全部成员。
     */
    int region() default 0;

    /** 条件方法名（参数和这个方法的单个元素一样，返回 boolean），不满足的跳过。 */
    String when() default "";

    /** 附近这么多格内没有玩家就休眠（不运行）。0 = 不管有没有人。 */
    double nearPlayers() default 0;

    /** NPC 脚本：对实体、存档数据还是两种都运行。建筑脚本忽略。 */
    State state() default State.ENTITY;

    /** 建筑脚本：只在建筑运作时运行。 */
    boolean whileWorking() default false;

    /**
     * 允许按逻辑 LOD 降到哪一档（{@link Lod}）：{@code OFF}（默认）照原间隔跑；{@code MEDIUM} 离玩家远时降频；
     * {@code HIGH} 再远（或这个维度没玩家）时暂停。降频、暂停跳过的刻会算进 {@code deltaTime}。
     */
    Lod lod() default Lod.OFF;
}
