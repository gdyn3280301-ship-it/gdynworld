package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.HashMap;

/**
 * 船上的床和重生锚。原版只记一个世界坐标，船会走、隐藏世界的坐标重启会变，所以另外记住是哪个物体的哪一格。
 * 「什么算床、站哪、扣不扣锚的能量」都还是原版的代码在隐藏世界里算，模组的床一样能用。
 */
public final class Berth {
    private static final String KEY = "lordera:berth";
    /** 刚在一艘还没醒的船上重生的人：船动起来之前别掉下去。 */
    private static final Map<java.util.UUID, Hold> HOLDS = new HashMap<>();

    private static final class Hold {
        final Piece piece;
        final Vec3 local;
        int left = 200, settled = 10;

        Hold(Piece piece, Vec3 local) {
            this.piece = piece;
            this.local = local;
        }
    }

    private Berth() {}

    // ---- 重生点 ----

    /** 正在船上用床的玩家设重生点。返回 false = 不是船上的，照原版。 */
    public static boolean remember(ServerPlayer p, @Nullable BlockPos at, float angle, boolean forced, boolean message) {
        if (at == null || Aboard.player() != p || !(p.level() instanceof SpaceLevel space)) return false;
        Piece piece = space.piece(at);
        if (piece == null) return false;
        var t = new CompoundTag();
        t.putUUID("body", piece.body().id());
        Pose l = piece.local();
        double[] v = {l.position().x, l.position().y, l.position().z, l.x(), l.y(), l.z(), l.w()};
        for (int i = 0; i < v.length; i++) t.putDouble("l" + i, v[i]);
        t.putLong("cell", piece.cell(at).asLong());
        BlockPos real = BlockPos.containing(piece.real(Vec3.atCenterOf(at)));
        CompoundTag old = saved(p).getCompound(KEY);
        boolean same = old.contains("cell") && old.getLong("cell") == t.getLong("cell") && old.getUUID("body").equals(t.getUUID("body"))
                && BlockPos.of(old.getLong("at")).equals(p.getRespawnPosition());
        t.putLong("at", real.asLong());
        p.setRespawnPosition(space.owner().dimension(), real, angle, forced, message && !same);
        if (real.equals(p.getRespawnPosition())) saved(p).put(KEY, t);
        return true;
    }

    private static CompoundTag saved(ServerPlayer p) {
        CompoundTag root = p.getPersistentData();
        if (!root.contains(Player.PERSISTED_NBT_TAG)) root.put(Player.PERSISTED_NBT_TAG, new CompoundTag());
        return root.getCompound(Player.PERSISTED_NBT_TAG);
    }

    /** 重生在船上。不归这里管、船没了、床没了都是 null，照原版（按那个坐标找床，找不到就回出生点）。 */
    public static @Nullable DimensionTransition respawn(ServerPlayer p, boolean keepInventory, DimensionTransition.PostDimensionTransition post) {
        CompoundTag t = saved(p).getCompound(KEY);
        if (!t.contains("cell") || !BlockPos.of(t.getLong("at")).equals(p.getRespawnPosition())) return null;
        ServerLevel level = p.server.getLevel(p.getRespawnDimension());
        if (level == null || !(Bodies.find(level, t.getUUID("body")) instanceof com.gaodynasty.gdynworld.internal.physics.backend.BodyBase body)) return null;
        var l = new Pose(new Vec3(t.getDouble("l0"), t.getDouble("l1"), t.getDouble("l2")), t.getDouble("l3"), t.getDouble("l4"), t.getDouble("l5"), t.getDouble("l6"));
        for (Piece piece : body.pieces()) {
            if (!Lattice.same(piece.local(), l)) continue;
            BlockPos cell = BlockPos.of(t.getLong("cell"));
            if (piece.get(cell).isAir()) return null;
            piece.wake();   // 船在没加载的地方也先把方块挂上来问
            try {
                var spot = ServerPlayer.findRespawnAndUseSpawnBlock(piece.level(), piece.at(cell), p.getRespawnAngle(), p.isRespawnForced(), keepInventory).orElse(null);
                if (spot == null) return null;
                Vec3 at = piece.real(spot.position()), look = piece.pose().rotate(Vec3.directionFromRotation(0, spot.yaw()));
                HOLDS.put(p.getUUID(), new Hold(piece, piece.pose().local(at)));
                return new DimensionTransition(level, at, Vec3.ZERO, yaw(look), 0, post);
            } finally {
                if (!body.simulated()) piece.sleep();
            }
        }
        return null;
    }

    private static float yaw(Vec3 look) {
        return (float) Math.toDegrees(Math.atan2(-look.x, look.z));
    }

    // ---- 睡觉 ----

    /** 躺在船上的床里：位置每刻跟着床。返回 false = 不是船上的床。 */
    public static boolean lie(LivingEntity e, BlockPos bed) {
        if (!FarZone.far(bed.getX() >> 4, bed.getZ() >> 4)) return false;
        Vec3 at = FarZone.real(e.level(), bed, new Vec3(bed.getX() + 0.5, bed.getY() + 0.6875, bed.getZ() + 0.5));
        if (at != null) e.setPos(at);
        return true;
    }

    /** 起床：原版在隐藏世界里找站的地方，换算回来。返回 false = 不是船上的床。 */
    public static boolean rise(LivingEntity e, BlockPos bed) {
        if (!FarZone.far(bed.getX() >> 4, bed.getZ() >> 4)) return false;
        Level space = FarZone.space(e.level(), bed);
        BlockState s = space == null ? null : space.getBlockState(bed);
        if (s != null && s.isBed(space, bed, e)) {
            s.setBedOccupied(space, bed, e, false);
            Direction d = s.hasProperty(HorizontalDirectionalBlock.FACING) ? s.getValue(HorizontalDirectionalBlock.FACING) : Direction.NORTH;
            Vec3 at = BedBlock.findStandUpPosition(e.getType(), space, bed, d, e.getYRot()).orElseGet(() -> Vec3.atBottomCenterOf(bed.above()).add(0, 0.1, 0));
            Vec3 to = FarZone.real(e.level(), bed, at), middle = FarZone.real(e.level(), bed, Vec3.atBottomCenterOf(bed));
            if (to != null) {
                e.setPos(to);
                e.setYRot(yaw(middle.subtract(to)));
                e.setXRot(0);
            }
        }
        Vec3 at = e.position();
        e.setPose(net.minecraft.world.entity.Pose.STANDING);
        e.setPos(at);
        e.clearSleepingPos();
        return true;
    }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID)
    static final class Events {
        @SubscribeEvent
        static void tick(ServerTickEvent.Post event) {
            if (HOLDS.isEmpty()) return;
            HOLDS.entrySet().removeIf(e -> {
                ServerPlayer p = event.getServer().getPlayerList().getPlayer(e.getKey());
                Hold h = e.getValue();
                if (p == null || h.piece.closed() || !h.piece.body().active() || --h.left < 0) return true;
                Vec3 at = h.piece.pose().world(h.local);
                if (p.position().y < at.y - 0.5) {
                    p.setDeltaMovement(Vec3.ZERO);
                    p.fallDistance = 0;
                    p.connection.teleport(at.x, at.y + 0.05, at.z, p.getYRot(), p.getXRot());
                }
                return h.piece.body().simulated() && --h.settled < 0;
            });
        }
    }
}
