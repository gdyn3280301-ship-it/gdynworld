package com.gaodynasty.gdynworld.internal.client.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.WandState;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.registry.GdynItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Client side of the building wand while it is held: draws the selection (yellow), the placement
 * preview (cyan), every nearby building's outline (colour by category; the edit target bright),
 * building tags, and a small hint panel with the current mode and its controls.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class BuildingWandClient {
    private static final ResourceLocation HUD_ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "building_wand");
    private static final double NEARBY_RANGE = 96.0;

    private BuildingWandClient() {}

    public static void openScreen() {
        Minecraft.getInstance().setScreen(new BuildingWandScreen());
    }

    @Nullable
    static ItemStack heldWand() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return null;
        }
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.is(GdynItems.BUILDING_WAND.get())) {
                return stack;
            }
        }
        return null;
    }

    /** Bounds a building type would occupy at this origin and rotation (same maths as vanilla placement). */
    static AABB previewBox(BuildingType type, BlockPos origin, WandState state) {
        BlockPos c0 = StructureTemplate.transform(BlockPos.ZERO, Mirror.NONE, state.rotationValue(), BlockPos.ZERO);
        BlockPos c1 = StructureTemplate.transform(new BlockPos(type.size().getX() - 1, type.size().getY() - 1, type.size().getZ() - 1),
                Mirror.NONE, state.rotationValue(), BlockPos.ZERO);
        return new AABB(Math.min(c0.getX(), c1.getX()), Math.min(c0.getY(), c1.getY()), Math.min(c0.getZ(), c1.getZ()),
                Math.max(c0.getX(), c1.getX()) + 1, Math.max(c0.getY(), c1.getY()) + 1, Math.max(c0.getZ(), c1.getZ()) + 1)
                .move(origin.getX(), origin.getY(), origin.getZ());
    }

    @SubscribeEvent
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        ItemStack wand = heldWand();
        if (wand == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        WandState state = BuildingWand.state(wand);
        PoseStack poseStack = event.getPoseStack() != null ? event.getPoseStack() : new PoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        // Existing buildings nearby.
        UUID target = state.target().orElse(null);
        for (ClientBuildings.View view : ClientBuildings.buildings()) {
            BoundingBox b = view.bounds();
            AABB box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1);
            if (box.getCenter().distanceTo(cam) > NEARBY_RANGE) {
                continue;
            }
            BuildingType type = ClientBuildings.type(view.typeId());
            float[] c = view.id().equals(target) ? new float[] {1.0F, 0.35F, 0.35F}
                    : type != null && type.category() == BuildingCategory.ADMIN ? new float[] {0.75F, 0.55F, 1.0F}
                    : type != null && type.category() == BuildingCategory.NATURAL ? new float[] {0.55F, 0.9F, 0.55F}
                    : new float[] {0.6F, 0.8F, 1.0F};
            LevelRenderer.renderLineBox(poseStack, lines, box.move(-cam.x, -cam.y, -cam.z).inflate(0.01), c[0], c[1], c[2],
                    view.id().equals(target) ? 1.0F : 0.55F);
        }

        // Selection.
        if (state.pos1().isPresent() || state.pos2().isPresent()) {
            BlockPos a = state.pos1().or(state::pos2).orElseThrow();
            BlockPos b = state.pos2().orElse(a);
            AABB box = new AABB(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                    Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1);
            LevelRenderer.renderLineBox(poseStack, lines, box.move(-cam.x, -cam.y, -cam.z).inflate(0.002), 1.0F, 0.85F, 0.25F, 1.0F);
        }

        // Placement preview.
        if (state.mode() == WandState.Mode.PLACE && state.building().isPresent()) {
            BuildingType type = ClientBuildings.type(state.building().get());
            BlockHitResult hit = BuildingWandInput.target();
            if (type != null && hit != null) {
                AABB box = previewBox(type, BuildingWandInput.placeOrigin(hit).above(state.offsetY()), state);
                LevelRenderer.renderLineBox(poseStack, lines, box.move(-cam.x, -cam.y, -cam.z), 0.35F, 0.85F, 1.0F, 1.0F);
            }
        }
        buffers.endBatch(RenderType.lines());
    }

    // ---- HUD ----

    @SubscribeEvent
    static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, HUD_ID, BuildingWandClient::renderHud);
    }

    private static void renderHud(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        ItemStack wand = heldWand();
        if (wand == null || mc.options.hideGui || mc.screen != null) {
            return;
        }
        WandState s = BuildingWand.state(wand);
        BuildingTags.draw(g, mc.font, g.guiWidth(), g.guiHeight(), s.target().orElse(null));

        Font font = mc.font;
        Component title = Component.translatable("gui.gdynworld.wand.hud_title",
                Component.translatable(s.mode().translationKey()));
        Component detail = switch (s.mode()) {
            case SELECT -> Component.translatable("gui.gdynworld.wand.hud_select");
            case PLACE -> s.building().map(ClientBuildings::type).map(t ->
                            (Component) Component.translatable("gui.gdynworld.wand.hud_place", t.displayName(), s.rotation() * 90, s.offsetY()))
                    .orElse(Component.translatable("gui.gdynworld.wand.hud_place_none"));
            case EDIT -> Component.translatable(s.target().isPresent() ? "gui.gdynworld.wand.hud_edit_target" : "gui.gdynworld.wand.hud_edit");
        };
        Component keys = Component.translatable("gui.gdynworld.wand.keys_" + s.mode().name().toLowerCase(java.util.Locale.ROOT));
        int w = Math.max(font.width(title), Math.max(font.width(detail), font.width(keys))) + 12;
        int h = 36;
        int x = (g.guiWidth() - w) / 2;
        int y = g.guiHeight() - 59 - h;
        UiDraw.raised(g, x, y, w, h, UiTheme.BODY, 1.0F);
        g.fill(x + 2, y + 2, x + w - 2, y + 12, UiTheme.TITLE);
        g.drawString(font, title, x + 6, y + 3, UiTheme.TEXT, false);
        g.drawString(font, detail, x + 6, y + 14, UiTheme.TEXT, false);
        g.drawString(font, keys, x + 6, y + 24, UiTheme.TEXT_SUBTLE, false);
    }
}
