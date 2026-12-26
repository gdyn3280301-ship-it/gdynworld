package creation.tools;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.HudDraw;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import core.electric.ElectricGrid;
import creation.energy.Energy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 万能工程表实时 3D 工程视野系统（服务端采样 + 客户端 3D/HUD 渲染，纯脚本热重载）。
 * <p>
 * 支持 5 种视野模式：
 * <ul>
 *   <li>{@link Mode#OFF}：关闭（干净原版视野）</li>
 *   <li>{@link Mode#THERMAL}：热成像视野（深蓝冷区 → 中性灰室温 → 暖橙/炽红/白炽热区）</li>
 *   <li>{@link Mode#ELECTRIC}：电力与能源视野（电压色阶透视框 + 流动电流脉动线 + 能源存量条）</li>
 *   <li>{@link Mode#MAGNETIC}：磁场矢量视野（3D 空间磁力线箭头，按场强蓝→紫→洋红渐变）</li>
 *   <li>{@link Mode#AERO}：气室与力学视野（物理刚体边框/质心/速度与转速矢量 + 密闭气室气压色阶）</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class EngineeringVision extends RuleScript {
    public static final String CHANNEL = "lordera_creation:meter_vision";
    public static final ResourceLocation METER_ID = ResourceLocation.parse("lordera_creation:engineering_meter");

    public enum Mode {
        OFF("mode.lordera_creation.meter.off"),
        THERMAL("mode.lordera_creation.meter.thermal"),
        ELECTRIC("mode.lordera_creation.meter.electric"),
        MAGNETIC("mode.lordera_creation.meter.magnetic"),
        AERO("mode.lordera_creation.meter.aero");

        public final String langKey;

        Mode(String langKey) {
            this.langKey = langKey;
        }

        public Mode next() {
            Mode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    private static final Map<UUID, Mode> PLAYER_MODES = new ConcurrentHashMap<>();

    @Override
    public void onDetach(MinecraftServer server) {
        PLAYER_MODES.clear();
    }

    public static Mode modeOf(ServerPlayer player) {
        return PLAYER_MODES.getOrDefault(player.getUUID(), Mode.OFF);
    }

    public static Mode cycleMode(ServerPlayer player) {
        Mode next = modeOf(player).next();
        if (next == Mode.OFF) PLAYER_MODES.remove(player.getUUID());
        else PLAYER_MODES.put(player.getUUID(), next);

        player.displayClientMessage(Component.translatable("message.lordera_creation.meter.mode_switch",
                Component.translatable(next.langKey)), true);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.5F, 1.2F + next.ordinal() * 0.12F);
        pushSnapshot(player, next);
        return next;
    }

    public static boolean holdingMeter(ItemStack main, ItemStack off) {
        Item meter = BuiltInRegistries.ITEM.get(METER_ID);
        return (!main.isEmpty() && main.getItem() == meter) || (!off.isEmpty() && off.getItem() == meter);
    }

    @Update(interval = 4)
    public void tickServer(MinecraftServer server) {
        if (PLAYER_MODES.isEmpty()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Mode mode = modeOf(player);
            if (mode == Mode.OFF) continue;
            if (!holdingMeter(player.getMainHandItem(), player.getOffhandItem())) continue;
            pushSnapshot(player, mode);
        }
    }

    private static void pushSnapshot(ServerPlayer player, Mode mode) {
        ScriptEvents.Data data = ScriptEvents.of(CHANNEL).integer("mode", mode.ordinal());
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();

        switch (mode) {
            case OFF -> {}
            case THERMAL -> sampleThermal(level, center, data.tag());
            case ELECTRIC -> sampleElectric(level, center, data.tag());
            case MAGNETIC -> sampleMagnetic(level, center, data.tag());
            case AERO -> sampleAero(level, player.position(), data.tag());
        }
        data.to(player);
    }

    // ---- 1. 热成像采样（半径 8 格内的暴露表面方块，最多 520 格） ----

    private static void sampleThermal(ServerLevel level, BlockPos center, CompoundTag tag) {
        final int r = 8, ry = 5, maxCells = 520;
        List<int[]> cells = new ArrayList<>(256);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos nb = new BlockPos.MutableBlockPos();

        for (int dy = -ry; dy <= ry; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r * r) continue;
                    m.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    BlockState st = level.getBlockState(m);
                    if (st.isAir()) continue;
                    if (!isExposed(level, m, nb)) continue;

                    double temp = effectiveTemp(level, m, st);
                    cells.add(new int[]{m.getX(), m.getY(), m.getZ(), (int) Math.round(temp * 10.0)});
                    if (cells.size() >= maxCells) break;
                }
                if (cells.size() >= maxCells) break;
            }
            if (cells.size() >= maxCells) break;
        }

        int[] packed = new int[cells.size() * 4];
        for (int i = 0; i < cells.size(); i++) {
            int[] c = cells.get(i);
            packed[i * 4] = c[0];
            packed[i * 4 + 1] = c[1];
            packed[i * 4 + 2] = c[2];
            packed[i * 4 + 3] = c[3]; // tenths of °C
        }
        tag.putIntArray("cells", packed);

        // 同时扫描附近物理船体/刚体上的方块（BlockPiece）
        List<int[]> pcells = new ArrayList<>();
        for (RigidBody body : Bodies.near(level, Vec3.atCenterOf(center), 16.0)) {
            for (BlockPiece piece : body.pieces()) {
                ServerLevel space = piece.level();
                piece.each((cell, st) -> {
                    if (st.isAir() || pcells.size() >= 240) return;
                    double temp = effectiveTemp(space, piece.at(cell), st);
                    Vec3 wp = piece.world(cell);
                    pcells.add(new int[]{
                            (int) Math.round(wp.x * 100), (int) Math.round(wp.y * 100), (int) Math.round(wp.z * 100),
                            (int) Math.round(temp * 10.0)
                    });
                });
            }
        }
        int[] pPacked = new int[pcells.size() * 4];
        for (int i = 0; i < pcells.size(); i++) System.arraycopy(pcells.get(i), 0, pPacked, i * 4, 4);
        tag.putIntArray("pcells", pPacked);
    }

    private static boolean isExposed(ServerLevel level, BlockPos pos, BlockPos.MutableBlockPos nb) {
        for (Direction d : Direction.values()) {
            nb.setWithOffset(pos, d);
            BlockState nst = level.getBlockState(nb);
            if (nst.isAir() || !nst.isSolidRender(level, nb)) return true;
        }
        return false;
    }

    private static double effectiveTemp(ServerLevel level, BlockPos pos, BlockState st) {
        double t = Heat.get(level, pos);
        if (Math.abs(t - 20.0) > 1.5) return t;
        // 即使未开启 HEAT 规则，自然冷热方块也呈现真实热成像温度
        if (st.is(Blocks.LAVA) || st.is(Blocks.FIRE) || st.is(Blocks.SOUL_FIRE)) return 480.0;
        if (st.is(Blocks.MAGMA_BLOCK)) return 260.0;
        if (st.is(Blocks.CAMPFIRE) || st.is(Blocks.SOUL_CAMPFIRE)) return 220.0;
        if (st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT)) return 180.0;
        if (st.is(Blocks.TORCH) || st.is(Blocks.WALL_TORCH) || st.is(Blocks.LANTERN)) return 95.0;
        if (st.is(Blocks.BLUE_ICE)) return -25.0;
        if (st.is(Blocks.PACKED_ICE) || st.is(Blocks.ICE)) return -12.0;
        if (st.is(Blocks.SNOW) || st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.POWDER_SNOW)) return -6.0;
        if (st.is(Blocks.WATER)) return 8.0;
        return t;
    }

    // ---- 2. 电力与能源采样 ----

    private static void sampleElectric(ServerLevel level, BlockPos center, CompoundTag tag) {
        final int r = 10, ry = 6;
        List<int[]> nodes = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        for (int dy = -ry; dy <= ry; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    m.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    ElectricGrid.Reading rd = ElectricGrid.reading(level, m);
                    Energy.Store store = Energy.storeAt(level, m);
                    boolean hasElec = rd != null && (Math.abs(rd.voltage) > 0.05 || Math.abs(rd.current) > 0.005 || !rd.role.isEmpty());
                    if (!hasElec && store == null) continue;

                    int v10 = hasElec ? (int) Math.round(rd.voltage * 10.0) : 0;
                    int p10 = hasElec ? (int) Math.round(rd.power * 10.0) : 0;
                    int pct = store != null ? (int) Math.round(store.ratio() * 100.0) : -1;
                    nodes.add(new int[]{m.getX(), m.getY(), m.getZ(), v10, p10, pct});
                    if (nodes.size() >= 300) break;
                }
                if (nodes.size() >= 300) break;
            }
            if (nodes.size() >= 300) break;
        }

        int[] packed = new int[nodes.size() * 6];
        for (int i = 0; i < nodes.size(); i++) {
            int[] n = nodes.get(i);
            System.arraycopy(n, 0, packed, i * 6, 6);
        }
        tag.putIntArray("nodes", packed);

        // 同时扫描附近物理船体/刚体上的电力方块与船体能源
        List<int[]> pnodes = new ArrayList<>();
        for (RigidBody body : Bodies.near(level, Vec3.atCenterOf(center), 18.0)) {
            Energy.Store bodyStore = Energy.storeOn(body);
            if (bodyStore != null) {
                Vec3 c = body.center();
                pnodes.add(new int[]{
                        (int) Math.round(c.x * 100), (int) Math.round(c.y * 100), (int) Math.round(c.z * 100),
                        0, 0, (int) Math.round(bodyStore.ratio() * 100.0)
                });
            }
            for (BlockPiece piece : body.pieces()) {
                ServerLevel space = piece.level();
                piece.each((cell, st) -> {
                    if (st.isAir() || pnodes.size() >= 180) return;
                    BlockPos at = piece.at(cell);
                    ElectricGrid.Reading rd = ElectricGrid.reading(space, at);
                    Energy.Store store = Energy.storeAt(space, at);
                    boolean hasElec = rd != null && (Math.abs(rd.voltage) > 0.05 || Math.abs(rd.current) > 0.005 || !rd.role.isEmpty());
                    if (!hasElec && store == null) return;
                    Vec3 wp = piece.world(cell);
                    pnodes.add(new int[]{
                            (int) Math.round(wp.x * 100), (int) Math.round(wp.y * 100), (int) Math.round(wp.z * 100),
                            hasElec ? (int) Math.round(rd.voltage * 10.0) : 0,
                            hasElec ? (int) Math.round(rd.power * 10.0) : 0,
                            store != null ? (int) Math.round(store.ratio() * 100.0) : -1
                    });
                });
            }
        }
        int[] pPacked = new int[pnodes.size() * 6];
        for (int i = 0; i < pnodes.size(); i++) System.arraycopy(pnodes.get(i), 0, pPacked, i * 6, 6);
        tag.putIntArray("pnodes", pPacked);
    }

    // ---- 3. 磁场矢量采样（2 格步进 3D 网格） ----

    private static void sampleMagnetic(ServerLevel level, BlockPos center, CompoundTag tag) {
        final int r = 8, ry = 4, step = 2;
        List<int[]> vecs = new ArrayList<>();
        for (int dy = -ry; dy <= ry; dy += step) {
            for (int dx = -r; dx <= r; dx += step) {
                for (int dz = -r; dz <= r; dz += step) {
                    Vec3 p = new Vec3(center.getX() + dx + 0.5, center.getY() + dy + 0.5, center.getZ() + dz + 0.5);
                    Vec3 b = Magnets.at(level, p);
                    double len = b.length();
                    if (len < 0.002) continue;
                    // 打包坐标（十倍整数）+ 磁场矢量（毫特斯拉 * 10）
                    vecs.add(new int[]{
                            (int) Math.round(p.x * 10), (int) Math.round(p.y * 10), (int) Math.round(p.z * 10),
                            (int) Math.round(b.x * 10000), (int) Math.round(b.y * 10000), (int) Math.round(b.z * 10000)
                    });
                    if (vecs.size() >= 250) break;
                }
            }
        }
        int[] packed = new int[vecs.size() * 6];
        for (int i = 0; i < vecs.size(); i++) {
            System.arraycopy(vecs.get(i), 0, packed, i * 6, 6);
        }
        tag.putIntArray("vecs", packed);
    }

    // ---- 4. 气室与刚体力学采样 ----

    private static void sampleAero(ServerLevel level, Vec3 origin, CompoundTag tag) {
        List<RigidBody> bodies = Bodies.near(level, origin, 24.0);
        List<int[]> bData = new ArrayList<>();
        List<int[]> rData = new ArrayList<>();

        for (RigidBody b : bodies) {
            Vec3 c = b.center();
            Vec3 v = b.velocity();
            Vec3 w = b.spin();
            AABB bb = bodyBounds(b, c);
            bData.add(new int[]{
                    (int) Math.round(bb.minX * 100), (int) Math.round(bb.minY * 100), (int) Math.round(bb.minZ * 100),
                    (int) Math.round(bb.maxX * 100), (int) Math.round(bb.maxY * 100), (int) Math.round(bb.maxZ * 100),
                    (int) Math.round(c.x * 100), (int) Math.round(c.y * 100), (int) Math.round(c.z * 100),
                    (int) Math.round(v.x * 100), (int) Math.round(v.y * 100), (int) Math.round(v.z * 100),
                    (int) Math.round(w.x * 100), (int) Math.round(w.y * 100), (int) Math.round(w.z * 100),
                    (int) Math.round(b.mass() * 10)
            });

            for (AirRoom room : b.rooms()) {
                Vec3 rc = room.center();
                rData.add(new int[]{
                        (int) Math.round(rc.x * 100), (int) Math.round(rc.y * 100), (int) Math.round(rc.z * 100),
                        (int) Math.round(room.pressure() * 1000), // milli-atm
                        (int) Math.round(room.oxygen() * 100),
                        (int) Math.round(room.volume())
                });
            }
        }

        int[] bPacked = new int[bData.size() * 16];
        for (int i = 0; i < bData.size(); i++) System.arraycopy(bData.get(i), 0, bPacked, i * 16, 16);
        int[] rPacked = new int[rData.size() * 6];
        for (int i = 0; i < rData.size(); i++) System.arraycopy(rData.get(i), 0, rPacked, i * 6, 6);
        tag.putIntArray("bodies", bPacked);
        tag.putIntArray("rooms", rPacked);
    }

    private static AABB bodyBounds(RigidBody b, Vec3 center) {
        var boxes = b.shape().boxes();
        if (boxes == null || boxes.isEmpty()) return new AABB(center, center).inflate(0.75);
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        var pose = b.pose();
        for (var bx : boxes) {
            Vec3 wp = pose.world(bx.local().position());
            double r = bx.size().length() * 0.5;
            minX = Math.min(minX, wp.x - r); minY = Math.min(minY, wp.y - r); minZ = Math.min(minZ, wp.z - r);
            maxX = Math.max(maxX, wp.x + r); maxY = Math.max(maxY, wp.y + r); maxZ = Math.max(maxZ, wp.z + r);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    // =========================================================================
    // 客户端实时 3D 视野渲染 + 黄铜工业风标尺 HUD
    // =========================================================================

    public static final class Client extends ClientScript {
        private Mode mode = Mode.OFF;
        private int[] thermalCells = new int[0];
        private int[] thermalPhysCells = new int[0];
        private int[] electricNodes = new int[0];
        private int[] electricPhysNodes = new int[0];
        private int[] magneticVecs = new int[0];
        private int[] aeroBodies = new int[0];
        private int[] aeroRooms = new int[0];
        private long animTicks;

        @Override
        public void init() {
            ClientEvents.on(CHANNEL, data -> {
                int ord = data.integer("mode");
                Mode[] all = Mode.values();
                mode = (ord >= 0 && ord < all.length) ? all[ord] : Mode.OFF;
                CompoundTag t = data.tag();
                switch (mode) {
                    case THERMAL -> {
                        thermalCells = t.getIntArray("cells");
                        thermalPhysCells = t.getIntArray("pcells");
                    }
                    case ELECTRIC -> {
                        electricNodes = t.getIntArray("nodes");
                        electricPhysNodes = t.getIntArray("pnodes");
                    }
                    case MAGNETIC -> magneticVecs = t.getIntArray("vecs");
                    case AERO -> {
                        aeroBodies = t.getIntArray("bodies");
                        aeroRooms = t.getIntArray("rooms");
                    }
                    case OFF -> {
                        thermalCells = new int[0];
                        thermalPhysCells = new int[0];
                        electricNodes = new int[0];
                        electricPhysNodes = new int[0];
                        magneticVecs = new int[0];
                        aeroBodies = new int[0];
                        aeroRooms = new int[0];
                    }
                }
            });
        }

        @Override
        public void tick() {
            animTicks++;
        }

        private boolean active() {
            Minecraft mc = Minecraft.getInstance();
            if (mode == Mode.OFF || mc.player == null || mc.level == null) return false;
            return holdingMeter(mc.player.getMainHandItem(), mc.player.getOffhandItem());
        }

        @Override
        public void renderWorld(WorldDraw draw) {
            if (!active()) return;
            switch (mode) {
                case THERMAL -> drawThermal(draw);
                case ELECTRIC -> drawElectric(draw);
                case MAGNETIC -> drawMagnetic(draw);
                case AERO -> drawAero(draw);
                case OFF -> {}
            }
        }

        private void drawThermal(WorldDraw draw) {
            int n = thermalCells.length / 4;
            for (int i = 0; i < n; i++) {
                int x = thermalCells[i * 4];
                int y = thermalCells[i * 4 + 1];
                int z = thermalCells[i * 4 + 2];
                double temp = thermalCells[i * 4 + 3] * 0.1;

                int color = thermalColor(temp);
                AABB box = new AABB(x, y, z, x + 1, y + 1, z + 1).inflate(0.008);
                draw.fillBox(box, color);
                if (temp >= 110.0 || temp <= -8.0) {
                    draw.xrayLineBox(box.inflate(0.005), (color & 0x00FFFFFF) | 0xD0000000);
                }
            }
            int pn = thermalPhysCells.length / 4;
            for (int i = 0; i < pn; i++) {
                double wx = thermalPhysCells[i * 4] * 0.01;
                double wy = thermalPhysCells[i * 4 + 1] * 0.01;
                double wz = thermalPhysCells[i * 4 + 2] * 0.01;
                double temp = thermalPhysCells[i * 4 + 3] * 0.1;
                int color = thermalColor(temp);
                AABB box = new AABB(wx - 0.51, wy - 0.51, wz - 0.51, wx + 0.51, wy + 0.51, wz + 0.51);
                draw.fillBox(box, color);
                if (temp >= 80.0 || temp <= -5.0) {
                    draw.xrayLineBox(box.inflate(0.01), (color & 0x00FFFFFF) | 0xD8000000);
                }
            }
        }

        private void drawElectric(WorldDraw draw) {
            int n = electricNodes.length / 6;
            double pulse = 0.5 + 0.5 * Math.sin((animTicks + draw.partialTick()) * 0.35);
            for (int i = 0; i < n; i++) {
                int x = electricNodes[i * 6];
                int y = electricNodes[i * 6 + 1];
                int z = electricNodes[i * 6 + 2];
                double v = Math.abs(electricNodes[i * 6 + 3] * 0.1);
                int col = voltageColor(v);
                int fillAlpha = (int) (0x45 + pulse * 0x25);
                AABB box = new AABB(x, y, z, x + 1, y + 1, z + 1).inflate(0.015);
                draw.fillBox(box, (col & 0x00FFFFFF) | (fillAlpha << 24));
                draw.xrayLineBox(box, (col & 0x00FFFFFF) | 0xE0000000);

                // 相邻带电节点之间画电流脉动线
                Vec3 ci = new Vec3(x + 0.5, y + 0.5, z + 0.5);
                for (int j = i + 1; j < n; j++) {
                    int dx = electricNodes[j * 6] - x;
                    int dy = electricNodes[j * 6 + 1] - y;
                    int dz = electricNodes[j * 6 + 2] - z;
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1) {
                        Vec3 cj = new Vec3(electricNodes[j * 6] + 0.5, electricNodes[j * 6 + 1] + 0.5, electricNodes[j * 6 + 2] + 0.5);
                        draw.line(ci, cj, (col & 0x00FFFFFF) | 0xFF000000);
                    }
                }
            }
            int pn = electricPhysNodes.length / 6;
            for (int i = 0; i < pn; i++) {
                double wx = electricPhysNodes[i * 6] * 0.01;
                double wy = electricPhysNodes[i * 6 + 1] * 0.01;
                double wz = electricPhysNodes[i * 6 + 2] * 0.01;
                double v = Math.abs(electricPhysNodes[i * 6 + 3] * 0.1);
                int pct = electricPhysNodes[i * 6 + 5];
                int col = pct >= 0 && v < 1.0 ? 0xFF3CE088 : voltageColor(v);
                int fillAlpha = (int) (0x45 + pulse * 0x25);
                AABB box = new AABB(wx - 0.52, wy - 0.52, wz - 0.52, wx + 0.52, wy + 0.52, wz + 0.52);
                draw.fillBox(box, (col & 0x00FFFFFF) | (fillAlpha << 24));
                draw.xrayLineBox(box, (col & 0x00FFFFFF) | 0xE0000000);
            }
        }

        private void drawMagnetic(WorldDraw draw) {
            int n = magneticVecs.length / 6;
            for (int i = 0; i < n; i++) {
                Vec3 p = new Vec3(magneticVecs[i * 6] * 0.1, magneticVecs[i * 6 + 1] * 0.1, magneticVecs[i * 6 + 2] * 0.1);
                Vec3 b = new Vec3(magneticVecs[i * 6 + 3] * 0.0001, magneticVecs[i * 6 + 4] * 0.0001, magneticVecs[i * 6 + 5] * 0.0001);
                double len = b.length();
                if (len < 1e-4) continue;
                Vec3 dir = b.scale(1.0 / len);
                double visLen = Math.clamp(0.45 + Math.log10(1 + len * 100.0) * 0.45, 0.45, 1.35);
                Vec3 tip = p.add(dir.scale(visLen));
                int col = magneticColor(len * 1000.0);
                draw.line(p, tip, col);
                // 简洁箭头翼
                Vec3 side = dir.cross(Math.abs(dir.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
                Vec3 back = tip.subtract(dir.scale(0.22));
                draw.line(tip, back.add(side.scale(0.12)), col);
                draw.line(tip, back.subtract(side.scale(0.12)), col);
            }
        }

        private void drawAero(WorldDraw draw) {
            int bn = aeroBodies.length / 16;
            for (int i = 0; i < bn; i++) {
                int o = i * 16;
                AABB bb = new AABB(aeroBodies[o] * 0.01, aeroBodies[o + 1] * 0.01, aeroBodies[o + 2] * 0.01,
                        aeroBodies[o + 3] * 0.01, aeroBodies[o + 4] * 0.01, aeroBodies[o + 5] * 0.01);
                Vec3 c = new Vec3(aeroBodies[o + 6] * 0.01, aeroBodies[o + 7] * 0.01, aeroBodies[o + 8] * 0.01);
                Vec3 v = new Vec3(aeroBodies[o + 9] * 0.01, aeroBodies[o + 10] * 0.01, aeroBodies[o + 11] * 0.01);
                Vec3 w = new Vec3(aeroBodies[o + 12] * 0.01, aeroBodies[o + 13] * 0.01, aeroBodies[o + 14] * 0.01);

                draw.xrayLineBox(bb, 0xCC4AD8FF);
                // 质心黄铜十字
                draw.line(c.add(-0.35, 0, 0), c.add(0.35, 0, 0), 0xFFF0C860);
                draw.line(c.add(0, -0.35, 0), c.add(0, 0.35, 0), 0xFFF0C860);
                draw.line(c.add(0, 0, -0.35), c.add(0, 0, 0.35), 0xFFF0C860);
                if (v.length() > 0.15) draw.line(c, c.add(v.scale(0.5)), 0xFF38F0A8);
                if (w.length() > 0.1) draw.line(c, c.add(w.normalize().scale(1.5)), 0xFFFF9838);
            }

            int rn = aeroRooms.length / 6;
            for (int i = 0; i < rn; i++) {
                int o = i * 6;
                Vec3 rc = new Vec3(aeroRooms[o] * 0.01, aeroRooms[o + 1] * 0.01, aeroRooms[o + 2] * 0.01);
                double atm = aeroRooms[o + 3] * 0.001;
                double rad = Math.clamp(Math.cbrt(Math.max(1, aeroRooms[o + 5])) * 0.5, 0.5, 3.0);
                int col = pressureColor(atm);
                AABB rb = new AABB(rc, rc).inflate(rad);
                draw.fillBox(rb, (col & 0x00FFFFFF) | 0x45000000);
                draw.xrayLineBox(rb, (col & 0x00FFFFFF) | 0xE0000000);
            }
        }

        // ---- 精致黄铜工业风顶部视野仪 HUD + 3D 热点悬浮标签 ----

        @Override
        public void renderHud(GuiGraphics g, float partialTick) {
            if (!active()) return;
            Minecraft mc = Minecraft.getInstance();
            Font font = mc.font;
            int sw = mc.getWindow().getGuiScaledWidth();
            int panelW = 196;
            int panelH = 34;
            int x0 = (sw - panelW) / 2;
            int y0 = 10;

            // 黄铜边框 + 深锻铁半透明面板
            g.fill(x0 - 1, y0 - 1, x0 + panelW + 1, y0 + panelH + 1, 0xFFD4A34A);
            g.fill(x0, y0, x0 + panelW, y0 + panelH, 0xCC1E222A);

            Component title = Component.translatable(mode.langKey);
            g.drawString(font, title, x0 + (panelW - font.width(title)) / 2, y0 + 4, 0xFFF4EBD4, true);

            // 连续色带标尺（32 段）
            int barX = x0 + 10, barY = y0 + 16, barW = panelW - 20, barH = 6;
            int segs = 32;
            for (int s = 0; s < segs; s++) {
                float u = s / (float) (segs - 1);
                int c = legendColor(mode, u) | 0xFF000000;
                int sx0 = barX + (barW * s) / segs;
                int sx1 = barX + (barW * (s + 1)) / segs;
                g.fill(sx0, barY, sx1, barY + barH, c);
            }
            // 标尺两端刻字
            String[] labels = legendLabels(mode);
            g.drawString(font, labels[0], barX, y0 + 24, 0xFFB8C4D4, false);
            g.drawString(font, labels[1], x0 + (panelW - font.width(labels[1])) / 2, y0 + 24, 0xFFD8D4C8, false);
            g.drawString(font, labels[2], barX + barW - font.width(labels[2]), y0 + 24, 0xFFFFB070, false);

            // 3D 投影悬浮标签（只标注最突出的热点/电源/气室，避免满屏杂乱）
            drawFloatingTags(g);
        }

        private void drawFloatingTags(GuiGraphics g) {
            if (mode == Mode.THERMAL) {
                int n = thermalCells.length / 4, shown = 0;
                for (int i = 0; i < n && shown < 10; i++) {
                    double temp = thermalCells[i * 4 + 3] * 0.1;
                    if (temp < 80.0 && temp > -8.0) continue;
                    Vec3 wp = new Vec3(thermalCells[i * 4] + 0.5, thermalCells[i * 4 + 1] + 0.8, thermalCells[i * 4 + 2] + 0.5);
                    HudDraw.Anchor a = HudDraw.at(wp, 14.0);
                    if (a == null) continue;
                    int col = thermalColor(temp) & 0x00FFFFFF;
                    HudDraw.text(g, Component.literal(String.format("%.0f°C", temp)), a.x(), a.y(), col, a.alpha(), a.scale() * 0.85F);
                    shown++;
                }
            } else if (mode == Mode.ELECTRIC) {
                int n = electricNodes.length / 6, shown = 0;
                for (int i = 0; i < n && shown < 12; i++) {
                    double v = electricNodes[i * 6 + 3] * 0.1;
                    double p = electricNodes[i * 6 + 4] * 0.1;
                    int pct = electricNodes[i * 6 + 5];
                    if (Math.abs(v) < 0.5 && pct < 0) continue;
                    Vec3 wp = new Vec3(electricNodes[i * 6] + 0.5, electricNodes[i * 6 + 1] + 0.9, electricNodes[i * 6 + 2] + 0.5);
                    HudDraw.Anchor a = HudDraw.at(wp, 16.0);
                    if (a == null) continue;
                    String txt = pct >= 0
                            ? String.format("%.1fV  %d%%", v, pct)
                            : (p > 0.5 ? String.format("%.1fV  %.0fW", v, p) : String.format("%.1fV", v));
                    HudDraw.text(g, Component.literal(txt), a.x(), a.y(), voltageColor(Math.abs(v)) & 0x00FFFFFF, a.alpha(), a.scale() * 0.85F);
                    if (pct >= 0) {
                        HudDraw.bar(g, a.x() - 14, a.y() + 9, 28, 3, pct / 100.0F, 0xFF3CE088, a.alpha());
                    }
                    shown++;
                }
            } else if (mode == Mode.AERO) {
                int rn = aeroRooms.length / 6;
                for (int i = 0; i < rn; i++) {
                    int o = i * 6;
                    Vec3 rc = new Vec3(aeroRooms[o] * 0.01, aeroRooms[o + 1] * 0.01, aeroRooms[o + 2] * 0.01);
                    HudDraw.Anchor a = HudDraw.at(rc, 24.0);
                    if (a == null) continue;
                    double kpa = aeroRooms[o + 3] * 0.101325;
                    int o2 = aeroRooms[o + 4];
                    HudDraw.text(g, Component.literal(String.format("%.0f kPa  O2:%d%%", kpa, o2)),
                            a.x(), a.y(), 0xFF80F0FF, a.alpha(), a.scale() * 0.9F);
                }
            }
        }

        // ---- 颜色映射：经典红—灰—蓝热成像 / 电压 / 磁场 / 气压 ----

        /**
         * 热成像红-灰-蓝映射：
         * <= -20°C 深冰蓝 -> 0°C 清蓝 -> 20°C 中性冷灰（低透明不挡视野） -> 80°C 暖琥珀 -> 200°C 炽红 -> 450°C+ 白炽黄白
         */
        private static int thermalColor(double c) {
            if (c <= 20.0) {
                // 冷区：20°C(灰, alpha 42) -> 0°C(蓝, alpha 110) -> -25°C(深冰蓝, alpha 165)
                float t = (float) Math.clamp((20.0 - c) / 45.0, 0.0, 1.0);
                int r = lerp(128, 30, t);
                int g = lerp(136, 120, t);
                int b = lerp(148, 255, t);
                int a = lerp(42, 165, t);
                return (a << 24) | (r << 16) | (g << 8) | b;
            } else if (c <= 180.0) {
                // 温热区：20°C(灰) -> 180°C(炽红)
                float t = (float) Math.clamp((c - 20.0) / 160.0, 0.0, 1.0);
                int r = lerp(128, 245, t);
                int g = lerp(136, 54, t);
                int b = lerp(148, 32, t);
                int a = lerp(42, 160, t);
                return (a << 24) | (r << 16) | (g << 8) | b;
            } else {
                // 高温白炽区：180°C(炽红) -> 480°C(白炽亮黄)
                float t = (float) Math.clamp((c - 180.0) / 300.0, 0.0, 1.0);
                int r = lerp(245, 255, t);
                int g = lerp(54, 244, t);
                int b = lerp(32, 180, t);
                int a = lerp(160, 200, t);
                return (a << 24) | (r << 16) | (g << 8) | b;
            }
        }

        private static int voltageColor(double v) {
            if (v < 1.0) return 0xFF8894A4;
            if (v < 18.0) return 0xFF3CE088; // 12V 翠绿
            if (v < 36.0) return 0xFFF2CA50; // 24V 金黄
            if (v < 80.0) return 0xFFFF7838; // 48V 橙红
            return 0xFFD060FF;               // 高压 紫电
        }

        private static int magneticColor(double mT) {
            float t = (float) Math.clamp(Math.log10(1.0 + mT) / 3.0, 0.0, 1.0);
            int r = lerp(60, 245, t);
            int g = lerp(140, 70, t);
            int b = lerp(255, 230, t);
            return 0xEE000000 | (r << 16) | (g << 8) | b;
        }

        private static int pressureColor(double atm) {
            if (atm < 0.85) return 0xFF40C8FF;
            if (atm <= 1.25) return 0xFF42E08A;
            return 0xFFFF6840;
        }

        private static int legendColor(Mode m, float u) {
            return switch (m) {
                case THERMAL -> thermalColor(-20.0 + u * 470.0);
                case ELECTRIC -> voltageColor(u * 100.0);
                case MAGNETIC -> magneticColor(Math.pow(10.0, u * 3.0) - 1.0);
                case AERO -> pressureColor(0.5 + u * 1.5);
                case OFF -> 0xFF808080;
            };
        }

        private static String[] legendLabels(Mode m) {
            return switch (m) {
                case THERMAL -> new String[]{"-20°C", "20°C", "450°C+"};
                case ELECTRIC -> new String[]{"0V", "24V", "100V+"};
                case MAGNETIC -> new String[]{"1 mT", "30 mT", "1 T"};
                case AERO -> new String[]{"50 kPa", "101 kPa", "200 kPa"};
                case OFF -> new String[]{"", "", ""};
            };
        }

        private static int lerp(int a, int b, float t) {
            return Math.clamp(Math.round(a + (b - a) * t), 0, 255);
        }
    }
}
