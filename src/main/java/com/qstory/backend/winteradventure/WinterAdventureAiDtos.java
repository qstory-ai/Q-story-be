package com.qstory.backend.winteradventure;

import java.util.List;
import java.util.UUID;

public final class WinterAdventureAiDtos {

    private WinterAdventureAiDtos() {}

    /** 앞서 오간 말 한 줄. from은 child, friend(동글이), guide(큐돌이) 가운데 하나다. */
    public record Turn(String from, String text) {}

    /** 앞선 요일에 아이가 남긴 것. 금요일 큐돌이가 수요일 이야기를 꺼낼 때 쓴다. */
    public record Memory(String summer, String question, List<String> design) {}

    /**
     * 수·금 대화 한 번.
     *
     * <ul>
     *   <li>scene: SUMMER(수, 내 여름 알려주기), ALBUM(수, 사진첩), HELP(수, 큐돌이 도움), RECALL(금, 수요일 떠올리기),
     *   DESIGN(금, 세 단계 만들기)</li>
     *   <li>slot: DESIGN에서 지금 채우는 칸(0~2)</li>
     *   <li>photo: ALBUM·HELP에서 보고 있는 사진 키</li>
     * </ul>
     */
    public record ChatRequest(String scene, String text, List<Turn> history, Memory memory, String photo, Integer slot) {}

    /**
     * 대화 답.
     *
     * <ul>
     *   <li>speaker: FRIEND(동글이) 또는 GUIDE(큐돌이). speakerId로 목소리를 낸다.</li>
     *   <li>understood=false면 아이 말을 기록하지 않고 다시 말해 달라는 답이다.</li>
     *   <li>note: 기록할 짧은 말(아이가 한 말에서만 뽑는다). 없으면 null.</li>
     *   <li>idea: 아이가 스스로 낸 해결 방법(수요일). 금요일에 꺼낸다. 없으면 null.</li>
     *   <li>photo: 다음에 보여 주면 좋은 사진 키. 그대로 두면 null.</li>
     *   <li>needsHelp: 아이가 모르겠다고 하거나 도움을 청했다.</li>
     *   <li>nextQuestion: DESIGN에서 다음 칸을 여는 큐돌이 질문. 마지막 칸이면 null.</li>
     *   <li>alsoNotes: 아이가 한 번에 다음 칸 내용까지 말했으면 그 칸들에 넣을 말.</li>
     * </ul>
     */
    public record ChatReply(String speaker, String speakerId, String text, boolean understood, String note, String idea,
            String photo, boolean needsHelp, String nextQuestion, List<String> alsoNotes) {}

    /** 금요일 작품. draw=false면 정리 글만, true면 그림까지 시작한다. */
    public record WorkRequest(List<String> design, String summer, String question, Boolean draw) {}

    /**
     * 금요일 작품 글과 그림.
     *
     * <ul>
     *   <li>title: 작품 이름. summary: 큐돌이가 만들기 전에 정리해 주는 말(STEP 4).</li>
     *   <li>story: 동글이가 선물을 쓰는 짧은 이야기(STEP 5 장면 ③). reaction: 동글이의 첫 반응.</li>
     *   <li>aftertale: 아이 아이디어에서 나온 웃음 한 줄(장면 ④).</li>
     *   <li>imageJobId: /v1/realtime-images/{id}로 그림을 기다린다. 그림을 못 만들면 null. imageUrl은 이미 다 그렸을 때만.</li>
     * </ul>
     */
    public record WorkReply(String title, String summary, String story, String reaction, String aftertale, UUID imageJobId,
            String imageUrl, String speakerId, String guideSpeakerId) {}
}
