package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.dimension.ArenaLevels;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * 临时世界（竞技场、副本）：运行中建一个独立维度，用完关掉，世界连同存档文件夹一起删掉。
 * <pre>{@code
 * ServerLevel arena = Arenas.open(Arenas.spec()
 *         .floor(Blocks.BEDROCK, 1).floor(Blocks.SMOOTH_STONE, 1)   // 空的就是虚空
 *         .template("gdynworld:builtin/canteen", new BlockPos(0, 2, 0)) // 可选：放一个结构
 *         .closeWhenEmpty(600));                                      // 没玩家 30 秒自动关
 * Arenas.enter(player, arena, new Vec3(0.5, 2, 0.5));   // 记下来处，关掉时送回去
 * Arenas.enter(npc, arena, new Vec3(8.5, 2, 0.5));      // NPC 同样
 * ...
 * Arenas.close(arena);                                   // 下一刻末尾关
 * }</pre>
 * 所有临时世界共用一个维度类型空位，开多少个都只占一个。世界不存档：关服时全部关掉，开服时清掉崩溃留下的残留。
 * 用 {@link #enter} 进来的实体关掉时回到进来前的位置；其余玩家回主世界出生点；其余实体随世界删掉。
 */
public final class Arenas {
    private Arenas() {}

    public static Spec spec() {
        return new Spec();
    }

    /** 建一个临时世界；维度类型空位占不到或刚占到还要重启时返回 null。 */
    @Nullable
    public static ServerLevel open(Spec spec) {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : ArenaLevels.open(server, spec);
    }

    /** 把实体送进临时世界并记下来处（从另一个临时世界进来时沿用最初的来处）。返回送过去的实体（跨维度会换对象）。 */
    @Nullable
    public static Entity enter(Entity entity, ServerLevel arena, Vec3 pos) {
        return ArenaLevels.enter(entity, arena, pos);
    }

    /** 关掉：在下一个服务器刻末尾送人回去、卸世界、删文件夹。 */
    public static void close(ServerLevel arena) {
        ArenaLevels.close(arena);
    }

    public static boolean isArena(Level level) {
        return ArenaLevels.isArena(level);
    }

    public static Collection<ServerLevel> all() {
        return ArenaLevels.all();
    }

    public record Layer(Block block, int height) {}

    public static final class Spec {
        private final List<Layer> layers = new ArrayList<>();
        @Nullable private String biome;
        @Nullable private String template;
        private BlockPos templateAt = BlockPos.ZERO;
        private int closeWhenEmpty = -1;
        @Nullable private Consumer<ServerLevel> onClose;

        private Spec() {}

        /** 从最底下（y = -64）往上叠一层；一层都不写就是虚空。 */
        public Spec floor(Block block, int height) {
            layers.add(new Layer(block, Math.max(1, height)));
            return this;
        }

        /** 生物群系 ID，默认 {@code minecraft:the_void}。 */
        public Spec biome(String id) {
            this.biome = id;
            return this;
        }

        /** 建好后放一个原版结构模板（{@code data/<ns>/structure/} 下的 .nbt，内置蓝图也在这里）。 */
        public Spec template(String id, BlockPos at) {
            this.template = id;
            this.templateAt = at.immutable();
            return this;
        }

        /** 没有玩家持续多少刻后自动关；默认不自动关。 */
        public Spec closeWhenEmpty(int ticks) {
            this.closeWhenEmpty = Math.max(0, ticks);
            return this;
        }

        /** 关掉前调一次（还没送人回去），可以发奖励、记成绩。 */
        public Spec onClose(Consumer<ServerLevel> callback) {
            this.onClose = callback;
            return this;
        }

        public List<Layer> layers() {
            return List.copyOf(layers);
        }

        @Nullable
        public String biome() {
            return biome;
        }

        @Nullable
        public String template() {
            return template;
        }

        public BlockPos templateAt() {
            return templateAt;
        }

        public int closeWhenEmpty() {
            return closeWhenEmpty;
        }

        @Nullable
        public Consumer<ServerLevel> onClose() {
            return onClose;
        }
    }
}
