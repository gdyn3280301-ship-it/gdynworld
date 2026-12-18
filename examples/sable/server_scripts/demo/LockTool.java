package demo;

import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.UUID;

/** Temporary practice lock. The supporting block is only a coordinate reference. */
public final class LockTool extends ItemScript {
    static final String TOOL="demo:lock_tool";
    private static final Vec3 BASE=new Vec3(0,.94,0);
    public String id() { return TOOL; }
    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:item/tripwire_hook").handheld().stackSize(1);
    }
    @Override public InteractionResult onUse(Level level,LivingEntity user,InteractionHand hand,ItemStack stack) {
        return use(user,hand,null);
    }
    @Override public InteractionResult onUseOn(UseOnContext ctx) {
        return use(ctx.getPlayer(),ctx.getHand(),ctx);
    }

    private InteractionResult use(LivingEntity user,InteractionHand hand,UseOnContext ctx) {
        if(!(user instanceof ServerPlayer p) || hand!=InteractionHand.MAIN_HAND || !is(p.getMainHandItem())
                || !p.isCreative() || p.isSpectator() || !p.isAlive()) return InteractionResult.PASS;
        var level=p.serverLevel();
        var host=SceneObjects.in(level);
        if(host==null) return InteractionResult.FAIL;
        if(p.isShiftKeyDown()) {
            var hit=host.aim(p);
            if(hit!=null && host.find(hit.scene()) instanceof Panel panel && panel.owner.equals(p.getUUID())) panel.close();
            return InteractionResult.SUCCESS;
        }
        if(ctx==null || host.any(o->o instanceof Panel panel && panel.owner.equals(p.getUUID())) || host.aim(p)!=null)
            return InteractionResult.SUCCESS;
        var block=MovingSpaces.pickBlock(p,p.blockInteractionRange(),1);
        if(block==null || block.face()!=Direction.UP || !block.anchor().block().equals(ctx.getClickedPos())
                || !level.mayInteract(p,ctx.getClickedPos())) return InteractionResult.FAIL;
        var anchor=block.anchor();
        var frame=new SpatialNode();
        if(!anchor.sample(level,frame,-1) || !anchor.canPlace(level,frame.toWorld(BASE),
                new AABB(-.475,-.439,-.475,.475,.84,.475))) return InteractionResult.FAIL;
        if(host.any(o->o instanceof Panel panel && panel.anchor.equals(anchor))) return InteractionResult.FAIL;
        var eye=frame.toLocal(MovingSpaces.worldPosition(level,p.getEyePosition()));
        host.spawn(new Panel(level,p.getUUID(),anchor,Math.atan2(eye.x,eye.z)));
        return InteractionResult.SUCCESS;
    }

    private static PartRay.Surface rect(String name,double x,double y,double z,double w,double h) {
        return new PartRay.Surface(name,new Vec3(x-w,y-h,z),new Vec3(x+w,y-h,z),
                new Vec3(x+w,y+h,z),new Vec3(x-w,y+h,z));
    }
    private static final SceneStream.PartSpec PANEL=new SceneStream.PartSpec("lock_panel",
            PartRay.Region.surfaces(rect("case",0,0,.07,.43,.44),
                    rect("slider_1",-.24,0,.12,.095,.24),rect("slider_2",0,0,.12,.095,.24),
                    rect("slider_3",.24,0,.12,.095,.24)));
    private static final SceneStream.PartSpec KNOB=new SceneStream.PartSpec("lock_knob",null);
    private static final SceneStream.PartSpec BOLT=new SceneStream.PartSpec("lock_bolt",null);

    static final class Panel extends SceneObject {
        final UUID owner;
        final MovingSpaces.Anchor anchor;
        private final double yaw;
        private final Quaterniond identity=new Quaterniond();
        private final int[] detents={3,1,4};
        private final SpatialNode[] knobs=new SpatialNode[3];
        private SpatialNode root,face,bolt;
        private double lift;
        private boolean open;
        private long expires;

        Panel(ServerLevel level,UUID owner,MovingSpaces.Anchor anchor,double yaw) {
            super(level);
            this.owner=owner; this.anchor=anchor; this.yaw=yaw;
        }
        private void set(int i,double value) {
            knobs[i].local(new Vec3((i-1)*.24,(value-.5)*.4,.103),identity);
        }
        @Override protected void build(SceneObjects host) {
            root=stream.anchor(anchor);
            if(!anchor.sample(level,root,-1)) throw new IllegalStateException("Lost reference");
            face=PANEL.mount(stream,"lock",root).local(BASE,new Quaterniond().rotateY(yaw));
            for(int i=0;i<3;i++) {
                knobs[i]=KNOB.mount(stream,"slider_"+(i+1),face);
                set(i,detents[i]/4.0);
            }
            bolt=BOLT.mount(stream,"bolt",face);
            expires=level.getGameTime()+6000;
        }
        @Override protected boolean step(int age) {
            if(level.getGameTime()>=expires || !anchor.supported(level) || !anchor.sample(level,root,-1)) return false;
            double next=open?Math.min(.15,lift+.025):Math.max(0,lift-.025);
            if(next!=lift) {
                lift=next;
                bolt.local(new Vec3(0,lift,0),identity);
            }
            return true;
        }
        private void sound(boolean solved) {
            var p=face.worldPosition();
            level.playSound(null,p.x,p.y,p.z,solved?SoundEvents.AMETHYST_BLOCK_CHIME:SoundEvents.STONE_BUTTON_CLICK_ON,
                    SoundSource.BLOCKS,.55f,solved?1.35f:.85f);
        }
        @Override protected ScenePointer.Drag press(ServerPlayer p,PartRay.Hit hit) {
            if(!TOOL.equals(ScriptItem.idOf(p.getMainHandItem())) || !p.isCreative() || p.isShiftKeyDown()
                    || !hit.key().equals("lock") || hit.surface()==null || p.getViewVector(1).dot(hit.worldNormal())>=0) return null;
            int i=switch(hit.surface()) {
                case "slider_1" -> 0;
                case "slider_2" -> 1;
                case "slider_3" -> 2;
                default -> -1;
            };
            if(i<0) return null;
            double start=detents[i]/4.0;
            var track=new ScenePointer.Slider(hit.localPoint(),new Vec3(0,-.2,0),new Vec3(0,.2,0),start);
            return new ScenePointer.Drag() {
                double value=start;
                @Override public void move(Vec3 local) {
                    value=track.value(local);
                    set(i,value);
                    expires=level.getGameTime()+6000;
                }
                @Override public void cancel() { set(i,start); }
                @Override public void release() {
                    detents[i]=(int)Math.round(value*4);
                    set(i,detents[i]/4.0);
                    boolean solved=detents[0]==1 && detents[1]==3 && detents[2]==2;
                    sound(solved && !open);
                    open=solved;
                }
            };
        }
    }
}
