package creation.survival;

import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.VanillaEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * 服务端发包级防矿透规则脚本（{@code creation.survival.AntiXrayScript}）。
 * <p>
 * 原理（零存档污染、低开销）：
 * <ul>
 *   <li>在区块下发给客户端后（{@link ChunkWatchEvent.Sent}），利用区段调色板 {@code maybeHas} 快速跳过无矿区段，
 *       仅对 6 个面全部被不透明方块包裹的“完全埋藏矿石”下发伪装方块更新包（石头 / 深板岩 / 下界岩）；</li>
 *   <li>一旦玩家挖掘、点击或爆炸揭开相邻方块，立即向附近玩家下发真实方块包，正常挖矿零感知；</li>
 *   <li>支持自动识别所有原版矿石与模组矿石（注册名含 {@code _ore} 或远古残骸），默认关闭，可在脚本管理界面一键开启。</li>
 * </ul>
 */
@Script(defaultOn = false)
public final class AntiXrayScript extends RuleScript {
    static final Param<Double> MAX_Y = Param.decimal("max_y", 64.0)
            .range(-64, 320).step(8)
            .label("param.lordera_creation.antixray.max_y");
    static final Param<Boolean> BYPASS_CREATIVE = Param.bool("bypass_creative", true)
            .label("param.lordera_creation.antixray.bypass_creative");

    private static volatile Set<Block> ORE_CACHE;

    @Override
    public void onAttach(MinecraftServer server) {
        ORE_CACHE = buildOreSet();

        // 1. 区块下发完成后，向该玩家伪装所有完全埋藏（6 面不透光）的矿石
        own(VanillaEvents.on(ChunkWatchEvent.Sent.class, e -> {
            ServerPlayer player = e.getPlayer();
            if (shouldBypass(player)) return;
            obfuscateChunkForPlayer(e.getLevel(), e.getChunk(), player);
        }));

        // 2. 方块被破坏时，立即向附近玩家还原周围 1 格内新暴露的真实矿石
        own(VanillaEvents.on(BlockEvent.BreakEvent.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl) {
                revealNeighbors(sl, e.getPos());
            }
        }));

        // 3. 玩家左键敲击被伪装的方块时，立刻还原真实方块防止客户端挖掘速度错乱
        own(VanillaEvents.on(PlayerInteractEvent.LeftClickBlock.class, e -> {
            if (e.getEntity() instanceof ServerPlayer sp && e.getLevel() instanceof ServerLevel sl) {
                if (shouldBypass(sp)) return;
                BlockPos pos = e.getPos();
                BlockState real = sl.getBlockState(pos);
                if (isTargetOre(real)) {
                    sp.connection.send(new ClientboundBlockUpdatePacket(pos, real));
                }
            }
        }));

        // 4. 爆炸炸开矿道时，还原所有受影响方块周围新暴露的矿石
        own(VanillaEvents.on(ExplosionEvent.Detonate.class, e -> {
            if (!(e.getLevel() instanceof ServerLevel sl)) return;
            Set<BlockPos> toReveal = new HashSet<>();
            for (BlockPos p : e.getAffectedBlocks()) {
                for (Direction d : Direction.values()) {
                    BlockPos nb = p.relative(d);
                    if (isTargetOre(sl.getBlockState(nb))) toReveal.add(nb);
                }
            }
            if (!toReveal.isEmpty()) {
                revealBatch(sl, toReveal);
            }
        }));
    }

    private boolean shouldBypass(ServerPlayer player) {
        if (player.isSpectator()) return true;
        return BYPASS_CREATIVE.get(this) && player.isCreative();
    }

    private void obfuscateChunkForPlayer(ServerLevel level, LevelChunk chunk, ServerPlayer player) {
        int maxY = MAX_Y.get(this).intValue();
        boolean isNether = level.dimension() == Level.NETHER;
        BlockState stone = isNether ? Blocks.NETHERRACK.defaultBlockState() : Blocks.STONE.defaultBlockState();
        BlockState deepslate = isNether ? Blocks.NETHERRACK.defaultBlockState() : Blocks.DEEPSLATE.defaultBlockState();

        LevelChunkSection[] sections = chunk.getSections();
        int minSectionY = chunk.getMinSection();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();

        for (int idx = 0; idx < sections.length; idx++) {
            int secBlockY = (minSectionY + idx) << 4;
            if (secBlockY > maxY) break;
            LevelChunkSection sec = sections[idx];
            if (sec == null || sec.hasOnlyAir()) continue;
            // O(1) 调色板过滤：整个 16x16x16 区段不含目标矿石则直接跳过
            if (!sec.maybeHas(AntiXrayScript::isTargetOre)) continue;

            int yLim = Math.min(16, maxY - secBlockY + 1);
            for (int y = 0; y < yLim; y++) {
                int wy = secBlockY + y;
                for (int z = 0; z < 16; z++) {
                    int wz = baseZ + z;
                    for (int x = 0; x < 16; x++) {
                        BlockState st = sec.getBlockState(x, y, z);
                        if (!isTargetOre(st)) continue;
                        int wx = baseX + x;
                        mp.set(wx, wy, wz);
                        if (isCompletelyBuried(level, mp)) {
                            BlockState disguise = (wy < 0) ? deepslate : stone;
                            player.connection.send(new ClientboundBlockUpdatePacket(mp.immutable(), disguise));
                        }
                    }
                }
            }
        }
    }

    private static boolean isCompletelyBuried(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos nb = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            nb.setWithOffset(pos, d);
            if (!level.isLoaded(nb)) return false;
            BlockState ns = level.getBlockState(nb);
            if (!ns.canOcclude() || !ns.isSolidRender(level, nb)) return false;
        }
        return true;
    }

    private static void revealNeighbors(ServerLevel level, BlockPos broken) {
        Set<BlockPos> ores = null;
        for (Direction d : Direction.values()) {
            BlockPos nb = broken.relative(d);
            if (level.isLoaded(nb) && isTargetOre(level.getBlockState(nb))) {
                if (ores == null) ores = new HashSet<>();
                ores.add(nb);
            }
        }
        if (ores != null) revealBatch(level, ores);
    }

    private static void revealBatch(ServerLevel level, Set<BlockPos> positions) {
        BlockPos first = positions.iterator().next();
        double cx = first.getX() + 0.5, cz = first.getZ() + 0.5;
        for (ServerPlayer sp : level.players()) {
            double dx = sp.getX() - cx, dz = sp.getZ() - cz;
            if (dx * dx + dz * dz > 160.0 * 160.0) continue;
            for (BlockPos p : positions) {
                sp.connection.send(new ClientboundBlockUpdatePacket(p, level.getBlockState(p)));
            }
        }
    }

    private static boolean isTargetOre(BlockState state) {
        Set<Block> cache = ORE_CACHE;
        return cache != null && cache.contains(state.getBlock());
    }

    private static Set<Block> buildOreSet() {
        Set<Block> set = new HashSet<>();
        set.add(Blocks.ANCIENT_DEBRIS);
        set.add(Blocks.RAW_IRON_BLOCK);
        set.add(Blocks.RAW_GOLD_BLOCK);
        set.add(Blocks.RAW_COPPER_BLOCK);
        for (var entry : BuiltInRegistries.BLOCK.entrySet()) {
            String path = entry.getKey().location().getPath();
            if (path.endsWith("_ore") || path.contains("_ore_")) {
                set.add(entry.getValue());
            }
        }
        return Set.copyOf(set);
    }
}
