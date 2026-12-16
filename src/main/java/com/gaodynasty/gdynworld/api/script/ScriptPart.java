package com.gaodynasty.gdynworld.api.script;

/**
 * 组件的<b>可选</b>基类。组件不用声明自己是组件：脚本文件里写的类，只要里面有脚本的东西（参数句柄、{@code @Update}、钩子、
 * {@code @Action}、{@code @Button}、技能内部类、{@link Part}、{@code onAttach} / {@code processes} 这类方法），放进字段就是组件。
 * 继承这个类多的是：{@link #script()}、{@link #name()}、{@link #with}（不继承用 {@code Parts.scriptOf / nameOf / with}），参数读法少一次查表。
 * <p>
 * 组件：脚本里的一个字段，自带技能、参数、{@code @Update}、钩子和组件 ID（{@link Part}），挂脚本时跟着一起挂。
 * <pre>{@code
 * @Part(value = "mypack:ammo", implies = Parts.RANGED)
 * public class Ammo extends ScriptPart {
 *     static final Param.Int MAG = Param.integer("mag", 30);
 *     final int caliber;
 *     public Ammo(int caliber) { this.caliber = caliber; }
 *     @Update(interval = 20) public void tick(GdynNpc npc) { ... }
 *     @Effect(cooldown = 60) public class Reload extends Skill<GdynNpc> { ... }   // 外部类是组件，直接用它的字段
 * }
 *
 * public class Rifle extends NpcScript {
 *     final Ammo ammo = new Ammo(556);          // 字段名就是组件名：参数在面板上是 ammo.mag，存档按组件名分开
 * }
 * }</pre>
 * 同一个组件类可以在一个脚本里放好几份（各是各的参数），也可以组件里再放组件。
 * 组件也能声明供需（{@link #processes}），调度和脚本自己的一起收：做饭、饥饿、精力这类东西写成组件，谁要谁放一个。
 * 别的脚本按类型找：{@link Parts#part(net.minecraft.world.entity.LivingEntity, Class)}。
 */
public abstract class ScriptPart extends ParamHolder {
    private ScriptBase script;
    private String name = "";

    /** 所在的脚本。 */
    public final ScriptBase script() {
        return script;
    }

    /** 所在的脚本（按类型取，比如 {@code script(Rifle.class)}）。 */
    public final <S> S script(Class<S> type) {
        return type.cast(script);
    }

    /** 组件名：字段名，组件里的组件是 {@code 外层.里层}。 */
    public final String name() {
        return name;
    }

    /** 脚本挂上时（在脚本自己的 onAttach 之后）。{@code owner}：NPC、建筑、服务器、维度或区块。 */
    public void onAttach(Object owner) {}

    /** 脚本摘掉时（在脚本自己的 onDetach 之后）。 */
    public void onDetach(Object owner) {}

    /**
     * 这个组件的转换（供需，见 {@link Process}）：在建筑脚本里 {@code owner} 是建筑，在 NPC 脚本里是 NPC。
     * 转换 ID 自动加上组件名（{@code kitchen.meal}），同一个组件类放两份也不会撞。在别的脚本种类里不调。
     */
    public void processes(Object owner, Processes out) {}

    /** 供脚本引擎内部使用。 */
    public final void bindEngine(ScriptBase script, String name) {
        this.script = script;
        this.name = name;
    }
}
