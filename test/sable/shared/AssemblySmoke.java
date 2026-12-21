package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class AssemblySmoke {
    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=80)
    public static void creativeTool(GameTestHelper test) {
        test.runAfterDelay(12,()->{
            var level=test.getLevel();
            var pos=new BlockPos(152,160,8);
            boolean ticket=level.setChunkForced(9,0,true);
            level.getChunk(9,0);
            var before=level.getBlockState(pos);
            try {
                var tool=ItemScript.itemOf("demo:assembly_tool");
                test.assertTrue(tool!=null,"Assembly item script not registered");
                level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
                var anchor=MovingSpaces.anchor(level,pos);
                test.assertTrue(anchor.equals(MovingSpaces.Anchor.decode(level,anchor.encode())),"Anchor network identity");
                var center=Vec3.atCenterOf(pos);
                var box=new AABB(-.249,-.249,-.249,.249,.249,.249);
                test.assertTrue(anchor.canPlace(level,center.add(0,.75,0),box),"Empty space rejected");
                test.assertTrue(!anchor.canPlace(level,center,box),"Placement in terrain");
                var player=new net.neoforged.neoforge.common.util.FakePlayer(level,
                        new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"AssemblyTest")) {
                    @Override public boolean isCreative() { return true; }
                };
                var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
                var stack=new net.minecraft.world.item.ItemStack(tool);
                player.setItemInHand(hand,stack);
                player.moveTo(152.5,162.2,8.5,0,90);
                var target=MovingSpaces.pickBlock(player,player.blockInteractionRange(),1);
                test.assertTrue(target!=null && target.anchor().equals(anchor),"Tool aim missed block");
                var blockHit=(net.minecraft.world.phys.BlockHitResult)player.pick(player.blockInteractionRange(),1,false);
                var ctx=new net.minecraft.world.item.context.UseOnContext(player,hand,blockHit);
                test.assertTrue(tool.useOn(ctx).consumesAction(),"Tool failed to create base");
                player.getCooldowns().removeCooldown(tool);
                test.assertTrue(tool.use(level,player,hand).getResult().consumesAction(),"Tool failed to target assembly");
                player.setShiftKeyDown(true);
                for(int i=0;i<2;i++) {
                    player.getCooldowns().removeCooldown(tool);
                    test.assertTrue(tool.use(level,player,hand).getResult().consumesAction(),"Could not remove part "+i);
                }
                player.getCooldowns().removeCooldown(tool);
                test.assertTrue(!tool.use(level,player,hand).getResult().consumesAction(),"Phantom module after removal");
                test.assertTrue(level.getBlockState(pos).is(Blocks.STONE),"Modified the anchor block");
                var wand=ItemScript.itemOf("demo:stack_tool");
                test.assertTrue(wand!=null,"Stack tool missing");
                player.setShiftKeyDown(false);
                player.setItemInHand(hand,new net.minecraft.world.item.ItemStack(wand));
                test.assertTrue(wand.useOn(new net.minecraft.world.item.context.UseOnContext(player,hand,blockHit)).consumesAction(),"Stack base");
                player.moveTo(152.5,163.4,8.5,0,90);
                for(var name:java.util.List.of("rack","insert","cap")) {
                    player.getCooldowns().removeCooldown(wand);
                    test.assertTrue(wand.use(level,player,hand).getResult().consumesAction(),"Failed to place "+name);
                }
                player.getCooldowns().removeCooldown(wand);
                test.assertTrue(wand.use(level,player,hand).getResult().consumesAction()==MovingSpaces.available(),"Unexpected grid result");
                player.setShiftKeyDown(true);
                player.moveTo(153.7,163.4,8.5,0,90);
                player.getCooldowns().removeCooldown(wand);
                test.assertTrue(wand.use(level,player,hand).getResult().consumesAction(),"Cascade removal");
                player.getCooldowns().removeCooldown(wand);
                test.assertTrue(!wand.use(level,player,hand).getResult().consumesAction(),"Stale support");
                test.assertTrue(level.getBlockState(pos).is(Blocks.STONE),"Stack altered anchor");
                System.out.println("PASS stack tool placements, grid availability and support removal");
                player.setShiftKeyDown(false);
                player.moveTo(152.5,162.2,8.5,0,90);
                player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FEATHER));
                player.getCooldowns().removeCooldown(wand);
                test.assertTrue(wand.useOn(new net.minecraft.world.item.context.UseOnContext(player,hand,blockHit)).consumesAction(),"Wing spawn");
                var snow=new net.minecraft.world.entity.projectile.Snowball(level,154.6,167,8.5);
                var trident=new net.minecraft.world.entity.projectile.ThrownTrident(level,154.6,167,8.5,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TRIDENT));
                var arrow=new net.minecraft.world.entity.projectile.Arrow(net.minecraft.world.entity.EntityType.ARROW,level);
                arrow.setPos(154.6,167,8.5);
                for(var shot:java.util.List.of(snow,trident,arrow)) {
                    shot.setDeltaMovement(0,-8,0);
                    shot.tick();
                    test.assertTrue(shot.isRemoved() || shot.getY()>162,"Missed wing "+shot);
                }
                var blast=new net.minecraft.world.level.Explosion(level,player,152.5,162.3,8.5,4,false,
                        net.minecraft.world.level.Explosion.BlockInteraction.KEEP);
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                        new net.neoforged.neoforge.event.level.ExplosionEvent.Detonate(level,blast,new java.util.ArrayList<>()));
                System.out.println("PASS scene projectile ticks and blast");
                test.succeed();
            } finally {
                level.setBlockAndUpdate(pos,before);
                if(ticket) level.setChunkForced(9,0,false);
            }
        });
    }
}
