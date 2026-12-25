package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.SpatialIndex;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * 客户端脚本用：按区段（16×16×16）取占用、流体、发光方块和光照，带版本号，并按订阅范围增量通知哪些区段变了。
 * 体素化、探针、GI、光照传播、阴影失效范围由脚本决定；核心只给数据和「哪里变了」。
 * <pre>{@code
 * var sub = SpatialData.subscribe(() -> Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), 4, 2, 2);
 * // 每刻：最多处理 32 个变了的区段
 * sub.poll(key -> {
 *     var s = SpatialData.section(key);
 *     if (s.state() == SpatialData.State.UNLOADED) forget(key);
 *     else rebuild(key, s);                                  // s.solid(x, y, z)、s.emitters()、s.blockLight(x, y, z)……
 * }, 32);
 * }</pre>
 * <b>什么时候算变</b>：方块变化、光照更新（原版让区段重建网格的同一处）、区块加载 / 卸载。每次变化区段版本号取全局递增的新值。
 * 订阅一开始和范围移动时，新进入范围的区段（包括还没加载的）也会被列出一次。同一区段在被取走前变多次只列一次。
 * <p><b>代价</b>：没有订阅时什么都不记。{@link #section} 现算并按版本缓存（一个区段 4096 格扫一遍），只在被问时算；不遍历全世界。
 * 只在客户端主线程用。
 */
public final class SpatialData {
    private SpatialData() {}

    /** {@code UNLOADED}：区块没加载（不是空气）；{@code EMPTY}：加载了、全是空气或在世界高度以外；{@code DATA}：有方块。 */
    public enum State { UNLOADED, EMPTY, DATA }

    /**
     * 一个区段的快照。格子下标 {@code index = (y << 8) | (z << 4) | x}（区段内坐标 0～15）。
     * {@code solid}、{@code fluid} 各 64 个 long 的位图（不透光的完整方块 / 含流体）；{@code emitters} 每项 {@code index | (亮度 << 12)}；
     * {@code blockLight}、{@code skyLight} 是原版半字节数组（2048 字节，下标同上，偶数格在低四位），没有时为 null。快照不要改。
     */
    public record Section(long key, State state, long version, long[] solid, long[] fluid, int[] emitters,
                          @Nullable byte[] blockLight, @Nullable byte[] skyLight) {
        public static int index(int x, int y, int z) { return (y << 8) | (z << 4) | x; }

        public boolean solid(int x, int y, int z) { return bit(solid, index(x, y, z)); }

        public boolean fluid(int x, int y, int z) { return bit(fluid, index(x, y, z)); }

        public int blockLight(int x, int y, int z) { return nibble(blockLight, index(x, y, z)); }

        public int skyLight(int x, int y, int z) { return nibble(skyLight, index(x, y, z)); }

        public int sectionX() { return SectionPos.x(key); }
        public int sectionY() { return SectionPos.y(key); }
        public int sectionZ() { return SectionPos.z(key); }

        private static boolean bit(long[] bits, int i) { return bits.length != 0 && (bits[i >>> 6] >>> (i & 63) & 1L) != 0; }

        private static int nibble(@Nullable byte[] data, int i) {
            return data == null ? 0 : (data[i >>> 1] >>> ((i & 1) << 2)) & 15;
        }
    }

    /** 订阅：{@code close()} 撤掉。 */
    public interface Subscription extends RenderHooks.Binding {
        /** 取走最多 {@code max} 个变了的区段键（{@link SectionPos#asLong}），返回取走几个。 */
        int poll(LongConsumer out, int max);

        /** 还有几个没取走。 */
        int pending();
    }

    /**
     * 以 {@code center}（每刻取一次）所在区段为中心，水平 {@code radius} 个区段、向下 {@code below}、向上 {@code above} 个区段的范围（都 0～16）。
     */
    public static Subscription subscribe(Supplier<Vec3> center, int radius, int below, int above) {
        if (radius < 0 || radius > 16 || below < 0 || below > 16 || above < 0 || above > 16)
            throw new IllegalArgumentException("radius / below / above 0..16");
        return SpatialIndex.subscribe(center, radius, below, above);
    }

    public static Section section(long key) {
        return SpatialIndex.section(key);
    }

    public static Section section(int sectionX, int sectionY, int sectionZ) {
        return SpatialIndex.section(SectionPos.asLong(sectionX, sectionY, sectionZ));
    }

    /**
     * 一个区段每格大概什么颜色，体素化、光线追踪用。4096 项，下标同 {@link Section}，按 RGBA8 排（低位是红），能直接 {@code Volume.pack} 上传。
     * 透明度那 8 位：高 4 位是挡多少光（15 整块不透光、9 树叶、3 染色玻璃、0 不挡），低 4 位是发光等级，发光的格子颜色是光的颜色。
     * 全是空气、没加载、超出世界高度时返回 null。每次现算，不缓存。
     */
    @Nullable
    public static int[] tones(long key) { return com.gaodynasty.gdynworld.internal.client.fx.BlockTones.section(key); }

    /** 这种方块发的光是什么颜色（0xRRGGBB），从贴图里亮的地方算。 */
    public static int glow(net.minecraft.world.level.block.state.BlockState state) { return com.gaodynasty.gdynworld.internal.client.fx.BlockTones.glow(state); }

    /** 区段的版本号（0 = 没记过：订阅范围外或已卸载）。 */
    public static long version(long key) {
        return SpatialIndex.version(key);
    }

    /** 全局版本号：任何被记录的区段变一次就加一。 */
    public static long version() {
        return SpatialIndex.version();
    }
}
