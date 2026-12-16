import com.gaodynasty.gdynworld.api.script.client.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import visuals.FxTrail;

public class AuroraTrails extends ClientScript {
    private final Map<Player,Pair> paths=new WeakHashMap<>();
    private static final class Pair {
        final FxTrail left=new FxTrail(10,4), right=new FxTrail(10,4);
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
            boolean trace=!fast && moving;
            sample(player,"wing_tip_l",pair.left,trace,spark);
            sample(player,"wing_tip_r",pair.right,trace,spark);
        }
    }

    private static void sample(Player player,String node,FxTrail line,boolean trace,boolean spark) {
        var socket=ClientBones.socket(player,"demo:aurora_wings",node);
        if(socket==null) { line.clear(); return; }
        var p=socket.position();
        if(trace) line.sample(player.tickCount,p);
        else line.clear();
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
            ribbon(batch,player,"wing_tip_l",pair.left,origin,0xB44DF4FF);
            ribbon(batch,player,"wing_tip_r",pair.right,origin,0xB4958AFF);
        });
        if(batch.triangles()>0) batch.draw(draw);
    }

    private static void ribbon(MeshFx batch,Player player,String node,FxTrail line,Vec3 origin,int color) {
        if(line.samples()==0) return;
        Vec3 head=FxTrail.anchor(player,"demo:aurora_wings",node);
        if(head!=null) line.append(batch,origin,head,.065f,color);
        else line.clear();
    }

    @Override public void close() { paths.clear(); }
}
