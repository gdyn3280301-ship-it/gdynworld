package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 脚本的挂载规则（写在脚本类上，可以省略）。
 * <ul>
 *   <li>{@link #defaultOn}：默认启用。规则 / 维度脚本第一次出现时自动挂上一份（OP 关掉以后不会再自动挂回来）；
 *       NPC / 建筑脚本自动挂到每个 NPC / 这种建筑上。默认不启用，要用脚本法杖或命令挂。</li>
 *   <li>{@link #multi}：允许同一个宿主上挂多份。默认单开：再挂一次就是原来那份。多开时每份有自己的持久 ID，
 *       参数、冷却、状态各算各的，技能用 {@code 挂载ID:技能} 区分。</li>
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Script {
    boolean defaultOn() default false;

    boolean multi() default false;
}
