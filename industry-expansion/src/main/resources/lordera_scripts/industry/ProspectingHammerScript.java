package industry.core;

import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/**
 * 时代 0 去 UI 化地质勘探锤（{@code lordera_industry:prospecting_hammer}）：
 * 右键敲击地面岩石，靠敲击音色（清脆金属音 vs 沉闷空响）+ 朝向矿床中心的微光粒子 + 极简地质读数定位区域富矿脉。
 */
@Script(defaultOn = true)
public final class ProspectingHammerScript extends ItemScript {
    @Override
    public String id() {
        return "lordera_industry:prospecting_hammer";
    }

    @Override
    public void configure(ScriptItem def) {
        def.texture("lordera_industry:item/prospecting_hammer").handheld().stackSize(1).durability(256);
    }

    @Override
    public InteractionResult onUseOn(UseOnContext ctx) {
        if (!(ctx.getLevel() instanceof ServerLevel sl) || !(ctx.getPlayer() instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        BlockPos clicked = ctx.getClickedPos();
        RegionalDeposits.Deposit dep = RegionalDeposits.findNearest(sl, clicked);

        if (dep == null) {
            sl.playSound(null, clicked, SoundEvents.STONE_HIT, SoundSource.PLAYERS, 0.7F, 0.65F);
            sp.displayClientMessage(Component.translatable("message.lordera_industry.prospect.empty"), true);
            return InteractionResult.SUCCESS;
        }

        double dx = dep.center().getX() - clicked.getX();
        double dz = dep.center().getZ() - clicked.getZ();
        double horizDist = Math.hypot(dx, dz);

        // 越靠近矿脉中心，敲击金属回响越清脆高亢
        float pitch = (float) Math.clamp(1.65 - horizDist / 160.0, 0.75, 1.75);
        sl.playSound(null, clicked, horizDist < 28.0 ? SoundEvents.AMETHYST_BLOCK_CHIME : SoundEvents.ANVIL_LAND,
                SoundSource.PLAYERS, 0.45F, pitch);

        // 在敲击点上方沿矿床方向放出 6 颗指引微光粒子（完全去 UI 化方向感知）
        Vec3 dir = horizDist > 1.0 ? new Vec3(dx / horizDist, 0.0, dz / horizDist) : new Vec3(0, 1, 0);
        for (int i = 1; i <= 6; i++) {
            double px = clicked.getX() + 0.5 + dir.x * (i * 0.45);
            double py = clicked.getY() + 1.15 + (horizDist < 16.0 ? i * 0.12 : 0.0);
            double pz = clicked.getZ() + 0.5 + dir.z * (i * 0.45);
            sl.sendParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0.02, 0.02, 0.02, 0.0);
        }

        Component kindName = Component.translatable("deposit.lordera_industry." + dep.kind().key);
        Component gradeName = Component.translatable("deposit.lordera_industry.grade." + dep.grade());
        if (horizDist <= 18.0) {
            sp.displayClientMessage(Component.translatable("message.lordera_industry.prospect.here",
                    kindName, gradeName, dep.center().getY()), true);
        } else {
            Component dirName = Component.translatable("direction.lordera_industry." + compassKey(dx, dz));
            sp.displayClientMessage(Component.translatable("message.lordera_industry.prospect.dir",
                    kindName, gradeName, dirName, (int) Math.round(horizDist)), true);
        }

        ctx.getItemInHand().hurtAndBreak(1, sp, ctx.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND
                ? net.minecraft.world.entity.EquipmentSlot.MAINHAND
                : net.minecraft.world.entity.EquipmentSlot.OFFHAND);
        return InteractionResult.SUCCESS;
    }

    private static String compassKey(double dx, double dz) {
        double deg = Math.toDegrees(Math.atan2(dz, dx)); // 0=East, 90=South, -90=North, ±180=West
        if (deg >= -22.5 && deg < 22.5) return "east";
        if (deg >= 22.5 && deg < 67.5) return "southeast";
        if (deg >= 67.5 && deg < 112.5) return "south";
        if (deg >= 112.5 && deg < 157.5) return "southwest";
        if (deg >= 157.5 || deg < -157.5) return "west";
        if (deg >= -157.5 && deg < -112.5) return "northwest";
        if (deg >= -112.5 && deg < -67.5) return "north";
        return "northeast";
    }
}
