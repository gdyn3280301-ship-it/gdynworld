package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 点两下装一个连接：先点一头，再点另一头。点在地形上就是装在世界上。潜行右键取消。要新种类就继承它写 {@link #link}。 */
public abstract class LinkItem extends KitItem {
    protected final Map<UUID, Spot> first = new HashMap<>();
    private final String kind;

    protected LinkItem(String kind) {
        this.kind = kind;
    }

    @Override public final String id() {
        return NS + "physics_" + kind;
    }

    /** {@code a} 一定是物体，{@code b} 可能是世界；{@code from} 是先点的那一头。 */
    protected abstract Joints.Joint link(Spot a, Spot b, Spot from);

    public final Joints.Joint join(Spot from, Spot to) {
        boolean swap = from.body() == null;
        Joints.Joint j = Links.mark(link(swap ? to : from, swap ? from : to, from), kind);
        Links.apply(j);
        return j;
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        Spot from = first.remove(p.getUUID());
        if (sneak) {
            show(p, null);
            say(p, "cancel");
            return;
        }
        Spot at = look(p, 24);
        if (at == null || from != null && !from.valid()) {
            show(p, null);
            say(p, at == null ? "nothing" : "gone");
            return;
        }
        if (from == null) {
            first.put(p.getUUID(), at);
            show(p, at);
            say(p, "second");
            return;
        }
        if (from.body() == at.body()) {   // 先点的那头留着，换个地方再点就行
            first.put(p.getUUID(), from);
            say(p, at.body() == null ? "both_world" : "same");
            return;
        }
        show(p, null);
        join(from, at);
        say(p, "linked");
    }

    /** 收起来就算了。 */
    @Override public void onTick(ItemStack stack, Level level, Entity holder, int slot, boolean selected) {
        if (!selected && !first.isEmpty() && holder instanceof ServerPlayer p && !is(p.getMainHandItem()) && first.remove(p.getUUID()) != null) show(p, null);
    }

    private static void show(ServerPlayer p, Spot s) {
        var d = ScriptEvents.of("lordera_creation:physics_first").bool("on", s != null);
        if (s != null) d.integer("body", s.body() == null ? -1 : s.body().syncId()).vec("at", s.at());
        d.to(p);
    }

    /** 先点的那一面朝外的方向。先点的是世界时两头是反着装的，方向也反过来，调出来的正数才都是「后点的绕着它正着转、往外滑」。 */
    protected static Vec3 outward(Spot a, Spot from) {
        return a == from ? from.normal() : from.normal().scale(-1);
    }
}
