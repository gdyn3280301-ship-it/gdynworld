package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 钩子 / 改写操作：包住目标：方法参数 (宿主, Orig)，用 {@code orig.call()} 调下一层（可以 {@code orig.call(新参数...)} 换参数），也可以不调。
 * <p>
 * {@link #value} 是目标：
 * <ul>
 *   <li>不带 {@code #} 的是宿主自己的原版回调，比如 NPC 脚本里的 {@code @Around("hurt")}（{@code LivingEntity.hurt}）。重载用 {@link #params} 区分。</li>
 *   <li>{@code 脚本ID#方法} 是改写别的脚本（编译期改写），配合 {@link #at} 定位到方法里的调用点或步骤。</li>
 * </ul>
 * 同一个目标上的多个钩子按优先级排：宿主种类（规则 &gt; 维度 &gt; 建筑 / NPC）→ 来源（外置 &gt; 附属 &gt; 本体）→ {@link #priority} → 挂载顺序。
 * 优先级高的在外层。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Around {
    String value();

    /** 目标方法的参数类型（重载时用来区分）。 */
    Class<?>[] params() default {};

    int priority() default 0;

    /** 改写别的脚本时，方法里的位置（不写就是整个方法）。 */
    At at() default @At;
}
