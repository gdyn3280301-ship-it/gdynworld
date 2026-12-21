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

import java.util.ArrayList;
import java.util.UUID;

/** Creative sandbox. World blocks are read-only references, never collected into a machine. */
public final class AssemblyTool extends ItemScript {
    public String id() { return "demo:assembly_tool"; }
    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:item/spyglass").handheld().stackSize(1);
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
                    && rig.edit(objects,hit,player.isShiftKeyDown()) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }
        var block=MovingSpaces.pickBlock(player,player.blockInteractionRange(),1);
        if(clicked==null || player.isShiftKeyDown() || block==null || !clicked.equals(block.anchor().block())
                || !level.mayInteract(player,clicked) || block.face()!=Direction.UP
                || objects.any(o->o instanceof Rig r && r.owner.equals(player.getUUID())))
            return InteractionResult.FAIL;
        var frame=block.anchor();
        var pose=new SpatialNode();
        if(!frame.sample(level,pose,-1) || !clear(objects,level,frame,pose.toWorld(BASE)))
            return InteractionResult.FAIL;
        objects.spawn(new Rig(level,frame,player.getUUID()));
        return InteractionResult.SUCCESS;
    }

    private static final Vec3 BASE=new Vec3(0,.75,0);
    private static final AABB BOX=new AABB(-.25,-.25,-.25,.25,.25,.25);
    private static final SceneAssembly.Template MODULE=module();

    static SceneAssembly.Template module() {
        var sockets=new ArrayList<SceneAssembly.Socket>();
        for(var face:Direction.values()) {
            var n=Vec3.atLowerCornerOf(face.getNormal());
            sockets.add(new SceneAssembly.Socket(face.getName(),"stud",face.getAxis()==Direction.Axis.Y?5:2,n.scale(.25),n,
                    face.getAxis()==Direction.Axis.Y?new Vec3(0,0,1):new Vec3(0,1,0)));
        }
        return new SceneAssembly.Template("demo:module",new SceneStream.PartSpec("module",new PartRay.Region(BOX)),sockets);
    }

    private static boolean clear(SceneObjects host,ServerLevel level,MovingSpaces.Anchor anchor,Vec3 point) {
        return anchor.canPlace(level,point,BOX.deflate(.001)) && !host.any(o->o instanceof Rig r && r.occupied(point));
    }

    static final class Rig extends SceneObject {
        final UUID owner;
        private final MovingSpaces.Anchor anchor;
        private SpatialNode frame;
        private SceneAssembly assembly;
        private int sequence;
        private long expires;
        Rig(ServerLevel level,MovingSpaces.Anchor anchor,UUID owner) {
            super(level);
            this.owner=owner;
            this.anchor=anchor;
        }
        @Override protected void build(SceneObjects host) {
            frame=stream.anchor(anchor);
            if(!anchor.sample(level,frame,-1)) throw new IllegalStateException("Missing anchor");
            assembly=new SceneAssembly(stream,frame,MODULE,BASE,new Quaterniond());
            expires=level.getGameTime()+6000;
        }
        boolean occupied(Vec3 point) {
            return assembly.any(part->part.node.worldPosition().distanceToSqr(point)<.24999);
        }
        @Override protected boolean step(int age) {
            return level.getGameTime()<expires && anchor.supported(level) && anchor.sample(level,frame,-1);
        }
        @Override protected boolean usePart(ServerPlayer player,PartRay.Hit hit,InteractionHand hand) {
            return hand==InteractionHand.MAIN_HAND && player.isCreative() && owner.equals(player.getUUID())
                    && "demo:assembly_tool".equals(ScriptItem.idOf(player.getMainHandItem()))
                    && edit(SceneObjects.in(level),hit,player.isShiftKeyDown());
        }
        boolean edit(SceneObjects host,PartRay.Hit hit,boolean remove) {
            var part=assembly.find(hit.key());
            if(part==null || !id().equals(hit.scene())) return false;
            if(remove) {
                if(!part.leaf()) return false;
                if(part==assembly.root()) { close(); return true; }
                if(!assembly.removeLeaf(part.key)) return false;
            } else {
                var face=hit.face();
                if(face==null) return false;
                if(assembly.attach(part.key,face.getName(),MODULE,face.getOpposite().getName(),
                        "m"+(sequence+1),0,pose->clear(host,level,anchor,pose.worldPosition()))==null) return false;
                sequence++;
            }
            expires=level.getGameTime()+6000;
            return true;
        }
    }
}
