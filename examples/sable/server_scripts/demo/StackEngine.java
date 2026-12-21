package demo;

import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** Component items route both air and block clicks through the same scene query. */
public final class StackEngine extends ItemScript {
    public String id() { return "demo:stack_engine"; }
    @Override public void configure(ScriptItem item) {
        item.texture("minecraft:item/fire_charge").stackSize(16);
    }
    @Override public InteractionResult onUseOn(UseOnContext ctx) {
        return onUse(ctx.getLevel(),ctx.getPlayer(),ctx.getHand(),ctx.getItemInHand());
    }
    @Override public InteractionResult onUse(Level level,LivingEntity user,InteractionHand hand,ItemStack stack) {
        if(!(user instanceof ServerPlayer player)) return InteractionResult.PASS;
        var host=SceneObjects.in(player.serverLevel());
        if(host==null) return InteractionResult.FAIL;
        // Do not dispatch to a background block: that would call this item's useOn recursively.
        var hit=host.pick(com.gaodynasty.gdynworld.api.physics.PartRay.lookBlock(player,1));
        if(hit==null) return InteractionResult.FAIL;
        return host.perform(player,hand,hit,0)==SceneObjects.Result.USED?InteractionResult.SUCCESS:InteractionResult.FAIL;
    }
}
