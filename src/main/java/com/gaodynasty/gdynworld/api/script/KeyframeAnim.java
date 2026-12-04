package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * 服务端脚本写的关键帧动画（运行中声明、可以热改），用 {@link AnimationDefs#define} 登记。客户端第一次要放时按版本要一次定义，
 * 现场组装成原版 {@code AnimationDefinition} 再缓存。时间单位是游戏刻，角度是度，位移是像素（和原版动画一样）。
 * <pre>{@code
 * AnimationDefs.define(ResourceLocation.parse("mymod:npc/salute"), KeyframeAnim.of(20, false, 15)
 *         .rotation("right_arm", 0, 0, 0, 0)
 *         .rotation("right_arm", 6, -150, 0, -20)
 *         .rotation("right_arm", 20, -150, 0, -20));
 * NpcAnimation.play(npc, ResourceLocation.parse("mymod:npc/salute"), 20);
 * }</pre>
 */
public final class KeyframeAnim {
    /** 关键帧之间怎么插值。 */
    public enum Interp { LINEAR, SMOOTH }

    private final CompoundTag tag = new CompoundTag();
    private final CompoundTag bones = new CompoundTag();

    private KeyframeAnim(int lengthTicks, boolean looping, int priority) {
        tag.putInt("length", Math.max(1, lengthTicks));
        tag.putBoolean("loop", looping);
        tag.putInt("priority", priority);
        tag.put("bones", bones);
    }

    /** 长度（刻）、是否循环、优先级（同一骨骼高的盖过低的）。 */
    public static KeyframeAnim of(int lengthTicks, boolean looping, int priority) {
        return new KeyframeAnim(lengthTicks, looping, priority);
    }

    public KeyframeAnim rotation(String bone, int tick, float x, float y, float z) {
        return key(bone, "rotation", tick, x, y, z, Interp.LINEAR);
    }

    public KeyframeAnim position(String bone, int tick, float x, float y, float z) {
        return key(bone, "position", tick, x, y, z, Interp.LINEAR);
    }

    public KeyframeAnim scale(String bone, int tick, float x, float y, float z) {
        return key(bone, "scale", tick, x, y, z, Interp.LINEAR);
    }

    /** 一个关键帧：骨骼（{@code head}、{@code body}、{@code right_arm}……）、通道（rotation / position / scale）、时刻、值、插值。 */
    public KeyframeAnim key(String bone, String channel, int tick, float x, float y, float z, Interp interp) {
        CompoundTag b = bones.getCompound(bone);
        ListTag list = b.getList(channel, net.minecraft.nbt.Tag.TAG_COMPOUND);
        CompoundTag k = new CompoundTag();
        k.putInt("t", Math.max(0, tick));
        k.putFloat("x", x);
        k.putFloat("y", y);
        k.putFloat("z", z);
        k.putBoolean("smooth", interp == Interp.SMOOTH);
        list.add(k);
        b.put(channel, list);
        bones.put(bone, b);
        return this;
    }

    /** 引擎用：序列化后的定义（发给客户端、比较版本）。 */
    public CompoundTag tag() {
        return tag.copy();
    }
}
