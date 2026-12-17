package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import org.joml.Matrix4f;

import java.nio.file.*;
import java.util.Optional;

public class FirstPersonCheck {
    public static void main(String[] args) throws Exception {
        var mods=net.neoforged.fml.ModList.of(java.util.List.of(),java.util.List.of());
        var init=mods.getClass().getDeclaredMethod("setLoadedMods",java.util.List.class);
        init.setAccessible(true);
        init.invoke(mods,java.util.List.of());
        var mesh = new GlbModel(Files.readAllBytes(Path.of("examples/glb-first-person/assets/models/gauntlet.glb")));
        mesh.sample("", 0);
        assert mesh.nodeMatrix("Glove").isFinite();
        mesh.close();
        for (var arm : HumanoidArm.values()) {
            assert FirstPersonArms.physical(InteractionHand.MAIN_HAND, arm) == arm;
            assert FirstPersonArms.physical(InteractionHand.OFF_HAND, arm) == arm.getOpposite();
        }
        var pose = new PoseStack();
        var identity = new Matrix4f(pose.last().pose());
        var spec = new RenderHooks.Pose(new Vec3(.3,-.1,-.5),new Vec3(12,15,0),1);
        var missing = ScriptModel.define("demo:missing").glb("server:models/absent");
        assert !FirstPersonArms.draw(new RenderHooks.HandAppearance(missing,spec,false),pose,null,0);
        assert pose.clear() && pose.last().pose().equals(identity);
        assert FirstPersonArms.draw(RenderHooks.HandAppearance.HIDE_ARM,pose,null,0);
        assert RenderHooks.HandAppearance.HIDE_ARM.keepItem() && !RenderHooks.HandAppearance.HIDE_ALL.keepItem();
        var frame = new RenderHooks.ArmFrame(null, HumanoidArm.LEFT, null);
        var previous = FirstPersonArms.swap(frame);
        try {
            for (var arm : HumanoidArm.values()) {
                var event = new RenderArmEvent(pose, null, 0, null, arm);
                FirstPersonArms.arm(event);
                assert event.isCanceled() == (arm == HumanoidArm.LEFT);
            }
        } finally {
            FirstPersonArms.swap(previous);
        }
        var after = new RenderArmEvent(pose,null,0,null,HumanoidArm.LEFT);
        FirstPersonArms.arm(after);
        assert !after.isCanceled();
        var hook = RenderHooks.HAND_APPEARANCE;
        try (var binding = hook.on((ctx, old) -> Optional.of(RenderHooks.HandAppearance.HIDE_ARM))) {
            assert hook.apply(frame,Optional.empty()).orElseThrow().keepItem();
        }
        assert !hook.active();
        System.out.println("PASS first-person GLB, handedness, missing asset fallback, pose, selective cancellation and lifecycle");
    }
}
