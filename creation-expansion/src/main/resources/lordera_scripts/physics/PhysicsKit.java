package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.ScriptTabs;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientHud;
import com.gaodynasty.gdynworld.api.script.client.ClientInputs;
import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.gaodynasty.gdynworld.api.script.client.ClientPortals;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.HudDraw;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** 物理调试物品共用的：把连接发给客户端画出来，绞盘慢慢收放，创造栏。关掉它只是看不见绳子弹簧，连接照样管用。 */
@Script(defaultOn = true)
public class PhysicsKit extends RuleScript {
    static final ScriptTabs TAB = tab();
    static final ScriptTabs BUILTIN_TAB = builtinTab();
    static final ScriptTabs ELECTRIC_TAB = electricTab();

    private static ScriptTabs tab() {
        var t = ScriptTabs.define("lordera_creation:physics").title("itemGroup.lordera_creation.physics").icon(Items.HEART_OF_THE_SEA);
        for (String id : new String[]{"physicalizer", "physics_handle", "physics_adjuster", "physics_bearing", "physics_spring", "physics_damper", "physics_torsion", "physics_rope", "physics_slider", "physics_weld", "physics_balloon", "physics_thruster", "physics_gyro", "physics_portal", "coaster_track", "coaster_cart", "trebuchet", "physics_buggy"})
            t.stack(() -> ScriptItem.stackOf(KitItem.NS + id, 1));
        return t;
    }

    private static ScriptTabs builtinTab() {
        var t = ScriptTabs.define("lordera_creation:physics_builtin").title("itemGroup.lordera_creation.physics_builtin").icon(Items.PISTON);
        t.stack(() -> BuiltinParts.SEAT.stack(1));
        t.stack(() -> BuiltinParts.ROTOR.stack(1));
        t.stack(() -> BuiltinParts.BLADE.stack(1));
        t.stack(() -> BuiltinParts.THRUSTER.stack(1));
        t.stack(() -> BuiltinParts.GYRO.stack(1));
        t.stack(() -> BuiltinParts.ENGINE.stack(1));
        t.stack(() -> BuiltinParts.ENV_DETECTOR.stack(1));
        for (String id : new String[]{"demo:machine_kit", "demo:physics_wand", "demo:clear_wand", "demo:pillar"}) {
            t.stack(() -> ScriptItem.stackOf(id, 1));
        }
        for (String id : new String[]{"lab:ruler", "lab:brittle", "lab:slick", "lab:rubber", "lab:airbag", "lab:thermo", "lab:gauge", "lab:magnet", "lab:electromagnet", "lab:gravity_core", "lab:gravity_plate"}) {
            t.stack(() -> {
                var blk = com.gaodynasty.gdynworld.api.script.BlockScript.blockOf(id);
                return blk != null ? new net.minecraft.world.item.ItemStack(blk, 1) : net.minecraft.world.item.ItemStack.EMPTY;
            });
        }
        return t;
    }

    private static ScriptTabs electricTab() {
        var t = ScriptTabs.define("lordera_creation:electric").title("itemGroup.lordera_creation.electric").icon(Items.LIGHTNING_ROD);
        t.stack(() -> ElectricBlocks.WIRE.stack(1));
        t.stack(() -> ElectricBlocks.BATTERY.stack(1));
        t.stack(() -> ElectricBlocks.CAPACITOR.stack(1));
        t.stack(() -> ElectricBlocks.SWITCH.stack(1));
        t.stack(() -> ElectricBlocks.FUSE.stack(1));
        t.stack(() -> ElectricBlocks.TRANSFORMER.stack(1));
        t.stack(() -> ElectricBlocks.LAMP.stack(1));
        t.stack(() -> ElectricBlocks.HEATER.stack(1));
        t.stack(() -> ElectricBlocks.COIL.stack(1));
        t.stack(() -> ElectricBlocks.FAN.stack(1));
        t.stack(() -> ElectricBlocks.GROUND.stack(1));
        t.stack(() -> ScriptItem.stackOf(KitItem.NS + "multimeter", 1));
        t.stack(() -> ScriptItem.stackOf(KitItem.NS + "cable_spool", 1));
        return t;
    }

    private static final double RANGE = 96;
    private final Map<UUID, ListTag> sent = new HashMap<>();
    /** 正在收放的绳子。 */
    private final Map<Joints.Joint, Boolean> winding = new WeakHashMap<>();

    @Update(interval = 1)
    public void wind(MinecraftServer server) {
        if (!winding.isEmpty()) winding.keySet().removeIf(j -> !j.active() || !Links.wind(j));
    }

    @Update(interval = 5)
    public void sync(MinecraftServer server) {
        sent.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        for (ServerLevel level : server.getAllLevels()) {
            List<Joints.Joint> mine = new ArrayList<>();
            for (Joints.Joint j : Joints.all(level)) {
                String kind = Links.kind(j);
                if (!Links.KINDS.containsKey(kind) || j.first().tag().equals(TrackAnchor.TAG)) continue;
                mine.add(j);
                if (kind.equals("rope") && j.data().contains("out")) winding.put(j, true);
            }
            for (ServerPlayer p : level.players()) {
                var list = new ListTag();
                for (Joints.Joint j : mine) if (j.at().closerThan(p.position(), RANGE)) list.add(pack(j));
                // 没变不发；每两秒还是补一份，客户端脚本重载过的才不会丢
                if (server.getTickCount() / 5 % 8 != 0 && list.equals(sent.getOrDefault(p.getUUID(), new ListTag()))) continue;
                sent.put(p.getUUID(), list);
                var d = ScriptEvents.of("lordera_creation:physics_links");
                d.tag().put("links", list);
                d.to(p);
            }
        }
    }

    private static CompoundTag pack(Joints.Joint j) {
        var t = new CompoundTag();
        String kind = Links.kind(j);
        t.putString("kind", kind);
        end(t, "a", j.first(), j.at());
        end(t, "b", j.second(), j.atSecond());
        Colliders.Pose a = j.first().pose();
        put(t, "axis", a.local(a.position().add(j.axis())).subtract(a.local(a.position())));
        double size = switch (kind) {
            case "rope" -> Links.out(j);
            case "spring" -> ((CompoundTag) j.data()).getDouble("length");
            case "slider" -> j.data().contains("travel") ? j.data().getDouble("travel") : 4;
            default -> 0;
        };
        t.putFloat("size", (float) size);
        return t;
    }

    private static void end(CompoundTag t, String key, RigidBody b, Vec3 at) {
        t.putInt(key, b == null ? -1 : b.syncId());
        put(t, key + "p", b == null ? at : b.pose().local(at));
    }

    /** 抹掉小数点后第三位往后的抖动，没动的不重发。 */
    private static void put(CompoundTag t, String key, Vec3 v) {
        t.putDouble(key + "x", Math.round(v.x * 500) / 500.0);
        t.putDouble(key + "y", Math.round(v.y * 500) / 500.0);
        t.putDouble(key + "z", Math.round(v.z * 500) / 500.0);
    }

    public static class Client extends ClientScript {
        private record Link(String kind, int a, Vec3 pa, int b, Vec3 pb, Vec3 axis, double size) {}

        private static final Vec3 UP = new Vec3(0, 1, 0);
        private List<Link> links = List.of();
        private Vec3 corner, first, held;
        private int firstBody, heldBody;
        private boolean grabbing;
        private ScriptEvents.Data panel, forces;
        private long forcesAt;

        @Override public void init() {
            ClientEvents.on("lordera_creation:physics_links", d -> {
                List<Link> now = new ArrayList<>();
                for (Tag raw : d.tag().getList("links", Tag.TAG_COMPOUND)) {
                    var t = (CompoundTag) raw;
                    now.add(new Link(t.getString("kind"), t.getInt("a"), vec(t, "ap"), t.getInt("b"), vec(t, "bp"), vec(t, "axis"), t.getFloat("size")));
                }
                links = now;
            });
            ClientEvents.on("lordera_creation:physics_corner", d -> corner = d.bool("on") ? d.vec("at") : null);
            ClientEvents.on("lordera_creation:physics_first", d -> {
                first = d.bool("on") ? d.vec("at") : null;
                firstBody = d.integer("body");
            });
            ClientEvents.on("lordera_creation:physics_grab", d -> {
                grabbing = d.bool("on");
                held = d.vec("at");
                heldBody = d.integer("body");
            });
            ClientEvents.on("lordera_creation:physics_panel", d -> panel = d.bool("on") ? d : null);
            ClientEvents.on("lordera_creation:physics_forces", d -> {
                forces = d;
                forcesAt = Minecraft.getInstance().level.getGameTime();
            });
            ClientInputs.onScroll(dy -> {
                var mc = Minecraft.getInstance();
                if (dy != 0 && holding("physics_portal") && (mc.options.keyShift.isDown() || mc.options.keySprint.isDown())) {
                    act(mc.options.keyShift.isDown() ? dy > 0 ? "bigger" : "smaller" : dy > 0 ? "roll_up" : "roll_down");
                    return true;
                }
                boolean handle = grabbing && holding("physics_handle"), adjust = panel != null && holding("physics_adjuster");
                if (!handle && !adjust || dy == 0) return false;
                String way = dy > 0 ? "up" : "down";
                act(handle ? mc.options.keyShift.isDown() ? "yaw_" + way : mc.options.keySprint.isDown() ? "pitch_" + way : way
                        : mc.options.keySprint.isDown() ? "fast_" + way : way);
                return true;
            });
            ClientInputs.onClick(c -> {
                var mc = Minecraft.getInstance();
                boolean portal = holding("physics_portal");
                if (c != ClientInputs.Click.ATTACK || !portal && !holding("physics_handle") || !mc.player.isCreative()) return false;
                if (!portal && !grabbing && !pointing(mc)) return false;
                long now = mc.level.getGameTime();
                boolean again = now - clickedAt < 6;   // 按住不放原版会接着点
                clickedAt = now;
                if (!again) act(portal ? "outline" : grabbing && mc.options.keyShift.isDown() ? "toss" : "lock");
                return true;
            });
            ClientInputs.onTurn((dx, dy) -> {
                if (!turning()) return false;
                turnX += dx;
                turnY += dy;
                return true;
            });
        }

        private double turnX, turnY;
        private long clickedAt = -100;

        /** 抓着的时候按住 Tab（跟原版「玩家列表」的键位走）：鼠标归物体，视角不动。 */
        private boolean turning() {
            var mc = Minecraft.getInstance();
            return grabbing && mc.screen == null && mc.options.keyPlayerList.isDown() && holding("physics_handle");
        }

        @Override public void tick() {
            if (turning()) ClientHud.hide("lordera_creation:turning", ClientHud.Element.TAB_LIST);
            else ClientHud.show("lordera_creation:turning");
            if (turnX == 0 && turnY == 0) return;
            double k = 0.15 * Math.PI / 180;
            var d = ScriptEvents.of("lordera_creation:physics_turn").num("yaw", turnX * k).num("pitch", turnY * k);
            turnX = turnY = 0;
            ClientEvents.toServer(d);
        }

        private static boolean pointing(Minecraft mc) {
            Vec3 eye = mc.player.getEyePosition(), way = mc.player.getLookAngle();
            var b = mc.player.pick(48, 1, false);
            return ClientPhysics.ray(eye, way, b.getType() == HitResult.Type.MISS ? 48 : b.getLocation().distanceTo(eye) + 0.05) != null;
        }

        private static boolean holding(String item) {
            var p = Minecraft.getInstance().player;
            return p != null && (KitItem.NS + item).equals(ScriptItem.idOf(p.getMainHandItem()));
        }

        private static void act(String action) {
            ClientEvents.toServer(ScriptEvents.of(ScriptEvents.HELD_ACTION).integer("hand", 0).str("action", action));
        }

        private static Vec3 vec(CompoundTag t, String key) {
            return new Vec3(t.getDouble(key + "x"), t.getDouble(key + "y"), t.getDouble(key + "z"));
        }

        private static Vec3 end(int body, Vec3 p, float partial) {
            if (body < 0) return p;
            var pose = ClientPhysics.pose(body, partial);
            return pose == null ? null : pose.world(p);
        }

        // ---- 画 ----

        @Override public void renderWorld(WorldDraw draw) {
            float f = draw.partialTick();
            for (var d : ClientPortals.all()) {
                var skin = (d.linked() ? Blocks.SEA_LANTERN : Blocks.CRYING_OBSIDIAN).defaultBlockState();
                Vec3 c = d.center().add(d.normal().scale(0.03));   // 贴着墙、地面的，框要露在外面才照得到光
                var ring = new ArrayList<Vec3>();
                for (Vec3 p : d.outline()) ring.add(c.add(p.subtract(d.center()).scale(1 + 0.06 / Math.max(0.1, p.distanceTo(d.center())))));
                // 立在地上的，底下那根别埋进地里
                if (d.up().y > 0.9 && ring.size() == 4) for (int i = 0; i < 2; i++) ring.set(i, new Vec3(ring.get(i).x, c.y - d.height() / 2 + 0.03, ring.get(i).z));
                for (int i = 0; i < ring.size(); i++) draw.tube(List.of(ring.get(i), ring.get((i + 1) % ring.size())), 0.05, 4, d.normal(), skin);
            }
            for (Link l : links) {
                Vec3 a = end(l.a, l.pa, f), b = end(l.b, l.pb, f);
                var pose = ClientPhysics.pose(l.a, f);
                if (a == null || b == null || pose == null) continue;
                Vec3 axis = pose.rotate(l.axis);
                switch (l.kind) {
                    case "rope" -> draw.tube(rope(a, b, l.size), 0.035, 5, UP, Blocks.BROWN_WOOL.defaultBlockState());
                    case "spring" -> draw.tube(coil(a, b, Math.clamp((int) (l.size * 4), 4, 40), 0.16), 0.03, 5, UP, Blocks.IRON_BLOCK.defaultBlockState());
                    case "damper" -> {   // 一头是筒，一头是杆，伸缩时看得出来
                        double far = a.distanceTo(b);
                        if (far < 0.05) break;
                        Vec3 way = b.subtract(a).scale(1 / far), side = Math.abs(way.y) > 0.9 ? new Vec3(1, 0, 0) : UP;
                        draw.tube(List.of(a, b), 0.035, 6, side, Blocks.IRON_BLOCK.defaultBlockState());
                        draw.tube(List.of(a, a.add(way.scale(Math.min(far * 0.6, 1)))), 0.085, 8, side, Blocks.GRAY_CONCRETE.defaultBlockState());
                    }
                    case "bearing" -> {
                        rod(draw, a, axis, 0.22, 0.2, 10, Blocks.IRON_BLOCK.defaultBlockState());
                        rod(draw, a, axis, 0.3, 0.09, 8, Blocks.GOLD_BLOCK.defaultBlockState());
                    }
                    case "torsion" -> {
                        draw.tube(coil(a.subtract(axis.scale(0.25)), a.add(axis.scale(0.25)), 4, 0.2), 0.035, 5, UP, Blocks.COPPER_BLOCK.defaultBlockState());
                        rod(draw, a, axis, 0.3, 0.06, 8, Blocks.IRON_BLOCK.defaultBlockState());
                    }
                    case "slider" -> {
                        rod(draw, b, axis, l.size, 0.06, 8, Blocks.IRON_BLOCK.defaultBlockState());
                        rod(draw, a, axis, 0.2, 0.13, 8, Blocks.COPPER_BLOCK.defaultBlockState());
                    }
                    case "weld" -> rod(draw, a.lerp(b, 0.5), axis, 0.07, 0.07, 6, Blocks.HONEYCOMB_BLOCK.defaultBlockState());
                    case "freeze" -> {
                        for (Vec3 way : new Vec3[]{new Vec3(1, 0, 0), UP, new Vec3(0, 0, 1)}) draw.line(a.subtract(way.scale(0.6)), a.add(way.scale(0.6)), 0xFF66CCFF);
                    }
                    default -> {}
                }
            }
            var mc = Minecraft.getInstance();
            if (mc.player == null) return;
            Vec3 aim = first != null || corner != null || grabbing ? aim(mc) : null;
            if (corner != null && holding("physicalizer")) {
                Vec3 to = mc.hitResult instanceof BlockHitResult h && h.getType() != HitResult.Type.MISS ? Vec3.atLowerCornerOf(h.getBlockPos()) : block(aim, mc);
                draw.xrayLineBox(new AABB(corner, to == null ? corner : to).expandTowards(0, 0, 0).setMaxX(Math.max(corner.x, to == null ? corner.x : to.x) + 1)
                        .setMaxY(Math.max(corner.y, to == null ? corner.y : to.y) + 1).setMaxZ(Math.max(corner.z, to == null ? corner.z : to.z) + 1), 0xFF66FFCC);
            }
            if (first != null) {
                Vec3 a = end(firstBody, first, f);
                if (a != null) {
                    draw.xrayLineBox(AABB.ofSize(a, 0.15, 0.15, 0.15), 0xFFFFCC33);
                    if (aim != null) draw.line(a, aim, 0xFFFFCC33);
                }
            }
            if (grabbing && held != null) {
                Vec3 a = end(heldBody, held, f);
                if (a != null) draw.line(mc.player.getEyePosition(f).add(mc.player.getViewVector(f).yRot(-0.5F).scale(0.6)).add(0, -0.3, 0), a, 0xFF66CCFF);
            }
            if (forces != null && holding("physics_adjuster") && Minecraft.getInstance().level.getGameTime() - forcesAt < 40) arrows(draw);
        }

        private static Vec3 block(Vec3 aim, Minecraft mc) {
            return aim == null ? null : Vec3.atLowerCornerOf(net.minecraft.core.BlockPos.containing(aim.add(mc.player.getLookAngle().scale(0.01))));
        }

        /** 准星指着哪，24 格内。 */
        private static Vec3 aim(Minecraft mc) {
            Vec3 eye = mc.player.getEyePosition(), way = mc.player.getLookAngle();
            var b = mc.player.pick(24, 1, false);
            double far = b.getType() == HitResult.Type.MISS ? 24 : b.getLocation().distanceTo(eye);
            var h = ClientPhysics.ray(eye, way, far);
            return h != null ? h.point() : eye.add(way.scale(far));
        }

        private static void rod(WorldDraw draw, Vec3 at, Vec3 axis, double half, double thick, int sides, BlockState skin) {
            draw.tube(List.of(at.subtract(axis.scale(half)), at.add(axis.scale(half))), thick, sides, Math.abs(axis.y) > 0.9 ? new Vec3(1, 0, 0) : UP, skin);
        }

        /** 松的往下垂。 */
        private static List<Vec3> rope(Vec3 a, Vec3 b, double length) {
            double d = a.distanceTo(b), slack = Math.max(0, length - d);
            double sag = slack < 0.02 ? 0 : Math.min(slack * 0.5 + Math.sqrt(0.375 * d * slack), length * 0.5);
            int n = sag == 0 ? 1 : 14;
            List<Vec3> out = new ArrayList<>();
            for (int i = 0; i <= n; i++) {
                double t = (double) i / n;
                out.add(a.lerp(b, t).add(0, -sag * 4 * t * (1 - t), 0));
            }
            return out;
        }

        private static List<Vec3> coil(Vec3 a, Vec3 b, int turns, double radius) {
            Vec3 d = b.subtract(a);
            if (d.lengthSqr() < 1e-6) return List.of();
            Vec3 f = d.normalize(), r = f.cross(Math.abs(f.y) > 0.9 ? new Vec3(1, 0, 0) : UP).normalize(), u = r.cross(f);
            int n = turns * 10;
            List<Vec3> out = new ArrayList<>();
            out.add(a);
            for (int i = 0; i <= n; i++) {
                double t = (double) i / n, w = t * turns * Math.PI * 2;
                out.add(a.lerp(b, 0.06 + t * 0.88).add(r.scale(Math.cos(w) * radius)).add(u.scale(Math.sin(w) * radius)));
            }
            out.add(b);
            return out;
        }

        private void arrows(WorldDraw draw) {
            Vec3 o = forces.vec("from");
            int[] raw = forces.tag().getIntArray("list");
            for (int i = 0; i + 7 <= raw.length; i += 7) {
                Vec3 p = o.add(num(raw, i), num(raw, i + 1), num(raw, i + 2)), v = new Vec3(num(raw, i + 3), num(raw, i + 4), num(raw, i + 5));
                double big = v.length(), kind = num(raw, i + 6);
                Vec3 way = v.scale(1 / big), tip = p.add(way.scale(0.3 + Math.log1p(big / 20)));
                int color = kind == 2 ? 0xFFFF3030 : kind == 1 ? 0xFF40E0FF : 0xFFFFD040;
                double wide = Math.min(0.2, p.distanceTo(tip) * 0.25);
                Vec3 side = way.cross(p.subtract(draw.camera())).normalize(), neck = tip.subtract(way.scale(wide * 2));
                Vec3 s = side.scale(wide * 0.3), h = side.scale(wide);
                draw.xrayQuad(p.subtract(s), p.add(s), neck.add(s), neck.subtract(s), color);
                draw.xrayQuad(neck.subtract(h), neck.add(h), tip, tip, color);
            }
        }

        private static float num(int[] raw, int i) {
            return Float.intBitsToFloat(raw[i]);
        }

        @Override public void renderHud(GuiGraphics g, float partial) {
            if (panel == null || !holding("physics_adjuster")) return;
            var font = Minecraft.getInstance().font;
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.lordera_creation.physics.kind." + panel.str("title")));
            var rows = panel.tag().getList("rows", Tag.TAG_COMPOUND);
            for (int i = 0; i < rows.size(); i++) {
                var t = rows.getCompound(i);
                String key = t.getString("key");
                double v = t.getDouble("value");
                Component value = key.equals("mode") || key.equals("zone") ? Component.translatable("gui.lordera_creation.physics." + key + "." + (int) v)
                        : key.equals("break") && v == 0 ? Component.translatable("gui.lordera_creation.physics.never") : Component.literal(short_(v));
                lines.add(Component.translatable("gui.lordera_creation.physics.row", Component.translatable("gui.lordera_creation.physics.prop." + key), value));
            }
            int chosen = rows.isEmpty() ? -1 : panel.integer("row") + 1;
            for (String key : new String[]{"force", "torque", "mass", "stress"})
                if (panel.has(key) && Double.isFinite(panel.num(key)))
                    lines.add(Component.translatable("gui.lordera_creation.physics.row", Component.translatable("gui.lordera_creation.physics.prop." + key), key.equals("stress") ? Math.round(panel.num(key) * 100) + "%" : short_(panel.num(key))));
            if (panel.has("unit")) lines.add(Component.translatable("gui.lordera_creation.physics.now." + panel.str("unit"), short_(panel.num("now"))));
            int wide = 0;
            for (Component c : lines) wide = Math.max(wide, font.width(c));
            int x = g.guiWidth() - wide - 12, y = Math.max(8, g.guiHeight() / 2 - lines.size() * 5);   // 靠右，别挡着正看的东西
            HudDraw.box(g, x - 4, y - 4, x + wide + 6, y + lines.size() * 10 + 2, 0xB0101418);
            for (int i = 0; i < lines.size(); i++) {
                if (i == chosen) g.fill(x - 3, y + i * 10 - 1, x + wide + 5, y + i * 10 + 9, 0x6040A0FF);
                g.drawString(font, lines.get(i), x, y + i * 10, i == 0 ? 0xFFFFD060 : i <= rows.size() ? 0xFFFFFFFF : 0xFFA0B0C0);
            }
        }

        private static String short_(double v) {
            return Math.abs(v) >= 100 ? String.valueOf(Math.round(v)) : String.valueOf(Math.round(v * 100) / 100.0);
        }
    }
}
