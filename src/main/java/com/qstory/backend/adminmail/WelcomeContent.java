package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 디자인된 가입 안내 메일에서 운영자가 고칠 수 있는 문구. 레이아웃과 이미지는 WelcomeMailRenderer에 고정돼 있다.
 *
 * <p>본문 칸은 빈 줄로 문단을 나누고, **굵게**로 감싼 부분은 보라색 굵은 글씨가 된다. 모든 칸에서 {이름}은 받는 사람 이름이 된다.
 * 할인 안내(promo*)는 광고라서 마케팅 수신 동의자에게 가는 판에만 들어간다.
 */
public record WelcomeContent(
        String subject,
        String greetingTitle,
        String intro,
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
        boolean promoEnabled,
        String promoEyebrow,
        String promoTitle,
        String promoBody,
        String closingTitle,
        String closingBody,
        String signOff,
        String signature,
        String replyTo,
        String unsubscribeUrl,
        String businessInfo) {

    static final int MAX_LINE = 120;
    static final int MAX_BODY = 2_000;

    /** 노션 'Sprint 3 관리' 회원가입 안내메일 시안의 문구 그대로. */
    public static final WelcomeContent DEFAULTS = new WelcomeContent(
            "[Q-Story] 가입을 환영해요! 오늘부터 우리 아이의 독서 이야기가 쌓여요 📚",
            "보호자님, 반갑습니다. 😊",
            """
            아이가 동화를 읽다가 문득 궁금해진 것을 물어보고, 주인공과 이야기를 나누고, 자신만의 상상을 마음껏 펼칠 수 있다면 어떨까요?

            Q-Story는 아이가 이야기 속에 직접 참여하며 책 읽는 즐거움을 발견할 수 있도록 만들어진 동화 서비스예요.

            앞으로 우리 아이가 어떤 질문을 하고, 어떤 상상을 펼쳐갈지 함께 기대해 주세요.""",
            "무료 회원이 되시면 이런 경험을 함께할 수 있어요.",
            "두 편의 동화를 자유롭게 만나보세요.",
            """
            《나 대신 좀 자 줘!》와 《헨젤과 그레텔》을 추가 결제 없이 이용할 수 있어요.

            좋아하는 동화를 다시 읽고, 지난번에 해보지 않았던 독후활동에도 도전해 보세요.""",
            "우리 아이 서재로 가기 →",
            "https://demo.qstory.ai.kr/login?next=/library",
            "아이의 질문과 생각을 다시 만나보세요.",
            """
            아이가 어떤 장면에서 궁금해했는지, 동화 속 친구들과 무슨 이야기를 나누었는지 독서 리포트에서 확인할 수 있어요.

            아이와 어떤 대화를 이어가면 좋을지도 큐돌이가 함께 제안해 드려요.""",
            "**“우리 집으로 갈래.”** 아이가 이렇게 답했다면, “배를 타고 우리 집에 오면 누구를 먼저 초대할까?” 하고 물어보세요.",
            "《나 대신 좀 자 줘!》 독서 리포트 예시",
            "우리 아이만의 작품을 차곡차곡 모아보세요.",
            """
            동화 속 소재를 자신만의 상상으로 새롭게 만들고, 주인공을 인터뷰하고, 새로운 이야기를 지어볼 수 있어요.

            아이가 완성한 작품은 독서 기록과 함께 다시 만나볼 수 있답니다.""",
            "로봇 만들기",
            "꼬마 기자단",
            "동화작가",
            "《나 대신 좀 자 줘!》 독후활동 작품 예시",
            true,
            "겨울방학 그림책 모험대 1기",
            "회원 전용 할인 혜택",
            """
            1월에는 매주 새로운 그림책을 만나고, 동화 속 친구들과 이야기를 나누며 우리 아이만의 작품을 만들어요.

            Q-Story 회원은 4주 이용권을 **할인된 가격으로** 구매할 수 있어요. **12월 28일**부터 회원 홈에서 할인 혜택과 사전 신청 방법을 확인해 주세요.""",
            "보호자님의 이야기도 들려주세요.",
            """
            아이가 어떤 순간에 가장 즐거워했는지, 이용하면서 어떤 점이 아쉬웠는지 궁금해요.

            Q-Story는 지금 아이들과 부모님들의 이야기를 들으며 하나씩 더 나은 서비스를 만들어가고 있습니다.

            이 메일에 편하게 답장해 주세요. 제가 직접 읽고 서비스에 반영할 수 있는 부분을 고민하겠습니다.""",
            "아이들이 책 속에서 더 많은 질문과 상상을 만날 수 있기를 바라며,",
            "Q-Story 대표 강지명 드림",
            "qstoryai@gmail.com",
            "https://demo.qstory.ai.kr/login?next=/mypage",
            "큐스토리 | qstoryai@gmail.com");

    /** 저장된 JSON에 빠진 칸이 있으면(나중에 칸이 늘어난 경우) 기본 문구로 채운다. */
    public static WelcomeContent fill(Map<String, Object> saved) {
        Map<String, Object> merged = new LinkedHashMap<>(DEFAULTS.asMap());
        if (saved != null) saved.forEach((k, v) -> { if (v != null && merged.containsKey(k)) merged.put(k, v); });
        return fromMap(merged);
    }

    Map<String, Object> asMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("subject", subject); m.put("greetingTitle", greetingTitle); m.put("intro", intro);
        m.put("benefitsTitle", benefitsTitle); m.put("libraryTitle", libraryTitle); m.put("libraryBody", libraryBody);
        m.put("buttonLabel", buttonLabel); m.put("buttonUrl", buttonUrl); m.put("reportTitle", reportTitle);
        m.put("reportBody", reportBody); m.put("reportTip", reportTip); m.put("reportCaption", reportCaption);
        m.put("worksTitle", worksTitle); m.put("worksBody", worksBody); m.put("workLabel1", workLabel1);
        m.put("workLabel2", workLabel2); m.put("workLabel3", workLabel3); m.put("worksCaption", worksCaption);
        m.put("promoEnabled", promoEnabled); m.put("promoEyebrow", promoEyebrow); m.put("promoTitle", promoTitle);
        m.put("promoBody", promoBody); m.put("closingTitle", closingTitle); m.put("closingBody", closingBody);
        m.put("signOff", signOff); m.put("signature", signature); m.put("replyTo", replyTo);
        m.put("unsubscribeUrl", unsubscribeUrl); m.put("businessInfo", businessInfo);
        return m;
    }

    private static WelcomeContent fromMap(Map<String, Object> m) {
        return new WelcomeContent(s(m, "subject"), s(m, "greetingTitle"), s(m, "intro"), s(m, "benefitsTitle"),
                s(m, "libraryTitle"), s(m, "libraryBody"), s(m, "buttonLabel"), s(m, "buttonUrl"), s(m, "reportTitle"),
                s(m, "reportBody"), s(m, "reportTip"), s(m, "reportCaption"), s(m, "worksTitle"), s(m, "worksBody"),
                s(m, "workLabel1"), s(m, "workLabel2"), s(m, "workLabel3"), s(m, "worksCaption"),
                Boolean.parseBoolean(String.valueOf(m.get("promoEnabled"))), s(m, "promoEyebrow"), s(m, "promoTitle"),
                s(m, "promoBody"), s(m, "closingTitle"), s(m, "closingBody"), s(m, "signOff"), s(m, "signature"),
                s(m, "replyTo"), s(m, "unsubscribeUrl"), s(m, "businessInfo"));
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
        line("할인 안내 머리글", promoEyebrow, promoEnabled);
        line("할인 안내 제목", promoTitle, promoEnabled);
        body("할인 안내 본문", promoBody, promoEnabled);
        line("마무리 제목", closingTitle, true);
        body("마무리 본문", closingBody, true);
        line("맺음말", signOff, false);
        line("서명", signature, true);
        if (!replyTo.isBlank() && !replyTo.trim().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw invalid("답장 받을 주소가 이메일 모양이 아니에요.");
        }
        url("수신 거부 링크", unsubscribeUrl);
        body("사업자 정보", businessInfo, true);
    }

    private static void line(String label, String value, boolean required) {
        if (required && value.isBlank()) throw invalid(label + " 칸을 채워 주세요.");
        if (value.length() > MAX_LINE) throw invalid(label + "은(는) " + MAX_LINE + "자까지 쓸 수 있어요.");
    }

    private static void body(String label, String value, boolean required) {
        if (required && value.isBlank()) throw invalid(label + " 칸을 채워 주세요.");
        if (value.length() > MAX_BODY) throw invalid(label + "은(는) " + MAX_BODY + "자까지 쓸 수 있어요.");
    }

    private static void url(String label, String value) {
        if (!value.trim().matches("https://[^\\s<>\"']+")) throw invalid(label + "는 https://로 시작하는 주소로 써 주세요.");
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }
}
