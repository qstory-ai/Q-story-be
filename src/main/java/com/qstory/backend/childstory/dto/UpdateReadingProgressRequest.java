package com.qstory.backend.childstory.dto;

/** status는 IN_PROGRESS 또는 COMPLETED. sceneId를 비우면 저장된 장면을 그대로 둔다. */
public record UpdateReadingProgressRequest(String sceneId, String status) {}
