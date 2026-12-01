package com.qstory.backend.provider.openrouter.util;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import com.qstory.backend.companionchat.DialogueInput;
import java.net.http.HttpClient;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
@EnabledIfEnvironmentVariable(named="RUN_LIVE_QUESTION_EVAL", matches="1")
class LiveQuestionEvalTest {
 @Test void variedQuestionsAndChildLedDialogue() throws Exception {
  var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
  when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
  when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
  when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
  var mapper = new ObjectMapper(); var prompts = mock(RoutePromptService.class);
  var client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), prompts, config);
  var results = new ArrayList<Object>(); var previous = new ArrayList<String>();
  String cover = "https://kbghxgejrkebdhjwizbr.supabase.co/storage/v1/object/public/qstory-story-images/sleep-for-me/illustrations/sleep-f01-sofa-island-draft.webp";
  for (int i=0;i<4;i++) {
   String question = client.generateActivityQuestion(new OpenRouterClient.ActivityQuestionInput("PRE_READING", "나 대신 좀 자 줘!", cover, "", "", List.of(), List.copyOf(previous), UUID.randomUUID().toString()), RequestDeadline.startingNow(40000));
   assertThat(question).isNotBlank().doesNotContain("양말", "두두", "아름");
   assertThat(previous).doesNotContain(question); previous.add(question);
   results.add(Map.of("mode", "PRE_READING", "question", question));
  }
  String facts = "단이는 로봇 두두와 논다. 단이는 더 놀고 싶어 두두에게 대신 자 달라고 부탁한다. 두두는 잠을 자지 않는다. 두두는 잠자는 소리를 흉내 내며 서서 잔다.";
  for (String mode : List.of("REPORTER", "AUTHOR", "ROBOT")) {
   var notes = mode.equals("REPORTER") ? List.of("왜 잠을 안 자?", "두두는 로봇이라 잠을 자지 않는다고 했어") : List.of("파란색 긴 팔 로봇이 높은 곳의 장난감을 꺼내 줘. 내가 키가 작아서 그래.");
   String question = client.generateActivityQuestion(new OpenRouterClient.ActivityQuestionInput(mode,"나 대신 좀 자 줘!",null,facts,mode.equals("ROBOT") ? "JOB" : "두두와 달 여행",notes,List.of(),UUID.randomUUID().toString()),RequestDeadline.startingNow(40000));
   results.add(Map.of("mode",mode,"question",question));
  }
  for (String text : List.of("로봇도 진짜 자?", "나도 밤에 더 놀고 싶어.", "로봇이 달에 가서 솜사탕을 먹으면 좋겠어.", "저거!", "몰라.", "깃발 어떻게 만들었어?", "이제 그만할래.")) {
   var input = DialogueInput.fromBody(mapper.valueToTree(Map.of("scene",Map.of("title","팔랑, 툭","storySoFar",List.of(facts),"recentLines",List.of("종이 깃발이 떨어진다. 테이프를 다 썼다."),"visual","방 안의 상자 배와 깃발"),"wrapUp","NONE")));
   var request = new OpenRouterClient.CompanionRequest(text,"p1","나 대신 좀 자 줘!","SLEEP-SPK-GUIDE",List.of("SLEEP-SPK-GUIDE"),List.of("9장에서 양말로 깃발을 만드는 해결책"),null,input,null,null);
   var reply = client.generateCompanionReply(request,RequestDeadline.startingNow(40000));
   assertThat(reply.responseText()).isNotBlank().doesNotContain("양말", "아름");
   if (text.contains("그만")) assertThat(reply.childWantsToEnd()).isTrue();
   else assertThat(reply.childWantsToEnd()).isFalse();
   if (text.contains("솜사탕")) assertThat(reply.interactionMode()).isEqualTo("ANSWER");
   results.add(Map.of("input",text,"reply",reply.responseText(),"kind",reply.replyKind()));
  }
  Files.createDirectories(Path.of("build/eval"));Files.writeString(Path.of("build/eval/live-questions.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
 }
}

