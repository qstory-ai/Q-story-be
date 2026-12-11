package com.qstory.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * QA 제보와 노션 QA 카드 연동 설정(qstory.qa-notion). 토큰이 비어 있거나 enabled=false면 아무것도 하지 않는다.
 * 토큰은 노션 통합(integration) 비밀값이라 로그에 찍지 않는다. QA 카드 DB를 그 통합에 공유해 둬야 한다.
 *
 * @param siteUrl 카드의 원본 칸에 넣을 QA 페이지 주소(예: https://qa.qstory.ai.kr)
 * @param label 카드 제목 앞에 붙일 서버 이름(예: 개발). 비우면 붙이지 않는다.
 */
@ConfigurationProperties(prefix = "qstory.qa-notion")
public record QaNotionProperties(Boolean enabled, String token, String databaseId, String siteUrl, String label) {

    public boolean on() {
        return !Boolean.FALSE.equals(enabled) && DiscordProperties.notBlank(token) && DiscordProperties.notBlank(databaseId);
    }

    public String labelPrefix() {
        return DiscordProperties.notBlank(label) ? "[" + label.trim() + "] " : "";
    }

    public String issueUrl(String issueId) {
        String base = DiscordProperties.notBlank(siteUrl) ? siteUrl.trim().replaceAll("/+$", "") : "https://qa.qstory.ai.kr";
        return base + "/admin/issues?issue=" + issueId;
    }
}
