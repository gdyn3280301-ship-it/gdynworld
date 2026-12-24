package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.internal.physics.SablePoints;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class PlainSmoke {
    @GameTest(templateNamespace="minecraft", template="bastion/blocks/air")
    public static void plainCoordinates(GameTestHelper test) {
        var level=test.getLevel();
        test.assertTrue(com.gaodynasty.gdynworld.api.physics.Bodies.backend(level).equals("builtin"),"Unexpected physics backend");
        var point=new Vec3(3,0,4);
        var owner=new com.gaodynasty.gdynworld.api.script.RuleScript() {};
        try {
            var deck=Colliders.create(owner,level,Colliders.box(4,.25,4),
                    new Colliders.Pose(new Vec3(0,130,0)),Colliders.Motion.STATIC);
            test.assertTrue(!deck.addRigidSurface(new Colliders.Pose(Vec3.ZERO),
                    java.util.Map.of(net.minecraft.core.BlockPos.ZERO,
                            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()))
                    && deck.active(),"Optional surface disabled the movement collider");
        } finally { owner.engineCloseOwned(); }
        test.assertTrue(SablePoints.world(level,point)==point,"Point changed");
        test.succeed();
    }
}
