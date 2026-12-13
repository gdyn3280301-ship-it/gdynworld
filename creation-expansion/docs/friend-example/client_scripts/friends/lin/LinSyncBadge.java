package friends.lin;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.Items;

public final class LinSyncBadge extends ClientScript {
    @Override
    public void renderHud(GuiGraphics g, float partialTick) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.options.hideGui || mc.screen != null
                || !player.isShiftKeyDown()
                || !player.getMainHandItem().is(Items.AMETHYST_SHARD)) return;

        int x = 12, y = 14;
        g.fill(x - 2, y - 2, x + 35, y + 5, 0xD9121C2A);
        for (int i = 0; i < 3; i++) {
            int left = x + i * 12;
            g.fill(left, y, left + 9, y + 3, 0xFF56E5DC);
        }
    }
}
