package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 多体节（像末影龙）：NPC 本体是头，身后或身上挂几节碰撞箱。服务端设，自动同步、跟着存档。
 * <pre>{@code
 * NpcBody.set(npc, NpcBody.chain(12, 0.9, 1.0F, 0.8F)   // 蛇 / 蜈蚣：12 节沿走过的路排开，间距 0.9 格
 *         .taper(0.4F)                                  // 越往尾巴越细，最后一节是 0.4 倍
 *         .damage(11, 2.0F));                           // 尾巴尖是弱点：伤害 ×2
 * NpcBody.set(npc, NpcBody.fixed()                      // 固定部位：跟着身体朝向转
 *         .part("wing_l", new Vec3(-2, 1.5, 0), 2F, 0.4F)
 *         .part("wing_r", new Vec3(2, 1.5, 0), 2F, 0.4F).damage(0.5F));
 * NpcBody.clear(npc);
 * }</pre>
 * 打中某一节：先过修改点 {@code tree:lordera:body/hurt}（参数 {@link PartHit}：改伤害、取消，比如「打掉翅膀就不能飞」），
 * 再按节的倍率转给本体（原版受伤流程）。寻路、移动只算本体；节不推挤别人。控制模式点中任何一节都等于点中本体。
 * 节怎么画由模型决定：几何体模型里叫 {@code segment_0}、{@code segment_1}…… 的骨骼画在对应那节（都没有、只有一个 {@code segment}
 * 骨骼时每节画一遍；骨骼建在原点，也就是那节的脚下中心），客户端适配器用 {@link #poses} 读。
 */
public final class NpcBody {
    public static final String CHAIN = "lordera:chain", FIXED = "lordera:fixed";

    private static final Map<String, BodyLayout.Factory> FACTORIES = new ConcurrentHashMap<>();

    static {
        register(CHAIN, com.gaodynasty.gdynworld.internal.npc.body.ChainLayout::new);
        register(FIXED, com.gaodynasty.gdynworld.internal.npc.body.FixedLayout::new);
    }

    private NpcBody() {}

    /** 一种排法：种类 + 参数（同步、存档的就是这两样）。 */
    public interface Def {
        String kind();

        CompoundTag params();

        static Def of(String kind, CompoundTag params) {
            return new Def() {
                public String kind() { return kind; }
                public CompoundTag params() { return params; }
            };
        }
    }

    /** 登记一种排法（服务端脚本和客户端脚本都登记同一个种类）。 */
    public static void register(String kind, BodyLayout.Factory factory) {
        FACTORIES.put(kind, factory);
    }

    /** 引擎用：按种类造排法（没登记的种类按链排，节数取参数里的 {@code count}）。 */
    public static BodyLayout create(String kind, CompoundTag params) {
        BodyLayout.Factory f = FACTORIES.get(kind);
        try {
            if (f != null) {
                return f.create(params);
            }
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Body layout {} failed to build", kind, e);
        }
        return new com.gaodynasty.gdynworld.internal.npc.body.ChainLayout(params);
    }

    public static void set(GdynNpc npc, Def def) {
        npc.setBody(def.kind(), def.params().copy());
    }

    public static void clear(GdynNpc npc) {
        npc.setBody("", new CompoundTag());
    }

    /** 有几节（没有是 0）。 */
    public static int count(GdynNpc npc) {
        var b = npc.body();
        return b == null ? 0 : b.poses().length;
    }

    /** 这一刻每节的位置朝向（只读；没有体节是空数组）。客户端适配器画节用。 */
    public static BodyLayout.Pose[] poses(GdynNpc npc) {
        var b = npc.body();
        return b == null ? new BodyLayout.Pose[0] : b.poses();
    }

    /** 每节的定义。 */
    public static List<BodyLayout.Segment> segments(GdynNpc npc) {
        var b = npc.body();
        return b == null ? List.of() : b.layout().segments();
    }

    // ---- 内置排法 ----

    /** 链：{@code count} 节沿本体走过的路排开，相邻间距 {@code spacing} 格（从本体脚下量起）。 */
    public static Chain chain(int count, double spacing, float width, float height) {
        return new Chain(count, spacing, width, height);
    }

    /** 固定部位：每个部位相对本体脚下有个偏移（x 右、y 上、z 前），跟着身体朝向转。 */
    public static Fixed fixed() {
        return new Fixed();
    }

    public static final class Chain implements Def {
        private final CompoundTag t = new CompoundTag();

        Chain(int count, double spacing, float width, float height) {
            t.putInt("count", Math.max(1, Math.min(64, count)));
            t.putDouble("spacing", Math.max(0.1, spacing));
            t.putFloat("width", width);
            t.putFloat("height", height);
            t.putFloat("taper", 1);
            t.putDouble("gap", spacing);
        }

        /** 越往尾巴越细：最后一节的大小是第一节的 {@code endScale} 倍，中间线性。 */
        public Chain taper(float endScale) {
            t.putFloat("taper", endScale);
            return this;
        }

        /** 第一节离本体多远（默认等于间距）。 */
        public Chain gap(double blocks) {
            t.putDouble("gap", blocks);
            return this;
        }

        /** 第 {@code index} 节的受伤倍率。 */
        public Chain damage(int index, float multiplier) {
            CompoundTag d = t.getCompound("damage");
            d.putFloat(Integer.toString(index), multiplier);
            t.put("damage", d);
            return this;
        }

        /** 每节都一样的受伤倍率（单独设过的不变）。 */
        public Chain damage(float multiplier) {
            t.putFloat("damageAll", multiplier);
            return this;
        }

        public String kind() { return CHAIN; }
        public CompoundTag params() { return t; }
    }

    public static final class Fixed implements Def {
        private final CompoundTag t = new CompoundTag();
        private final ListTag parts = new ListTag();

        Fixed() {
            t.put("parts", parts);
        }

        public Fixed part(String name, Vec3 offset, float width, float height) {
            CompoundTag p = new CompoundTag();
            p.putString("name", name);
            p.putDouble("x", offset.x);
            p.putDouble("y", offset.y);
            p.putDouble("z", offset.z);
            p.putFloat("w", width);
            p.putFloat("h", height);
            p.putFloat("damage", 1);
            parts.add(p);
            return this;
        }

        /** 上一个部位的受伤倍率。 */
        public Fixed damage(float multiplier) {
            if (!parts.isEmpty()) {
                parts.getCompound(parts.size() - 1).putFloat("damage", multiplier);
            }
            return this;
        }

        public String kind() { return FIXED; }
        public CompoundTag params() { return t; }
    }

    /** 读链参数用的小工具（内置排法共用）。 */
    @Nullable
    public static ListTag list(CompoundTag t, String key) {
        return t.contains(key) ? t.getList(key, Tag.TAG_COMPOUND) : null;
    }
}
