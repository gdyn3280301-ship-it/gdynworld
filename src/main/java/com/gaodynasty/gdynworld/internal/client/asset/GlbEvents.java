package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation.Marker;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation.Sample;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** 把采样换成「经过了哪些标记」。渲染时只记下来，客户端刻里再回调。 */
final class GlbEvents implements GlbAnimation.Observer {
    static final int BUDGET=8;
    private static final double MAX_GAP=.5, JUST_STARTED=.15;
    private record Hit(GlbAnimation.Events listener,LivingEntity entity,String clip,String event) {}
    private static final ArrayDeque<Hit> pending=new ArrayDeque<>();

    private final GlbAnimation.Events listener;
    private final Map<LivingEntity,Sample> last=new WeakHashMap<>();
    private final List<String> names=new ArrayList<>();

    GlbEvents(GlbAnimation.Events listener) { this.listener=listener; }

    @Override public void sample(LivingEntity entity,Sample now) {
        names.clear();
        crossed(last.put(entity,now),now,names);
        for(String name:names) if(pending.size()<512) pending.addLast(new Hit(listener,entity,now.clip(),name));
    }

    /** 上一次采样以后、到这一次为止经过的标记，按先后。 */
    static void crossed(Sample before,Sample now,List<String> out) {
        var marks=now.markers();
        if(marks.isEmpty() || !(now.duration()>0)) return;
        boolean same=before!=null && before.sequence()==now.sequence() && before.clip().equals(now.clip())
                && before.duration()==now.duration();
        long first,end=passed(now);
        if(same) {
            if(now.time()-before.time()>MAX_GAP || now.seconds()<=before.seconds()) return;
            first=passed(before);
        } else {
            if(now.seconds()>JUST_STARTED) return;   // 半路才看见的，前面的不补
            first=0;
        }
        for(long i=Math.max(first,end-BUDGET);i<end;i++) out.add(marks.get((int)(i%marks.size())).name());
    }

    /** 从头播到这里一共经过多少个标记，循环的跨圈累加。 */
    private static long passed(Sample s) {
        var marks=s.markers();
        double cycles=s.seconds()/s.duration();
        if(!s.looping() && cycles>=1) return marks.size();   // 播完了，不算又从头开始
        long whole=(long)cycles;
        double part=cycles-whole;
        int n=0;
        while(n<marks.size() && marks.get(n).at()<=part) n++;
        return whole*marks.size()+n;
    }

    static void flush() {
        for(int n=pending.size();n>0;n--) {
            var hit=pending.pollFirst();
            if(hit==null) return;
            if(hit.entity.isRemoved()) continue;
            try { hit.listener.at(hit.entity,hit.clip,hit.event); }
            catch(RuntimeException ex) {
                pending.removeIf(h->h.listener==hit.listener);
                GlbSamples.drop(hit.listener);
                com.mojang.logging.LogUtils.getLogger().error("Disabled GLB event listener",ex);
            }
        }
    }

    static void clear() { pending.clear(); }
    boolean serves(GlbAnimation.Events other) { return listener==other; }
}
