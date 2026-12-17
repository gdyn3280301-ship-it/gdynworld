package demo;

import com.gaodynasty.gdynworld.api.script.Arenas;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 临时竞技场示例（挂到玩家，默认不启用）。技能「决斗」：准星指着一个单位放，开一个新的竞技场把你们俩送进去；
 * 在竞技场里再放一次就关掉，所有人回到进来前的位置，世界和文件夹删掉。没人时 30 秒自动关。
 */
public final class ArenaDemo extends PlayerScript {
    @Effect(target = TargetType.UNIT, cooldown = 40)
    public static class Duel extends Skill<ServerPlayer> {
        @Override
        public com.gaodynasty.gdynworld.internal.exec.Behavior<ServerPlayer> task(SkillTarget t) {
            ServerPlayer me = t.actor(ServerPlayer.class);
            if (Arenas.isArena(me.level())) {
                Arenas.close(me.serverLevel());
                return null;
            }
            ServerLevel arena = Arenas.open(Arenas.spec()
                    .floor(Blocks.BEDROCK, 1).floor(Blocks.SMOOTH_STONE, 64)   // 地面在 y = 1
                    .closeWhenEmpty(600)
                    .onClose(level -> me.sendSystemMessage(Component.translatable("message.demo.arena_closed"))));
            if (arena == null) {
                return null;
            }
            // 四根石英柱当边界
            for (int x : new int[] {-12, 12}) {
                for (int z : new int[] {-12, 12}) {
                    for (int y = 1; y < 5; y++) {
                        arena.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.QUARTZ_PILLAR.defaultBlockState());
                    }
                }
            }
            if (t.entity() != null && t.entity() != me) {
                Arenas.enter(t.entity(), arena, new Vec3(6.5, 1, 0.5));
            }
            Arenas.enter(me, arena, new Vec3(-6.5, 1, 0.5));
            return null;
        }
    }
}
