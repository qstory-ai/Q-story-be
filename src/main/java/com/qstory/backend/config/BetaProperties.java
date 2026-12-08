package com.qstory.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 베타 운영 스위치.
 *
 * <p>openAccessAll이 켜져 있으면 로그인한 모든 역할(보호자 포함)에 결제 없이 모든 이야기를 연다. 가격을 아직 받지 않는 기간용이며
 * BETA_OPEN_ACCESS_ALL=false로 끄면 아래 규칙으로 돌아간다. 구독 데이터는 건드리지 않으므로 끄는 순간 예전 결과가 그대로 나온다.
 *
 * <p>openAccessTutorOrg가 켜져 있으면 선생님·관리자 계정에 결제 없이 모든 이야기를 연다 - 보호자는 그대로 이용권이 필요하다.
 * 정식 출시 때 BETA_OPEN_ACCESS_TUTOR_ORG=false로 끈다.
 */
@ConfigurationProperties(prefix = "qstory.beta")
public record BetaProperties(boolean openAccessTutorOrg, boolean openAccessAll) {}
