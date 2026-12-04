package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 参数面板上的一个按钮：写在脚本的方法上，方法参数是所属者（GdynNpc / BuildingInstance），点了就调用它。
 * <pre>{@code
 * @Button(when = "hasStock")
 * public void sellAll(BuildingInstance b) { ... }
 * }</pre>
 * 显示的名字是语言键 {@code param.<脚本名>.<方法名>}（或者写 {@link #label}）。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Button {
    String label() default "";

    /** 条件方法名（返回 {@link Usable}）：{@code disabled} 变灰点不了，{@code hidden} 不显示。 */
    String when() default "";

    int order() default 0;
}
