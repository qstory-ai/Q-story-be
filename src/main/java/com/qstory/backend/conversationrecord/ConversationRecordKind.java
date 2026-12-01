package com.qstory.backend.conversationrecord;

/** conversation_record 한 행이 무엇을 담는지. 발화 하나가 STT 행과 답변 행 두 개로 남을 수 있다. */
public enum ConversationRecordKind {
    /** 질문 지점에서 녹음이 STT를 거쳐 문장이 된 시점. 답은 아직 없다. */
    QUESTION_TRANSCRIPT,
    /** 질문 지점의 발화(음성 또는 글)가 라우팅되어 캐릭터의 답이 정해진 시점. */
    QUESTION_ROUTE,
    /** 상시 대화에서 녹음이 STT를 거쳐 문장이 된 시점. */
    COMPANION_TRANSCRIPT,
    /** 상시 대화 한 턴 - 아이의 말과 캐릭터의 답. */
    COMPANION_TURN,
    /** 독서 후 활동에서 인물이나 큐돌이가 먼저 건넨 질문(response_text). 아이 말은 아직 없어 child_text는 빈 글. */
    ACTIVITY_QUESTION,
    /** 독서 후 활동에서 아이가 결과에 넣기로 한 자기 생각(꼬마 기자단의 기자의 생각 한마디). */
    ACTIVITY_THOUGHT,
}
