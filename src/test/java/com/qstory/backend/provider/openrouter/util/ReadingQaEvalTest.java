package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.Anchor;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named="RUN_READING_QA_EVAL", matches="1")
class ReadingQaEvalTest {
 @Test void reviewReadingConversationRegressions() throws Exception {
  var config=mock(AppProperties.class, RETURNS_DEEP_STUBS);
  when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
  when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
  when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
  var mapper=new ObjectMapper();var client=new OpenRouterClient(HttpClient.newHttpClient(),mapper,new ResponseTextNormalizer(),mock(RoutePromptService.class),config);
  var results=new ArrayList<Object>();
  var tv=new ArrayList<DialogueInput.Turn>();
  tv.add(new DialogueInput.Turn("CHARACTER","단이처럼 더 놀고 싶어서 잠들기 싫었던 적 있어?"));
  tv.add(new DialogueInput.Turn("CHILD","그럼 나도 그럴 때가 있었지."));
  tv.add(new DialogueInput.Turn("CHARACTER","어떤 놀이를 더 하고 싶었는지 기억나?"));
  String child="그날 TV 보는 게 너무 재미있어서 새벽까지 TV 보고 싶었어.";
  var anchor=new Anchor("SLEEP-Q1","SLEEP-F04","단이가 더 놀고 싶어서 잠들기 싫어한다.","SLEEP-SPK-GUIDE",List.of("SLEEP-SPK-GUIDE"),List.of(),null,null,null,List.of(),List.of(),false,true);
  String first=reply(client,anchor,tv,child,null,"NONE");
  assertThat(first).contains("?");results.add(Map.of("case","TV 이어 묻기","reply",first));
  tv.add(new DialogueInput.Turn("CHILD",child));tv.add(new DialogueInput.Turn("CHARACTER",first));
  String help=reply(client,anchor,tv,"도와줘",new DialogueInput.Help(1,1,"더 하고 싶었던 놀이를 하나 떠올려 볼까?"),"NONE");
  assertThat(help).doesNotContain("놀이", "만들기");
  results.add(Map.of("case","TV 대답 뒤 첫 도움","reply",help));
  tv.add(new DialogueInput.Turn("CHILD","도와줘"));tv.add(new DialogueInput.Turn("CHARACTER",help));
  String again=reply(client,anchor,tv,"도와줘",new DialogueInput.Help(1,1,"더 하고 싶었던 놀이를 하나 떠올려 볼까?"),"NONE");
  assertThat(again).isNotEqualTo(help).doesNotContain("놀이", "만들기");results.add(Map.of("case","반복 도움","reply",again));
  var flag=new Anchor("SLEEP-Q2","SLEEP-F08","두두의 종이 깃발이 자꾸 떨어진다.","SLEEP-SPK-GUIDE",List.of("SLEEP-SPK-GUIDE"),List.of(),null,null,null,List.of("두두가 노란 양말로 깃발을 만드는 원작 해결책"),List.of(),false,true);
  var history=List.of(new DialogueInput.Turn("CHARACTER","깃발을 어떻게 붙일 수 있을까?"),new DialogueInput.Turn("CHILD","색종이를 구멍 사이에 뭉쳐서 끼우면 안 돼?"),new DialogueInput.Turn("CHARACTER","색종이를 뭉쳐서 끼우는 생각이구나! 잘 고정될 것 같아?"));
  String returned=reply(client,flag,history,"그건 잘 모르겠는데.",null,"SUGGEST_RETURN");
  assertThat(returned).doesNotContain("네 방법을 이야기", "색종이를 끼우면 어떻게 될지 이야기", "양말");results.add(Map.of("case","상상 구현 약속 없이 복귀","reply",returned));
  // QA 12-06(#236): 깃발 질문에 방법으로 답하면 바로 이야기로 돌려보내지 않고 이어 묻는다.
  var bad=new ArrayList<String>();
  var asked=List.of(new DialogueInput.Turn("CHARACTER","종이 깃발이 자꾸 떨어지네. 너라면 어떻게 해 보고 싶어?"));
  for (String idea : List.of("테이프로 붙이면 돼","스테이플러로 찍어","돌멩이로 눌러 놓을래","양말에 끼우면 돼?")) {
   String r=reply(client,flag,asked,idea,null,"NONE");
   results.add(Map.of("case","방법 답 이어 묻기: "+idea,"reply",r));
   if (!r.contains("?") || r.matches("(?s).*이야기(에서|속에서|로).*")) bad.add(idea+" -> "+r);
  }
  Files.createDirectories(Path.of("build/eval"));Files.writeString(Path.of("build/eval/reading-qa.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
  assertThat(bad).isEmpty();
 }
 private String reply(OpenRouterClient client,Anchor anchor,List<DialogueInput.Turn> history,String child,DialogueInput.Help help,String wrap) {
  var scene=new DialogueInput.Scene(anchor.summary(),List.of(anchor.summary()),List.of(),anchor.summary());
  var dialogue=new DialogueInput(history,scene,List.of(),anchor.slot(),wrap,help);
  var request=new OpenRouterClient.CompanionRequest(child,"qa08", "나 대신 좀 자 줘!","SLEEP-SPK-GUIDE",List.of("SLEEP-SPK-GUIDE"),anchor.forbiddenKnowledge(),null,dialogue,anchor,null);
  return client.generateCompanionReply(request,RequestDeadline.startingNow(40000)).responseText();
 }
}
