package com.gaodynasty.gdynworld.content.animation;

import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

/** 使用原版玩家骨骼的客户端动画素材。 */
public final class BasicNpcAnimations {
    private static final Map<ResourceLocation, AnimationDefinition> DEFINITIONS = Map.of(
            id("idle"), idle(),
            id("walk"), walk(),
            id("eat_right"), eat("right_arm"),
            id("eat_left"), eat("left_arm"),
            id("mine_right"), mine("right_arm"),
            id("mine_left"), mine("left_arm")
    );

    private BasicNpcAnimations() {}

    /** 提供可供客户端动画注册器使用的素材。 */
    public static Map<ResourceLocation, AnimationDefinition> definitions() {
        return DEFINITIONS;
    }

    private static AnimationDefinition idle() {
        return loop(48)
                .addAnimation("body", pitch(angle(0, 0), angle(24, 0.8F), angle(48, 0)))
                .addAnimation("right_arm", pitch(angle(0, -2), angle(24, -4), angle(48, -2)))
                .addAnimation("left_arm", pitch(angle(0, -2), angle(24, -4), angle(48, -2)))
                .build();
    }

    private static AnimationDefinition walk() {
        return loop(16)
                .addAnimation("right_leg", stride(29))
                .addAnimation("left_leg", stride(-29))
                .addAnimation("right_arm", stride(-18))
                .addAnimation("left_arm", stride(18))
                .build();
    }

    private static AnimationDefinition eat(String arm) {
        return loop(12)
                .addAnimation("head", pitch(angle(0, 0), angle(4, 15), angle(9, 12), angle(12, 0)))
                .addAnimation(arm, pitch(angle(0, -20), angle(4, -85), angle(9, -80), angle(12, -20)))
                .build();
    }

    private static AnimationDefinition mine(String arm) {
        return loop(12)
                .addAnimation(arm, pitch(angle(0, -25), angle(4, -105), angle(7, 12), angle(12, -25)))
                .build();
    }

    private static AnimationChannel stride(float degrees) {
        return pitch(angle(0, 0), angle(4, degrees), angle(8, 0), angle(12, -degrees), angle(16, 0));
    }

    private static AnimationDefinition.Builder loop(int ticks) {
        return AnimationDefinition.Builder.withLength(ticks / 20.0F).looping();
    }

    private static AnimationChannel pitch(Keyframe... frames) {
        return new AnimationChannel(AnimationChannel.Targets.ROTATION, frames);
    }

    private static Keyframe angle(int tick, float degrees) {
        return new Keyframe(tick / 20.0F, KeyframeAnimations.degreeVec(degrees, 0, 0),
                AnimationChannel.Interpolations.LINEAR);
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/" + name);
    }
}
