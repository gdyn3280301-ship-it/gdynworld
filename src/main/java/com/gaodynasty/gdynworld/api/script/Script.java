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
 *   <li>{@link #tags}：脚本的类型标签（{@code "debuff"}、{@code "buff"}、{@code "control"}、{@code "fire"}……，随便起），
 *       挂载仲裁和 {@code Mounts.withTag} 按它查（比如净化去掉全部 debuff、免疫控制的拒绝带 control 的）。</li>
 *   <li>{@link #cancels}：抵消。动态挂这个脚本时，NPC 身上已经挂着、带这些标签的脚本被摘掉，这次挂载也不生效（两边一起没了，
 *       比如「冰冻」{@code cancels = "fire"}，挂到燃烧的 NPC 上就是灭火）；反过来已经挂着的脚本声明抵消新来的标签也一样。
 *       这是挂载仲裁最里面的内置规则，脚本钩子可以在外面改（见 {@code MountEdit}）。</li>
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Script {
    boolean defaultOn() default false;

    boolean multi() default false;

    String[] tags() default {};

    String[] cancels() default {};

    /** 在脚本挂载编辑器中隐藏（适合纯注册物品/方块的脚本）。 */
    boolean hidden() default false;
}
