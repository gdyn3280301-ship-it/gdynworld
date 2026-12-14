package com.gaodynasty.lordera.creation.agent.server;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

/** Serialized on the proxy worker. Persist the full reservation before any HTTP traffic. */
public final class QuotaManager {
    private static final Gson GSON = new Gson();
    private final Path file;
    private final Deque<Long> minute = new ArrayDeque<>();
    private static final class Daily {
        String day = LocalDate.now().toString();
        Map<UUID,Integer> requests = new HashMap<>();
        Map<UUID,Long> tokens = new HashMap<>();
        long total;
    }
    public QuotaManager(Path root) { file=root.resolve("config/lordera_agent_usage.json"); }

    private Daily load() throws IOException {
        if (Files.notExists(file)) return new Daily();
        Daily d=GSON.fromJson(Files.readString(file),Daily.class);
        if (d==null || d.day==null || d.requests==null || d.tokens==null || d.total<0) throw new IOException();
        return LocalDate.now().toString().equals(d.day) ? d : new Daily();
    }
    private void save(Daily d) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp=Files.createTempFile(file.getParent(),".agent-",".tmp");
        try {
            Files.writeString(tmp,GSON.toJson(d));
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } finally { Files.deleteIfExists(tmp); }
    }
    public record Limits(int rpm,int requests,int playerTokens,int serverTokens) {}
    public record Ticket(UUID player,String day,int reserved) {}

    public synchronized Ticket reserve(UUID id,Limits limits,int amount) throws IOException {
        long now=System.nanoTime();
        while (!minute.isEmpty() && now-minute.getFirst()>=60_000_000_000L) minute.removeFirst();
        if (minute.size()>=limits.rpm || amount<=0) return null;
        var d=load();
        if (d.requests.getOrDefault(id,0)>=limits.requests || d.total+amount>limits.serverTokens
                || d.tokens.getOrDefault(id,0L)+amount>limits.playerTokens) return null;
        d.requests.merge(id,1,Integer::sum);
        d.tokens.merge(id,(long)amount,Long::sum);
        d.total+=amount;
        save(d);
        minute.addLast(now);
        return new Ticket(id,d.day,amount);
    }

    public synchronized void settle(Ticket ticket,int actual) throws IOException {
        if (actual<=0) return;
        var d=load();
        if (!ticket.day.equals(d.day)) return;
        long adjustment=(long)actual-ticket.reserved;
        d.total+=adjustment;
        d.tokens.merge(ticket.player,adjustment,Long::sum);
        save(d);
    }
}
