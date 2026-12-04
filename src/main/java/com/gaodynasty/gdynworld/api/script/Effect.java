package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记 NPC 或建筑的技能，包括主动和被动技能。
 * <ul>
 * <li>标在脚本方法上时，技能 ID 为方法名。方法接收所属对象，NPC 脚本接收 {@code GdynNpc}，建筑脚本接收 {@code BuildingInstance}。</li>
 * <li>标在继承 {@link Skill} 的内部类上时，技能 ID 为类名。技能可自定义逻辑与状态，例如冷却和施放条件。</li>
 * </ul>
 * {@code interval > 0} 表示被动技能，条件满足时每隔 {@code interval} 个游戏刻尝试触发。其余为主动技能，可通过指令施放，NPC 的主动技能会显示按钮。
 * <p>
 * 显示文本从脚本语言文件读取，名称键为 {@code effect.<Script>.<id>}，说明键为 {@code effect.<Script>.<id>.desc}。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface Effect {
    /** 被动技能的触发间隔，单位为游戏刻。0 表示主动技能。 */
    int interval() default 0;

    /** 冷却上限（计时冷却就是游戏刻），填进技能属性 {@code lordera:cooldown} 的基础值。冷却怎么攒见 {@code Skill.cooled}。 */
    int cooldown() default 0;

    /** 法力消耗，仅适用于 NPC。 */
    /** 消耗：从发动的 NPC 的数据列里扣（法力之类由附属注册）。都够才能放，生效时一起扣。 */
    Cost[] costs() default {};

    /**
     * 主动技能要选什么目标（默认不用选）。要选目标的方法形式技能多一个参数 {@link SkillTarget}：{@code void blink(GdynNpc npc, SkillTarget t)}。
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

    /**
     * 方法形式：第一步判断「能不能点」的方法名。方法接收所属对象，返回 {@link Usable}：
     * {@code ready()} 能点；{@code disabled("语言键")} 变灰并说原因；{@code hidden()} 按钮都不显示。例如「自己血量低于 10 才能用」。
     */
    String when() default "";

    /**
     * 选目标时的自定义条件（{@code target} 那一个节点的 {@code .where}）：脚本里的方法名，接收 (所属对象, 候选)，候选是
     * LivingEntity / BuildingInstance / Vec3，返回 {@link Usable}。比如「目标血量要大于 10」。每选一个问服务端一次，确认时再复核。
     * 复杂的选择（几个目标、分支）用类形式的 {@link Skill#selection}。
     */
    String where() default "";

    /** 仅用于被动技能。允许玩家点击手动触发，例如立即进食。 */
    boolean manual() default false;

    /**
     * 交互：建筑提供、出现在右键建筑的菜单里，执行的是选中的 NPC。写法和别的技能完全一样：方法形式
     * {@code NpcTask name(GdynNpc actor, SkillTarget target)}，类形式 {@code Skill<GdynNpc>}（重写 {@code task} / {@code cast}）。
     * 目标是这座建筑（{@code target.building()}），菜单选项是选择树选项节点的参数；{@code when} / 根节点的 {@code ownerCheck} 判断这座建筑。
     * 默认整批在同一个任务里（同一座建筑、同一个交互和选项的任务已有就加入）。只能写在建筑脚本里。
     */
    boolean interact() default false;

    /** 显示在技能栏里。基础命令（移动、攻击、挖掘……）由快捷键和右键触发，写 false。 */
    boolean button() default true;

    /** 技能类型标签（{@code combat} 战斗、{@code recovery} 恢复，附属可以加自己的），给自动施放、界面筛选和脚本判断用。 */
    String[] tags() default {};

    /**
     * 技能类可启用自动施放：NPC 按 {@code Skill.utility} 从满足资格、目标、冷却和消耗的技能中挑选。
     * 听令（H）时不自动放。要目标的技能用 {@code Skill.autoTarget} 给目标。
     */
    boolean auto() default false;

    /** 交互技能：排在前面，直接右键就是它。 */
    boolean isDefault() default false;

    /** 交互技能：菜单里的顺序，小的在前。 */
    int order() default 0;

    /**
     * 被动技能自动触发、返回任务时（比如「原地自救」）有多急，和 NPC 手上的事比，见 {@link Autonomy}：
     * 比手上的急才去做；{@link Urgency#CRITICAL} 连玩家的命令都会打断（做完接着做那个命令）。默认 {@link Urgency#NORMAL}。
     */
    Urgency urgency() default Urgency.NORMAL;

    /**
     * 被动技能在听令（H）时也自动触发。默认不：听令的 NPC 只做命令，不自救、不自己吃东西。
     * 再生、光环这种「天赋」可以写 true。
     */
    boolean whileObeying() default false;

    /**
     * 放这个技能时占哪些身体部位（{@link BodyParts} 的 ID）。默认全身：会打断 / 排在主任务里。
     * 写成空的 {@code body = {}} 就是零资源的并发技能：和主任务同时做（比如原地开个法阵、喊一声），不打断走路、干活。
     * 只占手（{@code body = "lordera:hands"}）的能边走边做。
     */
    String[] body() default {"lordera:hands", "lordera:legs"};
}
