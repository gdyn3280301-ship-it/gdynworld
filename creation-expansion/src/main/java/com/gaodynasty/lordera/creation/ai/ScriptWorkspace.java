package com.gaodynasty.lordera.creation.ai;


import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/** Read-only references explicitly supplied by the player, never by model output. */
final class ScriptWorkspace {
    private static final Pattern REF = Pattern.compile("(?<!\\S)@?((?:server_scripts|client_scripts)/[^\\s]+\\.java|https://[^\\s]+)");
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(4)).build();

    static String references(String input,com.gaodynasty.lordera.creation.sync.OpSyncSandbox box) {
        var context=new StringBuilder();
        var refs = REF.matcher(input);
        for (int i = 0; i < 3 && refs.find(); i++) {
            String ref = refs.group(1);
            context.append("\n--- ").append(ref).append(" ---\n");
            try {
                String data = ref.startsWith("https://") ? web(ref)
                        : box.read(ref);
                context.append(data, 0, Math.min(8000, data.length()));
                if (data.length() > 8000) context.append("\n[truncated]");
            } catch (Exception ignored) {
                context.append("[unavailable]");
            }
        }
        return context.toString();
    }

    private static String web(String ref) throws Exception {
        var uri = URI.create(ref);
        if (!Set.of("docs.neoforged.net", "minecraft.wiki", "zh.minecraft.wiki").contains(uri.getHost())
                || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getQuery() != null) throw new IOException();
        var req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(6)).GET().build();
        var res = HTTP.send(req, HttpResponse.BodyHandlers.ofLines());
        try (var lines = res.body()) {
            if (res.statusCode() != 200) throw new IOException();
            var html = new StringBuilder();
            var it = lines.iterator();
            while (html.length() < 160000 && it.hasNext()) html.append(it.next()).append('\n');
            return html.toString().replaceAll("(?is)<(script|style|nav)\\b[^>]*>.*?</\\1>", " ")
                    .replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
        }
    }

}
