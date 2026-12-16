package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 组件的 ID 和上级：挂着这个组件的实体就「有这个组件」（{@link Parts#has}），也算有它的上级。
 * 组件 ID 和技能、脚本的标签是同一套（{@link Parts}）：标签就是不带行为的组件。{@code implies = Parts.RANGED} 之后，按「攻击」筛也筛得到。
 * 不写这个注解的组件也能按类型找（{@link Parts#part}），只是没有 ID。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Part {
    /** 组件 ID（附属带命名空间）。 */
    String value();

    /** 上级（它也算这些），第一次加载时登记进 {@link Parts}。 */
    String[] implies() default {};

    /** 显示名的语言键（空 = 按 {@code part.<命名空间>.<路径>}）。 */
    String lang() default "";
}
