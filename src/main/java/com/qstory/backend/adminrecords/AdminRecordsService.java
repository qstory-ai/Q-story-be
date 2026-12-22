package com.qstory.backend.adminrecords;

import com.qstory.backend.adminrecords.AdminRecordsRepository.Table;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.service.QaAccessService;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 관리자 화면 "기록 열람". 이름·이메일·전화·아이 발화 원문처럼 한 사람의 기록을 보는 일은 여기서 한다.
 * Grafana에는 통계와 지표만 남긴다(ops/grafana-alerting).
 *
 * <p>모든 조회는 QaAccessService.requireManager()로 막는다(STAFF 또는 승인된 계정 관리자).
 * 조회 결과는 로그에 남기지 않는다.
 */
@Service
public class AdminRecordsService {

    static final int DEFAULT_DAYS = 30;
    static final int MAX_DAYS = 365;
    private static final Pattern SESSION_CODE = Pattern.compile("[0-9A-Fa-f]{6}");

    private static final String KST = "'Asia/Seoul'";
    private static final String DAY = "to_char(%s at time zone " + KST + ", 'YYYY-MM-DD')";
    private static final String MINUTE = "to_char(%s at time zone " + KST + ", 'YYYY-MM-DD HH24:MI')";
    private static final String SECOND = "to_char(%s at time zone " + KST + ", 'YYYY-MM-DD HH24:MI:SS')";
    private static final String REAL = "(not is_test or :includeTest)";
    // 후기 첫 문항의 선택지 글로 보여 준다. survey_contacts 뷰는 '아이'·'보호자만'으로 준다.
    private static final String EXPERIENCED_BY =
            "case experienced_by when '아이' then '아이와 함께' when '보호자만' then '혼자 둘러봄' end";

    // 칸은 가입 흐름이 받는 순서다: 유형 → 이름·이메일(인증) → 가입 방식 → 아이(보호자 아이 등록) → 마케팅 동의 → 업무 전화(원장만) → 유입.
    // 가입 폼이나 아이 등록 항목이 바뀌면 docs/adr/2026-12-22-기록-열람-가입-후기-칸-맞추기.md의 목록을 같이 고친다.
    private static final String SIGNUPS = """
            select %s as "가입일", role as "유형", name as "이름", email as "이메일",
                   case when email_verified then '인증' else '-' end as "이메일 인증", login_method as "가입 방식",
                   children as "아이 (출생 연월)", marketing as "마케팅 수신", work_phone as "업무 전화",
                   acquisition as "유입 경로"
            from grafana.signup_contacts
            where created_at >= :from and %s and (marketing = '동의' or :allContacts)
            order by created_at desc""".formatted(DAY.formatted("created_at"), REAL);

    // 칸은 1분 후기(SHORT_V1) 문항 순서다. FE features/completion-survey-modal/model/short-survey.ts가 기준이다.
    // 좋았던 점·다음 이용은 갈래마다 문항이 달라도 같은 칸(best_aspect, retry_interest)에 담긴다. 즐거움·도움은 아이와 함께 한 경우만 있다.
    // 문항이 바뀌면 docs/adr/2026-12-22-기록-열람-가입-후기-칸-맞추기.md의 목록을 같이 고친다.
    private static final String SURVEYS = """
            select %s as "시각", %s as "체험 방식", coalesce(guardian_name, interview_name) as "보호자 성함",
                   child_age_band as "아이 연령", enjoyment as "즐거움", help_needed as "도움",
                   best_aspect as "좋았던 점·관심 기능", disruptions as "불편한 점", top_priority as "불편 상세·개선 의견",
                   retry_interest as "다음 이용 의향", one_line_review as "한 줄 후기", review_usage_consent as "공개 동의",
                   interview as "인터뷰", phone as "전화", email as "이메일",
                   case when user_id is not null then '가입' when from_trial then '체험(미가입)' else '-' end as "회원 연결",
                   account_name as "가입 이름", account_email as "가입 이메일"
            from grafana.survey_contacts
            where created_at >= :from and %s and (can_contact or :allContacts)
            order by created_at desc""".formatted(MINUTE.formatted("created_at"), EXPERIENCED_BY, REAL);

    // 무료체험 앞 신청서(launch_notification_requests). 예전 이름은 출시 알림 신청이다. 화면의 "출시 알림" 탭은 같은 표라 12-22에 뺐다.
    private static final String TRIAL_SIGNUPS = """
            select %s as "신청일", parent_name as "신청 이름", email as "신청 이메일", phone as "전화",
                   child_age as "아이 나이", discovery_source as "알게 된 경로",
                   case when wants_contact then '신청' else '-' end as "출시 알림 신청",
                   case when tried_demo then '함' else '-' end as "체험", link as "연결",
                   account_name as "가입 이름", account_email as "가입 이메일", %s as "가입일",
                   case when user_id is not null then children end as "아이 수", case when user_id is not null then completions end as "완독",
                   %s as "마지막 완독", surveys as "1분 후기", same_name_parents as "같은 이름 보호자"
            from grafana.trial_signups
            where created_at >= :from and %s and (wants_contact or user_id is not null or :allContacts)
            order by user_id is null, created_at desc""".formatted(DAY.formatted("created_at"), DAY.formatted("signed_up_at"),
            DAY.formatted("last_completed_at"), REAL);

    // 12-22부터 관리자 화면에서 탭을 뺐다(무료체험 신청 탭과 같은 신청서다). 예전 화면이 부를 수 있어 API는 남긴다.
    private static final String LAUNCH_REQUESTS = """
            select %s as "신청일", parent_name as "이름", phone as "전화", email as "이메일",
                   child_age as "아이 나이", gender as "성별", discovery_source as "알게 된 경로"
            from grafana.launch_requests
            where created_at >= :from and %s and (wants_contact or :allContacts)
            order by created_at desc""".formatted(DAY.formatted("created_at"), REAL);

    private static final String PARTNERSHIPS = """
            select %s as "시각", kind as "유형", affiliation as "소속", job_title as "직급",
                   name as "이름", email as "이메일", phone as "전화", message as "내용"
            from grafana.partnership_list
            where created_at >= :from and %s
            order by created_at desc""".formatted(MINUTE.formatted("created_at"), REAL);

    // 12-22: 예전 양식의 몰입·리포트 점수 대신 지금 1분 후기(SHORT_V1)의 체험 방식·즐거움을 보여 준다. 예전 답은 enjoyment가 "n점"으로 나온다.
    private static final String REVIEWS = """
            select %s as "날짜", %s as "체험 방식", child_age_band as "아이 연령", enjoyment as "즐거움",
                   one_line_review as "한 줄 후기", review_usage_consent as "공개 동의"
            from grafana.survey_contacts
            where coalesce(one_line_review, '') <> '' and created_at >= :from and %s
            order by created_at desc""".formatted(DAY.formatted("created_at"), EXPERIENCED_BY, REAL);

    private static final String RESPONSES = """
            select %s as "시각", case kind when '출시 알림 신청' then '무료체험 신청' else kind end as "종류", summary as "내용",
                   name as "이름", email as "이메일", phone as "전화", contact_consent as "연락 동의"
            from grafana.user_responses
            where occurred_at >= :from and %s
            order by occurred_at desc""".formatted(MINUTE.formatted("occurred_at"), REAL);

    private static final String SESSIONS = """
            select session_code as "회차 코드", %s as "시작", user_role as "역할", child_age_years as "아이 나이", kind as "구분",
                   play_setting as "진행 형태", entry_source as "진입", device_platform as "기기",
                   read_from_scene_id || ' → ' || coalesce(read_through_scene_id, '-') as "읽은 범위",
                   coalesce(end_status, '진행 중') as "종료", child_turns as "아이 말", help_steps as "도움", actions as "행동 실행",
                   actions_from_example as "예시 선택", failures as "실패", avg_reply_ms as "답 평균 ms", report_views as "리포트 열람"
            from grafana.ut_sessions
            where started_at >= :from
            order by started_at desc""".formatted(MINUTE.formatted("started_at"));

    private static final String SESSION_TURNS = """
            select seq as "순서", %s as "시각", scene_id as "장면", anchor_id as "질문 지점", entry_mode as "진입", role as "누가",
                   speaker as "입력 주체", text_length as "글자 수", input_mode as "음성/글", transcript_edited as "고쳐 씀",
                   help_step as "도움 단계", reply_kind as "답 종류", latency_ms as "답 ms", event as "이벤트", family_id as "행동",
                   via_suggestion as "예시", error_code as "오류"
            from grafana.ut_turns
            where session_code = :code
            order by seq""".formatted(SECOND.formatted("occurred_at"));

    private static final String SESSION_JOURNEY = """
            select %s as "시각", e.event_name as "이벤트", e.metadata::text as "내용"
            from grafana.ut_events e
            where e.user_id = (select user_id from grafana.ut_sessions where session_code = :code limit 1)
            order by e.occurred_at""".formatted(SECOND.formatted("e.occurred_at"));

    public enum Kind { SIGNUPS, SURVEYS, TRIAL_SIGNUPS, LAUNCH_REQUESTS, PARTNERSHIPS, REVIEWS, RESPONSES, SESSIONS }

    private final QaAccessService access;
    private final AdminRecordsRepository repository;
    private final Clock clock;

    @Autowired
    public AdminRecordsService(QaAccessService access, AdminRecordsRepository repository) {
        this(access, repository, Clock.systemUTC());
    }

    AdminRecordsService(QaAccessService access, AdminRecordsRepository repository, Clock clock) {
        this.access = access;
        this.repository = repository;
        this.clock = clock;
    }

    /** 목록 하나. days는 오늘부터 거꾸로 센 기간, allContacts는 연락 동의 없는 사람까지, includeTest는 테스트로 보이는 응답까지. */
    public Table list(Kind kind, Integer days, boolean allContacts, boolean includeTest) {
        access.requireManager();
        if (kind == null) throw invalid("목록 종류를 골라 주세요.");
        int window = days == null ? DEFAULT_DAYS : days;
        if (window < 1 || window > MAX_DAYS) throw invalid("기간은 1일부터 " + MAX_DAYS + "일까지 볼 수 있어요.");
        OffsetDateTime from = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC).minus(Duration.ofDays(window));
        Map<String, Object> params = Map.of("from", from, "allContacts", allContacts, "includeTest", includeTest);
        return repository.query(sql(kind), params);
    }

    /** 회차 코드(회차 id 앞 6자) 하나의 대화 줄. */
    public Table sessionTurns(String code) {
        access.requireManager();
        return repository.query(SESSION_TURNS, Map.of("code", sessionCode(code)));
    }

    /** 회차 코드의 참여자가 남긴 방문·가입·연결·플레이·리포트 흐름. */
    public Table sessionJourney(String code) {
        access.requireManager();
        return repository.query(SESSION_JOURNEY, Map.of("code", sessionCode(code)));
    }

    static String sql(Kind kind) {
        return switch (kind) {
            case SIGNUPS -> SIGNUPS;
            case SURVEYS -> SURVEYS;
            case TRIAL_SIGNUPS -> TRIAL_SIGNUPS;
            case LAUNCH_REQUESTS -> LAUNCH_REQUESTS;
            case PARTNERSHIPS -> PARTNERSHIPS;
            case REVIEWS -> REVIEWS;
            case RESPONSES -> RESPONSES;
            case SESSIONS -> SESSIONS;
        };
    }

    private static String sessionCode(String code) {
        String trimmed = code == null ? "" : code.trim();
        if (!SESSION_CODE.matcher(trimmed).matches()) throw invalid("회차 코드는 6자리예요. 예: 3FA2C1");
        return trimmed.toUpperCase();
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }
}
