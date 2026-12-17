package demo.inherit;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.projectile.Snowball;

/** 继承 {@link Volley}：技能「齐射」和参数都是基类的，这里只决定射什么。 */
public class SnowVolley extends Volley {
    @Override
    protected void shoot(GdynNpc npc, int index) {
        Snowball s = new Snowball(npc.level(), npc);
        s.shootFromRotation(npc, npc.getXRot(), npc.getYRot() + (index - 1) * 8, 0, 1.5F, 1F);
        npc.level().addFreshEntity(s);
    }
}
