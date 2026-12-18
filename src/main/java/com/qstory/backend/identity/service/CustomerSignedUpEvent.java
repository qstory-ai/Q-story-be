package com.qstory.backend.identity.service;

import java.util.UUID;

/** 고객 계정(보호자·선생님·원장)이 가입을 마쳤다. 가입 트랜잭션이 커밋된 뒤 가입 안내 메일(adminmail)이 받는다. */
public record CustomerSignedUpEvent(UUID userId) {}
