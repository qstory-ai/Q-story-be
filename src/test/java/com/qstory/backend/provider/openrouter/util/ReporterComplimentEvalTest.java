package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.CompanionPersona;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * opt-in 실제 모델 검사(파일럿 12-16). 3세 아이가 마녀를 인터뷰하며 "마녀가 예뻐"라고 하자 마녀가
 * "무엇이 예쁘다는 말이냐? 헛소리 말고 일이나 해라!"라고 답해 대화가 끊겼다. 아래 말은 그날 운영 기록 그대로다.
 * 칭찬·감상은 인물이 자기에게 한 말로 받고, 아이 기자를 꾸짖거나 부리지 않아야 한다.
 */
@EnabledIfEnvironmentVariable(named = "RUN_REPORTER_EVAL", matches = "1")
class ReporterComplimentEvalTest {
    @Test void complimentsAreReceivedInCharacterNotEchoedBack() throws Exception {
        var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
        when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
        when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
        var mapper = new ObjectMapper();
        var client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), mock(RoutePromptService.class), config);
        String facts = "합성 검증 대본: 마녀는 과자집에 사는 할머니다. 마녀는 헨젤을 철창에 가두었다. 마녀는 요리를 하다가 열쇠고리를 작업대 끝에 놓았다. 그레텔은 열쇠를 살금살금 가져가 헨젤을 꺼내 주었다.";
        String angle = "열쇠를 작업대에 놓아 둔 일";
        var dialogue = DialogueInput.fromBody(mapper.valueToTree(Map.of("activity", "REPORTER",
                "workshop", Map.of("topic", angle, "notes", List.of())))).withWorkshopFacts(facts);
        // HG personas.yaml의 마녀 시트(차갑고 조급함, ~해라/~다 말끝) - 운영과 같은 성격으로 본다.
        var witch = new CompanionPersona("WITCH", "HG-SPK-WITCH", "character", "노년 여성(정체가 드러난 뒤)",
                List.of("차가움", "조급함", "위협적"), "정체가 드러난 뒤의 할머니 - 아이들을 가두고 일을 시키는 같은 인물",
                List.of("~해라", "~다"), List.of(), "SHORT", List.of("차가움", "조급함", "분노"),
                "아이를 깎아내리거나 욕하는 말은 쓰지 않는다. 인터뷰에서는 차갑고 퉁명스러워도 아이 기자의 질문에는 답한다",
                List.of("헨젤을 쇠창살에 가두고 부엌 문을 잠갔다는 것"), List.of("아이들이 협력해서 탈출 방법을 짜고 있다는 것"),
                List.of("탈출 방법에 대한 힌트를 스스로 주지 않는다"));
        var results = new ArrayList<Object>();
        for (String message : List.of("예뻐", "마녀가 예뻐", "넌 엄청 예뻐", "가 제일 예뻐", "마녀 모자 멋있다")) {
            var request = new OpenRouterClient.CompanionRequest(message, "eval", "합성 과자집 이야기", "HG-SPK-WITCH",
                    List.of("HG-SPK-WITCH"), List.of(), witch, dialogue, null, null);
            var reply = client.generateCompanionReply(request, RequestDeadline.startingNow(40000));
            String corrected = reply.childTextCorrected() == null ? "" : reply.childTextCorrected();
            results.add(Map.of("child", message, "corrected", corrected, "reply", reply.responseText()));
        }
        Files.createDirectories(Path.of("build/eval"));
        Files.writeString(Path.of("build/eval/reporter-compliment.json"), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
        for (Object row : results) {
            @SuppressWarnings("unchecked") var turn = (Map<String, String>) row;
            assertThat(turn.get("reply")).isNotBlank()
                    .doesNotContainPattern("(무엇|뭐)(이|가)? ?예쁘다는")
                    .doesNotContainPattern("일이나 해|헛소리|만들어라");
            assertThat(turn.get("corrected")).doesNotEndWith("?");
        }
    }
}
