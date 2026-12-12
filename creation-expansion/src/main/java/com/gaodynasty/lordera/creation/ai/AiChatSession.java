package com.gaodynasty.lordera.creation.ai;

import com.gaodynasty.lordera.creation.ai.AiClient.ChatMessage;
import com.gaodynasty.lordera.creation.ai.AiClient.ChatRequest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** One local transcript, owned by the client thread. Failed and invalidated turns never enter history. */
public final class AiChatSession {
    private static final int HISTORY_LIMIT = 20;
    private final ArrayDeque<ChatMessage> history = new ArrayDeque<>();
    private final AtomicBoolean busy = new AtomicBoolean();
    private long generation;
    private AiProvider provider;
    private String baseUrl;
    private String model;

    record Turn(long generation, ChatMessage question, ChatRequest request) {}

    public int rounds() { return history.size() / 2; }

    public void clear() {
        generation++;
        history.clear();
        busy.set(false);
    }

    void select(AiConfig config) {
        // Never forward old messages to another endpoint after the player changes providers.
        if (provider != config.provider || !config.resolvedBaseUrl().equals(baseUrl)
                || !config.resolvedModel().equals(model)) {
            clear();
            provider = config.provider;
            baseUrl = config.resolvedBaseUrl();
            model = config.resolvedModel();
        }
    }

    Turn begin(AiConfig config, String question, String system) {
        select(config);
        if (!busy.compareAndSet(false,true)) return null;
        var messages = new ArrayList<ChatMessage>(HISTORY_LIMIT + 2);
        if (config.includeApiContext) messages.add(new ChatMessage("system",system));
        messages.addAll(history);
        var user = new ChatMessage("user",question);
        messages.add(user);
        return new Turn(++generation,user,new ChatRequest(messages));
    }

    boolean finish(Turn turn, String reply) {
        if (turn.generation() != generation || !busy.compareAndSet(true,false)) return false;
        if (reply != null && !reply.isBlank()) {
            history.addLast(turn.question());
            history.addLast(new ChatMessage("assistant",reply));
            while (history.size() > HISTORY_LIMIT) {
                history.removeFirst();
                history.removeFirst();
            }
        }
        return true;
    }
}
