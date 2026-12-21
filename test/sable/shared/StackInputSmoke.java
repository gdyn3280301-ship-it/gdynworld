package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class StackInputSmoke {
    @GameTest(templateNamespace="minecraft",template="bastion/blocks/air",timeoutTicks=110)
    public static void stackInputs(GameTestHelper test) {
        var level=test.getLevel();
        var storage=level.getServer().getCommandStorage();
        var key=ResourceLocation.parse("demo:stack_watch");
        var pos=new BlockPos(216,160,8);
        var padPos=pos.south(5);
        boolean ticket=level.setChunkForced(13,0,true);
        level.getChunk(13,0);
        var before=level.getBlockState(pos);
        var padBefore=level.getBlockState(padPos);
        class Tester extends FakePlayer {
            boolean creative;
            Tester(boolean creative) {
                super(test.getLevel(),new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"StackTest"));
                this.creative=creative;
                moveTo(216.5,162.2,8.5,0,90);
            }
            @Override public float getAttackStrengthScale(float partial) { return 1; }
            @Override public boolean isCreative() { return creative; }
            @Override public boolean hasDisconnected() { return false; }
            void input(boolean pick,String part) {
                var data=ScriptEvents.of("demo:scene_strike").str("key",part).bool("pick",pick);
                data.tag().putUUID("scene",storage.get(key).getUUID("scene"));
                ScriptEvents.client(data.channel()).emit(new ScriptEvents.ClientEvent(this,data));
            }
            void build(double x,double z,net.minecraft.world.item.Item type) {
                build(x,z,type,"base","mount");
            }
            void build(double x,double z,net.minecraft.world.item.Item type,String keyName,String face) {
                moveTo(x,162.2,z,0,90);
                boolean off=type==Items.TORCH;
                var hand=off?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND;
                var stack=new ItemStack(type,2);
                if(type==Items.BARREL) stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Deck test"));
                setItemInHand(hand,stack);
                var data=ScriptEvents.of("demo:scene_strike").str("key",keyName).str("surface",face).bool("build",true).bool("offhand",off);
                data.tag().putUUID("scene",storage.get(key).getUUID("scene"));
                ScriptEvents.client(data.channel()).emit(new ScriptEvents.ClientEvent(this,data));
                if(!creative) test.assertTrue(stack.getCount()==(com.gaodynasty.gdynworld.api.physics.MovingSpaces.available()?1:2),"Survival consumption");
                moveTo(216.5,162.2,z>10?13.5:8.5,0,90);
            }
            void pad(double x) {
                moveTo(x,162.2,13.5,0,90);
                var tool=ItemScript.itemOf("demo:stack_tool");
                getCooldowns().removeCooldown(tool);
                setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(tool));
                setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.STICK));
                test.assertTrue(tool.use(level,this,InteractionHand.MAIN_HAND).getResult().consumesAction(),"Free pad "+x);
                setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
            }
            void spawnRig() {
                var tool=ItemScript.itemOf("demo:stack_tool");
                getCooldowns().removeCooldown(tool);
                var state=new CompoundTag();
                state.putUUID("owner",getUUID());
                storage.set(key,state);
                setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(tool));
                setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.STONE));
                var ctx=new UseOnContext(this,InteractionHand.MAIN_HAND,(BlockHitResult)pick(5,1,false));
                test.assertTrue(tool.useOn(ctx).consumesAction(),"Static stack spawn");
            }
        }
        var builder=new Tester(true);
        var survival=new Tester(false);
        test.runAfterDelay(12,()->{
            level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
            builder.spawnRig();
        });
        test.runAfterDelay(16,()->{
            test.assertTrue(storage.get(key).hasUUID("scene"),"No stack");
            survival.input(true,"base");
            test.assertTrue(survival.getMainHandItem().isEmpty(),"Survival conjured tool");
            builder.getInventory().clearContent();
            builder.input(true,"base");
            test.assertTrue(builder.getMainHandItem().is(ItemScript.itemOf("demo:stack_tool")),"Creative pick");
        });
        test.runAfterDelay(20,()->{
            survival.getInventory().setItem(12,new ItemStack(ItemScript.itemOf("demo:stack_tool")));
            survival.input(true,"base");
            test.assertTrue(survival.getMainHandItem().is(ItemScript.itemOf("demo:stack_tool")),"Survival hotbar swap");
            builder.input(false,"forged");
        });
        test.runAfterDelay(24,()->{
            test.assertTrue(storage.get(key).hasUUID("scene"),"Forged target accepted");
            builder.input(false,"base");
        });
        test.runAfterDelay(28,()->{
            test.assertTrue(!storage.get(key).hasUUID("scene"),"Creative break");
            test.assertTrue(level.getBlockState(pos).is(Blocks.STONE),"Broke block behind scene");
        });
        test.runAfterDelay(48,()->builder.spawnRig());
        test.runAfterDelay(51,()->builder.build(217.4,9,Items.STONE));
        test.runAfterDelay(54,()->builder.build(215.6,8,Items.BARREL));
        test.runAfterDelay(56,()->survival.build(216.5,9,Items.TORCH));
        test.runAfterDelay(58,()->builder.build(216.5,8,Items.REDSTONE));
        test.runAfterDelay(60,()->{
            var state=storage.get(key);
            boolean sable=com.gaodynasty.gdynworld.api.physics.MovingSpaces.available();
            test.assertTrue(state.contains("deck")==sable,"Direct slope grid availability");
            if(sable) {
                var seed=BlockPos.of(state.getLong("deck"));
                test.assertTrue(level.getBlockState(seed.offset(1,1,1)).is(Blocks.TORCH),"Torch needs sturdy support "+level.getBlockState(seed));
                test.assertTrue(level.getBlockState(seed.offset(1,1,0)).is(Blocks.REDSTONE_WIRE),"Redstone failed");
                test.assertTrue(level.getBlockState(seed.offset(2,1,1)).is(Blocks.STONE),"Missing held block");
                test.assertTrue(level.getBlockState(seed.above()).is(Blocks.BARREL),"Second cell not on same plot");
                test.assertTrue(level.getBlockEntity(seed.above()) instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity barrel
                        && "Deck test".equals(barrel.getName().getString()),"Vanilla item data missing");
            }
            test.assertTrue(level.getBlockState(pos).is(Blocks.STONE),"Changed backing block");
            System.out.println("PASS direct slope placement, shared cells or absent backend");
        });
        test.runAfterDelay(61,()->{
            survival.moveTo(215.7,162.2,9,0,90);
            survival.setOnGround(true);
            survival.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.DIAMOND_AXE));
            survival.input(false,"base");
        });
        test.runAfterDelay(65,()->{
            var data=ScriptEvents.of("demo:scene_strike").bool("stop",true);
            ScriptEvents.client(data.channel()).emit(new ScriptEvents.ClientEvent(survival,data));
        });
        test.runAfterDelay(68,()->survival.input(false,"base"));
        test.runAfterDelay(73,()->{
            test.assertTrue(storage.get(key).hasUUID("scene"),"Interrupted progress was retained");
            survival.input(false,"base");
        });
        test.runAfterDelay(81,()->{
            test.assertTrue(!storage.get(key).hasUUID("scene"),"Survival mining failed");
            test.assertTrue(survival.getMainHandItem().getDamageValue()==1,"Axe damage");
            if(storage.get(key).contains("deck")) {
                var seed=BlockPos.of(storage.get(key).getLong("deck"));
                test.assertTrue(level.isEmptyBlock(seed),"Invisible support left behind");
                test.assertTrue(level.getBlockState(seed.above()).is(Blocks.BARREL),"Real cargo lost on removal");
            }
            var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(pos).inflate(4),e->e.getItem().is(ItemScript.itemOf("demo:stack_tool")));
            test.assertTrue(drops.size()==1,"Expected one template drop");
            drops.getFirst().discard();
            System.out.println("PASS survival durability and single drop");
            storage.set(key,new CompoundTag());
            level.setBlockAndUpdate(pos,before);

            System.out.println("PASS creative pick, survival swap, forged key, creative break and backing block");
        });
        test.runAfterDelay(86,()->{
            level.setBlockAndUpdate(padPos,Blocks.STONE.defaultBlockState());
            builder.moveTo(216.5,162.2,13.5,0,90);
            builder.spawnRig();
        });
        test.runAfterDelay(88,()->builder.pad(215.86));
        test.runAfterDelay(90,()->builder.pad(217.14));
        test.runAfterDelay(92,()->{
            var info=storage.get(key);
            info.putBoolean("auto",true);
            storage.set(key,info);
        });
        test.runAfterDelay(94,()->builder.build(217.14,13.5,Items.STONE,"pad2","grid"));
        test.runAfterDelay(97,()->{
            test.assertTrue(storage.get(key).getBoolean("verified"),"Scripted useAt failed");
            if(com.gaodynasty.gdynworld.api.physics.MovingSpaces.available()) {
                var info=storage.get(key);
                test.assertTrue(info.contains("pad1") && info.contains("pad2"),"Missing nested plots "+info);
                var a=BlockPos.of(info.getLong("pad1")).above();
                var b=BlockPos.of(info.getLong("pad2")).above();
                test.assertTrue(level.getBlockState(a).is(Blocks.STONE) && level.getBlockState(b).is(Blocks.STONE),"Nested blocks");
                builder.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STONE,3));
                for(var face:java.util.List.of(net.minecraft.core.Direction.EAST,net.minecraft.core.Direction.WEST)) {
                    var point=net.minecraft.world.phys.Vec3.atCenterOf(a).add(face.getStepX()*.5,0,0);
                    builder.gameMode.useItemOn(builder,level,builder.getMainHandItem(),InteractionHand.MAIN_HAND,
                            new BlockHitResult(point,face,a,false));
                }
                test.assertTrue(level.isEmptyBlock(a.east()) && level.getBlockState(a.west()).is(Blocks.STONE),"Sibling collision / clear side");
                level.removeBlock(a.west(),false);
                level.removeBlock(a,false);
                level.removeBlock(b,false);
            }
            builder.moveTo(215.86,162.2,13.5,0,90);
            var engine=ItemScript.itemOf("demo:stack_engine");
            builder.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(engine));
            test.assertTrue(engine.use(level,builder,InteractionHand.MAIN_HAND).getResult().consumesAction(),"Engine attach");
            builder.moveTo(216.5,162.2,13.5,0,90);
            var tool=ItemScript.itemOf("demo:stack_tool");
            builder.getCooldowns().removeCooldown(tool);
            builder.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(tool));
            builder.setShiftKeyDown(true);
            test.assertTrue(tool.use(level,builder,InteractionHand.MAIN_HAND).getResult().consumesAction(),"Remove pad assembly");
            builder.setShiftKeyDown(false);
            System.out.println("PASS continuous sibling pads and native cross-plot placement");
        });
        test.runAfterDelay(101,()->{
            test.assertTrue(!storage.get(key).hasUUID("scene"),"Pad assembly survived");
            storage.set(key,new CompoundTag());
            level.setBlockAndUpdate(padPos,padBefore);
            if(ticket) level.setChunkForced(13,0,false);
            test.succeed();
        });
    }
}
