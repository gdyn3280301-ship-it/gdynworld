package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;

final class OpSyncState {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter BACKUP_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private OpSyncState() {}

    // Only logical paths and hashes are persisted; no script source or credentials.
    record Ticket(java.util.UUID id, String digest, Map<String, String> edits, boolean pending) {}

    private static Path ticketFile(String server) {
        var player = Minecraft.getInstance().player;
        if (player == null) throw new IllegalStateException("No connected player");
        return stateFile(server).resolveSibling(server + "-" + player.getUUID() + ".transaction");
    }

    static Ticket ticket(String server) throws IOException {
        byte[] bytes = OpSyncFiles.read(ticketFile(server), 512 * 1024);
        if (bytes == null) return null;
        var ticket = JSON.fromJson(new String(bytes, StandardCharsets.UTF_8), Ticket.class);
        if (ticket == null || ticket.id == null || !OpSyncFiles.isHash(ticket.digest) || ticket.edits == null)
            throw new IOException("Invalid OP sync receipt");
        for (var entry : ticket.edits.entrySet()) {
            Key.parse(entry.getKey());
            if (!"-".equals(entry.getValue()) && !OpSyncFiles.isHash(entry.getValue()))
                throw new IOException("Invalid receipt hash");
        }
        return ticket;
    }

    static void saveTicket(String server, Ticket ticket) throws IOException {
        OpSyncFiles.write(ticketFile(server), JSON.toJson(ticket).getBytes(StandardCharsets.UTF_8));
    }

    record Baseline(int baseRev, Map<String, String> hashes) {
        String hash(Key key) { return hashes.get(key.toString()); }
    }

    static Path mirror() {
        return OpSyncFiles.gameRoot().resolve("op_sync");
    }

    static Path backupFolder() throws IOException {
        Path backups = mirror().resolve(".backup");
        OpSyncFiles.check(backups, true);
        String name = BACKUP_TIME.format(LocalDateTime.now());
        Path folder = backups.resolve(name);
        for (int i = 2; OpSyncFiles.check(folder, true); i++) folder = backups.resolve(name + "-" + i);
        return folder;
    }

    static String serverKey(Minecraft minecraft) {
        if (minecraft.hasSingleplayerServer()) return "local";
        var server = minecraft.getCurrentServer();
        if (server == null) return null;
        return OpSyncFiles.hash(server.ip.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8)).substring(0, 16);
    }

    private static Path stateFile(String server) {
        if (!server.equals("local") && !server.matches("[a-f0-9]{16}")) throw new IllegalArgumentException("Invalid server key");
        return mirror().resolve(".sync_state").resolve(server + ".json");
    }

    static Baseline load(String server) throws IOException {
        byte[] bytes = OpSyncFiles.read(stateFile(server), 4 * 1024 * 1024);
        if (bytes == null) return new Baseline(0, Map.of());
        var baseline = JSON.fromJson(new String(bytes, StandardCharsets.UTF_8), Baseline.class);
        if (baseline == null || baseline.baseRev() < 0 || baseline.hashes() == null || baseline.hashes().size() > OpSyncFiles.MAX_FILES) {
            throw new IOException("Invalid OP sync baseline");
        }
        for (var e : baseline.hashes().entrySet()) {
            Key.parse(e.getKey());
            if (!OpSyncFiles.isHash(e.getValue())) throw new IOException("Invalid baseline hash for " + e.getKey());
        }
        return baseline;
    }

    static void save(String server, int revision, Map<String, String> hashes) throws IOException {
        if (hashes.size() > OpSyncFiles.MAX_FILES) throw new IOException("Too many files in sync baseline");
        var baseline = new Baseline(revision, new TreeMap<>(hashes));
        OpSyncFiles.write(stateFile(server), JSON.toJson(baseline).getBytes(StandardCharsets.UTF_8));
    }
}
