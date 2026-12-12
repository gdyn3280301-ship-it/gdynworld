package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.phys.Vec3;

/**
 * 移动方式的适配器：移动子树（{@code Moves.goTo}、跟随）只问它「怎么找路、怎么动、算不算到了、下一段去哪」，不直接碰原版导航。
 * 换移动方式就是给 NPC 换一个适配器（{@link MoveModes#set}），移动树、攻击、技能接近、送货都不用改。
 * <p>
 * 内置两种（都套原版）：
 * <ul>
 *   <li>{@code lordera:ground}：原版地面导航 + 原版 {@code MoveControl}，加清路和垫方块，按走法开门、游泳；</li>
 *   <li>{@code lordera:fly}：原版 {@code FlyingPathNavigation} + {@code FlyingMoveControl}，无重力，三维距离，不挖不垫。</li>
 * </ul>
 * 自己写一种：实现这个接口，{@link MoveModes#register} 登记（比如游泳生物、挖地道、贴墙爬）。只有 {@link #id}、{@link #pathTo}、
 * {@link #idle}、{@link #stop}、{@link #steer} 必须写，其余默认按三维直线算。
 */
public interface MoveMode {
    /** 稳定 ID（存档里存它）。 */
    String id();

    /** 换成这种方式时：装上它的导航和移动控制、改重力之类。 */
    default void enter(GdynNpc npc) {}

    /** 换走时：撤掉 {@link #enter} 做的。 */
    default void exit(GdynNpc npc) {}

    /** 把这一次的走法（{@code lordera:move/rules} 改完的 {@link PathRequest}）套到导航上：能不能挖、垫、开门。寻路代价由移动树统一套原版的。 */
    default void apply(GdynNpc npc, PathRequest request) {}

    /** 朝一个点找路并开始走（{@code accuracy}：离终点多近算到，原版的参数）。找到了返回 true。 */
    boolean pathTo(GdynNpc npc, Vec3 goal, int accuracy, double speed);

    /** 当前这段路走完了（或者没有路）。 */
    boolean idle(GdynNpc npc);

    /** 停下（清掉当前路径）。 */
    void stop(GdynNpc npc);

    /** 不寻路，直接朝一个点挪（最后一小段）。 */
    void steer(GdynNpc npc, Vec3 to, double speed);

    /** 路上要不要动手（挖障碍、垫方块）：仲裁给了手才放行。返回这一刻是不是正在动手。不会动手的方式返回 false。 */
    default boolean hands(GdynNpc npc, boolean granted) {
        return false;
    }

    /** 离目标还有多远（看有没有进展）。 */
    default double remaining(GdynNpc npc, Vec3 target) {
        return npc.position().distanceTo(target);
    }

    /** 到了没有：{@code reach > 0} 是「够得着就行」，0 是走到那个点。 */
    default boolean arrived(GdynNpc npc, Vec3 target, double reach) {
        double d = npc.position().distanceTo(target);
        return reach > 0 ? d <= reach + 0.5 : d < 0.4;
    }

    /** 能不能不找路、直接挪过去（最后一小段）。 */
    default boolean canSteer(GdynNpc npc, Vec3 target) {
        return npc.position().distanceTo(target) < 2.0
                && npc.level().noCollision(npc, npc.getBoundingBox().expandTowards(target.subtract(npc.position())));
    }

    /** 太远时这一段先去哪（原版寻路范围有限，远的分段找）。默认沿直线截一段。 */
    default Vec3 leg(GdynNpc npc, Vec3 target, double maxLeg) {
        Vec3 d = target.subtract(npc.position());
        double len = d.length();
        return len <= maxLeg ? target : npc.position().add(d.scale(maxLeg / len));
    }

    /** 移动占哪些身体部位（默认腿）。 */
    default long body() {
        return BodyParts.LEGS.bit();
    }
}
