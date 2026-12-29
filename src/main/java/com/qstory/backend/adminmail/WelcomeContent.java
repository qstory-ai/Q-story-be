package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 디자인된 가입 안내 메일에서 운영자가 고칠 수 있는 문구와 사진. 레이아웃은 WelcomeMailRenderer에 고정돼 있다.
 *
 * <p>사진 자리 여섯 곳(머리 그림, 인사 그림, 리포트 대화 그림, 작품 1~3)은 기본 사진, 빼기(none), 올린 사진 키 중 하나다. 본문 칸에는 [사진:키]로 사진을 더 넣을 수 있다(MailHtml).
 *
 * <p>block*은 섹션 사이에 끼우는 추가 칸이다(로고·배너 아래, 인사 아래, 혜택 소개 제목 아래, 동화·리포트·작품 섹션 아래,
 * 이벤트 안내 아래(광고판만), 마무리 제목 위, 서명 위·아래). 비우면 아무것도 안 나오고,
 * 글과 [사진:키]를 쓰면 그 자리에 본문처럼 나온다. 정해진 그림 자리 밖에도 사진을 두려고 만들었다.
 *
 * <p>인사(intro, 그림, introAfter)는 가운데 정렬이다. 인사 칸에서는 줄마다 **굵게**로 감싼 문단이 보라색 큰 글씨가 되고,
 * 문단 안 일부만 감싼 **굵게**는 같은 색 굵은 글씨가 된다(피그마 MAIL-01 02 인사말).
 *
 * <p>섹션 제목과 맺음말은 줄바꿈을 그대로 살린다(시안처럼 두 줄 제목). 리포트 예시(reportTip)는 문단이 둘 이상이면 마지막 문단이 보호자 말풍선이 된다.
 *
 * <p>카드 본문 칸은 빈 줄로 문단을 나누고, **굵게**로 감싼 부분은 진한 굵은 글씨가 된다. 섹션 사이 추가 칸의 **굵게**는 보라색이다. 모든 칸에서 {이름}은 받는 사람 이름이 된다.
 * 이벤트 안내(예: Winter 1기)는 여기 없다. mail_event(MailEvent)에 두고, 마케팅 수신 동의자에게 갈 때만 진행 중인 이벤트 블록을 넣는다.
 *
 * <p>예전(#321) 칸 promoEnabled, promoEyebrow, promoTitle, promoBody는 없앴다. 저장된 JSON에 남아 있어도 fill()이 버린다.
 */
public record WelcomeContent(
        String subject,
        String greetingTitle,
        String intro,
        String greetingImage,
        String introAfter,
        String benefitsTitle,
        String libraryTitle,
        String libraryBody,
        String buttonLabel,
        String buttonUrl,
        String reportTitle,
        String reportBody,
        String reportTip,
        String reportCaption,
        String worksTitle,
        String worksBody,
        String workLabel1,
        String workLabel2,
        String workLabel3,
        String worksCaption,
        String closingTitle,
        String closingBody,
        String signOff,
        String signature,
        String replyTo,
        String unsubscribeUrl,
        String businessInfo,
        String heroImage,
        String reportImage,
        String workImage1,
        String workImage2,
        String workImage3,
        String blockTop,
        String blockAfterGreeting,
        String blockAfterLibrary,
        String blockAfterReport,
        String blockAfterWorks,
        String blockAfterClosing,
        String blockAfterLogo,
        String blockAfterBenefitsTitle,
        String blockAfterEvent,
        String blockBeforeClosing,
        String blockBeforeSignature) {

    /** 사진 자리 값. 빈 값이면 시안 기본 사진, none이면 사진을 빼고, 그 밖에는 올린 사진 키(MailImageRepository). */
    static final String IMAGE_NONE = "none";

    static final int MAX_LINE = 120;
    static final int MAX_BODY = 2_000;

    /** 피그마 MAIL-01 웰컴 메일(2854:1217) 문구. 이벤트 블록을 뺀 공통 문구. 시안의 "Q-story"는 다른 곳과 맞춰 Q-Story로 쓴다. */
    public static final WelcomeContent DEFAULTS = new WelcomeContent(
            "[Q-Story] 가입을 환영해요! 우리 아이 서재가 열렸어요 📚",
            "보호자님, 반갑습니다 😊",
            """
            아이에게 책도 읽어 주고 함께 놀고 싶지만,
            **부모님도 가끔은 쉬어 가고 싶은 날이 있잖아요.**

            **부모님이 잠시 여유를 갖는 동안에도**
            **아이가 즐겁게 책과 가까워질 수 있다면?**

            Q-Story는 이 고민에서 시작했어요.""",
            "",
            """
            아이는 큐돌이와 그림책을 읽고,
            주인공과 대화하며 상상을 작품으로 만들어요.

            부모님은 독서 리포트에서
            아이의 질문과 생각을 다시 만나 볼 수 있어요.

            **함께 읽어 주지 못한 날에도,**
            **함께 나눌 이야기가 생겨요.**""",
            "우리 아이 서재,\n이렇게 이용해 보세요.",
            "두 편의 동화를\n자유롭게 읽어요.",
            """
            **《나 대신 좀 자 줘!》**와 **《헨젤과 그레텔》**을
            추가 결제 없이 자유롭게 이용할 수 있어요.
            좋아하는 장면을 다시 보거나
            지난번에 해 보지 않은 독후활동을 골라 보세요.""",
            "우리 아이 서재로 가기 →",
            "https://demo.qstory.ai.kr/login?next=/library",
            "아이가 남긴 말로\n대화를 이어 가요.",
            """
            독서 리포트에서 아이가 남긴 질문과 대화를
            다시 볼 수 있어요.
            독서 후, 아이와 어떤 이야기를 나누면 좋을지
            큐돌이가 제안해 드려요.""",
            """
            아이가 **“우리 집으로 갈래.”**라고 했다면
            이렇게 물어보세요.

            “왜 멋진 종이 배를 타고
            우리 집으로 가고 싶었어?”""",
            "",
            "아이가 만든 작품을\n함께 꺼내 봐요.",
            """
            주인공을 인터뷰해 만든 신문부터
            아이가 새로 만든 이야기까지,
            완성한 작품은 독서 기록과 함께
            다시 만날 수 있어요.""",
            "로봇 만들기",
            "꼬마 기자단",
            "동화작가",
            "",
            "보호자님의 이야기도\n들려주세요.",
            """
            아이가 어느 장면에서 가장 신나했나요?
            이용하면서 불편했던 점도
            이 메일에 편하게 답장해 주세요.
            제가 직접 읽고 다음 이야기를 만드는
            팀과 함께 고민할게요.""",
            "아이들이 책 속에서 더 많은 질문과 상상을\n만날 수 있기를 바라며,",
            "Q-Story 대표 강지명 드림",
            "qstoryai@gmail.com",
            "https://demo.qstory.ai.kr/login?next=/mypage",
            "큐스토리 | qstoryai@gmail.com",
            "", "", "", "", "",
            "", "", "", "", "", "",
            "", "", "", "", "");

    /** 저장된 JSON에 빠진 칸이 있으면(나중에 칸이 늘어난 경우) 기본 문구로 채운다. */
    public static WelcomeContent fill(Map<String, Object> saved) {
        Map<String, Object> merged = new LinkedHashMap<>(DEFAULTS.asMap());
        if (saved != null) saved.forEach((k, v) -> { if (v != null && merged.containsKey(k)) merged.put(k, v); });
        return fromMap(merged);
    }

    Map<String, Object> asMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("subject", subject); m.put("greetingTitle", greetingTitle); m.put("intro", intro);
        m.put("greetingImage", greetingImage); m.put("introAfter", introAfter);
        m.put("benefitsTitle", benefitsTitle); m.put("libraryTitle", libraryTitle); m.put("libraryBody", libraryBody);
        m.put("buttonLabel", buttonLabel); m.put("buttonUrl", buttonUrl); m.put("reportTitle", reportTitle);
        m.put("reportBody", reportBody); m.put("reportTip", reportTip); m.put("reportCaption", reportCaption);
        m.put("worksTitle", worksTitle); m.put("worksBody", worksBody); m.put("workLabel1", workLabel1);
        m.put("workLabel2", workLabel2); m.put("workLabel3", workLabel3); m.put("worksCaption", worksCaption);
        m.put("closingTitle", closingTitle); m.put("closingBody", closingBody);
        m.put("signOff", signOff); m.put("signature", signature); m.put("replyTo", replyTo);
        m.put("unsubscribeUrl", unsubscribeUrl); m.put("businessInfo", businessInfo);
        m.put("heroImage", heroImage); m.put("reportImage", reportImage); m.put("workImage1", workImage1);
        m.put("workImage2", workImage2); m.put("workImage3", workImage3);
        m.put("blockTop", blockTop); m.put("blockAfterGreeting", blockAfterGreeting); m.put("blockAfterLibrary", blockAfterLibrary);
        m.put("blockAfterReport", blockAfterReport); m.put("blockAfterWorks", blockAfterWorks); m.put("blockAfterClosing", blockAfterClosing);
        m.put("blockAfterLogo", blockAfterLogo); m.put("blockAfterBenefitsTitle", blockAfterBenefitsTitle);
        m.put("blockAfterEvent", blockAfterEvent); m.put("blockBeforeClosing", blockBeforeClosing);
        m.put("blockBeforeSignature", blockBeforeSignature);
        return m;
    }

    private static WelcomeContent fromMap(Map<String, Object> m) {
        return new WelcomeContent(s(m, "subject"), s(m, "greetingTitle"), s(m, "intro"),
                s(m, "greetingImage").trim(), s(m, "introAfter"), s(m, "benefitsTitle"),
                s(m, "libraryTitle"), s(m, "libraryBody"), s(m, "buttonLabel"), s(m, "buttonUrl"), s(m, "reportTitle"),
                s(m, "reportBody"), s(m, "reportTip"), s(m, "reportCaption"), s(m, "worksTitle"), s(m, "worksBody"),
                s(m, "workLabel1"), s(m, "workLabel2"), s(m, "workLabel3"), s(m, "worksCaption"),
                s(m, "closingTitle"), s(m, "closingBody"), s(m, "signOff"), s(m, "signature"),
                s(m, "replyTo"), s(m, "unsubscribeUrl"), s(m, "businessInfo"), s(m, "heroImage").trim(),
                s(m, "reportImage").trim(), s(m, "workImage1").trim(), s(m, "workImage2").trim(), s(m, "workImage3").trim(),
                s(m, "blockTop"), s(m, "blockAfterGreeting"), s(m, "blockAfterLibrary"), s(m, "blockAfterReport"),
                s(m, "blockAfterWorks"), s(m, "blockAfterClosing"), s(m, "blockAfterLogo"), s(m, "blockAfterBenefitsTitle"),
                s(m, "blockAfterEvent"), s(m, "blockBeforeClosing"), s(m, "blockBeforeSignature"));
    }

    private static String s(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    /** 저장·미리보기·시험 메일 전에 부른다. 문제가 있으면 400과 함께 어느 칸인지 알려 준다. */
    public void validate() {
        line("제목", subject, true);
        if (subject.contains("\n") || subject.contains("\r")) throw invalid("제목은 한 줄로 써 주세요.");
        line("인사 제목", greetingTitle, true);
        body("인사 본문", intro, true);
        body("인사 그림 아래 본문", introAfter, false);
        line("혜택 소개 제목", benefitsTitle, true);
        line("동화 섹션 제목", libraryTitle, true);
        body("동화 섹션 본문", libraryBody, true);
        line("버튼 글자", buttonLabel, true);
        url("버튼 링크", buttonUrl);
        line("리포트 섹션 제목", reportTitle, true);
        body("리포트 섹션 본문", reportBody, true);
        body("리포트 예시 설명", reportTip, false);
        line("리포트 예시 캡션", reportCaption, false);
        line("작품 섹션 제목", worksTitle, true);
        body("작품 섹션 본문", worksBody, true);
        line("작품 이름 1", workLabel1, false);
        line("작품 이름 2", workLabel2, false);
        line("작품 이름 3", workLabel3, false);
        line("작품 예시 캡션", worksCaption, false);
        line("마무리 제목", closingTitle, true);
        body("마무리 본문", closingBody, true);
        line("맺음말", signOff, false);
        line("서명", signature, true);
        if (!replyTo.isBlank() && !replyTo.trim().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw invalid("답장 받을 주소가 이메일 모양이 아니에요.");
        }
        url("수신 거부 링크", unsubscribeUrl);
        body("사업자 정보", businessInfo, true);
        image("배너 사진", heroImage);
        image("인사 그림", greetingImage);
        image("리포트 사진", reportImage);
        image("작품 사진 1", workImage1);
        image("작품 사진 2", workImage2);
        image("작품 사진 3", workImage3);
        body("배너 아래 추가 칸", blockTop, false);
        body("인사 아래 추가 칸", blockAfterGreeting, false);
        body("동화 섹션 아래 추가 칸", blockAfterLibrary, false);
        body("리포트 섹션 아래 추가 칸", blockAfterReport, false);
        body("작품 섹션 아래 추가 칸", blockAfterWorks, false);
        body("서명 아래 추가 칸", blockAfterClosing, false);
        body("로고 아래 추가 칸", blockAfterLogo, false);
        body("혜택 소개 제목 아래 추가 칸", blockAfterBenefitsTitle, false);
        body("이벤트 안내 아래 추가 칸", blockAfterEvent, false);
        body("마무리 제목 위 추가 칸", blockBeforeClosing, false);
        body("서명 위 추가 칸", blockBeforeSignature, false);
    }

    /** 사진 자리에 고른 올린 사진 키들. 기본·빼기는 빠진다. */
    public java.util.List<String> chosenImageKeys() {
        return java.util.stream.Stream.of(heroImage, greetingImage, reportImage, workImage1, workImage2, workImage3)
                .filter(v -> !v.isEmpty() && !IMAGE_NONE.equals(v)).distinct().toList();
    }

    static void image(String label, String value) {
        if (value.isEmpty() || IMAGE_NONE.equals(value)) return;
        if (!value.matches("[a-z0-9]{8}")) throw invalid(label + " 값을 알아볼 수 없어요. 사진을 다시 골라 주세요.");
    }

    static void line(String label, String value, boolean required) {
        if (required && value.isBlank()) throw invalid(label + " 칸을 채워 주세요.");
        if (value.length() > MAX_LINE) throw invalid(label + "은(는) " + MAX_LINE + "자까지 쓸 수 있어요.");
    }

    static void body(String label, String value, boolean required) {
        if (required && value.isBlank()) throw invalid(label + " 칸을 채워 주세요.");
        if (value.length() > MAX_BODY) throw invalid(label + "은(는) " + MAX_BODY + "자까지 쓸 수 있어요.");
        MailHtml.requirePhotoMarks(label, value);
    }

    static void url(String label, String value) {
        if (!value.trim().matches("https://[^\\s<>\"']+")) throw invalid(label + "는 https://로 시작하는 주소로 써 주세요.");
    }

    static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }
}
