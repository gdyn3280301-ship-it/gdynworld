package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Sounds;

/**
 * 一直响着的机器声：发动机、螺旋桨。每刻告诉它转多快、出多大力，声音怎么变写在声音事件里（参数 {@code speed}、{@code load}，都是 0～1），停了就不响。
 */
public class HumPart extends BodyPart {
    private final String sound;
    private final double loud;
    private Sounds.Playing playing;
    private double load;

    public HumPart(String sound, double loud) {
        this.sound = sound;
        this.loud = loud;
    }

    /** 每刻调，不用自己做平滑。 */
    public void run(boolean on, double speed, double load) {
        this.load += ((on ? 0.45 + 0.55 * load : 0) - this.load) * 0.2;
        if (this.load < 0.02) {
            if (!on) stop();
            return;
        }
        if (playing == null) {
            if (body() == null) return;
            playing = Sounds.attach(body(), sound).tune(loud, 1);
        }
        playing.param("speed", Math.clamp(speed, 0, 1.15)).param("load", this.load);
    }

    private void stop() {
        if (playing != null) playing.stop();
        playing = null;
        load = 0;
    }

    @Override public void detach(RigidBody body) {
        stop();
    }
}
