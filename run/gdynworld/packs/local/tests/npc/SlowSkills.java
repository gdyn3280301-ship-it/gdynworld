package npc;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.exec.Behavior;

/** 要花 20 刻才做完的建筑技能：按钮、直接调用、定时触发三种入口。只给 {@link BuildingSkillTest} 用。 */
public class SlowSkills extends BuildingScript {
    static final class Work {
        int made, started, stopped, finished, running, most;

        Behavior<BuildingInstance> make() {
            made++;
            return new Behavior<>() {
                private int left;

                @Override public void start(BuildingInstance b) { left = 20; started++; most = Math.max(most, ++running); }
                @Override public Status tick(BuildingInstance b) {
                    if (--left > 0) return Status.RUNNING;
                    finished++;
                    return Status.SUCCESS;
                }
                @Override public void stop(BuildingInstance b) { stopped++; running--; }
                @Override public long body() { return 0; }
            };
        }

        void reset() { made = started = stopped = finished = running = most = 0; }
    }

    static final Work BUTTON = new Work(), CALLED = new Work(), TIMED = new Work();
    static boolean timed;

    @Effect(cooldown = 60)
    public static class Button extends Skill<BuildingInstance> {
        @Override public Behavior<?> task(SkillTarget target) { return BUTTON.make(); }
    }

    @Effect(cooldown = 60)
    public static class Called extends Skill<BuildingInstance> {
        @Override public Behavior<?> task(SkillTarget target) { return CALLED.make(); }
    }

    @Effect(interval = 5, button = false)
    public static class Timed extends Skill<BuildingInstance> {
        @Override public Behavior<?> task(SkillTarget target) { return timed ? TIMED.make() : null; }
    }
}
