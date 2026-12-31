package com.gaodynasty.lordera.creation.profile;

import com.gaodynasty.gdynworld.api.script.Coroutines;
import com.gaodynasty.gdynworld.api.script.ScriptFaults;
import com.gaodynasty.gdynworld.api.script.ScriptProfile;
import com.gaodynasty.gdynworld.internal.co.Signals;
import com.gaodynasty.gdynworld.internal.script.CallbackProfiler;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.*;

@EventBusSubscriber(modid=CreationExpansion.MOD_ID)
public final class ProfilePanel {
    static final String PREFIX="gui.lordera_creation.script_profile.";
    static final int LIMIT=80;
    private static final Map<net.minecraft.server.level.ServerPlayer,Long> LAST=new WeakHashMap<>();
    enum Tab { COST, REUSE, TASKS, SIGNALS, ERRORS }
    record Row(Tab tab,String source,String label,String detail,long a,long b,long c,long d) {
        Row {
            source=limit(source,100);
            label=limit(label,120);
            detail=limit(detail,320);
        }
        private static String limit(String text,int length) {
            if (text==null) return "";
            return text.length()<=length ? text : text.substring(0,length-1)+"…";
        }
    }
    record Snapshot(boolean active,List<Row> rows) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(
                CreationExpansion.MOD_ID,"profile_panel"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }
    @SubscribeEvent static void register(RegisterPayloadHandlersEvent event) {
        StreamCodec<FriendlyByteBuf,Snapshot> codec=StreamCodec.of((b,s)->{
            b.writeBoolean(s.active);
            b.writeVarInt(s.rows.size());
            for (Row r:s.rows) {
                b.writeEnum(r.tab);
                b.writeUtf(r.source,100);
                b.writeUtf(r.label,120);
                b.writeUtf(r.detail,320);
                b.writeLong(r.a); b.writeLong(r.b); b.writeLong(r.c); b.writeLong(r.d);
            }
        },b->{
            boolean running=b.readBoolean();
            int count=b.readVarInt();
            if (count<0 || count>LIMIT*Tab.values().length) throw new IllegalArgumentException("Invalid profile size");
            List<Row> rows=new ArrayList<>(count);
            for (int i=0;i<count;i++) rows.add(new Row(b.readEnum(Tab.class),
                    b.readUtf(100),b.readUtf(120),b.readUtf(320),b.readLong(),b.readLong(),b.readLong(),b.readLong()));
            return new Snapshot(running,List.copyOf(rows));
        });
        event.registrar("1").optional().playToClient(Snapshot.TYPE,codec,
                (packet,ctx)->ctx.enqueueWork(()->ProfileScreen.show(packet)));
    }

    @SubscribeEvent static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("scriptprofile")
                .requires(s->s.hasPermission(2)).then(Commands.literal("panel").requires(s->s.hasPermission(2))
                        .executes(c->send(c.getSource(),false))
                        .then(Commands.literal("sample").executes(c->send(c.getSource(),true))))));
    }
    private static int send(CommandSourceStack src,boolean sample) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player=src.getPlayerOrException();
        if (!player.connection.hasChannel(Snapshot.TYPE)) {
            src.sendFailure(Component.translatable(PREFIX+"missing"));
            return 0;
        }
        long now=System.nanoTime();
        Long last=LAST.get(player);
        if (last!=null && now-last<250_000_000L) return 0;
        LAST.put(player,now);
        if (sample && !CallbackProfiler.sampling()) ScriptProfile.start(15);
        List<Row> rows=new ArrayList<>();
        ScriptProfile.snapshot().stream().limit(LIMIT).forEach(r->rows.add(new Row(Tab.COST,r.source(),
                r.kind()+" "+r.callback(),"",r.calls(),r.nanos(),r.maxNanos(),r.allocatedBytes())));
        ScriptProfile.reuse().stream().limit(LIMIT).forEach(r->rows.add(new Row(Tab.REUSE,r.source(),
                r.kind()+" "+r.callback(),r.metric().name().toLowerCase(Locale.ROOT),r.requests(),r.hits(),0,0)));
        Coroutines.active().stream().sorted(Comparator.comparingLong(Coroutines.Info::runNanos).reversed())
                .limit(LIMIT).forEach(t->rows.add(new Row(Tab.TASKS,t.source(),t.key(),
                        t.dimension()+" "+t.host()+" "+t.status()+" "+t.waiting()+" "+String.join(" <- ",t.stack()),t.ticks(),t.resumes(),t.runNanos(),t.id())));
        Signals.listeners(false).stream().sorted(Comparator.comparingInt(Signals.Listener::count).reversed())
                .limit(LIMIT).forEach(l->rows.add(new Row(Tab.SIGNALS,l.source(),l.signal(),"",l.count(),l.priority(),0,0)));
        ScriptFaults.snapshot().stream().limit(LIMIT).forEach(e->rows.add(new Row(Tab.ERRORS,e.source(),e.callback(),
                e.host()+" "+e.location()+" "+e.detail(),e.count(),0,0,0)));
        PacketDistributor.sendToPlayer(player,new Snapshot(CallbackProfiler.sampling(),List.copyOf(rows)));
        return 1;
    }
}
