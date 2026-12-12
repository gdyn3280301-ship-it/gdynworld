package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 预告的打击范围。同一个形状既是客户端画的、AI 判断「是不是打我」的，也是落地时 {@link Intent#hits()} 算命中的，三者不会对不上。
 * 内置的在 {@link IntentShapes}；自己写一个就实现这个接口，客户端用 {@code ClientIntents.shape(kind, ...)} 登记同一个 {@link #kind} 怎么画。
 * <p>
 * {@code at} 是预告的位置（跟着实体的是实体脚下），{@code dir} 是朝向（单位向量，线、扇形用；没给朝向是施放者看的方向）。
 */
public interface IntentShape {
    /** 种类 ID，客户端按它找画法（{@code "lordera:circle"}、{@code "mymod:cross"}）。 */
    String kind();

    /** 同步给客户端的参数（画的时候用；内置的是 {@code [a, b, 往下, 往上]}）。 */
    float[] params();

    /** 范围的包围盒（世界坐标）：找可能被打到的实体先按它粗筛。 */
    AABB bounds(Vec3 at, Vec3 dir);

    /** 这个碰撞箱被打到没有。 */
    boolean hits(Vec3 at, Vec3 dir, AABB box);
}
