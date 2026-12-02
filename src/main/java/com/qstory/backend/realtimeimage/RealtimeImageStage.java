package com.qstory.backend.realtimeimage;

/**
 * 그림 한 장을 만드는 실제 단계(db/schema/119). status보다 잘게 나눠 화면이 진행 표시를 그릴 수 있게 한다.
 * QUEUED 자리만 잡음, PROMPT 그림 설명 쓰는 중, DRAWING Higgsfield가 그리는 중, SAVING 줄여서 올리는 중, DONE 끝.
 * 실패하면 status만 FAILED로 바뀌고 stage는 멈춘 단계에 남는다.
 */
public enum RealtimeImageStage {
    QUEUED,
    PROMPT,
    DRAWING,
    SAVING,
    DONE
}
