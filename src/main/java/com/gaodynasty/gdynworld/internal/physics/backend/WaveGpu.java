package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.gpu.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Server-thread mailbox. The compute thread receives only packed numeric buffers. */
public final class WaveGpu {
    private static final int MAX=4, COUNT=4991, IN=COUNT*40, OUT=COUNT*32;
    static final int[] CELLS=new int[COUNT];
    private static final int[] SLOT=new int[32768];
    static {
        Arrays.fill(SLOT,-1);
        int at=0;
        for (int r=0;r<=15;r++) for (int z=-r;z<=r;z++) for (int y=-r;y<=r;y++) {
            int x=r-Math.abs(z)-Math.abs(y);
            if (x<0) continue;
            int i=16*1057+y*32+z*1024;
            CELLS[at]=i-x;
            SLOT[i-x]=at++;
            if (x!=0) { CELLS[at]=i+x; SLOT[i+x]=at++; }
        }
    }

    private record Task(ServerLevel level,Consumer<ByteBuffer> apply) {}
    private static final List<Task> queue=new ArrayList<>();
    private static ByteBuffer input;
    private static CompletableFuture<ByteBuffer> running;
    private static int submitted;
    private static boolean disabled;
    private static ExecutorService executor;
    private static Device device;
    private static CompletableFuture<ByteBuffer> cooling;
    private static final class Device {
        OpenClKernel cl;
        ByteBuffer compute(ByteBuffer packed,int count) {
            try {
                if (cl==null) cl=new OpenClKernel("pressure",IN,OUT,MAX);
                return cl.compute(packed,count);
            } catch (Exception|LinkageError ex) { throw new CompletionException(ex); }
        }
        void close() { if (cl!=null) cl.close(); }
    }
    private static long batches, delivered, fallback;
    private WaveGpu() {}

    static boolean offer(ServerLevel level,PressureWave wave,double power,boolean cracksOnly,Consumer<ByteBuffer> apply) {
        if (!GdynServerConfig.gpu() || disabled || cooling!=null || running!=null || queue.size()>=MAX
                || !level.getServer().isSameThread() || level.getServer().getLevel(level.dimension())!=level
                || (!level.getServer().isDedicatedServer() && !Gpu.active())) return false;
        if (input==null) input=GpuJob.buffer(IN*MAX);
        for (int i:CELLS) {
            wave.pack(input,i,power,cracksOnly);
            int x=(i&31)-16, y=((i>>>5)&31)-16, z=(i>>>10)-16;
            input.putFloat(Math.abs(x)+Math.abs(y)+Math.abs(z));
            for (int d:PressureWave.OFF) input.putFloat(i+d>=SLOT.length || i+d<0 ? -1 : SLOT[i+d]);
        }
        queue.add(new Task(level,apply));
        return true;
    }

    public static void tick(MinecraftServer server) {
        if (cooling!=null && cooling.isDone()) {
            disabled=cooling.isCompletedExceptionally() || cooling.getNow(null)==null;
            cooling=null;
        }
        if (queue.isEmpty()) return;
        int now=server.getTickCount();
        if (running==null) {
            int count=queue.size();
            ByteBuffer packed=input.flip();
            input=null;
            submitted=now;
            batches++;
            try {
                if (server.isDedicatedServer()) {
                    if (executor==null) executor=Executors.newSingleThreadExecutor(r -> {
                        Thread t=new Thread(r,"LordEra-WaveGPU");
                        t.setDaemon(true);
                        return t;
                    });
                    if (device==null) device=new Device();
                    Device owner=device;
                    running=CompletableFuture.supplyAsync(() -> owner.compute(packed,count),executor);
                } else {
                    var job=new GpuJob("pressure",count,count).input(0,packed).output(1,OUT*count)
                            .cpu(j -> new ByteBuffer[0]);
                    running=Gpu.run(job).thenApply(result -> result.length==1 ? result[0] : null);
                }
                return;
            } catch (RuntimeException ex) {
                running=CompletableFuture.failedFuture(ex);
            }
        }
        ByteBuffer data=null;
        if (running.isDone()) {
            try { data=running.join(); }
            catch (RuntimeException e) { com.mojang.logging.LogUtils.getLogger().warn("Wave GPU failed",e); }
            if (data==null || data.remaining()!=OUT*queue.size()) { disabled=true; data=null; }
        } else if (now-submitted<3) return;
        else {
            // Never wait for driver initialization or queue congestion on the game thread.
            cooling=running;
        }
        var tasks=List.copyOf(queue);
        queue.clear();
        running=null;
        for (int i=0;i<tasks.size();i++) {
            Task task=tasks.get(i);
            if (server.getLevel(task.level.dimension())!=task.level) continue;
            try {
                ByteBuffer result=data==null ? null : data.slice(i*OUT+OUT/2,OUT/2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                task.apply.accept(result);
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("Wave completion failed",e);
            }
        }
    }

    static void record(boolean ok) { if (ok) delivered++; else fallback++; }
    public static String summary() {
        return batches==0 ? "" : " waves: batches="+batches+" gpu="+delivered+" fallback="+fallback+
                (disabled ? " disabled" : "");
    }

    public static void stop() {
        queue.clear();
        input=null;
        running=null;
        cooling=null;
        disabled=false;
        batches=delivered=fallback=0;
        if (executor!=null) {
            if (device!=null) executor.execute(device::close);
            device=null;
            executor.shutdown();
            executor=null;
        }
    }
}
