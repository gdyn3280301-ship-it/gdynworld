package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * NPC 外观模型的适配器（客户端）。服务端 {@code NpcLook.model(npc, id)} 只同步一个 ID，这里决定这个 ID 怎么画：
 * <ol>
 *   <li>客户端脚本 {@link #register} 登记了这个 ID：交给它画（自己的模型、贴图、动画）；</li>
 *   <li>几何体模型：外置 {@code local:models/x}（服务端分发），或资源包 / 模组里的 {@code assets/命名空间/lordera_models/x.geo.json}；
 *       贴图用模型同名的 {@code .png}，没有就用 NPC 的皮肤。外置的还没下载好先画人形；</li>
 *   <li>没登记、而 ID 是原版实体类型（比如 {@code minecraft:bat}）：借一个只在客户端的同类实体当替身，
 *       每刻抄 NPC 的位置、朝向、走路摆动、受伤闪红，用原版那个实体的渲染器画（模型、贴图、动画全是原版的）；</li>
 *   <li>都不是：画默认人形。</li>
 * </ol>
 * 名牌、阵营标记、选中框这些照常由核心画（按 NPC 实际的碰撞箱）。
 */
public final class ClientModels {
    /** 画一个 NPC（姿势栈已经移到 NPC 脚下，和原版实体渲染器一样）。 */
    @FunctionalInterface
    public interface Adapter {
        void render(GdynNpc npc, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light);
    }

    private static final Map<String, Adapter> ADAPTERS = new ConcurrentHashMap<>();
    /** 原版实体替身：一个 NPC 一个，模型 ID 变了换一个。 */
    private static final Map<GdynNpc, Entity> PROXIES = new WeakHashMap<>();

    private ClientModels() {}

    /** 在调用方当前模型坐标系绘制几何体。资源下载期间返回 false。 */
    public static boolean draw(com.gaodynasty.gdynworld.api.script.ScriptModel def, PoseStack pose,
                               MultiBufferSource buffers, int light) {
        return draw(def,pose,buffers,light,0);
    }

    /** Squared camera distance in blocks, for automatic GLB detail selection. */
    public static boolean draw(com.gaodynasty.gdynworld.api.script.ScriptModel def, PoseStack pose,
                               MultiBufferSource buffers, int light,double distanceSquared) {
        return drawAttached(def,pose,buffers,light,distanceSquared,null,null);
    }

    static boolean drawAttached(com.gaodynasty.gdynworld.api.script.ScriptModel def, PoseStack pose,
                                MultiBufferSource buffers,int light,double distanceSquared,
                                net.minecraft.world.entity.LivingEntity entity,net.minecraft.client.model.HumanoidModel<?> model) {
        return drawAttached(def,pose,buffers,light,distanceSquared,entity,model,null);
    }

    static boolean drawAttached(com.gaodynasty.gdynworld.api.script.ScriptModel def, PoseStack pose,
                                MultiBufferSource buffers,int light,double distanceSquared,
                                net.minecraft.world.entity.LivingEntity entity,net.minecraft.client.model.HumanoidModel<?> model,net.minecraft.client.renderer.RenderType damage) {
        return drawAttached(def,pose,buffers,light,distanceSquared,entity,model,damage,null);
    }

    static boolean drawAttached(com.gaodynasty.gdynworld.api.script.ScriptModel def, PoseStack pose,
                                MultiBufferSource buffers,int light,double distanceSquared,
                                net.minecraft.world.entity.LivingEntity entity,net.minecraft.client.model.HumanoidModel<?> model,net.minecraft.client.renderer.RenderType damage,com.gaodynasty.gdynworld.api.script.client.WorldDraw.GlbInstance instance) {
        pose.pushPose();
        try {
            var p = def.offset();
            var r = def.rotation();
            pose.translate(p.x / 16, p.y / 16, p.z / 16);
            pose.mulPose(new org.joml.Quaternionf().rotationZYX((float)Math.toRadians(r.z),
                    (float)Math.toRadians(r.y), (float)Math.toRadians(r.x)));
            float scale = (float)def.scale();
            pose.scale(scale, scale, scale);
            if (def.geometry().endsWith(".glb"))
                return com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.drawGlb(def,pose,buffers,light,distanceSquared,entity,model,damage,instance);
            var geo=com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.model(def.geometry());
            if (geo==null) return false;
            String texture=def.texture().isEmpty() ? geo.texture() : def.texture();
            if (texture==null) return false;
            var tex=com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.texture(texture);
            if (tex==null) return false;
            geo.renderAtOrigin(pose, buffers, light, tex);
            return true;
        } finally { pose.popPose(); }
    }

    /** 登记一个模型 ID 的画法（同 ID 覆盖，客户端脚本重载时重新登记）。 */
    public static void register(String id, Adapter adapter) {
        ADAPTERS.put(id, adapter);
    }

    public static void unregister(String id) {
        ADAPTERS.remove(id);
    }

    /** 核心渲染器调：画了返回 true（false = 照常画人形）。 */
    public static boolean render(GdynNpc npc, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        String id = npc.modelId();
        if (id.isEmpty()) {
            return false;
        }
        Adapter a = ADAPTERS.get(id);
        if (a != null) {
            a.render(npc, yaw, partialTick, pose, buffers, light);
            return true;
        }
        var geo = com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.model(id);
        if (geo != null) {
            ResourceLocation tex = geo.texture() != null ? com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.texture(geo.texture()) : null;
            geo.render(npc, partialTick, pose, buffers, light,
                    tex != null ? tex : com.gaodynasty.gdynworld.internal.client.npc.NpcRenderer.skin(npc));
            return true;
        }
        ResourceLocation parsed = ResourceLocation.tryParse(id);
        if (parsed != null && com.gaodynasty.gdynworld.internal.asset.AssetSync.external(parsed.getNamespace())) {
            return false;   // 外置模型还在下载：先画人形
        }
        Entity proxy = proxy(npc, id);
        if (proxy == null) {
            return false;
        }
        copy(npc, proxy);
        Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(proxy).render(proxy, yaw, partialTick, pose, buffers, light);
        return true;
    }

    @Nullable
    private static Entity proxy(GdynNpc npc, String id) {
        Entity p = PROXIES.get(npc);
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return null;
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        if (type == null) {
            return null;
        }
        if (p == null || p.getType() != type || p.level() != npc.level()) {
            p = type.create(npc.level());
            if (p == null) {
                return null;
            }
            PROXIES.put(npc, p);
        }
        return p;
    }

    /** 替身抄 NPC 的状态（只在客户端，不进世界）。走路摆动每刻推进一次。 */
    private static void copy(GdynNpc npc, Entity p) {
        p.setPos(npc.getX(), npc.getY(), npc.getZ());
        p.xo = npc.xo;
        p.yo = npc.yo;
        p.zo = npc.zo;
        p.xOld = npc.xOld;
        p.yOld = npc.yOld;
        p.zOld = npc.zOld;
        p.setYRot(npc.getYRot());
        p.yRotO = npc.yRotO;
        p.setXRot(npc.getXRot());
        p.xRotO = npc.xRotO;
        p.setOnGround(npc.onGround());
        p.setInvisible(npc.isInvisible());
        if (p instanceof LivingEntity l) {
            l.yBodyRot = npc.yBodyRot;
            l.yBodyRotO = npc.yBodyRotO;
            l.yHeadRot = npc.yHeadRot;
            l.yHeadRotO = npc.yHeadRotO;
            l.hurtTime = npc.hurtTime;
            l.deathTime = npc.deathTime;
            if (l.tickCount != npc.tickCount) {
                l.walkAnimation.update(npc.walkAnimation.speed(), 1.0F);
            }
        }
        p.tickCount = npc.tickCount;
    }
}
