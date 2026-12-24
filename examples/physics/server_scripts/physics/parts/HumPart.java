package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Sounds;

/** 一直响着的机器声：发动机、螺旋桨。每刻告诉它转多快、出多大力，音调和音量跟着变，停了就不响。 */
public class HumPart extends BodyPart {
    private final String sound;
    private final double loud;
    private long loop;
    private double speed, load;

    public HumPart(String sound, double loud) {
        this.sound = sound;
        this.loud = loud;
    }

    /** {@code speed} 转得多快、{@code load} 出多大力，都是 0～1，慢慢跟上去。每刻调。 */
    public void run(boolean on, double speed, double load) {
        this.speed += (speed - this.speed) * 0.12;
        this.load += ((on ? 0.45 + 0.55 * load : 0) - this.load) * 0.2;
        boolean quiet = this.load < 0.02;
        if (loop == 0) {
            if (quiet || body() == null) return;
            loop = Sounds.loop(body(), sound, 0.01F, pitch());
        }
        if (quiet && !on) stop();
        else Sounds.tune(loop, (float) (this.load * loud), pitch());
    }

    private float pitch() {
        return (float) (0.55 + 1.25 * Math.clamp(speed, 0, 1.15));
    }

    private void stop() {
        if (loop != 0 && body() != null) Sounds.stop(body().level(), loop);
        loop = 0;
        load = 0;
    }

    @Override public void detach(RigidBody body) {
        if (loop != 0) Sounds.stop(body.level(), loop);
        loop = 0;
    }
}
