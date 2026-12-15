package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Blockbench 导出的 Bedrock 几何体（{@code .geo.json}，盒子 UV）转成原版的 {@code ModelPart}，按原版实体渲染的坐标系画。
 * 骨骼名是 {@code head}、{@code body}、{@code left_arm / leftArm}、{@code right_arm}、{@code left_leg}、{@code right_leg}（不分大小写、
 * 下划线可省）的，按原版人形的方式跟着看向、走路摆动；别的骨骼保持建模时的姿势。
 * <p>
 * 多体节 NPC（{@code NpcBody}）：顶层骨骼叫 {@code segment_0}、{@code segment_1}…… 的画在对应那一节；只有一个 {@code segment} 骨骼时每节画一遍。
 * 这些骨骼建在原点（那一节的脚下中心），跟着那一节的位置、朝向和俯仰。
 */
public final class GeoModel {
    private static final Logger LOGGER = LogUtils.getLogger();

    private final ModelPart root;
    private final Map<String, ModelPart> bones;
    /** 模型自己的贴图 ID（{@link ClientAssets#texture} 解析）；null = 用 NPC 的皮肤。 */
    @Nullable
    private final String texture;

    private GeoModel(ModelPart root, Map<String, ModelPart> bones, @Nullable String texture) {
        this.root = root;
        this.bones = bones;
        this.texture = texture;
        bones.forEach((k, v) -> {
            if (k.startsWith("segment")) {
                v.visible = false;   // 体节骨骼只在画每一节时打开
            }
        });
    }

    @Nullable
    public String texture() {
        return texture;
    }

    /** 解析失败记日志、返回 null。 */
    @Nullable
    static GeoModel parse(String name, String json, @Nullable String texture) {
        try {
            JsonObject top = JsonParser.parseString(json).getAsJsonObject();
            JsonObject geo = top.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            JsonObject desc = geo.getAsJsonObject("description");
            int tw = desc.has("texture_width") ? desc.get("texture_width").getAsInt() : 64;
            int th = desc.has("texture_height") ? desc.get("texture_height").getAsInt() : 64;
            MeshDefinition mesh = new MeshDefinition();
            Map<String, JsonObject> byName = new LinkedHashMap<>();
            for (JsonElement b : geo.getAsJsonArray("bones")) {
                JsonObject o = b.getAsJsonObject();
                byName.put(o.get("name").getAsString(), o);
            }
            Map<String, PartDefinition> parts = new HashMap<>();
            for (String n : byName.keySet()) {
                add(n, byName, parts, mesh.getRoot());
            }
            ModelPart root = LayerDefinition.create(mesh, tw, th).bakeRoot();
            Map<String, ModelPart> bones = new HashMap<>();
            collect(root, byName, bones);
            return new GeoModel(root, bones, texture);
        } catch (RuntimeException e) {
            LOGGER.warn("Model {} is not a valid Bedrock .geo.json", name, e);
            return null;
        }
    }

    /** Bedrock（y 向上、x 和原版相反、原点在脚底）→ 原版模型空间（y 向下、脚底 y = 24）。 */
    private static float[] point(JsonArray a) {
        return new float[] {-a.get(0).getAsFloat(), 24 - a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    private static float[] pivot(@Nullable JsonObject bone) {
        return bone != null && bone.has("pivot") ? point(bone.getAsJsonArray("pivot")) : new float[] {0, 24, 0};
    }

    private static PartDefinition add(String name, Map<String, JsonObject> byName, Map<String, PartDefinition> parts, PartDefinition meshRoot) {
        PartDefinition done = parts.get(name);
        if (done != null) {
            return done;
        }
        JsonObject bone = byName.get(name);
        JsonObject parentBone = bone.has("parent") ? byName.get(bone.get("parent").getAsString()) : null;
        PartDefinition parent = parentBone != null ? add(parentBone.get("name").getAsString(), byName, parts, meshRoot) : meshRoot;
        float[] p = pivot(bone);
        float[] pp = parentBone != null ? pivot(parentBone) : new float[] {0, 0, 0};
        CubeListBuilder cubes = CubeListBuilder.create();
        if (bone.has("cubes")) {
            for (JsonElement c : bone.getAsJsonArray("cubes")) {
                JsonObject cube = c.getAsJsonObject();
                JsonArray origin = cube.getAsJsonArray("origin"), size = cube.getAsJsonArray("size");
                float sx = size.get(0).getAsFloat(), sy = size.get(1).getAsFloat(), sz = size.get(2).getAsFloat();
                float minX = -(origin.get(0).getAsFloat() + sx), minY = 24 - (origin.get(1).getAsFloat() + sy), minZ = origin.get(2).getAsFloat();
                int u = 0, v = 0;
                if (cube.has("uv") && cube.get("uv").isJsonArray()) {
                    u = cube.getAsJsonArray("uv").get(0).getAsInt();
                    v = cube.getAsJsonArray("uv").get(1).getAsInt();
                }
                float inflate = cube.has("inflate") ? cube.get("inflate").getAsFloat() : 0;
                boolean mirror = cube.has("mirror") && cube.get("mirror").getAsBoolean();
                cubes.texOffs(u, v).mirror(mirror).addBox(minX - p[0], minY - p[1], minZ - p[2], sx, sy, sz, new CubeDeformation(inflate));
            }
        }
        float rx = 0, ry = 0, rz = 0;
        if (bone.has("rotation")) {
            JsonArray r = bone.getAsJsonArray("rotation");
            rx = -r.get(0).getAsFloat() * Mth.DEG_TO_RAD;
            ry = -r.get(1).getAsFloat() * Mth.DEG_TO_RAD;
            rz = r.get(2).getAsFloat() * Mth.DEG_TO_RAD;
        }
        PartDefinition part = parent.addOrReplaceChild(key(name), cubes,
                PartPose.offsetAndRotation(p[0] - pp[0], p[1] - pp[1], p[2] - pp[2], rx, ry, rz));
        parts.put(name, part);
        return part;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static void collect(ModelPart root, Map<String, JsonObject> byName, Map<String, ModelPart> out) {
        for (String n : byName.keySet()) {
            ModelPart p = find(root, key(n));
            if (p != null) {
                out.put(key(n).replace("_", ""), p);
            }
        }
    }

    @Nullable
    private static ModelPart find(ModelPart part, String name) {
        if (part.hasChild(name)) {
            return part.getChild(name);
        }
        for (var e : part.getAllParts().toList()) {
            if (e != part && e.hasChild(name)) {
                return e.getChild(name);
            }
        }
        return null;
    }

    /** 画（姿势栈在 NPC 脚下，和原版实体渲染器一样）。 */
    public void render(GdynNpc npc, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, ResourceLocation tex) {
        var body = npc.body();
        ModelPart shared = bones.get("segment");
        renderMain(npc, partialTick, pose, buffers, light, tex);
        if (body == null) {
            return;
        }
        var vc = buffers.getBuffer(RenderType.entityCutoutNoCull(tex));
        int overlay = LivingEntityRenderer.getOverlayCoords(npc, 0);
        double ox = Mth.lerp(partialTick, npc.xo, npc.getX()), oy = Mth.lerp(partialTick, npc.yo, npc.getY()), oz = Mth.lerp(partialTick, npc.zo, npc.getZ());
        for (var part : body.parts()) {
            ModelPart seg = bones.get("segment" + part.index);
            if (seg == null) {
                seg = shared;
            }
            if (seg == null) {
                continue;
            }
            seg.visible = true;
            pose.pushPose();
            pose.translate(Mth.lerp(partialTick, part.xo, part.getX()) - ox, Mth.lerp(partialTick, part.yo, part.getY()) - oy,
                    Mth.lerp(partialTick, part.zo, part.getZ()) - oz);
            pose.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partialTick, part.yRotO, part.getYRot())));
            pose.mulPose(Axis.XP.rotationDegrees(-Mth.lerp(partialTick, part.xRotO, part.getXRot())));
            pose.scale(-1, -1, 1);
            pose.translate(0, -1.501F, 0);
            seg.render(pose, vc, light, overlay);
            pose.popPose();
            seg.visible = false;
        }
    }

    private void renderMain(GdynNpc npc, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, ResourceLocation tex) {
        root.getAllParts().forEach(ModelPart::resetPose);
        float body = Mth.rotLerp(partialTick, npc.yBodyRotO, npc.yBodyRot);
        float head = Mth.rotLerp(partialTick, npc.yHeadRotO, npc.yHeadRot) - body;
        float pitch = Mth.lerp(partialTick, npc.xRotO, npc.getXRot());
        float pos = npc.walkAnimation.position(partialTick), speed = Math.min(1, npc.walkAnimation.speed(partialTick));
        ModelPart h = bones.get("head");
        if (h != null) {
            h.yRot += head * Mth.DEG_TO_RAD;
            h.xRot += pitch * Mth.DEG_TO_RAD;
        }
        swing(bones.get("rightarm"), Mth.cos(pos * 0.6662F + Mth.PI) * 2 * speed * 0.5F);
        swing(bones.get("leftarm"), Mth.cos(pos * 0.6662F) * 2 * speed * 0.5F);
        swing(bones.get("rightleg"), Mth.cos(pos * 0.6662F) * 1.4F * speed);
        swing(bones.get("leftleg"), Mth.cos(pos * 0.6662F + Mth.PI) * 1.4F * speed);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180 - body));
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501F, 0);
        root.render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(tex)), light, LivingEntityRenderer.getOverlayCoords(npc, 0));
        pose.popPose();
    }

    /** 当物品画（姿势栈在 0～1 的方块格子里，模型脚下在格子底部中心）。 */
    public void renderAtOrigin(PoseStack pose, MultiBufferSource buffers, int light, ResourceLocation texture) {
        root.getAllParts().forEach(ModelPart::resetPose);
        pose.translate(0, -1.5F, 0);
        if(buffers instanceof SecondaryBuffers view) {
            root.render(pose,view.vertices(),light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
            view.commit(texture);
        } else root.render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(texture)), light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
    }

    public void renderItem(PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer vc, int light, int overlay, int color) {
        root.getAllParts().forEach(ModelPart::resetPose);
        pose.pushPose();
        pose.translate(0.5F, 0, 0.5F);
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.5F, 0);
        root.render(pose, vc, light, overlay, color);
        pose.popPose();
    }

    private static void swing(@Nullable ModelPart p, float angle) {
        if (p != null) {
            p.xRot += angle;
        }
    }
}
