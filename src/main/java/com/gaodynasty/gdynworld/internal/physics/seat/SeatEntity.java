package com.gaodynasty.gdynworld.internal.physics.seat;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.internal.mixin.LivingInputAccessor;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.function.IntFunction;

/** 看不见的座位：跟着刚体走，坐的人骑着它。没人坐、刚体没了就消失，不存档。 */
public final class SeatEntity extends Entity {
    private static final EntityDataAccessor<Integer> BODY = SynchedEntityData.defineId(SeatEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Vector3f> LOCAL = SynchedEntityData.defineId(SeatEntity.class, EntityDataSerializers.VECTOR3);
    /** 客户端世界里的座位。 */
    private static final java.util.Set<SeatEntity> CLIENT = new java.util.LinkedHashSet<>();

    private static final java.util.Map<RigidBody,java.util.Set<SeatEntity>> SERVER = new java.util.IdentityHashMap<>();

    public static void collect(RigidBody body,java.util.List<Passage> out) {
        var seats=SERVER.get(body);
        if (seats!=null) for (var seat:seats) if (!seat.isRemoved() && seat.isVehicle()) out.add(new Passage(seat));
    }

    private int marked, consumed, simulated, sent;
    private Seats.Input command, applied;

    void mark(int sequence) {
        if (sequence>marked && sequence-marked<=4096) marked=sequence;
    }

    /** Latch only inputs actually queried by a controller before a physics step. */
    public static void driving(RigidBody body,boolean begin) {
        if (SERVER.isEmpty()) return;
        var seats=SERVER.get(body);
        if (seats==null) return;
        for (var seat:seats) {
            if (!begin) {
                seat.simulated=seat.consumed;
                seat.applied=seat.command;
            } else if (seat.simulated>seat.sent && seat.applied!=null && seat.getFirstPassenger() instanceof ServerPlayer p) {
                seat.sent=seat.simulated;
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new DriveSync.Ack(seat.getId(),
                        body.syncId(),seat.sent,p.serverLevel().getServer().getTickCount(),body.pose(),body.velocity(),body.spin(),seat.applied));
            }
        }
    }

    private BodyBase body;
    private Float heading;
    private boolean led;
    private boolean transferring;

    /** One occupied seat. Keep the original seat until every rider has arrived. */
    public static final class Passage {
        private final SeatEntity seat;
        private final Vec3 local;
        private final float yaw, pitch;
        private final Vec3 velocity;
        private LivingEntity rider;
        private boolean moved;

        private void checkRider() {
            if (!rider.isAlive() || rider.isRemoved()
                    || rider instanceof ServerPlayer player && player.hasDisconnected())
                throw new IllegalStateException("Passenger unavailable during transfer");
        }

        public void checkDestination(BodyBase target) {
            checkRider();
            if (!(rider.getVehicle() instanceof SeatEntity now) || now.body!=target || now.isRemoved()
                    || rider.level()!=target.level() || !target.active()
                    || new Vec3(now.entityData.get(LOCAL)).distanceToSqr(local)>1e-6)
                throw new IllegalStateException("Passenger left destination before commit");
        }

        public Passage(SeatEntity seat) {
            if (seat.getPassengers().size()!=1 || !(seat.getFirstPassenger() instanceof LivingEntity who)
                    || !who.isAlive() || who.isVehicle() || seat.body==null)
                throw new IllegalStateException("Unsupported passenger tree");
            this.seat=seat;
            rider=who;
            local=new Vec3(seat.entityData.get(LOCAL));
            yaw=who.getYRot();
            pitch=who.getXRot();
            velocity=who.getDeltaMovement();
        }

        public java.util.UUID bodyId() { return seat.body.id(); }

        private void detach(SeatEntity from) {
            from.transferring=true;
            try { rider.stopRiding(); }
            finally { from.transferring=false; }
            if (rider.isPassenger()) throw new IllegalStateException("Passenger refused dismount");
        }

        private void travel(BodyBase target,float y,float x,Vec3 speed) {
            var at=target.pose().world(local);
            var transition=new net.minecraft.world.level.portal.DimensionTransition(target.level(),
                    at,speed,y,x,net.minecraft.world.level.portal.DimensionTransition.PLACE_PORTAL_TICKET);
            if (!(rider.changeDimension(transition) instanceof LivingEntity result))
                throw new IllegalStateException("Passenger dimension change denied");
            rider=result;
            moved=true;
            checkRider();
            if (rider.level()!=target.level()) throw new IllegalStateException("Passenger redirected during transfer");
            rider.setYRot(y);
            rider.setXRot(x);
            rider.setYHeadRot(y);
            rider.setDeltaMovement(speed);
            rider.fallDistance=0;
        }

        public void arrive(BodyBase target, com.gaodynasty.gdynworld.internal.portal.Way way) {
            checkRider();
            if (rider.getVehicle()!=seat) throw new IllegalStateException("Seat changed");
            float[] view=way==null ? new float[]{yaw,pitch} : way.look(yaw,pitch,0);
            detach(seat);
            travel(target,view[0],view[1],Vec3.ZERO);
            if (!sit(rider,target,local)) throw new IllegalStateException("Could not restore destination seat");
        }

        public void rollback() {
            if (rider instanceof ServerPlayer player) {
                SeatRecovery.remember(player,seat.body,local);
                if (player.hasDisconnected() || player.isRemoved()) return;
            }
            if (rider.getVehicle()==seat || !rider.isAlive()) return;
            if (moved) {
                if (rider.getVehicle() instanceof SeatEntity other) {
                    detach(other);
                    other.discard();
                }
                travel(seat.body,yaw,pitch,velocity);
            }
            if (!rider.startRiding(seat,true)) throw new IllegalStateException("Could not restore original seat");
        }

        public void receipt(net.minecraft.nbt.ListTag out) {
            if (rider instanceof ServerPlayer player) SeatRecovery.receipt(player,out);
        }

        public void finish() { seat.discard(); }
    }

    public SeatEntity(EntityType<?> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    public static boolean sit(LivingEntity who, BodyBase body, Vec3 local) {
        if (who.level()!=body.level() || !who.isAlive() || rider(body, local) != null) return false;
        var seat = new SeatEntity(GdynEntities.SEAT.get(), body.level());
        seat.body = body;
        seat.entityData.set(BODY, body.net);
        seat.entityData.set(LOCAL, local.toVector3f());
        seat.setPos(body.pose().world(local));
        if (!body.level().addFreshEntity(seat)) return false;
        if (who.startRiding(seat, true)) {
            if (who instanceof ServerPlayer player) SeatRecovery.remember(player,body,local);
            return true;
        }
        seat.discard();
        return false;
    }

    public static @Nullable LivingEntity rider(RigidBody body, Vec3 local) {
        if (!(body instanceof BodyBase b)) return null;
        double r = b.radius + 2;
        for (var s : b.level().getEntitiesOfClass(SeatEntity.class, new AABB(b.position(), b.position()).inflate(r), s -> s.body == b))
            if (new Vec3(s.entityData.get(LOCAL)).distanceToSqr(local) < 0.01 && s.getFirstPassenger() instanceof LivingEntity e) return e;
        return null;
    }

    /** 坐着的刚体编号，两端都有。 */
    public int net() {
        return entityData.get(BODY);
    }

    public @Nullable RigidBody body() {
        return body;
    }

    public static Seats.Input input(LivingEntity who) {
        if (!(who instanceof ServerPlayer p)) return Seats.Input.NONE;
        var input=new Seats.Input(Mth.clamp(p.zza,-1,1),Mth.clamp(p.xxa,-1,1),((LivingInputAccessor)p).gdynworld$jumping());
        if (p.getVehicle() instanceof SeatEntity seat && seat.marked>0) {
            seat.command=input;
            seat.consumed=seat.marked;
        }
        return input;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(BODY, 0);
        b.define(LOCAL, new Vector3f());
    }

    @Override public void tick() {
        xo = xOld = getX();
        yo = yOld = getY();
        zo = zOld = getZ();
        if (level().isClientSide) return;   // 客户端等刚体都挪好了再跟（follow）
        if (body == null || !body.active() || !body.simulated() || getPassengers().isEmpty()) {
            ejectPassengers();
            discard();
            return;
        }
        place(body.pose());
    }

    /** 挪到刚体上的位置，返回这一刻刚体转了多少度。 */
    private float place(Colliders.Pose pose) {
        setPos(pose.world(new Vec3(entityData.get(LOCAL))));
        Vec3 front = pose.rotate(new Vec3(0, 0, 1));
        if (front.x * front.x + front.z * front.z < 1e-4) return 0;   // 竖着的时候没有朝向
        float now = (float) Math.toDegrees(Math.atan2(-front.x, front.z));
        float turn = heading == null ? 0 : Mth.wrapDegrees(now - heading);
        heading = now;
        setYRot(now);
        return turn;
    }

    /** 客户端每刻末尾，刚体都挪好以后：自己和坐着的人跟过去，自己的视线跟着车转。 */
    public static void follow(IntFunction<Colliders.Pose> shown) {
        for (var s : CLIENT) {
            var pose = shown.apply(s.entityData.get(BODY));
            s.led = pose != null;
            if (pose == null) continue;
            boolean first = s.heading == null;
            float turn = s.place(pose);
            for (Entity e : s.getPassengers()) {
                s.positionRider(e);
                if (e instanceof net.minecraft.world.entity.player.Player p && p.isLocalPlayer()) p.setYRot(p.getYRot() + turn);
            }
            if (!first) continue;
            s.setOldPosAndRot();
            for (Entity e : s.getPassengers()) e.setOldPosAndRot();
        }
    }

    @Override public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level().isClientSide) CLIENT.add(this);
        else if (body!=null) SERVER.computeIfAbsent(body,k->new java.util.LinkedHashSet<>()).add(this);
    }

    @Override public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (level().isClientSide) CLIENT.remove(this);
        else if (body!=null) {
            var seats=SERVER.get(body);
            if (seats!=null && seats.remove(this) && seats.isEmpty()) SERVER.remove(body);
        }
    }

    // 位置由刚体决定，不收服务端的
    @Override public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        if (!led) super.lerpTo(x, y, z, yRot, xRot, steps);
    }

    @Override protected Vec3 getPassengerAttachmentPoint(Entity e, net.minecraft.world.entity.EntityDimensions d, float scale) {
        return Vec3.ZERO;
    }

    /** 下来的人带着车的速度，不会一下子停住。 */
    @Override protected void removePassenger(Entity e) {
        super.removePassenger(e);
        if (transferring) return;
        if (e instanceof ServerPlayer player && !player.hasDisconnected() && !player.isRemoved())
            SeatRecovery.forget(player);
        if (!(e instanceof LivingEntity who) || !who.isAlive()) return;
        if (level().isClientSide) {
            com.gaodynasty.gdynworld.internal.physics.movement.Platforms.launch(who, position().subtract(xo, yo, zo));
            return;
        }
        if (body == null) return;
        Vec3 v = body.velocityAt(position()).scale(0.05);
        if (v.lengthSqr() < 1e-5) return;
        who.setDeltaMovement(v);
        who.hurtMarked = true;   // 玩家的位置由客户端算，告诉它一声
        com.gaodynasty.gdynworld.internal.physics.movement.Platforms.launch(who, v);
    }

    /** 甲板上的座位：旁边站得住就站旁边。 */
    private net.minecraft.world.phys.@Nullable Vec3 aside(LivingEntity who, Colliders.Pose pose, Vec3 seat) {
        double r = who.getBbWidth() / 2 + 0.55;
        for (double[] d : new double[][]{{r, 0}, {-r, 0}, {0, -r}, {0, r}}) for (double up = 1; up >= 0; up -= 0.5) {
            Vec3 at = pose.world(seat.add(d[0], 0, d[1])).add(0, up, 0);
            AABB box = who.getDimensions(who.getPose()).makeBoundingBox(at);
            if (!com.gaodynasty.gdynworld.internal.physics.movement.Movement.clear(who, box)) continue;
            double drop = com.gaodynasty.gdynworld.internal.physics.movement.Movement.drop(who, box, up + 0.6);
            if (drop >= 0) return at.add(0, 0.002 - drop, 0);
            break;
        }
        return null;
    }

    /** 从车旁边下来：左、右、后、前，再不行就站到顶上。 */
    @Override public Vec3 getDismountLocationForPassenger(LivingEntity who) {
        if (transferring) return who.position();
        if (body == null) return super.getDismountLocationForPassenger(who);
        var pose = body.pose();
        Vec3 deck = body.pieces().isEmpty() ? null : aside(who, pose, new Vec3(entityData.get(LOCAL)));
        if (deck != null) return deck;
        Vec3 l = new Vec3(entityData.get(LOCAL));
        // 纯方块空间的刚体没有盒子（碰撞在方块里）：用包围半径当范围，不能留着初始的 ±9e9
        double reach = Math.max(1, body.radius);
        double x0 = l.x - reach, x1 = l.x + reach, z0 = l.z - reach, z1 = l.z + reach;
        if (!body.shape().boxes().isEmpty()) { x0 = 9e9; x1 = -9e9; z0 = 9e9; z1 = -9e9; }
        for (var b : body.shape().boxes()) {
            Vec3 c = b.local().position();
            double r = Math.max(b.size().x, b.size().z) / 2;   // 盒子转过的话偏大一点没关系
            double hx = b.local().w() > 0.999 ? b.size().x / 2 : r, hz = b.local().w() > 0.999 ? b.size().z / 2 : r;
            x0 = Math.min(x0, c.x - hx); x1 = Math.max(x1, c.x + hx);
            z0 = Math.min(z0, c.z - hz); z1 = Math.max(z1, c.z + hz);
        }
        double w = who.getBbWidth() / 2 + 0.25;
        Vec3 left = new Vec3(x1 + w, l.y, l.z), right = new Vec3(x0 - w, l.y, l.z);
        Vec3[] tries = {l.x >= 0 ? left : right, l.x >= 0 ? right : left, new Vec3(0, l.y, z0 - w), new Vec3(0, l.y, z1 + w)};
        for (Vec3 t : tries) for (double up = 0; up <= 1.5; up += 0.5) {
            Vec3 at = pose.world(t).add(0, up, 0);
            // 算出来的点必须有限，而且离刚体不远，否则宁可不用（以前会把人传到几千万格外）
            if (!Double.isFinite(at.x) || !Double.isFinite(at.y) || !Double.isFinite(at.z)
                    || at.distanceToSqr(body.position()) > (reach + 8) * (reach + 8)) continue;
            AABB box = who.getDimensions(who.getPose()).makeBoundingBox(at);
            if (level().noCollision(who, box)) return at;
        }
        return new Vec3(getX(), body.position().y + body.radius, getZ());
    }

    @Override protected void readAdditionalSaveData(CompoundTag t) {}
    @Override protected void addAdditionalSaveData(CompoundTag t) {}
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) { return false; }
    @Override public boolean shouldRender(double x, double y, double z) { return false; }
}
