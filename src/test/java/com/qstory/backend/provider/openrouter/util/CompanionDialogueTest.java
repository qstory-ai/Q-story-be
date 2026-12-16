package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.ActionFamily;
import com.qstory.backend.story.Anchor;
import com.qstory.backend.story.ChildFacingTerms;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Q-31 그레텔 대화: 대화 기록·장면이 AI에 실제로 전달되고, 행동 제안은 준비된 범위만 받는지 고정한다. */
class CompanionDialogueTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OpenRouterClient client = client();

    private OpenRouterClient client() {
        RoutePromptService prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn("위험한 행동은 막는다.");
        return new OpenRouterClient(
                HttpClient.newHttpClient(), objectMapper, new ResponseTextNormalizer(),
                prompts, mock(AppProperties.class, RETURNS_DEEP_STUBS));
    }

    private static Anchor anchorC() {
        return new Anchor(
                "C", "HG-F07", "마녀가 열쇠고리를 작업대 끝에 내려놓았다.", "HG-SPK-GRETEL", List.of("HG-SPK-GRETEL"),
                List.of(), null, "HG-F07-KEYS-TAKEN", null, List.of("결말의 선공개"),
                List.of(
                        new ActionFamily("C_WAIT_FOR_WITCH_TURN", "마녀가 등을 돌릴 때까지 기다린다.", "좋아", "요약", "b1", "a1", List.of()),
                        new ActionFamily("C_DISTRACT_AND_TAKE_KEYS", "헨젤이 마녀를 부르는 동안 가져온다.", "좋아", "요약", "b2", "a2", List.of())),
                false);
    }

    private JsonNode json(String value) {
        try {
            return objectMapper.readTree(value);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private OpenRouterClient.CompanionRequest request(DialogueInput dialogue, Anchor inviteAnchor) {
        return new OpenRouterClient.CompanionRequest(
                "헨젤이 마녀를 부르면 돼", "v6", "헨젤과 그레텔", "HG-SPK-GRETEL", List.of("HG-SPK-GRETEL"),
                List.of("마녀의 계획"), null, dialogue, inviteAnchor);
    }

    @Test
    void dialogueInputKeepsRecentTurnsAndDropsMalformedOnes() {
        StringBuilder history = new StringBuilder("[");
        for (int i = 0; i < 15; i++) {
            history.append("{\"role\":\"CHILD\",\"text\":\"말").append(i).append("\"},");
        }
        history.append("{\"role\":\"ROBOT\",\"text\":\"무시\"},{\"role\":\"CHARACTER\",\"text\":\"\"}]");
        DialogueInput input = DialogueInput.fromBody(json(
                "{\"history\":" + history + ",\"anchorId\":\"  \",\"wrapUp\":\"LOUD\","
                        + "\"scene\":{\"title\":\"잠긴 부엌\",\"storySoFar\":[\"1\"],\"recentLines\":[\"그레텔: 열쇠가 저기 있어.\"],\"visual\":\"작업대 끝 열쇠고리\"}}"));

        assertThat(input.history()).hasSize(DialogueInput.MAX_HISTORY_TURNS);
        assertThat(input.history().get(0).text()).isEqualTo("말3");
        assertThat(input.anchorId()).isNull();
        assertThat(input.wrapUp()).isEqualTo("NONE");
        assertThat(input.scene().visual()).isEqualTo("작업대 끝 열쇠고리");
    }

    @Test
    void historySceneAndPreparedActionsReachThePayload() {
        DialogueInput dialogue = DialogueInput.fromBody(json(
                "{\"history\":[{\"role\":\"CHILD\",\"text\":\"열쇠는 어디 있어?\"},{\"role\":\"CHARACTER\",\"text\":\"작업대 끝에 있어.\"}],"
                        + "\"scene\":{\"title\":\"들키지 않고 열쇠를 가져오려면\",\"storySoFar\":[\"부엌에 갇혔다\"],"
                        + "\"recentLines\":[\"그레텔: 열쇠가 저기 있어.\"],\"visual\":\"요리하는 마녀\"},"
                        + "\"executedActions\":[\"잠깐 새를 지켜봤다\"],\"anchorId\":\"HG-Q-C\",\"wrapUp\":\"SUGGEST_RETURN\"}"));
        JsonNode payload = client.companionUserPayload(request(dialogue, anchorC()));

        assertThat(payload.path("conversationSoFar")).hasSize(2);
        assertThat(payload.path("conversationSoFar").get(1).path("who").asText()).isEqualTo("you");
        assertThat(payload.path("currentScene").path("linesJustHeard").get(0).asText()).contains("열쇠가 저기 있어");
        assertThat(payload.path("currentScene").path("visibleInPicture").asText()).isEqualTo("요리하는 마녀");
        assertThat(payload.path("actionsAlreadyTaken").get(0).asText()).isEqualTo("잠깐 새를 지켜봤다");
        assertThat(payload.path("questionInvite").path("preparedActions")).hasSize(2);
        assertThat(payload.path("wrapUp").asText()).isEqualTo("SUGGEST_RETURN");
        // 앵커 자신의 "말하면 안 되는 것"도 합쳐진다.
        assertThat(payload.path("forbiddenKnowledge").toString()).contains("결말의 선공개");
    }

    @Test
    void promptAnswersBrieflyThenReturnsTheThinkingToTheChild() {
        String chat = client.companionSystemPrompt(request(DialogueInput.empty(), null));

        assertThat(chat).contains("먼저 그 질문에 답한다");
        assertThat(chat).contains("사실은 1~2문장으로 짧게");
        assertThat(chat).contains("생각을 아이에게 돌려줄 수 있다");
        // V2_2: 되묻기는 두 번에 한 번쯤, 쉬운 말(10/19 QA).
        assertThat(chat).contains("아이가 더 탐색하려 할 때만");
        assertThat(chat).contains("매번 '너는 ~ 것 같아?'로 끝내지 않고");
        assertThat(chat).contains("'손을 늘리다', '밑기둥'");
        assertThat(chat).contains("모르는 사실은 솔직히 말한다");
        assertThat(chat).contains("앞에서 한 답을 되풀이하지 않는다");
        // 매번 묻지는 않는다 - 감정·작별·이야기 계속에는 질문하지 않는다.
        assertThat(chat).contains("매번 질문하지는 않는다");
        assertThat(chat).contains("이야기를 계속 듣고 싶다고 하면 질문하지 않고");
        assertThat(chat).contains("proposedActionFamilyId는 항상 null");
        assertThat(chat).contains("할 일을 '~해 보자'고 제안하거나 약속하지 않는다");

        String invite = client.companionSystemPrompt(request(DialogueInput.empty(), anchorC()));
        assertThat(invite).contains("preparedActions");
        assertThat(invite).contains("아직 실행했다고 말하지 않는다");
        assertThat(invite).contains("아이가 그것에 동의하면");
        assertThat(invite).contains("preparedActions에 있는 행동만 제안한다");
        assertThat(invite).doesNotContain("대화만 하는 곳이다");
    }

    @Test
    void inviteWithoutPreparedActionsForbidsProposingThingsToDo() {
        Anchor talkOnly = new Anchor(
                "B", "HG-F05", "과자집 문 앞", "HG-SPK-GRETEL", List.of("HG-SPK-GRETEL"),
                List.of(), null, "HG-F05-ENTER-HOUSE", null, List.of(), List.of(), false);
        String prompt = client.companionSystemPrompt(request(DialogueInput.empty(), talkOnly));

        assertThat(prompt).contains("아이의 경험과 상상을 듣는 질문초대");
        assertThat(prompt).contains("이야기에서 같이 보자");
        // QA 12-03: 개입 질문 답에 한두 번은 이어 묻고, 아이 방법이 이야기에 나올 것처럼 말하지 않는다.
        assertThat(prompt).contains("그 답에서 이어지는 구체적인 질문 하나로 대화를 잇는다");
        assertThat(prompt).contains("아이가 낸 방법이나 생각이 이야기에 나올 것처럼 말하지 않는다");
        // QA 12-06(#236): 질문에 방법으로 답하면 '하자'는 요청이 아니라 답이다. 바로 이야기로 돌려보내지 않는다.
        assertThat(prompt).contains("이야기에서 하자는 요청이 아니라 질문에 대한 답이다");
        assertThat(prompt).contains("이야기로 돌아가자는 말은 wrapUp이 NONE이 아니거나");
        assertThat(prompt).contains("원작과 같아도 맞다고 확인하지 않고");
        assertThat(prompt).doesNotContain("좋은 생각이라고 받아 주되 '이야기 속 인물들이 어떻게 하는지 이야기에서 같이 보자'처럼 이야기에서 보게 된다고 말한다");
    }

    @Test
    void helpFollowsTheLatestQuestionAndAnswer() {
        String prompt = client.companionSystemPrompt(request(withHelp("HG-Q-C"), anchorC()));
        assertThat(prompt).contains("마지막 질문과 아이의 마지막 답에 맞춘다");
        assertThat(prompt).contains("같은 도움을 또 누르면 앞 도움과 다른 단서를 준다");
    }

    private static DialogueInput withHelp(String anchorId) {
        return new DialogueInput(
                List.of(new DialogueInput.Turn("CHILD", "어떤 방법이 있을까?")), null, List.of(), anchorId, "NONE",
                new DialogueInput.Help(1, 4, "마녀가 두 열쇠를 작업대 끝에 내려놨어."));
    }

    @Test
    void helpRequestCarriesTheStepHintOnlyInsideAnInvite() {
        JsonNode payload = client.companionUserPayload(request(withHelp("HG-Q-C"), anchorC()));
        assertThat(payload.path("helpRequest").path("step").asInt()).isEqualTo(1);
        assertThat(payload.path("helpRequest").path("totalSteps").asInt()).isEqualTo(4);
        assertThat(payload.path("helpRequest").path("hint").asText()).contains("작업대 끝");
        assertThat(payload.path("conversationSoFar")).hasSize(1);
        assertThat(client.companionSystemPrompt(request(withHelp("HG-Q-C"), anchorC())))
                .contains("helpRequest.hint는 이번 도움 단계에서 줄 도움의 방향")
                .contains("이미 나온 내용은 되풀이하지 않고");

        // 상시 대화에는 도움 단계가 없다.
        assertThat(client.companionUserPayload(request(withHelp(null), null)).has("helpRequest")).isFalse();
    }

    @Test
    void helpFieldIsReadOnlyWhenWellFormed() {
        DialogueInput ok = DialogueInput.fromBody(json(
                "{\"anchorId\":\"HG-Q-A\",\"help\":{\"step\":2,\"total\":3,\"hint\":\"너는 어떤 게 더 궁금해?\"}}"));
        assertThat(ok.help()).isEqualTo(new DialogueInput.Help(2, 3, "너는 어떤 게 더 궁금해?"));
        assertThat(DialogueInput.fromBody(json("{\"help\":{\"step\":4,\"total\":3,\"hint\":\"x\"}}")).help()).isNull();
        assertThat(DialogueInput.fromBody(json("{\"help\":{\"step\":1,\"total\":3,\"hint\":\" \"}}")).help()).isNull();
        assertThat(DialogueInput.fromBody(json("{}")).help()).isNull();
    }

    @Test
    void helpReplyNeverAsksToOfferHelpAgain() {
        String reply = "{\"interactionMode\":\"ANSWER\",\"responseText\":\"열쇠가 작업대 끝에 있어. 너라면 언제 가져올 것 같아?\","
                + "\"speakerId\":\"HG-SPK-GRETEL\",\"topicTag\":null,\"toneTag\":null,\"valueTag\":null,"
                + "\"replyKind\":\"ANSWER\",\"childWantsToEnd\":false,\"childMeaning\":\"도움을 청함\","
                + "\"asksForHelp\":true,\"proposedActionFamilyId\":null}";
        assertThat(client.validateCompanionReply(json(reply), request(withHelp("HG-Q-C"), anchorC())).asksForHelp()).isFalse();
        assertThat(client.validateCompanionReply(json(reply), request(DialogueInput.empty(), anchorC())).asksForHelp()).isTrue();
    }

    @Test
    void anchoredHelpFocusesOnTheQuestionJustAsked() {
        // QA 12-11: "왜 반짝이는 나뭇잎을 골랐어?" 뒤 도와줘에 미리 쓴 도움 대사대로 다른 것을 물었다.
        var dialogue = new DialogueInput(
                List.of(new DialogueInput.Turn("CHILD", "반짝이는 나뭇잎"),
                        new DialogueInput.Turn("CHARACTER", "왜 반짝이는 나뭇잎을 골랐어?"),
                        new DialogueInput.Turn("CHILD", "도와줘")),
                null, List.of(), "HG-Q-C", "NONE", new DialogueInput.Help(2, 4, "어떤 길로 가면 좋을까?"));
        JsonNode help = client.companionUserPayload(request(dialogue, anchorC())).path("helpRequest");
        assertThat(help.path("questionToHelpWith").asText()).isEqualTo("왜 반짝이는 나뭇잎을 골랐어?");
        assertThat(help.has("childLastAnswer")).isFalse();
        assertThat(help.path("childHasSpoken").asBoolean()).isTrue();
        assertThat(help.path("hint").asText()).isEqualTo("어떤 길로 가면 좋을까?");
        assertThat(client.companionSystemPrompt(request(dialogue, anchorC())))
                .contains("hint가 이 질문과 다른 것을 물으면 hint를 따르지 않고 이 질문을 돕는다");
    }

    @Test
    void freeHelpWorksInEverydayChatWithoutAnInvite() {
        var opening = new DialogueInput(List.of(new DialogueInput.Turn("CHARACTER", "뭐가 궁금해?")), null, List.of(), null, "NONE",
                new DialogueInput.Help(1, 0, ""));
        var request = request(opening, null);
        JsonNode help = client.companionUserPayload(request).path("helpRequest");
        assertThat(help.path("totalSteps").asInt()).isZero();
        assertThat(help.has("hint")).isFalse();
        assertThat(help.path("questionToHelpWith").asText()).isEqualTo("뭐가 궁금해?");
        assertThat(help.path("childHasSpoken").asBoolean()).isFalse();
        String prompt = client.companionSystemPrompt(request);
        assertThat(prompt).contains("궁금해할 만한 질문 예시를 1~2개").contains("미리 쓴 도움 대사(hint)는 없다")
                .doesNotContain("helpRequest.hint는 이번 도움 단계");

        var midway = new DialogueInput(
                List.of(new DialogueInput.Turn("CHILD", "마녀는 왜 과자집에 살아?"),
                        new DialogueInput.Turn("CHARACTER", "아이들이 좋아하는 걸로 꾀려는 걸까? 너는 어떻게 생각해?")),
                null, List.of(), null, "NONE", new DialogueInput.Help(1, 0, ""));
        JsonNode mid = client.companionUserPayload(request(midway, null)).path("helpRequest");
        assertThat(mid.path("childHasSpoken").asBoolean()).isTrue();
        assertThat(mid.path("questionToHelpWith").asText()).startsWith("아이들이 좋아하는");
        assertThat(client.validateCompanionReply(json("{\"interactionMode\":\"ANSWER\",\"responseText\":\"과자로 꾀려는 걸까?\","
                + "\"speakerId\":\"HG-SPK-GRETEL\",\"topicTag\":null,\"toneTag\":null,\"valueTag\":null,"
                + "\"replyKind\":\"ANSWER\",\"childWantsToEnd\":false,\"childMeaning\":\"도움\","
                + "\"asksForHelp\":true,\"proposedActionFamilyId\":null}"), request(midway, null)).asksForHelp()).isFalse();
    }

    @Test
    void freeHelpParsesAndReachesTheCoverChatOnly() {
        assertThat(DialogueInput.fromBody(json("{\"help\":{\"step\":2,\"total\":0,\"hint\":\"\"}}")).help())
                .isEqualTo(new DialogueInput.Help(2, 0, ""));
        assertThat(DialogueInput.fromBody(json("{\"help\":{\"step\":0,\"total\":0,\"hint\":\"\"}}")).help()).isNull();
        assertThat(DialogueInput.fromBody(json("{\"help\":{\"step\":11,\"total\":0,\"hint\":\"\"}}")).help()).isNull();

        var cover = new DialogueInput(List.of(new DialogueInput.Turn("CHARACTER", "표지를 보니 어떤 기분이 들어?")), null, List.of(),
                null, "NONE", new DialogueInput.Help(1, 0, ""), null, true);
        assertThat(cover.help()).isNotNull();
        var request = request(cover, null);
        assertThat(client.companionUserPayload(request).path("helpRequest").path("questionToHelpWith").asText())
                .isEqualTo("표지를 보니 어떤 기분이 들어?");
        assertThat(client.companionSystemPrompt(request)).contains("표지 이미지에 실제로 보이는 것을 바탕으로");

        // 표지 대화에 섞여 온 단계 도움은 버린다.
        var stepped = new DialogueInput(List.of(), null, List.of(), null, "NONE", new DialogueInput.Help(1, 3, "x"), null, true);
        assertThat(stepped.help()).isNull();
    }

    @Test
    void coverHelpAnchorsOnTheQuestionQdoriJustAsked() {
        // QA 12-15: 표지 첫 질문 "…어떤 맛이 날 것 같아?" 뒤 도와줘가 새 소재와 "너는 뭐가 궁금해?"를 꺼냈다.
        var cover = new DialogueInput(
                List.of(new DialogueInput.Turn("CHARACTER", "과자로 만든 집이 보여! 저 지붕은 어떤 맛이 날 것 같아?"),
                        new DialogueInput.Turn("CHILD", "도와줘")),
                null, List.of(), null, "NONE", new DialogueInput.Help(1, 0, ""), null, true);
        var request = request(cover, null);
        JsonNode help = client.companionUserPayload(request).path("helpRequest");
        assertThat(help.path("questionToHelpWith").asText()).endsWith("어떤 맛이 날 것 같아?");
        assertThat(help.path("childHasSpoken").asBoolean()).isFalse();
        assertThat(help.path("focus").asText()).isEqualTo("LAST_QUESTION");
        assertThat(client.companionSystemPrompt(request))
                .contains("focus가 LAST_QUESTION이면")
                .contains("childHasSpoken과 상관없이 이 질문을 돕는다")
                .contains("'너는 뭐가 궁금해?'로 바꿔 묻지 않는다");

        // 아이가 답한 뒤에는 그 답에서 잇고, 붙잡을 질문이 없을 때만 궁금한 것 예시를 든다.
        var answered = new DialogueInput(
                List.of(new DialogueInput.Turn("CHARACTER", "저 지붕은 어떤 맛이 날 것 같아?"),
                        new DialogueInput.Turn("CHILD", "초코 맛")),
                null, List.of(), null, "NONE", new DialogueInput.Help(1, 0, ""), null, true);
        assertThat(client.companionUserPayload(request(answered, null)).path("helpRequest").path("focus").asText())
                .isEqualTo("CHILD_ANSWER");
        var nothing = new DialogueInput(List.of(new DialogueInput.Turn("CHARACTER", "같이 표지를 보자.")),
                null, List.of(), null, "NONE", new DialogueInput.Help(1, 0, ""), null, true);
        assertThat(client.companionUserPayload(request(nothing, null)).path("helpRequest").path("focus").asText())
                .isEqualTo("OPEN");
    }

    @Test
    void oldWomanIsNeverSentToOrReturnedFromTheModel() {
        DialogueInput dialogue = DialogueInput.fromBody(json(
                "{\"scene\":{\"title\":\"과자집 문 앞의 초대\",\"storySoFar\":[],"
                        + "\"recentLines\":[\"노파: 안에서 따뜻한 빵을 먹고 좀 쉬었다 가렴.\"],\"visual\":\"문을 연 노파\"}}"));
        var terms = ChildFacingTerms.forScene("HG", "HG-F05", dialogue.scene().recentLines());
        var request = new OpenRouterClient.CompanionRequest(
                "저 노파는 누구야?", "v6", "헨젤과 그레텔", "HG-SPK-GRETEL", List.of("HG-SPK-GRETEL"),
                List.of("과자집 노파의 정체"), null, dialogue, null, terms);

        String sentPayload = terms.apply(client.companionUserPayload(request).toString());
        assertThat(sentPayload).doesNotContain("노파").contains("할머니: 안에서");
        String prompt = client.companionSystemPrompt(request);
        assertThat(prompt).contains("'할머니'라고 부른다").doesNotContain("'마녀'라고 부른다");
        // 호칭 규칙 문장 안의 금지어 언급 말고는 "노파"가 없다.
        assertThat(prompt.replace("'노파'라는 말은 쓰지 않는다", "")).doesNotContain("노파");

        String reply = "{\"interactionMode\":\"ANSWER\",\"responseText\":\"처음 보는 노파야. 너는 어떤 분 같아?\","
                + "\"speakerId\":\"HG-SPK-GRETEL\",\"topicTag\":null,\"toneTag\":null,\"valueTag\":null,"
                + "\"replyKind\":\"ANSWER\",\"childWantsToEnd\":false,\"childMeaning\":\"노파가 누구인지 궁금함\","
                + "\"asksForHelp\":false,\"proposedActionFamilyId\":null}";
        var validated = client.validateCompanionReply(json(reply), request);
        assertThat(validated.responseText()).isEqualTo("처음 보는 할머니야. 너는 어떤 분 같아?");
        assertThat(validated.childMeaning()).isEqualTo("할머니가 누구인지 궁금함");
    }

    @Test
    void proposedActionIsKeptOnlyWhenItIsOneOfThisInvitesPreparedActions() {
        String reply = "{\"interactionMode\":\"ANSWER\",\"responseText\":\"헨젤이 부르는 동안 내가 열쇠를 가져오자는 거지?\","
                + "\"speakerId\":\"HG-SPK-GRETEL\",\"topicTag\":null,\"toneTag\":null,\"valueTag\":null,"
                + "\"replyKind\":\"ANSWER\",\"childWantsToEnd\":false,\"childMeaning\":\"헨젤이 마녀를 부르자\","
                + "\"asksForHelp\":false,\"proposedActionFamilyId\":\"%s\"}";

        var invite = client.validateCompanionReply(
                json(reply.formatted("C_DISTRACT_AND_TAKE_KEYS")), request(DialogueInput.empty(), anchorC()));
        assertThat(invite).isNotNull();
        assertThat(invite.proposedActionFamilyId()).isEqualTo("C_DISTRACT_AND_TAKE_KEYS");

        var otherAnchor = client.validateCompanionReply(
                json(reply.formatted("A_OBSERVE_BIRD")), request(DialogueInput.empty(), anchorC()));
        assertThat(otherAnchor.proposedActionFamilyId()).isNull();

        var freeChat = client.validateCompanionReply(
                json(reply.formatted("C_DISTRACT_AND_TAKE_KEYS")), request(DialogueInput.empty(), null));
        assertThat(freeChat.proposedActionFamilyId()).isNull();
    }

    @Test
    void unknownReplyKindIsRejected() {
        String reply = "{\"interactionMode\":\"ANSWER\",\"responseText\":\"그렇구나.\",\"speakerId\":\"HG-SPK-GRETEL\","
                + "\"topicTag\":null,\"toneTag\":null,\"valueTag\":null,\"replyKind\":\"LECTURE\",\"childWantsToEnd\":false,"
                + "\"childMeaning\":\"\",\"asksForHelp\":false,\"proposedActionFamilyId\":null}";
        assertThat(client.validateCompanionReply(json(reply), request(DialogueInput.empty(), null))).isNull();
    }

    /** 10/21 QA: 4화 도와줘에서 그레텔이 아이를 "오빠"라고 불렀다 - 페르소나 말버릇이 아이에게 그대로 나온 것. */
    @Test
    void replyToTheChildNeverOpensWithAStoryVocative() {
        String reply = "{\"interactionMode\":\"ANSWER\",\"responseText\":\"%s\",\"speakerId\":\"HG-SPK-GRETEL\","
                + "\"topicTag\":null,\"toneTag\":null,\"valueTag\":null,\"replyKind\":\"ANSWER\",\"childWantsToEnd\":false,"
                + "\"childMeaning\":\"\",\"asksForHelp\":false,\"proposedActionFamilyId\":null}";
        var request = request(DialogueInput.empty(), null);

        assertThat(client.validateCompanionReply(json(reply.formatted("오빠, 저기 봐! 새가 또 돌아봤어.")), request).responseText())
                .isEqualTo("저기 봐! 새가 또 돌아봤어.");
        assertThat(client.validateCompanionReply(json(reply.formatted("응, 알겠어. 헨젤! 저기 새가 있어.")), request).responseText())
                .isEqualTo("응, 알겠어. 저기 새가 있어.");
        // 3인칭으로 오빠를 말하는 건 그대로.
        assertThat(client.validateCompanionReply(json(reply.formatted("오빠가 돌을 주웠어. 너는 뭐가 궁금해?")), request).responseText())
                .isEqualTo("오빠가 돌을 주웠어. 너는 뭐가 궁금해?");
        assertThat(client.earlyResponseText("오빠, 저기 봐!", request)).isEqualTo("저기 봐!");
    }
    /** 12-12 QA: 음성으로 받아 적은 아이 말이 받침·띄어쓰기·물음표가 틀려 보였다 - 같은 응답에서 다듬은 글을 받는다. */
    @Test
    void correctedChildTextIsKeptOnlyWhenItFixesSpellingNotMeaning() {
        assertThat(OpenRouterClient.correctedChildText(json("\"헨젤이 마녀를 부르면 돼?\""), "헨젤이마녀를 부르면 되"))
                .isEqualTo("헨젤이 마녀를 부르면 돼?");
        assertThat(OpenRouterClient.correctedChildText(json("\"열쇠는 어디 있어?\""), "열쇠는 어디있어"))
                .isEqualTo("열쇠는 어디 있어?");
        assertThat(OpenRouterClient.correctedChildText(json("\"과자 먹었어.\""), "과자 먹엇어")).isEqualTo("과자 먹었어.");
        // 고칠 게 없거나 빈 글이면 null.
        assertThat(OpenRouterClient.correctedChildText(json("\"\""), "응")).isNull();
        assertThat(OpenRouterClient.correctedChildText(json("\"그래\""), "그래")).isNull();
        assertThat(OpenRouterClient.correctedChildText(json("null"), "그래")).isNull();
        // 뜻을 바꿔 다시 쓴 글은 받지 않는다.
        assertThat(OpenRouterClient.correctedChildText(json("\"마녀를 오븐에 밀어 버리자\""), "헨젤이 마녀를 부르면 돼")).isNull();
        assertThat(OpenRouterClient.correctedChildText(json("\"아니\""), "응")).isNull();
    }

    @Test
    void correctedChildTextReachesTheSchemaPromptAndReply() {
        var request = request(DialogueInput.empty(), null);
        assertThat(client.companionSystemPrompt(request)).contains("childTextCorrected");
        String reply = "{\"interactionMode\":\"ANSWER\",\"responseText\":\"좋은 생각이야.\",\"speakerId\":\"HG-SPK-GRETEL\","
                + "\"topicTag\":null,\"toneTag\":null,\"valueTag\":null,\"replyKind\":\"ANSWER\",\"childWantsToEnd\":false,"
                + "\"childMeaning\":\"\",\"childTextCorrected\":\"%s\",\"asksForHelp\":false,\"proposedActionFamilyId\":null}";
        assertThat(client.validateCompanionReply(json(reply.formatted("헨젤이 마녀를 부르면 돼.")), request).childTextCorrected())
                .isEqualTo("헨젤이 마녀를 부르면 돼.");
        assertThat(client.validateCompanionReply(json(reply.formatted("")), request).childTextCorrected()).isNull();
        // 칸이 빠진 예전 답도 그대로 받는다.
        assertThat(client.validateCompanionReply(json(reply.replace(",\"childTextCorrected\":\"%s\"", "")), request))
                .isNotNull();
    }
}
