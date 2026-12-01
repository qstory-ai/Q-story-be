package com.qstory.backend.activity;

import com.qstory.backend.conversationrecord.ConversationAttribution;
import com.qstory.backend.identity.security.CurrentUser;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 직업별 자격증(db/schema/110). 템플릿을 이야기 기준으로 합치고, 변수를 채워 발급하고, 받은 자격증을 돌려준다.
 *
 * <ul>
 *   <li>templates: activity-context에 실어 보내는 템플릿 묶음. 화면은 PASS(기자증)를 이 템플릿으로 직접 채운다.</li>
 *   <li>issue: 작품을 저장할 때 서버가 변수를 채워 발급한다. 같은 활동 세션에서 다시 만들면 새로 쌓지 않고 그 장을 고친다.</li>
 *   <li>list: 서재의 자격증 모음. 부른 사용자가 그 아이(학생) 몫으로 받은 것만 준다.</li>
 * </ul>
 *
 * <p>자격증은 덤이라 실패해도 작품 저장과 응답을 막지 않는다. 템플릿을 못 읽으면 빈 묶음, 발급에 실패하면 null을 돌려주고
 * 화면은 그때 코드의 기본 문구로 그린다.
 */
@Service
public class CredentialService {
    private static final Logger log = LoggerFactory.getLogger(CredentialService.class);
    public static final String PASS = "PASS";
    public static final String LICENSE = "LICENSE";
    /** {owner}, {guest:을/를}, {name:이/}. 조사는 앞 낱말 받침이 있으면 앞쪽, 없으면 뒤쪽을 쓴다. */
    private static final Pattern VARIABLE = Pattern.compile("\\{([A-Za-z]+)(?::([^/{}]*)/([^/{}]*))?}");
    private static final int MAX_LIST = 100;

    private final CredentialTemplateRepository templates;
    private final CredentialIssueRepository issues;

    public CredentialService(CredentialTemplateRepository templates, CredentialIssueRepository issues) {
        this.templates = templates; this.issues = issues;
    }

    /** {REPORTER: {PASS: content, LICENSE: content}, ROBOT: {LICENSE: content}, …}. 글 안의 변수는 채우지 않은 그대로다. */
    public Map<String, Object> templates(String storyId) {
        List<CredentialTemplate> found;
        try {
            found = templates.findActiveFor(storyId);
        } catch (RuntimeException failure) {
            log.warn("credential.template-read-failed storyId={} reason={}", storyId, failure.getClass().getSimpleName());
            return Map.of();
        }
        var result = new LinkedHashMap<String, Object>();
        found.stream().map(row -> row.getJob() + "/" + row.getKind()).distinct().sorted().forEach(key -> {
            String[] parts = key.split("/");
            resolve(found, parts[0], parts[1]).ifPresent(template -> asMap(result.computeIfAbsent(parts[0], job -> new LinkedHashMap<>()))
                    .put(parts[1], template.content()));
        });
        return result;
    }

    record Resolved(CredentialTemplate row, Map<String, Object> content) {}

    /** 기본 템플릿 위에 이야기 템플릿을 키 단위로 덮는다. 발급 기록은 더 구체적인 행(이야기 행이 있으면 그 행)을 가리킨다. */
    static Optional<Resolved> resolve(List<CredentialTemplate> found, String job, String kind) {
        var rows = found.stream().filter(row -> job.equals(row.getJob()) && kind.equals(row.getKind()))
                .sorted(Comparator.comparing((CredentialTemplate row) -> row.getStoryId() != null)).toList();
        if (rows.isEmpty()) return Optional.empty();
        Map<String, Object> content = Map.of();
        for (var row : rows) content = ActivityContentService.deepMerge(content, row.getContent() == null ? Map.of() : row.getContent());
        return Optional.of(new Resolved(rows.get(rows.size() - 1), content));
    }

    /** 발급할 자격증 하나. vars는 템플릿 글 안의 {변수}에 넣을 값이다. */
    public record Issue(String job, String kind, String storyId, ConversationAttribution attribution, UUID workId,
            Map<String, String> vars) {}

    /**
     * 템플릿을 채워 발급한다. 로그인한 활동만 DB에 남기고, 익명 체험은 채운 카드만 돌려준다(id null).
     * 템플릿이 없거나 실패하면 null이다.
     */
    public Map<String, Object> issue(Issue input) {
        try {
            var template = resolve(templates.findActiveFor(input.storyId()), input.job(), input.kind()).orElse(null);
            if (template == null) return null;
            var rendered = render(template.content(), input.vars());
            var attribution = input.attribution();
            if (attribution == null || attribution.userId() == null) return view(null, input.job(), input.kind(), input.storyId(),
                    input.workId(), Instant.now(), rendered);
            // 같은 세션에서 작품을 다시 만들면(로봇 고치기 등) 자격증을 한 장 더 주지 않고 받은 장을 새 작품으로 고친다.
            var row = attribution.sessionId() == null ? null : issues
                    .findTopBySessionIdAndUserIdAndJobAndKindOrderByIssuedAtDesc(attribution.sessionId(), attribution.userId(),
                            input.job(), input.kind()).orElse(null);
            if (row == null) {
                row = new CredentialIssue();
                row.setId(UUID.randomUUID()); row.setIssuedAt(Instant.now());
                row.setJob(input.job()); row.setKind(input.kind()); row.setStoryId(input.storyId());
                row.setSessionId(attribution.sessionId()); row.setUserId(attribution.userId());
                row.setChildId(attribution.childId()); row.setTutorStudentId(attribution.tutorStudentId());
            }
            row.setTemplateId(template.row().getId()); row.setTemplateVersion(template.row().getVersion());
            row.setWorkId(input.workId()); row.setRendered(rendered);
            issues.save(row);
            return view(row);
        } catch (RuntimeException failure) {
            log.warn("credential.issue-failed storyId={} job={} kind={} reason={}", input.storyId(), input.job(), input.kind(),
                    failure.getClass().getSimpleName());
            return null;
        }
    }

    /** 서재 자격증 모음. 부모는 고른 아이, 선생님은 학생, 둘 다 없으면 계정 자신 몫이다. 최근 받은 것부터. */
    public List<Map<String, Object>> list(CurrentUser caller, UUID childId, UUID tutorStudentId) {
        List<CredentialIssue> rows = childId != null ? issues.findTop100ByUserIdAndChildIdOrderByIssuedAtDesc(caller.userId(), childId)
                : tutorStudentId != null ? issues.findTop100ByUserIdAndTutorStudentIdOrderByIssuedAtDesc(caller.userId(), tutorStudentId)
                : issues.findTop100ByUserIdAndChildIdIsNullAndTutorStudentIdIsNullOrderByIssuedAtDesc(caller.userId());
        return rows.stream().limit(MAX_LIST).map(CredentialService::view).toList();
    }

    private static Map<String, Object> view(CredentialIssue row) {
        return view(row.getId(), row.getJob(), row.getKind(), row.getStoryId(), row.getWorkId(), row.getIssuedAt(), row.getRendered());
    }

    private static Map<String, Object> view(UUID id, String job, String kind, String storyId, UUID workId, Instant issuedAt,
            Map<String, Object> rendered) {
        var result = new LinkedHashMap<String, Object>();
        result.put("id", id); result.put("job", job); result.put("kind", kind); result.put("storyId", storyId);
        result.put("workId", workId); result.put("issuedAt", issuedAt); result.put("rendered", rendered);
        return result;
    }

    /**
     * 템플릿의 글을 모두 채운다. fields는 칸마다 label · value를 채운다.
     * guide가 채운 뒤 비어 있으면 guideFallback을 쓰고, guideFallback 키는 결과에 남기지 않는다.
     */
    static Map<String, Object> render(Map<String, Object> content, Map<String, String> vars) {
        var result = new LinkedHashMap<String, Object>();
        content.forEach((key, value) -> {
            if ("guideFallback".equals(key)) return;
            if ("fields".equals(key) && value instanceof List<?> list) {
                var fields = new ArrayList<Map<String, Object>>();
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> field)) continue;
                    var filled = new LinkedHashMap<String, Object>();
                    filled.put("label", fill(String.valueOf(field.get("label") == null ? "" : field.get("label")), vars));
                    filled.put("value", fill(String.valueOf(field.get("value") == null ? "" : field.get("value")), vars));
                    fields.add(filled);
                }
                result.put(key, fields);
            } else {
                result.put(key, value instanceof String text ? fill(text, vars) : value);
            }
        });
        Object guide = result.get("guide");
        if ((guide == null || guide.toString().isBlank()) && content.get("guideFallback") instanceof String fallback)
            result.put("guide", fill(fallback, vars));
        return result;
    }

    /** 모르는 변수는 빈 글로 채운다. 채운 값 안의 { }는 다시 풀지 않는다. */
    static String fill(String text, Map<String, String> vars) {
        Matcher matcher = VARIABLE.matcher(text);
        var out = new StringBuilder();
        while (matcher.find()) {
            String value = vars.getOrDefault(matcher.group(1), "");
            value = value == null ? "" : value.trim();
            if (!value.isEmpty() && matcher.group(2) != null)
                value = value + (hasBatchim(value) ? matcher.group(2) : matcher.group(3));
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString().replaceAll(" {2,}", " ").trim();
    }

    /** 끝 글자가 받침 있는 한글인지. 한글이 아니면(숫자 · 영어) 받침 없는 쪽 조사를 쓴다(FE withJosa와 같다). */
    static boolean hasBatchim(String word) {
        char last = word.charAt(word.length() - 1);
        int code = last - 0xAC00;
        return code >= 0 && code <= 11171 && code % 28 != 0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }
}
