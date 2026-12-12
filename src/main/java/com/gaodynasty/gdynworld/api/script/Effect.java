package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记技能：标在继承 {@link Skill} 的脚本内部类上，技能 ID 是类名（技能只有类这一种写法）。
 * <p>
 * 注解里的每一项都是 {@link Skill} 里同名方法的简写：写了这一项就用注解的值、<b>不再调用那个方法</b>；没写的调用方法（默认实现就是这里的默认值）。
 * 条件不写在注解里：谁能放写在选择树的根节点（{@code SelectionSpec.root().ownerCheck(...)}），目标条件写在节点上（{@code Select.units(..).where(...)}）。
 * 身体部位也不在这里：技能返回的节点自己声明。
 * {@code interval > 0} 表示被动技能，条件满足时每隔 {@code interval} 个游戏刻尝试触发。其余为主动技能，可通过指令施放，NPC 的主动技能会显示按钮。
 * <p>
 * 显示文本从脚本语言文件读取，名称键为 {@code effect.<Script>.<id>}，说明键为 {@code effect.<Script>.<id>.desc}。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Effect {
    /** 被动技能的触发间隔，单位为游戏刻。0 表示主动技能。 */
    int interval() default 0;

    /** 冷却上限（计时冷却就是游戏刻），填进技能属性 {@code lordera:cooldown} 的基础值。冷却怎么攒见 {@code Skill.cooled}。 */
    int cooldown() default 0;

    /** 消耗：从发动的 NPC 的数据列里扣（法力之类由附属注册）。都够才能放，生效时一起扣。 */
    Cost[] costs() default {};

    /**
     * 主动技能要选什么目标（默认不用选）。选到的在 {@link SkillTarget} 里。
     */
    TargetType target() default TargetType.NONE;

    /** 射程（格），填进技能属性 {@code lordera:range} 的基础值（外部可以加修饰）。0 表示不限距离。 */
    double range() default 0;

    /**
     * 目标在射程外时先走过去再放（默认）。写 false 的技能不走：射程外的目标选不了（选择节点默认按射程筛）。
     */
    boolean walkTo() default true;

    /** 这个技能的颜色（ARGB，例如 0xFFB07CFF）：技能按钮的边、瞄准圈、施法时走过去的路线。0 = 默认紫色。 */
    int color() default 0;

    /**
     * 技能的模式（像传参）：瞄准时按 ←/→ 切换，放的时候从 {@link SkillTarget#mode()} 读到选的是哪个。第一个是默认的，
     * 每个技能记住上次用的。显示的名字是语言键 {@code effect.<脚本名>.<技能id>.mode.<模式id>}。例如 {@code modes = {"return", "stay"}}。
     */
    String[] modes() default {};

    /** 瞄准时用效果库里的哪个准星（{@code Fx.RETICLE_...}，或者自己 {@code Fx.define} 的，要 loop）。 */
    String reticle() default Fx.RETICLE_BRACKETS;

    /** 技能真正生效时在施法者身上播哪个效果（默认 {@code Fx.CAST} 两圈扩散的菱形；空字符串 = 不播）。 */
    String castFx() default Fx.CAST;

    /** 仅用于被动技能。允许玩家点击手动触发，例如立即进食。 */
    boolean manual() default false;

    /**
     * 交互：建筑提供、出现在右键建筑的菜单里，执行的是选中的 NPC。写法和别的技能完全一样（重写 {@code task} / {@code cast}）。
     * 目标是这座建筑（{@code target.building()}），菜单选项是选择树选项节点的参数；根节点的 {@code ownerCheck} 判断这座建筑。
     * 默认整批在同一个任务里（同一座建筑、同一个交互和选项的任务已有就加入）。只能写在建筑脚本里。
     */
    boolean interact() default false;

    /** 显示在技能栏里。基础命令（移动、攻击、挖掘……）由快捷键和右键触发，写 false。 */
    boolean button() default true;

    /** 语义标签（{@link SkillTags}：攻击、近战、治疗、控制……，附属可以登记自己的、带上级），给外部修饰（{@code Skills.withTag}、{@code SkillAuras}）、技能事件和选招判断用。 */
    String[] tags() default {};

    /** 任务类型（{@link Work}，比如 {@code lordera:combat}）：任务结束事件、职业按它算。不写就是没有。 */
    String work() default "";

    /** 交互技能：排在前面，直接右键就是它。 */
    boolean isDefault() default false;

    /** 交互技能：菜单里的顺序，小的在前。 */
    int order() default 0;

    /**
     * 被动技能在听令（H）时也自动触发。默认不：听令的 NPC 只做命令，不自救、不自己吃东西。
     * 再生、光环这种「天赋」可以写 true。
     */
    boolean whileObeying() default false;

}
