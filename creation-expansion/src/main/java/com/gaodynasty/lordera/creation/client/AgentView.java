package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.lordera.creation.ai.ClientAgent;
import com.gaodynasty.lordera.creation.ai.AiChatSession.Question;
import com.gaodynasty.lordera.creation.ai.AgentAttachment;
import java.util.List;
import com.gaodynasty.lordera.creation.ai.AiClient.ChatMessage;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import static com.gaodynasty.lordera.creation.ai.ClientAgent.label;

/** Client-only conversation panel. Closing the editor leaves the turn running. */
final class AgentView extends UIElement {
    static void open() {
        var mc = Minecraft.getInstance();
        var view = new AgentView();
        var ui = UI.of(view, size -> size);
        mc.setScreen(new ModularUIScreen(ModularUI.of(ui, mc.player), label("title")) {
            @Override public boolean keyPressed(int key,int scan,int mods) {
                if (view.lightbox.visible()) {
                    if (key==256) view.lightbox.close();
                    return true;
                }
                if (key==261 && view.expanded && view.hovered!=null && view.editing==null) {
                    if (view.deleteHeld) return true;
                    view.deleteHeld=true;
                    ClientAgent.delete(view.hovered);
                    view.hovered=null;
                    view.hideDelete();
                    return true;
                }
                if (view.editing==null && !view.input.isFocused() && !view.input.isChildFocused()) {
                    if (view.deleting!=null && (key==257 || key==335 || key==256)) {
                        if (key!=256) view.deleteSelected();
                        else view.hideDelete();
                        return true;
                    }
                }
                return super.keyPressed(key,scan,mods);
            }
            @Override public void render(net.minecraft.client.gui.GuiGraphics graphics,int x,int y,float partial) {
                view.trackHover(x,y);
                super.render(graphics,x,y,partial);
            }
            @Override public boolean keyReleased(int key,int scan,int mods) {
                if (key==261) view.deleteHeld=false;
                return super.keyReleased(key,scan,mods);
            }
            @Override public void removed() {
                view.lightbox.close();
                super.removed();
            }
            @Override public boolean charTyped(char c,int mods) {
                return view.lightbox.visible() || super.charTyped(c,mods);
            }
            @Override public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
                if (!view.lightbox.visible() && !ClientAgent.busy() && !files.isEmpty()) AgentImages.drop(files);
            }
        });
    }

    private final ScrollerView feed = new ScrollerView();
    private final ScrollerView outline = new ScrollerView();
    private final UIElement sidebar = new UIElement();
    private final Button paste=button("paste",AgentImages::paste);
    private final Button folder=button("screenshots",()->AgentImages.openFolder(this::hint));
    private final Button latest=button("latest_f2",()->AgentImages.latest(this::hint));
    private final UIElement tray=chips();
    private final Label hint=new Label();
    private long hintUntil;
    private List<AgentAttachment> staged=List.of();
    private List<AgentAttachment> lastPending=List.of();
    private final AttachmentLightbox lightbox=new AttachmentLightbox(button("close",this::closeImage));
    private ClientAgent.Conversation deleting, hovered;
    private final Label deletionTitle=new Label();
    private final UIElement deletion=new UIElement();
    private final Button diff = button("diff",this::toggleDiff);
    private final Button submitReview=button("submit_review",ClientAgent::submitForReview);
    private final Button save = button("save",()->ClientAgent.save(false));
    private final Button undo = button("undo",()->ClientAgent.save(true));
    private final ScrollerView preview = new ScrollerView();
    private boolean reviewing, previewApplied;
    private String modelName = "";
    private final UIElement header = new UIElement() {
        @Override public void drawBackgroundAdditional(GUIContext ctx) {
            var font=Minecraft.getInstance().font;
            int left=Math.round(getPositionX())+2;
            int width=(int)getSizeWidth()-4;
            int y=Math.round(getPositionY()+(getSizeHeight()-font.lineHeight)/2);
            if (width<=0) return;
            var title=label("title").copy().withStyle(ChatFormatting.BOLD);
            int titleWidth=font.width(title);
            if (titleWidth>width) {
                ctx.graphics.drawString(font,font.plainSubstrByWidth(title.getString(),width),left,y,0xfff2f2f2,false);
                return;
            }
            ctx.graphics.drawString(font,title,left,y,0xfff2f2f2,false);
            int available=width-titleWidth-10;
            if (available<font.width("...")+8) return;
            String text=font.width(modelName)<=available ? modelName :
                    font.plainSubstrByWidth(modelName,available-font.width("..."))+"...";
            ctx.graphics.drawString(font,text,left+titleWidth+10,y,0xffa5a6aa,false);
        }
    };
    private java.util.List<ChatMessage> shown = java.util.List.of();
    private UIElement pending;
    private Component pendingState;
    private boolean welcomeShown, follow = true;
    private float previousRange, previousScroll;
    private final Label rounds = new Label();
    private final TextArea input = new TextArea() {
        @Override protected void onKeyDown(UIEvent e) {
            if ((e.keyCode == 257 || e.keyCode == 335) && !net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
                e.stopImmediatePropagation();
                submit();
            } else super.onKeyDown(e);
        }
    };
    private ClientAgent.Conversation displayed, editing;
    private TextField name;
    private int drag;
    private static int sideWidth = 110, inputHeight = 20;
    private final Button send = button("send", this::submit);
    private final Button stop = button("stop", ClientAgent::stop);

    private final Button clear = button("clear", ClientAgent::newChat);
    private boolean expanded = Minecraft.getInstance().getWindow().getGuiScaledWidth() >= 440;
    private int revision = -1;

    private static SDFRectTexture surface(int color, int radius) {
        return SDFRectTexture.of(color).setRadius(radius);
    }

    private static UIElement spacer() { return new UIElement().layout(l -> l.flex(1)); }

    private AgentView() {
        layout(l -> l.flexDirection(FlexDirection.ROW));
        style(s -> s.background(surface(0xff151617, 0)));
        header.layout(l->l.flex(1).height(16).minWidth(0));
        var close = button("close", () -> Minecraft.getInstance().setScreen(null));
        var vertical = divider(true);
        var toggle = button("sidebar", () -> {
            expanded = !expanded;
            sidebar.setDisplay(expanded);
            vertical.setDisplay(expanded);
        });
        vertical.setDisplay(expanded);
        sidebar.layout(l -> l.width(sideWidth).maxWidthPercent(44).paddingAll(6).gapAll(6).flexShrink(0)
                .flexDirection(FlexDirection.COLUMN));
        sidebar.style(s -> s.background(surface(0xff1c1d20, 0)));
        outline.layout(l -> l.flex(1));
        outline.style(s -> s.background(surface(0, 0)));
        outline.getContentHost().layout(l -> l.flexDirection(FlexDirection.COLUMN).gapAll(3));
        deletion.layout(l->l.flexDirection(FlexDirection.COLUMN).gapAll(2).paddingAll(3).flexShrink(0));
        deletion.style(s->s.background(surface(0xff442a27,4)));
        deletion.addChildren(deletionTitle,row(button("confirm_delete",this::deleteSelected),
                button("cancel_delete",this::hideDelete)));
        deletion.setDisplay(false);
        sidebar.addChildren(row(new Label().setValue(label("outline")), spacer(), clear),deletion,outline,rounds);
        for (var pane:java.util.List.of(feed,preview,outline)) {
            pane.viewPort.style(s->s.backgroundTexture(surface(0,0)));
            pane.viewContainer.style(s->s.backgroundTexture(surface(0,0)));
            pane.style(s->s.backgroundTexture(surface(0,0)));
        }
        input.contentView.style(s->s.backgroundTexture(surface(0,0)));
        sidebar.setDisplay(expanded);
        feed.layout(l -> l.flex(1));
        feed.style(s -> s.background(surface(0xff151617, 0)));
        feed.getContentHost().layout(l -> l.flexDirection(FlexDirection.COLUMN).gapAll(5).paddingAll(3));

        input.layout(l -> l.height(inputHeight).flexShrink(0));
        input.style(s -> s.background(surface(0xff323335, 4)));
        input.textAreaStyle(s -> s.placeholder(label("placeholder")).focusOverlay(surface(0, 0)));
        input.setTextValidator(lines -> String.join("\n", lines).length() <= 4096);
        input.setLinesResponder(lines -> {
            ClientAgent.draft(String.join("\n", lines));
            syncButtons();
        });
        send.buttonStyle(s -> s.baseTexture(surface(0xffa54a23, 8)).hoverTexture(surface(0xffc65d30, 8))
                .pressedTexture(surface(0xff843c20, 8)));
        var composer = new UIElement().layout(l -> l.paddingAll(4).gapAll(1).flexShrink(0)
                .flexDirection(FlexDirection.COLUMN))
                .style(s -> s.background(surface(0xff323335, 10).setStroke(1).setBorderColor(0xff404144)));
        tray.setDisplay(false);
        hint.setDisplay(false);
        composer.addChildren(hint,tray,input, row(paste, folder, latest, spacer(), diff, save, submitReview, undo, stop, send));
        preview.layout(l -> l.flex(1));
        preview.style(s -> s.background(surface(0xff1c1d20,5)));
        preview.getContentHost().layout(l -> l.paddingAll(7).flexDirection(FlexDirection.COLUMN));
        preview.setDisplay(false);
        var column = new UIElement().layout(l -> l.flex(1).widthPercent(100).maxWidth(720)
                .flexDirection(FlexDirection.COLUMN).gapAll(2)).addChildren(feed, preview, divider(false), composer);
        var main = new UIElement().layout(l -> l.flex(1).paddingAll(4).gapAll(2)
                .alignItems(AlignItems.CENTER).flexDirection(FlexDirection.COLUMN));
        main.addChildren(row(toggle, header, close).layout(l -> l.widthPercent(100)), column);
        addChildren(sidebar, vertical, main, lightbox);
        addEventListener(UIEvents.MOUSE_UP, e -> drag = 0, true);
        addEventListener(UIEvents.MOUSE_MOVE, e -> {
            if (drag == 0) return;
            if (org.lwjgl.glfw.GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(), 0) == 0) {
                drag = 0;
                return;
            }
            if (drag == 1) {
                sideWidth = Math.clamp((int)e.x, 94, Math.max(94, (int)(getSizeWidth() * .44f)));
                sidebar.layout(l -> l.width(sideWidth));
                revision = -1;
            } else {
                inputHeight = Math.clamp((int)(getSizeHeight() - e.y - 32), 16, Math.max(20, (int)getSizeHeight() / 2));
                input.layout(l -> l.height(inputHeight));
            }
        }, true);
        addEventListener(UIEvents.TICK, e -> {
            refresh();
            animateWork();
            revealAnswer();
            if (hintUntil!=0 && System.nanoTime()>hintUntil) { hint.setDisplay(false); hintUntil=0; }
            trackScroll();
        });
        refresh();
    }

    private void syncAction(String action,String path) {
        var b=new Button().setText(label(action));
        b.layout(l->l.height(17).width(66).flexShrink(0));
        b.buttonStyle(s->s.baseTexture(surface(0xff363738,4)).hoverTexture(surface(0xff584033,4))
                .pressedTexture(surface(0xff724a38,4)));
        b.setOnClick(event->{
            b.setText(label("confirm"));
            b.setOnClick(second->{
                ClientAgent.confirmedSync(action,path);
                b.setActive(false);
            });
        });
        preview.addScrollViewChild(b);
    }

    private void toggleDiff() {
        reviewing=!reviewing;
        feed.setDisplay(!reviewing);
        preview.setDisplay(reviewing);
        preview.clearAllScrollViewChildren();
        if (reviewing) {
            previewApplied=ClientAgent.applied();
            if (ClientAgent.hasChanges()) preview.addScrollViewChild(paragraph(label(previewApplied?"local_saved":"review_hint").copy().withStyle(ChatFormatting.GOLD)));
            var player=Minecraft.getInstance().player;
            for (String path:ClientAgent.paths()) {
                preview.addScrollViewChild(paragraph(Component.literal(path)));
                if (previewApplied && player!=null && player.hasPermissions(2)) {
                    syncAction("status",path);
                    syncAction("pull",path);
                    syncAction("push",path);
                }
            }
            preview.addScrollViewChild(paragraph(Component.literal(ClientAgent.diff())));
            if (!ClientAgent.details().isBlank()) preview.addScrollViewChild(paragraph(Component.literal(ClientAgent.details())));
        }
        syncButtons();
    }

    private void submit() {
        if ((!ClientAgent.busy() || ClientAgent.canSteer()) && ClientAgent.ask(value(), false)) {
            input.setLines(new String[]{""}, false);
            input.setCursor(0, 0);
            input.getHistoryStack().clear();
            syncButtons();
        }
    }

    private UIElement divider(boolean vertical) {
        var bar = new UIElement();
        bar.layout(l -> {
            l.flexShrink(0);
            if (vertical) l.width(4); else l.height(4);
        });
        bar.style(s -> s.background(surface(0xff252628, 2)));
        bar.addEventListener(UIEvents.MOUSE_ENTER, e -> bar.style(s -> s.background(surface(0xff966549, 2))));
        bar.addEventListener(UIEvents.MOUSE_LEAVE, e -> bar.style(s -> s.background(surface(0xff252628, 2))));
        bar.addEventListener(UIEvents.MOUSE_DOWN, e -> { if (e.button == 0) drag = vertical ? 1 : 2; });
        return bar;
    }

    private void finishRename(boolean save) {
        var chat = editing;
        if (chat == null) return;
        editing = null;
        listWidth=-1;
        if (save) chat.rename(name.getValue());
        revision = -1;
    }

    private void confirmDelete(ClientAgent.Conversation chat) {
        deleting=chat;
        String text=Minecraft.getInstance().font.plainSubstrByWidth(chat.title(),Math.max(32,(int)sidebar.getSizeWidth()-66));
        deletionTitle.setValue(label("delete_title",text));
        deletion.setDisplay(true);
    }

    private void hideDelete() {
        deleting=null;
        deletion.setDisplay(false);
    }

    private void deleteSelected() {
        if (deleting!=null) ClientAgent.delete(deleting);
        hideDelete();
    }

    private java.util.List<ClientAgent.Conversation> lastChats=java.util.List.of();
    private java.util.List<String> lastTitles=java.util.List.of();
    private int listWidth=-1;
    private ClientAgent.Conversation selected;
    private boolean listSaving;

    private boolean deleteHeld;
    private record ChatRow(ClientAgent.Conversation chat,UIElement slot,Button remove) {}
    private final List<ChatRow> chatRows=new java.util.ArrayList<>();
    private static boolean inside(UIElement el,int x,int y) {
        return x>=el.getPositionX() && x<el.getPositionX()+el.getSizeWidth()
                && y>=el.getPositionY() && y<el.getPositionY()+el.getSizeHeight();
    }
    private void trackHover(int x,int y) {
        boolean visible=expanded && editing==null && !lightbox.visible() && inside(outline,x,y);
        var previous=hovered;
        hovered=null;
        for (var row:chatRows) {
            boolean hit=visible && inside(row.slot(),x,y);
            if (hit) hovered=row.chat();
            if ((previous==row.chat())!=hit) row.remove().setDisplay(hit);
        }
    }

    private void conversations() {
        if (editing != null) return;
        var chats=ClientAgent.conversations();
        var titles=chats.stream().map(ClientAgent.Conversation::title).toList();
        int width=(int)sidebar.getSizeWidth();
        if (width==listWidth && selected==ClientAgent.current() && listSaving==ClientAgent.saving()
                && lastChats.equals(chats) && lastTitles.equals(titles)) return;
        lastChats=chats;
        lastTitles=titles;
        listWidth=width;
        selected=ClientAgent.current();
        listSaving=ClientAgent.saving();
        hovered=null;
        chatRows.clear();
        outline.clearAllScrollViewChildren();
        var font = Minecraft.getInstance().font;
        for (var chat : chats) {
            String text = font.plainSubstrByWidth(chat.title(), Math.max(45, (int)sidebar.getSizeWidth() - 47));
            var slot = new UIElement().layout(l -> l.widthPercent(100).height(18).flexShrink(0));
            var entry = new Button().setText(Component.literal(text.length() < chat.title().length() ? text + "..." : text));
            entry.layout(l -> l.widthPercent(100).height(18).flexShrink(0));
            entry.style(s -> s.tooltips(Component.literal(chat.title()), label("rename")));
            entry.buttonStyle(s -> s.baseTexture(surface(chat == ClientAgent.current() ? 0xff353638 : 0, 4))
                    .hoverTexture(surface(0xff303134, 4)).pressedTexture(surface(0xff393a3d, 4)));
            var remove=button("delete",()->confirmDelete(chat));
            entry.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                if (e.button == 0) ClientAgent.open(chat);
                if (e.button == 1) {
                    e.stopImmediatePropagation();
                    editing = chat;
                    name = new TextField();
                    name.layout(l -> l.widthPercent(100).height(18));
                    name.addEventListener(UIEvents.KEY_DOWN, key -> {
                        if (key.keyCode == 257 || key.keyCode == 335 || key.keyCode == 256) {
                            key.stopImmediatePropagation();
                            finishRename(key.keyCode != 256);
                        }
                    }, true);
                    name.addEventListener(UIEvents.BLUR, event -> finishRename(true));
                    name.setText(chat.title(), false);
                    name.getHistoryStack().clear();
                    entry.setDisplay(false);
                    remove.setDisplay(false);
                    slot.addChild(name);
                    name.focus();
                }
            }, true);
            entry.layout(l->l.widthPercent(100).flexShrink(1).minWidth(0));
            slot.layout(l->l.flexDirection(FlexDirection.ROW).alignItems(AlignItems.CENTER));
            slot.addChildren(entry,remove);
            remove.setDisplay(false);
            chatRows.add(new ChatRow(chat,slot,remove));
            outline.addScrollViewChild(slot);
        }
    }

    private String value() { return String.join("\n", input.getLines()); }

    private static Button button(String key, Runnable action) {
        int[] rows = switch (key) {
            case "paste" -> new int[]{28,119,65,93,65,93,127};
            case "screenshots" -> new int[]{7,121,65,127,65,65,127};
            case "latest_f2" -> new int[]{127,65,81,73,93,99,127};
            case "detach" -> new int[]{0,34,20,8,20,34,0};
            case "submit_review" -> new int[]{8,28,42,8,8,65,127};
            case "delete" -> new int[]{28,127,34,42,42,34,62};
            case "confirm_delete" -> new int[]{0,64,32,17,10,4,0};
            case "cancel_delete" -> new int[]{65,34,20,8,20,34,65};
            case "diff" -> new int[]{0,62,0,8,62,8,0};
            case "save" -> new int[]{0,64,32,17,10,4,0};
            case "undo" -> new int[]{4,2,63,66,68,64,32};
            case "send" -> new int[]{8,28,42,73,8,8,8};
            case "stop" -> new int[]{0,62,62,62,62,62,0};
            case "copy" -> new int[]{31,17,125,69,71,68,124};
            case "retry","resume" -> new int[]{29,35,7,64,65,34,28};
            case "clear" -> new int[]{8,8,8,127,8,8,8};
            case "close" -> new int[]{65,34,20,8,20,34,65};
            case "sidebar" -> new int[]{127,69,69,69,69,69,127};
            default -> throw new IllegalArgumentException(key);
        };
        var b = new Button() {
            @Override public void drawBackgroundAdditional(GUIContext context) {
                super.drawBackgroundAdditional(context);
                int x = Math.round(getPositionX() + (getSizeWidth() - 7) / 2);
                int y = Math.round(getPositionY() + (getSizeHeight() - 7) / 2);
                int color = !isActive() ? 0xff77787a : isHover() || key.equals("send") ? -1 : 0xffbcbec2;
                for (int j = 0; j < rows.length; j++) {
                    for (int bits = rows[j]; bits != 0; bits &= bits - 1) {
                        int px = x + Integer.numberOfTrailingZeros(bits);
                        context.graphics.fill(px, y + j, px + 1, y + j + 1, color);
                    }
                }
            }
        };
        b.noText().setOnClick(e -> action.run());
        b.style(s -> s.tooltips(label(key)));
        b.layout(l -> l.width(16).height(16).flexShrink(0));
        b.buttonStyle(s -> s.baseTexture(surface(0, 5)).hoverTexture(surface(0xff393b3e, 5))
                .pressedTexture(surface(0xff46484c, 5)));
        return b;
    }

    private static UIElement row(UIElement... children) {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(3).height(16)
                .alignItems(AlignItems.CENTER).flexShrink(0)).addChildren(children);
    }

    private static TextElement paragraph(Component text) {
        var element = new TextElement().textStyle(s -> s.adaptiveWidth(false).adaptiveHeight(true)
                .textWrap(TextWrap.WRAP).lineSpacing(2)).setText(text);
        element.layout(l -> l.widthPercent(100).flexShrink(0));
        return element;
    }

    private static Component markdown(String text) {
        var result=Component.empty();
        boolean first=true;
        for (String line:text.split("\\n",-1)) {
            if (!first) result.append("\n");
            first=false;
            if (line.matches("^#{1,6} .*")) {
                result.append(Component.literal(line.replaceFirst("^#+ +","")).withStyle(ChatFormatting.BOLD));
                continue;
            }
            line=line.replaceFirst("^[-*] ","• ");
            var matcher=java.util.regex.Pattern.compile("\\*\\*(.+?)\\*\\*|`([^`]+)`").matcher(line);
            int index=0;
            while (matcher.find()) {
                result.append(line.substring(index,matcher.start()));
                boolean bold=matcher.group(1)!=null;
                result.append(Component.literal(matcher.group(bold?1:2)).withStyle(bold?ChatFormatting.BOLD:ChatFormatting.GOLD));
                index=matcher.end();
            }
            result.append(line.substring(index));
        }
        return result;
    }

    private void closeImage() { lightbox.close(); }

    private void hint(String key) {
        hint.setValue(label(key).copy().withStyle(ChatFormatting.GRAY));
        hint.setDisplay(true);
        hintUntil=System.nanoTime()+4_000_000_000L;
    }

    private static UIElement chips() {
        return new UIElement().layout(l->l.flexDirection(FlexDirection.ROW)
                .flexWrap(dev.vfyjxf.taffy.style.FlexWrap.WRAP).gapAll(3).widthPercent(100).flexShrink(0));
    }

    private UIElement chip(AgentAttachment file,boolean removable) {
        var font=Minecraft.getInstance().font;
        int w=Math.min(112,Math.max(44,font.width(file.name)+20));
        var pill=new UIElement().layout(l->l.flexDirection(FlexDirection.ROW).alignItems(AlignItems.CENTER)
                .width(w+(removable?16:0)).maxWidthPercent(100).height(16).flexShrink(0))
                .style(s->s.backgroundTexture(surface(0xff424449,8)));
        var open=new Button() {
            @Override public void drawBackgroundAdditional(GUIContext ctx) {
                super.drawBackgroundAdditional(ctx);
                int x=Math.round(getPositionX())+5,y=Math.round(getPositionY())+4;
                int[] icon=file.image()?new int[]{127,65,81,73,93,99,127}:new int[]{31,49,81,127,65,93,127};
                for(int row=0;row<7;row++) for(int bits=icon[row];bits!=0;bits&=bits-1) {
                    int dx=x+Integer.numberOfTrailingZeros(bits);
                    ctx.graphics.fill(dx,y+row,dx+1,y+row+1,file.image()?0xff9bd3ff:0xffeec384);
                }
                int space=(int)getSizeWidth()-19;
                if (space<10) return;
                String text=file.name;
                if (font.width(text)>space) text=font.plainSubstrByWidth(text,space-font.width("…"))+"…";
                ctx.graphics.drawString(font,text,x+10,y-1,0xfff4f4f4,false);
            }
        };
        open.noText().setOnClick(e->{
            if (file.image()) { input.blur(); lightbox.open(file); }
            else AgentImages.external(file);
        });
        open.layout(l->l.flex(1).minWidth(0).height(16));
        String size=String.format(java.util.Locale.ROOT,"%.1f KiB",file.size()/1024.0);
        open.style(s->s.tooltips(Component.literal(file.name),Component.literal(
                (file.image()?file.width+" × "+file.height+" px · ":"")+size)));
        open.buttonStyle(s->s.baseTexture(surface(0,8)).hoverTexture(surface(0xff55585d,8)).pressedTexture(surface(0xff38393d,8)));
        pill.addChild(open);
        if (removable) pill.addChild(button("detach",()->ClientAgent.remove(file)));
        return pill;
    }

    private void message(boolean user,ChatMessage message,List<AgentAttachment> files,ChatMessage request) {
        String body=message.content();
        if (user) {
            int width = Minecraft.getInstance().font.width(body) + 20;
            int bubbleWidth=Math.max(files.isEmpty()?34:130,width);
            var bubble = new UIElement().layout(l -> l.width(bubbleWidth).maxWidthPercent(82).flexDirection(FlexDirection.COLUMN).gapAll(3)
                    .paddingAll(5).flexShrink(0)).style(s -> s.background(surface(0xff8c401d, 9)));
            if (!files.isEmpty()) {
                var items=chips();
                for (var file:files) items.addChild(chip(file,false));
                bubble.addChild(items);
            }
            bubble.addChild(paragraph(Component.literal(body)));
            var turn = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW)
                    .widthPercent(100).flexShrink(0)).addChildren(spacer(), bubble);
            feed.addScrollViewChild(turn);

            return;
        }
        var reply = new UIElement().layout(l -> l.widthPercent(100).gapAll(2)
                .flexDirection(FlexDirection.COLUMN).flexShrink(0));
        String[] blocks = body.split("```", -1);
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i].isBlank()) continue;
            if ((i & 1) == 0) reply.addChild(paragraph(markdown(blocks[i].strip())));
            else {
                String code=blocks[i].replaceFirst("^[a-zA-Z0-9_+-]*\\R","").stripTrailing();
                reply.addChild(new UIElement().layout(l -> l.paddingAll(8).flexShrink(0).flexDirection(FlexDirection.COLUMN))
                        .style(s -> s.background(surface(0xff0e0f10, 5)))
                        .addChildren(row(spacer(),button("copy",()->Minecraft.getInstance().keyboardHandler.setClipboard(code))),
                                paragraph(Component.literal(code))));
            }
        }
        var copy = button("copy", () -> Minecraft.getInstance().keyboardHandler.setClipboard(body));
        if (request==null) reply.addChild(copy);
        else reply.addChild(row(copy,button("retry",()->ClientAgent.retry(request)),spacer()));
        if (!message.suggestions().isEmpty()) {
            var strip=chips();
            for (var text:message.suggestions()) strip.addChild(pill(text,()->ClientAgent.followUp(text)));
            reply.addChild(strip);
        }
        feed.addScrollViewChild(reply);
    }

    private void syncButtons() {
        boolean busy = ClientAgent.busy();
        boolean editable=!busy || ClientAgent.canSteer();
        send.setDisplay(editable);
        paste.setActive(!busy);
        latest.setActive(!busy);
        var files=ClientAgent.attachments();
        if (!staged.equals(files)) {
            tray.clearAllChildren();
            staged=files;
            for (var file:files) tray.addChild(chip(file,true));
            tray.setDisplay(!files.isEmpty());
        }
        diff.setDisplay(ClientAgent.hasChanges() || !busy && !ClientAgent.details().isBlank());
        save.setDisplay(reviewing && ClientAgent.hasChanges() && !ClientAgent.applied() && !busy);
        save.setActive(!ClientAgent.saving());
        submitReview.setDisplay(reviewing && ClientAgent.canSubmit() && !busy);
        undo.setDisplay(ClientAgent.applied() && !busy);
        undo.setActive(!ClientAgent.saving());
        send.setActive(editable && (!ClientAgent.draft().isBlank() || !staged.isEmpty()));
        stop.setDisplay(busy);

    }


    // LDLib stores a normalized position. Preserve the pixel offset while wrapped text settles.
    private void trackScroll() {
        var bar = feed.verticalScroller;
        float range = Math.max(0, feed.getContainerHeight() - feed.viewPort.getContentHeight());
        float value = bar.getNormalizedValue();
        if (range == previousRange && value != previousScroll) follow = (1 - value) * range <= 2;
        if (range > 0 && range != previousRange) {
            bar.setNormalizedValue(follow ? 1f : Math.min(1f, previousScroll * previousRange / range));
        }
        previousRange = range;
        previousScroll = bar.getNormalizedValue();
    }

    private static final String SPINNER="⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏";
    private TextElement workLine;
    private UIElement workSteps;
    private int renderedSteps;

    private static Component white(Component value) {
        return value.copy().withStyle(s->s.withColor(0xffffff));
    }

    private Button disclosure(UIElement steps,ClientAgent.Timeline log) {
        var button=new Button();
        button.layout(l->l.height(16).widthPercent(100).flexShrink(0));
        button.buttonStyle(s->s.baseTexture(surface(0,4)).hoverTexture(surface(0xff303134,4)));
        var caption=label("timeline",log.steps().size(),String.format(java.util.Locale.ROOT,"%.1f",log.millis()/1000.0));
        boolean[] open={false};
        steps.setDisplay(false);
        button.setText(Component.literal("▸ ").append(caption));
        button.setOnClick(e->{
            open[0]=!open[0];
            steps.setDisplay(open[0]);
            button.setText(Component.literal(open[0]?"▾ ":"▸ ").append(caption));
        });
        return button;
    }

    private static UIElement column() {
        return new UIElement().layout(l->l.widthPercent(100).flexShrink(0).gapAll(2).flexDirection(FlexDirection.COLUMN));
    }

    private void finishedSteps(ChatMessage message) {
        var log=ClientAgent.timeline(message);
        if (log==null || log.steps().isEmpty()) return;
        var steps=column();
        for (var step:log.steps()) steps.addChild(paragraph(white(step)));
        feed.addScrollViewChild(column().addChildren(disclosure(steps,log),steps));
    }

    // Draft replies are withheld until the server receipt. Reveal them without blocking input.
    private TextElement revealText;
    private ChatMessage revealMessage,revealQuestion;
    private long revealStart;
    private void revealAnswer() {
        if (revealText==null) return;
        String answer=revealMessage.content();
        long dt=(System.nanoTime()-revealStart)/1_000_000;
        int length=(int)Math.min(answer.length(),dt*Math.max(180L,answer.length())/950);
        if (length<answer.length() && !ClientAgent.busy()) {
            if (length>0 && Character.isHighSurrogate(answer.charAt(length-1))) length--;
            revealText.setText(white(markdown(answer.substring(0,length))));
            return;
        }
        feed.removeScrollViewChild(revealText);
        revealText=null;
        message(false,revealMessage,List.of(),revealQuestion);
    }

    private Question shownCard;
    private UIElement cardView;

    private Button pill(String text,Runnable click) {
        var font=Minecraft.getInstance().font;
        int cap=Math.max(68,Math.min(175,(int)feed.getSizeWidth()-44));
        String shortText=font.width(text)>cap?font.plainSubstrByWidth(text,cap-9)+"…":text;
        var b=new Button().setText(Component.literal(shortText));
        b.layout(l->l.width(font.width(shortText)+18).height(19).flexShrink(0));
        b.style(s->s.tooltips(Component.literal(text)));
        b.buttonStyle(s->s.baseTexture(surface(0xff30343b,9)).hoverTexture(surface(0xff504034,9))
                .pressedTexture(surface(0xff704427,9)));
        b.setOnClick(e->click.run());
        return b;
    }

    private UIElement questionCard(Question card) {
        var box=column().layout(l->l.paddingAll(8).gapAll(5));
        box.style(s->s.background(surface(0xff22262c,8)));
        box.addChild(paragraph(white(card.deletion()?label("confirm_script_delete",card.title()):Component.literal(card.title()))));
        var selected=new java.util.LinkedHashSet<String>();
        var choices=chips();
        for (String option:card.options()) {
            String text=card.deletion()?label("script_"+option).getString():option;
            var button=pill(text,()->{ if (!card.multiple()) card.answer().complete(option); });
            if (card.multiple()) button.setOnClick(e->{
                if (!selected.add(option)) selected.remove(option);
                button.buttonStyle(s->s.baseTexture(surface(selected.contains(option)?0xff99512b:0xff30343b,9)));
            });
            choices.addChild(button);
        }
        box.addChild(choices);
        if (card.deletion()) return box;
        var custom=new TextField();
        Runnable confirm=()->{
            var answers=new java.util.ArrayList<>(selected);
            String value=custom.getValue();
            if (card.custom() && value!=null && !value.isBlank()) answers.add(value.strip().substring(0,Math.min(500,value.strip().length())));
            if (!answers.isEmpty()) card.answer().complete(String.join(" / ",answers));
        };
        if (card.custom()) {
            custom.layout(l->l.widthPercent(100).height(18));
            custom.style(s->s.tooltips(label("custom_answer")));
            custom.addEventListener(UIEvents.KEY_DOWN,e->{
                if (e.keyCode==257 || e.keyCode==335) { e.stopImmediatePropagation(); confirm.run(); }
            },true);
            box.addChild(paragraph(label("custom_answer").copy().withStyle(ChatFormatting.GRAY)));
            box.addChild(custom);
        }
        var actions=chips();
        if (card.multiple() || card.custom()) actions.addChild(pill(label("send_answer").getString(),confirm));
        actions.addChild(pill(label("ai_decide").getString(),()->card.answer().complete("Choose the best option for me.")));
        box.addChild(actions);
        return box;
    }

    private void animateWork() {
        if (pending==null || workLine==null || !ClientAgent.busy()) return;
        var card=ClientAgent.questionCard();
        if (shownCard!=card) {
            if (cardView!=null) pending.removeChild(cardView);
            shownCard=card;
            cardView=card==null?null:questionCard(card);
            if (cardView!=null) {
                pending.addChild(cardView);
                follow=true;
            }
            workLine.setDisplay(card==null);
        }
        var log=ClientAgent.working();
        if (log==null) return;
        while (renderedSteps<log.steps().size())
            workSteps.addChild(paragraph(white(log.steps().get(renderedSteps++))));
        // A text delta may still be followed by tool_calls. Only session.finish commits a reply.
        String prefix=SPINNER.charAt((int)(System.nanoTime()/100000000L%SPINNER.length()))+" ";
        var font=Minecraft.getInstance().font;
        String current=!log.thinking().isBlank()?log.thinking()
                : !log.body().isBlank()?log.body():ClientAgent.state().getString();
        int width=Math.max(40,(int)pending.getSizeWidth()-font.width(prefix)-8);
        var lines=font.getSplitter().splitLines(current,width,net.minecraft.network.chat.Style.EMPTY);
        var text=Component.literal(prefix);
        for (int i=Math.max(0,lines.size()-3);i<lines.size();i++) {
            text.append(lines.get(i).getString());
            if (i+1<lines.size()) text.append("\n");
        }
        workLine.setText(text.withStyle(s->s.withColor(0x8a929e)));
    }

    private void refresh() {
        if (revision == ClientAgent.revision()) return;
        ClientAgent.select();
        revision = ClientAgent.revision();
        modelName = ClientAgent.model().getString();
        header.style(s -> s.tooltips(label("title"),Component.literal(modelName)));
        rounds.setDisplay(ClientAgent.rounds() > 0);
        rounds.setValue(label("rounds", ClientAgent.rounds()).copy().withStyle(ChatFormatting.GRAY));
        if (!value().equals(ClientAgent.draft())) input.setLines(ClientAgent.draft().split("\n", -1), false);
        boolean switched = displayed != ClientAgent.current();
        if (reviewing && previewApplied!=ClientAgent.applied() && !switched && ClientAgent.hasChanges()) {
            toggleDiff();
            toggleDiff();
        }
        if (reviewing && (switched || !ClientAgent.hasChanges() && ClientAgent.details().isBlank() || ClientAgent.busy())) toggleDiff();
        if (switched) {
            hint.setDisplay(false);
            hideDelete();
            displayed = ClientAgent.current();
            input.getHistoryStack().clear();
            input.setCursor(0, 0);
        }
        conversations();
        syncButtons();
        var next = new java.util.ArrayList<>(ClientAgent.messages());
        if (!ClientAgent.question().isEmpty())
            next.add(new ChatMessage("user", ClientAgent.question()));
        var pendingFiles=ClientAgent.pendingFiles();
        boolean replaced=!pendingFiles.isEmpty() && !pendingFiles.equals(lastPending) && next.size()==shown.size();
        lastPending=pendingFiles;
        if (!switched && !replaced && shown.equals(next) && (pending == null || workLine!=null && ClientAgent.busy() || pendingState == ClientAgent.state())) return;
        if (switched || replaced || next.size() < shown.size() || !next.subList(0, shown.size()).equals(shown)
                || welcomeShown) {
            revealText=null;
            feed.clearAllScrollViewChildren();
            shown = java.util.List.of();
            pending = null;
            welcomeShown = false;
        }
        boolean reveal=pending!=null && workLine!=null && !ClientAgent.busy() && ClientAgent.question().isEmpty();
        boolean sending = pending == null && ClientAgent.busy();
        if (pending != null) {
            feed.removeScrollViewChild(pending);
            pending = null;
        }
        if (next.isEmpty()) {
            welcomeShown = true;
            var welcome = new UIElement().layout(l -> l.widthPercent(100).paddingAll(4)
                    .gapAll(4).alignItems(AlignItems.CENTER).flexDirection(FlexDirection.COLUMN));
            welcome.addChildren(new Label().setValue(label("welcome").copy().withStyle(ChatFormatting.BOLD)),
                    paragraph(ClientAgent.notice().copy().withStyle(ChatFormatting.GRAY)));
            for (int i=1;i<=4;i++) {
                var idea=label("idea"+i);
                var card=new Button().setText(idea).setOnClick(e->ClientAgent.ask(idea.getString(),false));
                card.layout(l->l.widthPercent(100).maxWidth(270).height(17).flexShrink(0));
                card.buttonStyle(s->s.baseTexture(surface(0xff292a2c,6)).hoverTexture(surface(0xff393a3c,6))
                        .pressedTexture(surface(0xff414244,6)));
                welcome.addChild(card);
            }
            feed.addScrollViewChild(welcome);
        }
        for (int i=shown.size();i<next.size();i++) {
            var m=next.get(i);
            if (!m.role().equals("user")) finishedSteps(m);
            if (reveal && m==next.getLast() && i>0 && m.role().equals("assistant") && ClientAgent.timeline(m)!=null) {
                revealMessage=m;
                revealQuestion=next.get(i-1);
                revealStart=System.nanoTime();
                revealText=paragraph(Component.empty());
                feed.addScrollViewChild(revealText);
                continue;
            }
            message(m.role().equals("user"),m,m==next.getLast() && !ClientAgent.question().isEmpty()
                    ? pendingFiles : ClientAgent.sent(m), i>0 && next.get(i-1).role().equals("user") ? next.get(i-1) : null);
        }
        shown = next;
        if (!ClientAgent.question().isEmpty()) {
            pendingState = ClientAgent.state();
            pending = new UIElement().layout(l->l.widthPercent(100).flexShrink(0).flexDirection(FlexDirection.COLUMN));
            workLine=null;
            shownCard=null;
            cardView=null;
            if (ClientAgent.busy()) {
                workSteps=column();
                workLine=paragraph(Component.empty());
                renderedSteps=0;
                pending.addChildren(workSteps,workLine);
                animateWork();
            } else {
                var failed=ClientAgent.lastWork();
                if (failed!=null && !failed.steps().isEmpty()) {
                    var steps=column();
                    for (var step:failed.steps()) steps.addChild(paragraph(white(step)));
                    pending.addChildren(disclosure(steps,failed),steps);
                }
                pending.addChild(paragraph(pendingState.copy().withStyle(ChatFormatting.GRAY)));
            }
            if (!ClientAgent.busy()) {
                String status=pendingState.getString();
                pending.addChild(row(button("copy",()->Minecraft.getInstance().keyboardHandler.setClipboard(status)),
                        button(ClientAgent.paused()?"resume":"retry",ClientAgent::retry),spacer()));
            }
            feed.addScrollViewChild(pending);
        }
        if (switched || sending) {
            follow = true;
            previousRange = -1;
        }
    }
}
