package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * 一次下令：谁下的、一次性修饰（攻击移动、清路、游泳……附属可以自己定义，用字符串 ID）、怎么入队、哪一批。
 * 客户端每次下令前发一次；规则脚本可以在 {@link RuleScript#prepareCommand} 里改（比如定义 Shift 追加的语义）。
 * <ul>
 *   <li>{@link Enqueue#REPLACE}：替换手上的和排着的；</li>
 *   <li>{@link Enqueue#APPEND}：排到队尾（Shift）；</li>
 *   <li>{@link Enqueue#FRONT}：插到队首，手上的做完马上做它（Ctrl + Shift）。</li>
 * </ul>
 */
public record Command(Source source, @Nullable UUID player, Set<String> modifiers, Enqueue enqueue, long batch) {
    public enum Source { PLAYER, SCRIPT, AUTONOMY, SCHEDULER }

    public enum Enqueue { REPLACE, APPEND, FRONT }

    public static Command player(UUID player, Enqueue enqueue, Set<String> modifiers, long batch) {
        return new Command(Source.PLAYER, player, Set.copyOf(modifiers), enqueue, batch);
    }

    public boolean has(String modifier) {
        return modifiers.contains(modifier);
    }

    public Command withEnqueue(Enqueue e) {
        return new Command(source, player, modifiers, e, batch);
    }

    public Command withModifiers(Set<String> mods) {
        return new Command(source, player, Set.copyOf(mods), enqueue, batch);
    }
}
