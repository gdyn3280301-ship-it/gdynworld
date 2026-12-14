package com.gaodynasty.lordera.creation.ai;

import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;

public class ConversationCheck {
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("agent-history");
        net.neoforged.fml.loading.FMLPaths.loadAbsolutePaths(dir);
        ClientAgent.select();
        ClientAgent.newChat();
        ClientAgent.newChat();
        assert ClientAgent.conversations().size()==1;
        var one=ClientAgent.current();
        one.rename("one");
        ClientAgent.newChat();
        var two=ClientAgent.current();
        two.rename("two");
        ClientAgent.delete(two);
        assert ClientAgent.current()==one && ClientAgent.conversations().size()==1;
        ClientAgent.delete(one);
        assert ClientAgent.current()!=one && ClientAgent.conversations().size()==1;
        var path=dir.resolve("history.json");
        ChatArchive.open(path,Runnable::run,e->{});
        var turns=List.of(new AiClient.ChatMessage("user","ask"),new AiClient.ChatMessage("assistant","reply"));
        var keep=new ChatArchive.Entry("keep",true,true,turns,0,false);
        ChatArchive.save(List.of(keep,new ChatArchive.Entry("delete",true,true,turns,0,false)));
        ChatArchive.save(List.of(keep));
        ChatArchive.close();
        var restored=new LinkedBlockingQueue<ChatArchive.Entry>();
        ChatArchive.open(path,Runnable::run,restored::add);
        assert keep.equals(restored.poll(5,TimeUnit.SECONDS));
        assert !Files.readString(path).contains("delete");
        System.out.println("PASS blank reuse, delete, last chat, archive reload");
    }
}
