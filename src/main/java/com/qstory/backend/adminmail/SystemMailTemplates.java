package com.qstory.backend.adminmail;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 자동 메일(SystemMail)의 지금 문구를 읽어 값을 채운다. 가입 인증·비밀번호 재설정·독서 리포트 도착 메일 등을 보내는 쪽이 부른다.
 *
 * <p>mail_template 표에 저장된 문구가 없거나, 읽다가 실패하거나, 꼭 있어야 할 자리표시가 빠져 있으면 SystemMail의 기본 문구를 쓴다.
 * 그래서 관리자 화면 저장이 잘못돼도 메일 보내기는 멈추지 않는다. 메일마다 DB를 한 번 읽는다(하루 몇십 통 수준이라 캐시를 두지 않았다).
 *
 * <p>HTML로 나가는 메일(SystemMailSlots.has)은 같은 행의 content 칸에 {"slots":{...}}로 칸 문구를 둔다. body 칸은 쓰지 않는다.
 * 글자 본문은 칸 값으로 만든다. 예전에 본문만 저장해 둔 행이면 제목만 쓰고 칸은 기본값이다.
 */
@Component
public class SystemMailTemplates {

    private static final Logger log = LoggerFactory.getLogger(SystemMailTemplates.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 저장된 문구. slots는 HTML 메일이면 기본값까지 채운 칸 값, 글자 메일이면 비어 있다. */
    record Saved(String subject, String body, Map<String, String> slots) {}

    /** HTML 메일 한 통에 필요한 것. 제목과 글자 본문, HTML. */
    public record HtmlMail(SystemMail.Text text, SystemMailHtml.Rendered html) {}

    private final AdminMailRepository repository;

    public SystemMailTemplates(AdminMailRepository repository) {
        this.repository = repository;
    }

    /** 저장된 문구(없으면 기본 문구)에 값을 채운 제목과 본문. */
    public SystemMail.Text render(SystemMail kind, Map<String, String> values) {
        return kind.fill(current(kind), values);
    }

    /**
     * HTML 메일. 지금 제목과 칸 값으로 글자 본문과 HTML을 같이 만든다. product는 고른 상품(BASIC·PREMIUM), purchaseMailOptIn은 사전신청 완료 메일에만 쓴다.
     */
    public HtmlMail renderHtml(SystemMail kind, Map<String, String> values, String product, boolean purchaseMailOptIn) {
        Optional<Saved> saved = saved(kind);
        String subject = saved.map(Saved::subject).orElse(kind.defaultSubject());
        Map<String, String> slots = saved.map(Saved::slots).orElseGet(() -> SystemMailSlots.defaults(kind));
        return html(kind, subject, slots, values, product, purchaseMailOptIn);
    }

    /** 저장 전 문구로도 만들 수 있게 따로 둔다(관리자 미리보기·시험 메일). */
    static HtmlMail html(SystemMail kind, String subject, Map<String, String> slots, Map<String, String> values,
            String product, boolean purchaseMailOptIn) {
        SystemMail.Text text = kind.fill(new SystemMail.Text(subject, SystemMailSlots.text(kind, slots, product)), values);
        if (kind == SystemMail.WINTER_ORDER_PAID) {
            // 할인이 없는 주문은 HTML처럼 글자 본문에서도 할인 줄을 뺀다.
            // 실물책이 없는 기본형도 같은 식으로 실물 모험책 줄을 뺀다.
            text = new SystemMail.Text(text.subject(), text.body().replaceAll("(?m)^(사전 신청 할인|실물 모험책): *\\R", ""));
        }
        return new HtmlMail(text, SystemMailHtml.render(kind, slots, values, product, purchaseMailOptIn));
    }

    /** 지금 보내는 문구. 저장한 게 없거나 쓸 수 없으면 기본 문구. HTML 메일의 본문은 칸 값으로 만든 글자 본문이다. */
    public SystemMail.Text current(SystemMail kind) {
        return stored(kind).orElse(kind.defaults());
    }

    /** 지금 쓰는 칸 값(기본값까지 채움). 글자 메일이면 비어 있다. */
    public Map<String, String> slots(SystemMail kind) {
        return saved(kind).map(Saved::slots).orElseGet(() -> SystemMailSlots.defaults(kind));
    }

    /** 저장된 문구가 있고 그대로 쓸 수 있을 때만 값이 있다. */
    Optional<SystemMail.Text> stored(SystemMail kind) {
        return saved(kind).map(s -> new SystemMail.Text(s.subject(), s.body()));
    }

    Optional<Saved> saved(SystemMail kind) {
        try {
            return repository.template(kind.key()).map(t -> toSaved(kind, t)).filter(s -> {
                String problem = SystemMailSlots.has(kind)
                        ? SystemMailSlots.problem(kind, s.subject(), s.slots())
                        : kind.problem(s.subject(), s.body());
                if (problem != null) log.warn("system-mail.stored-invalid key={} fallback=default", kind.key());
                return problem == null;
            });
        } catch (RuntimeException e) {
            log.warn("system-mail.read-failed key={} error={} fallback=default", kind.key(), e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static Saved toSaved(SystemMail kind, AdminMailRepository.Template t) {
        if (!SystemMailSlots.has(kind)) return new Saved(t.subject(), t.body(), Map.of());
        Map<String, String> slots = SystemMailSlots.merge(kind, readSlots(t.content()));
        return new Saved(t.subject(), SystemMailSlots.text(kind, slots, null), slots);
    }

    @SuppressWarnings("unchecked")
    static Map<String, ?> readSlots(String content) {
        if (content == null || content.isBlank()) return Map.of();
        try {
            Object slots = JSON.readValue(content, Map.class).get("slots");
            return slots instanceof Map<?, ?> m ? (Map<String, ?>) m : Map.of();
        } catch (Exception e) {
            throw new IllegalStateException("bad slot json", e);
        }
    }

    static String writeSlots(Map<String, String> changed) {
        try {
            return JSON.writeValueAsString(Map.of("slots", changed));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** /v1/admin 화면에 보여 줄 마지막 저장 시각. 저장한 적 없으면 null. */
    java.time.Instant updatedAt(SystemMail kind) {
        return repository.template(kind.key()).map(AdminMailRepository.Template::updatedAt).orElse(null);
    }
}
