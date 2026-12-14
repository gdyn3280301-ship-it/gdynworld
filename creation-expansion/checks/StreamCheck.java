package com.gaodynasty.lordera.creation.agent.llm;
import java.io.*;
class StreamCheck {
 public static void main(String[] args)throws Exception{
 var messages=new com.google.gson.JsonArray();
 for(int i=0;i<5;i++) {
  assert !Completion.needsDecision(messages);
  messages.add(com.google.gson.JsonParser.parseString("{\"role\":\"assistant\",\"tool_calls\":[{\"function\":{\"name\":\"search_api_docs\"}}]}"));
 }
 assert Completion.needsDecision(messages);
 var limited=Completion.body(new Completion.Endpoint("","demo","",10,1024,0.3),messages);
 assert !limited.contains("\"name\":\"inspect_class\"") && limited.contains("write_file");
 String stream="""
 data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"xx","function":{"name":"read_file","arguments":"{"}}]}}]}
 data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"}"}}]}}]}
 data: {"choices":[],"usage":{"total_tokens":33}}
 data: [DONE]
 """;
 var thought=new StringBuilder();
 String trace="data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"working on a sample splitKe\"}}]}\n\ndata: {\"choices\":[{\"delta\":{\"reasoning_content\":\"y\",\"content\":\"answer\"}}]}\n\ndata: [DONE]\n";
 var response=Completion.parse(new ByteArrayInputStream(trace.getBytes()),"splitKey",s->{},thought::append);
 assert thought.toString().startsWith("working") && !thought.toString().contains("splitKey");
 assert !response.message().toString().contains("working");
 var shortReply=new StringBuilder();
 String brief="data: {\"choices\":[{\"delta\":{\"content\":\"Hi\"}}]}\n\ndata: [DONE]\n";
 Completion.parse(new ByteArrayInputStream(brief.getBytes()),"key",shortReply::append);
 assert shortReply.toString().equals("Hi");
 var res=Completion.parse(new ByteArrayInputStream(stream.getBytes()),"key",s->{});
 assert res.tokens()==33;
 assert res.message().getAsJsonArray("tool_calls").get(0).getAsJsonObject().getAsJsonObject("function").get("arguments").getAsString().equals("{}");
 System.out.println("PASS stream, usage, partial tool calls");
 }
}
