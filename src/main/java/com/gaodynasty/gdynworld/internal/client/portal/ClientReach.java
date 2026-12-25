package com.gaodynasty.gdynworld.internal.client.portal;

import com.gaodynasty.gdynworld.internal.portal.DoorHit;
import com.gaodynasty.gdynworld.internal.portal.DoorNet;
import com.gaodynasty.gdynworld.internal.portal.Reach;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.function.Supplier;

/** 隔着门指东西的客户端一半：准星、告诉服务端走的是哪几扇门、先放一遍的那一下。 */
public final class ClientReach {
    private static final int[] NONE = {};
    /** 准星现在是隔着哪几扇门，和告诉过服务端的；null 是还没告诉过。 */
    private static int[] path = NONE;
    private static int @Nullable [] sent = NONE;
    private static boolean acting;

    private ClientReach() {}

    static void reset() {
        path = NONE;
        sent = null;
    }

    /** 原版每一帧、每一刻算准星的地方。 */
    public static HitResult pick(Entity who, double blocks, double entities, float partial, Supplier<HitResult> vanilla) {
        path = NONE;
        HitResult out = who instanceof LocalPlayer && !ClientDoors.all().isEmpty() ? find(who, blocks, entities, partial, vanilla) : vanilla.get();
        if (!Arrays.equals(path, sent) && Minecraft.getInstance().getConnection() != null && !(sent == null && path.length == 0 && ClientDoors.all().isEmpty())) {
            sent = path;
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new DoorNet.Aim(path));
        }
        return out;
    }

    private static HitResult find(Entity who, double blocks, double entities, float partial, Supplier<HitResult> vanilla) {
        HitResult hit = who.pick(Math.max(blocks, entities), partial, false);
        if (!(hit instanceof DoorHit d)) return vanilla.get();
        if (d.legs.size() == 1) {   // 只是点中了从门里露出来的物体，落点就在眼前，原版的算法照用
            HitResult r = vanilla.get();
            if (r instanceof DoorHit x) path = x.path;
            return r;
        }
        double gone = 0;
        for (int i = 0; i < d.legs.size(); i++) {
            Vec3 a = d.legs.get(i).from(), b = d.legs.get(i).to();
            var e = ProjectileUtil.getEntityHitResult(who, a, b, new AABB(a, b).inflate(1), x -> !x.isSpectator() && x.isPickable(), a.distanceToSqr(b));
            if (e != null) {
                if (gone + e.getLocation().distanceTo(a) > entities) return miss(e.getLocation());
                path = Arrays.copyOf(d.path, i);
                return e;
            }
            gone += a.distanceTo(b);
        }
        if (d.getType() == HitResult.Type.MISS || gone > blocks) return miss(d.getLocation());
        path = d.path;
        return d;
    }

    private static HitResult miss(Vec3 at) {
        return BlockHitResult.miss(at, Direction.UP, BlockPos.containing(at));
    }

    /** 点、挖、打都从这里过。 */
    public static <T> T on(Supplier<T> action) {
        var p = Minecraft.getInstance().player;
        if (path.length == 0 || acting || p == null) return action.get();
        acting = true;
        try {
            return Reach.on(p, path, ClientDoors::get, action);
        } finally {
            acting = false;
        }
    }

    /** 正隔着门动手时放出来的声音该在哪听到，别的时候是 null。 */
    public static @Nullable Vec3 heard(Vec3 at) {
        return acting ? Reach.heard(path, ClientDoors::get, at) : null;
    }
}
