package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.script.PlayerSkills;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 玩家自己的技能（玩家脚本里的 {@code @Effect}）：不在控制模式时按技能键（默认 Z X C V，可以改）放，目标是准星指着的
 * 实体（64 格内）或方块；快捷栏上方画一排技能，带按键、名字和冷却。没有玩家技能时什么都不画。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class PlayerSkillBar {
    private static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "player_skills");
    private static final String CATEGORY = "key.categories." + GdynWorld.MOD_ID + ".player_skills";
    private static final double REACH = 64.0;
    private static final int SLOT = 22;

    public static final KeyMapping[] KEYS = {
            key(1, GLFW.GLFW_KEY_Z), key(2, GLFW.GLFW_KEY_X), key(3, GLFW.GLFW_KEY_C), key(4, GLFW.GLFW_KEY_V)};

    private static List<PlayerSkills.Entry> skills = List.of();

    private PlayerSkillBar() {}

    private static KeyMapping key(int n, int code) {
        return new KeyMapping("key." + GdynWorld.MOD_ID + ".player_skill_" + n, KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM, code, CATEGORY);
    }

    public static void receive(List<PlayerSkills.Entry> list) {
        skills = List.copyOf(list);
    }

    @SubscribeEvent
    static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        for (KeyMapping k : KEYS) {
            event.register(k);
        }
    }

    @SubscribeEvent
    static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR, LAYER, PlayerSkillBar::render);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            for (KeyMapping k : KEYS) {
                while (k.consumeClick()) {
                    // 有界面开着（包括控制模式）：吞掉
                }
            }
            return;
        }
        for (int i = 0; i < KEYS.length; i++) {
            while (KEYS[i].consumeClick()) {
                if (i < skills.size()) {
                    cast(mc, i);
                }
            }
        }
    }

    /** 准星指着什么：64 格内的实体优先，否则方块，都没有就是 64 格外那个点。 */
    private static void cast(Minecraft mc, int index) {
        var player = mc.player;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
        Vec3 eye = player.getEyePosition(partial);
        Vec3 look = player.getViewVector(partial);
        Vec3 end = eye.add(look.scale(REACH));
        HitResult block = player.pick(REACH, partial, false);
        double reach = block.getType() == HitResult.Type.MISS ? REACH : block.getLocation().distanceTo(eye);
        AABB box = player.getBoundingBox().expandTowards(look.scale(reach)).inflate(1.0);
        EntityHitResult entity = ProjectileUtil.getEntityHitResult(player, eye, eye.add(look.scale(reach)), box,
                e -> e instanceof LivingEntity && !e.isSpectator() && e.isPickable(), reach * reach);
        Entity hitEntity = entity != null ? entity.getEntity() : null;
        Vec3 hit = hitEntity != null ? entity.getLocation() : block.getType() == HitResult.Type.MISS ? end : block.getLocation();
        PacketDistributor.sendToServer(new PlayerSkills.CastPayload(index, hitEntity != null ? hitEntity.getId() : -1, hit));
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (skills.isEmpty() || mc.options.hideGui || mc.player == null) {
            return;
        }
        int n = Math.min(KEYS.length, skills.size());
        int x0 = g.guiWidth() / 2 - (n * SLOT) / 2;
        int y = g.guiHeight() - 22 - 18 - SLOT - (mc.player.isCreative() ? 0 : 10);
        for (int i = 0; i < n; i++) {
            PlayerSkills.Entry e = skills.get(i);
            int x = x0 + i * SLOT;
            boolean ready = e.reason().isEmpty();
            int color = e.color() != 0 ? 0xFF000000 | e.color() : UiTheme.ACCENT;
            UiDraw.raised(g, x, y, SLOT - 2, SLOT - 2, UiTheme.BODY, 0.9F);
            g.fill(x + 2, y + 2, x + SLOT - 4, y + 4, ready ? color : UiDraw.withAlpha(color, 0.35F));
            Component name = Component.translatable(e.label());
            String first = name.getString().isEmpty() ? "?" : name.getString().substring(0, 1);
            g.drawCenteredString(mc.font, first, x + (SLOT - 2) / 2, y + 7, ready ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE);
            if (e.left() > 0 && e.total() > 0) {   // 冷却：从上往下盖一层，写剩余秒数（自定义冷却写进度）
                int h = (int) Math.ceil((SLOT - 2) * (e.left() / (double) e.total()));
                g.fill(x, y + (SLOT - 2) - h, x + SLOT - 2, y + SLOT - 2, 0x99000000);
                String t = e.timed() ? String.valueOf((int) Math.ceil(e.left() / 20.0)) : (e.total() - e.left()) + "/" + e.total();
                g.drawCenteredString(mc.font, t, x + (SLOT - 2) / 2, y + 7, 0xFFFFD60A);
            }
            g.drawString(mc.font, KEYS[i].getTranslatedKeyMessage(), x + 1, y - 9, UiTheme.TEXT_SUBTLE, true);
        }
    }
}
