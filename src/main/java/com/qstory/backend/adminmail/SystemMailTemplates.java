package com.qstory.backend.adminmail;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 자동 메일 3종(SystemMail)의 지금 문구를 읽어 값을 채운다. 가입 인증·비밀번호 재설정·기사 도착 메일을 보내는 쪽이 부른다.
 *
 * <p>mail_template 표에 저장된 문구가 없거나, 읽다가 실패하거나, 꼭 있어야 할 자리표시가 빠져 있으면 SystemMail의 기본 문구를 쓴다.
 * 그래서 관리자 화면 저장이 잘못돼도 메일 보내기는 멈추지 않는다. 메일마다 DB를 한 번 읽는다(하루 몇십 통 수준이라 캐시를 두지 않았다).
 */
@Component
public class SystemMailTemplates {

    private static final Logger log = LoggerFactory.getLogger(SystemMailTemplates.class);

    private final AdminMailRepository repository;

    public SystemMailTemplates(AdminMailRepository repository) {
        this.repository = repository;
    }

    /** 저장된 문구(없으면 기본 문구)에 값을 채운 제목과 본문. */
    public SystemMail.Text render(SystemMail kind, Map<String, String> values) {
        return kind.fill(current(kind), values);
    }

    /** 지금 보내는 문구. 저장한 게 없거나 쓸 수 없으면 기본 문구. */
    public SystemMail.Text current(SystemMail kind) {
        return stored(kind).orElse(kind.defaults());
    }

    /** 저장된 문구가 있고 그대로 쓸 수 있을 때만 값이 있다. */
    java.util.Optional<SystemMail.Text> stored(SystemMail kind) {
        try {
            return repository.template(kind.key())
                    .filter(t -> {
                        boolean ok = kind.problem(t.subject(), t.body()) == null;
                        if (!ok) log.warn("system-mail.stored-invalid key={} fallback=default", kind.key());
                        return ok;
                    })
                    .map(t -> new SystemMail.Text(t.subject(), t.body()));
        } catch (RuntimeException e) {
            log.warn("system-mail.read-failed key={} error={} fallback=default", kind.key(), e.getClass().getSimpleName());
            return java.util.Optional.empty();
        }
    }

    /** /v1/admin 화면에 보여 줄 마지막 저장 시각. 저장한 적 없으면 null. */
    java.time.Instant updatedAt(SystemMail kind) {
        return repository.template(kind.key()).map(AdminMailRepository.Template::updatedAt).orElse(null);
    }
}
