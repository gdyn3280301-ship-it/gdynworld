package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Curve;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientInputs;
import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 过山车轨道的更新和绘制。 */
@Script(defaultOn = true)
public class Coaster extends RuleScript {
    private final Map<UUID, ListTag> sent = new HashMap<>();

    @Update(interval = 5)
    public void sync(MinecraftServer server) {
        sent.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        for (ServerLevel level : server.getAllLevels()) {
            Tracks.refresh(level);
            if (level.players().isEmpty()) continue;
            ListTag now = Tracks.pack(level);
            for (ServerPlayer p : level.players()) {
                // 每五秒补一份，客户端脚本重载过的才不会丢；没变的客户端自己认得
                if (server.getTickCount() / 5 % 20 != 0 && now.equals(sent.getOrDefault(p.getUUID(), new ListTag()))) continue;
                sent.put(p.getUUID(), now);
                var d = ScriptEvents.of("lordera_creation:coaster");
                d.tag().put("runs", now);
                d.to(p);
            }
        }
    }

    public static class Client extends ClientScript {
        /** 一小截：两根轨、几根枕木、中间的链条或刹车片。算好以后每帧直接画。 */
        private record Bit(Vec3 mid, List<Vec3> left, List<Vec3> right, List<Vec3[]> ties, List<Vec3> spine, Vec3 up, int kind) {}

        private record Shown(int on, List<Bit> bits) {}

        private static final double FAR = 128;
        private List<Shown> runs = List.of();
        private CompoundTag last;

        @Override public void init() {
            ClientEvents.on("lordera_creation:coaster", d -> {
                if (d.tag().equals(last)) return;
                last = d.tag();
                List<Shown> now = new ArrayList<>();
                for (Tag raw : d.tag().getList("runs", Tag.TAG_COMPOUND)) now.add(build((CompoundTag) raw));
                runs = now;
            });
            ClientInputs.onScroll(dy -> {
                var mc = Minecraft.getInstance();
                if (dy == 0 || mc.player == null || !(KitItem.NS + "coaster_track").equals(ScriptItem.idOf(mc.player.getMainHandItem()))) return false;
                String way = dy > 0 ? "up" : "down";
                ClientEvents.toServer(ScriptEvents.of(ScriptEvents.HELD_ACTION).integer("hand", 0)
                        .str("action", mc.options.keyShift.isDown() ? "yaw_" + way : mc.options.keySprint.isDown() ? "pitch_" + way : way));
                return true;
            });
        }

        private static Shown build(CompoundTag t) {
            Curve c = Curve.load(t.getCompound("curve"));
            var zones = t.getList("zones", Tag.TAG_COMPOUND);
            List<Bit> bits = new ArrayList<>();
            int n = Math.max(1, (int) Math.ceil(c.length() / 4));
            for (int i = 0; i < n; i++) {
                double from = c.length() * i / n, to = c.length() * (i + 1) / n;
                int kind = 0;
                for (Tag z : zones) if (z instanceof CompoundTag q && (from + to) / 2 >= q.getDouble("from") && (from + to) / 2 < q.getDouble("to")) kind = q.getInt("kind");
                List<Vec3> left = new ArrayList<>(), right = new ArrayList<>(), spine = new ArrayList<>();
                List<Vec3[]> ties = new ArrayList<>();
                int m = 10;
                for (int k = 0; k <= m; k++) {
                    // 首尾相接的最后一点不能绕回起点
                    double s = Math.min(from + (to - from) * k / m, c.length() - 1e-4);
                    Vec3 p = c.at(s), u = c.up(s), r = c.way(s).cross(u);
                    left.add(p.subtract(r.scale(0.4)));
                    right.add(p.add(r.scale(0.4)));
                    spine.add(p.subtract(u.scale(0.12)));
                    if (k % 3 == 1) ties.add(new Vec3[]{p.subtract(r.scale(0.45)).subtract(u.scale(0.1)), p.add(r.scale(0.45)).subtract(u.scale(0.1)), u});
                }
                bits.add(new Bit(c.at((from + to) / 2), left, right, ties, spine, c.up((from + to) / 2), kind));
            }
            return new Shown(t.getInt("on"), bits);
        }

        private static final BlockState RAIL = Blocks.IRON_BLOCK.defaultBlockState(), TIE = Blocks.SPRUCE_PLANKS.defaultBlockState();
        private static final Block[] SPINES = {null, Blocks.GOLD_BLOCK, Blocks.RED_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE};

        @Override public void renderWorld(WorldDraw draw) {
            Vec3 cam = draw.camera();
            var look = Minecraft.getInstance().gameRenderer.getMainCamera().getLookVector();
            Vec3 ahead = new Vec3(look.x, look.y, look.z);
            for (Shown r : runs) {
                var pose = r.on < 0 ? null : ClientPhysics.pose(r.on, draw.partialTick());
                if (r.on >= 0 && pose == null) continue;
                for (Bit b : r.bits) {
                    Vec3 mid = pose == null ? b.mid : pose.world(b.mid), d = mid.subtract(cam);
                    double far = d.length();
                    if (far > FAR || far > 6 && d.dot(ahead) < far * 0.2) continue;
                    Vec3 up = pose == null ? b.up : pose.rotate(b.up);
                    draw.tube(move(pose, b.left), 0.05, far > 48 ? 4 : 6, up, RAIL);
                    draw.tube(move(pose, b.right), 0.05, far > 48 ? 4 : 6, up, RAIL);
                    if (b.kind > 0) draw.tube(move(pose, b.spine), 0.06, 4, up, SPINES[b.kind].defaultBlockState());
                    if (far < 64) for (Vec3[] t : b.ties) draw.tube(move(pose, List.of(t[0], t[1])), 0.05, 4, pose == null ? t[2] : pose.rotate(t[2]), TIE);
                }
            }
        }

        private static List<Vec3> move(com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose, List<Vec3> p) {
            return pose == null ? p : p.stream().map(pose::world).toList();
        }
    }
}
