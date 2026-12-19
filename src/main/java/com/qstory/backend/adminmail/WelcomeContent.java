package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 디자인된 가입 안내 메일에서 운영자가 고칠 수 있는 문구. 레이아웃과 이미지는 WelcomeMailRenderer에 고정돼 있다.
 *
 * <p>본문 칸은 빈 줄로 문단을 나누고, **굵게**로 감싼 부분은 보라색 굵은 글씨가 된다. 모든 칸에서 {이름}은 받는 사람 이름이 된다.
 * Winter 1기 안내(winter*)는 광고라서 마케팅 수신 동의자에게 가는 판(WelcomeVariant 1, 2)에만 들어간다.
 * winterBeforeOpen은 (1) 사전 신청 전 판, winterAfterOpen과 버튼은 (2) 사전 신청 오픈 후 판에만 쓴다.
 * winterEnabled를 끄면 동의자도 (3) 기본 판을 받는다(Winter 모집이 끝난 뒤).
 *
 * <p>예전(#321) 칸 promoEnabled, promoEyebrow, promoTitle, promoBody는 없앴다. 저장된 JSON에 남아 있어도 fill()이 버린다.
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
        boolean winterEnabled,
        String winterEyebrow,
        String winterTitle,
        String winterBody,
        String winterBeforeOpen,
        String winterAfterOpen,
        String winterButtonLabel,
        String winterButtonUrl,
        String closingTitle,
        String closingBody,
        String signOff,
        String signature,
        String replyTo,
        String unsubscribeUrl,
        String businessInfo) {

    static final int MAX_LINE = 120;
    static final int MAX_BODY = 2_000;

    /** 노션 「Sprint 3 총정리」 [4] 웰컴메일 사양 문구. 세 판이 공통 문구를 같이 쓰고 Winter 칸만 판마다 다르게 들어간다. */
    public static final WelcomeContent DEFAULTS = new WelcomeContent(
            "[Q-Story] 가입을 환영해요! 우리 아이 서재가 열렸어요 📚",
            "보호자님, 반갑습니다. 😊",
            """
            책을 덮고 “어땠어?” 하고 물으면 “재밌었어!” 한마디로 대화가 끝날 때가 있죠.

            어느 장면에서 웃었는지, 주인공에게 무슨 말을 해 주고 싶었는지, 부모님은 그다음 이야기도 궁금하실 거예요.

            Q-Story에서는 아이가 책을 읽다 궁금한 걸 주인공에게 직접 물어보고, 자기만의 방법으로 이야기를 이어 갈 수 있어요.""",
            "우리 아이 서재, 이렇게 이용해 보세요.",
            "두 편의 동화를 자유롭게 읽어요.",
            """
            《나 대신 좀 자 줘!》와 《헨젤과 그레텔》을 추가 결제 없이 이용할 수 있어요.

            좋아하는 장면을 다시 보거나 지난번에 해 보지 않은 독후활동을 골라 보세요.""",
            "우리 아이 서재로 가기 →",
            "https://demo.qstory.ai.kr/login?next=/library",
            "아이가 남긴 말로 대화를 이어 가요.",
            "독서 리포트에서 아이가 남긴 질문과 대화를 다시 볼 수 있어요. 그날 아이에게 어떤 말을 건네면 좋을지도 큐돌이가 제안해 드려요.",
            "아이가 **“우리 집으로 갈래.”**라고 했다면 이렇게 물어보세요.\n**“그럼 우리 집에 도착하면 누구를 배에 태워 줄까?”**",
            "",
            "아이가 만든 작품을 함께 꺼내 봐요.",
            "주인공을 인터뷰해 만든 신문부터 아이가 새로 지은 이야기까지, 완성한 작품은 독서 기록과 함께 다시 만날 수 있어요.",
            "로봇 만들기",
            "꼬마 기자단",
            "동화작가",
            "",
            true,
            "겨울방학 그림책 모험대 1기 · 5~7세",
            "“오늘은 무슨 책 읽지?”\n“다 읽고 나면 뭘 해 주지?”",
            """
            방학 동안 아이와 꾸준히 책을 읽고 싶어도, 매번 책을 고르고 놀이까지 준비하기는 쉽지 않죠.

            **1월 한 달, 매주 새 그림책 한 편과 그다음에 할 놀이까지 Q-Story가 준비할게요.**

            **월**　큐돌이와 새 그림책을 읽어요.
            **수**　책 속 주인공에게 궁금했던 걸 직접 물어봐요.
            **금**　아이의 생각을 그림이나 이야기로 만들어요.

            매주 독서 리포트에서 아이가 어떤 말을 했는지 살펴보세요.

            그리고 4주 뒤, **세상에 한 권뿐인 우리 아이의 그림책**이 완성돼요. 아이가 주인공에게 건넨 질문부터 직접 지은 이야기와 작품까지, 한 장 한 장 엮어 드려요. 온라인에서 아이와 함께 펼쳐 보세요.""",
            """
            **12월 28일, 회원 홈에서 사전 신청을 시작해요.**

            신청할 때는 결제하지 않아요.""",
            """
            **1월 3일까지 사전 신청을 받아요.**

            신청할 때는 결제하지 않아요.""",
            "4주 프로그램과 할인 혜택 보기 →",
            // 사전 신청 페이지가 아직 없어 회원 홈으로 보낸다. 페이지가 생기면 관리자 화면에서 이 칸만 바꾼다.
            "https://demo.qstory.ai.kr/login?next=/",
            "보호자님의 이야기도 들려주세요.",
            """
            아이가 어느 장면에서 가장 신나 했나요? 이용하면서 불편했던 점도 이 메일에 편하게 답장해 주세요.

            제가 직접 읽고 다음 이야기를 만드는 팀과 함께 고민할게요.""",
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
        m.put("winterEnabled", winterEnabled); m.put("winterEyebrow", winterEyebrow); m.put("winterTitle", winterTitle);
        m.put("winterBody", winterBody); m.put("winterBeforeOpen", winterBeforeOpen); m.put("winterAfterOpen", winterAfterOpen);
        m.put("winterButtonLabel", winterButtonLabel); m.put("winterButtonUrl", winterButtonUrl); m.put("closingTitle", closingTitle); m.put("closingBody", closingBody);
        m.put("signOff", signOff); m.put("signature", signature); m.put("replyTo", replyTo);
        m.put("unsubscribeUrl", unsubscribeUrl); m.put("businessInfo", businessInfo);
        return m;
    }

    private static WelcomeContent fromMap(Map<String, Object> m) {
        return new WelcomeContent(s(m, "subject"), s(m, "greetingTitle"), s(m, "intro"), s(m, "benefitsTitle"),
                s(m, "libraryTitle"), s(m, "libraryBody"), s(m, "buttonLabel"), s(m, "buttonUrl"), s(m, "reportTitle"),
                s(m, "reportBody"), s(m, "reportTip"), s(m, "reportCaption"), s(m, "worksTitle"), s(m, "worksBody"),
                s(m, "workLabel1"), s(m, "workLabel2"), s(m, "workLabel3"), s(m, "worksCaption"),
                Boolean.parseBoolean(String.valueOf(m.get("winterEnabled"))), s(m, "winterEyebrow"), s(m, "winterTitle"),
                s(m, "winterBody"), s(m, "winterBeforeOpen"), s(m, "winterAfterOpen"), s(m, "winterButtonLabel"),
                s(m, "winterButtonUrl"), s(m, "closingTitle"), s(m, "closingBody"), s(m, "signOff"), s(m, "signature"),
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
        line("Winter 안내 머리글", winterEyebrow, winterEnabled);
        body("Winter 안내 제목", winterTitle, winterEnabled);
        if (winterTitle.length() > MAX_LINE * 2) throw invalid("Winter 안내 제목은 " + MAX_LINE * 2 + "자까지 쓸 수 있어요.");
        body("Winter 안내 본문", winterBody, winterEnabled);
        body("사전 신청 전 안내", winterBeforeOpen, winterEnabled);
        body("사전 신청 오픈 후 안내", winterAfterOpen, winterEnabled);
        line("프로그램 버튼 글자", winterButtonLabel, winterEnabled);
        if (winterEnabled || !winterButtonUrl.isBlank()) url("프로그램 버튼 링크", winterButtonUrl);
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
