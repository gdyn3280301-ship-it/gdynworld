package com.gaodynasty.lordera.creation.sync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Inert JSON envelopes, never extracted into live script directories or compiled by the server. */
public final class SubmissionStore {
    private static final Gson JSON=new GsonBuilder().disableHtmlEscaping().create();
    private static final int LIMIT=1024*1024;
    public record Submission(String title,String description,Map<String,String> files) {}
    private record Envelope(UUID author,Submission submission) {}

    public static String encode(OpSyncSandbox box,String title,String description) throws IOException {
        var files=new TreeMap<String,String>();
        for (String file:box.changes()) {
            if (file.endsWith(".java") && !box.validate(file).isEmpty()) throw new IOException();
            String data=box.after(file);
            if (file.startsWith("server_scripts/lang/") && box.before(file)!=null) {
                var before=com.google.gson.JsonParser.parseString(box.before(file)).getAsJsonObject();
                var after=com.google.gson.JsonParser.parseString(data).getAsJsonObject();
                before.keySet().forEach(after::remove);
                data=after.toString();
            }
            files.put(file,data);
        }
        String encoded=JSON.toJson(new Submission(title,description,files));
        if (encoded.getBytes(UTF_8).length>LIMIT-2048) throw new IOException();
        return encoded;
    }

    private static Submission decode(String data) throws IOException {
        if (data.getBytes(UTF_8).length>LIMIT) throw new IOException();
        var s=JSON.fromJson(data,Submission.class);
        if (s.title.length()>128 || s.description.length()>4096 || s.files.isEmpty() || s.files.size()>24) throw new IOException();
        for (var e:s.files.entrySet()) {
            OpSyncSandbox.validateName(e.getKey(),false);
            OpSyncSandbox.checkText(e.getKey(),e.getValue());
            if (e.getKey().matches(".+\\.(ogg|png)")) throw new IOException();
        }
        return s;
    }

    public static OpSyncSandbox review(String key,String data) throws IOException {
        var box=OpSyncSandbox.open(key);
        for (var entry:decode(data).files.entrySet()) {
            String file=entry.getKey();
            if (file.startsWith("server_scripts/lang/"))
                box.language(file.substring("server_scripts/lang/".length(),file.length()-5),
                        com.google.gson.JsonParser.parseString(entry.getValue()).getAsJsonObject());
            else box.write(file,entry.getValue());
        }
        if (box.changes().isEmpty()) throw new IOException();
        return box;
    }

    public static synchronized String process(Path server,UUID player,String op,UUID id,String payload) throws IOException {
        Path dir=server.resolve("gdynworld/agent_submissions");
        OpSyncFiles.check(dir,true);
        Files.createDirectories(dir);
        if (op.equals("submit")) {
            var s=decode(payload);
            try (var files=Files.list(dir)) {
                var paths=files.filter(p->p.toString().endsWith(".json")).limit(256).toList();
                if (paths.size()>=256 || paths.stream().filter(p->p.getFileName().toString().startsWith(player+"_")).count()>=5)
                    throw new IOException();
            }
            var ticket=UUID.randomUUID();
            byte[] content=JSON.toJson(new Envelope(player,s)).getBytes(UTF_8);
            if (content.length>LIMIT) throw new IOException();
            OpSyncFiles.write(dir.resolve(player+"_"+ticket+".json"),content);
            return ticket.toString();
        }
        try (var files=Files.list(dir)) {
            var paths=files.filter(p->p.getFileName().toString().matches("[a-f0-9-]{36}_[a-f0-9-]{36}\\.json")).limit(256).toList();
            if (op.equals("queue")) return String.join("\n",paths.stream().map(p->p.getFileName().toString().substring(37,73)).toList());
            for (var file:paths) if (file.getFileName().toString().endsWith("_"+id+".json")) {
                if (op.equals("archive")) {
                    OpSyncFiles.check(file,false);
                    Path archive=dir.resolve("archive");
                    OpSyncFiles.check(archive,true);
                    Files.createDirectories(archive);
                    Files.move(file,archive.resolve(file.getFileName()),StandardCopyOption.ATOMIC_MOVE);
                    return id.toString();
                }
                if (op.equals("review")) return JSON.toJson(JSON.fromJson(new String(OpSyncFiles.read(file,LIMIT),UTF_8),Envelope.class).submission);
            }
        }
        throw new IOException();
    }
}
