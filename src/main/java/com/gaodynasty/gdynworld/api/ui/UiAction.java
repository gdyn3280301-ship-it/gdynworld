package com.gaodynasty.gdynworld.api.ui;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标在 {@link UiSession} 的方法上，客户端界面就能叫它。第一个参数是 {@code ServerPlayer}，
 * 后面最多 8 个：{@code boolean int long float double String List<String> List<Integer>}，类型要和客户端发的一样。
 * <p>参数是玩家发来的，不可信：价格、库存、权限在方法里自己查。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface UiAction {}
