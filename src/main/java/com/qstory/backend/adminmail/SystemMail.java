package com.qstory.backend.adminmail;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 서버가 자동으로 보내는 메일들. 문구는 관리자 화면에서 고치고 mail_template 표에 template_key로 저장한다(SystemMailTemplates).
 *
 * <p>본문은 글자 메일(text/plain)이다. {코드} 같은 자리표시는 보낼 때 실제 값으로 바뀐다. 꼭 있어야 하는 자리표시(required)가
 * 빠지면 저장하지 않고, 저장된 문구가 어떤 이유로든 깨져 있으면 아래 기본 문구로 보낸다. 인증 코드·재설정 링크가 빠진 메일이 나가지 않게 하려는 것이다.
 */
public enum SystemMail {

    EMAIL_VERIFICATION("system-email-verification", "가입 인증 코드",
            "회원가입 화면에서 이메일 인증 코드를 요청하면 보내요.",
            "[큐스토리] 이메일 인증 코드 {코드}",
            "안녕하세요. 큐스토리입니다.\n\n"
                    + "가입 화면에 아래 인증 코드를 입력해 주세요.\n\n"
                    + "인증 코드: {코드}\n\n"
                    + "코드는 {분}분 동안 쓸 수 있어요.\n"
                    + "직접 요청하지 않으셨다면 이 메일은 지우셔도 됩니다.\n",
            List.of(new Token("코드", "인증 코드 6자리", true, "123456"),
                    new Token("분", "코드를 쓸 수 있는 시간(분)", false, "10"))),

    PASSWORD_RESET("system-password-reset", "비밀번호 재설정",
            "로그인 화면에서 비밀번호 재설정을 요청하면 보내요.",
            "[큐스토리] 비밀번호 재설정 안내",
            "안녕하세요. 큐스토리입니다.\n\n"
                    + "비밀번호 재설정을 요청하셨어요. 아래 링크를 눌러 새 비밀번호를 정해 주세요.\n\n"
                    + "{링크}\n\n"
                    + "링크는 {분}분 동안 한 번만 쓸 수 있어요.\n"
                    + "직접 요청하지 않으셨다면 이 메일은 지우셔도 됩니다. 비밀번호는 바뀌지 않아요.\n",
            List.of(new Token("링크", "새 비밀번호를 정하는 주소", true, "https://demo.qstory.ai.kr/reset-password?token=example"),
                    new Token("분", "링크를 쓸 수 있는 시간(분)", false, "30"))),

    REPORTER_ARTICLE("system-reporter-article", "꼬마 기자단 기사 도착",
            "아이가 꼬마 기자단 기사를 완성하면 연결된 보호자에게 기사 PDF를 붙여 보내요.",
            "[큐스토리] {기자}의 꼬마 기자단 기사가 도착했어요",
            "오늘 {기자}가 책 속 친구를 인터뷰하고 기사를 썼어요.\n\n"
                    + "기사 제목: {기사제목}\n\n"
                    + "기사 전체는 첨부한 PDF에서 볼 수 있어요. 아이와 함께 읽어 보며 어떤 질문을 했는지 이야기 나눠 보세요.\n\n"
                    + "큐스토리 드림",
            List.of(new Token("기자", "아이 이름이 있으면 '이름 기자', 없으면 '우리 아이'", false, "서윤 기자"),
                    new Token("기사제목", "아이가 쓴 기사 제목", false, "헨젤과 그레텔을 만나다"))),

    WINTER_PREREG_CODE("system-winter-prereg-code", "사전신청 인증 코드",
            "겨울방학 모험대 사전신청에서 비회원이 이메일 인증 코드를 요청하면 보내요.",
            "[큐스토리] 사전신청 인증 코드 {코드}",
            "안녕하세요. 큐스토리입니다.\n\n"
                    + "겨울방학 그림책 모험대 1기 사전신청 화면에 아래 인증 코드를 입력해 주세요.\n\n"
                    + "인증 코드: {코드}\n\n"
                    + "코드는 {분}분 동안 쓸 수 있어요.\n"
                    + "직접 요청하지 않으셨다면 이 메일은 지우셔도 됩니다.\n",
            List.of(new Token("코드", "인증 코드 6자리", true, "123456"),
                    new Token("분", "코드를 쓸 수 있는 시간(분)", false, "10"))),

    WINTER_PREREG_CONFIRMED("system-winter-prereg-confirmed", "사전신청 완료 안내",
            "겨울방학 모험대 사전신청을 마치면 신청한 이메일로 보내요. 광고가 아닌 신청 내역 안내예요.",
            "[큐스토리] 겨울방학 그림책 모험대 1기 사전신청이 완료됐어요",
            "안녕하세요. 큐스토리입니다.\n\n"
                    + "겨울방학 그림책 모험대 1기 사전신청이 완료됐어요.\n\n"
                    + "신청 이메일: {이메일}\n"
                    + "오늘 결제 금액: 0원\n"
                    + "구매 시작일: 2027년 1월 4일\n"
                    + "사전신청 할인가: 기본형 19,900원(정가 24,900원), 프리미엄 49,900원(정가 59,900원)\n"
                    + "1월 4일 구매 안내 메일: {구매안내}\n\n"
                    + "신청 내역 보기: {링크}\n\n"
                    + "할인가는 이 이메일로 가입하거나 로그인한 계정에 적용돼요.\n"
                    + "구매 안내 메일을 받지 않기로 하셨어도 할인은 그대로 받을 수 있어요.\n\n"
                    + "이 메일은 사전신청 내역을 알려 드리려고 보냈어요.\n",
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
                    new Token("링크", "주문 내역을 보는 주소", false, "https://demo.qstory.ai.kr/winter/order"))),

    WINTER_ORDER_PAID("system-winter-order-paid", "모험대 이용권 열림",
            "관리자가 겨울방학 모험대 입금을 확인하면 보내요.",
            "[큐스토리] 그림책 모험대 이용권이 열렸어요",
            "안녕하세요. 큐스토리입니다.\n\n"
                    + "입금을 확인했어요. 겨울방학 그림책 모험대 1기 이용권이 열렸어요.\n\n"
                    + "주문번호: {주문번호}\n"
                    + "결제 금액: {금액}\n"
                    + "이용 기간: {기간}\n\n"
                    + "모험 시작하기: {링크}\n",
            List.of(new Token("주문번호", "주문번호", false, "W0123"),
                    new Token("금액", "결제 금액", false, "19,900원"),
                    new Token("기간", "이용 기간", false, "2027. 1. 4 – 2. 3"),
                    new Token("링크", "주문 내역을 보는 주소", false, "https://demo.qstory.ai.kr/winter/order")));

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
    public String defaultBody() { return defaultBody; }
    public List<Token> tokens() { return tokens; }

    public Text defaults() {
        return new Text(defaultSubject, defaultBody);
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
