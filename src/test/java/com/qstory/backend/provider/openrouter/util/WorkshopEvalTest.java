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
@EnabledIfEnvironmentVariable(named="RUN_WORKSHOP_EVAL", matches="1")
class WorkshopEvalTest {
 @Test void realConversationAndWorkUseTheActualNotes() throws Exception {
  var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
  when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
  when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
  when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
  var mapper = new ObjectMapper(); var prompts = mock(RoutePromptService.class);
  var client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), prompts, config);
  var results = new ArrayList<Object>();
  for (String mode : List.of("REPORTER", "AUTHOR")) {
   var input = DialogueInput.fromBody(mapper.valueToTree(Map.of("activity",mode,"workshop",Map.of("topic","달 여행","notes",List.of()))))
    .withWorkshopFacts("단이는 로봇 두두와 친구다. 두두는 잠을 자지 않는다. 그 밖의 사실은 없다.");
   var request = new OpenRouterClient.CompanionRequest(mode.equals("REPORTER") ? "두두는 잠을 자?" : "초록 날개를 달고 달에 가고 싶어", "p1", "나 대신 좀 자 줘!", "SLEEP-SPK-DUDU", List.of("SLEEP-SPK-DUDU"), List.of(), null, input, null, null);
   var reply = client.generateCompanionReply(request, RequestDeadline.startingNow(40000));
   assertThat(reply.responseText()).isNotBlank().doesNotContain("아름", "양말 깃발");
   results.add(Map.of("activity",mode,"reply",reply.responseText()));
  }
  for (String mode : List.of("REPORTER", "AUTHOR", "ROBOT")) {
   var work = client.generateActivityWork(mode,"합성 이야기","로봇 친구는 잠을 자지 않는다.",
    List.of("세모 머리에 초록 날개가 있는 로봇", "로봇이 꽃에 물을 줘", "꽃이 목말라 보여서"), RequestDeadline.startingNow(60000));
   assertThat(work.path("body").asText()).contains("초록").doesNotContain("아름", "무지개 바퀴");
   results.add(Map.of("activity",mode,"work",work));
  }
  Files.createDirectories(Path.of("build/eval")); Files.writeString(Path.of("build/eval/workshop.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
 }
}
