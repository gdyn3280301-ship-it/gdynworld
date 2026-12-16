package visuals;

import net.minecraft.world.phys.Vec3;

/** Run with -ea against the external scene-sequence sources, no Minecraft instance required. */
public final class EffectTrackCheck {
    public static void main(String[] args) {
        var linear = FxCurve.linear(0, -1, .5, 3, 1, 0);
        assert linear.at(-.2) == -1 && linear.at(.25) == 1 && linear.at(2) == 0;
        assert FxCurve.smooth(0,0,1,1).at(.25) == .15625;
        assert FxCurve.argb(0xff00ff00, 0x000000ff, .5) == 0x80008080;
        try { FxCurve.linear(0,0,0,1); throw new AssertionError(); }
        catch (IllegalArgumentException expected) {}
        var axis = new Vec3(1,2,3);
        var ring = FxPattern.ring(axis, t -> 3, t -> t);
        var ball = FxPattern.sphere(t -> 2);
        for (int i = 0; i < 128; i++) {
            double u = FxPattern.sample(i);
            Vec3 p = ring.point(i, u, .3);
            assert Math.abs(p.dot(axis)) < 1e-8 && Math.abs(p.length()-3) < 1e-8;
            assert Math.abs(ball.point(i, u, .4).length()-2) < 1e-8;
        }
        var curve = FxPattern.bezier(Vec3.ZERO, Vec3.ZERO, axis, axis);
        assert curve.point(0,.5,0).equals(axis.scale(.5));
        var budget = new FxPreset.Budget(64,40,60);
        assert budget.count(0,false)==64 && budget.count(20,false)==32;
        assert budget.count(30,true)==8 && budget.count(40,false)==0;
        assert budget.reduce(38,false) && budget.reduce(50,true) && !budget.reduce(55,true);
        var swarm = FxSwarm.spiral(480, 1.6, .035, 0x80e8ff, .42, 5);
        assert swarm.rate() == .42;
        assert FxSwarm.falling(128, 2, .02, 0xffffff, .7, .4).rate() == -.7;
        try { FxSwarm.falling(128, 4, .02, 0xffffff, .7, .4); throw new AssertionError(); }
        catch (IllegalArgumentException expected) {}
        var history = new FxTrail(3, 2);
        Vec3 camera = new Vec3(29_000_000, 32, 0);
        for (int i=1; i<=5; i++) history.sample(i, camera.add(i,0,2));
        history.sample(5, camera.add(5,0,2));
        assert history.samples() == 3;
        var batch = new com.gaodynasty.gdynworld.api.script.client.MeshFx(camera, 6);
        assert history.append(batch, camera, camera.add(5.5,0,2), .1f, -1);
        assert batch.triangles() == 6 && history.samples() == 3;
        history.sample(6, Vec3.ZERO);
        assert history.samples() == 1;
        history.sample(9, new Vec3(.1,0,0));
        assert history.samples() == 1;
        history.sample(10, null);
        assert history.samples() == 0;
        var track = new EffectTrack();
        Object dimension = new Object();
        track.begin(dimension, 0, 5, clip -> swarm.at(1, 2).install(clip, Vec3.ZERO));
        track.advance(dimension, 60); // expired GPU cue must not access the renderer
        track.close();
        System.out.println("PASS GPU preset bounds, late cue, ribbon batch, resampling and discontinuities");
        var frames = new StringBuilder();
        FxPreset first = (clip, center) -> clip.layer(1, 3, (draw,t) -> frames.append(t));
        FxPreset both = first.and((clip, center) -> clip.layer(2, 3, (draw,t) -> frames.append("B")));
        track.begin(new Object(), 0, 4, clip -> {
            both.install(clip, Vec3.ZERO);
            clip.draw(null, .5);
            clip.draw(null, 2);
            clip.draw(null, 3);
        });
        assert frames.toString().equals("0.5B");
        track.close();
        System.out.println("PASS curves, spatial patterns, budget, compositing and frame timing");
        var second = new EffectTrack();
        var log = new StringBuilder();
        Object world = new Object();
        track.begin(world, 10, 2, clip -> {
            clip.timeline.at(0, () -> log.append("start"));
            clip.timeline.at(1, () -> log.append("+1"));
            clip.onStop(() -> log.append("A"));
            clip.onStop(() -> log.append("B"));
        });
        second.begin(world, 10, 5, clip -> {});
        track.advance(world, 10);
        track.advance(world, 30);
        assert log.toString().equals("start+1") && track.playing();
        track.advance(world, 50);
        track.close();
        assert log.toString().equals("start+1BA") && !track.playing() && second.playing();
        second.advance(new Object(), 11);
        assert !second.playing();

        track.begin(world, 10, 2, clip -> clip.onStop(() -> log.append("C")));
        track.begin(world, 12, 1, clip -> clip.onStop(() -> log.append("D")));
        track.advance(world, 18);
        track.advance(world, 15);
        assert !track.playing() && log.toString().endsWith("CD");
        track.begin(world, 10, 1, clip -> clip.timeline.at(.5, () -> { throw new AssertionError(); }));
        track.advance(world, 40);
        assert !track.playing();

        try {
            track.begin(world, 0, 1, clip -> {
                clip.onStop(() -> log.append("E"));
                clip.onStop(() -> { throw new IllegalArgumentException(); });
                clip.timeline.at(0, () -> { throw new IllegalStateException(); });
            });
            throw new AssertionError();
        } catch (IllegalStateException ex) {
            assert ex.getSuppressed().length == 1;
        }
        assert !track.playing() && log.toString().endsWith("CDE");
        System.out.println("PASS playback, isolation, replacement, cleanup, world switch, rewind, skipped interval, failure");
    }
}
