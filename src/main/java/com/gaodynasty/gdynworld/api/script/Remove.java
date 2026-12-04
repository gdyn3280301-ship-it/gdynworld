package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 编译期改写：跳过别的脚本里的一条语句（连同它的参数求值）。只接受能单独去掉的语句（单独一行的方法调用）；
 * 调用的结果有人用的地方要用 {@link Replace}。
 * <pre>{@code
 * @Remove(value = "core:Move#move", at = @At(call = "Fx.play(GdynNpc,String)"))
 * void quiet(GdynNpc npc) {}                       // 绑定着就一直去掉
 *
 * @Remove(value = "core:Move#move", at = @At(call = "Fx.play(GdynNpc,String)"))
 * boolean quietAtNight(GdynNpc npc) { return npc.level().isNight(); }   // 返回 true 才去掉
 * }</pre>
 * 同一位置上 {@code Replace} 和 {@code Remove} 只有优先级最高的一个生效。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Remove {
    String value();

    At at();

    int priority() default 0;
}
