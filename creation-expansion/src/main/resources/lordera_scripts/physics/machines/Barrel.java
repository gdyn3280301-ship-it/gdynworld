package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** 铁皮油桶：外观是 GLB 模型，撞狠了会凹进去（内置脚本 core:BasicImpacts）。拳头砸一下留个小坑，空手右键敲平。 */
public class Barrel extends BodyScript {
    @Override public void plan(BodyPlan plan) {
        // 模型的中心在原点，物体的原点在桶底。附加模型的偏移是像素、往下为正
        plan.look(ScriptModel.define("lordera_creation:barrel").glb("lordera_creation.builtin:models/barrel").offset(0, -9.6, 0)).material(0.5, 0.15);
        plan.shape(new Vec3(0, 0.6, 0), Colliders.cylinder(0.4, 1.2), 1.5);
    }

    @Override public void onAttach(RigidBody body) {
        body.onTouch(this, t -> {
            Vec3 way = t.player().getLookAngle(), p = t.point();
            if (t.attack()) {
                body.dent(p, way, 0.3, 0.05);
                body.knock(p, way.scale(1.5));
            } else if (body.dents() > 0) body.mend();
            else return;
            body.level().playSound(null, p.x, p.y, p.z, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.25F, t.attack() ? 1.5F : 1.9F);
        });
    }
}
