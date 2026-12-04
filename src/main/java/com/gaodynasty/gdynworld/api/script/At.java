package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * 编译期改写的位置：{@link #call} 按调用的方法定位（{@code "Tasks.follow(Path)"}），{@link #step} 按别的脚本用
 * {@code Step.mark} 声明的稳定步骤 ID 定位，{@link #ordinal} 是同样的调用出现多次时第几个（从 0 开始，-1 表示必须唯一）。
 * 都不写就是整个方法。
 */
@Retention(RetentionPolicy.RUNTIME)
public @interface At {
    String call() default "";

    String step() default "";

    int ordinal() default -1;
}
