package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.PoseStack;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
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
 * 另外：最近的 {@link NpcDetail#NEAR_BUDGET} 个才可能是 0 档（人再多也只有这么多画全细节）；所有 NPC 的绘制合批（{@link NpcDetail}）。
 * 档位边界在客户端设置里（{@code lod.medium} / {@code lod.far}），已经被视锥裁掉的实体原版本来就不会走到这里。
 */
public class NpcRenderer extends HumanoidMobRenderer<GdynNpc, NpcModel> {
    private static final float SHADOW = 0.5F;
    private static final float HYSTERESIS = 0.1F;

    private final NpcModel wide, slim;
    private GdynNpc rendering;
    private ResourceLocation resolvedSkin;

    public NpcRenderer(EntityRendererProvider.Context context) {
        super(context, new NpcModel(context.bakeLayer(ModelLayers.PLAYER), false), SHADOW);
        wide = model;
        slim = new NpcModel(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        SkinShape.clear();   // 资源重载时渲染器会重建
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        addLayer(new NpcCapeLayer(this));
        // 所有装备层包一层：LOD 1 以上不画
        List<RenderLayer<GdynNpc, NpcModel>> all = new ArrayList<>(layers);
        layers.clear();
        for (RenderLayer<GdynNpc, NpcModel> layer : all) {
            layers.add(new LodLayer(this, layer));
        }
        layers.add(new ModelFxClient.Layer(this, this::getTextureLocation));   // 模型效果（冻结、闪白、溶解、描边……）
        layers.add(new BonesLayer(this));   // 客户端脚本要的骨骼点（ClientBones）
    }

    /** 实体渲染开始时的姿势（骨骼点换回世界坐标用）。 */
    private static final org.joml.Matrix4f BASE = new org.joml.Matrix4f();

    /** 残影这一遍：皮肤半透明，装备、模型效果不画。 */
    public static boolean ghostPass;

    private static final class BonesLayer extends RenderLayer<GdynNpc, NpcModel> {
        BonesLayer(net.minecraft.client.renderer.entity.RenderLayerParent<GdynNpc, NpcModel> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, GdynNpc npc, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!ghostPass) com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels.drawParts(npc, getParentModel(), pose, buffers, light);
            if (!ghostPass && com.gaodynasty.gdynworld.api.script.client.ClientBones.wanted(npc)) {
                com.gaodynasty.gdynworld.api.script.client.ClientBones.capture(npc, BASE, pose.last().pose(), getParentModel(),
                        npc.getPosition(partialTick));
            }
        }
    }

    /** 有替换类模型效果（溶解、幽灵）时不画原来的皮肤，由模型效果那一层画。 */
    @Override
    @org.jetbrains.annotations.Nullable
    protected net.minecraft.client.renderer.RenderType getRenderType(GdynNpc npc, boolean bodyVisible, boolean translucent, boolean glowing) {
        if (ghostPass) {
            return net.minecraft.client.renderer.RenderType.entityTranslucent(getTextureLocation(npc));
        }
        if (ModelFxClient.replaced(npc)) {
            return null;
        }
        if (bodyVisible && !translucent) {
            // 皮肤用镂空（原版僵尸、骷髅这些人形怪的做法），不用玩家模型默认的半透明：半透明要按面排序，
            // 合批以后袖子外层和手臂贴得很近的面排错就会透出后面（近看侧后方像空心），镂空不靠顺序
            return net.minecraft.client.renderer.RenderType.entityCutoutNoCull(getTextureLocation(npc));
        }
        return super.getRenderType(npc, bodyVisible, translucent, glowing);
    }

    @Override
    public ResourceLocation getTextureLocation(GdynNpc entity) {
        return entity == rendering ? resolvedSkin : skin(entity);
    }

    /** NPC 的皮肤：设了就按 ID 取（内置直接读，外置下载好以后才有），没设或还没好用默认。 */
    public static ResourceLocation skin(GdynNpc npc) {
        String id = npc.skinId();
        ResourceLocation tex = id.isEmpty() ? null : com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.texture(id);
        return tex != null ? tex : DefaultPlayerSkin.getDefaultTexture();
    }

    @Override
    public void render(GdynNpc npc, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        int lod = lodOf(npc);
        if (lod >= 2 && com.gaodynasty.gdynworld.internal.client.control.ControlCamera.isActive()) {
            return;   // 太远：只留 RTS 标记
        }
        shadowRadius = lod == 0 ? SHADOW : 0.0F;
        if (com.gaodynasty.gdynworld.api.script.client.ClientModels.render(npc, yaw, partialTick, pose, buffers, light)) {
            return;   // 换了外观模型：交给模型适配器（脚本登记的，或者原版实体的渲染器）
        }
        // Resolve once for skin shape, material and effect layers. Do not cache
        // across frames: downloaded textures and script bindings can change.
        var previous = rendering;
        var texture = resolvedSkin;
        var previousModel = model;
        resolvedSkin = skin(npc);
        rendering = npc;
        try {
            model = SkinShape.slim(resolvedSkin) ? slim : wide;
            var selected = model;
            var oldSkin = selected.instanceSkin;
            int oldLod = selected.instanceLod;
            selected.instanceSkin = ghostPass || Minecraft.getInstance().shouldEntityAppearGlowing(npc)
                    || !com.gaodynasty.gdynworld.internal.client.fx.EntityBatch.world(buffers) ? null : resolvedSkin;
            // Default vanilla culling can precede lodFar. Allow proxies from the
            // medium distance, but never just because the 64 detailed slots ran out.
            int medium = RenderProfile.lodDistance(GdynClientConfig.lodMedium());
            double cutoff = medium * Math.max(0.5, npc.getBbHeight()) / 1.8;
            selected.instanceLod = lod == 1 && npc.distanceToSqr(Minecraft.getInstance().gameRenderer
                    .getMainCamera().getPosition()) < cutoff * cutoff ? 0 : lod;
            try {
                drawNpc(npc, yaw, partialTick, pose, buffers, light, lod);
            } finally {
                selected.instanceSkin = oldSkin;
                selected.instanceLod = oldLod;
            }
        } finally {
            rendering = previous;
            resolvedSkin = texture;
            if (previous != null) model = previousModel;
        }
    }

    private void drawNpc(GdynNpc npc, float yaw, float partialTick, PoseStack pose,
                         MultiBufferSource buffers, int light, int lod) {
        BASE.set(pose.last().pose());
        if (lod < 2 || !GdynClientConfig.fastNpcModels()) {
            super.render(npc, yaw, partialTick, pose, buffers, light);
            return;
        }
        var m = model;
        boolean coat = m.jacket.skipDraw, left = m.leftSleeve.skipDraw, right = m.rightSleeve.skipDraw;
        boolean legL = m.leftPants.skipDraw, legR = m.rightPants.skipDraw, hat = m.hat.skipDraw;
        m.jacket.skipDraw = m.leftSleeve.skipDraw = m.rightSleeve.skipDraw = true;
        m.leftPants.skipDraw = m.rightPants.skipDraw = m.hat.skipDraw = true;
        try {
            super.render(npc, yaw, partialTick, pose, buffers, light);
        } finally {
            m.jacket.skipDraw = coat; m.leftSleeve.skipDraw = left; m.rightSleeve.skipDraw = right;
            m.leftPants.skipDraw = legL; m.rightPants.skipDraw = legR; m.hat.skipDraw = hat;
        }
    }

    /** 这一帧的档位（带滞回，记在实体上，模型也读它决定要不要采样脚本动画）。 */
    private static int lodOf(GdynNpc npc) {
        if (com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active()) return 0;   // 镜片里放大了看
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        // 看上去的大小：高度 / 距离，按 1.8 格高的人折算成「等效距离」
        double scale = 1.8 / Math.max(0.5, npc.getBbHeight());
        double distanceSquared = npc.distanceToSqr(cam) * scale * scale;
        int now = npc.renderLod;
        // 近处细节名额：最近的那些才画全细节（离镜头的真实距离超过第 64 近的就降一档）
        double medium = Math.min(RenderProfile.lodDistance(GdynClientConfig.lodMedium()),
                NpcDetail.nearLimit() * scale + 0.01);
        double far = RenderProfile.lodDistance(GdynClientConfig.lodFar());
        far *= now >= 2 ? 1 - HYSTERESIS : 1 + HYSTERESIS;
        medium *= now >= 1 ? 1 - HYSTERESIS : 1 + HYSTERESIS;
        int next;
        if (distanceSquared > far * far) {
            next = 2;
        } else if (distanceSquared > medium * medium) {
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
            if (npc.renderLod < 2 && !ghostPass && !ModelFxClient.hidesGear(npc)) {   // 盔甲、手持物品一直画到远档；替换皮肤照画，只有要求隐藏装备的（死亡溶解）期间不画
                inner.render(pose, buffers, light, npc, limbSwing, limbSwingAmount, partialTick, ageInTicks, netHeadYaw, headPitch);
            }
        }
    }
}
