package com.gaodynasty.gdynworld.internal.physics.seat;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.IdentityHashMap;
import java.util.Map;

/** Seats are transient. A saved rider follows the surviving persistent body after replay. */
@EventBusSubscriber(modid=GdynWorld.MOD_ID)
public final class SeatRecovery {
    private static final String KEY = "lordera:occupied_seat";
    private static final String STAMP="lordera:seat_revision";
    private static final Map<java.util.UUID,CompoundTag> recovered=new java.util.concurrent.ConcurrentHashMap<>();

    private static void mark(ServerPlayer p) {
        var data=p.getPersistentData();
        data.putLong(STAMP,Math.max(System.currentTimeMillis(),data.getLong(STAMP)+1));
    }

    static void receipt(ServerPlayer p,net.minecraft.nbt.ListTag out) {
        var data=p.getPersistentData();
        var t=data.getCompound(KEY).copy();
        if (!t.hasUUID("body")) return;
        t.putUUID("player",p.getUUID());
        t.putLong("revision",data.getLong(STAMP));
        out.add(t);
    }

    public static void replay(net.minecraft.nbt.ListTag seats) {
        for (var raw:seats) {
            var t=(CompoundTag)raw;
            if (t.hasUUID("player")) recovered.merge(t.getUUID("player"),t,
                    (a,b) -> a.getLong("revision")>=b.getLong("revision") ? a : b);
        }
    }

    private record Pending(CompoundTag marker, Vec3 login, int start) {}
    private static final Map<ServerPlayer,Pending> pending = new IdentityHashMap<>();

    static void remember(ServerPlayer player, BodyBase body, Vec3 local) {
        forget(player);
        if (body.tag().isEmpty()) return;
        var t=new CompoundTag();
        t.putUUID("body",body.id());
        t.putString("tag",body.tag());
        t.putDouble("x",local.x);
        t.putDouble("y",local.y);
        t.putDouble("z",local.z);
        player.getPersistentData().put(KEY,t);
    }

    static void forget(ServerPlayer player) {
        mark(player);
        player.getPersistentData().remove(KEY);
        pending.remove(player);
    }

    @SubscribeEvent
    static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        var data=p.getPersistentData();
        var redo=recovered.remove(p.getUUID());
        var disk=com.gaodynasty.gdynworld.internal.physics.builtin.RiderReceipt.load(p);
        if (disk!=null && (redo==null || disk.getLong("revision")>redo.getLong("revision"))) redo=disk;
        if (redo!=null && redo.getLong("revision")>data.getLong(STAMP)) {
            data.putLong(STAMP,redo.getLong("revision"));
            data.put(KEY,redo.copy());
        }
        var t=data.getCompound(KEY);
        if (t.hasUUID("body") && !t.getString("tag").isEmpty())
            pending.put(p,new Pending(t.copy(),p.position(),p.serverLevel().getServer().getTickCount()));
    }

    @SubscribeEvent
    static void saved(PlayerEvent.SaveToFile e) {
        if (e.getEntity() instanceof ServerPlayer p && p.getPersistentData().contains(STAMP))
            com.gaodynasty.gdynworld.internal.physics.builtin.RiderReceipt.saved(p,p.getPersistentData().getLong(STAMP));
    }

    @SubscribeEvent
    static void cloned(PlayerEvent.Clone e) {
        if (e.getEntity() instanceof ServerPlayer p && e.getOriginal().getPersistentData().contains(STAMP)) {
            p.getPersistentData().putLong(STAMP,e.getOriginal().getPersistentData().getLong(STAMP));
            forget(p);
        }
    }

    @SubscribeEvent
    static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) pending.remove(p);
    }

    @SubscribeEvent
    static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent e) { pending.clear(); recovered.clear(); }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post e) {
        if (pending.isEmpty()) return;
        int now=e.getServer().getTickCount();
        for (var p : java.util.List.copyOf(pending.keySet())) {
            Pending task=pending.get(p);
            if (task==null) continue;
            if (p.hasDisconnected() || p.isRemoved()) { pending.remove(p); continue; }
            int age=now-task.start();
            if (!p.isAlive() || p.isPassenger() || p.isSpectator() || p.isShiftKeyDown()
                    || age>100 || p.position().subtract(task.login()).horizontalDistanceSqr()>4) {
                forget(p);
                continue;
            }
            if (age>2 && age%4!=0) continue;
            try {
                recover(p,task);
            } catch (RuntimeException failure) {
                forget(p);
                com.mojang.logging.LogUtils.getLogger().warn("Could not restore seat for {}",p.getUUID(),failure);
            }
        }
    }

    private static void recover(ServerPlayer p,Pending task) {
        var t=task.marker();
        BodyBase target=null;
        for (var level:p.serverLevel().getServer().getAllLevels()) {
            if (level instanceof com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel) continue;
            var candidate=Bodies.find(level,t.getUUID("body"));
            if (!(candidate instanceof BodyBase b) || !b.active() || !b.tag().equals(t.getString("tag"))) continue;
            if (target!=null) { target=null; break; }
            target=b;
        }
        if (target==null) return;
        Vec3 local=new Vec3(t.getDouble("x"),t.getDouble("y"),t.getDouble("z"));
        Vec3 at=target.pose().world(local);
        var level=target.level();
        BlockPos cell=BlockPos.containing(at);
        if (!Double.isFinite(at.lengthSqr()) || !level.isInWorldBounds(cell)
                || !level.getWorldBorder().isWithinBounds(cell) || SeatEntity.rider(target,local)!=null) {
            forget(p);
            return;
        }
        if (!level.isPositionEntityTicking(cell) || !target.simulated()) {
            level.getChunkSource().addRegionTicket(net.minecraft.server.level.TicketType.POST_TELEPORT,
                    new net.minecraft.world.level.ChunkPos(cell),3,p.getId());
            return;
        }
        // Never retry a rejected transition or steal an occupied seat.
        forget(p);
        if (level!=p.level() && p.changeDimension(new DimensionTransition(level,at,Vec3.ZERO,
                p.getYRot(),p.getXRot(),DimensionTransition.PLACE_PORTAL_TICKET))!=p) return;
        if (p.level()!=level || p.isPassenger() || !p.isAlive() || p.hasDisconnected()
                || !target.active() || !target.simulated()) return;
        if (SeatEntity.sit(p,target,local)) {
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance=0;
        }
    }
}
