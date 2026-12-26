package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 清除法杖：卡的时候一下清干净。右键清掉这个维度里全部会动的物体（车、船、碎块、软的东西）、掉落物、经验球、箭、点着的 TNT、裂纹、热和烧焦、粒子；
 * 潜行右键只清掉指着的那一个。普通方块、建筑和微调放的方块不动。清掉的找不回来。
 * {@code /lordera give @s demo:clear_wand}
 */
public final class ClearWand extends ItemScript {
    @Override
    public String id() {
        return "demo:clear_wand";
    }

    @Override
    public void configure(ScriptItem def) {
        def.texture("minecraft:item/blaze_rod").handheld().stackSize(1).useFirst(true);
    }

    @Override
    public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        return use(user);
    }

    @Override
    public InteractionResult onUseOn(UseOnContext ctx) {
        return use(ctx.getPlayer());
    }

    private InteractionResult use(LivingEntity user) {
        if (!(user instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if (!p.isCreative() && !p.hasPermissions(2)) return InteractionResult.PASS;
        if (p.getCooldowns().isOnCooldown(item())) return InteractionResult.FAIL;
        p.getCooldowns().addCooldown(item(), 10);
        if (p.isShiftKeyDown()) {
            Vec3 eye = p.getEyePosition();
            var hit = Bodies.ray(p.serverLevel(), eye, eye.add(p.getLookAngle().scale(40)));
            if (hit != null) hit.body().close();
            tell(p, hit == null ? 0 : 1, 0);
            return InteractionResult.SUCCESS;
        }
        clear(p);
        return InteractionResult.SUCCESS;
    }

    private static void clear(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        int n = Bodies.clear(level);
        Damages.clear(level);
        Heat.clear(level);
        List<Entity> loose = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e instanceof ItemEntity || e instanceof ExperienceOrb || e instanceof PrimedTnt || e instanceof FallingBlockEntity || e instanceof Projectile) loose.add(e);
        loose.forEach(Entity::discard);
        // 收掉东西的声响和碎屑这一刻才发出去，晚两刻再清画面
        Gdyn.later(level, 2, () -> ScriptEvents.of("demo:clear_effects").near(level, p.position(), 128));
        tell(p, n, loose.size());
    }

    private static void tell(ServerPlayer p, int bodies, int loose) {
        p.displayClientMessage(Component.translatable("message.demo.clear_wand", bodies, loose), true);
    }
}
