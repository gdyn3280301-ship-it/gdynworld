package com.gaodynasty.lordera.creation.ai;

import net.minecraft.ChatFormatting;
import com.gaodynasty.lordera.creation.sync.OpSyncSandbox;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Client-thread session shared by the workbench and chat commands. All tasks are scoped to an OP sync mirror. */
public final class ClientAgent {
    public record Timeline(List<Component> steps,long millis,String thinking,String body) {}
    public static Timeline lastWork() { return active.lastWork; }
    public static Timeline working() { return active.runner==null ? null : active.runner.timeline(false); }
    public static Timeline timeline(AiClient.ChatMessage message) { return active.timelines.get(message); }

    public static final class Conversation {
        private final java.util.IdentityHashMap<AiClient.ChatMessage,Timeline> timelines=new java.util.IdentityHashMap<>();
        private final AiChatSession session = new AiChatSession();
        private int privateMessages;
        private boolean manualTitle;
        private String draft = "", question = "", title = "";
        private boolean local, applied, saving, review;
        private OpSyncSandbox changes;
        private String serverKey;
        private AgentRunner runner, paused;
        private Timeline lastWork;
        private String details="";
        private Thread worker;
        private final List<AgentAttachment> attachments=new java.util.ArrayList<>();
        private List<AgentAttachment> pendingFiles=List.of();
        private final java.util.IdentityHashMap<AiClient.ChatMessage,List<AgentAttachment>> sent=new java.util.IdentityHashMap<>();

        private void interrupt() {
            if (worker!=null) worker.interrupt();
            worker=null;
            runner=null;
        }
        private Component state = label("idle");

        public String title() { return title.isEmpty() ? label("clear").getString() : title; }
        public void rename(String value) {
            manualTitle=true;
            setName(value);
            persist();
        }
        private void setName(String value) {
            String name = value.strip();
            if (name.isEmpty()) return;
            title = name.substring(0, name.offsetByCodePoints(0, Math.min(48, name.codePointCount(0, name.length()))));
            revision++;
        }

        private void reset() {
            interrupt();
            paused=null;
            review=false;
            lastWork=null;
            details="";
            changes=null;
            attachments.clear();
            pendingFiles=List.of();
            sent.clear();
            timelines.clear();
            applied=false;
            manualTitle=false;
            privateMessages=0;
            question = draft = title = "";
            state = label("idle");
            revision++;
        }
    }

    private static Conversation active = new Conversation();
    private static final List<Conversation> chats = new java.util.ArrayList<>(List.of(active));
    private static int revision;

    public static List<Conversation> conversations() { return List.copyOf(chats); }
    public static Conversation current() { return active; }
    private static boolean blank(Conversation chat) {
        return chat.title.isBlank() && chat.draft.isBlank() && chat.question.isEmpty()
                && chat.changes==null && chat.attachments.isEmpty() && chat.session.rounds()==0 && !chat.session.busy();
    }

    public static void newChat() {
        for (var chat:chats) if (blank(chat)) {
            open(chat);
            return;
        }
        create();
    }

    private static void create() {
        var chat = new Conversation();
        chat.local=active.local;
        chats.addFirst(chat);
        open(chat);
    }
    public static void delete(Conversation chat) {
        int index=chats.indexOf(chat);
        if (index<0 || chat.saving) return;
        chat.session.clear();
        chat.reset();
        chats.remove(index);
        if (chats.isEmpty()) create();
        else if (active==chat) open(chats.get(Math.min(index,chats.size()-1)));
        persist();
        revision++;
    }

    public static void open(Conversation chat) {
        if (!chats.contains(chat)) return;
        active = chat;
        select();
        revision++;
    }

    private ClientAgent() {}

    public static Component label(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.agent." + key, args);
    }

    private static Component chat(String key, Object... args) {
        return Component.translatable("message.lordera_creation.ai." + key, args);
    }

    private static void announce(Component message, ChatFormatting color) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(message.copy().withStyle(color), false);
    }

    public static int revision() { return revision; }
    public static Component state() { return active.state; }
    public static boolean busy() { return active.session.busy(); }
    public static int rounds() { return active.session.rounds(); }
    public static List<AiClient.ChatMessage> messages() { return active.session.messages(); }
    public static String draft() { return active.draft; }
    public static void draft(String value) { active.draft = value; }
    public static String question() { return active.question; }
    public static Component model() {
        var config = AiConfig.get();
        if (!config.localAgent) return label("shared");
        return label("model", Component.translatable(config.provider.languageKey()),
                AiClient.redact(config.resolvedModel(), config.resolvedApiKey()));
    }

    private static void persist() {
        String secret=AiConfig.get().resolvedApiKey();
        ChatArchive.save(chats.stream().filter(c->c.session.rounds()>0 && c.session.matches(AiConfig.get())
                && c.local==AiConfig.get().localAgent).limit(48)
                .map(c->new ChatArchive.Entry(AiClient.redact(c.title,secret),true,c.local,c.session.messages(),c.privateMessages,c.manualTitle)).toList());
    }

    public static void select() {
        var mc=Minecraft.getInstance();
        if (mc!=null && mc.player!=null) ChatArchive.open(OpSyncSandbox.currentKey(),entry->{
            var c=new Conversation();
            // Older plain chats are readable, but must not be forwarded through the server proxy.
            c.privateMessages=entry.creative()? Math.clamp(entry.privateMessages(),0,entry.turns().size()) : entry.turns().size();
            c.local=entry.local();
            c.title=entry.title();
            c.manualTitle=entry.manualTitle();
            c.session.restore(AiConfig.get(),entry.turns());
            chats.add(c);
            revision++;
        });
        var cfg=AiConfig.get();
        boolean changed=active.session.select(cfg);
        if (cfg.localAgent!=active.local) {
            active.local=cfg.localAgent;
            active.session.clear();
            changed=true;
        }
        if (changed) active.reset();
    }

    private static java.util.UUID ticket;
    private static final StringBuilder reviewBuffer=new StringBuilder();
    private static boolean connected() {
        var mc=Minecraft.getInstance();
        return mc.getConnection()!=null && mc.getConnection().hasChannel(AgentNetwork.Frame.TYPE);
    }

    static int review(String op,java.util.UUID id) {
        var mc=Minecraft.getInstance();
        if (!connected() || mc.player==null || !mc.player.hasPermissions(2)) return 0;
        if (op.equals("review")) {
            ticket=id;
            reviewBuffer.setLength(0);
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new AgentNetwork.Frame(id,op,""));
        return 1;
    }

    static void receiveReview(AgentNetwork.Frame frame) {
        if (!frame.id().equals(ticket)) return;
        reviewBuffer.append(frame.data());
        if (reviewBuffer.length()>1048576) { ticket=null; return; }
        if (!frame.kind().equals("reviewEnd")) return;
        ticket=null;
        String payload=reviewBuffer.toString();
        reviewBuffer.setLength(0);
        String key=OpSyncSandbox.currentKey();
        var mc=Minecraft.getInstance();
        var connection=mc.getConnection();
        CompletableFuture.supplyAsync(()->{
            try { return com.gaodynasty.lordera.creation.sync.SubmissionStore.review(key,payload); }
            catch (Exception e) { return null; }
        }).whenComplete((box,err)->mc.execute(()->{
            if (mc.getConnection()!=connection) return;
            if (box==null) { announce(label("submission_error"),ChatFormatting.RED); return; }
            create();
            active.local=AiConfig.get().localAgent;
            active.changes=box;
            active.serverKey=key;
            active.title=label("review_title",frame.id().toString().substring(0,8)).getString();
            active.review=true;
            announce(label("review",String.join(", ",box.changes())),ChatFormatting.GOLD);
            com.gaodynasty.lordera.creation.client.CreationWorkbench.openAgent();
        }));
    }

    public static boolean canSubmit() { return connected() && !active.review && active.changes!=null && !active.saving; }
    public static void submitForReview() {
        if (canSubmit()) submitForReview(active);
    }
    private static void submitForReview(Conversation owner) {
        if (!connected() || owner.review || owner.saving || owner.changes==null) {
            announce(label("submission_error"),ChatFormatting.RED);
            return;
        }
        var box=owner.changes;
        var title=owner.title();
        var mc=Minecraft.getInstance();
        var connection=mc.getConnection();
        owner.saving=true;
        revision++;
        CompletableFuture.supplyAsync(()->{
            try { return com.gaodynasty.lordera.creation.sync.SubmissionStore.encode(box,title,""); }
            catch (Exception e) { return null; }
        }).whenComplete((data,err)->mc.execute(()->{
            owner.saving=false;
            revision++;
            if (owner.changes!=box || connection!=mc.getConnection()) return;
            if (data==null) { announce(label("submission_error"),ChatFormatting.RED); return; }
            AgentNetwork.chunks(java.util.UUID.randomUUID(),data,p->
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(new AgentNetwork.Frame(
                            p.id(),p.kind().equals("end")?"submit":"upload",p.data())));
        }));
    }

    static void logout() {
        ticket=null;
        reviewBuffer.setLength(0);
        for (var chat : chats) {
            chat.session.clear();
            chat.reset();
        }
        ChatArchive.close();
        chats.clear();
        active=new Conversation();
        chats.add(active);
    }

    public static void clear() {
        active.session.clear();
        active.reset();
        persist();
        announce(chat("cleared"), ChatFormatting.GRAY);
    }

    public static boolean stop() {
        if (!busy()) {
            announce(label("idle"), ChatFormatting.GRAY);
            return false;
        }
        active.session.cancel();
        if (active.runner!=null) active.lastWork=active.runner.timeline(true);
        active.interrupt();
        active.state = label("stopped");
        revision++;
        announce(active.state, ChatFormatting.YELLOW);
        return true;
    }

    public static boolean acceptsImages() { return !busy(); }
    public static List<AgentAttachment> attachments() { return List.copyOf(active.attachments); }
    public static List<AgentAttachment> sent(AiClient.ChatMessage message) {
        return active.sent.getOrDefault(message,List.of());
    }
    public static List<AgentAttachment> pendingFiles() { return active.pendingFiles; }
    public static void remove(AgentAttachment file) { active.attachments.remove(file); revision++; }
    public static void attach(Conversation owner,List<AgentAttachment> files) {
        if (owner!=active || busy()) return;
        if (files.isEmpty() || files.size()+owner.attachments.size()>AgentAttachment.MAX_COUNT) {
            announce(label("attachment_error"),ChatFormatting.RED);
            return;
        }
        int bytes=java.util.stream.Stream.concat(owner.attachments.stream(),files.stream())
                .filter(a->!a.image()).mapToInt(AgentAttachment::size).sum();
        if (bytes>48000) { announce(label("attachment_error"),ChatFormatting.RED); return; }
        owner.attachments.addAll(files);
        if (!owner.local) announce(label(files.stream().anyMatch(AgentAttachment::image)?"vision_required":"shared_files"),ChatFormatting.YELLOW);
        revision++;
    }
    public static boolean paused() { return active.paused!=null; }
    public static void retry(AiClient.ChatMessage request) {
        if (busy() || saving() || !active.question.isEmpty() || !active.attachments.isEmpty()) return;
        var owner=active;
        var draft=owner.draft;
        owner.attachments.addAll(sent(request));
        if (!ask(request.content(),false)) owner.attachments.clear();
        owner.draft=draft;
    }

    public static boolean retry() {
        if (busy() || active.question.isEmpty() || !active.attachments.isEmpty()) return false;
        active.attachments.addAll(active.pendingFiles);
        return ask(active.question,false,true);
    }

    public static Component notice() { return label(active.local?"local_notice":"shared_notice"); }
    public static AiChatSession.Question questionCard() { return active.session.pending(); }
    public static boolean canSteer() { return active.runner!=null; }
    public static String details() { return active.runner!=null ? active.runner.details() : active.details; }
    public static boolean hasChanges() { return active.changes!=null; }
    public static boolean applied() { return active.applied; }
    public static boolean saving() { return active.saving; }

    public static java.util.Set<String> paths() {
        return active.changes==null ? java.util.Set.of() : active.changes.changes();
    }

    public static void confirmedSync(String action,String path) {
        var owner=active;
        var box=owner.changes;
        if (box==null || owner.saving || !owner.applied || !box.changes().contains(path)) return;
        var mc=Minecraft.getInstance();
        CompletableFuture.supplyAsync(()->{
            try { return box.unchanged(path); } catch (Exception e) { return false; }
        }).thenAccept(matches->mc.execute(()->{
            if (active!=owner || owner.changes!=box || !owner.applied || owner.saving
                    || !java.util.Objects.equals(owner.serverKey,OpSyncSandbox.currentKey())) return;
            if (matches) OpSyncSandbox.confirmedSync(action,path);
            else announce(label("conflict"),ChatFormatting.RED);
        }));
    }

    public static String diff() {
        var box=active.changes;
        if (box==null) return "";
        var out=new StringBuilder();
        for (String path:box.changes()) {
            out.append("\n").append(path).append("\n");
            String[] old=box.before(path)==null ? new String[0] : box.before(path).split("\n",-1);
            String[] next=box.after(path)==null ? new String[0] : box.after(path).split("\n",-1);
            int first=0,tail=0;
            while (first<Math.min(old.length,next.length) && old[first].equals(next[first])) first++;
            while (first+tail<Math.min(old.length,next.length) && old[old.length-tail-1].equals(next[next.length-tail-1])) tail++;
            for (int i=first;i<old.length-tail && out.length()<20000;i++) out.append("- ").append(old[i]).append('\n');
            for (int i=first;i<next.length-tail && out.length()<20000;i++) out.append("+ ").append(next[i]).append('\n');
            if (out.length()>=20000) return out.substring(0,20000)+"…";
        }
        return out.toString();
    }

    public static boolean save(boolean undo) {
        var owner=active;
        var box=owner.changes;
        if (owner.saving || owner.session.busy() || box==null || owner.applied!=undo
                || !java.util.Objects.equals(owner.serverKey,OpSyncSandbox.currentKey())) return false;
        owner.saving=true;
        revision++;
        var mc=Minecraft.getInstance();
        CompletableFuture.runAsync(()->{
            try { box.commit(undo); }
            catch (Exception ex) { throw new java.util.concurrent.CompletionException(ex); }
        }).whenComplete((ok,err)->mc.execute(()->{
            owner.saving=false;
            revision++;
            if (owner.changes!=box) return;
            if (err!=null) { announce(label("conflict"),ChatFormatting.RED); return; }
            owner.applied=!undo;
            if (undo) owner.changes=null;
            announce(label(undo?"undone":"saved",String.join(", ",box.changes())), ChatFormatting.GREEN);

        }));
        return true;
    }



    private static void progress(Conversation owner,AiChatSession.Turn turn,Component status,boolean notify) {
        Minecraft.getInstance().execute(()->{
            if (!owner.session.current(turn)) return;
            owner.state=status;
            revision++;
            if (notify) announce(status,ChatFormatting.GRAY);
        });
    }

    private static boolean start(Conversation owner,AiChatSession.Turn turn,AiConfig config,boolean fromCommand,boolean resume) {
        if (chats.stream().anyMatch(c->c.runner!=null)) {
            owner.session.cancel();
            owner.state=label("busy");
            announce(owner.state,ChatFormatting.YELLOW);
            return false;
        }
        var mc=Minecraft.getInstance();
        String currentKey=OpSyncSandbox.currentKey();
        if (!java.util.Objects.equals(owner.serverKey,currentKey)) owner.paused=null;
        owner.serverKey=currentKey;
        try {
            var messages=turn.request().messages().stream().filter(m->!m.role().equals("system"))
                    .skip(owner.privateMessages).toList();
            long started=System.nanoTime();
            String modelName=model().getString();
            var runner=resume && owner.paused!=null
                    ? owner.paused.resume(config,msg->progress(owner,turn,msg,true),msg->progress(owner,turn,msg,false))
                    : new AgentRunner(config,messages,owner.pendingFiles,
                    msg->progress(owner,turn,msg,true),msg->progress(owner,turn,msg,false));
            if (!fromCommand) owner.attachments.clear();
            owner.paused=null;
            runner.autoTitle=!owner.manualTitle && !owner.review;
            runner.session=owner.session;
            owner.runner=runner;
            owner.lastWork=null;
            owner.details="";
            var connection=mc.getConnection();
            boolean publish=!owner.review && connection!=null && mc.player!=null && mc.player.hasPermissions(2);
            owner.worker=Thread.startVirtualThread(()->{
                var result=runner.run(publish ? box->{
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    try { box.commit(false); }
                    catch (Exception e) { return new OpSyncSandbox.Receipt(false,0,"conflict",List.of()); }
                    var ack=new CompletableFuture<OpSyncSandbox.Receipt>();
                    mc.execute(()->{
                        if (ack.isDone()) return;
                        if (!owner.session.current(turn) || connection!=mc.getConnection()
                                || !java.util.Objects.equals(currentKey,OpSyncSandbox.currentKey())) {
                            ack.cancel(false);
                            return;
                        }
                        try { box.pushTask(ack); }
                        catch (RuntimeException ex) { ack.complete(new OpSyncSandbox.Receipt(false,0,"sync_failed",List.of())); }
                    });
                    OpSyncSandbox.Receipt response;
                    try { response=ack.get(120,java.util.concurrent.TimeUnit.SECONDS); }
                    catch (java.util.concurrent.TimeoutException e) {
                        return new OpSyncSandbox.Receipt(false,0,"timeout",List.of());
                    } finally { ack.cancel(false); }
                    if (!response.ok() && (response.code().isEmpty() && !response.errors().isEmpty()
                            || box.changes().stream().anyMatch(path->box.after(path)==null)
                            && !java.util.Set.of("timeout","uncertain","unchanged","tx_mismatch").contains(response.code()))) {
                        try { box.commit(true); }
                        catch (Exception e) { return new OpSyncSandbox.Receipt(false,0,"conflict",List.of()); }
                    }
                    return response;
                } : null);
                mc.execute(()->{
                    if (!owner.session.current(turn)) return;
                    owner.interrupt();
                    owner.details=runner.details();
                    owner.lastWork=runner.timeline(true);
                    int dropped=Math.max(0,owner.session.messages().size()+2-20);
                    String reply=result.reply();
                    if (reply!=null && runner.publishedRevision>=0)
                        reply+="\n\n"+label(runner.publishedCode.equals("distribution_failed")?"server_distribution":"server_ok",
                                runner.publishedRevision).getString();
                    if (!owner.session.finish(turn,reply,owner.question,runner.suggestions)) return;
                    if (result.error()!=null) {
                        if (java.util.Set.of("steps","repeat_pause","server_stuck").contains(result.error())) owner.paused=runner;
                        owner.state=runner.stopped(result.error());
                        announce(label(result.error(),runner.limit()),ChatFormatting.RED);
                    } else {
                        if (!owner.manualTitle && !owner.review && !runner.suggestedTitle.isBlank())
                            owner.setName(runner.suggestedTitle);
                        var history=owner.session.messages();
                        owner.timelines.keySet().removeIf(m->history.stream().noneMatch(h->h==m));
                        owner.timelines.put(history.getLast(),owner.lastWork);
                        owner.sent.keySet().removeIf(m->history.stream().noneMatch(h->h==m));
                        if (!owner.pendingFiles.isEmpty()) owner.sent.put(history.get(history.size()-2),owner.pendingFiles);
                        owner.pendingFiles=List.of();
                        owner.privateMessages=Math.max(0,owner.privateMessages-dropped);
                        owner.question="";
                        if (fromCommand) AiCommands.showReply(modelName,(System.nanoTime()-started)/1_000_000,reply);
                        if (result.draft()!=null) {
                            owner.changes=result.draft();
                            owner.applied=runner.publishedRevision>=0;
                            if (owner.applied) {
                                boolean warning=runner.publishedCode.equals("distribution_failed");
                                announce(label(warning?"server_distribution":"server_ok",runner.publishedRevision),
                                        warning?ChatFormatting.YELLOW:ChatFormatting.GREEN);
                            } else if (owner.review) announce(label("review",String.join(", ",owner.changes.changes())),ChatFormatting.GOLD);
                            else {
                                var box=owner.changes;
                                owner.saving=true;
                                CompletableFuture.runAsync(()->{
                                    try { box.commit(false); }
                                    catch (Exception ex) { throw new java.util.concurrent.CompletionException(ex); }
                                }).whenComplete((unused,err)->mc.execute(()->{
                                    owner.saving=false;
                                    revision++;
                                    if (owner.changes!=box || mc.getConnection()!=connection) return;
                                    if (err!=null) { announce(label("conflict"),ChatFormatting.RED); return; }
                                    owner.applied=true;
                                    submitForReview(owner);
                                }));
                            }
                        }
                        persist();
                        if (result.draft()==null) announce(label("answered",owner.title()),ChatFormatting.GRAY);
                    }
                    revision++;
                });
            });
            return true;
        } catch (RuntimeException error) {
            owner.session.cancel();
            owner.state=label("failed");
            announce(owner.state,ChatFormatting.RED);
            return false;
        }
    }

    public static void followUp(String text) {
        if (busy() || saving()) return;
        var owner=active;
        var draft=owner.draft;
        var files=List.copyOf(owner.attachments);
        owner.attachments.clear();
        try { ask(text,false); }
        finally { owner.draft=draft; owner.attachments.addAll(files); revision++; }
    }

    public static boolean ask(String message, boolean fromCommand) {
        return ask(message,fromCommand,false);
    }

    private static boolean ask(String message,boolean fromCommand,boolean resume) {
        select();
        var owner = active;
        var config = AiConfig.get();
        String input = AiClient.redact(message.strip(), config.resolvedApiKey());
        if (!fromCommand && !owner.local && owner.attachments.stream().anyMatch(AgentAttachment::image)) {
            announce(label("vision_required"),ChatFormatting.YELLOW);
            return false;
        }
        if (input.isBlank() && !fromCommand && !owner.attachments.isEmpty()) input=label("file_prompt").getString();
        if (input.isBlank()) return false;
        if (owner.saving || owner.changes!=null && !owner.applied) {
            announce(label("pending"),ChatFormatting.YELLOW);
            return false;
        }
        if (owner.runner!=null) {
            if (!owner.runner.steer(input)) return false;
            owner.draft="";
            owner.question+="\n"+input;
            revision++;
            announce(label("steered"),ChatFormatting.GRAY);
            return true;
        }
        var turn = owner.session.begin(config, input, chat("system").getString());
        if (turn == null) {
            announce(chat("busy"), ChatFormatting.YELLOW);
            return false;
        }
        if (!owner.manualTitle && (owner.title.isEmpty() || owner.title.matches("(?i)(你好|您好|嗨|hello|hi|新对话)[！!。 ]*")))
            owner.setName(input.lines().findFirst().orElse(""));
        owner.pendingFiles=fromCommand?List.of():List.copyOf(owner.attachments);
        owner.question = input;
        if (!fromCommand) owner.draft = "";
        owner.state = chat("waiting");
        revision++;
        if (fromCommand) announce(chat("question", input), ChatFormatting.WHITE);
        announce(owner.state, ChatFormatting.GRAY);
        return start(owner,turn,config,fromCommand,resume);
    }
}
