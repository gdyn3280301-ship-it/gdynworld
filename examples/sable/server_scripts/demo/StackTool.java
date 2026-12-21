package demo;

import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import com.gaodynasty.gdynworld.api.physics.SpatialNode;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import static demo.StackParts.*;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.physics.BlockMotion;
import com.gaodynasty.gdynworld.api.physics.Handle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.network.chat.Component;
import java.util.UUID;

/** Creative sandbox. World blocks are read-only references, never collected into a machine. */
public final class StackTool extends ItemScript {
    public String id() { return "demo:stack_tool"; }
    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:item/blaze_rod").handheld().stackSize(1);
    }
    @Override public InteractionResult onUse(Level level,LivingEntity user,InteractionHand hand,ItemStack stack) {
        return use(user,hand,null);
    }
    @Override public InteractionResult onUseOn(UseOnContext ctx) {
        return use(ctx.getPlayer(),ctx.getHand(),ctx.getClickedPos());
    }

    private InteractionResult use(LivingEntity user,InteractionHand hand,net.minecraft.core.BlockPos clicked) {
        if(!(user instanceof ServerPlayer player) || hand!=InteractionHand.MAIN_HAND || !player.isCreative()
                || !player.isAlive() || player.isSpectator() || !is(player.getMainHandItem())) return InteractionResult.PASS;
        var level=player.serverLevel();
        var objects=SceneObjects.in(level);
        if(objects==null || player.getCooldowns().isOnCooldown(item())) return InteractionResult.FAIL;
        player.getCooldowns().addCooldown(item(),5);
        var hit=objects.aim(player);
        if(hit!=null) {
            return objects.find(hit.scene()) instanceof Rig rig && rig.owner.equals(player.getUUID())
                    && rig.edit(player,hit) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }
        var block=MovingSpaces.pickBlock(player,player.blockInteractionRange(),1);
        if(clicked==null || player.isShiftKeyDown() || block==null || !clicked.equals(block.anchor().block())
                || !level.mayInteract(player,clicked) || block.face()!=Direction.UP
                || objects.any(o->o instanceof Rig r && r.owner.equals(player.getUUID())))
            return InteractionResult.FAIL;
        var frame=block.anchor();
        var pose=new SpatialNode();
        if(!frame.sample(level,pose,-1) || !clear(objects,level,DECK.shape(),target(pose,0)))
            return InteractionResult.FAIL;
        var off=player.getOffhandItem();
        boolean wing=off.is(net.minecraft.world.item.Items.FEATHER);
        if(wing) {
            var root=target(pose,0);
            if(!clear(objects,level,WING.shape(),new Pose(root.world(WING_AT),root.rotation()))
                    || !clear(objects,level,ENGINE.shape(),new Pose(root.world(WING_AT.add(ENGINE_AT)),root.rotation()))) return InteractionResult.FAIL;
        }
        objects.spawn(new Rig(level,frame,player.getUUID(),wing,off.is(net.minecraft.world.item.Items.STONE)));
        return InteractionResult.SUCCESS;
    }

    private static final Vec3 WING_AT=new Vec3(2.8,0,0), ENGINE_AT=new Vec3(.5,.14,0);
    private static Pose target(SpatialNode frame,int age) {
        return new Pose(frame.toWorld(new Vec3(0,1.45+.14*Math.sin(.04*age),0)),
                frame.worldRotation(new Quaterniond()).rotateY(.008*age).rotateZ(.22));
    }

    private static boolean clear(SceneObjects host,ServerLevel level,Shape shape,Pose pose) {
        if(!BlockMotion.sweep(level,shape,pose,Vec3.ZERO,BlockMotion.SOLID).ok()) return false;
        double radius=0;
        for(var b:shape.boxes()) radius=Math.max(radius,b.local().position().length()+b.size().length()/2);
        var area=new AABB(pose.position(),pose.position()).inflate(radius);
        if(!level.getWorldBorder().isWithinBounds(area)) return false;
        for(var entity:level.getEntitiesOfClass(LivingEntity.class,area,e->!e.isSpectator())) {
            var b=entity.getBoundingBox();
            if(intersects(shape,pose,Colliders.box(b.getXsize(),b.getYsize(),b.getZsize()),new Pose(b.getCenter()))) return false;
        }
        return host.clearGeometry(shape,pose,null);
    }

    static final class Rig extends SceneObject {
        final UUID owner;
        private final MovingSpaces.Anchor anchor;
        private final SpatialNode frame=new SpatialNode();
        private SceneObjects host;
        private SceneAssembly tree;
        private Collider body;
        // The level clock advances between collider commit (Pre) and projectile ticks.
        private Pose committed,prior;
        private int phase;
        private Shape shape;
        private final java.util.Map<String,BuildSurface> grids=new java.util.HashMap<>();
        private int sequence;
        MovingSpaces.Anchor buildAnchor(String key) {
            var binding=grids.get(key);
            return binding==null?null:binding.origin();
        }
        @Override protected boolean intersectsPart(Shape candidate,Pose at) {
            return body!=null && intersects(candidate,at,shape,body.pose());
        }
        final boolean wing,fixed;
        private java.util.List<Fragment> fragments;
        Rig(ServerLevel level,MovingSpaces.Anchor anchor,UUID owner,boolean wing,boolean fixed) {
            super(level);
            this.wing=wing;
            this.fixed=fixed;
            this.owner=owner;
            this.anchor=anchor;
        }
        @Override protected void build(SceneObjects objects) {
            host=objects;
            if(!anchor.sample(level,frame,-1)) throw new IllegalStateException("Missing anchor");
            var p=target(frame,0);
            tree=new SceneAssembly(stream,null,DECK.template(),p.position(),p.rotation());
            selectable(true);
            buildable(true);
            breakable(10);
            pickable("demo:stack_tool");
            if(wing) {
                tree.place("base","wing_root",WING.template(),"wing",WING_AT,new Quaterniond(),null);
                tree.attach("wing","engine_mount",ENGINE.template(),"base","engine",0,null);
            }
            track(new Handle() {
                public boolean active() { return Rig.this.active(); }
                public void close() {
                    try {
                        for(var surface:grids.values()) surface.close();
                        grids.clear();
                    } finally {
                        if(body!=null) body.close();
                    }
                }
            });
            rebuild();
        }
        private void rebuild() {
            if(fragments!=null) for(var f:fragments) if(tree.find(f.key())==null) forgetDamage(f.key());
            fragments=branch(tree.root());
            shape=compound(fragments);
            var next=Colliders.create(host,level,shape,pose(tree.root().node),Motion.KINEMATIC);
            if(body!=null) body.close();
            body=next;
            if(committed==null) prior=committed=body.pose();
            stream.follow(body.id());
        }
        private void sync() {
            var p=body.pose();
            tree.root().node.local(p.position(),p.rotation());
        }
        private void followGrids() {
            grids.entrySet().removeIf(entry->{
                var part=tree.find(entry.getKey());
                if(part!=null && entry.getValue().follow(definition(part).site().frame(part.node))) return false;
                stream.frame(entry.getKey(),null,null);
                entry.getValue().close();
                return true;
            });
        }
        @Override protected boolean step(int age) {
            if(!anchor.supported(level) || !anchor.sample(level,frame,-1)) return false;
            prior=committed;
            committed=body.pose();
            sync();
            followGrids();
            // A blocked deck must retry the same step, not catch up by jumping ahead.
            if(!fixed && !body.blocked()) phase++;
            body.moveTo(target(frame,phase));
            return true;
        }

        private Pose previous() {
            return committed.equals(body.pose())?prior:committed;
        }
        @Override protected void targets(java.util.function.Consumer<SceneImpacts.Target> sink) {
            int first=0;
            for(var f:fragments) {
                sink.accept(new SceneImpacts.Target(this,f.key(),f.piece().shape(),body.pose(),f.local(),body.id(),first));
                first+=f.piece().shape().boxes().size();
            }
        }
        @Override protected net.minecraft.world.level.block.state.BlockState miningMaterial(String key) {
            return Blocks.OAK_PLANKS.defaultBlockState();
        }
        @Override protected double durability(String key) { return key.equals("base")?20:10; }
        @Override protected void onBroken(SceneImpacts.Hit hit) {
            var part=tree.find(hit.key());
            sync();
            var before=previous();
            var now=body.pose();
            var start=pose(part.node);
            var speed=start.position().subtract(before.world(now.local(start.position())));
            var spin=now.rotation().mul(before.rotation().invert());
            var drop=new FallingParts(level,branch(part),start,speed,spin,hit.direction());
            if(part==tree.root()) close();
            else {
                tree.removeBranch(part.key);
                followGrids();
                rebuild();
            }
            host.spawn(drop);
        }

        @Override protected String templateItem(String key) {
            var part=tree.find(key);
            return part!=null && definition(part)==ENGINE?"demo:stack_engine":super.templateItem(key);
        }
        @Override protected boolean usePart(ServerPlayer player,PartRay.Hit hit,InteractionHand hand) {
            var held=player.getItemInHand(hand);
            if("demo:stack_tool".equals(ScriptItem.idOf(held)))
                return hand==InteractionHand.MAIN_HAND && player.isCreative() && owner.equals(player.getUUID()) && edit(player,hit);
            if(!"demo:stack_engine".equals(ScriptItem.idOf(held))) return super.usePart(player,hit,hand);
            if(!owner.equals(player.getUUID()) || !player.mayBuild() || hit.surface()==null) return false;
            sync();
            var part=tree.attach(hit.key(),hit.surface(),ENGINE.template(),"base","motor"+(++sequence),0,
                    node->clear(host,level,ENGINE.shape(),pose(node)));
            if(part==null) return false;
            rebuild();
            if(!player.isCreative()) held.shrink(1);
            level.playSound(null,BlockPos.containing(hit.point()),net.minecraft.sounds.SoundEvents.METAL_PLACE,
                    net.minecraft.sounds.SoundSource.BLOCKS,1,1);
            return true;
        }

        boolean edit(ServerPlayer player,PartRay.Hit hit) {
            sync();
            var part=tree.find(hit.key());
            if(part==null) return false;
            if(player.isShiftKeyDown()) {
                if(part==tree.root()) { close(); return true; }
                if(!tree.removeBranch(part.key)) return false;
                followGrids();
                rebuild();
                return true;
            }
            if(hit.surface()==null) return false;
            if(player.getOffhandItem().is(net.minecraft.world.item.Items.STICK)) {
                var site=definition(part).site();
                if(site==null || !site.face().equals(hit.surface())) return false;
                var at=hit.localPoint();
                if(tree.placeFree(part.key,hit.surface(),CAP.template(),"pad"+(++sequence),at,new Quaterniond(),
                        node->clear(host,level,CAP.shape(),pose(node)))==null) return false;
                rebuild();
                return true;
            }
            return switch(hit.surface()) {
                case "mount" -> place(part,"mount",RACK,new Vec3(
                        Math.clamp(hit.localPoint().x,-.9,.9),.16,Math.clamp(hit.localPoint().z,-.4,.4)),0);
                case "slot" -> place(part,"slot",INSERT,new Vec3(0,.12,0),0);
                case "stack" -> place(part,"stack",CAP,new Vec3(0,.54,0),.18);
                case "grid" -> buildGrid(player,part);
                default -> false;
            };
        }
        private boolean place(SceneAssembly.Part parent,String face,Piece piece,Vec3 at,double yaw) {
            if(tree.place(parent.key,face,piece.template(),piece.template().id(),at,new Quaterniond().rotationY(yaw),
                    node->clear(host,level,piece.shape(),pose(node)))==null) return false;
            rebuild();
            return true;
        }
        private void message(ServerPlayer player,String key) {
            player.displayClientMessage(Component.translatable("demo.stack."+key),true);
        }
        @Override protected boolean placeBlock(ServerPlayer player,PartRay.Hit hit,net.minecraft.world.InteractionHand hand,int token) {
            var stack=player.getItemInHand(hand);
            if(!(stack.getItem() instanceof net.minecraft.world.item.BlockItem item) || stack.isEmpty()) return false;
            sync();
            var part=tree.find(hit.key());
            var site=part==null?null:definition(part).site();
            if(site==null || !site.face().equals(hit.surface())) { message(player,"surface"); return false; }
            var cell=site.frame(part.node);
            var local=hit.localPoint().subtract(site.first());
            int x=Math.clamp((int)Math.floor(local.x+.5),0,site.width()-1);
            int z=Math.clamp((int)Math.floor(local.z+.5),0,site.depth()-1);
            var center=cell.world(new Vec3(x,.5,z));
            if(!level.mayInteract(player,BlockPos.containing(center)) || level.isOutsideBuildHeight(BlockPos.containing(center))
                    || !clear(host,level,Colliders.box(1,1,1),new Pose(center,cell.rotation()))) {
                message(player,"blocked"); return false;
            }
            var surface=grids.get(part.key);
            boolean initial=surface==null;
            if(initial) {
                surface=BuildSurface.create(host,level,cell,site.width(),site.depth());
                if(surface==null) { message(player,"no_sable"); return false; }
            }
            if(!surface.use(player,x,z,local.x-x,local.z-z,hand,token)) {
                message(player,"blocked");
                if(initial) surface.close();
                return false;
            }
            if(initial) bind(part,site,surface);
            return true;
        }
        private void bind(SceneAssembly.Part part,Site site,BuildSurface surface) {
            grids.put(part.key,surface);
            stream.frame(part.key,surface.origin(),new Vec3(0,.499,0).subtract(site.first()));
        }
        private boolean buildGrid(ServerPlayer player,SceneAssembly.Part part) {
            if(grids.containsKey(part.key)) return false;
            var site=definition(part).site();
            var p=site.frame(part.node);
            if(!level.mayInteract(player,BlockPos.containing(p.position()))
                    || !clear(host,level,Colliders.box(1,3,1),new Pose(p.world(new Vec3(0,1.5,0)),p.rotation()))) return false;
            var surface=BuildSurface.create(host,level,p,1,1);
            if(surface==null) { message(player,"no_sable"); return false; }
            if(!surface.put(BlockPos.ZERO.above(),Blocks.REDSTONE_BLOCK.defaultBlockState())
                    || !surface.put(BlockPos.ZERO.above(2),Blocks.REDSTONE_LAMP.defaultBlockState())
                    || !surface.put(BlockPos.ZERO.above(3),Blocks.BARREL.defaultBlockState())) {
                surface.close();
                return false;
            }
            bind(part,site,surface);
            return true;
        }
    }
}
