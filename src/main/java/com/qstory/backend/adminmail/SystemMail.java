package com.qstory.backend.adminmail;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 서버가 자동으로 보내는 메일들. 문구는 관리자 화면에서 고치고 mail_template 표에 template_key로 저장한다(SystemMailTemplates).
 *
 * <p>가입 인증·비밀번호 재설정·사전신청 인증·사전신청 완료·이용권 열림·할인 구매 안내 메일은 HTML도 함께 나간다. 이 여섯은 본문 대신 칸(SystemMailSlots)을 고치고,
 * 글자 본문은 칸 값으로 만든다. 그래서 그 여섯의 defaultBody 자리는 null이다.
 *
 * <p>본문은 글자 메일(text/plain)이다. {코드} 같은 자리표시는 보낼 때 실제 값으로 바뀐다. 꼭 있어야 하는 자리표시(required)가
 * 빠지면 저장하지 않고, 저장된 문구가 어떤 이유로든 깨져 있으면 아래 기본 문구로 보낸다. 인증 코드·재설정 링크가 빠진 메일이 나가지 않게 하려는 것이다.
 */
public enum SystemMail {

    EMAIL_VERIFICATION("system-email-verification", "가입 인증 코드",
            "회원가입 화면에서 이메일 인증 코드를 요청하면 보내요.",
            "[큐스토리] 이메일 인증 코드 {코드}",
            null, // 칸으로 만든다(SystemMailSlots)
            List.of(new Token("코드", "인증 코드 6자리", true, "123456"),
                    new Token("분", "코드를 쓸 수 있는 시간(분)", false, "10"))),

    PASSWORD_RESET("system-password-reset", "비밀번호 재설정",
            "로그인 화면에서 비밀번호 재설정을 요청하면 보내요.",
            "[큐스토리] 비밀번호 재설정 안내",
            null, // 칸으로 만든다(SystemMailSlots). 가입 인증번호 메일과 같은 틀이다.
            List.of(new Token("링크", "새 비밀번호를 정하는 주소", true, "https://demo.qstory.ai.kr/reset-password?token=example"),
                    new Token("분", "링크를 쓸 수 있는 시간(분)", false, "30"))),

    ACTIVITY_REPORT("system-activity-report", "독서 리포트 도착",
            "아이가 책을 읽고 꼬마 기자단·동화작가·로봇 만들기 중 하나를 마치면 연결된 보호자에게 리포트 링크를 보내요. "
                    + "한 번 읽고 활동을 여러 개 해도 한 통만 가요.",
            "[큐스토리] {아이}의 독서 리포트가 도착했어요",
            "오늘 {아이}가 《{책}》을 읽고 {활동} 활동을 마쳤어요.\n\n"
                    + "만든 작품: {작품}\n\n"
                    + "책을 읽으며 나눈 이야기와 만든 작품을 리포트에 모아 두었어요. "
                    + "리포트 화면에서 PDF로 저장하거나 인쇄할 수도 있어요.\n\n"
                    + "리포트 보기: {링크}\n\n"
                    + "큐스토리 드림",
            List.of(new Token("아이", "아이 이름이 있으면 '이름 어린이', 없으면 '우리 아이'", false, "서윤 어린이"),
                    new Token("책", "읽은 책 제목", false, "헨젤과 그레텔"),
                    new Token("활동", "마친 활동. 꼬마 기자단, 오늘은 내가 동화작가, 나만의 로봇 만들기", false, "꼬마 기자단"),
                    new Token("작품", "아이가 만든 작품 제목", false, "과자집에서 만난 그레텔"),
                    new Token("링크", "리포트를 보는 주소", true, "https://demo.qstory.ai.kr/reports"))),

    WINTER_PREREG_CODE("system-winter-prereg-code", "사전신청 인증 코드",
            "겨울방학 모험대 사전신청에서 비회원이 이메일 인증 코드를 요청하면 보내요.",
            "[큐스토리] 사전신청 인증 코드 {코드}",
            null, // 칸으로 만든다(SystemMailSlots)
            List.of(new Token("코드", "인증 코드 6자리", true, "123456"),
                    new Token("분", "코드를 쓸 수 있는 시간(분)", false, "10"))),

    WINTER_PREREG_CONFIRMED("system-winter-prereg-confirmed", "사전신청 완료 안내",
            "겨울방학 모험대 사전신청을 마치면 신청한 이메일로 보내요. 광고가 아닌 신청 내역 안내예요.",
            "[큐스토리] 겨울방학 그림책 모험대 1기 사전신청이 완료됐어요",
            null, // 칸으로 만든다(SystemMailSlots)
            List.of(new Token("이메일", "신청한 이메일 주소", false, "parent@example.com"),
                    new Token("구매안내", "'받기로 하셨어요' 또는 '받지 않기로 하셨어요'", false, "받기로 하셨어요"),
                    new Token("링크", "사전신청 내역을 보는 주소", false, "https://demo.qstory.ai.kr/winter"))),

    WINTER_ORDER_PLACED("system-winter-order-placed", "모험대 입금 안내",
            "겨울방학 모험대 이용권을 주문하면 입금 계좌와 기한을 보내요. 주문 내역 안내예요.",
            "[큐스토리] 주문 {주문번호} 입금 안내",
            "안녕하세요. 큐스토리입니다.\n\n"
                    + "겨울방학 그림책 모험대 1기 주문을 받았어요. 아래 계좌로 한 번만 이체해 주세요.\n\n"
                    + "주문번호: {주문번호}\n"
                    + "입금할 금액: {금액}\n"
                    + "입금 계좌: {계좌}\n"
                    + "받는 분 통장 표시: {주문번호}\n"
                    + "입금 기한: {기한}까지\n\n"
                    + "기한이 지나면 주문이 자동으로 취소돼요.\n"
                    + "입금을 확인하면 메일로 다시 알려 드려요. 이미 보냈다면 다시 이체하지 마세요.\n\n"
                    + "주문 내역 보기: {링크}\n",
            List.of(new Token("주문번호", "주문번호", true, "W0123"),
                    new Token("금액", "입금할 금액", true, "19,900원"),
                    new Token("계좌", "은행, 계좌번호, 예금주", true, "큐스토리은행 000-0000-0000 (주)큐스토리"),
                    new Token("기한", "입금 기한", false, "1월 5일 오후 2시"),
                    new Token("링크", "주문 내역을 보는 주소", false, "https://demo.qstory.ai.kr/winter?step=buy"))),

    WINTER_ORDER_PAID("system-winter-order-paid", "모험대 이용권 열림",
            "관리자가 겨울방학 모험대 입금을 확인하면 보내요. 구매 내역 안내예요.",
            "[큐스토리] 그림책 모험대 이용권이 열렸어요",
            null, // 칸으로 만든다(SystemMailSlots)
            List.of(new Token("주문번호", "주문번호", false, "W0123"),
                    new Token("상품", "고른 상품. '기본형' 또는 '프리미엄'", false, "기본형"),
                    new Token("계정", "이용권이 열린 계정 이메일", false, "parent@example.com"),
                    new Token("기간", "이용 기간", false, "2027. 1. 4 – 2. 3"),
                    new Token("할인", "사전 신청 할인. 할인이 없으면 빈 글자이고 할인 줄이 빠져요", false, "−5,000원"),
                    new Token("금액", "결제 금액", false, "19,900원"),
                    new Token("실물책", "프리미엄의 실물 모험책(아이 이름 · 1권). 기본형은 빈 글자이고 줄이 빠져요", false, ""),
                    new Token("구성", "상품마다 다른 구성 안내 한 줄", false, "실물책은 포함되지 않아요."),
                    new Token("월일", "첫 주 월요일(1일 차) 날짜", false, "1월 4일"),
                    new Token("수일", "첫 주 수요일 날짜", false, "1월 6일"),
                    new Token("금일", "첫 주 금요일 날짜", false, "1월 8일"),
                    new Token("토일", "첫 주 토요일(리포트) 날짜", false, "1월 9일"),
                    new Token("링크", "구매 내역을 보는 주소", false, "https://demo.qstory.ai.kr/winter?step=buy"))),

    WINTER_PURCHASE_GUIDE("system-winter-purchase-guide", "1월 4일 할인 구매 안내",
            "사전 신청 때 구매 안내 메일 받기(광고성 정보 수신)를 고른 분께 1월 4일 오전 9시에 자동으로 보내요(운영 서버). "
                    + "그 전에 관리자가 직접 보내면 다시 나가지 않아요. 광고라 제목 앞에 (광고)가 붙어요.",
            "[큐스토리] 그림책 모험대가 오늘 출발해요! 할인가로 구매하세요",
            null, // 칸으로 만든다(SystemMailSlots)
            List.of(new Token("가격", "사전 신청자 구매가. 고른 상품에 따라 달라요", false, "19,900원"),
                    new Token("상품", "고른 상품. '기본형' 또는 '프리미엄'", false, "기본형"),
                    new Token("링크", "할인가로 구매하는 주소", false, "https://demo.qstory.ai.kr/winter?step=buy"),
                    new Token("수신거부", "구매 안내 메일을 끄는 주소. 받는 분마다 로그인 없이 바로 꺼지는 링크가 들어가요", false, "https://demo.qstory.ai.kr/winter?view=me")));

    /** 자리표시 하나. name은 중괄호 없이 쓴다. sample은 관리자 미리보기·시험 메일에 넣는 값이다. */
    public record Token(String name, String description, boolean required, String sample) {
        public String mark() {
            return "{" + name + "}";
        }
    }

    public record Text(String subject, String body) {}

    static final int MAX_SUBJECT = 120;
    static final int MAX_BODY = 5_000;
    /** 중괄호 안이 공백 없이 1~10자면 자리표시로 본다. 모르는 이름이면 오타로 보고 저장을 막는다. */
    static final Pattern MARK = Pattern.compile("\\{([^{}\\s]{1,10})}");

    private final String key;
    private final String label;
    private final String description;
    private final String defaultSubject;
    private final String defaultBody;
    private final List<Token> tokens;

    SystemMail(String key, String label, String description, String defaultSubject, String defaultBody, List<Token> tokens) {
        this.key = key;
        this.label = label;
        this.description = description;
        this.defaultSubject = defaultSubject;
        this.defaultBody = defaultBody;
        this.tokens = tokens;
    }

    public String key() { return key; }
    public String label() { return label; }
    public String description() { return description; }
    public String defaultSubject() { return defaultSubject; }
    /** HTML로 나가는 메일은 칸 기본값으로 만든 글자 본문이다(SystemMailSlots). */
    public String defaultBody() {
        return SystemMailSlots.has(this) ? SystemMailSlots.text(this, SystemMailSlots.defaults(this), null) : defaultBody;
    }
    public List<Token> tokens() { return tokens; }

    public Text defaults() {
        return new Text(defaultSubject, defaultBody());
    }

    /** 문제가 없으면 null, 있으면 관리자에게 보여 줄 문장. */
    public String problem(String subject, String body) {
        if (subject == null || subject.isBlank()) return "제목을 써 주세요.";
        if (subject.length() > MAX_SUBJECT) return "제목은 " + MAX_SUBJECT + "자까지 쓸 수 있어요.";
        if (subject.contains("\n") || subject.contains("\r")) return "제목은 한 줄로 써 주세요.";
        if (body == null || body.isBlank()) return "본문을 써 주세요.";
        if (body.length() > MAX_BODY) return "본문은 " + MAX_BODY + "자까지 쓸 수 있어요.";
        for (String text : List.of(subject, body)) {
            Matcher m = MARK.matcher(text);
            while (m.find()) {
                String name = m.group(1);
                if (tokens.stream().noneMatch(t -> t.name().equals(name))) {
                    return m.group() + "는 이 메일에서 쓸 수 없는 자리표시예요. 쓸 수 있는 것: " + allowed() + ".";
                }
            }
        }
        for (Token t : tokens) {
            if (t.required() && !subject.contains(t.mark()) && !body.contains(t.mark())) {
                return t.mark() + "가 제목이나 본문에 꼭 있어야 해요. " + t.description() + "가 들어가는 자리예요.";
            }
        }
        return null;
    }

    /** 자리표시를 값으로 바꾼다. 값이 없는 자리표시는 빈 글자로 바꾼다. 값 안의 중괄호는 다시 바꾸지 않는다. */
    public Text fill(Text text, Map<String, String> values) {
        return new Text(replace(text.subject(), values).replace('\n', ' ').replace('\r', ' '), replace(text.body(), values));
    }

    public Map<String, String> samples() {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (Token t : tokens) out.put(t.name(), t.sample());
        return out;
    }

    public static SystemMail byKey(String key) {
        for (SystemMail m : values()) if (m.key.equals(key)) return m;
        return null;
    }

    private String allowed() {
        return String.join(", ", tokens.stream().map(Token::mark).toList());
    }

    /** 글 한 덩어리의 자리표시를 값으로 바꾼다. HTML 칸(SystemMailHtml)이 쓴다. */
    String fillMarks(String text, Map<String, String> values) {
        return replace(text, values);
    }

    private String replace(String text, Map<String, String> values) {
        Matcher m = MARK.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            boolean known = tokens.stream().anyMatch(t -> t.name().equals(name));
            String value = known ? values.getOrDefault(name, "") : m.group();
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? "" : value));
        }
        m.appendTail(out);
        return out.toString();
    }
}
