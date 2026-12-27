package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SystemMailTest {

    @Test
    void defaultTextsKeepTodaysWording() {
        SystemMail.Text code = SystemMail.EMAIL_VERIFICATION.fill(SystemMail.EMAIL_VERIFICATION.defaults(),
                Map.of("코드", "482913", "분", "10"));
        assertThat(code.subject()).isEqualTo("[큐스토리] 이메일 인증 코드 482913");
        assertThat(code.body()).contains("인증 코드: 482913").contains("코드는 10분 동안 쓸 수 있어요.");

        SystemMail.Text reset = SystemMail.PASSWORD_RESET.fill(SystemMail.PASSWORD_RESET.defaults(),
                Map.of("링크", "https://x.test/r?t=1", "분", "30"));
        assertThat(reset.subject()).isEqualTo("[큐스토리] 비밀번호 재설정 안내");
        assertThat(reset.body()).contains("\n\nhttps://x.test/r?t=1\n\n").contains("링크는 30분 동안 한 번만");

        SystemMail.Text article = SystemMail.REPORTER_ARTICLE.fill(SystemMail.REPORTER_ARTICLE.defaults(),
                Map.of("기자", "서윤 기자", "기사제목", "숲속 인터뷰"));
        assertThat(article.subject()).isEqualTo("[큐스토리] 서윤 기자의 꼬마 기자단 기사가 도착했어요");
        assertThat(article.body()).startsWith("오늘 서윤 기자가 책 속 친구를").contains("기사 제목: 숲속 인터뷰");
    }

    @Test
    void winterPreregConfirmedHasHistoryLink() {
        SystemMail.Text t = SystemMail.WINTER_PREREG_CONFIRMED.fill(SystemMail.WINTER_PREREG_CONFIRMED.defaults(),
                Map.of("이메일", "parent@example.com", "구매안내", "받기로 하셨어요", "링크", "https://demo.qstory.ai.kr/winter"));
        assertThat(t.body()).contains("신청 내역 보기: https://demo.qstory.ai.kr/winter\n\n");
        // 관리자 미리보기에 쓰는 샘플 값에도 링크가 있다.
        assertThat(SystemMail.WINTER_PREREG_CONFIRMED.samples()).containsEntry("링크", "https://demo.qstory.ai.kr/winter");
    }

    @Test
    void everyDefaultPassesItsOwnCheck() {
        for (SystemMail m : SystemMail.values()) {
            assertThat(m.problem(m.defaultSubject(), m.defaultBody())).as(m.key()).isNull();
        }
    }

    @Test
    void requiredMarkMustStay() {
        assertThat(SystemMail.EMAIL_VERIFICATION.problem("인증 코드", "코드를 입력해 주세요."))
                .contains("{코드}");
        assertThat(SystemMail.PASSWORD_RESET.problem("재설정", "아래를 눌러 주세요."))
                .contains("{링크}");
        // 제목에만 있어도 된다.
        assertThat(SystemMail.EMAIL_VERIFICATION.problem("코드 {코드}", "본문")).isNull();
    }

    @Test
    void unknownMarkIsRejectedAsTypo() {
        assertThat(SystemMail.EMAIL_VERIFICATION.problem("코드 {코드}", "{이름}님 안녕하세요"))
                .contains("{이름}").contains("{코드}, {분}");
        // 공백이 있는 중괄호는 자리표시로 보지 않는다.
        assertThat(SystemMail.EMAIL_VERIFICATION.problem("코드 {코드}", "{ 그냥 괄호 }")).isNull();
    }

    @Test
    void subjectRulesAndValuesAreNotReexpanded() {
        assertThat(SystemMail.PASSWORD_RESET.problem("두\n줄", "{링크}")).contains("한 줄");
        assertThat(SystemMail.PASSWORD_RESET.problem(" ", "{링크}")).contains("제목");
        SystemMail.Text t = SystemMail.REPORTER_ARTICLE.fill(new SystemMail.Text("{기사제목}", "{기자} {기사제목}"),
                Map.of("기자", "{기사제목}", "기사제목", "a$1\nb"));
        assertThat(t.body()).isEqualTo("{기사제목} a$1\nb");
        assertThat(t.subject()).isEqualTo("a$1 b");
    }

    @Test
    void storedTextIsUsedOnlyWhenValid() {
        AdminMailRepository repo = mock(AdminMailRepository.class);
        SystemMailTemplates templates = new SystemMailTemplates(repo);
        when(repo.template(SystemMail.EMAIL_VERIFICATION.key())).thenReturn(Optional.of(
                new AdminMailRepository.Template("새 제목 {코드}", "코드는 {코드}", true, null, null, Instant.now(), null)));
        assertThat(templates.render(SystemMail.EMAIL_VERIFICATION, Map.of("코드", "111111", "분", "10")))
                .isEqualTo(new SystemMail.Text("새 제목 111111", "코드는 111111"));

        // 코드가 빠진 문구가 DB에 들어가 있어도 기본 문구로 보낸다.
        when(repo.template(SystemMail.EMAIL_VERIFICATION.key())).thenReturn(Optional.of(
                new AdminMailRepository.Template("제목", "본문", true, null, null, Instant.now(), null)));
        assertThat(templates.render(SystemMail.EMAIL_VERIFICATION, Map.of("코드", "222222", "분", "10")).body())
                .contains("인증 코드: 222222");

        when(repo.template(SystemMail.PASSWORD_RESET.key())).thenThrow(new IllegalStateException("db down"));
        assertThat(templates.render(SystemMail.PASSWORD_RESET, Map.of("링크", "L", "분", "30")).subject())
                .isEqualTo("[큐스토리] 비밀번호 재설정 안내");
    }
}
