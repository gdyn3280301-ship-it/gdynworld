package creation.tools;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 物理装配仪行为与 3D 选区渲染系统（挂载在真物品 {@code lordera_creation:physics_assembler} 上，零动态槽，热重载）。
 * <ul>
 *   <li><b>潜行 + 右键方块</b>：依次设选区起点与终点，客户端实时渲染青色发光体积框 + 黄铜透视线框 + 顶部尺寸 HUD；</li>
 *   <li><b>普通右键</b>：一键将框选结构物理化（保留箱子/熔炉/方块实体内容）；</li>
 *   <li><b>普通右键已物理化刚体方块</b>：将船体/载具整齐停靠落回静态世界。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class PhysicsAssemblerScript extends RuleScript {
    public static final String CHANNEL = "lordera_creation:assembler_box";
    public static final ResourceLocation ITEM_ID = ResourceLocation.parse("lordera_creation:physics_assembler");
    private static final int MAX_CELLS = 2048;

    private record Selection(ResourceLocation dim, BlockPos pos1, BlockPos pos2) {}

    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();

    @Override
    public void onDetach(MinecraftServer server) {
        SELECTIONS.clear();
    }

    private static void sync(ServerPlayer player, Selection sel) {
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

    /** 挂载在真物品 lordera_creation:physics_assembler 上的交互切面。 */
    public static final class Tool extends ItemScript {
        @Override
        public String id() {
            return ITEM_ID.toString();
        }

        @Before("useOn")
        public InteractionResult onUseOn(UseOnContext ctx) {
            if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
            if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.PASS;

            BlockPos pos = ctx.getClickedPos();
            BlockPiece piece = BlockPiece.of(level, pos);

            // 对准物理刚体普通右键：停靠落回静态世界
            if (piece != null && !player.isShiftKeyDown()) {
                RigidBody body = piece.body();
                Vec3 c = body.center();
                ServerLevel realLevel = body.level();
                Bodies.Landing res = Bodies.land(body);
                switch (res) {
                    case DONE -> {
                        realLevel.playSound(null, c.x, c.y, c.z, SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.55F, 1.35F);
                        realLevel.sendParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 14, 0.6, 0.6, 0.6, 0.04);
                        player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.landed"), true);
                    }
                    case TILTED -> player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.land_tilted"), true);
                    case BLOCKED -> player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.land_blocked"), true);
                    case MODEL -> player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.land_model"), true);
                }
                return InteractionResult.SUCCESS;
            }

            // 潜行右键静态方块：框选角点 1 / 角点 2
            if (player.isShiftKeyDown() && piece == null) {
                ResourceLocation dim = level.dimension().location();
                Selection cur = SELECTIONS.get(player.getUUID());
                if (cur == null || !cur.dim.equals(dim) || cur.pos2 != null) {
                    Selection next = new Selection(dim, pos.immutable(), null);
                    SELECTIONS.put(player.getUUID(), next);
                    sync(player, next);
                    level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.7F, 1.2F);
                    player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.pos1",
                            pos.getX(), pos.getY(), pos.getZ()), true);
                } else {
                    int w = Math.abs(pos.getX() - cur.pos1.getX()) + 1;
                    int h = Math.abs(pos.getY() - cur.pos1.getY()) + 1;
                    int d = Math.abs(pos.getZ() - cur.pos1.getZ()) + 1;
                    int vol = w * h * d;
                    if (vol > MAX_CELLS) {
                        player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.too_large",
                                MAX_CELLS, vol), true);
                        return InteractionResult.SUCCESS;
                    }
                    Selection next = new Selection(dim, cur.pos1, pos.immutable());
                    SELECTIONS.put(player.getUUID(), next);
                    sync(player, next);
                    level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.55F);
                    player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.pos2",
                            w, h, d, vol), true);
                }
                return InteractionResult.SUCCESS;
            }

            // 普通右键：若有完整选区则一键物理化
            return tryAssemble(this, player, level);
        }

        @Before("use")
        public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
            if (!(level instanceof ServerLevel sl) || !(user instanceof ServerPlayer player)) return InteractionResult.PASS;
            if (player.isShiftKeyDown()) {
                // 潜行右键空气：清空当前选区
                if (SELECTIONS.remove(player.getUUID()) != null) {
                    sync(player, null);
                    sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                            SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.45F, 0.8F);
                    return InteractionResult.SUCCESS;
                }
                return InteractionResult.PASS;
            }
            return tryAssemble(this, player, sl);
        }

        private InteractionResult tryAssemble(ItemScript owner, ServerPlayer player, ServerLevel level) {
            Selection sel = SELECTIONS.get(player.getUUID());
            if (sel == null || sel.pos2 == null || !sel.dim.equals(level.dimension().location())) {
                return InteractionResult.PASS;
            }
            int x1 = Math.min(sel.pos1.getX(), sel.pos2.getX());
            int y1 = Math.min(sel.pos1.getY(), sel.pos2.getY());
            int z1 = Math.min(sel.pos1.getZ(), sel.pos2.getZ());
            int x2 = Math.max(sel.pos1.getX(), sel.pos2.getX());
            int y2 = Math.max(sel.pos1.getY(), sel.pos2.getY());
            int z2 = Math.max(sel.pos1.getZ(), sel.pos2.getZ());

            List<BlockPos> cells = new ArrayList<>();
            for (int y = y1; y <= y2; y++) {
                for (int x = x1; x <= x2; x++) {
                    for (int z = z1; z <= z2; z++) {
                        BlockPos p = new BlockPos(x, y, z);
                        BlockState st = level.getBlockState(p);
                        if (!st.isAir() && st.getFluidState().isEmpty() && st.getDestroySpeed(level, p) >= 0) {
                            cells.add(p);
                        }
                    }
                }
            }
            if (cells.isEmpty()) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.empty"), true);
                return InteractionResult.SUCCESS;
            }

            List<RigidBody> lifted = Bodies.lift(owner, level, cells, b -> b.keep("lordera_creation:assembled"));
            SELECTIONS.remove(player.getUUID());
            sync(player, null);

            if (lifted.isEmpty()) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.empty"), true);
                return InteractionResult.SUCCESS;
            }

            Vec3 mid = new Vec3((x1 + x2 + 1) * 0.5, (y1 + y2 + 1) * 0.5, (z1 + z2 + 1) * 0.5);
            level.playSound(null, mid.x, mid.y, mid.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.75F, 1.35F);
            level.sendParticles(ParticleTypes.END_ROD, mid.x, mid.y, mid.z, 20,
                    (x2 - x1 + 1) * 0.4, (y2 - y1 + 1) * 0.4, (z2 - z1 + 1) * 0.4, 0.03);
            player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.lifted",
                    lifted.size(), cells.size()), true);
            return InteractionResult.SUCCESS;
        }

        @After("tooltip")
        public void addTooltip(ItemStack stack, List<Component> lines) {
            lines.add(Component.translatable("item.lordera_creation.physics_assembler.tip_select").withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("item.lordera_creation.physics_assembler.tip_assemble").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    // ---- 客户端 3D 发光装配选区框 + 黄铜边框尺寸 HUD ----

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

        @Override
        public void renderWorld(WorldDraw draw) {
            if (!holding()) return;
            AABB box = new AABB(x1, y1, z1, x2 + 1, y2 + 1, z2 + 1).inflate(0.015);
            int fill = complete ? 0x2E44E0F4 : 0x38F2CA50;
            int edge = complete ? 0xEE44E0F4 : 0xFFF2CA50;
            draw.fillBox(box, fill);
            draw.xrayLineBox(box, edge);
        }

        @Override
        public void renderHud(GuiGraphics g, float partialTick) {
            if (!holding()) return;
            Minecraft mc = Minecraft.getInstance();
            Font font = mc.font;
            int w = x2 - x1 + 1, h = y2 - y1 + 1, d = z2 - z1 + 1;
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
