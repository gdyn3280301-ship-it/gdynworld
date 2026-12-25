package npc;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 建筑技能返回要做一会儿的节点：按钮、脚本直接调用、定时触发都得真的做完，也能取消。 */
public class BuildingSkillTest extends ScriptTest {
    /** 和玩家点技能按钮走同一个服务端入口。 */
    private static void press(ServerPlayer p, BuildingInstance b, String key) {
        try {
            var run = Class.forName("com.gaodynasty.gdynworld.internal.script.SkillBatch").getDeclaredMethod("run",
                    ServerPlayer.class, String.class, List.class, List.class, SkillTarget.class, String.class);
            run.setAccessible(true);
            run.invoke(null, p, key, List.<Integer>of(), List.<UUID>of(b.id()), null, "");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @Coroutine
    public void delayed(TestSite t) {
        SlowSkills.BUTTON.reset();
        SlowSkills.CALLED.reset();
        SlowSkills.TIMED.reset();
        SlowSkills.timed = false;
        var player = t.player(3, 1, 0);
        BuildingInstance b = Plots.barrel(t, "skills", player.raw().getUUID(), "SlowSkills");
        for (int i = 0; i < 100 && !b.functional(); i++) sleep(2);
        sleep(25);   // 建筑的脚本每秒装一次
        Vec3 at = t.at(0, 1, 0);

        press(player.raw(), b, "SlowSkills.Button");
        press(player.raw(), b, "SlowSkills.Button");   // 还在做：不再来一份
        sleep(30);
        t.expect("button: asked for its work once", SlowSkills.BUTTON.made).is(1);
        t.expect("button: started", SlowSkills.BUTTON.started).is(1);
        t.expect("button: finished", SlowSkills.BUTTON.finished).is(1);
        t.expect("button: cleaned up", SlowSkills.BUTTON.stopped).is(1);
        press(player.raw(), b, "SlowSkills.Button");
        sleep(5);
        t.expect("button: cooling down after it is done", SlowSkills.BUTTON.started).is(1);

        t.expect("call accepted", String.valueOf(Effects.cast(t.level(), b, "SlowSkills.Called", SkillTarget.none(at), true)).equals("null"));
        sleep(30);
        t.expect("call: finished", SlowSkills.CALLED.finished).is(1);
        t.expect("call: now cooling", Effects.cast(t.level(), b, "SlowSkills.Called", SkillTarget.none(at), true) != null);

        SlowSkills.timed = true;
        sleep(70);
        t.expect("timed: finished", SlowSkills.TIMED.finished).between(2, 4);
        t.expect("timed: one at a time", SlowSkills.TIMED.most).is(1);
        while (SlowSkills.TIMED.running == 0) sleep(1);
        SlowSkills.timed = false;
        int before = SlowSkills.TIMED.finished;
        BuildingManager.get(t.level()).remove(b.id());
        t.expect("removed with the building", SlowSkills.TIMED.running).is(0);
        t.expect("and not counted as done", SlowSkills.TIMED.finished).is(before);
        Plots.remove(t, b);
    }
}
