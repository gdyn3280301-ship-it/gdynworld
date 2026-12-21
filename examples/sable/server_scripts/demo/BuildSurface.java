package demo;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.MovingSpaces;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Server thread. The first use creates one connected support plane, never converts terrain. */
public final class BuildSurface implements AutoCloseable {
    private static final Colliders.Shape CELL=
            Colliders.box(1,1,1);
    private Pose first;
    private final MovingSpaces.Grid grid;
    private SceneObjects owner;
    private final ServerLevel level;
    private final Block support;
    private final int width,depth;

    private BuildSurface(ServerLevel level,MovingSpaces.Grid grid,Block support,int width,int depth) {
        this.level=level;
        this.grid=grid;
        this.support=support;
        this.width=width;
        this.depth=depth;
    }
    private static Pose bottom(Pose firstCell) {
        return new Pose(firstCell.world(new Vec3(0,-1.002,0)),firstCell.rotation());
    }
    public static BuildSurface create(SceneObjects owner,ServerLevel level,Pose firstCell,int width,int depth) {
        if(width<1 || depth<1 || width>8 || depth>8) throw new IllegalArgumentException("Invalid surface");
        var block=BlockScript.blockOf("demo:deck_support");
        if(block==null) return null;
        var state=block.defaultBlockState();
        var grid=MovingSpaces.newGrid(owner,level,bottom(firstCell),state).orElse(null);
        if(grid==null) return null;
        var result=new BuildSurface(level,grid,block,width,depth);
        boolean ready=false;
        try {
            for(int x=0;x<width;x++) for(int z=0;z<depth;z++)
                if((x!=0 || z!=0) && !grid.put(new BlockPos(x,0,z),state)) return null;
            ready=result.follow(firstCell);
            if(!ready) return null;
            result.owner=owner;
            owner.surfaces.put(result.origin().space(),result);
            return owner.own(result);
        } finally { if(!ready) result.close(); }
    }
    public MovingSpaces.Anchor origin() { return grid.origin(); }
    public boolean follow(Pose firstCell) {
        if(!grid.follow(bottom(firstCell))) return false;
        first=firstCell;
        return true;
    }
    private Pose cell(int x,int y,int z) {
        return new Pose(first.world(new Vec3(x,y-.5,z)),first.rotation());
    }
    // Native follow-on placements, including both halves of multi-block items.
    boolean blocked(BlockPos pos) {
        var d=pos.subtract(origin().block());
        var candidate=cell(d.getX(),d.getY(),d.getZ());
        return !owner.clearGeometry(CELL,candidate,this);
    }
    // Bound the probes by the incoming part, independent of plot size or tower height.
    boolean overlaps(Colliders.Shape shape,Pose pose) {
        if(!grid.active()) return false;
        for(var box:shape.boxes()) {
            var center=first.local(pose.world(box.local().position())).add(0,.5,0);
            double r=.5*box.size().length()+.5;
            for(int x=(int)Math.ceil(center.x-r);x<=center.x+r;x++)
                for(int y=(int)Math.ceil(center.y-r);y<=center.y+r;y++)
                    for(int z=(int)Math.ceil(center.z-r);z<=center.z+r;z++) {
                        var pos=origin().block().offset(x,y,z);
                        if(!level.hasChunkAt(pos)) continue;
                        var state=level.getBlockState(pos);
                        if(state.isAir() || state.is(support) || !origin().space().equals(MovingSpaces.anchor(level,pos).space())) continue;
                        if(Colliders.overlaps(pose,box,cell(x,y,z),CELL.boxes().getFirst())) return true;
                    }
        }
        return false;
    }
    boolean put(BlockPos offset,net.minecraft.world.level.block.state.BlockState state) {
        return offset.getY()>0 && !blocked(origin().block().offset(offset)) && grid.put(offset,state);
    }

    /** Only the server determines the cell, face, hit fraction and actual held stack. */
    public boolean use(ServerPlayer player,int x,int z,double dx,double dz,InteractionHand hand,int token) {
        if(x<0 || z<0 || x>=width || z>=depth || !grid.active() || player.serverLevel()!=level) return false;
        var stack=player.getItemInHand(hand);
        if(!(stack.getItem() instanceof BlockItem item) || item.getBlock()==support
                || player.getCooldowns().isOnCooldown(item) || !item.isEnabled(level.enabledFeatures())) return false;
        var cell=origin().block().offset(x,0,z);
        if(!ours(cell) || !level.getBlockState(cell.above()).canBeReplaced()) return false;
        var point=Vec3.atCenterOf(cell).add(Math.clamp(dx,-.49999,.49999),.5,Math.clamp(dz,-.49999,.49999));
        // Automation has no predicting client. A real player must issue exactly one vanilla use packet.
        if(token==0 || player instanceof net.neoforged.neoforge.common.util.FakePlayer)
            return player.gameMode.useItemOn(player,level,stack,hand,new BlockHitResult(point,Direction.UP,cell,false)).consumesAction();
        var ready=com.gaodynasty.gdynworld.api.script.ScriptEvents.of("demo:use_surface")
                .integer("token",token).vec("point",point);
        ready.tag().put("cell",MovingSpaces.anchor(level,cell).encode());
        ready.to(player);
        return true;
    }
    private boolean ours(BlockPos pos) {
        return level.hasChunkAt(pos) && origin().space().equals(MovingSpaces.anchor(level,pos).space())
                && level.getBlockState(pos).is(support);
    }
    @Override public void close() {
        try {
            if(!grid.active()) return;
            // Remove only the temporary support in this UUID. Leave actual blocks and inventory to Sable.
            for(int x=width-1;x>=0;x--) for(int z=depth-1;z>=0;z--) {
                var pos=origin().block().offset(x,0,z);
                if(ours(pos)) level.removeBlock(pos,false);
            }
        } finally {
            if(owner!=null) { owner.surfaces.remove(origin().space(),this); owner.disown(this); owner=null; }
            grid.close();
        }
    }
}
