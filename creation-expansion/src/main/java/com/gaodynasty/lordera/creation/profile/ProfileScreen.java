package com.gaodynasty.lordera.creation.profile;

import com.gaodynasty.lordera.creation.profile.ProfilePanel.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;

final class ProfileScreen extends Screen {
    private Snapshot snapshot;
    private Tab tab=Tab.COST;
    private EditBox filter;
    private final List<Row> visible=new ArrayList<>();
    private final Map<String,Long> baseline=new HashMap<>();
    private int offset;
    private Button sample,pin;

    static void show(Snapshot data) {
        Minecraft mc=Minecraft.getInstance();
        if (mc.level==null) return;
        if (mc.screen instanceof ProfileScreen screen) {
            screen.snapshot=data;
            screen.refresh();
        } else mc.setScreen(new ProfileScreen(data));
    }
    private static Component text(String key,Object... args) {
        return Component.translatable(ProfilePanel.PREFIX+key,args);
    }
    private ProfileScreen(Snapshot data) { super(text("title")); snapshot=data; }
    @Override public boolean isPauseScreen() { return false; }

    private Button button(int x,int y,int w,Component name,Runnable action) {
        return addRenderableWidget(Button.builder(name,b->action.run()).bounds(x,y,w,18).build());
    }
    private void request(boolean start) {
        var connection=minecraft.getConnection();
        if (connection!=null) connection.sendCommand("lordera scriptprofile panel"+(start?" sample":""));
    }
    @Override protected void init() {
        String value=filter==null?"":filter.getValue();
        int w=(width-20)/5;
        for (Tab t:Tab.values()) button(10+t.ordinal()*w,25,w-1,text(t.name().toLowerCase(Locale.ROOT)),
                ()->{tab=t; offset=0; refresh();});
        filter=addRenderableWidget(new EditBox(font,11,49,width-231,16,text("filter")));
        filter.setHint(text("filter"));
        filter.setValue(value);
        filter.setResponder(v->{offset=0; refresh();});
        sample=button(width-214,48,76,text("sample"),()->request(true));
        button(width-136,48,55,text("refresh"),()->request(false));
        pin=button(width-79,48,69,text("pin"),()->{
            if (!baseline.isEmpty()) baseline.clear();
            else for (Row row:snapshot.rows()) if (row.tab()==Tab.COST) baseline.put(key(row),row.b());
            refresh();
        });
        refresh();
    }
    private static String key(Row row) { return row.source()+"|"+row.label(); }
    private int capacity() { return Math.max(1,(height-96)/26); }
    private void refresh() {
        String search=filter.getValue().toLowerCase(Locale.ROOT);
        visible.clear();
        for (Row r:snapshot.rows()) if (r.tab()==tab &&
                (r.source()+" "+r.label()+" "+r.detail()).toLowerCase(Locale.ROOT).contains(search)) visible.add(r);
        offset=Math.clamp(offset,0,Math.max(0,visible.size()-capacity()));
        sample.active=!snapshot.active();
        pin.active=!baseline.isEmpty() || (!snapshot.active() && snapshot.rows().stream().anyMatch(r->r.tab()==Tab.COST));
        pin.setMessage(text(baseline.isEmpty()?"pin":"unpin"));
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        offset=Math.clamp(offset-(int)Math.signum(dy),0,Math.max(0,visible.size()-capacity()));
        return true;
    }
    private static String ms(long nanos) { return String.format(Locale.ROOT,"%.3f",nanos/1e6); }
    private Component summary(Row r) {
        return switch (r.tab()) {
            case COST -> {
                Long before=baseline.get(key(r));
                var result=Component.translatable(ProfilePanel.PREFIX+"timing",ms(r.b()),r.a(),ms(r.c()),
                        r.d()<0?"—":Long.toString(r.d()));
                if (before!=null) result.append(text("delta",ms(r.b()-before)));
                yield result;
            }
            case REUSE -> text("hits",Component.translatable("message.gdynworld.profile_metric."+r.detail()),
                    r.b(),r.a(),Math.round(100d*r.b()/Math.max(1,r.a())));
            case TASKS -> text("task",r.d(),r.a(),r.b(),ms(r.c()));
            case SIGNALS -> text("signal",r.a(),r.b());
            case ERRORS -> text("error",r.a(),r.detail());
        };
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        super.render(g,mx,my,partial);
        g.drawString(font,title,10,9,0xFFE8F3FF);
        var status=text(snapshot.active()?"running":"snapshot");
        g.drawString(font,status,width-10-font.width(status),9,0xFF81E6C7);
        int w=(width-20)/5;
        g.fill(10+w*tab.ordinal(),42,9+w*(tab.ordinal()+1),44,0xFF69D5FC);
        int end=Math.min(visible.size(),offset+capacity());
        long peak=1;
        if (tab==Tab.COST && !visible.isEmpty()) peak=Math.max(1,visible.get(0).b());
        Component tip=null;
        for (int i=offset;i<end;i++) {
            Row r=visible.get(i);
            int y=72+(i-offset)*26;
            boolean hover=mx>=10 && mx<width-10 && my>=y && my<y+25;
            g.fill(10,y,width-10,y+25,hover?0xEA273B50:0xDB101A27);
            if (tab==Tab.COST) g.fill(10,y+24,10+(int)((width-20)*(double)r.b()/peak),y+25,0xFF50BDDB);
            String title=r.source()+"  /  "+r.label();
            Component info=summary(r);
            g.drawString(font,font.plainSubstrByWidth(title,width-32),15,y+3,0xFFE6F0FF);
            g.drawString(font,font.plainSubstrByWidth(info.getString(),width-32),15,y+14,
                    tab==Tab.ERRORS?0xFFFFA18D:0xFF92D9C6);
            if (hover) tip=Component.literal(title+"\n").append(info)
                    .append(tab==Tab.TASKS?"\n"+r.detail():"");
        }
        if (visible.isEmpty()) g.drawCenteredString(font,text("empty"),width/2,87,0xFFD9E3EE);
        g.drawString(font,text("footer",end,visible.size(),ProfilePanel.LIMIT),10,height-15,0xFFBACADA);
        if (tip!=null) g.renderTooltip(font,font.split(tip,Math.min(330,width-40)),mx,my);
    }
}
