package creation.aviation;

import core.kit.States;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.physics.Wing;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 第二批：真固定翼机翼、热气球/飞艇浮力与潜艇压载水舱热重载运行时。
 * <ul>
 *   <li>{@code airfoil_wing}：通过核心 {@link Wing#add} 注册真实气动翼面，按模式联动滚转/俯仰舵面偏转；</li>
 *   <li>{@code hot_air_burner} + {@code balloon_fabric}：加热所在/上方 {@link AirRoom} 气室产生真实热空气浮力，并支持驾驶座空格/潜行微调升沉；</li>
 *   <li>{@code ballast_tank}：对所在/邻近 {@link AirRoom} 注水下潜或排水上浮，同时提供压载配平力，盘活潜艇与飞艇。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class BuoyancyAndAeroRuntime extends RuleScript {
    private static final ResourceLocation SEAT_ID = ResourceLocation.parse("lordera_creation:aviation_seat");
    private static final ResourceLocation WING_ID = ResourceLocation.parse("lordera_creation:airfoil_wing");
    private static final ResourceLocation FABRIC_ID = ResourceLocation.parse("lordera_creation:balloon_fabric");
    private static final ResourceLocation BURNER_ID = ResourceLocation.parse("lordera_creation:hot_air_burner");
    private static final ResourceLocation BALLAST_ID = ResourceLocation.parse("lordera_creation:ballast_tank");

    private static final double DT = 0.05;
    private static Block seatB, wingB, fabricB, burnerB, ballastB;

    private static void resolveBlocks() {
        if (wingB == null || wingB == Blocks.AIR) {
            seatB = BuiltInRegistries.BLOCK.get(SEAT_ID);
            wingB = BuiltInRegistries.BLOCK.get(WING_ID);
            fabricB = BuiltInRegistries.BLOCK.get(FABRIC_ID);
            burnerB = BuiltInRegistries.BLOCK.get(BURNER_ID);
            ballastB = BuiltInRegistries.BLOCK.get(BALLAST_ID);
        }
    }

    private record CellRef(BlockPiece piece, BlockPos cell, BlockState state) {}

    private static final class AeroState {
        long lastScan = -100;
        boolean empty;
        int fabricCount;
        final List<CellRef> seats = new ArrayList<>();
        final List<CellRef> wings = new ArrayList<>();
        final List<CellRef> burners = new ArrayList<>();
        final List<CellRef> ballasts = new ArrayList<>();
        final Map<Long, Wing> wingHandles = new HashMap<>();

        void closeAll() {
            for (Wing w : wingHandles.values()) {
                try { if (w != null && w.active()) w.close(); } catch (Throwable ignored) {}
            }
            wingHandles.clear();
        }
    }

    private static final Map<RigidBody, AeroState> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public void onDetach(MinecraftServer server) {
        synchronized (STATES) {
            for (AeroState st : STATES.values()) st.closeAll();
            STATES.clear();
        }
        wingB = null;
    }

    @Update(interval = 1)
    public void tickAero(MinecraftServer server) {
        resolveBlocks();
        if (wingB == Blocks.AIR) return;

        long now = server.getTickCount();
        Set<RigidBody> seen = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            for (RigidBody body : Bodies.near(level, player.position(), 72.0)) {
                if (!body.active() || !seen.add(body)) continue;
                var pieces = body.pieces();
                if (pieces == null || pieces.isEmpty()) continue;

                AeroState st = STATES.computeIfAbsent(body, k -> new AeroState());
                if (now - st.lastScan >= 12) rescan(pieces, st, now);
                if (st.empty) continue;

                tickBody(level, body, st, now);
            }
        }
    }

    private static void rescan(List<? extends BlockPiece> pieces, AeroState st, long now) {
        st.lastScan = now;
        st.fabricCount = 0;
        st.seats.clear();
        st.wings.clear();
        st.burners.clear();
        st.ballasts.clear();
        Set<Long> liveWings = new HashSet<>();

        for (BlockPiece piece : pieces) {
            piece.each((cell, bs) -> {
                Block b = bs.getBlock();
                if (b == seatB) st.seats.add(new CellRef(piece, cell.immutable(), bs));
                else if (b == wingB) {
                    st.wings.add(new CellRef(piece, cell.immutable(), bs));
                    liveWings.add(cell.asLong());
                } else if (b == fabricB) st.fabricCount++;
                else if (b == burnerB) st.burners.add(new CellRef(piece, cell.immutable(), bs));
                else if (b == ballastB) st.ballasts.add(new CellRef(piece, cell.immutable(), bs));
            });
        }

        Iterator<Map.Entry<Long, Wing>> it = st.wingHandles.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!liveWings.contains(e.getKey()) || !e.getValue().active()) {
                try { if (e.getValue().active()) e.getValue().close(); } catch (Throwable ignored) {}
                it.remove();
            }
        }
        st.empty = st.wings.isEmpty() && st.burners.isEmpty() && st.ballasts.isEmpty();
    }

    private void tickBody(ServerLevel level, RigidBody body, AeroState st, long now) {
        double fwd = 0, left = 0;
        boolean jump = false, hasPilot = false;
        for (CellRef s : st.seats) {
            Vec3 ws = s.piece.world(s.cell).add(s.piece.direction(Direction.UP).scale(0.25));
            LivingEntity rider = Seats.rider(body, body.pose().local(ws));
            if (rider != null) {
                Seats.Input in = Seats.input(rider);
                fwd = in.forward();
                left = in.left();
                jump = in.jump();
                hasPilot = true;
                break;
            }
        }

        // 1. 固定翼机翼：核心 Wing.add 真升力 + 副翼/尾翼动态舵面偏转
        for (CellRef ref : st.wings) {
            long key = ref.cell.asLong();
            BlockState bs = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (bs.getBlock() != wingB) continue;
            int mode = States.intProp(bs, "mode", 0);
            Direction facing = bs.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                    ? bs.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.NORTH;

            Wing w = st.wingHandles.get(key);
            if (w != null && !w.active()) {
                st.wingHandles.remove(key);
                w = null;
            }
            if (w == null) {
                Vec3 localAt = body.pose().local(ref.piece.world(ref.cell));
                Vec3 worldUp = ref.piece.direction(Direction.UP);
                Vec3 worldFwd = ref.piece.direction(facing);
                Vec3 localUp = body.pose().local(body.pose().position().add(worldUp));
                Vec3 localFwd = body.pose().local(body.pose().position().add(worldFwd));
                w = Wing.add(this, body, localAt, localUp, localFwd, 1.35, 1.0);
                st.wingHandles.put(key, w);
            }

            double rad = Math.toRadians(5.0); // 主翼默认 +5° 迎角
            if (hasPilot) {
                if (mode == 1) rad = Math.toRadians(5.0 + left * 22.0);
                else if (mode == 2) rad = Math.toRadians(5.0 - left * 22.0);
                else if (mode == 3) rad = Math.toRadians(fwd * 24.0);
            }
            w.deflect(rad);
        }

        // 2. 热气球燃烧器：加热上方 AirRoom 气室 + 按蒙皮体积提供稳定热浮力
        for (CellRef ref : st.burners) {
            BlockState bs = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (bs.getBlock() != burnerB) continue;
            boolean lit = bs.hasProperty(BlockStateProperties.POWERED) && bs.getValue(BlockStateProperties.POWERED);
            if (!lit && !(hasPilot && jump)) continue;

            Direction dir = bs.hasProperty(BlockStateProperties.FACING) ? bs.getValue(BlockStateProperties.FACING) : Direction.UP;
            Vec3 worldPos = ref.piece.world(ref.cell);
            Vec3 axis = ref.piece.direction(dir);

            // 加热所在或上方 2 格处的密闭/下开口气室
            AirRoom room = body.room(worldPos.add(axis.scale(2.0)));
            if (room == null) room = body.room(worldPos.add(axis.scale(1.0)));
            if (room != null && room.temperature() < 240.0) {
                room.heat(14.0);
            }
            Heat.add(ref.piece.level(), ref.piece.at(ref.cell), 1.8);

            // 根据气室体积或蒙皮数量提供平滑热空气浮力（支持高空空气稀薄衰减）
            double envelopeFactor = room != null ? Math.max(8.0, room.volume()) : Math.max(4.0, st.fabricCount * 0.65);
            double airRatio = Math.clamp(1.0 - (worldPos.y - 64.0) / 360.0, 0.2, 1.0);
            double boost = (hasPilot && jump) ? 1.35 : 1.0;
            double liftForce = Math.min(body.mass() * body.gravity() * 1.18, envelopeFactor * 16.5 * airRatio * boost);
            body.pushAt(worldPos, new Vec3(0, liftForce * DT, 0));

            if ((now & 3) == 0) {
                Vec3 tip = worldPos.add(axis.scale(0.65));
                level.sendParticles(ParticleTypes.FLAME, tip.x, tip.y, tip.z, 2, 0.12, 0.12, 0.12, 0.03);
            }
        }

        // 3. 压载水舱：向所在/邻近 AirRoom 注水或排水 + 垂直压载微调（潜艇/飞艇通用）
        for (CellRef ref : st.ballasts) {
            BlockState bs = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (bs.getBlock() != ballastB) continue;
            int mode = States.intProp(bs, "mode", 0);
            if (mode == 0) {
                // 中性模式：抑制垂直漂移，帮助潜艇/飞艇悬停
                double vy = body.velocity().y;
                if (Math.abs(vy) > 0.05) {
                    body.push(new Vec3(0, -vy * Math.min(body.mass() * 0.12, 18.0), 0));
                }
                continue;
            }
            Vec3 worldPos = ref.piece.world(ref.cell);
            AirRoom room = body.room(worldPos);
            if (room == null) room = body.room(worldPos.add(0, 1.0, 0));

            if (mode == 1) { // 注水下潜
                if (room != null) room.pump(0.45);
                body.pushAt(worldPos, new Vec3(0, -Math.max(12.0, body.mass() * 2.2) * DT, 0));
            } else if (mode == 2) { // 排水上浮
                if (room != null) room.pump(-0.55);
                body.pushAt(worldPos, new Vec3(0, Math.max(14.0, body.mass() * 2.6) * DT, 0));
            } else if (mode == 3) { // 紧急吹除
                if (room != null) room.pump(-2.5);
                body.pushAt(worldPos, new Vec3(0, Math.max(28.0, body.mass() * 5.2) * DT, 0));
                if ((now & 1) == 0) {
                    level.sendParticles(ParticleTypes.BUBBLE, worldPos.x, worldPos.y + 0.5, worldPos.z, 3, 0.2, 0.2, 0.2, 0.05);
                }
            }
        }
    }
}
