package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ModelFx;
import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端：模型效果（{@link ModelFx}）。记着每个实体身上正在生效的效果，画 NPC 时多画一层（叠加、描边）或者换掉皮肤（替换）。
 * <ul>
 *   <li>每个效果的进度和参数写进顶点的 UV1（原版受击叠色那一项），颜色写进顶点颜色，所以同一种效果的所有 NPC 走同一个
 *       {@link RenderType}，在 {@link com.gaodynasty.gdynworld.internal.client.fx.EntityBatch} 里一次提交。</li>
 *   <li>远处（渲染降档的）NPC 不画叠加层和描边；替换类（溶解、幽灵）照常，免得远处的「已经消失」的又冒出来。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ModelFxClient {
    private record Active(ModelFx.Effect fx, long start) {}

    private static final Map<Integer, List<Active>> BY_ENTITY = new HashMap<>();
    private record TypeKey(ResourceLocation shader, ResourceLocation texture, ModelFx.Mode mode) {}
    private static final Map<TypeKey, RenderType> TYPES = new HashMap<>();

    /** 描边：只画背面（模型放大一点，露出一圈）。 */
    private static final RenderStateShard.LayeringStateShard FRONT_CULL = new RenderStateShard.LayeringStateShard("lordera_front_cull",
            () -> GL11.glCullFace(GL11.GL_FRONT), () -> GL11.glCullFace(GL11.GL_BACK));

    private ModelFxClient() {}

    public static void receive(int entity, ModelFx.Effect fx, boolean remove) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        List<Active> list = BY_ENTITY.computeIfAbsent(entity, k -> new ArrayList<>());
        list.removeIf(a -> a.fx().handle() == fx.handle());
        if (!remove) {
            list.add(new Active(fx, mc.level.getGameTime()));
        }
        if (list.isEmpty()) {
            BY_ENTITY.remove(entity);
        }
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || BY_ENTITY.isEmpty()) {
            return;
        }
        long now = mc.level.getGameTime();
        BY_ENTITY.entrySet().removeIf(e -> {
            e.getValue().removeIf(a -> a.fx().ticks() > 0 && now - a.start() >= a.fx().ticks());
            return e.getValue().isEmpty() || mc.level.getEntity(e.getKey()) == null;
        });
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        BY_ENTITY.clear();
    }

    /** 这个实体有没有能画出来的替换类效果（有的话不画原来的皮肤；盔甲、手持物品看 {@link #hidesGear}）。 */
    static boolean replaced(GdynNpc npc) {
        if (!com.gaodynasty.gdynworld.internal.client.RenderMode.custom()) {
            return false;   // 不用自己的渲染：照原版画皮肤
        }
        List<Active> list = BY_ENTITY.get(npc.getId());
        if (list == null) {
            return false;
        }
        for (Active a : list) {
            if (a.fx().mode() == ModelFx.Mode.REPLACE && ShaderFx.modelShader(a.fx().shader()) != null) {
                return true;
            }
        }
        return false;
    }

    /** 有没有要求隐藏装备的效果（死亡溶解这种）。和替换皮肤分开。 */
    static boolean hidesGear(GdynNpc npc) {
        if (!com.gaodynasty.gdynworld.internal.client.RenderMode.custom()) {
            return false;
        }
        List<Active> list = BY_ENTITY.get(npc.getId());
        if (list == null) {
            return false;
        }
        for (Active a : list) {
            if (a.fx().hideGear()) {
                return true;
            }
        }
        return false;
    }

    private static RenderType type(ModelFx.Effect fx, ResourceLocation texture) {
        return TYPES.computeIfAbsent(new TypeKey(fx.shader(), texture, fx.mode()), k -> {
            ResourceLocation shader = k.shader();
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(() -> ShaderFx.modelShader(shader)))
                    .setTextureState(new RenderStateShard.TextureStateShard(k.texture(), false, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(k.mode() == ModelFx.Mode.OUTLINE ? RenderStateShard.CULL : RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .setLayeringState(k.mode() == ModelFx.Mode.OUTLINE ? FRONT_CULL : RenderStateShard.NO_LAYERING)
                    .setWriteMaskState(k.mode() == ModelFx.Mode.REPLACE ? RenderStateShard.COLOR_DEPTH_WRITE : RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false);
            return RenderType.create("lordera_model_fx", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, true,
                    k.mode() != ModelFx.Mode.REPLACE, state);
        });
    }

    /** 画模型效果的那一层（加在 NPC 渲染器的最前面；拿到的姿势就是模型摆好的姿势）。 */
    static final class Layer extends RenderLayer<GdynNpc, NpcModel> {
        private final java.util.function.Function<GdynNpc, ResourceLocation> texture;

        Layer(RenderLayerParent<GdynNpc, NpcModel> parent, java.util.function.Function<GdynNpc, ResourceLocation> texture) {
            super(parent);
            this.texture = texture;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, GdynNpc npc, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            List<Active> list = BY_ENTITY.get(npc.getId());
            if (list == null || list.isEmpty() || NpcRenderer.ghostPass || !com.gaodynasty.gdynworld.internal.client.RenderMode.custom()) {
                return;   // 关了或开着光影：不画模型效果（光影认不出这些着色器）
            }
            Minecraft mc = Minecraft.getInstance();
            double now = (mc.level != null ? mc.level.getGameTime() : 0) + partialTick;
            for (Active a : list) {
                ModelFx.Effect fx = a.fx();
                if (fx.mode() != ModelFx.Mode.REPLACE && npc.renderLod >= 1) {
                    continue;   // 远处不画叠加层和描边
                }
                if (ShaderFx.modelShader(fx.shader()) == null) {
                    continue;
                }
                double progress = fx.ticks() > 0 ? Math.min(1.0, (now - a.start()) / fx.ticks()) : 0.0;
                int overlay = OverlayTexture.pack((int) Math.round(progress * 1000), (int) Math.round(Math.max(0, fx.param()) * 1000));
                var consumer = buffers.getBuffer(type(fx, texture.apply(npc)));
                if (fx.mode() == ModelFx.Mode.OUTLINE) {
                    pose.pushPose();
                    pose.scale(1.07F, 1.04F, 1.07F);
                    getParentModel().renderToBuffer(pose, consumer, light, overlay, fx.color());
                    pose.popPose();
                } else {
                    getParentModel().renderToBuffer(pose, consumer, light, overlay, fx.color());
                }
            }
        }
    }
}
