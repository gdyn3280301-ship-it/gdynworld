package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * 一次下令（也是执行器结构修改的来源）：谁下的、一次性修饰（攻击移动、清路、游泳……附属可以自己定义，用字符串 ID）、怎么入队、哪一批，
 * 以及经谁转交（{@link #via}）。脚本或上层调度转交玩家的命令时用 {@link #forward}：来源和玩家保持原样，只记下转交者。
 * 客户端每次下令前发一次；落地前经过修改点 {@code tree:lordera:tree/edit} 上的钩子（仲裁：接受、改入队方式、拒绝）。
 * <ul>
 *   <li>{@link Enqueue#REPLACE}：替换手上的和排着的（只替换身体部位冲突的）；</li>
 *   <li>{@link Enqueue#APPEND}：排到队尾（Shift）；和前面的部位不冲突就马上并发做；</li>
 *   <li>{@link Enqueue#FRONT}：插到还没开始的那些前面（F）。</li>
 * </ul>
 */
public record Command(Source source, @Nullable UUID player, Set<String> modifiers, Enqueue enqueue, long batch, @Nullable String via) {
    /** 来源。玩家的命令优先级 {@link Autonomy#ORDER}；上层调度派的、自主的按各自的优先级。 */
    public enum Source { PLAYER, SCRIPT, AUTONOMY, SCHEDULER }

    public enum Enqueue { REPLACE, APPEND, FRONT }

    public static Command player(UUID player, Enqueue enqueue, Set<String> modifiers, long batch) {
        return new Command(Source.PLAYER, player, Set.copyOf(modifiers), enqueue, batch, null);
    }

    /** 自主的（反射、被动技能、常驻分支）。 */
    public static Command autonomy() {
        return new Command(Source.AUTONOMY, null, Set.of(), Enqueue.FRONT, 0, null);
    }

    /** 上层调度者派的（{@code who} 是调度者的 ID）。 */
    public static Command scheduler(String who) {
        return new Command(Source.SCHEDULER, null, Set.of(), Enqueue.APPEND, 0, who);
    }

    /** 脚本直接下的。 */
    public static Command script(Enqueue enqueue) {
        return new Command(Source.SCRIPT, null, Set.of(), enqueue, 0, null);
    }

    public boolean has(String modifier) {
        return modifiers.contains(modifier);
    }

    /** 是不是玩家下的（转交过也算）。 */
    public boolean fromPlayer() {
        return source == Source.PLAYER;
    }

    public Command withEnqueue(Enqueue e) {
        return new Command(source, player, modifiers, e, batch, via);
    }

    public Command withModifiers(Set<String> mods) {
        return new Command(source, player, Set.copyOf(mods), enqueue, batch, via);
    }

    /** 转交：来源、玩家、修饰原样保留，记下经谁转交。 */
    public Command forward(String by) {
        return new Command(source, player, modifiers, enqueue, batch, by);
    }
}
