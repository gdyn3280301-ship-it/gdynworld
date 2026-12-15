import com.gaodynasty.gdynworld.api.script.client.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.*;

public class AuroraTrails extends ClientScript {
    private final Map<Player,Pair> paths=new WeakHashMap<>();
    private static final class Pair {
        final List<Vec3> left=new ArrayList<>(), right=new ArrayList<>();
    }

    private static boolean visible(Player player,Minecraft mc) {
        return !player.isRemoved() && !player.isInvisible() && !player.isSpectator() && !player.isCrouching()
                && !(player==mc.player && mc.options.getCameraType().isFirstPerson())
                && player.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition())<48*48;
    }

    @Override public void tick() {
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.isPaused()) return;
        boolean fast=mc.options.graphicsMode().get()==GraphicsStatus.FAST;
        paths.keySet().removeIf(p->p.level()!=mc.level || !visible(p,mc));
        int budget=fast?8:24;
        for(var player:mc.level.players()) {
            if(!visible(player,mc)) continue;
            if(budget--<=0) { paths.remove(player); continue; }
            var pair=paths.computeIfAbsent(player,k->new Pair());
            boolean moving=player.isSprinting() || player.isFallFlying();
            boolean spark=player.tickCount%(fast?6:moving?2:4)==0;
            int length=fast || !moving?0:10;
            sample(player,"wing_tip_l",pair.left,length,spark);
            sample(player,"wing_tip_r",pair.right,length,spark);
        }
    }

    private static void sample(Player player,String node,List<Vec3> line,int length,boolean spark) {
        var socket=ClientBones.socket(player,"demo:aurora_wings",node);
        if(socket==null) { line.clear(); return; }
        var p=socket.position();
        if(!line.isEmpty() && line.getLast().distanceToSqr(p)>16) line.clear();
        line.add(p);
        while(line.size()>length) line.removeFirst();
        if(spark) {
            var v=socket.forward().scale(0.025);
            player.level().addParticle(ParticleTypes.END_ROD,p.x,p.y,p.z,v.x,v.y,v.z);
        }
    }

    @Override public void renderWorld(WorldDraw draw) {
        if(paths.isEmpty()) return;
        var mc=Minecraft.getInstance();
        Vec3 origin=draw.camera();
        var batch=new MeshFx(origin,1024);
        paths.forEach((player,pair)->{
            if(!visible(player,mc)) return;
            ribbon(batch,pair.left,origin,0xB44DF4FF);
            ribbon(batch,pair.right,origin,0xB4958AFF);
        });
        if(batch.triangles()>0) batch.draw(draw);
    }

    private static void ribbon(MeshFx batch,List<Vec3> points,Vec3 origin,int color) {
        if(points.size()<2) return;
        var local=new ArrayList<Vec3>(points.size());
        for(var p:points) local.add(p.subtract(origin));
        batch.particle(Mesh.ribbon(local,0.065f,Vec3.ZERO,color),origin,1,-1);
    }

    @Override public void close() { paths.clear(); }
}
