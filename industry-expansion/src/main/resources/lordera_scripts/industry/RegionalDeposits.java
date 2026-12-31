package industry.core;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/**
 * 区域化稀疏富矿与油田分布公共算法（纯确定性种子哈希 O(1) 计算，零区块扫描开销）。
 * <p>
 * 将世界划分为 8x8 区块（128x128 格）的地质单元格，每格最多蕴藏 1 处大型深层矿床或油田，
 * 矿种与群系/维度强绑定，供地质勘探锤、机械钻机与深井抽油机统一查询。
 */
@Script(defaultOn = true)
public final class RegionalDeposits extends RuleScript {
    public enum Kind {
        TIN("tin", -16, 48, 0xD8E2E8),
        ZINC("zinc", -32, 40, 0x7A9BB8),
        BAUXITE("bauxite", 32, 140, 0xC96E4B),
        SULFUR("sulfur", -48, 36, 0xE6D839),
        SALTPETER("saltpeter", 16, 80, 0xE8DFC0),
        LIMESTONE("limestone", 0, 72, 0xCFC9B2),
        CRUDE_OIL("crude_oil", -40, 24, 0x26262C);

        public final String key;
        public final int minY;
        public final int maxY;
        public final int colorRgb;

        Kind(String key, int minY, int maxY, int colorRgb) {
            this.key = key;
            this.minY = minY;
            this.maxY = maxY;
            this.colorRgb = colorRgb;
        }
    }

    /** 矿床查询结果：种类、中心坐标、品位（1=贫矿, 2=普通, 3=富矿, 4=超级富矿）与初始储量估算。 */
    public record Deposit(Kind kind, BlockPos center, int grade, int totalYield) {}

    private static final int REGION_CHUNKS = 8; // 128x128 格地质大区

    /** 查询指定坐标所在地质大区是否存在大型深层矿床/油田（O(1) 无扫描）。 */
    public static Deposit depositInRegion(ServerLevel level, int rx, int rz) {
        long seed = level.getSeed();
        long h = mix64(seed ^ (rx * 0x9E3779B97F4A7C15L) ^ (rz * 0xBF58476D1CE4E5B9L));
        // 约 42% 的 128x128 地质区存在大型富矿床，保持「区域化稀疏」以驱动探索与物流
        if ((h & 0xFFL) >= 108L) return null;

        int offX = (int) ((h >>> 8) & 0x7FL);
        int offZ = (int) ((h >>> 15) & 0x7FL);
        int cx = (rx * REGION_CHUNKS << 4) + offX;
        int cz = (rz * REGION_CHUNKS << 4) + offZ;

        Kind kind = pickKind(level, cx, cz, h >>> 24);
        int ySpan = Math.max(1, kind.maxY - kind.minY);
        int cy = kind.minY + (int) (Math.floorMod(h >>> 32, ySpan));

        int roll = (int) ((h >>> 40) & 0xFFL);
        int grade = roll < 22 ? 4 : (roll < 85 ? 3 : (roll < 190 ? 2 : 1));
        int yield = switch (grade) {
            case 4 -> 18000;
            case 3 -> 9500;
            case 2 -> 4200;
            default -> 1600;
        };
        return new Deposit(kind, new BlockPos(cx, cy, cz), grade, yield);
    }

    /** 查找玩家周围 3x3 地质大区（约 ±192 格）内最近的一处深层矿床/油田。 */
    public static Deposit findNearest(ServerLevel level, BlockPos from) {
        ChunkPos cp = new ChunkPos(from);
        int baseRx = Math.floorDiv(cp.x, REGION_CHUNKS);
        int baseRz = Math.floorDiv(cp.z, REGION_CHUNKS);
        Deposit best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Deposit d = depositInRegion(level, baseRx + dx, baseRz + dz);
                if (d == null) continue;
                double ddx = d.center.getX() - from.getX();
                double ddz = d.center.getZ() - from.getZ();
                double distSq = ddx * ddx + ddz * ddz;
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = d;
                }
            }
        }
        return best;
    }

    private static Kind pickKind(ServerLevel level, int x, int z, long h) {
        if (level.dimension() == Level.NETHER) {
            return (h & 3L) == 0L ? Kind.ZINC : Kind.SULFUR;
        }
        Holder<Biome> holder = level.getBiome(new BlockPos(x, 64, z));
        String biomeId = holder.unwrapKey().map(k -> k.location().getPath()).orElse("");

        if (biomeId.contains("badlands") || biomeId.contains("savanna") || biomeId.contains("jungle")) {
            return (h & 1L) == 0L ? Kind.BAUXITE : Kind.ZINC;
        }
        if (biomeId.contains("desert")) {
            return (h & 1L) == 0L ? Kind.CRUDE_OIL : Kind.SALTPETER;
        }
        if (biomeId.contains("ocean")) {
            return (h & 2L) == 0L ? Kind.CRUDE_OIL : Kind.LIMESTONE;
        }
        if (biomeId.contains("river") || biomeId.contains("swamp") || biomeId.contains("mangrove")) {
            return (h & 1L) == 0L ? Kind.TIN : Kind.LIMESTONE;
        }
        if (biomeId.contains("peak") || biomeId.contains("mountain") || biomeId.contains("hill")) {
            return switch ((int) (h & 3L)) {
                case 0 -> Kind.ZINC;
                case 1 -> Kind.BAUXITE;
                case 2 -> Kind.SULFUR;
                default -> Kind.LIMESTONE;
            };
        }
        return switch ((int) Math.floorMod(h, 6)) {
            case 0 -> Kind.TIN;
            case 1 -> Kind.ZINC;
            case 2 -> Kind.LIMESTONE;
            case 3 -> Kind.SALTPETER;
            case 4 -> Kind.SULFUR;
            default -> Kind.BAUXITE;
        };
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
