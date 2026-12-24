package com.gaodynasty.gdynworld.api.script;

import net.minecraft.resources.ResourceLocation;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

/**
 * NPC 的外观模型、皮肤、披风和碰撞箱（服务端设，自动同步给正在看它和之后开始看它的客户端，跟着存档）。
 * 只换外观，UUID、阵营、任务、生命、脚本都不变。
 * <pre>{@code
 * NpcLook.model(npc, "minecraft:bat");   // 用原版蝙蝠的模型和动画（任何原版实体类型 ID 都行）
 * NpcLook.size(npc, 0.5F, 0.9F);         // 碰撞箱跟着变小（碰撞、寻路、选取都按它）
 * MoveModes.set(npc, MoveModes.FLY);     // 再换成飞行的移动方式
 * NpcLook.skin(npc, "local:skins/knight");          // 外置皮肤：服务端 gdynworld/packs/local/assets/skins/knight.png，自动分发
 * NpcLook.skin(npc, "minecraft:entity/player/wide/alex");   // 内置：原版或任何模组、资源包里的贴图
 * NpcLook.cape(npc, "local:capes/red");             // 外置披风：gdynworld/packs/local/assets/capes/red.png（原版披风贴图格式 64×32）
 * NpcLook.model(npc, "local:models/golem");         // 外置模型：gdynworld/packs/local/assets/models/golem.geo.json（+ golem.png）
 * NpcLook.reset(npc);                    // 回到人形
 * }</pre>
 * 模型 ID 怎么画由客户端决定，依次：客户端脚本 {@code ClientModels.register(id, 适配器)} 登记的；几何体模型
 * （外置 {@code local:models/x}，或资源包里的 {@code assets/命名空间/lordera_models/x.geo.json}）；实体类型 ID（原版和任何模组的实体，
 * 借那个实体的渲染器）；都不是就画默认人形。外置文件还没下载好时先画人形。
 */
public final class NpcLook {
    private NpcLook() {}

    /** 换外观模型（空串 = 默认人形）。 */
    public static void model(GdynNpc npc, String id) {
        npc.setModelId(id);
    }

    public static String model(GdynNpc npc) {
        return npc.modelId();
    }

    /** 换皮肤（空串 = 默认）。人形和没带贴图的几何体模型用它。细手臂（Alex）皮肤会自己认出来，画成细手臂。 */
    public static void skin(GdynNpc npc, String id) {
        npc.setSkinId(id);
    }

    public static String skin(GdynNpc npc) {
        return npc.skinId();
    }

    /** 换披风（空串 = 没有）。和原版玩家的披风一样画在人形背后（几何体模型、借原版实体的模型不画），胸前穿鞘翅时不画。 */
    public static void cape(GdynNpc npc, String id) {
        npc.setCapeId(id);
    }

    public static String cape(GdynNpc npc) {
        return npc.capeId();
    }

    /** 换碰撞箱（宽、高，格）。 */
    public static void size(GdynNpc npc, float width, float height) {
        npc.setSize(width, height);
    }

    /**
     * 整体缩放（原版 {@code minecraft:generic.scale} 属性的基础值，0.0625～16）：模型、碰撞箱、视线高度、走路步幅一起变，跟着存档、自动同步。
     * Boss 狂暴变大、迷你小弟一行搞定。
     */
    public static void scale(GdynNpc npc, double scale) {
        var a = npc.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
        if (a != null) {
            a.setBaseValue(Math.clamp(scale, 0.0625, 16));
        }
    }

    /** 临时缩放：按来源叠一个倍数（原版属性修饰，乘到最后），同来源再调就替换；{@link #unscale} 撤掉。 */
    public static void scale(GdynNpc npc, String source, double factor) {
        var a = npc.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
        if (a != null) {
            ResourceLocation id = ResourceLocation.parse(source);
            a.removeModifier(id);
            a.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(id, factor - 1,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    public static void unscale(GdynNpc npc, String source) {
        var a = npc.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
        if (a != null) {
            a.removeModifier(ResourceLocation.parse(source));
        }
    }

    /** 现在的有效缩放。 */
    public static double scale(GdynNpc npc) {
        return npc.getScale();
    }

    /** 模型、皮肤、披风和碰撞箱都回到默认人形（移动方式另外用 {@link MoveModes} 换回）。 */
    public static void reset(GdynNpc npc) {
        npc.setModelId("");
        npc.setSkinId("");
        npc.setCapeId("");
        npc.setSize(0, 0);
    }
}
