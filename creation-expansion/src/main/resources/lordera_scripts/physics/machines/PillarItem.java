package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import physics.Placing;

/** 石柱：右键地面立在地上，右键飞船的甲板或模型就装到船上。{@code /lordera give @s demo:pillar} */
public final class PillarItem extends ItemScript {
    @Override public String id() {
        return "demo:pillar";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:block/quartz_pillar").stackSize(16);
    }

    /** 底座和柱身的侧面不让放方块，只有柱头顶上能放。 */
    public static void plan(BodyPlan plan) {
        plan.look(Blocks.QUARTZ_PILLAR.defaultBlockState()).breakable(Blocks.QUARTZ_PILLAR.defaultBlockState(), ScriptItem.stackOf("demo:pillar", 1))
                .box(new Vec3(0, 0.1, 0), new Vec3(0.9, 0.2, 0.9), 0.3)
                .box(new Vec3(0, 1.2, 0), new Vec3(0.55, 2, 0.55), 1)
                .box(new Vec3(0, 2.3, 0), new Vec3(0.9, 0.2, 0.9), 0.3)
                .buildArea(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new Vec3(0, 2.4, 0)), 0.9, 0.9);
    }

    @Override public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        if (!(user instanceof ServerPlayer p) || Placing.place(this, p, "pillar", PillarItem::plan) == null) return InteractionResult.FAIL;
        stack.consume(1, p);
        return InteractionResult.SUCCESS;
    }

    @Override public InteractionResult onUseOn(UseOnContext ctx) {
        return onUse(ctx.getLevel(), ctx.getPlayer(), ctx.getHand(), ctx.getItemInHand());
    }
}
