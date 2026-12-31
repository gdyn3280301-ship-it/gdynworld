package com.gaodynasty.gdynworld.internal.client.inventory;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.inventory.client.InventoryPanels.Target;
import com.gaodynasty.gdynworld.api.script.Parts;
import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.uikit.UiScreen;
import com.gaodynasty.gdynworld.internal.inventory.BackpackGrid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.function.Function;

/** One modal child. Never replace the parent's Screen or open a second container. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class InventoryOverlay {
    private record Binding(String part, int key, Function<Target, View> factory) {}
    private static final ArrayList<Binding> bindings = new ArrayList<>();
    private static InventoryOverlay current;
    private final Binding binding;
    private final AbstractContainerScreen<?> parent;
    private final Slot slot;
    private final ItemStack original;
    private final ItemStack snapshot;
    private final UiScreen child;

    private InventoryOverlay(Binding binding, AbstractContainerScreen<?> parent, Slot slot, View view) {
        this.binding = binding;
        this.parent = parent;
        this.slot = slot;
        original = slot.getItem();
        snapshot = original.copy();
        child = UiScreen.embedded(view, this::close);
    }

    public static Subscription bind(String part, int key, Function<Target, View> factory) {
        Binding binding = new Binding(part, key, factory);
        bindings.add(binding);
        return () -> {
            bindings.removeIf(b -> b == binding);
            if (current != null && current.binding == binding) current.close();
        };
    }

    private void close() {
        if (current != this) return;
        current = null;
        child.removed();
    }

    private boolean valid() {
        var mc = Minecraft.getInstance();
        return mc.screen == parent && mc.player != null && mc.player.containerMenu == parent.getMenu()
                && parent.getMenu().getCarried().isEmpty() && slot.isActive()
                && slot.getItem() == original && ItemStack.matches(original, snapshot)
                && Parts.has(original, binding.part);
    }

    private static boolean modal(ScreenEvent e) {
        if (current == null || current.parent != e.getScreen()) return false;
        if (!current.valid()) current.close();
        return true;
    }

    @SubscribeEvent public static void key(ScreenEvent.KeyPressed.Pre e) {
        if (modal(e)) {
            e.setCanceled(true);
            if (current != null) current.child.keyPressed(e.getKeyCode(), e.getScanCode(), e.getModifiers());
            return;
        }
        if (bindings.isEmpty() || current != null || !(e.getScreen() instanceof AbstractContainerScreen<?> screen)
                || screen instanceof CreativeModeInventoryScreen || screen.getFocused() instanceof EditBox
                || !screen.getMenu().getCarried().isEmpty()) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        Slot slot = screen.getSlotUnderMouse();
        if (player == null || screen.getMenu() != player.containerMenu || slot == null || !slot.isActive()
                || slot.container != player.getInventory() || !BackpackGrid.main(slot.getContainerSlot())) return;
        if (BackpackGrid.enabled()) {
            int anchor = BackpackGrid.of(player.getInventory()).anchor(slot.getContainerSlot());
            if (anchor >= 0 && anchor != slot.getContainerSlot()) {
                for (Slot s : screen.getMenu().slots)
                    if (s.container == slot.container && s.getContainerSlot() == anchor && s.isActive()) { slot = s; break; }
            }
        }
        if (!slot.hasItem()) return;
        for (Binding b : bindings) {
            if (b.key != e.getKeyCode() || !Parts.has(slot.getItem(), b.part)) continue;
            var menu = screen.getMenu();
            View view = b.factory.apply(new Target(menu.containerId, slot.index, slot.getContainerSlot(),
                    menu.getStateId(), slot.getItem().copy()));
            if (view == null) continue;
            e.setCanceled(true);
            current = new InventoryOverlay(b, screen, slot, view);
            current.child.init(mc, screen.width, screen.height);
            return;
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if (current == null) return;
        if (!current.valid()) current.close();
        else current.child.tick();
    }

    @SubscribeEvent public static void render(ScreenEvent.Render.Post e) {
        if (!modal(e) || current == null) return;
        UiScreen ui = current.child;
        if (ui.width != e.getScreen().width || ui.height != e.getScreen().height)
            ui.resize(Minecraft.getInstance(), e.getScreen().width, e.getScreen().height);
        ui.mouseMoved(e.getMouseX(), e.getMouseY());
        ui.render(e.getGuiGraphics(), e.getMouseX(), e.getMouseY(), e.getPartialTick());
    }

    @SubscribeEvent public static void closing(ScreenEvent.Closing e) {
        if (current != null && current.parent == e.getScreen()) current.close();
    }

    @SubscribeEvent public static void press(ScreenEvent.MouseButtonPressed.Pre e) {
        if (!modal(e)) return;
        e.setCanceled(true);
        if (current != null) current.child.mouseClicked(e.getMouseX(), e.getMouseY(), e.getButton());
    }
    @SubscribeEvent public static void release(ScreenEvent.MouseButtonReleased.Pre e) {
        if (!modal(e)) return;
        e.setCanceled(true);
        if (current != null) current.child.mouseReleased(e.getMouseX(), e.getMouseY(), e.getButton());
    }
    @SubscribeEvent public static void drag(ScreenEvent.MouseDragged.Pre e) {
        if (!modal(e)) return;
        e.setCanceled(true);
        if (current != null) current.child.mouseDragged(e.getMouseX(), e.getMouseY(), e.getMouseButton(), e.getDragX(), e.getDragY());
    }
    @SubscribeEvent public static void scroll(ScreenEvent.MouseScrolled.Pre e) {
        if (!modal(e)) return;
        e.setCanceled(true);
        if (current != null) current.child.mouseScrolled(e.getMouseX(), e.getMouseY(), e.getScrollDeltaX(), e.getScrollDeltaY());
    }
    @SubscribeEvent public static void typed(ScreenEvent.CharacterTyped.Pre e) {
        if (!modal(e)) return;
        e.setCanceled(true);
        if (current != null) current.child.charTyped(e.getCodePoint(), e.getModifiers());
    }
}
