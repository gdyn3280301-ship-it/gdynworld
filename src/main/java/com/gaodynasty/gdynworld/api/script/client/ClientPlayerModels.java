package com.gaodynasty.gdynworld.api.script.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.gaodynasty.gdynworld.internal.client.asset.GlbControllers;
import com.gaodynasty.gdynworld.internal.client.asset.GlbModelLinks;

/** 在 ClientScript.init 中注册。模型随玩家脚本独立启停，客户端重载时自动清除旧画法。 */
public final class ClientPlayerModels {
    private ClientPlayerModels() {}
    private static final Map<String, Renderer> renderers = new HashMap<>();
    private static final Map<UUID, String[]> players = new HashMap<>();

    @FunctionalInterface
    public interface Renderer { void draw(Frame frame); }

    /** 已处于玩家模型空间。part 内的原点为对应骨骼枢轴，1 格 = 16 模型像素。 */
    public record Frame(AbstractClientPlayer player, PlayerModel<AbstractClientPlayer> model,
                        PoseStack pose, MultiBufferSource buffers, int light, float partialTick) {
        public void part(ModelPart bone, Runnable draw) {
            if (!bone.visible) return;
            pose.pushPose();
            try {
                bone.translateAndRotate(pose);
                draw.run();
            } finally { pose.popPose(); }
        }
    }

    public static void register(String id, Renderer renderer) {
        if (id.length() > 192 || !id.contains(":") || ResourceLocation.tryParse(id) == null)
            throw new IllegalArgumentException(id);
        renderers.put(OWNERS.tag(id), java.util.Objects.requireNonNull(renderer));
    }

    public static void clearRenderers() {
        renderers.clear();
        OWNERS.clear();
        GlbControllers.clear();
        GlbEquipment.clear();
        GlbArmPose.clear();
    }
    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        OWNERS.purge(stale, renderers::remove);
        GlbControllers.purge(stale);
        GlbEquipment.purge(stale);
        GlbArmPose.purge(stale);
    }
    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static final Map<UUID, java.util.List<ScriptModel>> geometry = new HashMap<>();
    public static void clearPlayers() {
        players.clear();
        geometry.clear();
        GlbControllers.clearPlayers();
        com.gaodynasty.gdynworld.internal.client.asset.GlbNodes.end();
    }
    public static boolean attached(LivingEntity entity,String id) {
        var parts=geometry.get(entity.getUUID());
        if(parts!=null) for(var part:parts) if(part.id().equals(id)) return true;
        return false;
    }

    public static void drawParts(LivingEntity entity, HumanoidModel<?> model, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        var parts = geometry.get(entity.getUUID());
        if (parts == null || entity.isInvisible() || entity.isSpectator()) return;
        var camera=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera();
        double distanceSquared=entity.distanceToSqr(camera.getPosition());
        long pass=GlbModelLinks.begin();
        boolean deferred=false;
        for(int stage=0;stage==0 || (stage==1 && deferred);stage++) for (var part : parts) {
            var link=pass==0?null:GlbModelLinks.get(part.id());
            if(stage==0 && link!=null) { deferred=true; continue; }
            if(stage==1 && link==null) continue;
            var bone = switch (part.bone()) {
                case HEAD -> model.head;
                case BODY -> model.body;
                case LEFT_ARM, LEFT_HAND -> model.leftArm;
                case RIGHT_ARM, RIGHT_HAND -> model.rightArm;
                case LEFT_LEG -> model.leftLeg;
                case RIGHT_LEG -> model.rightLeg;
            };
            if (!bone.visible && link==null) continue;
            pose.pushPose();
            try {
                boolean right=part.bone()==ScriptModel.Bone.RIGHT_HAND;
                boolean linked=link!=null && link.apply(pose,pass);
                if(!linked && !bone.visible) continue;
                if (!linked && (right || part.bone()==ScriptModel.Bone.LEFT_HAND)) {
                    model.translateToHand(right?net.minecraft.world.entity.HumanoidArm.RIGHT:
                            net.minecraft.world.entity.HumanoidArm.LEFT,pose);
                    grip(pose,right);
                    GlbControllers.wrist(part.id(),entity,model,pose);
                } else if(!linked && !(part.bone()==ScriptModel.Bone.BODY && GlbEquipment.atRoot(part.id()))) {
                    bone.translateAndRotate(pose);
                }
                if(ClientModels.drawAttached(part, pose, buffers, light,distanceSquared,entity,model)
                        && !(buffers instanceof com.gaodynasty.gdynworld.internal.client.asset.SecondaryBuffers))
                    GlbEquipment.drawn(entity,part.id());
            } finally { pose.popPose(); }
        }
    }
    /** Same grip position as ItemInHandLayer. GLB's root already flips Y and Z. */
    static void grip(PoseStack pose,boolean right) {
        pose.translate((right?-1:1)/16f,10f/16,-2f/16);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90));
    }
    public static void receive(CompoundTag tag) {
        if (!tag.hasUUID("player")) return;
        var uuid = tag.getUUID("player");
        var list = tag.getList("geometry", 10);
        var previous=geometry.get(uuid);
        if (list.isEmpty()) geometry.remove(uuid);
        else {
            var parts = new java.util.ArrayList<ScriptModel>();
            for (int i = 0; i < list.size(); i++) parts.add(ScriptModel.load(list.getCompound(i)));
            geometry.put(uuid, parts);
        }
        if(previous!=null) GlbControllers.detach(uuid,previous,geometry.getOrDefault(uuid,java.util.List.of()));
        var ids = tag.getString("models");
        if (ids.isEmpty()) players.remove(uuid);
        else players.put(uuid, ids.split(","));
    }

    public static void render(AbstractClientPlayer player, PlayerModel<AbstractClientPlayer> model,
                              PoseStack pose, MultiBufferSource buffers, int light, float partialTick) {
        var ids = players.get(player.getUUID());
        if (ids == null || player.isInvisible() || player.isSpectator()) return;
        var frame = new Frame(player, model, pose, buffers, light, partialTick);
        for (var id : ids) {
            var renderer = renderers.get(id);
            if (renderer == null) continue;
            pose.pushPose();
            try { renderer.draw(frame); }
            catch (Throwable ex) {
                renderers.remove(id);
                com.mojang.logging.LogUtils.getLogger().error("Player model {} disabled", id, ex);
            } finally { pose.popPose(); }
        }
    }
}
