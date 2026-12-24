package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Dock;
import com.gaodynasty.gdynworld.api.ui.UiEvent;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.lordera.creation.ai.AgentAttachment;
import com.gaodynasty.lordera.creation.ai.AiChatSession.Question;
import com.gaodynasty.lordera.creation.ai.AiClient.ChatMessage;
import com.gaodynasty.lordera.creation.ai.ClientAgent;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.gaodynasty.lordera.creation.ai.ClientAgent.label;

/** 总界面里的 AI 助手。关掉界面不影响正在跑的那一轮。 */
final class AgentView extends View {

    private final UiState<Integer> rev = state(0);
    private final UiState<String> draft = state(ClientAgent.draft());
    private final UiState<Integer> docked = state(0);
    private final Dock dock = new Dock(Dock.splitH(0.25f, Dock.tabs("chats"), Dock.tabs("chat"))).remember("agent")
            .panel("chats", label("outline").getString(), this::buildSidebar)
            .panel("chat", label("title").getString(), this::buildChat);
    /** 聊天区现在看什么：空是对话，{@code diff} 是改了哪些，{@code log} 是试编诊断。 */
    private final UiState<String> looking = state("");
    private final UiState<String> file = state("");
    /** 只有「正在想」那一小块读它，不用每次把整段对话重搭。 */
    private final UiState<Integer> pulse = state(0);
    private final UiState<String> renamed = state("");
    private ClientAgent.Conversation renaming = null;
    private final Set<ChatMessage> unfolded = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final UiState<String> customAnswer = state("");

    private final AttachmentLightbox lightbox = new AttachmentLightbox();
    private final Set<String> multiSelected = new LinkedHashSet<>();
    private Question activeQuestion = null;
    private ClientAgent.Conversation deleting = null;
    private String hintText = "";
    private long hintUntil = 0L;
    private int lastAgentRev = -1;

    @Override
    protected void onTick() {
        boolean changed = false;
        if (lastAgentRev != ClientAgent.revision()) {
            ClientAgent.select();
            lastAgentRev = ClientAgent.revision();
            String remoteDraft = ClientAgent.draft();
            if (!remoteDraft.equals(draft.peek())) draft.set(remoteDraft);
            changed = true;
        }
        if (ClientAgent.busy()) {
            var card = ClientAgent.questionCard();
            if (card != activeQuestion) {
                if (card == null) activeQuestion = null;
                else looking.set("");   // 在等玩家选，别停在看改动那边
                changed = true;
            }
            pulse.update(v -> v + 1);
        }
        if (!hintText.isEmpty() && Util.getMillis() > hintUntil) {
            hintText = "";
            changed = true;
        }
        if (changed) rev.update(v -> v + 1);
    }

    @Override
    protected void onFilesDrop(List<com.gaodynasty.gdynworld.api.ui.DroppedFile> files) {
        if (lightbox.visible()) return;
        if (ClientAgent.busy()) {
            showHint("busy");
            return;
        }
        var good = files.stream().filter(f -> f.kind().image() || f.kind().text()).map(com.gaodynasty.gdynworld.api.ui.DroppedFile::path).toList();
        if (good.size() < files.size()) showHint("attachment_kind");
        if (!good.isEmpty()) AgentImages.drop(good);
    }

    @Override
    protected void onUnmount() {
        lightbox.close();
    }

    @Override
    protected void build(Build ui) {
        rev.get();
        boolean busy = ClientAgent.busy();
        ui.stack().widthPercent(100).grow().build(() -> {
            ui.column().widthPercent(100).heightPercent(100).gap(6).build(() -> {
                ui.row().widthPercent(100).gap(6).center().build(() -> {
                    ui.text(ClientAgent.model()).plain().muted().fontSize(11);
                    if (ClientAgent.rounds() > 0) ui.text(label("rounds", ClientAgent.rounds())).muted().fontSize(11);
                    ui.spacer();
                    if (ClientAgent.hasChanges()) toggle(ui, "diff");
                    if (!ClientAgent.details().isBlank()) toggle(ui, "log");
                    if (ClientAgent.hasChanges()) {
                        boolean free = !busy && !ClientAgent.saving();
                        if (ClientAgent.applied()) ui.button(label("undo"), () -> ClientAgent.save(true)).enabled(free);
                        else ui.button(label("save"), () -> ClientAgent.save(false)).primary().enabled(free);
                        if (ClientAgent.canSubmit()) ui.button(label("submit_review"), ClientAgent::submitForReview).enabled(free);
                    }
                });
                ui.column().key("work").widthPercent(100).grow().build(() -> ui.dock(dock, docked));
            });
            lightbox.buildOverlay(ui, () -> {
                lightbox.close();
                rev.update(v -> v + 1);
            });
        });
    }

    private void toggle(Build ui, String what) {
        boolean on = looking.get().equals(what);
        var b = ui.button(label(what), () -> looking.set(on ? "" : what));
        if (on) b.primary();
    }

    private void buildChat(Build ui) {
        rev.get();
        boolean busy = ClientAgent.busy();
        ui.column().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            String what = looking.get();
            if (what.equals("diff") && ClientAgent.hasChanges()) buildDiffView(ui);
            else if (what.equals("log") && !ClientAgent.details().isBlank())
                ui.column().widthPercent(100).grow().build(() -> TextDiff.show(ui, TextDiff.plain(ClientAgent.details())));
            else buildChatFeed(ui, busy);
            buildComposer(ui, busy);
        });
    }

    private void buildSidebar(Build ui) {
        rev.get();
        ui.column().widthPercent(100).grow().gap(4).padding(6).build(() -> {
            ui.button(label("clear"), ClientAgent::newChat).widthPercent(100);
            if (deleting != null) {
                ui.column().widthPercent(100).gap(4).padding(4).background(0x40D04030).radius(4).build(() -> {
                    ui.text(label("delete_title", deleting.title())).plain().fontSize(11).widthPercent(100);
                    ui.row().gap(4).wrap().build(() -> {
                        ui.button(label("confirm_delete"), () -> {
                            ClientAgent.delete(deleting);
                            deleting = null;
                            rev.update(v -> v + 1);
                        }).height(18);
                        ui.button(label("cancel_delete"), () -> {
                            deleting = null;
                            rev.update(v -> v + 1);
                        }).height(18);
                    });
                });
            }
            ui.scroll().widthPercent(100).grow().gap(3).build(() -> {
                ClientAgent.Conversation current = ClientAgent.current();
                for (ClientAgent.Conversation conv : ClientAgent.conversations()) {
                    ui.row().key(System.identityHashCode(conv)).widthPercent(100).gap(2).center().build(() -> {
                        if (conv == renaming) {
                            ui.textField(renamed).grow().onEvent(ev -> {
                                if (ev.kind != UiEvent.Kind.KEY_DOWN || ev.keyCode != GLFW.GLFW_KEY_ENTER && ev.keyCode != GLFW.GLFW_KEY_KP_ENTER) return;
                                ev.preventDefault();
                                rename();
                            });
                            ui.iconButton("check", this::rename).width(18).height(18);
                            return;
                        }
                        Build.NodeBuilder b = ui.button(conv.title(), () -> ClientAgent.open(conv)).plain().grow().height(20).tooltip(label("rename"))
                                .onDoubleClick(() -> {
                                    renaming = conv;
                                    renamed.set(conv.title());
                                    rev.update(v -> v + 1);
                                });
                        if (conv == current) b.primary();
                        ui.iconButton("trash", () -> {
                            deleting = conv;
                            rev.update(v -> v + 1);
                        }).width(18).height(18).tooltip(label("delete"));
                    });
                }
            });
        });
    }

    private void rename() {
        if (renaming != null) renaming.rename(renamed.peek());
        renaming = null;
        rev.update(v -> v + 1);
    }

    private void buildDiffView(Build ui) {
        List<String> paths = ClientAgent.paths().stream().sorted().toList();
        String at = paths.contains(file.get()) || paths.isEmpty() ? file.get() : paths.getFirst();
        ui.row().widthPercent(100).gap(4).wrap().build(() -> {
            for (String p : paths) {
                var b = ui.button(p.substring(p.lastIndexOf('/') + 1), () -> file.set(p)).plain().height(18).tooltip(p);
                if (p.equals(at)) b.primary();
            }
        });
        var lines = TextDiff.compare(ClientAgent.before(at), ClientAgent.after(at));
        if (lines.isEmpty()) ui.text(label("no_diff")).muted();
        ui.column().key("diff:" + at).widthPercent(100).grow().build(() -> TextDiff.show(ui, lines));
    }

    private void buildChatFeed(Build ui, boolean busy) {
        List<ChatMessage> msgs = new ArrayList<>(ClientAgent.messages());
        if (!ClientAgent.question().isEmpty()) {
            msgs.add(new ChatMessage("user", ClientAgent.question()));
        }
        ChatMessage last = msgs.isEmpty() ? null : msgs.getLast();
        ui.scroll().widthPercent(100).grow().gap(6).padding(4).build(() -> {
            for (int i = 0; i < msgs.size(); i++) {
                ChatMessage m = msgs.get(i);
                boolean isUser = "user".equals(m.role());
                ui.column().key("msg:" + i).widthPercent(100).gap(3).padding(6)
                        .background(isUser ? 0x206080C0 : 0x14808080).radius(6).build(() -> {
                    ui.row().widthPercent(100).gap(4).center().build(() -> {
                        ui.text(label(isUser ? "you" : "ai")).muted().fontSize(11);
                        ui.spacer();
                        if (isUser && !busy && ClientAgent.question().isEmpty() && ClientAgent.attachments().isEmpty())
                            ui.button(label("retry"), () -> ClientAgent.retry(m)).height(18);
                        if (!m.content().isBlank()) ui.button(label("copy"), () -> Minecraft.getInstance().keyboardHandler.setClipboard(m.content())).height(18);
                    });
                    steps(ui, m);
                    ui.text(m.content() == null ? "" : m.content()).plain().widthPercent(100);
                    List<AgentAttachment> sent = ClientAgent.sent(m);
                    if (sent != null && !sent.isEmpty()) {
                        ui.row().gap(4).wrap().build(() -> {
                            for (AgentAttachment att : sent) {
                                ui.button(att.name, () -> show(att)).plain().height(18);
                            }
                        });
                    }
                    if (!isUser && m == last && !busy && !m.suggestions().isEmpty()) ui.row().widthPercent(100).gap(4).wrap().build(() -> {
                        for (String next : m.suggestions()) ui.button(next, () -> ClientAgent.followUp(next)).plain().height(20);
                    });
                });
            }
            if (busy) {
                var card = ClientAgent.questionCard();
                if (card != null) {
                    buildQuestionCard(ui, card);
                } else {
                    ui.column().key("working").widthPercent(100).gap(3).build(() -> {
                        pulse.get();
                        var log = ClientAgent.working();
                        if (log != null) for (Component step : log.steps().subList(Math.max(0, log.steps().size() - 6), log.steps().size()))
                            ui.text(step).plain().muted().fontSize(11).widthPercent(100);
                        String stateLine = log != null && !log.thinking().isBlank() ? log.thinking()
                                : (log != null && !log.body().isBlank() ? log.body() : ClientAgent.state().getString());
                        ui.text("… " + stateLine).plain().muted().widthPercent(100);
                    });
                }
            } else if (!ClientAgent.question().isEmpty()) {
                Component st = ClientAgent.state();
                ui.text(st).muted();
                ui.row().gap(6).build(() -> {
                    ui.button(label("copy"), () -> Minecraft.getInstance().keyboardHandler.setClipboard(st.getString()));
                    ui.button(label(ClientAgent.paused() ? "resume" : "retry"), ClientAgent::retry).primary();
                });
            }
        });
    }

    /** 这条回复背后做了哪些步，点开看。 */
    private void steps(Build ui, ChatMessage m) {
        var work = ClientAgent.timeline(m);
        if (work == null || work.steps().isEmpty()) return;
        boolean open = unfolded.contains(m);
        ui.row().gap(4).center().onClick(() -> {
            if (!unfolded.remove(m)) unfolded.add(m);
            rev.update(v -> v + 1);
        }).build(() -> {
            ui.icon(open ? "chevron_down" : "chevron_right").muted();
            ui.text(label("timeline", work.steps().size(), String.format(java.util.Locale.ROOT, "%.1f", work.millis() / 1000.0))).muted().fontSize(11);
        });
        if (open) for (Component step : work.steps()) ui.text(step).plain().muted().fontSize(11).widthPercent(100);
    }

    /** 图片在界面里看大图，文字用系统程序打开。 */
    private void show(AgentAttachment att) {
        if (!att.image()) {
            AgentImages.external(att);
            return;
        }
        lightbox.open(att);
        rev.update(v -> v + 1);
    }

    private void buildQuestionCard(Build ui, Question card) {
        if (activeQuestion != card) {
            activeQuestion = card;
            multiSelected.clear();
            customAnswer.set("");
        }
        ui.column().widthPercent(100).gap(6).padding(8).background(0x246080C0).radius(6).build(() -> {
            ui.text(card.deletion() ? label("confirm_script_delete", card.title()).getString() : card.title()).plain().fontSize(12);
            ui.row().widthPercent(100).gap(4).wrap().build(() -> {
                for (String opt : card.options()) {
                    String text = card.deletion() ? label("script_" + opt).getString() : opt;
                    Build.NodeBuilder b = ui.button(text, () -> {
                        if (!card.multiple()) {
                            card.answer().complete(opt);
                        } else {
                            if (!multiSelected.add(opt)) multiSelected.remove(opt);
                            rev.update(v -> v + 1);
                        }
                    }).plain();
                    if (multiSelected.contains(opt)) b.primary();
                }
            });
            if (!card.deletion()) {
                if (card.custom()) {
                    ui.textField(customAnswer).placeholder(label("custom_answer")).widthPercent(100);
                }
                ui.row().gap(6).build(() -> {
                    if (card.multiple() || card.custom()) {
                        ui.button(label("send_answer"), () -> {
                            List<String> ans = new ArrayList<>(multiSelected);
                            String v = customAnswer.peek();
                            if (card.custom() && v != null && !v.isBlank()) ans.add(v.strip());
                            if (!ans.isEmpty()) card.answer().complete(String.join(" / ", ans));
                        }).primary();
                    }
                    ui.button(label("ai_decide"), () -> card.answer().complete("Choose the best option for me."));
                });
            }
        });
    }

    private void buildComposer(Build ui, boolean busy) {
        List<AgentAttachment> staged = ClientAgent.attachments();
        if (staged != null && !staged.isEmpty()) {
            ui.row().widthPercent(100).gap(4).wrap().build(() -> {
                for (AgentAttachment att : staged) {
                    ui.button(att.name, () -> show(att)).plain().height(18);
                    ui.iconButton("close", () -> ClientAgent.remove(att)).width(18).height(18).tooltip(label("detach"));
                }
            });
        }
        if (!hintText.isEmpty()) {
            ui.text(hintText).muted().fontSize(11);
        }
        ui.row().widthPercent(100).gap(4).center().wrap().build(() -> {
            ui.button(label("paste"), AgentImages::paste).height(20).enabled(!busy);
            ui.button(label("screenshots"), () -> AgentImages.openFolder(this::showHint)).height(20).enabled(!busy);
            ui.button(label("latest_f2"), () -> AgentImages.latest(this::showHint)).height(20).enabled(!busy);
            ui.spacer();
            if (busy) ui.button(label("stop"), ClientAgent::stop).height(20);
            if (!busy || ClientAgent.canSteer()) ui.button(label(busy ? "steer" : "send"), this::submit).primary().height(20)
                    .tooltip(label(ClientAgent.local() ? "send_local" : "send_shared"));
        });
        ui.textArea(draft).placeholder(label("placeholder")).widthPercent(100).height(46).minHeight(46).onEvent(ev -> {
            if (ev.kind == UiEvent.Kind.KEY_DOWN && (ev.keyCode == GLFW.GLFW_KEY_ENTER || ev.keyCode == GLFW.GLFW_KEY_KP_ENTER) && !Screen.hasShiftDown()) {
                ev.preventDefault();   // 回车发送，Shift + 回车换行
                submit();
                return;
            }
            ClientAgent.draft(draft.peek() == null ? "" : draft.peek());
        });
    }

    private void submit() {
        String text = draft.peek();
        if (text == null) text = "";
        if (text.isBlank() && (ClientAgent.busy() || ClientAgent.attachments().isEmpty())) return;
        if (!ClientAgent.ask(text.strip(), false)) return;   // 没发出去就把字留着
        draft.set("");
        looking.set("");
        rev.update(v -> v + 1);
    }

    private void showHint(String key) {
        hintText = key == null ? "" : label(key).getString();
        hintUntil = Util.getMillis() + 3500L;
        rev.update(v -> v + 1);
    }
}
