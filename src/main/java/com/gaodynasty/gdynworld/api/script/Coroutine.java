package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 协程方法：方法体里可以调 {@link Co} 的挂起函数（{@code await}、{@code sleep}、{@code waitUntil}、{@code nextTick}），
 * 编译时改写成状态机。调用这个方法不执行方法体，只造出协程：
 * <ul>
 *   <li>返回 {@code Node} / {@code Behavior<A>} 的得到一个行为树节点，交给 {@code Orders.order}、技能的 {@code task}、{@code Co.await} 等；</li>
 *   <li>返回 {@code void} 的可作为调度入口。协程内可直接调用另一个有注解的方法并取得返回值，也可用 {@link Co#async} 启动并行等待的子任务。</li>
 * </ul>
 * 挂起调用前面不能有算了一半的表达式：{@code int v = await(x);}、静态方法的实参 {@code Foo.bar(await(x))} 可以；
 * {@code a() + await(x)}、实例方法的实参 {@code obj.foo(await(x))}（{@code obj} 已经算好了）不行，先赋给局部变量。编译时会指出行号。
 * lambda、匿名类、{@code synchronized} 里不能挂起；{@code finally} 里挂起在取消时不会再等。
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface Coroutine {
    /** 可以存档（只对 {@link Coroutines#launch} 的有用，方法必须是 static，跨挂起点的局部变量限可存档类型）。 */
    boolean persist() default false;

    /** 脚本热重载或读档后方法的形状变了（挂起点、局部变量变了）怎么办。 */
    Reload onReload() default Reload.CANCEL;

    enum Reload {
        /** 取消（{@code finally} 照常执行）。 */
        CANCEL,
        /** 用当时的参数从头再跑一次。 */
        RESTART
    }
}
