package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import java.util.ArrayList;

public final class GlbObserverCheck {
    public static void main(String[] args) {
        var lod=new GlbLod("models/test.glb");
        assert lod.tier(lod.order(47*47,1,48,96)[0])==0;
        assert lod.tier(lod.order(48*48,1,48,96)[0])==1;
        assert lod.tier(lod.order(96*96,1,48,96)[0])==2;
        assert lod.tier(lod.order(96*96,2,48,96)[0])==1;
        for(int i=0;i<3;i++) {
            var paths=lod.order(i);
            assert lod.tier(paths[0])==i;
            assert lod.tier(paths[1])!=i && lod.tier(paths[2])!=i;
        }
        var samples=new ArrayList<GlbAnimation.Sample>();
        var also=new ArrayList<GlbAnimation.Sample>();
        String id="demo:check";
        GlbAnimation.observe(id,(actor,s)->samples.add(s));
        GlbAnimation.observe(id,(actor,s)->also.add(s));
        var p=new GlbModel.Playback();
        p.rate=1;
        p.seconds=.95;
        GlbSamples.publish(id,null,"Walk",1,p,0);
        GlbSamples.publish(id,null,"Walk",1,p,0);
        assert samples.size()==1;
        var next=new GlbModel.Playback();
        next.rate=2;
        next.seconds=1.05;
        GlbSamples.publish(id,null,"Walk",1,next,.1);
        assert samples.getLast().sequence()==samples.getFirst().sequence();
        assert samples.getLast().seconds()==1.05;
        p.action=true;
        p.event=1;
        p.seconds=0;
        GlbSamples.publish(id,null,"Hit",.25,p,.2);
        long first=samples.getLast().sequence();
        p.event=2;
        GlbSamples.publish(id,null,"Hit",.25,p,.3);
        long second=samples.getLast().sequence();
        assert first!=second && samples.size()==4;
        GlbSamples.publish(id,null,"Walk",1,next,.6);
        assert samples.size()==6 && samples.get(4).sequence()==second;
        assert samples.get(4).seconds()==.25 && !samples.get(4).looping();
        assert samples.getLast().looping() && samples.equals(also);
        long before=samples.getLast().sequence();
        GlbSamples.clearPlayers();
        GlbSamples.publish(id,null,"Walk",1,next,.6);
        assert before!=samples.getLast().sequence();
        GlbSamples.clear();
        assert !GlbSamples.wanted(id);
        System.out.println("PASS GLB observer lifecycle, multi-listener, one-shot boundaries, LOD and replay");
    }
}
