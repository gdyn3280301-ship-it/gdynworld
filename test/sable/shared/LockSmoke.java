package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class LockSmoke {
    private static final ResourceLocation KEY=ResourceLocation.parse("demo:lock_watch");
    private static void aim(ServerPlayer p,double x,double y) {
        p.moveTo(184.5+x,161.44-p.getEyeHeight()+y,10.5,180,0);
        p.setYHeadRot(180);
    }
    private static void input(ServerPlayer p,int token,String type,int slider) {
        var data=ScriptEvents.of("demo:scene_pointer").integer("token",token).str("type",type)
                .str("key","lock").str("surface","slider_"+slider);
        data.tag().putUUID("scene",p.server.getCommandStorage().get(KEY).getUUID("scene"));
        ScriptEvents.client(data.channel()).emit(new ScriptEvents.ClientEvent(p,data));
    }
    private static void swipe(ServerPlayer p,int token,int i,double amount) {
        double x=(i-2)*.24;
        aim(p,x,0);
        input(p,token,"down",i);
        aim(p,x,amount);
        input(p,token,"up",i);
    }
    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=90)
    public static void lockControls(GameTestHelper test) {
        var level=test.getLevel();
        var storage=level.getServer().getCommandStorage();
        var block=new BlockPos(184,160,8);
        boolean forced=level.setChunkForced(11,0,true);
        level.getChunk(11,0);
        var before=level.getBlockState(block);
        class Tester extends FakePlayer {
            Tester() { super(test.getLevel(),new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"LockTester")); }
            @Override public boolean isCreative() { return true; }
            @Override public boolean hasDisconnected() { return false; }
        }
        var p=new Tester();
        var other=new Tester();
        test.runAfterDelay(12,()->{
            var tool=ItemScript.itemOf("demo:lock_tool");
            test.assertTrue(tool!=null,"Missing lock tool");
            var tag=new CompoundTag(); tag.putBoolean("watch",true); storage.set(KEY,tag);
            level.setBlockAndUpdate(block,Blocks.STONE.defaultBlockState());
            var hand=InteractionHand.MAIN_HAND;
            p.setItemInHand(hand,new ItemStack(tool));
            other.setItemInHand(hand,new ItemStack(tool));
            aim(p,0,0);
            p.setXRot(12.4f);
            var hit=MovingSpaces.pickBlock(p,5,1);
            test.assertTrue(hit!=null && hit.anchor().block().equals(block),"Lock support not targeted");
            var ctx=new UseOnContext(p,hand,(BlockHitResult)p.pick(5,1,false));
            test.assertTrue(tool.useOn(ctx).consumesAction(),"Lock spawn failed");
        });
        test.runAfterDelay(16,()->{
            test.assertTrue(storage.get(KEY).hasUUID("scene"),"Missing live lock");
            aim(p,0,0);
            input(p,1,"down",2);
            swipe(other,1,2,-.1);
            aim(p,.24,.17);
            input(p,1,"up",2);
        });
        test.runAfterDelay(20,()->{
            var tag=storage.get(KEY);
            test.assertTrue(Math.abs(tag.getDouble("y2")-.1)<1e-5 && Math.abs(tag.getDouble("y3")-.2)<1e-5,
                    "Capture changed tracks or did not snap "+tag);
            aim(p,0,0);
            input(p,2,"down",2);
            aim(p,0,-.18);
        });
        test.runAfterDelay(24,()->{
            test.assertTrue(storage.get(KEY).getDouble("y2")<0,"Drag did not update");
            input(p,2,"cancel",2);
            swipe(p,3,1,-.20);
            swipe(other,4,3,-.20);
        });
        test.runAfterDelay(35,()->{
            var tag=storage.get(KEY);
            try {
                test.assertTrue(Math.abs(tag.getDouble("y2")-.1)<1e-5 && tag.getDouble("lift")>.14,
                        "Cancel, concurrent controls or unlock failed "+tag);
                test.assertTrue(level.getBlockState(block).is(Blocks.STONE),"Lock replaced the support");
                System.out.println("PASS lock capture, second player, crossing tracks, cancel, detents and unlock");
                test.succeed();
            } finally {
                storage.set(KEY,new CompoundTag());
                level.setBlockAndUpdate(block,before);
                if(forced) level.setChunkForced(11,0,false);
            }
        });
    }
}
