package demo.inherit;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 继承 {@link Volley}，并改写基类的 {@code idle}：不用再写 @Update，基类的间隔照样生效。 */
public class ArrowVolley extends Volley {
    @Override
    protected void shoot(GdynNpc npc, int index) {
        Arrow a = new Arrow(npc.level(), npc, new ItemStack(Items.ARROW), null);
        a.shootFromRotation(npc, npc.getXRot(), npc.getYRot() + (index - 1) * 5, 0, 2.5F, 1F);
        npc.level().addFreshEntity(a);
    }

    @Override
    public void idle(GdynNpc npc) {
        if (npc.getTarget() == null) npc.setYRot(npc.getYRot() + 15);   // 闲着时转圈张望
    }
}
