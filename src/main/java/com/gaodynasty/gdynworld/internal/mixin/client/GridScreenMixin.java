package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.inventory.BackpackGrid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 多格背包物品（{@code @Part("lordera:grid_footprint")}）客户端整块渲染、悬停高亮与合法/冲突放置预览。
 */
@Mixin(AbstractContainerScreen.class)
abstract class GridScreenMixin<T extends AbstractContainerMenu> {
    @Shadow @Final protected T menu;
    @Shadow @Nullable protected Slot hoveredSlot;
    @Unique private BackpackGrid gdynworld$frame;
    @Unique private Inventory gdynworld$inventory;

    @Inject(method = "render", at = @At("HEAD"))
    private void gdynworld$begin(GuiGraphics graphics, int x, int y, float tick, CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        gdynworld$inventory = player != null && BackpackGrid.enabled()
                && !((Object)this instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen)
                ? player.getInventory() : null;
        gdynworld$frame = gdynworld$inventory == null ? null : BackpackGrid.of(gdynworld$inventory);
    }

    @Inject(method = "renderSlotContents", at = @At("HEAD"), cancellable = true)
    private void gdynworld$renderMultiSlot(GuiGraphics graphics, ItemStack stack, Slot slot,
                                         @Nullable String count, CallbackInfo ci) {
        if (gdynworld$frame == null || slot.container != gdynworld$inventory || stack.isEmpty()) return;
        if (gdynworld$frame.expanded(slot.getContainerSlot())) {
            BackpackGrid.Size sz = BackpackGrid.size(stack);
            int wPx = sz.w() * 18 - 2;
            int hPx = sz.h() * 18 - 2;

            // 合并多格背景底板与金属细边框
            graphics.fill(slot.x, slot.y, slot.x + wPx, slot.y + hPx, 0xCC2A2E35);
            graphics.renderOutline(slot.x, slot.y, wPx, hPx, 0xFF5A6370);

            // 按多格区域居中放大绘制物品图标
            float scale = Math.min(sz.w(), sz.h()) * 0.88F;
            if (sz.w() != sz.h()) scale = Math.min(sz.w(), sz.h()) * 1.0F;
            float iconSize = 16.0F * scale;
            float cx = slot.x + (wPx - iconSize) * 0.5F;
            float cy = slot.y + (hPx - iconSize) * 0.5F;

            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(cx, cy, 0.0F);
            pose.scale(scale, scale, 1.0F);
            graphics.renderItem(stack, 0, 0);
            pose.popPose();

            // 堆叠数量与耐久条画在多格右下角
            graphics.renderItemDecorations(Minecraft.getInstance().font, stack,
                    slot.x + wPx - 16, slot.y + hPx - 16, count);
            ci.cancel();
        }
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;renderLabels(Lnet/minecraft/client/gui/GuiGraphics;II)V"))
    private void gdynworld$renderGridPreview(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (gdynworld$frame == null || hoveredSlot == null || hoveredSlot.container != gdynworld$inventory) return;
        if (!(hoveredSlot.container instanceof Inventory inv) || !BackpackGrid.main(hoveredSlot.getContainerSlot())) return;

        BackpackGrid grid = gdynworld$frame;
        int cs = hoveredSlot.getContainerSlot();
        ItemStack carried = menu.getCarried();

        if (!carried.isEmpty()) {
            BackpackGrid.Size sz = BackpackGrid.size(carried);
            if (sz.w() > 1 || sz.h() > 1 || grid.anchor(cs) >= 0 && grid.anchor(cs) != cs) {
                boolean ok = grid.fits(cs, carried) && hoveredSlot.mayPlace(carried);
                int wPx = sz.w() * 18 - 2;
                int hPx = sz.h() * 18 - 2;
                int fill = ok ? 0x5534C759 : 0x55FF3B30;
                int border = ok ? 0xFF34C759 : 0xFFFF3B30;
                graphics.fill(hoveredSlot.x, hoveredSlot.y, hoveredSlot.x + wPx, hoveredSlot.y + hPx, fill);
                graphics.renderOutline(hoveredSlot.x, hoveredSlot.y, wPx, hPx, border);
            }
            return;
        }

        // 空手悬停在多格物品任意覆盖格时，整块高亮
        int anchor = grid.anchor(cs);
        if (anchor >= 0 && grid.expanded(anchor)) {
            Slot anchorSlot = gdynworld$findSlot(inv, anchor);
            if (anchorSlot != null) {
                hoveredSlot = anchorSlot;
                BackpackGrid.Size sz = BackpackGrid.size(anchorSlot.getItem());
                int wPx = sz.w() * 18 - 2;
                int hPx = sz.h() * 18 - 2;
                graphics.fill(anchorSlot.x, anchorSlot.y, anchorSlot.x + wPx, anchorSlot.y + hPx, 0x38FFFFFF);
            }
        }
    }

    @Unique
    private @Nullable Slot gdynworld$findSlot(Inventory inv, int containerSlot) {
        for (Slot s : menu.slots) {
            if (s.container == inv && s.getContainerSlot() == containerSlot && s.isActive()) return s;
        }
        return null;
    }
}
