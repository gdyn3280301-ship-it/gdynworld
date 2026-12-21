package demo;

import com.gaodynasty.gdynworld.api.script.DimensionScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Isolated GameTest observable. No game script writes command storage. */
@Script(defaultOn=true)
public final class LockWatch extends DimensionScript {
    @Update(interval=1)
    public void watch(ServerLevel level) {
        if(level.dimension()!=Level.OVERWORLD) return;
        var storage=level.getServer().getCommandStorage();
        var probe=ResourceLocation.parse("demo:stack_watch");
        var state=storage.get(probe);
        if(state.hasUUID("owner")) {
            state.remove("scene");
            SceneObjects.in(level).any(o->{
                if(!(o instanceof StackTool.Rig r) || !r.owner.equals(state.getUUID("owner"))) return false;
                state.putUUID("scene",r.id());
                if(state.getBoolean("auto")) {
                    state.remove("auto");
                    var actor=new net.neoforged.neoforge.common.util.FakePlayer(level,
                            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Bot")) {};
                    actor.moveTo(215.86,162.2,13.5,0,0);
                    var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
                    actor.setItemInHand(hand,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE,2));
                    var host=SceneObjects.in(level);
                    var point=new net.minecraft.world.phys.Vec3(0,.15,0);
                    var blocked=host.useAt(actor,hand,r.id(),"base",new net.minecraft.world.phys.Vec3(-.65,.16,0));
                    var result=host.useAt(actor,hand,r.id(),"pad1",point);
                    boolean enabled=com.gaodynasty.gdynworld.api.physics.MovingSpaces.available();
                    System.out.println("AUTO occluded="+blocked+" pad="+result+" count="+actor.getMainHandItem().getCount());
                    state.putBoolean("verified",blocked==SceneObjects.Result.BLOCKED && (result==SceneObjects.Result.USED)==enabled
                            && actor.getMainHandItem().getCount()==(enabled?1:2));
                    if(enabled && result==SceneObjects.Result.USED) state.putLong("wireAt",level.getGameTime()+2);
                }
                if(state.contains("wireAt") && level.getGameTime()>=state.getLong("wireAt")) {
                    state.remove("wireAt");
                    var host=SceneObjects.in(level);
                    var actor=new net.neoforged.neoforge.common.util.FakePlayer(level,
                            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"Bot")) {};
                    var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
                    var stone=r.buildAnchor("pad1").block().above();
                    var anchor=com.gaodynasty.gdynworld.api.physics.MovingSpaces.anchor(level,stone);
                    actor.moveTo(215.86,164,13.5,0,90);
                    actor.setItemInHand(hand,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.REDSTONE,2));
                    var clicked=host.useOn(actor,hand,anchor,new net.minecraft.world.phys.Vec3(0,.5,0));
                    boolean placed=level.getBlockState(stone.above()).is(net.minecraft.world.level.block.Blocks.REDSTONE_WIRE);
                    if(placed) level.removeBlock(stone.above(),false);
                    var aimed=host.use(actor,hand);
                    boolean repeated=level.getBlockState(stone.above()).is(net.minecraft.world.level.block.Blocks.REDSTONE_WIRE);
                    if(repeated) level.removeBlock(stone.above(),false);
                    System.out.println("AUTO click="+clicked+" aim="+aimed+" wired="+placed+","+repeated);
                    state.putBoolean("verified",state.getBoolean("verified") && placed && repeated);
                }
                for(String id:java.util.List.of("pad1","pad2")) {
                    var pad=r.buildAnchor(id);
                    if(pad!=null) state.putLong(id,pad.block().asLong());
                }
                var anchor=r.buildAnchor("base");
                if(anchor!=null) state.putLong("deck",anchor.block().asLong());
                return true;
            });
            storage.set(probe,state);
        }
        var key=ResourceLocation.parse("demo:lock_watch");
        var tag=storage.get(key);
        if(!tag.getBoolean("watch")) return;
        SceneObjects.in(level).any(o->{
            if(!(o instanceof LockTool.Panel)) return false;
            tag.putUUID("scene",o.id());
            for(int i=1;i<=3;i++) tag.putDouble("y"+i,o.stream.node("slider_"+i).offset().y);
            tag.putDouble("lift",o.stream.node("bolt").offset().y);
            storage.set(key,tag);
            return true;
        });
    }
}
