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
        assertThat(code.body()).contains("인증 코드: 482913").contains("10분 안에 입력해 주세요");

        SystemMail.Text reset = SystemMail.PASSWORD_RESET.fill(SystemMail.PASSWORD_RESET.defaults(),
                Map.of("링크", "https://x.test/r?t=1", "분", "30"));
        assertThat(reset.subject()).isEqualTo("[큐스토리] 비밀번호 재설정 안내");
        assertThat(reset.body()).contains("\n\nhttps://x.test/r?t=1\n\n").contains("링크는 30분 동안 한 번만")
                .contains("새 비밀번호를 정해 주세요").doesNotContain("버튼이 눌리지 않으면");

        SystemMail.Text report = SystemMail.ACTIVITY_REPORT.fill(SystemMail.ACTIVITY_REPORT.defaults(),
                Map.of("아이", "서윤 어린이", "책", "헨젤과 그레텔", "활동", "꼬마 기자단", "작품", "숲속 인터뷰",
                        "링크", "https://x.test/reports/1"));
        assertThat(report.subject()).isEqualTo("[큐스토리] 서윤 어린이의 독서 리포트가 도착했어요");
        assertThat(report.body()).startsWith("오늘 서윤 어린이가 《헨젤과 그레텔》을 읽고 꼬마 기자단 활동을 마쳤어요.")
                .contains("만든 작품: 숲속 인터뷰").contains("리포트 보기: https://x.test/reports/1").doesNotContain("첨부");
        // 리포트 주소가 빠진 문구는 저장하지 않는다.
        assertThat(SystemMail.ACTIVITY_REPORT.problem("제목", "본문")).contains("{링크}");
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
        SystemMail.Text t = SystemMail.ACTIVITY_REPORT.fill(new SystemMail.Text("{작품}", "{아이} {작품}"),
                Map.of("아이", "{작품}", "작품", "a$1\nb"));
        assertThat(t.body()).isEqualTo("{작품} a$1\nb");
        assertThat(t.subject()).isEqualTo("a$1 b");
    }

    @Test
    void storedTextIsUsedOnlyWhenValid() {
        AdminMailRepository repo = mock(AdminMailRepository.class);
        SystemMailTemplates templates = new SystemMailTemplates(repo);
        when(repo.template(SystemMail.ACTIVITY_REPORT.key())).thenReturn(Optional.of(
                new AdminMailRepository.Template("새 제목", "{아이} 리포트 {링크}", true, null, null, Instant.now(), null)));
        assertThat(templates.render(SystemMail.ACTIVITY_REPORT, Map.of("아이", "서윤 어린이", "링크", "L")))
                .isEqualTo(new SystemMail.Text("새 제목", "서윤 어린이 리포트 L"));

        // 쓸 수 없는 자리표시가 든 문구가 DB에 들어가 있어도 기본 문구로 보낸다.
        when(repo.template(SystemMail.ACTIVITY_REPORT.key())).thenReturn(Optional.of(
                new AdminMailRepository.Template("제목", "{이름} 본문", true, null, null, Instant.now(), null)));
        assertThat(templates.render(SystemMail.ACTIVITY_REPORT, Map.of("아이", "서윤 어린이")).body())
                .startsWith("오늘 서윤 어린이가");

        // 재설정 메일은 칸으로 만들고, 주소 안내 칸에서 {링크}를 지운 행이 있어도 기본 칸으로 보낸다.
        when(repo.template(SystemMail.PASSWORD_RESET.key())).thenReturn(Optional.of(
                new AdminMailRepository.Template("제목", null, true, null, null, Instant.now(), "{\"slots\":{\"fallback\":\"주소 없음\"}}")));
        assertThat(templates.renderHtml(SystemMail.PASSWORD_RESET, Map.of("링크", "L2", "분", "30"), null, false).html().html())
                .contains("href=\"L2\"").contains("버튼이 눌리지 않으면").doesNotContain("주소 없음");

        when(repo.template(SystemMail.ACTIVITY_REPORT.key())).thenThrow(new IllegalStateException("db down"));
        assertThat(templates.render(SystemMail.ACTIVITY_REPORT, Map.of()).subject())
                .startsWith("[큐스토리] ");
    }

    @Test
    void htmlMailUsesStoredSlotsForHtmlAndText() {
        AdminMailRepository repo = mock(AdminMailRepository.class);
        SystemMailTemplates templates = new SystemMailTemplates(repo);
        when(repo.template(SystemMail.EMAIL_VERIFICATION.key())).thenReturn(Optional.of(new AdminMailRepository.Template(
                "새 제목 {코드}", "", true, null, null, Instant.now(), "{\"slots\":{\"guide\":\"번호를 넣어 주세요 ({분}분)\"}}")));
        SystemMailTemplates.HtmlMail mail = templates.renderHtml(SystemMail.EMAIL_VERIFICATION,
                Map.of("코드", "111111", "분", "7"), null, false);
        assertThat(mail.text().subject()).isEqualTo("새 제목 111111");
        assertThat(mail.text().body()).contains("번호를 넣어 주세요 (7분)").contains("인증 코드: 111111");
        assertThat(mail.html().html()).contains("번호를 넣어 주세요 (7분)").contains(">111111<");
        assertThat(templates.slots(SystemMail.EMAIL_VERIFICATION)).containsEntry("guide", "번호를 넣어 주세요 ({분}분)")
                .containsEntry("code", "{코드}");

        // 인증 코드가 어느 칸에도 없으면 저장된 것을 버리고 기본 문구로 보낸다.
        when(repo.template(SystemMail.EMAIL_VERIFICATION.key())).thenReturn(Optional.of(new AdminMailRepository.Template(
                "새 제목 {코드}", "", true, null, null, Instant.now(), "{\"slots\":{\"code\":\"없음\"}}")));
        SystemMailTemplates.HtmlMail fallback = templates.renderHtml(SystemMail.EMAIL_VERIFICATION,
                Map.of("코드", "222222", "분", "10"), null, false);
        assertThat(fallback.text().subject()).isEqualTo("[큐스토리] 이메일 인증 코드 222222");
        assertThat(fallback.html().html()).contains(">222222<");

        // JSON이 깨져 있어도 기본 문구로 보낸다.
        when(repo.template(SystemMail.EMAIL_VERIFICATION.key())).thenReturn(Optional.of(new AdminMailRepository.Template(
                "새 제목 {코드}", "", true, null, null, Instant.now(), "not json")));
        assertThat(templates.renderHtml(SystemMail.EMAIL_VERIFICATION, Map.of("코드", "3", "분", "1"), null, false)
                .text().subject()).isEqualTo("[큐스토리] 이메일 인증 코드 3");

        // 예전에 본문만 저장한 행이면 제목만 쓰고 칸은 기본값이다.
        when(repo.template(SystemMail.EMAIL_VERIFICATION.key())).thenReturn(Optional.of(new AdminMailRepository.Template(
                "옛 제목 {코드}", "옛 본문 {코드}", true, null, null, Instant.now(), null)));
        SystemMailTemplates.HtmlMail old = templates.renderHtml(SystemMail.EMAIL_VERIFICATION, Map.of("코드", "4", "분", "1"), null, false);
        assertThat(old.text().subject()).isEqualTo("옛 제목 4");
        assertThat(old.text().body()).doesNotContain("옛 본문").contains("인증 코드: 4");
    }
}
