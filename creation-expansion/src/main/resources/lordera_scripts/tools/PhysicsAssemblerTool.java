package creation.tools;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 物理装配仪顶层物品脚本（挂载在真物品 {@code lordera_creation:physics_assembler} 上，零动态槽，免潜行直觉操作）。
 * <ul>
 *   <li><b>右键静态方块第 1 次</b>：设起点（角点 1，3D 亮黄框）</li>
 *   <li><b>右键静态方块第 2 次</b>：设终点（角点 2，3D 青色体积框）</li>
 *   <li><b>右键空气或再次右键</b>：一键将框选结构物理化升格为可动刚体</li>
 *   <li><b>右键已物理化刚体方块</b>：一键停靠落回静态世界</li>
 *   <li><b>潜行 + 右键空气</b>：取消并清空当前选区</li>
 * </ul>
 */
public final class PhysicsAssemblerTool extends ItemScript {
    private static final int MAX_CELLS = 2048;

    @Override
    public String id() {
        return PhysicsAssemblerVision.ITEM_ID.toString();
    }

    @Before("useOn")
    public InteractionResult onUseOn(UseOnContext ctx) {
        if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.PASS;

        BlockPos pos = ctx.getClickedPos();
        BlockPiece piece = BlockPiece.of(level, pos);

        if (player.isShiftKeyDown() && ctx.getHand() == InteractionHand.MAIN_HAND) {
            var held = player.getOffhandItem();
            String result = null;
            if (piece != null && held.is(net.minecraft.world.item.Items.CRAFTING_TABLE)) {
                result = ShipWorkshop.select(player,piece,piece.cell(pos));
            } else if (held.getItem() instanceof net.minecraft.world.item.BlockItem item && player.isCreative() && player.hasPermissions(2)) {
                var state = item.getBlock().defaultBlockState();
                result = "invalid";
                if (!state.hasBlockEntity() && state.isCollisionShapeFullBlock(level,pos)
                        && com.gaodynasty.gdynworld.internal.physics.backend.Materials.weight(state)>0
                        && Bodies.available(piece == null ? level : piece.body().level())) {
                    var size = new com.gaodynasty.gdynworld.api.physics.SizedBlocks(state,1,held.getCount()/16.0,1,
                            com.gaodynasty.gdynworld.internal.physics.backend.Materials.weight(state));
                    var face = size.onFace(ctx.getClickLocation(),Vec3.atLowerCornerOf(ctx.getClickedFace().getNormal()),0);
                    if (piece == null) {
                        var builder = size.prepare(this,level,face);
                        if (builder != null) {
                            builder.keep("lordera_creation:sized").spawn();
                            result = "placed";
                        }
                    } else if (size.mount(piece.body(),"sized",piece.pose().then(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(
                            face.position().subtract(Vec3.atLowerCornerOf(piece.at(BlockPos.ZERO))),face.rotation()))) != null) result = "placed";
                }
            }
            if (result != null) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.assembler."+result),true);
                return InteractionResult.SUCCESS;
            }
        }
        if (piece != null && !ShipWorkshop.sites(piece.body()).isEmpty()) {
            player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.busy"),true);
            return InteractionResult.SUCCESS;
        }

        // 1. 直接右键物理刚体：停靠落回静态世界（无需潜行）
        if (piece != null) {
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

        // 2. 静态方块：免潜行三步闭环（第 1 下设起点 -> 第 2 下设终点 -> 第 3 下或右键空气一键装配）
        ResourceLocation dim = level.dimension().location();
        PhysicsAssemblerVision.Selection cur = PhysicsAssemblerVision.SELECTIONS.get(player.getUUID());

        if (cur != null && cur.dim().equals(dim) && cur.pos2() != null) {
            return tryAssemble(player, level);
        }

        if (cur == null || !cur.dim().equals(dim)) {
            var next = new PhysicsAssemblerVision.Selection(dim, pos.immutable(), null);
            PhysicsAssemblerVision.SELECTIONS.put(player.getUUID(), next);
            PhysicsAssemblerVision.sync(player, next);
            level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.7F, 1.2F);
            player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.pos1",
                    pos.getX(), pos.getY(), pos.getZ()), true);
            return InteractionResult.SUCCESS;
        }

        int w = Math.abs(pos.getX() - cur.pos1().getX()) + 1;
        int h = Math.abs(pos.getY() - cur.pos1().getY()) + 1;
        int d = Math.abs(pos.getZ() - cur.pos1().getZ()) + 1;
        int vol = w * h * d;
        if (vol > MAX_CELLS) {
            player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.too_large",
                    MAX_CELLS, vol), true);
            return InteractionResult.SUCCESS;
        }
        var next = new PhysicsAssemblerVision.Selection(dim, cur.pos1(), pos.immutable());
        PhysicsAssemblerVision.SELECTIONS.put(player.getUUID(), next);
        PhysicsAssemblerVision.sync(player, next);
        level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.55F);
        player.displayClientMessage(Component.translatable("message.lordera_creation.assembler.pos2",
                w, h, d, vol), true);
        return InteractionResult.SUCCESS;
    }

    @Before("use")
    public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        if (!(level instanceof ServerLevel sl) || !(user instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (player.isShiftKeyDown()) {
            if (PhysicsAssemblerVision.SELECTIONS.remove(player.getUUID()) != null) {
                PhysicsAssemblerVision.sync(player, null);
                sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.45F, 0.8F);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }
        return tryAssemble(player, sl);
    }

    private InteractionResult tryAssemble(ServerPlayer player, ServerLevel level) {
        PhysicsAssemblerVision.Selection sel = PhysicsAssemblerVision.SELECTIONS.get(player.getUUID());
        if (sel == null || sel.pos2() == null || !sel.dim().equals(level.dimension().location())) {
            return InteractionResult.PASS;
        }
        int x1 = Math.min(sel.pos1().getX(), sel.pos2().getX());
        int y1 = Math.min(sel.pos1().getY(), sel.pos2().getY());
        int z1 = Math.min(sel.pos1().getZ(), sel.pos2().getZ());
        int x2 = Math.max(sel.pos1().getX(), sel.pos2().getX());
        int y2 = Math.max(sel.pos1().getY(), sel.pos2().getY());
        int z2 = Math.max(sel.pos1().getZ(), sel.pos2().getZ());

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

        List<RigidBody> lifted = Bodies.lift(this, level, cells, b -> b.keep("lordera_creation:assembled"));
        PhysicsAssemblerVision.SELECTIONS.remove(player.getUUID());
        PhysicsAssemblerVision.sync(player, null);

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
