package creation.tools;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 物理装配仪服务端选区状态与客户端 3D 发光框渲染（配合顶层 {@link PhysicsAssemblerTool} 使用）。
 */
@Script(defaultOn = true)
public final class PhysicsAssemblerVision extends RuleScript {
    public static final String CHANNEL = "lordera_creation:assembler_box";
    public static final ResourceLocation ITEM_ID = ResourceLocation.parse("lordera_creation:physics_assembler");

    public record Selection(ResourceLocation dim, BlockPos pos1, BlockPos pos2) {}

    public static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();

    @Override
    public void onDetach(MinecraftServer server) {
        SELECTIONS.clear();
    }

    public static void sync(ServerPlayer player, Selection sel) {
        ScriptEvents.Data d = ScriptEvents.of(CHANNEL);
        if (sel == null || sel.pos1 == null) {
            d.bool("has", false);
        } else {
            BlockPos p1 = sel.pos1;
            BlockPos p2 = sel.pos2 != null ? sel.pos2 : sel.pos1;
            d.bool("has", true)
                    .bool("complete", sel.pos2 != null)
                    .integer("x1", Math.min(p1.getX(), p2.getX()))
                    .integer("y1", Math.min(p1.getY(), p2.getY()))
                    .integer("z1", Math.min(p1.getZ(), p2.getZ()))
                    .integer("x2", Math.max(p1.getX(), p2.getX()))
                    .integer("y2", Math.max(p1.getY(), p2.getY()))
                    .integer("z2", Math.max(p1.getZ(), p2.getZ()));
        }
        d.to(player);
    }

    public static final class Client extends ClientScript {
        private boolean has, complete;
        private int x1, y1, z1, x2, y2, z2;

        @Override
        public void init() {
            ClientEvents.on(CHANNEL, data -> {
                has = data.bool("has");
                if (!has) return;
                complete = data.bool("complete");
                x1 = data.integer("x1"); y1 = data.integer("y1"); z1 = data.integer("z1");
                x2 = data.integer("x2"); y2 = data.integer("y2"); z2 = data.integer("z2");
            });
        }

        private boolean holding() {
            Minecraft mc = Minecraft.getInstance();
            if (!has || mc.player == null) return false;
            Item item = BuiltInRegistries.ITEM.get(ITEM_ID);
            return mc.player.getMainHandItem().getItem() == item || mc.player.getOffhandItem().getItem() == item;
        }

        private int[] activeBounds() {
            if (complete) return new int[]{x1, y1, z1, x2, y2, z2};
            Minecraft mc = Minecraft.getInstance();
            BlockPos live;
            if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr
                    && bhr.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                live = bhr.getBlockPos();
            } else if (mc.player != null) {
                net.minecraft.world.phys.Vec3 aim = mc.player.getEyePosition().add(mc.player.getLookAngle().scale(6.0));
                live = BlockPos.containing(aim);
            } else {
                live = new BlockPos(x1, y1, z1);
            }
            return new int[]{
                    Math.min(x1, live.getX()), Math.min(y1, live.getY()), Math.min(z1, live.getZ()),
                    Math.max(x1, live.getX()), Math.max(y1, live.getY()), Math.max(z1, live.getZ())
            };
        }

        @Override
        public void renderWorld(WorldDraw draw) {
            if (!holding()) return;
            int[] b = activeBounds();
            AABB box = new AABB(b[0], b[1], b[2], b[3] + 1, b[4] + 1, b[5] + 1).inflate(0.015);
            int fill = complete ? 0x2E44E0F4 : 0x26F2CA50;
            int edge = complete ? 0xEE44E0F4 : 0xFFF2CA50;
            draw.fillBox(box, fill);
            draw.xrayLineBox(box, edge);
            if (!complete) {
                // 标出已锁定的起点角块
                draw.xrayLineBox(new AABB(x1, y1, z1, x1 + 1, y1 + 1, z1 + 1).inflate(0.025), 0xFFFF9838);
            }
        }

        @Override
        public void renderHud(GuiGraphics g, float partialTick) {
            if (!holding()) return;
            Minecraft mc = Minecraft.getInstance();
            Font font = mc.font;
            int[] b = activeBounds();
            int w = b[3] - b[0] + 1, h = b[4] - b[1] + 1, d = b[5] - b[2] + 1;
            Component txt = Component.translatable("hud.lordera_creation.assembler.box", w, h, d, w * h * d);
            int tw = font.width(txt) + 16;
            int x0 = (mc.getWindow().getGuiScaledWidth() - tw) / 2;
            int y0 = 10;
            g.fill(x0 - 1, y0 - 1, x0 + tw + 1, y0 + 17, 0xFFD4A34A);
            g.fill(x0, y0, x0 + tw, y0 + 16, 0xCC1E222A);
            g.drawString(font, txt, x0 + 8, y0 + 4, complete ? 0xFF68F0FF : 0xFFF4D478, true);
        }
    }
}
