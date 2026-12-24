package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import java.util.ArrayList;

public final class GlbObserverCheck {
    private static final java.util.List<GlbAnimation.Marker> MARKS=java.util.List.of(
            new GlbAnimation.Marker("start",0),new GlbAnimation.Marker("left",.2),new GlbAnimation.Marker("right",.7));
    private static GlbAnimation.Sample last;

    private static void expect(double seconds,boolean loop,long sequence,double time,String... want) {
        var now=new GlbAnimation.Sample("Walk",seconds,1,1,loop,sequence,time,MARKS);
        var out=new ArrayList<String>();
        GlbEvents.crossed(last,now,out);
        last=now;
        assert out.equals(java.util.List.of(want)):seconds+" "+out;
    }

    private static void events() {
        expect(0,true,1,0,"start");
        expect(.2,true,1,.1,"left");
        expect(.2,true,1,.2);                          // 暂停
        expect(1.3,true,1,.3,"right","start","left");  // 变快，跨过一圈
        expect(5.8,true,1,.4,"left","right","start","left","right","start","left","right");   // 跳太多，只补最近 8 个
        expect(6.3,true,1,2);                          // 离开画面太久
        expect(6.8,true,1,2.1,"right");
        expect(.6,true,2,2.2);                         // 半路才看见
        expect(0,false,3,2.3,"start");
        expect(4,false,3,2.4,"left","right");          // 单次动作一下跳过末尾
        expect(5,false,3,2.5);
    }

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
        GlbSamples.publish(id,null,"Walk",1,java.util.List.of(),p,0);
        GlbSamples.publish(id,null,"Walk",1,java.util.List.of(),p,0);
        assert samples.size()==1;
        var next=new GlbModel.Playback();
        next.rate=2;
        next.seconds=1.05;
        GlbSamples.publish(id,null,"Walk",1,java.util.List.of(),next,.1);
        assert samples.getLast().sequence()==samples.getFirst().sequence();
        assert samples.getLast().seconds()==1.05;
        p.action=true;
        p.event=1;
        p.seconds=0;
        GlbSamples.publish(id,null,"Hit",.25,java.util.List.of(),p,.2);
        long first=samples.getLast().sequence();
        p.event=2;
        GlbSamples.publish(id,null,"Hit",.25,java.util.List.of(),p,.3);
        long second=samples.getLast().sequence();
        assert first!=second && samples.size()==4;
        GlbSamples.publish(id,null,"Walk",1,java.util.List.of(),next,.6);
        assert samples.size()==6 && samples.get(4).sequence()==second;
        assert samples.get(4).seconds()==.25 && !samples.get(4).looping();
        assert samples.getLast().looping() && samples.equals(also);
        long before=samples.getLast().sequence();
        GlbSamples.clearPlayers();
        GlbSamples.publish(id,null,"Walk",1,java.util.List.of(),next,.6);
        assert before!=samples.getLast().sequence();
        GlbSamples.clear();
        assert !GlbSamples.wanted(id);
        events();
        System.out.println("PASS GLB marker events: speed, wrap, skipped frames, restart, pause, one-shot end");
        System.out.println("PASS GLB observer lifecycle, multi-listener, one-shot boundaries, LOD and replay");
    }
}
