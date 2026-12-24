package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * 玩家对船上的方块动手的那一下：把玩家临时换算到隐藏世界里（位置、朝向、所在世界），原版的放、挖、用照常走，做完还原。
 * 只直接改字段，不触发原版换区块段那些回调。
 */
public final class Aboard {
    private record Open(AbstractContainerMenu menu, Piece piece) {}

    /** 在船上打开的界面：之后每刻「还够不够得着」也要换算了再问。 */
    private static final Map<ServerPlayer, Open> MENUS = new WeakHashMap<>();
    private static @Nullable ServerPlayer current;
    private static @Nullable State outside;

    private Aboard() {}

    /** 正在船上动手的那个，没有是 null。 */
    static @Nullable ServerPlayer player() {
        return current;
    }

    public static boolean acting() {
        return current != null;
    }

    /** 开着船上机器的界面就换算过去再做，不然照常。 */
    public static <T> T inMenu(ServerPlayer p, Supplier<T> action) {
        Open o = MENUS.isEmpty() || current != null ? null : MENUS.get(p);
        if (o == null || o.menu != p.containerMenu || o.piece.closed() || !o.piece.body().active() || p.serverLevel() != o.piece.level().owner()) return action.get();
        return as(p, o.piece, action);
    }

    public static <T> T as(ServerPlayer p, Piece piece, Supplier<T> action) {
        if (current != null) throw new IllegalStateException("Already acting on a body");
        State real = State.of(p);
        AbstractContainerMenu before = p.containerMenu;
        boolean slept = p.isSleeping();

        current = p;
        outside = real;
        try {
            p.level = piece.level();
            p.gameMode.level = piece.level();
            Stance.enter(p, piece);
            return action.get();
        } finally {
            current = null;
            outside = null;
            real.put(p);
            if (p.isSleeping() && !slept) {   // 刚躺下
                Berth.lie(p, p.getSleepingPos().get());
                piece.level().owner().updateSleepingPlayerList();
            }
            if (p.containerMenu != before && p.containerMenu != p.inventoryMenu) MENUS.put(p, new Open(p.containerMenu, piece));
        }
    }

    /** 玩家身上要换算的那些字段，两端都用。 */
    public record Stance(Vec3 position, BlockPos block, ChunkPos chunk, AABB box, float yaw, float pitch, float head, float body) {
        public static Stance of(Player p) {
            return new Stance(p.position, p.blockPosition, p.chunkPosition, p.bb, p.getYRot(), p.getXRot(), p.yHeadRot, p.yBodyRot);
        }

        public void put(Player p) {
            p.position = position;
            p.blockPosition = block;
            p.chunkPosition = chunk;
            p.bb = box;
            p.setYRot(yaw);
            p.setXRot(pitch);
            p.setYHeadRot(head);
            p.yBodyRot = body;
        }

        /** 换到船的坐标里。眼睛对准：脚在眼睛正下方，船歪着也看得准、够得着。 */
        public static void enter(Player p, Ship s) {
            Pose pose = s.pose();
            Vec3 feet = s.inside(p.getEyePosition()).subtract(0, p.getEyeHeight(), 0), look = pose.local(pose.position().add(p.getLookAngle()));
            AABB box = p.bb;
            p.bb = AABB.ofSize(s.inside(box.getCenter()), box.getXsize(), box.getYsize(), box.getZsize());
            p.position = feet;
            p.blockPosition = BlockPos.containing(feet);
            p.chunkPosition = new ChunkPos(p.blockPosition);
            float turn = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
            p.setYRot(turn);
            p.setYHeadRot(turn);
            p.setXRot((float) -Math.toDegrees(Math.asin(Math.clamp(look.y, -1, 1))));
        }
    }

    private record State(Level level, ServerLevel at, Stance stance) {
        static State of(ServerPlayer p) {
            return new State(p.level, p.gameMode.level, Stance.of(p));
        }

        void put(ServerPlayer p) {
            p.level = level;
            p.gameMode.level = at;
            stance.put(p);
        }
    }

    /** 对着 {@code at} 动手：是船上的方块就换算过去再做，不是就照常。原版点击、挖方块的入口都从这里过。 */
    public static <T> T on(ServerPlayer p, BlockPos at, java.util.function.Function<@Nullable Piece, T> action) {
        if (current != null || !FarZone.far(at) || !(FarZone.ship(p.serverLevel(), at) instanceof Piece piece) || !piece.there()) return action.apply(null);
        return as(p, piece, () -> action.apply(piece));
    }

    /** 在船上动手的途中，先回到真世界做一件事，做完再回来。没在船上动手就直接做。 */
    public static <T> T outside(ServerPlayer p, Supplier<T> action) {
        if (p != current) return action.get();
        State hidden = State.of(p), real = outside;
        current = null;
        outside = null;
        real.put(p);
        try {
            return action.get();
        } finally {
            current = p;
            outside = real;
            hidden.put(p);
        }
    }

    /**
     * 隐藏世界往真世界送东西（声音、特效、掉落物、爆炸）都从这里出去。正在动手的那个人这时还「在」隐藏世界里，
     * 原版按距离挑收件人会偏偏漏掉他，所以先让他回来。
     */
    public static <T> T out(Supplier<T> action) {
        return current == null ? action.get() : outside(current, action);
    }

    /** 原版问界面还有没有效的地方都绕到这里（{@code AboardMenuMixin}）。 */
    public static boolean valid(AbstractContainerMenu menu, Player who, BooleanSupplier vanilla) {
        if (MENUS.isEmpty() || !(who instanceof ServerPlayer p) || current != null) return vanilla.getAsBoolean();
        Open o = MENUS.get(p);
        if (o == null) return vanilla.getAsBoolean();
        if (o.menu != menu) {
            if (p.containerMenu != o.menu) MENUS.remove(p);
            return vanilla.getAsBoolean();
        }
        if (o.piece.closed() || !o.piece.body().active() || p.serverLevel() != o.piece.level().owner()) return false;
        return as(p, o.piece, vanilla::getAsBoolean);
    }
}
