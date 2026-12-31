package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.asset.GlbBloom;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import java.util.*;
import com.gaodynasty.gdynworld.api.render.RenderMetrics;
import static com.gaodynasty.gdynworld.internal.client.fx.RenderTimers.Stage;

/** Counts our own submissions only. Script times cover Java callbacks, not deferred draws. */
public final class RenderProfile {
    private static final String KEY="gui.gdynworld.render_profile.";
    private static RenderTimers timers;
    static final AdaptiveBudget budget=new AdaptiveBudget();
    private static boolean visible;
    private static int worldId,refreshRate;
    private static long refresh,refreshDisplay;
    private static int frames,draws,particles,blits,views,hits,candidates,selected;
    private static final Map<String,long[]> scripts=new HashMap<>();
    private static final List<Row> rows=new ArrayList<>();
    private record Row(String label,String value,int color) {}
    private static final int GOLD=0xffefc77f, WHITE=0xffe2e8ef, MUTED=0xffaab7c8;

    /** 跑分时把每一帧的数交出去。 */
    public interface Tap {
        void time(String name, double ms);
        /** 前面报的都是同一帧的。 */
        void frame();
    }
    private static Tap tap;

    private RenderProfile() {}

    /** 开始或（给 null）结束交出每一帧的数。只在渲染线程。 */
    public static void capture(Tap to) { tap=to; if(timers!=null) timers.tap=to; }

    private static Map<String,RenderMetrics.Timing> timings = Map.of();

    public static int pressure() { return budget.level(); }

    public static RenderMetrics metrics() {
        var pool = RenderFrame.targets;
        return new RenderMetrics(budget.level(), budget.target(), pool.bytes(), pool.idleBytes(),
                visible && timers != null && timers.gpu(), timings);
    }

    static boolean beginPass(String output, net.minecraft.resources.ResourceLocation shader) {
        return visible && timers.gpu() && timers.beginPass(output == null ? shader.toString() : output);
    }

    static void endPass() { timers.endPass(); }

    public static int lodDistance(int normal) { return budget.lod(normal); }

    static void next() {
        boolean profile=GdynClientConfig.renderProfile() || tap!=null;
        boolean auto=GdynClientConfig.autoBudget() && com.gaodynasty.gdynworld.internal.client.RenderMode.custom();
        if(!profile && !auto) {
            if(timers!=null) release();
            return;
        }
        if(timers==null) { timers=new RenderTimers(RenderTimers.supported()); timers.tap=tap; }
        long now=System.nanoTime();
        var mc=Minecraft.getInstance();
        int current=System.identityHashCode(mc.level);
        if(worldId!=current || profile!=visible) {
            timings = Map.of();
            if(worldId!=current) budget.reset();
            worldId=current;
            visible=profile;
            rows.clear();
            reset();
            refresh=refreshDisplay=0;
            budget.pause();
        }
        timers.next();
        if(!auto) budget.reset();
        else if(mc.isPaused() || !mc.isWindowActive() || mc.screen!=null || mc.getOverlay()!=null) budget.pause();
        else {
            if(now>=refreshDisplay) {
                refreshRate=mc.options.enableVsync().get()?mc.getWindow().getRefreshRate():0;
                refreshDisplay=now+1_000_000_000L;
            }
            int fps=AdaptiveBudget.target(GdynClientConfig.targetFps(),mc.getWindow().getFramerateLimit(),refreshRate);
            budget.frame(now,timers.lastWorld,fps);
        }
        if(now>=refresh) {
            if(visible) snapshot(); else reset();
            refresh=now+500_000_000L;
        }
        frames++;
    }

    static void begin(Stage stage) { if(visible) timers.begin(stage); }
    static void end(Stage stage) { if(visible) timers.end(stage); }
    static void finish() { if(timers!=null) timers.finish(); }
    public static void draw() { if(visible) draws++; }
    static void blit() { if(visible) blits++; }
    static void terrain(boolean cached) {
        if(!visible) return;
        views++;
        if(cached) hits++;
    }
    static void effects(int eligible,int accepted) {
        if(!visible) return;
        candidates+=eligible;
        selected+=accepted;
    }
    static void particles(int n) { if(visible) particles+=n; }
    public static long scriptStart() { return visible?System.nanoTime():0; }
    public static void scriptEnd(String name,long start) {
        if(start==0 || timers==null) return;
        long elapsed=System.nanoTime()-start;
        scripts.computeIfAbsent(name,k->new long[1])[0]+=elapsed;
    }

    private static String fmt(String format,Object... values) { return String.format(Locale.ROOT,format,values); }
    private static String tr(String key,Object... args) { return Component.translatable(KEY+key,args).getString(); }

    private static void snapshot() {
        rows.clear();
        rows.add(new Row(tr(timers.gpu()?"gpu":"cpu"),tr("columns"),GOLD));
        if(budget.target()>0) rows.add(new Row(tr("budget"),tr("level",budget.level(),budget.target()),GOLD));
        if(timers.samples==0) rows.add(new Row(tr("waiting"),"",MUTED));
        else for(var stage:RenderTimers.STAGES) {
            int i=stage.ordinal();
            if(timers.peak[i]==0 && stage!=Stage.WORLD) continue;
            double avg=timers.sum[i]/1e6/timers.samples;
            rows.add(new Row(tr(stage.name().toLowerCase(Locale.ROOT)),
                    fmt("%.2f / %.2f",avg,timers.peak[i]/1e6),stage==Stage.WORLD?GOLD:WHITE));
        }
        var results = new HashMap<String,RenderMetrics.Timing>();
        timers.passes.forEach((name, v) -> results.put(name,
                new RenderMetrics.Timing(v[0]/1e6/v[2], v[1]/1e6, (int)v[2])));
        if(timers.samples>0) for(var stage:RenderTimers.STAGES) {
            int i=stage.ordinal();
            if(timers.peak[i]!=0) results.put("stage:"+stage.name().toLowerCase(Locale.ROOT),new RenderMetrics.Timing(timers.sum[i]/1e6/timers.samples,timers.peak[i]/1e6,timers.samples));
        }
        timings = Map.copyOf(results);
        if (!timings.isEmpty()) {
            rows.add(new Row(tr("passes"), tr("columns"), GOLD));
            timings.entrySet().stream().filter(e->!e.getKey().startsWith("stage:")).sorted((a,b) -> Double.compare(b.getValue().averageMs(), a.getValue().averageMs()))
                    .limit(3).forEach(e -> rows.add(new Row(e.getKey(),
                            fmt("%.2f / %.2f", e.getValue().averageMs(), e.getValue().peakMs()), WHITE)));
        }
        if(frames>0) {
            rows.add(new Row(tr("draws"),fmt("%.0f / %.0f",(double)draws/frames,(double)particles/frames),MUTED));
            if (NpcInstances.instances() > 0)
                rows.add(new Row(tr("npc_instances"), fmt("%d / %d / %d", NpcInstances.instances(),
                        NpcInstances.proxies(), NpcInstances.draws()), MUTED));
            rows.add(new Row(tr("copies"),fmt("%.1f",(double)blits/frames),MUTED));
            if(views>0) rows.add(new Row(tr("reuse"),fmt("%.0f%%",100.0*hits/views),MUTED));
            if(candidates>0) rows.add(new Row(tr("effects_budget"),fmt("%.1f / %.1f",
                    (double)selected/frames,(double)candidates/frames),selected<candidates?GOLD:MUTED));
            long bytes=RenderFrame.bytes()+GlbBloom.bytes()+WorldExposure.bytes()+TerrainViews.bytes();
            rows.add(new Row(tr("memory"),fmt("%.1f MiB",bytes/1048576.0),MUTED));
            if(timers.skipped>0) rows.add(new Row(tr("skipped"),Integer.toString(timers.skipped),MUTED));
            if(!scripts.isEmpty()) {
                rows.add(new Row(tr("scripts"),tr("per_frame"),GOLD));
                scripts.entrySet().stream().sorted((a,b)->Long.compare(b.getValue()[0],a.getValue()[0]))
                        .limit(3).forEach(e->rows.add(new Row(e.getKey(),fmt("%.3f",e.getValue()[0]/1e6/frames),WHITE)));
            }
        }
        reset();
    }

    private static void reset() {
        timers.reset();
        frames=draws=particles=blits=views=hits=candidates=selected=0;
        scripts.clear();
    }

    static void hud(GuiGraphics g) {
        if(!visible) return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.options.hideGui || mc.screen!=null || mc.getDebugOverlay().showDebugScreen()) return;
        var font=mc.font;
        int width=Math.min(195,g.guiWidth()-10),line=font.lineHeight+2;
        int count=Math.min(rows.size(),(g.guiHeight()-16)/line);
        if(width<105 || count<1) return;
        int left=g.guiWidth()-width-5;
        g.fill(left,5,left+width,11+count*line,0xd012171f);
        g.fill(left,5,left+2,11+count*line,GOLD);
        for(int i=0;i<count;i++) {
            Row row=rows.get(i);
            int right=left+width-5-font.width(row.value),y=9+i*line;
            g.drawString(font,font.plainSubstrByWidth(row.label,Math.max(0,right-left-12)),left+6,y,row.color,false);
            g.drawString(font,row.value,right,y,row.color,false);
        }
    }

    static void release() {
        if(timers==null) return;
        reset();
        timers.close();
        timings = Map.of();
        timers=null;
        visible=false;
        budget.reset();
        rows.clear();
        refresh=0;
    }
}
