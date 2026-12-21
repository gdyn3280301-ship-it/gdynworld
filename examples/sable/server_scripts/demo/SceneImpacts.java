package demo;

import com.gaodynasty.gdynworld.api.physics.*;
import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import java.util.ArrayList;
import java.util.function.Consumer;

/** Server-only. One subscription per dimension, no proxy entities or invisible world blocks. */
public final class SceneImpacts {
    public enum Kind { MELEE, PROJECTILE, BLAST }
    /** Direct source and owner can be null. Strength is a gameplay scalar, direction is world-space. */
    public record Hit(Kind kind,Entity direct,Entity owner,String key,Vec3 point,Vec3 local,
                      Vec3 direction,double strength) {}
    public record Target(SceneObject object,String key,Shape shape,Pose current,Pose local,long collider,int first) {
        Vec3 inPart(Pose frame,Vec3 point) { return local.local(frame.local(point)); }
        Vec3 world(Vec3 point) { return current.world(local.world(point)); }
    }
    private final SceneObjects host;
    private final ServerLevel level;
    private final Consumer<ProjectileImpactEvent> shots=this::projectile;
    private final Consumer<ExplosionEvent.Detonate> blasts=this::blast;
    private final java.util.Map<ServerPlayer,Long> last=new java.util.WeakHashMap<>();
    public SceneImpacts(SceneObjects host,ServerLevel level) {
        this.host=host;
        this.level=level;
        NeoForge.EVENT_BUS.addListener(ProjectileImpactEvent.class,shots);
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class,blasts);
    }
    public void detach() {
        NeoForge.EVENT_BUS.unregister(shots);
        NeoForge.EVENT_BUS.unregister(blasts);
        last.clear();
        mining.clear();
    }

    void action(ServerPlayer player,com.gaodynasty.gdynworld.api.script.ScriptEvents.Data data) {
        if(player.isSpectator() || !player.isAlive() || player.level()!=level || player.isUsingItem()) return;
        if(data.bool("stop")) { stop(player); return; }
        long now=level.getGameTime();
        if(!data.tag().hasUUID("scene") || now-last.getOrDefault(player,-100L)<2) return;
        last.put(player,now);
        var hit=data.bool("build")?host.pick(PartRay.lookBlock(player,1)):host.aim(player);
        if(hit==null || !hit.scene().equals(data.tag().getUUID("scene")) || !hit.key().equals(data.str("key"))) return;
        var object=host.find(hit.scene());
        if(object==null) return;
        if(data.bool("build")) {
            if((data.integer("token")!=0 || player instanceof net.neoforged.neoforge.common.util.FakePlayer)
                    && object.canBuild() && player.mayBuild() && level.mayInteract(player,net.minecraft.core.BlockPos.containing(hit.point()))
                    && java.util.Objects.equals(hit.surface(),data.str("surface"))) host.perform(player,
                    data.bool("offhand")?net.minecraft.world.InteractionHand.OFF_HAND:net.minecraft.world.InteractionHand.MAIN_HAND,hit,data.integer("token"));
            return;
        }
        if(data.bool("pick")) { object.pick(player,hit.key()); return; }
        if(!object.canBreak() || !player.mayBuild() || !level.mayInteract(player,net.minecraft.core.BlockPos.containing(hit.point()))) return;
        if(!player.isCreative() && object.miningMaterial(hit.key())!=null) {
            var prior=mining.get(player);
            if(prior==null || !prior.same(object,hit.key(),player)) {
                stop(player);
                prior=new Dig(object,hit.key(),player);
                mining.put(player,prior);
            }
            prior.until=now+7;
            return;
        }
        double scale=player.getAttackStrengthScale(.5f);
        double power=player.getAttributeValue(Attributes.ATTACK_DAMAGE)*(.2+.8*scale*scale);
        player.resetAttackStrengthTicker();
        object.receive(new Hit(Kind.MELEE,player,player,hit.key(),hit.point(),hit.localPoint(),player.getLookAngle(),power));
    }

    private final java.util.Map<ServerPlayer,Dig> mining=new java.util.HashMap<>();
    private static final class Dig {
        final SceneObject target;
        final String key;
        final net.minecraft.world.item.ItemStack tool;
        long until;
        double progress;
        Dig(SceneObject target,String key,ServerPlayer player) {
            this.target=target;
            this.key=key;
            tool=player.getMainHandItem().copy();
        }
        boolean same(SceneObject object,String part,ServerPlayer player) {
            return target==object && key.equals(part) && net.minecraft.world.item.ItemStack.isSameItemSameComponents(tool,player.getMainHandItem());
        }
    }
    private void stop(ServerPlayer player) {
        var dig=mining.remove(player);
        if(dig==null) return;
        int stage=0;
        for(var other:mining.values()) if(other.target==dig.target && other.key.equals(dig.key))
            stage=Math.max(stage,(int)Math.ceil(other.progress*3));
        dig.target.miningStage(dig.key,stage);
    }
    void advanceMining() {
        if(mining.isEmpty()) return;
        for(var player:java.util.List.copyOf(mining.keySet())) {
            var dig=mining.get(player);
            if(dig==null) continue;
            var hit=host.aim(player);
            if(level.getGameTime()>dig.until || player.hasDisconnected() || player.isUsingItem() || !player.mayBuild()
                    || player.isCreative() || hit==null || !dig.same(host.find(hit.scene()),hit.key(),player)
                    || !dig.target.canBreak()) { stop(player); continue; }
            var pos=net.minecraft.core.BlockPos.containing(hit.point());
            var state=dig.target.miningMaterial(dig.key);
            if(state==null || !level.mayInteract(player,pos)) { stop(player); continue; }
            dig.progress+=state.getDestroyProgress(player,level,pos);
            if(dig.progress<1) {
                int stage=(int)Math.ceil(dig.progress*3);
                dig.target.miningStage(dig.key,stage);
                if(level.getGameTime()%4==0) {
                    var point=hit.point();
                    level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                            net.minecraft.core.particles.ParticleTypes.BLOCK,state),point.x,point.y,point.z,2,.04,.04,.04,.02);
                    var sound=state.getSoundType();
                    level.playSound(null,pos,sound.getHitSound(),net.minecraft.sounds.SoundSource.BLOCKS,.25f,.8f);
                }
                continue;
            }
            stop(player);
            player.getMainHandItem().mineBlock(level,state,pos,player);
            level.playSound(null,pos,state.getSoundType().getBreakSound(),net.minecraft.sounds.SoundSource.BLOCKS,1,.8f);
            dig.target.receive(new Hit(Kind.MELEE,player,player,hit.key(),hit.point(),hit.localPoint(),
                    player.getLookAngle(),dig.target.durability(hit.key())));
        }
    }

    private void projectile(ProjectileImpactEvent event) {
        var shot=event.getProjectile();
        if(shot.level()!=level || !(event.getRayTraceResult() instanceof SurfaceHit contact)) return;
        var velocity=shot.getDeltaMovement();
        double power=shot instanceof ThrownTrident?8:shot instanceof AbstractArrow arrow?arrow.getBaseDamage()*velocity.length():1;
        Target[] best={null};
        host.targets(t->{
            if(t.collider==contact.collider && contact.index>=t.first && contact.index<t.first+t.shape.boxes().size()) best[0]=t;
        });
        var t=best[0];
        if(t!=null) t.object.receive(new Hit(Kind.PROJECTILE,shot,shot.getOwner(),t.key,contact.getLocation(),
                t.local.local(contact.local),velocity.normalize(),power));
        // Leave vanilla impact, sound, pickup and loyalty handling intact.
    }

    private void blast(ExplosionEvent.Detonate event) {
        if(event.getLevel()!=level) return;
        var explosion=event.getExplosion();
        var center=explosion.center();
        double reach=explosion.radius()*2;
        if(reach<=0) return;
        var pending=new ArrayList<Runnable>();
        host.targets(t->{
            var local=t.inPart(t.current,center);
            double best=reach;
            Vec3 closest=null;
            for(var box:t.shape.boxes()) {
                var p=box.local().local(local);
                var h=box.size().scale(.5);
                var q=box.local().world(new Vec3(Math.clamp(p.x,-h.x,h.x),Math.clamp(p.y,-h.y,h.y),Math.clamp(p.z,-h.z,h.z)));
                if(q.distanceTo(local)>=best) continue;
                if(level.clip(new ClipContext(center,t.world(q),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,
                        net.minecraft.world.phys.shapes.CollisionContext.empty())).getType()!=HitResult.Type.MISS) continue;
                closest=q;
                best=q.distanceTo(local);
            }
            if(closest==null) return;
            var point=t.world(closest);
            var impact=new Hit(Kind.BLAST,explosion.getDirectSourceEntity(),explosion.getIndirectSourceEntity(),t.key,
                    point,closest,point.subtract(center).normalize(),(reach-best)*4);
            pending.add(()->{ if(t.object.active()) t.object.receive(impact); });
        });
        pending.forEach(Runnable::run);
    }
}
