package creation.physics;

import com.gaodynasty.gdynworld.api.script.Action;
import com.gaodynasty.gdynworld.api.script.Portals;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 传送门：右键墙、地面、天花板放第一扇，再点一处放第二扇，两扇就通了。点远处的地面是立着的，低头点脚边是躺着的。再点又从第一扇开始，潜行右键收掉。
 * 潜行滚轮改大小，疾跑键加滚轮转，左键换轮廓，改的都是最后放的那扇。门框和按键在 {@link PhysicsKit} 里。
 */
public final class PortalItem extends KitItem {
    private static final double WIDTH = 2, HEIGHT = 3;
    private static final int EASE = 6;

    private record Pair(Portals.Portal first, Portals.Portal second) {
        void close() {
            first.close();
            if (second != null) second.close();
        }

        Portals.Portal last() {
            return second != null ? second : first;
        }
    }

    private final Map<UUID, Pair> pairs = new HashMap<>();
    private final Map<UUID, Integer> outlines = new HashMap<>();

    @Override public String id() {
        return NS + "physics_portal";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:item/ender_eye").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        Pair had = pairs.get(p.getUUID());
        if (sneak) {
            if (had != null) had.close();
            pairs.remove(p.getUUID());
            if (had == null) {   // 脚本重载过，记的没了：没人认的都收掉
                var kept = pairs.values().stream().flatMap(q -> java.util.stream.Stream.of(q.first, q.second)).toList();
                for (var d : Portals.all(p.serverLevel())) if (!kept.contains(d)) d.close();
            }
            say(p, "portal_closed");
            return;
        }
        Spot at = look(p, 32);
        if (at == null || at.body() != null) {
            say(p, "portal_floor");
            return;
        }
        boolean second = had != null && had.second == null && had.first.open() && had.first.level() == p.serverLevel();
        if (had != null && !second) had.close();
        Vec3 n = at.normal(), ahead = Vec3.directionFromRotation(0, p.getYRot());
        var made = n.y > 0.9 && p.getXRot() < 50 ? Portals.open(p.serverLevel(), at.world().add(0, 0.02, 0), p.getYRot() + 180, WIDTH, HEIGHT)
                : Portals.open(p.serverLevel(), at.world().add(n.scale(0.02)), n, Math.abs(n.y) > 0.9 ? ahead.scale(n.y) : new Vec3(0, 1, 0), WIDTH, HEIGHT);
        if (made == null) {
            say(p, "portal_off");
            return;
        }
        made.resize(true);
        outlines.remove(p.getUUID());
        if (second) had.first.link(made);
        pairs.put(p.getUUID(), second ? new Pair(had.first, made) : new Pair(made, null));
        say(p, second ? "portal_linked" : "portal_first");
    }

    private Portals.Portal last(ServerPlayer p) {
        Pair had = pairs.get(p.getUUID());
        if (p.isCreative() && had != null && had.last().open()) return had.last();
        say(p, "portal_none");
        return null;
    }

    private void size(ServerPlayer p, double by) {
        var d = last(p);
        if (d == null) return;
        double w = Math.clamp(d.width() * by, 0.5, 10), h = w * d.height() / d.width();
        if (h < 0.5 || h > 15) return;
        // 立在地上的，底边不动
        if (d.up().y > 0.9) d.move(d.center().add(0, (h - d.height()) / 2, 0), 0);
        d.size(w, h, 0);
        say(p, "portal_size", String.format(java.util.Locale.ROOT, "%.1f × %.1f", w, h));
    }

    @Action("bigger") public void bigger(ServerPlayer p, ItemStack s) { size(p, 1.1); }
    @Action("smaller") public void smaller(ServerPlayer p, ItemStack s) { size(p, 1 / 1.1); }

    @Action("roll_up") public void rollUp(ServerPlayer p, ItemStack s) { roll(p, 15); }
    @Action("roll_down") public void rollDown(ServerPlayer p, ItemStack s) { roll(p, -15); }

    private void roll(ServerPlayer p, double by) {
        var d = last(p);
        if (d != null) d.roll(by, 0);
    }

    @Action("outline") public void outline(ServerPlayer p, ItemStack s) {
        var d = last(p);
        if (d == null) return;
        int next = (outlines.merge(p.getUUID(), 1, Integer::sum)) % 4;
        d.shape(switch (next) {
            case 1 -> Portals.polygon(48);
            case 2 -> Portals.polygon(6);
            case 3 -> Portals.star(5, 0.5);
            default -> null;
        }, EASE);
    }
}
