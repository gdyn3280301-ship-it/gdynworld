package creation.aviation;

import static core.kit.States.intProp;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import creation.energy.Energy;
import creation.industry.KineticNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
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
import java.util.concurrent.ConcurrentHashMap;

/**
 * 第一批物理关节与底盘底座热重载运行时（支持<b>普通世界静态安装</b>与<b>物理船体/载具安装</b>双层级）：
 * <ul>
 *   <li>{@code physics_bearing}：物理传动轴承 — 一键 BFS 自动切割前方方块为子刚体并旋转，自动吃 {@link KineticNetwork} 齿轮/传动轴动力；</li>
 *   <li>{@code torsion_bearing}：舵面扭力轴承 — 一键自动切割前方舵面为子刚体，±45° 自动回中伺服；</li>
 *   <li>{@code physics_piston}：物理伸缩活塞 — 一键自动切割前方结构并沿轴线伸缩 0～2.5 格；</li>
 *   <li>{@code wheel_mount}：悬挂车轮座 — 核心真物理悬挂 {@link Joints.Wheel}；</li>
 *   <li>{@code docking_anchor}：停泊锚 / 着陆锁 — 刚体锚定世界或双刚体对接焊死。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class ChassisRuntime extends RuleScript {
    private static final ResourceLocation SEAT_ID = ResourceLocation.parse("lordera_creation:aviation_seat");
    private static final ResourceLocation BEARING_ID = ResourceLocation.parse("lordera_creation:physics_bearing");
    private static final ResourceLocation TORSION_ID = ResourceLocation.parse("lordera_creation:torsion_bearing");
    private static final ResourceLocation PISTON_ID = ResourceLocation.parse("lordera_creation:physics_piston");
    private static final ResourceLocation WHEEL_ID = ResourceLocation.parse("lordera_creation:wheel_mount");
    private static final ResourceLocation ANCHOR_ID = ResourceLocation.parse("lordera_creation:docking_anchor");

    public static volatile ChassisRuntime active;
    private static Block seatB, bearingB, torsionB, pistonB, wheelB, anchorB;

    private static void resolveBlocks() {
        if (bearingB == null || bearingB == Blocks.AIR) {
            seatB = BuiltInRegistries.BLOCK.get(SEAT_ID);
            bearingB = BuiltInRegistries.BLOCK.get(BEARING_ID);
            torsionB = BuiltInRegistries.BLOCK.get(TORSION_ID);
            pistonB = BuiltInRegistries.BLOCK.get(PISTON_ID);
            wheelB = BuiltInRegistries.BLOCK.get(WHEEL_ID);
            anchorB = BuiltInRegistries.BLOCK.get(ANCHOR_ID);
        }
    }

    /** 普通世界或母刚体上，由轴承/扭簧/活塞自动组装出来的活动关节记录。 */
    private record SiteKey(ServerLevel level, BlockPos pos) {}

    public static final class MountedJoint {
        public final ServerLevel hostLevel;
        public final BlockPos hostPos;
        public final String kind; // "bearing" | "torsion" | "piston"
        public final RigidBody child;
        public final Joints.Joint joint;
        public double holdAngle;
        public boolean hasHold;
        public double lastAngle;
        public boolean hasLastAngle;
        public int stallTicks;
        public boolean stalled;

        MountedJoint(ServerLevel hostLevel, BlockPos hostPos, String kind, RigidBody child, Joints.Joint joint) {
            this.hostLevel = hostLevel;
            this.hostPos = hostPos.immutable();
            this.kind = kind;
            this.child = child;
            this.joint = joint;
        }
    }

    /** 玩家右键复位卡死的轴承。 */
    public static boolean clearStall(ServerLevel level, BlockPos pos) {
        MountedJoint m = MOUNTED.get(new SiteKey(level, pos.immutable()));
        if (m != null && m.stalled) {
            m.stalled = false;
            m.stallTicks = 0;
            m.hasLastAngle = false;
            return true;
        }
        return false;
    }

    private static final Map<SiteKey, MountedJoint> MOUNTED = new ConcurrentHashMap<>();

    private record CellRef(BlockPiece piece, BlockPos cell, BlockState state) {}

    private static final class BodyState {
        long lastScanTick = -100;
        boolean empty;
        final List<CellRef> seats = new ArrayList<>();
        final List<CellRef> wheels = new ArrayList<>();
        final List<CellRef> anchors = new ArrayList<>();
        final Map<Long, Joints.Wheel> wheelHandles = new HashMap<>();
        final Map<Long, Joints.Joint> anchorJoints = new HashMap<>();

        void closeAll() {
            wheelHandles.values().forEach(ChassisRuntime::safeClose);
            anchorJoints.values().forEach(ChassisRuntime::safeClose);
            wheelHandles.clear();
            anchorJoints.clear();
        }
    }

    private static final Map<RigidBody, BodyState> STATES = Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public void onAttach(MinecraftServer server) {
        active = this;
    }

    @Override
    public void onDetach(MinecraftServer server) {
        if (active == this) active = null;
        for (MountedJoint m : MOUNTED.values()) safeClose(m.joint);
        MOUNTED.clear();
        synchronized (STATES) {
            for (BodyState st : STATES.values()) st.closeAll();
            STATES.clear();
        }
        bearingB = null;
    }

    // ---- 公共一键组装 / 拆解入口（供轴承 / 扭簧 / 活塞右键脚本调用，支持普通世界与母船体） ----

    public static boolean hasMounted(ServerLevel level, BlockPos pos) {
        MountedJoint m = MOUNTED.get(new SiteKey(level, pos.immutable()));
        return m != null && m.child.active() && m.joint.active();
    }

    /** 一键将锚点前方相连方块切割成独立子刚体并挂上对应物理关节，返回组装的方块数（0 表示前方无方块）。 */
    public static int assembleAt(ServerLevel level, BlockPos pos, BlockState state, String kind) {
        ChassisRuntime rt = active;
        if (rt == null) return 0;
        SiteKey key = new SiteKey(level, pos.immutable());
        MountedJoint prev = MOUNTED.remove(key);
        if (prev != null) safeClose(prev.joint);

        Direction dir = state.hasProperty(BlockStateProperties.FACING) ? state.getValue(BlockStateProperties.FACING) : Direction.UP;
        AssemblyUtil.AssemblyResult res = AssemblyUtil.assembleFront(rt, level, pos, dir, AssemblyUtil.DEFAULT_MAX_BLOCKS);
        if (res == null) return 0;

        BlockPiece parentPiece = BlockPiece.of(level, pos);
        RigidBody parentBody = parentPiece != null ? parentPiece.body() : null;
        Vec3 worldAt = BlockPiece.real(level, pos);
        Vec3 axis = parentPiece != null ? parentPiece.direction(dir) : Vec3.atLowerCornerOf(dir.getNormal());
        Vec3 pivot = worldAt.add(axis.scale(0.5));

        Joints.Joint joint;
        if ("piston".equals(kind)) {
            joint = (parentBody != null
                    ? Joints.slider(rt, parentBody, res.body(), pivot, axis)
                    : Joints.slider(rt, res.body(), null, pivot, axis))
                    .limits(Joints.Axis.MOVE_X, 0.0, 2.5);
        } else if ("torsion".equals(kind)) {
            joint = (parentBody != null
                    ? Joints.hinge(rt, parentBody, res.body(), pivot, axis)
                    : Joints.hinge(rt, res.body(), null, pivot, axis))
                    .limits(-45.0, 45.0);
        } else {
            joint = parentBody != null
                    ? Joints.hinge(rt, parentBody, res.body(), pivot, axis)
                    : Joints.hinge(rt, res.body(), null, pivot, axis);
        }

        MOUNTED.put(key, new MountedJoint(level, pos, kind, res.body(), joint));
        return res.blocks();
    }

    /** 一键拆解还原为静态方块。 */
    public static int disassembleAt(ServerLevel level, BlockPos pos) {
        MountedJoint m = MOUNTED.remove(new SiteKey(level, pos.immutable()));
        if (m == null) return 0;
        safeClose(m.joint);
        return AssemblyUtil.disassemble(m.child);
    }

    @Update(interval = 1)
    public void tickChassis(MinecraftServer server) {
        resolveBlocks();
        if (bearingB == Blocks.AIR) return;

        long now = server.getTickCount();

        // 1. 驱动所有已组装的活动关节（无论是装在普通地上还是装在船体刚体上！）
        Iterator<Map.Entry<SiteKey, MountedJoint>> mit = MOUNTED.entrySet().iterator();
        while (mit.hasNext()) {
            MountedJoint m = mit.next().getValue();
            if (!m.child.active() || !m.joint.active() || !m.hostLevel.isLoaded(m.hostPos)) {
                safeClose(m.joint);
                mit.remove();
                continue;
            }
            BlockState st = m.hostLevel.getBlockState(m.hostPos);
            Block b = st.getBlock();
            if (b != bearingB && b != torsionB && b != pistonB) {
                safeClose(m.joint);
                mit.remove();
                continue;
            }
            // 检查子刚体是否仍然紧贴在轴承/扭簧安装点（防挖断中间后外侧悬空还跟着转、内侧却掉下！）
            if (!"piston".equals(m.kind) && !hasBlockNearPivot(m, st)) {
                safeClose(m.joint);
                RigidBody inner = findInnerSplitBody(m, st);
                if (inner != null) {
                    mit.remove();
                    reattachSplit(m, st, inner);
                } else {
                    mit.remove();
                }
                continue;
            }
            tickMountedJoint(m, st);
        }

        // 2. 驱动船体/载具上的悬挂车轮与停泊锚
        Set<RigidBody> seen = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            for (RigidBody body : Bodies.near(level, player.position(), 72.0)) {
                if (!body.active() || !seen.add(body)) continue;
                var pieces = body.pieces();
                if (pieces == null || pieces.isEmpty()) continue;

                BodyState bs = STATES.computeIfAbsent(body, k -> new BodyState());
                if (now - bs.lastScanTick >= 10) rescan(pieces, bs, now);
                if (bs.empty) continue;

                tickBodyWheelsAndAnchors(level, body, bs);
            }
        }
    }

    private void tickMountedJoint(MountedJoint m, BlockState st) {
        BlockPiece parentPiece = BlockPiece.of(m.hostLevel, m.hostPos);
        RigidBody parentBody = parentPiece != null ? parentPiece.body() : null;

        double fwd = 0, left = 0;
        boolean jump = false, hasPilot = false;
        if (parentBody != null) {
            BodyState bs = STATES.get(parentBody);
            if (bs != null) {
                for (CellRef s : bs.seats) {
                    Vec3 ws = s.piece.world(s.cell).add(s.piece.direction(Direction.UP).scale(0.25));
                    LivingEntity rider = Seats.rider(parentBody, parentBody.pose().local(ws));
                    if (rider != null) {
                        Seats.Input in = Seats.input(rider);
                        fwd = in.forward();
                        left = in.left();
                        jump = in.jump();
                        hasPilot = true;
                        break;
                    }
                }
            }
        }

        if ("bearing".equals(m.kind) && m.joint instanceof Joints.Hinge hinge) {
            int mode = intProp(st, "mode", 1);
            KineticNetwork.KineticRead kin = KineticNetwork.sample(m.hostLevel, m.hostPos);
            double kineticDeg = kin.powered() ? Math.toDegrees(kin.speedRad()) : 0.0;
            // 普通物理轴承限制最大扭矩（受阻时会被真实物理卡死，不会无视墙壁硬穿过去）
            double maxTorque = kin.powered()
                    ? Math.min(900.0, Math.max(180.0, kin.torqueNm() * 0.6 + m.child.mass() * 14.0))
                    : Math.max(180.0, m.child.mass() * 14.0);

            if (m.stalled) {
                hinge.release();
                return;
            }

            if (mode == 0) {
                hinge.release();
                m.hasHold = false;
                m.stallTicks = 0;
            } else if (mode == 1 || mode == 2) {
                // 严格机械动力规则：已移除测试保底自转！必须由传动网或驾驶员输入真实动力才旋转
                double pilotDeg = hasPilot ? (140.0 * Math.abs(fwd) + (jump ? 100.0 : 0.0)) : 0.0;
                double spd = kineticDeg + pilotDeg;
                if (spd < 1.0) {
                    hinge.motor(0.0, maxTorque * 0.35);
                    m.stallTicks = 0;
                    m.hasLastAngle = false;
                } else {
                    double dirSign = (mode == 1 ? 1.0 : -1.0) * (kin.powered() ? kin.sign() : 1.0);
                    double curAngle = hinge.angle();
                    if (m.hasLastAngle) {
                        double actualDegPerSec = Math.abs(curAngle - m.lastAngle) * 20.0;
                        // 物理阻塞检测：指令转速 > 18°/s，但实际角速度被障碍物卡到 < 8°/s
                        if (spd > 18.0 && actualDegPerSec < 8.0) {
                            m.stallTicks++;
                            if (m.stallTicks >= 10 && (m.stallTicks % 5 == 0)) {
                                Vec3 wp = BlockPiece.real(m.hostLevel, m.hostPos);
                                if (BlockPiece.realLevel(m.hostLevel) instanceof ServerLevel realLv) {
                                    realLv.sendParticles(ParticleTypes.CRIT, wp.x, wp.y + 0.5, wp.z, 4, 0.25, 0.25, 0.25, 0.08);
                                    realLv.sendParticles(ParticleTypes.SMOKE, wp.x, wp.y + 0.6, wp.z, 3, 0.2, 0.2, 0.2, 0.02);
                                    realLv.playSound(null, BlockPos.containing(wp), SoundEvents.GRINDSTONE_USE,
                                            SoundSource.BLOCKS, 0.55F, 0.6F);
                                }
                            }
                            if (m.stallTicks == 20 && maxTorque >= 220.0 && tryShearWeakestMidBlock(m, maxTorque)) {
                                m.stallTicks = 0;
                                m.hasLastAngle = false;
                                return;
                            }
                            if (m.stallTicks >= 35) {
                                m.stalled = true;
                                hinge.release();
                                Vec3 wp = BlockPiece.real(m.hostLevel, m.hostPos);
                                if (BlockPiece.realLevel(m.hostLevel) instanceof ServerLevel realLv) {
                                    realLv.sendParticles(ParticleTypes.LARGE_SMOKE, wp.x, wp.y + 0.5, wp.z, 10, 0.3, 0.3, 0.3, 0.04);
                                    realLv.playSound(null, BlockPos.containing(wp), SoundEvents.ANVIL_LAND,
                                            SoundSource.BLOCKS, 0.7F, 0.7F);
                                    for (ServerPlayer sp : realLv.players()) {
                                        if (sp.distanceToSqr(wp) <= 24.0 * 24.0) {
                                            sp.displayClientMessage(Component.literal("§c[轴承卡死] §f旋转物理体受阻过载！请清除障碍物后右键轴承复位"), true);
                                        }
                                    }
                                }
                                return;
                            }
                        } else if (m.stallTicks > 0) {
                            m.stallTicks = Math.max(0, m.stallTicks - 2);
                        }
                    }
                    m.lastAngle = curAngle;
                    m.hasLastAngle = true;
                    hinge.motor(dirSign * spd, maxTorque);
                }
                m.hasHold = false;
            } else {
                if (!m.hasHold) {
                    m.holdAngle = hinge.angle();
                    m.hasHold = true;
                }
                m.stallTicks = 0;
                hinge.servo(m.holdAngle, 260.0, 30.0, maxTorque);
            }
        } else if ("torsion".equals(m.kind) && m.joint instanceof Joints.Hinge hinge) {
            int mode = intProp(st, "mode", 0);
            double targetDeg = 0.0;
            if (hasPilot) {
                if (mode == 0) targetDeg = left * 40.0;
                else if (mode == 1) targetDeg = fwd * 35.0;
                else if (mode == 2) targetDeg = jump ? 30.0 : 0.0;
            }
            double maxTorque = Math.max(220.0, m.child.mass() * 22.0);
            hinge.servo(targetDeg, 200.0, 24.0, maxTorque);
        } else if ("piston".equals(m.kind) && m.joint instanceof Joints.Custom slider) {
            KineticNetwork.KineticRead kin = KineticNetwork.sample(m.hostLevel, m.hostPos);
            boolean extended = kin.powered()
                    ? kin.sign() > 0
                    : (st.hasProperty(BlockStateProperties.EXTENDED) && st.getValue(BlockStateProperties.EXTENDED));
            double target = extended ? 2.5 : 0.0;
            double maxForce = Math.max(420.0, m.child.mass() * 35.0);
            slider.spring(Joints.Axis.MOVE_X, target, 180.0, 30.0, maxForce);
        }
    }

    /**
     * 涌现式结构断裂：当旋转物理体受阻且扭矩超过薄弱截面抗剪强度时，
     * 自动寻找旋转臂中段（非根部、非最外端、截面最细/材质最脆）的薄弱方块并将其折断！
     * 折断后外侧断臂会由刚体拆分系统自然脱离飞落，内侧残臂继续自由旋转。
     */
    private static boolean tryShearWeakestMidBlock(MountedJoint m, double torqueNm) {
        List<? extends BlockPiece> pieces = m.child.pieces();
        if (pieces.isEmpty()) return false;

        Vec3 pivot = BlockPiece.real(m.hostLevel, m.hostPos);
        record Candidate(BlockPiece piece, BlockPos cell, BlockState st, Vec3 worldPos, double strength) {}

        // 先收集所有实心格以便 O(1) 查邻接支撑数
        int totalBlocks = 0;
        for (BlockPiece p : pieces) {
            int[] cnt = {0};
            p.each((c, s) -> cnt[0]++);
            totalBlocks += cnt[0];
        }
        if (totalBlocks < 3) return false;

        final Candidate[] weakest = {null};
        for (BlockPiece p : pieces) {
            ServerLevel sl = p.level();
            p.each((cell, st) -> {
                BlockPos at = p.at(cell);
                float hard = st.getDestroySpeed(sl, at);
                if (hard < 0.0F) return; // 不可破坏方块不折断

                Vec3 wp = p.world(cell);
                double distFromPivot = wp.distanceTo(pivot);
                if (distFromPivot < 1.35) return; // 不折断紧贴轴承的根部方块

                int neighbors = 0;
                for (Direction d : Direction.values()) {
                    if (!sl.getBlockState(at.relative(d)).isAir()) neighbors++;
                }
                if (neighbors < 2) return; // 必须是连接中段（至少连接两侧），不能只打掉最外端孤块

                // 截面抗剪强度 = 方块硬度 * 邻接支撑数（1x1 木条/玻璃最先断，铁块/2x2 粗梁更抗剪）
                double strength = Math.max(0.35, hard) * neighbors;
                if (weakest[0] == null || strength < weakest[0].strength) {
                    weakest[0] = new Candidate(p, cell.immutable(), st, wp, strength);
                }
            });
        }

        Candidate target = weakest[0];
        if (target == null) return false;

        double appliedStress = torqueNm / 95.0;
        if (appliedStress <= target.strength) return false; // 材质/截面够硬：扛住不断，交给轴承过载跳闸

        BlockPos breakAt = target.piece.at(target.cell);
        target.piece.level().destroyBlock(breakAt, true);

        if (BlockPiece.realLevel(m.hostLevel) instanceof ServerLevel realLv) {
            Vec3 wp = target.worldPos;
            realLv.sendParticles(ParticleTypes.EXPLOSION, wp.x, wp.y, wp.z, 1, 0, 0, 0, 0);
            realLv.sendParticles(ParticleTypes.SMOKE, wp.x, wp.y, wp.z, 8, 0.25, 0.25, 0.25, 0.04);
            realLv.playSound(null, BlockPos.containing(wp), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR,
                    SoundSource.BLOCKS, 0.9F, 0.85F);
            for (ServerPlayer sp : realLv.players()) {
                if (sp.distanceToSqr(wp) <= 28.0 * 28.0) {
                    sp.displayClientMessage(Component.literal("§e[结构折断] §f旋转臂受阻扭矩过大，已在中段最薄弱截面处剪切断裂！"), true);
                }
            }
        }
        return true;
    }

    /** 检查子刚体在轴承/扭簧安装面 1.35 格内是否仍存在相连方块（挖断根部或拆分外侧后立刻返回 false）。 */
    private static boolean hasBlockNearPivot(MountedJoint m, BlockState st) {
        Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
        BlockPiece parentPiece = BlockPiece.of(m.hostLevel, m.hostPos);
        Vec3 worldAt = BlockPiece.real(m.hostLevel, m.hostPos);
        Vec3 axis = parentPiece != null ? parentPiece.direction(dir) : Vec3.atLowerCornerOf(dir.getNormal());
        Vec3 attachCenter = worldAt.add(axis.scale(1.0));
        return bodyHasBlockNear(m.child, attachCenter, 1.35);
    }

    private static boolean bodyHasBlockNear(RigidBody body, Vec3 target, double maxDist) {
        double maxSq = maxDist * maxDist;
        boolean[] found = {false};
        for (BlockPiece piece : body.pieces()) {
            piece.each((cell, bs) -> {
                if (found[0] || bs.isAir()) return;
                if (piece.world(cell).distanceToSqr(target) <= maxSq) found[0] = true;
            });
            if (found[0]) return true;
        }
        return false;
    }

    /** 刚体被挖断拆分时，若原句柄留给了外侧大块，自动找回仍然贴着转轴的内侧小块。 */
    private static RigidBody findInnerSplitBody(MountedJoint m, BlockState st) {
        Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
        BlockPiece parentPiece = BlockPiece.of(m.hostLevel, m.hostPos);
        RigidBody parentBody = parentPiece != null ? parentPiece.body() : null;
        ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(m.hostLevel);
        Vec3 worldAt = BlockPiece.real(m.hostLevel, m.hostPos);
        Vec3 axis = parentPiece != null ? parentPiece.direction(dir) : Vec3.atLowerCornerOf(dir.getNormal());
        Vec3 attachCenter = worldAt.add(axis.scale(1.0));

        for (RigidBody cand : Bodies.near(realLevel, attachCenter, 2.5)) {
            if (cand == m.child || cand == parentBody || !cand.active()) continue;
            if (bodyHasBlockNear(cand, attachCenter, 1.15)) return cand;
        }
        return null;
    }

    private void reattachSplit(MountedJoint old, BlockState st, RigidBody inner) {
        Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
        BlockPiece parentPiece = BlockPiece.of(old.hostLevel, old.hostPos);
        RigidBody parentBody = parentPiece != null ? parentPiece.body() : null;
        Vec3 worldAt = BlockPiece.real(old.hostLevel, old.hostPos);
        Vec3 axis = parentPiece != null ? parentPiece.direction(dir) : Vec3.atLowerCornerOf(dir.getNormal());
        Vec3 pivot = worldAt.add(axis.scale(0.5));
        Joints.Joint joint = "torsion".equals(old.kind)
                ? (parentBody != null ? Joints.hinge(this, parentBody, inner, pivot, axis) : Joints.hinge(this, inner, null, pivot, axis)).limits(-45.0, 45.0)
                : (parentBody != null ? Joints.hinge(this, parentBody, inner, pivot, axis) : Joints.hinge(this, inner, null, pivot, axis));
        MOUNTED.put(new SiteKey(old.hostLevel, old.hostPos), new MountedJoint(old.hostLevel, old.hostPos, old.kind, inner, joint));
    }

    private static void rescan(List<? extends BlockPiece> pieces, BodyState bs, long now) {
        bs.lastScanTick = now;
        bs.seats.clear();
        bs.wheels.clear();
        bs.anchors.clear();
        Set<Long> liveWheels = new HashSet<>();
        Set<Long> liveAnchors = new HashSet<>();

        for (BlockPiece piece : pieces) {
            piece.each((cell, st) -> {
                Block b = st.getBlock();
                long key = cell.asLong();
                if (b == seatB) bs.seats.add(new CellRef(piece, cell.immutable(), st));
                else if (b == wheelB) {
                    bs.wheels.add(new CellRef(piece, cell.immutable(), st));
                    liveWheels.add(key);
                } else if (b == anchorB) {
                    bs.anchors.add(new CellRef(piece, cell.immutable(), st));
                    liveAnchors.add(key);
                }
            });
        }
        prune(bs.wheelHandles, liveWheels);
        prune(bs.anchorJoints, liveAnchors);
        bs.empty = bs.wheels.isEmpty() && bs.anchors.isEmpty() && bs.seats.isEmpty();
    }

    private void tickBodyWheelsAndAnchors(ServerLevel level, RigidBody body, BodyState bs) {
        double fwd = 0, left = 0;
        boolean jump = false, hasPilot = false;
        for (CellRef s : bs.seats) {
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

        if (!bs.wheels.isEmpty()) {
            int wheelCount = bs.wheels.size();
            double perWheelLoad = Math.max(4.0, body.mass() / wheelCount);
            double stiffness = perWheelLoad * 24.0;
            double damping = Math.sqrt(stiffness * perWheelLoad) * 0.9;

            for (CellRef ref : bs.wheels) {
                long key = ref.cell.asLong();
                BlockState st = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
                if (st.getBlock() != wheelB) continue;
                int mode = intProp(st, "mode", 0);

                Joints.Wheel wheel = bs.wheelHandles.get(key);
                if (wheel != null && !wheel.active()) {
                    bs.wheelHandles.remove(key);
                    wheel = null;
                }
                if (wheel == null) {
                    Vec3 worldHub = ref.piece.world(ref.cell).subtract(ref.piece.direction(Direction.UP).scale(0.25));
                    Vec3 localHub = body.pose().local(worldHub);
                    wheel = Joints.wheel(this, body, localHub, 0.48, 0.36)
                            .suspension(0.45, stiffness, damping)
                            .tyre(1.35, slip -> Math.max(0.45, 1.0 - 0.45 * slip))
                            .inertia(1.2)
                            .look(Blocks.BLACK_CONCRETE.defaultBlockState());
                    bs.wheelHandles.put(key, wheel);
                }

                double steerDeg = (hasPilot && (mode == 1 || mode == 2)) ? left * 28.0 : 0.0;
                wheel.steer(steerDeg);

                if (!hasPilot) {
                    wheel.drive(0.0, 0.0);
                    wheel.brake(perWheelLoad * 4.0);
                } else if (jump) {
                    wheel.drive(0.0, 0.0);
                    wheel.brake(perWheelLoad * 22.0);
                } else if ((mode == 0 || mode == 1) && Math.abs(fwd) > 0.02) {
                    wheel.brake(0.0);
                    wheel.drive(fwd * 16.0, perWheelLoad * 18.0);
                } else {
                    wheel.drive(0.0, 0.0);
                    wheel.brake(0.0);
                }
            }
        }

        for (CellRef ref : bs.anchors) {
            long key = ref.cell.asLong();
            BlockState st = ref.piece.level().getBlockState(ref.piece.at(ref.cell));
            if (st.getBlock() != anchorB) continue;
            boolean locked = st.hasProperty(BlockStateProperties.POWERED) && st.getValue(BlockStateProperties.POWERED);
            Direction dir = st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.DOWN;

            Joints.Joint existing = bs.anchorJoints.get(key);
            if (!locked) {
                if (existing != null) {
                    safeClose(existing);
                    bs.anchorJoints.remove(key);
                }
            } else if (existing == null || !existing.active()) {
                Vec3 worldAt = ref.piece.world(ref.cell);
                Vec3 axis = ref.piece.direction(dir);
                RigidBody target = findFrontBody(level, body, worldAt, axis, 2.2);
                bs.anchorJoints.put(key, Joints.fix(this, body, target));
            }
        }
    }

    public static RigidBody findFrontBody(ServerLevel level, RigidBody self, Vec3 origin, Vec3 dir, double maxDist) {
        Vec3 probe = origin.add(dir.scale(1.0));
        RigidBody best = null;
        double bestScore = Double.MAX_VALUE;
        for (RigidBody other : Bodies.near(level, probe, maxDist)) {
            if (other == self || !other.active()) continue;
            if (other.center().subtract(origin).dot(dir) < -0.2) continue;
            double dist = other.position().distanceTo(probe);
            if (dist < bestScore) {
                bestScore = dist;
                best = other;
            }
        }
        return best;
    }

    private static boolean hasEnergy(RigidBody body) {
        return Energy.on(body) instanceof Energy.Store store && store.stored() > 10.0;
    }

    private static <T extends com.gaodynasty.gdynworld.api.physics.Handle> void prune(Map<Long, T> map, Set<Long> live) {
        Iterator<Map.Entry<Long, T>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!live.contains(e.getKey()) || !e.getValue().active()) {
                safeClose(e.getValue());
                it.remove();
            }
        }
    }

    private static void safeClose(com.gaodynasty.gdynworld.api.physics.Handle handle) {
        try {
            if (handle != null && handle.active()) handle.close();
        } catch (Throwable ignored) {}
    }
}
