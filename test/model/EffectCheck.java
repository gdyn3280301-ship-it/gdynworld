package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.EffectTimeline;
import java.util.ArrayList;
import java.util.List;

class EffectCheck {
    public static void main(String[] args) {
        var events=new ArrayList<Double>();
        var sequence=new EffectTimeline().at(2,()->events.add(2.0))
                .at(0,()->events.add(0.0)).during(.5,1.5,events::add);
        assert sequence.advance(0);
        assert sequence.advance(0);
        assert sequence.advance(1);
        assert !sequence.advance(3);
        assert events.equals(List.of(0.0,.5,1.0,2.0));
        var cancel=new EffectTimeline();
        cancel.at(0,cancel::stop).at(0,()->{throw new AssertionError();});
        assert !cancel.advance(0);
        var a=new GlbModel.Playback();
        var b=new GlbModel.Playback();
        assert a.swing(0,50)==0;
        assert a.swing(.05,50.4)<0;
        assert b.swing(.05,50.4)==0;
        for(int i=2;i<=40;i++) assert Math.abs(a.swing(i*.05,50.4))<=1;
        assert Math.abs(a.swing(2,50.4))<.001;
        assert a.swing(2.05,80)==0;
        System.out.println("PASS timeline, cancellation, spring isolation, settling and teleport");
    }
}
