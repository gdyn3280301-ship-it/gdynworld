package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * 原版玩家模型的 NPC。手持物品、头饰、鞘翅来自 {@link HumanoidMobRenderer}，盔甲来自原版盔甲层。
 * <p>
 * 渲染 LOD（按离镜头的距离和看上去的大小，切换带约 10% 的滞回，避免在边界上来回闪）：
 * <ul>
 *   <li>0：全细节；</li>
 *   <li>1：不画影子、只套底层动作（不采样状态默认和动作动画）；盔甲、手持物品照画；</li>
 *   <li>2：控制模式里模型都不画（阵营圆点、选中提示、点选照常）；平常视角不画装备层。</li>
 * </ul>
 * 另外：最近的 {@link NpcBatch#NEAR_BUDGET} 个才可能是 0 档（人再多也只有这么多画全细节）；所有 NPC 的绘制合批（{@link NpcBatch}）。
 * 档位边界在客户端设置里（{@code lod.medium} / {@code lod.far}），已经被视锥裁掉的实体原版本来就不会走到这里。
 */
public class NpcRenderer extends HumanoidMobRenderer<GdynNpc, NpcModel> {
    private static final float SHADOW = 0.5F;
    private static final float HYSTERESIS = 0.1F;

    public NpcRenderer(EntityRendererProvider.Context context) {
        super(context, new NpcModel(context.bakeLayer(ModelLayers.PLAYER)), SHADOW);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        // 所有装备层包一层：LOD 1 以上不画
        List<RenderLayer<GdynNpc, NpcModel>> all = new ArrayList<>(layers);
        layers.clear();
        for (RenderLayer<GdynNpc, NpcModel> layer : all) {
            layers.add(new LodLayer(this, layer));
        }
        layers.add(new ModelFxClient.Layer(this, this::getTextureLocation));   // 模型效果（冻结、闪白、溶解、描边……）
    }

    /** 有替换类模型效果（溶解、幽灵）时不画原来的皮肤，由模型效果那一层画。 */
    @Override
    @org.jetbrains.annotations.Nullable
    protected net.minecraft.client.renderer.RenderType getRenderType(GdynNpc npc, boolean bodyVisible, boolean translucent, boolean glowing) {
        if (ModelFxClient.replaced(npc)) {
            return null;
        }
        return super.getRenderType(npc, bodyVisible, translucent, glowing);
    }

    @Override
    public ResourceLocation getTextureLocation(GdynNpc entity) {
        return DefaultPlayerSkin.getDefaultTexture();
    }

    @Override
    public void render(GdynNpc npc, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        int lod = lodOf(npc);
        if (lod >= 2 && com.gaodynasty.gdynworld.internal.client.control.ControlCamera.isActive()) {
            return;   // 太远：只留 RTS 标记
        }
        shadowRadius = lod == 0 ? SHADOW : 0.0F;
        super.render(npc, yaw, partialTick, pose, NpcBatch.route(buffers), light);   // 合批：同一种贴图整帧只提交一次
    }

    /** 这一帧的档位（带滞回，记在实体上，模型也读它决定要不要采样脚本动画）。 */
    private static int lodOf(GdynNpc npc) {
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        // 看上去的大小：高度 / 距离，按 1.8 格高的人折算成「等效距离」
        double d = Math.sqrt(npc.distanceToSqr(cam)) * 1.8 / Math.max(0.5, npc.getBbHeight());
        int now = npc.renderLod;
        // 近处细节名额：最近的那些才画全细节（离镜头的真实距离超过第 64 近的就降一档）
        double medium = Math.min(GdynClientConfig.lodMedium(), NpcBatch.nearLimit() * 1.8 / Math.max(0.5, npc.getBbHeight()) + 0.01), far = GdynClientConfig.lodFar();
        int next;
        if (d > far * (now >= 2 ? 1 - HYSTERESIS : 1 + HYSTERESIS)) {
            next = 2;
        } else if (d > medium * (now >= 1 ? 1 - HYSTERESIS : 1 + HYSTERESIS)) {
            next = 1;
        } else {
            next = 0;
        }
        npc.renderLod = next;
        return next;
    }

    /** 装备层的 LOD 外壳：远档（2）才不画。 */
    private static final class LodLayer extends RenderLayer<GdynNpc, NpcModel> {
        private final RenderLayer<GdynNpc, NpcModel> inner;

        LodLayer(RenderLayerParent<GdynNpc, NpcModel> parent, RenderLayer<GdynNpc, NpcModel> inner) {
            super(parent);
            this.inner = inner;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, GdynNpc npc, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (npc.renderLod < 2 && !ModelFxClient.replaced(npc)) {   // 盔甲、手持物品一直画到远档；溶解、幽灵这类替换皮肤的效果期间不画
                inner.render(pose, buffers, light, npc, limbSwing, limbSwingAmount, partialTick, ageInTicks, netHeadYaw, headPitch);
            }
        }
    }
}
