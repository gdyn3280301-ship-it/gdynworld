package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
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
        test.assertTrue(!com.gaodynasty.gdynworld.api.physics.RigidBodies.available(level),"Unexpected physics backend");
        var point=new Vec3(3,0,4);
        test.assertTrue(!MovingSpaces.available(),"Unexpected Sable backend");
        var anchor=MovingSpaces.anchor(level,new net.minecraft.core.BlockPos(4,12,6));
        var root=new com.gaodynasty.gdynworld.api.physics.SpatialNode();
        test.assertTrue(anchor.space()==null && anchor.sample(level,root,-1),"Missing ordinary frame");
        test.assertTrue(root.toWorld(point).equals(new Vec3(7.5,12.5,10.5)),"Unexpected frame transform");
        test.assertTrue(!new MovingSpaces.Anchor(level.dimension(),anchor.block(),java.util.UUID.randomUUID()).sample(level,root,-1),"Missing plot accepted");
        test.assertTrue(MovingSpaces.worldPosition(level,point)==point,"Point changed");
        test.assertTrue(MovingSpaces.distanceSquared(level,point,Vec3.ZERO)==25,"Distance changed");
        test.succeed();
    }
}
