package demo;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.BlockMotion;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/** Optional creative test fixture. F3+B shows collision geometry. No world edits. */
@Script(defaultOn=true)
public final class MovingDeck extends PlayerScript {
    private static final Shape DECK=Colliders.compound(
            new Box(new Pose(Vec3.ZERO),new Vec3(4,.25,4)),
            new Box(new Pose(new Vec3(1.9,.5,0)),new Vec3(.2,1,4)));
    private static final class Ramp {
        static final Shape SHAPE=Colliders.fromGlb("local:models/deck");
    }
    // These are virtual shape templates, never world blocks. Three snow layers have
    // a 2/8-block collision height. A closed trapdoor is 3/16 thick.
    private static boolean plate(Collider deck, Pose local, int length, BlockState state) {
        var cells=new java.util.HashMap<BlockPos,BlockState>();
        for(int x=0;x<length;x++) for(int z=-2;z<2;z++) cells.put(new BlockPos(x,0,z),state);
        return deck.addRigidSurface(local,cells);
    }

    private static void rigidSurfaces(Collider deck, boolean ramp) {
        var thin=Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS,3);
        if(ramp) {
            if(!plate(deck,new Pose(new Vec3(3,1.25,0)),2,thin)) return;
            var rotation=new Quaterniond().rotationZ(Math.atan(1.0/3));
            var slope=new Pose(new Vec3(3,1.5,0),rotation);
            plate(deck,new Pose(slope.world(new Vec3(-6,-.25,0)),rotation),6,thin);
            // The inclined span is sqrt(6^2 + 2^2). Cover the fractional tail with
            // one coplanar cell starting at the exact low edge, not past the GLB.
            plate(deck,new Pose(slope.world(new Vec3(-Math.sqrt(40),-.25,0)),rotation),1,thin);
        } else if(!plate(deck,new Pose(new Vec3(-2,-.125,0)),4,thin)) return;
        var rail=new Pose(ramp?new Vec3(5.1,1.5,0):new Vec3(2,0,0),new Quaterniond().rotationZ(Math.PI/2));
        plate(deck,rail,1,Blocks.IRON_TRAPDOOR.defaultBlockState());
    }

    private Collider deck;
    private BlockDrive drive;
    private ServerLevel level;
    private Vec3 origin;
    private boolean held;
    private int age;

    @Update(interval=1)
    public void update(ServerPlayer player) {
        boolean down=player.isShiftKeyDown() && player.getMainHandItem().is(Items.CLOCK);
        boolean toggle=down && !held;
        held=down;
        if(deck!=null && (!deck.active() || level!=player.serverLevel() || !player.isCreative()
                || player.distanceToSqr(deck.pose().position())>64*64 || toggle)) {
            if(toggle) player.displayClientMessage(Component.translatable("demo.deck.removed"),true);
            deck.close();
            deck=null;
            drive=null;
            level=null;
            return;
        }
        if(deck==null) {
            if(!toggle) return;
            if(!player.isCreative()) {
                player.displayClientMessage(Component.translatable("demo.deck.creative"),true);
                return;
            }
            level=player.serverLevel();
            boolean ramp=player.getOffhandItem().is(Items.QUARTZ);
            double gap=player.onGround()?0:.75;
            origin=player.position().add(0,-gap-(ramp?.5+player.getBbWidth()/6.0:.125),0);
            if(player.getOffhandItem().is(Items.BRICK)) {
                origin=player.position().add(Vec3.atLowerCornerOf(player.getDirection().getNormal()).scale(3))
                        .add(0,.125,0);
                var clearance=BlockMotion.sweep(level,DECK,new Pose(origin),Vec3.ZERO,BlockMotion.SOLID);
                if(!clearance.ok()) {
                    player.displayClientMessage(Component.translatable("demo.deck.obstructed"),true);
                    return;
                }
                drive=new BlockDrive();
            }
            age=0;
            deck=Colliders.create(this,level,ramp?Ramp.SHAPE:DECK,new Pose(origin),Motion.KINEMATIC);
            try { rigidSurfaces(deck,ramp); }
            catch(RuntimeException e) {
                deck.close();
                deck=null;
                drive=null;
                throw e;
            }
            var event=ScriptEvents.of("local:deck_demo").bool("ramp",ramp);
            event.tag().putLong("id",deck.id());
            event.tracking(player);
            player.displayClientMessage(Component.translatable(drive!=null?"demo.deck.drive":
                    ramp?"demo.deck.ramp":"demo.deck.created"),true);
            return;
        }
        if(++age<50) return;
        if(drive!=null) {
            if(player.getMainHandItem().is(Items.CLOCK)) drive.steer(deck,player.getLookAngle());
            return;
        }
        if(deck.blocked()) { age=0; origin=deck.pose().position(); }
        var next=deck.pose().rotation().rotateY(.015);
        deck.moveTo(new Pose(origin.add(0,1-Math.cos((age-49)*.025),0),next));
    }
}
