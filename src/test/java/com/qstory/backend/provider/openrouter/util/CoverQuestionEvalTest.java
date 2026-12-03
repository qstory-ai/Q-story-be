package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Opt-in provider evaluation. Uses public registered book content, no child data. */
@EnabledIfEnvironmentVariable(named="RUN_COVER_QA_EVAL", matches="1")
class CoverQuestionEvalTest {
    @Test void twelveAlternativeQuestionsUseTheRealBookInvitations() throws Exception {
        var config=mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
        when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
        when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
        var mapper=new ObjectMapper();
        var client=new OpenRouterClient(HttpClient.newHttpClient(),mapper,new ResponseTextNormalizer(),mock(RoutePromptService.class),config);
        var book=List.of("너도 자야 하는데 더 놀고 싶었던 적 있어?", "종이 깃발이 자꾸 떨어지네. 너라면 어떻게 해 보고 싶어?");
        var previous=new ArrayList<String>();var results=new ArrayList<Object>();int successes=0;
        for(int i=0;i<12;i++) {
            if(i==6) previous.clear();
            long started=System.nanoTime();
            try {
                String question=client.generateActivityQuestion(new OpenRouterClient.ActivityQuestionInput("PRE_READING", "나 대신 좀 자 줘!",
                        System.getenv("QA_COVER_URL"), "", "표지에서 상상하기",List.of(),List.copyOf(previous),UUID.randomUUID().toString(),"UNKNOWN",book),RequestDeadline.startingNow(30000));
                assertThat(ActivityQuestionGuard.previewsFlagMaking(question,book)).isFalse();
                assertThat(ActivityQuestionGuard.repeats(question,previous)).isFalse();
                results.add(Map.of("index",i+1,"question",question,"elapsedMs",(System.nanoTime()-started)/1_000_000));
                previous.add(question);successes++;
            } catch(RuntimeException failure) {
                results.add(Map.of("index",i+1,"status","safe failure","elapsedMs",(System.nanoTime()-started)/1_000_000));
            }
        }
        Files.createDirectories(Path.of("build/eval"));
        Files.writeString(Path.of("build/eval/cover-questions.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
        assertThat(successes).as("at least 10 of 12 attempts should deliver reviewed questions").isGreaterThanOrEqualTo(10);
    }
}
