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
    public record Question(String title,java.util.List<String> options,boolean multiple,boolean custom,
                           boolean deletion,java.util.concurrent.CompletableFuture<String> answer) {
        public Question {
            options=java.util.List.copyOf(options);
            if (title.isBlank() || title.length()>500 || options.size()<2 || options.size()>4
                    || options.stream().anyMatch(v->v.isBlank() || v.length()>120)
                    || options.stream().distinct().count()!=options.size()) throw new IllegalArgumentException();
        }
    }
    private final java.util.concurrent.atomic.AtomicReference<Question> waiting=new java.util.concurrent.atomic.AtomicReference<>();
    Question pending() { return waiting.get(); }

    String awaitAnswer(Question card) throws InterruptedException,java.util.concurrent.ExecutionException {
        if (!waiting.compareAndSet(null,card)) throw new IllegalStateException();
        try { return card.answer.get(); }
        finally {
            waiting.compareAndSet(card,null);
            card.answer.cancel(false);
        }
    }
    private long generation;
    private AiProvider provider;
    private String baseUrl;
    private String model;

    record Turn(long generation, ChatMessage question, ChatRequest request) {}

    public int rounds() { return history.size() / 2; }

    java.util.List<ChatMessage> messages() { return java.util.List.copyOf(history); }
    boolean busy() { return busy.get(); }

    boolean current(Turn turn) { return generation == turn.generation() && busy(); }

    void cancel() {
        var card=waiting.getAndSet(null);
        if (card!=null) card.answer.cancel(false);
        generation++;
        busy.set(false);
    }

    boolean matches(AiConfig config) {
        return provider==config.provider && config.resolvedBaseUrl().equals(baseUrl)
                && config.resolvedModel().equals(model);
    }

    void restore(AiConfig config,java.util.List<ChatMessage> messages) {
        select(config);
        history.addAll(messages);
    }

    public void clear() {
        cancel();
        history.clear();
    }

    boolean select(AiConfig config) {
        // Never forward old messages to another endpoint after the player changes providers.
        if (provider != config.provider || !config.resolvedBaseUrl().equals(baseUrl)
                || !config.resolvedModel().equals(model)) {
            clear();
            provider = config.provider;
            baseUrl = config.resolvedBaseUrl();
            model = config.resolvedModel();
            return true;
        }
        return false;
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
        return finish(turn,reply,turn.question().content());
    }

    boolean finish(Turn turn,String reply,String combinedQuestion) {
        return finish(turn,reply,combinedQuestion,java.util.List.of());
    }

    boolean finish(Turn turn,String reply,String combinedQuestion,java.util.List<String> suggestions) {
        if (turn.generation() != generation || !busy.compareAndSet(true,false)) return false;
        if (reply != null && !reply.isBlank()) {
            history.addLast(new ChatMessage("user",combinedQuestion));
            history.addLast(new ChatMessage("assistant",reply,suggestions));
            while (history.size() > HISTORY_LIMIT) {
                history.removeFirst();
                history.removeFirst();
            }
        }
        return true;
    }
}
