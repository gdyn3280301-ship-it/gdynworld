package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 脚本着色器：一行在世界里放一个着色器效果。着色器是客户端资源包里的核心着色器
 * （{@code assets/<命名空间>/shaders/core/<名字>.json} + {@code .vsh} / {@code .fsh}），按资源 ID 引用，第一次用时加载、缓存，
 * 资源重载时重新加载，所以资源包也能加新的。
 * <pre>{@code
 * Shaders.at(level, pos, "gdynworld:shockwave", Shaders.ground(4).seconds(0.8).color(0xFF453A));   // 地上一圈冲击波
 * long h = Shaders.on(npc, "gdynworld:glow", Shaders.billboard(1.2).loop().color(0x8E5BFF).y(1));  // 跟着 NPC 的光晕，一直放
 * Shaders.stop(level, h);                                                                          // 停掉
 * Shaders.screen(player, "gdynworld:vignette", Shaders.screen().seconds(0.6).color(0xFF2020));    // 只给这个玩家的屏幕泛红
 * }</pre>
 * 着色器拿到的东西（顶点着色器可以直接用内置的 {@code gdynworld:fx_quad}）：
 * <ul>
 *   <li>{@code uv}：0~1，中心是 0.5（地面是水平的一块，公告板永远面向镜头，屏幕是整个屏幕）；</li>
 *   <li>顶点颜色：{@link Look#color}（ARGB，透明度 0 时按不透明）；</li>
 *   <li>uniform {@code Time}（开始后的秒数）、{@code Progress}（0~1，一直放的是 0）、{@code Params}（vec4，{@link Look#param}），
 *       以及原版自动填的 {@code GameTime}、{@code ScreenSize}（json 里声明了才有）。</li>
 * </ul>
 * 客户端只画看得见的：超出 {@value #RANGE} 格或不在视野里的不画，同时最多画 {@code 64} 个（近的优先）。客户端脚本用 {@code ClientShaders}。
 */
public final class Shaders {
    /** 服务端发给多远的玩家，客户端也按这个距离裁掉。 */
    public static final double RANGE = 96.0;
    private static final AtomicLong NEXT = new AtomicLong(1);

    private Shaders() {}

    /**
     * 形状：地面（水平铺开）、公告板（面向镜头）、屏幕（铺满）、光束（两点之间一条面向镜头的带子，uv.x 沿着光束 0→1），
     * 以及真 3D 的：球（{@code size} 半径，uv = 经度、纬度）、穹顶（上半球，底面在锚点）、圆柱（底面在锚点，{@link Look#height} 高，
     * {@link Look#top} 顶半径，uv = 绕一圈、高度）、圆环体（{@code size} 大半径，{@link Look#height} 管半径）、平圆环（{@code size} 外半径，
     * {@link Look#height} 内半径）。3D 形状的着色器可用 {@code fragPos}（相对镜头）和 {@code Center} 算法线和视线。
     */
    public enum Shape { GROUND, BILLBOARD, SCREEN, BEAM, SPHERE, DOME, CYLINDER, TORUS, RING }

    /** 怎么放：形状、大小（半径，格）、时长、颜色、高度偏移、4 个自定义参数。 */
    public static final class Look {
        Shape shape;
        float size;
        float y;
        int ticks = 20;
        int color = 0xFFFFFFFF;
        final float[] params = new float[4];
        float height = -1, top = -1;
        final java.util.Map<String, String> textures = new java.util.LinkedHashMap<>();
        final java.util.Map<String, float[]> uniforms = new java.util.LinkedHashMap<>();

        Look(Shape shape, float size) {
            this.shape = shape;
            this.size = size;
        }

        /** 时长（刻）。 */
        public Look ticks(int ticks) {
            this.ticks = Math.max(1, ticks);
            return this;
        }

        /** 时长（秒）。 */
        public Look seconds(double seconds) {
            return ticks((int) Math.round(seconds * 20));
        }

        /** 一直放，直到 {@code stop}（跟着实体的，实体没了也停）。 */
        public Look loop() {
            this.ticks = 0;
            return this;
        }

        /** 颜色：RGB 或 ARGB（透明度 0 时按不透明）。 */
        public Look color(int rgb) {
            this.color = (rgb >>> 24) == 0 ? 0xFF000000 | rgb : rgb;
            return this;
        }

        /** 离地（或离实体脚下）多高。 */
        public Look y(double offset) {
            this.y = (float) offset;
            return this;
        }

        /** 3D 形状的高度（圆柱）、管半径（圆环体）、内半径（平圆环）。 */
        public Look height(double h) {
            this.height = (float) h;
            return this;
        }

        /** 圆柱顶面的半径（和底不同就是圆台，0 是圆锥）。 */
        public Look top(double radius) {
            this.top = (float) radius;
            return this;
        }

        /**
         * 给着色器里的 {@code uniform sampler2D 名字;} 绑一张贴图：内置 {@code 命名空间:路径}（资源包 {@code textures/路径.png}，
         * 也可写完整的 {@code .png} 路径），外置 {@code local:路径}（服务端 {@code gdynworld/packs/local/assets/路径.png}，第一次用时下载）。
         * {@code SceneSampler}（当前画面）和 {@code DepthSampler}（深度）是内置的，不用绑。
         */
        public Look texture(String sampler, String id) {
            textures.put(sampler, id);
            return this;
        }

        /** 给着色器里自己声明的 uniform（{@code float}～{@code vec4}）设值，按声明的分量个数传。 */
        public Look uniform(String name, float... values) {
            uniforms.put(name, values.clone());
            return this;
        }

        /** 第 {@code index}（0~3）个自定义参数，着色器里是 {@code Params.x/y/z/w}。 */
        public Look param(int index, double value) {
            if (index >= 0 && index < 4) {
                params[index] = (float) value;
            }
            return this;
        }
    }

    /** 地上水平铺开，半径 {@code radius} 格。 */
    public static Look ground(double radius) {
        return new Look(Shape.GROUND, (float) radius);
    }

    /** 面向镜头的一块，半径 {@code radius} 格。 */
    public static Look billboard(double radius) {
        return new Look(Shape.BILLBOARD, (float) radius);
    }

    /** 两点之间的光束（激光、闪电、锁链），{@code width} 是半宽（格）。用 {@link #beam(ServerLevel, Vec3, Vec3, String, Look)} 这几个放。 */
    public static Look beam(double width) {
        return new Look(Shape.BEAM, (float) width);
    }

    /** 铺满屏幕。 */
    public static Look screen() {
        return new Look(Shape.SCREEN, 1);
    }

    /** 真 3D 的球，半径 {@code radius}（锚点是球心，{@code y} 往上挪）。 */
    public static Look sphere(double radius) {
        return new Look(Shape.SPHERE, (float) radius);
    }

    /** 上半球（护盾罩、结界），底面中心在锚点。 */
    public static Look dome(double radius) {
        return new Look(Shape.DOME, (float) radius);
    }

    /** 圆柱（光柱、龙卷风），底面中心在锚点，高 {@code height}。顶半径用 {@link Look#top} 改。 */
    public static Look cylinder(double radius, double height) {
        return new Look(Shape.CYLINDER, (float) radius).height(height);
    }

    /** 圆环体（躺着的甜甜圈），大半径 {@code radius}、管半径 {@code tube}。 */
    public static Look torus(double radius, double tube) {
        return new Look(Shape.TORUS, (float) radius).height(tube);
    }

    /** 平的圆环（地面光圈），外半径 {@code outer}、内半径 {@code inner}。 */
    public static Look ring(double outer, double inner) {
        return new Look(Shape.RING, (float) outer).height(inner);
    }

    /** 在一个点放，附近的玩家都看得见。返回句柄（{@link #stop} 用）。 */
    public static long at(ServerLevel level, Vec3 pos, String shader, Look look) {
        long handle = NEXT.getAndIncrement();
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, RANGE, new Play(handle, ResourceLocation.parse(shader), look, pos, -1, pos, -1));
        return handle;
    }

    /** 跟着一个实体放（追踪它的玩家都看得见）。 */
    public static long on(Entity entity, String shader, Look look) {
        long handle = NEXT.getAndIncrement();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, new Play(handle, ResourceLocation.parse(shader), look, entity.position(), entity.getId(), entity.position(), -1));
        return handle;
    }

    /** 只给这个玩家放（屏幕效果一般用这个）。 */
    public static long screen(net.minecraft.server.level.ServerPlayer player, String shader, Look look) {
        long handle = NEXT.getAndIncrement();
        PacketDistributor.sendToPlayer(player, new Play(handle, ResourceLocation.parse(shader), look, player.position(), -1, player.position(), -1));
        return handle;
    }

    /** 两个点之间的光束。 */
    public static long beam(ServerLevel level, Vec3 from, Vec3 to, String shader, Look look) {
        long handle = NEXT.getAndIncrement();
        Vec3 mid = from.add(to).scale(0.5);
        PacketDistributor.sendToPlayersNear(level, null, mid.x, mid.y, mid.z, RANGE,
                new Play(handle, ResourceLocation.parse(shader), look, from, -1, to, -1));
        return handle;
    }

    /** 从一个实体连到另一个（两头都跟着动；任一头没了就停）。{@code y} 是两头离脚下的高度。 */
    public static long beam(Entity from, Entity to, String shader, Look look) {
        long handle = NEXT.getAndIncrement();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(from,
                new Play(handle, ResourceLocation.parse(shader), look, from.position(), from.getId(), to.position(), to.getId()));
        return handle;
    }

    /** 从一个实体连到一个点（实体那头跟着动）。 */
    public static long beam(Entity from, Vec3 to, String shader, Look look) {
        long handle = NEXT.getAndIncrement();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(from,
                new Play(handle, ResourceLocation.parse(shader), look, from.position(), from.getId(), to, -1));
        return handle;
    }

    /** 停掉一个（这个维度的玩家都收到）。 */
    public static void stop(ServerLevel level, long handle) {
        PacketDistributor.sendToPlayersInDimension(level, new Stop(handle));
    }

    // ---- 网络 ----

    /** 服务端 → 客户端：放一个。 */
    public record Play(long handle, ResourceLocation shader, Look look, Vec3 pos, int entity, Vec3 pos2, int entity2) implements CustomPacketPayload {
        public static final Type<Play> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "shader_play"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Play> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeLong(p.handle);
                    buf.writeResourceLocation(p.shader);
                    writeLook(buf, p.look);
                    buf.writeDouble(p.pos.x);
                    buf.writeDouble(p.pos.y);
                    buf.writeDouble(p.pos.z);
                    buf.writeVarInt(p.entity + 1);
                    buf.writeDouble(p.pos2.x);
                    buf.writeDouble(p.pos2.y);
                    buf.writeDouble(p.pos2.z);
                    buf.writeVarInt(p.entity2 + 1);
                },
                buf -> {
                    long handle = buf.readLong();
                    ResourceLocation id = buf.readResourceLocation();
                    Look look = readLook(buf);
                    Vec3 pos = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
                    int entity = buf.readVarInt() - 1;
                    Vec3 pos2 = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
                    return new Play(handle, id, look, pos, entity, pos2, buf.readVarInt() - 1);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Play p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.play(-p.handle(), p.shader(), p.look(), p.pos(), p.entity(), p.pos2(), p.entity2()));
        }
    }

    /** 服务端 → 客户端：停一个。 */
    public record Stop(long handle) implements CustomPacketPayload {
        public static final Type<Stop> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "shader_stop"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Stop> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeLong(p.handle), buf -> new Stop(buf.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Stop p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.stop(-p.handle()));
        }
    }

    // ---- 引擎用（客户端读 Look） ----

    /** 引擎用：写一个 Look（预告的外观也用）。 */
    public static void writeLook(net.minecraft.network.FriendlyByteBuf buf, Look look) {
        buf.writeByte(look.shape.ordinal());
        buf.writeFloat(look.size);
        buf.writeFloat(look.y);
        buf.writeVarInt(look.ticks);
        buf.writeInt(look.color);
        for (float f : look.params) {
            buf.writeFloat(f);
        }
        buf.writeFloat(look.height);
        buf.writeFloat(look.top);
        buf.writeVarInt(look.textures.size());
        look.textures.forEach((k, v) -> {
            buf.writeUtf(k);
            buf.writeUtf(v);
        });
        buf.writeVarInt(look.uniforms.size());
        look.uniforms.forEach((k, v) -> {
            buf.writeUtf(k);
            buf.writeVarInt(v.length);
            for (float f : v) {
                buf.writeFloat(f);
            }
        });
    }

    public static Look readLook(net.minecraft.network.FriendlyByteBuf buf) {
        Shape[] shapes = Shape.values();
        Look look = new Look(shapes[Math.floorMod(buf.readByte(), shapes.length)], buf.readFloat());
        look.y = buf.readFloat();
        look.ticks = buf.readVarInt();
        look.color = buf.readInt();
        for (int i = 0; i < 4; i++) {
            look.params[i] = buf.readFloat();
        }
        look.height = buf.readFloat();
        look.top = buf.readFloat();
        int nt = Math.min(16, buf.readVarInt());
        for (int i = 0; i < nt; i++) {
            look.textures.put(buf.readUtf(), buf.readUtf());
        }
        int nu = Math.min(32, buf.readVarInt());
        for (int i = 0; i < nu; i++) {
            String name = buf.readUtf();
            float[] v = new float[Math.min(16, buf.readVarInt())];
            for (int k = 0; k < v.length; k++) {
                v[k] = buf.readFloat();
            }
            look.uniforms.put(name, v);
        }
        return look;
    }

    /** 引擎用：一份副本（改时长、参数不影响原来的）。 */
    public static Look copyOf(Look l) {
        Look c = new Look(l.shape, l.size);
        c.y = l.y;
        c.ticks = l.ticks;
        c.color = l.color;
        System.arraycopy(l.params, 0, c.params, 0, 4);
        c.height = l.height;
        c.top = l.top;
        c.textures.putAll(l.textures);
        c.uniforms.putAll(l.uniforms);
        return c;
    }

    public static Shape shapeOf(Look l) {
        return l.shape;
    }

    public static float sizeOf(Look l) {
        return l.size;
    }

    public static float yOf(Look l) {
        return l.y;
    }

    public static int ticksOf(Look l) {
        return l.ticks;
    }

    public static int colorOf(Look l) {
        return l.color;
    }

    public static float[] paramsOf(Look l) {
        return l.params;
    }

    public static float heightOf(Look l) {
        return l.height;
    }

    public static float topOf(Look l) {
        return l.top;
    }

    public static java.util.Map<String, String> texturesOf(Look l) {
        return l.textures;
    }

    public static java.util.Map<String, float[]> uniformsOf(Look l) {
        return l.uniforms;
    }
}
