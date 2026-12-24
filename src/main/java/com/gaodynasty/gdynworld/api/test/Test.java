package com.gaodynasty.gdynworld.api.test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 一条测试：{@code public void 名字(TestSite t)}，要等几刻的再标 {@code @Coroutine}。 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Test {
    /** 最多跑多少刻，超了算失败。 */
    int timeout() default 1200;

    /** 连跑几遍，每遍一块新场地。抓时好时坏的。 */
    int times() default 1;

    /** 场地大小（方块），以 {@code t.at(0, 0, 0)} 为中心。 */
    int sizeX() default 48;

    int sizeZ() default 48;

    /** 依次用这几个数各跑一遍，方法多收一个 {@code double}。调数值时一次看全。 */
    double[] values() default {};

    /** 要几个真的远程客户端（{@code run.py --guest}，现在最多一个）。没有 {@code --guest} 时跳过这条。 */
    int guests() default 0;

    /** 日志里出现本模组的 ERROR 也不算失败（专门测报错的）。 */
    boolean allowErrors() default false;
}
