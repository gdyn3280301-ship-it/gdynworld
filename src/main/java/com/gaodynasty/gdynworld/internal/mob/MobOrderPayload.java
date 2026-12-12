package com.gaodynasty.gdynworld.internal.mob;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Go;
import com.gaodynasty.gdynworld.api.script.Orders;
import com.gaodynasty.gdynworld.api.script.Sides;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端 → 服务端：控制模式里给选中的原版和模组生物下令（移动、攻击、停）。
 * 服务端复核：自己这一方的生物（{@link Sides#key}，驯服的跟主人；无主的不算谁的），OP 都能指挥；和下令的人在同一维度、128 格内。
 * 命令走生物自己的执行器（{@link MobExec}），Shift 排到后面。
 */
public record MobOrderPayload(Kind kind, List<Integer> ids, Vec3 pos, int target, boolean append) implements CustomPacketPayload {
    public enum Kind { MOVE, ATTACK, STOP }

    private static final int MAX = 512;
    private static final double RANGE = 128;

    public static final Type<MobOrderPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "mob_order"));
    public static final StreamCodec<FriendlyByteBuf, MobOrderPayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
        buf.writeEnum(p.kind);
        buf.writeVarInt(p.ids.size());
        p.ids.forEach(buf::writeVarInt);
        buf.writeVec3(p.pos);
        buf.writeVarInt(p.target);
        buf.writeBoolean(p.append);
    }, buf -> {
        Kind kind = buf.readEnum(Kind.class);
        int n = Math.min(buf.readVarInt(), MAX);
        List<Integer> ids = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            ids.add(buf.readVarInt());
        }
        return new MobOrderPayload(kind, ids, buf.readVec3(), buf.readVarInt(), buf.readBoolean());
    });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** 这个玩家能不能指挥这个生物：OP，或者双方同一方（无主的生物谁的都不是）。 */
    public static boolean commands(ServerPlayer player, Mob mob) {
        if (player.hasPermissions(2)) {
            return true;
        }
        String side = Sides.key(mob);
        return !side.isEmpty() && side.equals(Sides.key(player));
    }

    public static void handle(MobOrderPayload p, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        LivingEntity target = p.kind == Kind.ATTACK && player.level().getEntity(p.target) instanceof LivingEntity t && t.isAlive() ? t : null;
        if (p.kind == Kind.ATTACK && target == null) {
            return;
        }
        for (int id : p.ids) {
            if (!(player.level().getEntity(id) instanceof Mob mob) || mob instanceof GdynNpc || !mob.isAlive() || mob == target
                    || mob.distanceTo(player) > RANGE || !commands(player, mob)) {
                continue;
            }
            switch (p.kind) {
                case STOP -> {
                    Orders.stop(mob);
                    mob.getNavigation().stop();
                }
                case MOVE -> submit(mob, Go.to(p.pos, 1), p.append);
                case ATTACK -> submit(mob, new MobAttack(target), p.append);
            }
        }
    }

    private static void submit(Mob mob, Behavior<Mob> tree, boolean append) {
        if (append) {
            Orders.queue(mob, tree);
        } else {
            Orders.order(mob, tree);
        }
    }
}
