package com.qstory.backend.childstory.dto;

import java.util.Map;

/** activityType은 PRE_READING, REPORTER, AUTHOR, ROBOT 가운데 하나. payload는 비워도 된다. */
public record CreateStoryActivityRequest(String storyId, String activityType, Map<String, Object> payload) {}
