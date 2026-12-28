package com.qstory.backend.adminmail;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTML로 나가는 자동 메일(가입 인증번호, 비밀번호 재설정, 사전신청 인증번호, 사전신청 완료, 이용권 열림, 할인 구매 안내)의 문구 칸.
 *
 * <p>칸은 시안에 실제로 있는 글 덩어리 하나씩이고 시안 순서대로 둔다. 관리자는 칸마다 문구를 고치고, 저장하면
 * mail_template.content에 {"slots":{칸 이름: 문구}}로 남는다. 기본값과 같은 칸은 저장하지 않는다.
 * 그래서 나중에 기본 문구를 바꾸면 손대지 않은 칸은 새 기본 문구를 따른다.
 *
 * <p>칸 안에서도 {코드} 같은 자리표시를 쓸 수 있다. 글자 본문(HTML을 못 보는 메일 앱용)도 이 칸 값으로 만든다(text).
 * 그래서 관리자는 한 곳만 고치면 되고 HTML과 글자 본문이 서로 다른 말을 하지 않는다.
 * 표의 항목 이름(신청 이메일, 결제 금액 등), 가격, 상품 구성, 머리 그림 속 글자는 칸이 아니다.
 */
public final class SystemMailSlots {

    /** name은 저장 키, label·description은 관리자 화면에 보이는 이름과 설명이다. multiline이면 줄을 바꿀 수 있다. */
    public record Slot(String name, String label, String description, String defaultValue, boolean multiline) {}

    static final String PREHEADER = "preheader";
    static final int MAX_LINE = 200;
    static final int MAX_MULTILINE = 600;

    /** 상품별로 정해진 값. 칸이 아니라 코드에 둔다(가격은 사이트 값과 같아야 한다). */
    record Product(String code, String name, String guideName, String list, String sale, String discount, String makeup) {}

    static final Product BASIC = new Product("BASIC", "기본형", "4주 기본형", "24,900원", "19,900원", "5,000원",
            "디지털 이용권 · 실물책 미포함");
    static final Product PREMIUM = new Product("PREMIUM", "프리미엄", "4주 프리미엄", "59,900원", "49,900원", "10,000원",
            "디지털 이용권 · 맞춤 PDF · 실물책 1권");

    /** BASIC·PREMIUM이면 그 상품, 그 밖(안 고름, null)이면 null. */
    static Product product(String code) {
        if (BASIC.code().equals(code)) return BASIC;
        if (PREMIUM.code().equals(code)) return PREMIUM;
        return null;
    }

    private static final List<Slot> SIGNUP_CODE = codeSlots("Q-Story 회원가입\n인증번호예요",
            "회원가입 화면에 아래 번호를 입력해 주세요.");
    private static final List<Slot> PREREG_CODE = codeSlots("그림책 모험대 사전 신청\n인증번호예요",
            "사전 신청 화면에 아래 번호를 입력해 주세요.");
    /** 가입 인증번호 메일 틀에서 번호 상자 자리에 버튼을 둔다. {링크}는 버튼 주소로 늘 들어가고, 버튼이 안 눌릴 때를 위해 fallback 칸에도 글로 둔다. */
    private static final List<Slot> PASSWORD_RESET = List.of(
            line("preheader", "받은편지함 미리보기", "메일 목록에서 제목 옆에 보이는 한 줄이에요. 본문에는 보이지 않아요.",
                    "새 비밀번호를 정하는 링크예요 · {분}분 동안 쓸 수 있어요."),
            multi("title", "머리말", "로고 아래 큰 제목이에요.", "Q-Story 비밀번호\n재설정 안내예요"),
            line("guide", "안내 문장", "머리말 아래 한 줄이에요.", "아래 버튼을 눌러 새 비밀번호를 정해 주세요."),
            line("button", "버튼 글자", "하늘색 상자 안 보라 버튼이에요. 누르면 재설정 화면으로 가요.", "새 비밀번호 정하기"),
            line("validity", "유효 시간 문구", "버튼 바로 아래 작은 글씨예요.", "링크는 {분}분 동안 한 번만 쓸 수 있어요"),
            multi("fallback", "주소 안내", "상자 아래 작은 글씨예요. {링크}가 꼭 있어야 해요. 버튼이 안 눌리는 메일 앱을 위한 자리예요.",
                    "버튼이 눌리지 않으면 아래 주소를 복사해 브라우저에 붙여 넣어 주세요.\n{링크}"),
            multi("notice", "주의 문구", "주소 안내 아래 문단이에요.",
                    "직접 요청하지 않으셨다면 이 메일은 지우셔도 돼요.\n비밀번호는 바뀌지 않아요."),
            line("footer", "맺음말", "맨 아래 회색 글이에요. " + SystemMailHtml.HELP_MAIL + "은 메일 링크가 돼요.",
                    "Q-Story · 궁금한 점은 " + SystemMailHtml.HELP_MAIL + "으로 물어봐 주세요."));
    private static final List<Slot> PREREG_CONFIRMED = List.of(
            line("preheader", "받은편지함 미리보기", "메일 목록에서 제목 옆에 보이는 한 줄이에요. 본문에는 보이지 않아요.",
                    "할인 신청이 잘 접수됐어요. 지금은 결제할 것이 없어요."),
            line("thanks", "인사 제목", "머리 그림 바로 아래 큰 글씨예요.", "신청해 주셔서 감사합니다."),
            multi("intro", "안내 문단", "인사 제목 아래 문단이에요.",
                    "할인 신청이 잘 접수됐어요.\n지금은 결제할 것이 없고, 자동으로 결제되지도 않아요."),
            line("cardTitle", "신청 내역 제목", "회색 카드 맨 위 제목이에요.", "신청 내역"),
            line("pass", "이용권 이름", "신청 내역 카드의 '이용권' 줄 값이에요. 뒤에 기본형·프리미엄이 붙어요.", "그림책 모험대 1기 · 4주"),
            multi("meetTitle", "시작 안내 제목", "하늘색 구역의 큰 제목이에요.", "1월 4일에 첫 모험을\n시작해 봐요!"),
            line("step1Title", "1단계 제목", "순서 1번 빨간 글씨예요.", "1월 이용권은 1월 11일까지 구매할 수 있어요."),
            line("step1Text", "1단계 설명", "순서 1번 아래 줄이에요.", "안내 메일을 신청하셨다면 1월 4일에 보내 드려요."),
            line("step2Title", "2단계 제목", "순서 2번 굵은 글씨예요.", "신청한 이메일로 로그인해요."),
            line("step2Text", "2단계 설명", "순서 2번 아래 줄이에요.", "다른 계정에서는 할인이 적용되지 않아요."),
            line("step3Title", "3단계 제목", "순서 3번 굵은 글씨예요.", "주문하고 계좌로 이체해요."),
            line("step3Text", "3단계 설명", "순서 3번 아래 줄이에요.", "입금을 확인하면 이용권을 열어 드려요."),
            line("helpTitle", "도움말 제목", "마을 그림 아래 제목이에요.", "신청을 바꾸고 싶다면"),
            multi("helpText", "도움말 문단", "도움말 제목 아래 문단이에요. " + SystemMailHtml.HELP_MAIL + "은 메일 링크가 돼요.",
                    "구매 안내 메일을 받지 않거나 사전 신청을 취소할 수 있어요.\n궁금한 점은 " + SystemMailHtml.HELP_MAIL + "으로 물어봐 주세요."),
            line("settingsLink", "설정 링크 글자", "신청 내역 화면으로 가는 첫 번째 링크예요.", "안내 메일 설정 바꾸기"),
            line("cancelLink", "취소 링크 글자", "신청 내역 화면으로 가는 두 번째 링크예요.", "사전 신청 취소"),
            line("footer", "맺음말", "맨 아래 보라색 띠의 글이에요.", "Q-Story · 그림책 모험대를 사전 신청하신 보호자님께 보내 드려요."));

    private static final List<Slot> ORDER_PAID = List.of(
            line("preheader", "받은편지함 미리보기", "메일 목록에서 제목 옆에 보이는 한 줄이에요. 본문에는 보이지 않아요.",
                    "입금을 확인했어요. 지금 바로 첫 그림책을 펼쳐 보세요."),
            line("thanks", "인사 제목", "머리 그림 바로 아래 큰 글씨예요.", "보호자님, 입금을 확인했어요"),
            multi("intro", "안내 문단", "인사 제목 아래 문단이에요.", "구매해 주셔서 고마워요.\n지금 바로 아이와 첫 그림책을 펼쳐 보세요."),
            line("cardTitle", "구매 내역 제목", "회색 카드 맨 위 제목이에요.", "구매 내역"),
            line("pass", "이용권 이름", "구매 내역 카드의 '이용권' 줄 오른쪽 값이에요.", "그림책 모험대 1기 · 4주 {상품}"),
            line("payMethod", "결제 방법", "구매 내역 카드의 '결제 방법' 줄 오른쪽 값이에요.", "계좌이체"),
            line("weekTitle", "그림책 소개 제목", "하늘색 구역의 큰 제목이에요.", "이번 주에 만날 그림책"),
            line("bookTitle", "그림책 이름", "표지 아래 글씨예요.", "《눈사람은 여름에 뭘 할까?》"),
            line("day1Title", "1번 제목", "모험 순서 1번 굵은 글씨예요.", "그림책 세계로 출발!"),
            line("day1Text", "1번 설명", "모험 순서 1번 아래 글씨예요.", "큐돌이와 새 그림책을 읽어요."),
            line("day2Title", "2번 제목", "모험 순서 2번 굵은 글씨예요.", "비밀 우체국"),
            line("day2Text", "2번 설명", "모험 순서 2번 아래 글씨예요.", "책 속 주인공에게 궁금한 걸 물어봐요."),
            line("day3Title", "3번 제목", "모험 순서 3번 굵은 글씨예요.", "상상력 연구소"),
            line("day3Text", "3번 설명", "모험 순서 3번 아래 글씨예요.", "아이의 생각을 작품으로 만들어요."),
            line("day4Title", "4번 제목", "모험 순서 4번 굵은 글씨예요.", "이번 주 모험 돌아보기"),
            line("day4Text", "4번 설명", "모험 순서 4번 아래 글씨예요.", "아이가 한 주 동안 남긴 말을 살펴보세요."),
            line("infoTitle", "이용 안내 제목", "마을 그림 아래 제목이에요.", "알아 두면 좋아요"),
            line("getsTitle", "이용권 혜택 제목", "이용 안내 카드 첫 항목 이름이에요.", "이용권 혜택"),
            multi("getsText", "이용권 혜택 설명", "{구성}은 상품마다 다른 한 줄이에요.",
                    "그림책 4편, 모험 1·2·3 활동 12회,\n주간 독서 리포트, 디지털 모험록이에요.\n{구성}"),
            line("shipTitle", "실물책 배송 제목", "프리미엄 메일에만 나오는 항목 이름이에요.", "실물 모험책 배송"),
            multi("shipText", "실물책 배송 설명", "프리미엄 메일에만 나와요.",
                    "4주 모험이 끝나면 책으로 만들어서 보내 드려요.\n국내 기본 배송비는 이용권에 포함돼 있어요."),
            line("refundTitle", "취소·환불 제목", "이용 안내 카드 취소·환불 항목 이름이에요.", "취소·환불"),
            multi("refundText", "취소·환불 설명", "취소·환불 항목 설명이에요.",
                    "마이페이지의 이용권 화면에서 요청할 수 있어요.\n결제 후 7일 안이고 유료 이야기를 이용하지 않았다면 전액,\n이용했다면 남은 일수만큼 환불해 드려요."),
            line("contactTitle", "문의 제목", "이용 안내 카드 문의 항목 이름이에요.", "문의"),
            multi("contactText", "문의 설명", SystemMailHtml.HELP_MAIL + "은 메일 링크가 돼요.", SystemMailHtml.HELP_MAIL),
            line("sellerTitle", "판매자 정보 제목", "이용 안내 카드 마지막 항목 이름이에요.", "판매자 정보"),
            multi("sellerText", "판매자 정보", "상호, 대표자, 사업자등록번호, 연락처를 써 주세요.", "큐스토리 · " + SystemMailHtml.HELP_MAIL),
            line("footer", "맺음말", "맨 아래 보라색 띠의 글이에요.", "Q-Story · 그림책 모험대를 구매하신 보호자님께 보내 드려요."));

    /** MAIL-04. 가격, 티켓의 할인 줄, 이용권 구성 칸(4편, 12회 등)은 상품에서 정해지는 값이라 칸이 아니다. */
    private static final List<Slot> PURCHASE_GUIDE = List.of(
            line("preheader", "받은편지함 미리보기", "메일 목록에서 제목 옆에 보이는 한 줄이에요. 본문에는 보이지 않아요.",
                    "사전 신청하신 보호자님께 약속한 할인가 {가격}로 드려요."),
            line("thanks", "인사 제목", "머리 그림 바로 아래 큰 글씨예요.", "기다려 주셔서 감사합니다."),
            multi("intro", "안내 문단", "인사 제목 아래 문단이에요.",
                    "월요일인 오늘은 모험을 시작하기 딱 좋은 날이에요.\n사전 신청하신 보호자님께는 약속한 할인가로 드려요."),
            line("period", "구매 기간", "보라 티켓의 할인 줄 아래 한 줄이에요.", "구매 기간  1월 11일까지"),
            line("button", "버튼 글자", "티켓 안 흰 버튼과 맨 아래 보라 버튼 글자예요. {링크}로 가요.", "할인가로 구매하기"),
            line("ticketNote", "티켓 안내", "티켓 버튼 아래 작은 글씨예요.", "사전 신청한 이메일로 로그인해야 할인이 적용돼요."),
            multi("stepsTitle", "구매 방법 제목", "하늘색 구역의 큰 제목이에요.", "입금이 확인된 날을 기준으로\n이용권 사용이 가능해요."),
            line("step1Title", "STEP 1 제목", "구매 방법 1번 굵은 글씨예요.", "신청한 이메일로 로그인해요."),
            line("step1Text", "STEP 1 설명", "구매 방법 1번 아래 줄이에요.", "{가격}이 맞는지 확인해 주세요."),
            line("step2Title", "STEP 2 제목", "구매 방법 2번 굵은 글씨예요.", "주문하고 입금 계좌를 확인해요."),
            line("step2Text", "STEP 2 설명 · 기본형", "기본형 메일의 구매 방법 2번 아래 줄이에요.", "결제는 계좌이체로 할 수 있어요."),
            line("step2TextPremium", "STEP 2 설명 · 프리미엄", "프리미엄 메일의 구매 방법 2번 아래 줄이에요.", "실물책 받을 주소도 적고, 계좌이체로 결제해요."),
            line("step3Title", "STEP 3 제목", "구매 방법 3번 굵은 글씨예요.", "입금 기한 안에 이체해요."),
            line("step3Text", "STEP 3 설명", "구매 방법 3번 아래 줄이에요.", "받는 분 통장에 주문번호가 보이도록 적어 주세요."),
            line("doneTitle", "마지막 칸 제목", "노란 체크 칸 굵은 글씨예요.", "이용권이 열려요!"),
            line("doneText", "마지막 칸 설명", "노란 체크 칸 아래 줄이에요.", "입금을 확인하면 메일로 알려 드려요."),
            line("basicNote", "기본형 구성 안내", "기본형 메일의 구성 카드 맨 아래 줄이에요.", "실물책은 포함되지 않아요."),
            line("premiumTitle", "프리미엄 추가 제목", "프리미엄 메일의 보라 칸 위 글씨예요.", "프리미엄에는 이것도 들어 있어요"),
            line("premiumNote", "프리미엄 구성 안내", "프리미엄 메일의 구성 카드 맨 아래 줄이에요.", "실물 모험책은 4주 모험이 끝나면 만들어서 보내 드려요."),
            multi("closing", "맺음 문단", "맨 아래 보라 버튼 아래 문단이에요. " + SystemMailHtml.HELP_MAIL + "은 메일 링크가 돼요.",
                    "구매하지 않으면 결제되지 않아요.\n궁금한 점은 " + SystemMailHtml.HELP_MAIL + "으로 물어봐 주세요."),
            line("footer", "맺음말", "맨 아래 보라색 띠의 글이에요.", "Q-Story · 할인 구매 안내 메일을 신청하신 보호자님께 보내 드려요."),
            line("unsubscribe", "수신 거부 링크 글자", "맺음말 아래 밑줄 링크예요. {수신거부}로 가요.", "광고 메일 수신 거부 / Unsubscribe"));

    private SystemMailSlots() {}

    private static List<Slot> codeSlots(String title, String guide) {
        return List.of(
                line("preheader", "받은편지함 미리보기", "메일 목록에서 제목 옆에 보이는 한 줄이에요. 본문에는 보이지 않아요.",
                        "인증번호 {코드} · {분}분 안에 입력해 주세요."),
                multi("title", "머리말", "로고 아래 큰 제목이에요.", title),
                line("guide", "안내 문장", "머리말 아래 한 줄이에요.", guide),
                line("code", "인증번호 칸", "하늘색 상자 안 큰 글씨예요. {코드}가 꼭 있어야 해요.", "{코드}"),
                line("validity", "유효 시간 문구", "인증번호 바로 아래 작은 글씨예요.", "{분}분 안에 입력해 주세요"),
                multi("notice", "주의 문구", "상자 아래 문단이에요.",
                        "직접 요청하지 않으셨다면 이 메일은 무시해 주세요.\n인증번호는 다른 사람에게 알려 주지 마세요."),
                line("footer", "맺음말", "맨 아래 회색 글이에요. " + SystemMailHtml.HELP_MAIL + "은 메일 링크가 돼요.",
                        "Q-Story · 궁금한 점은 " + SystemMailHtml.HELP_MAIL + "으로 물어봐 주세요."));
    }

    private static Slot line(String name, String label, String description, String value) {
        return new Slot(name, label, description, value, false);
    }

    private static Slot multi(String name, String label, String description, String value) {
        return new Slot(name, label, description, value, true);
    }

    /** 이 메일의 칸. HTML이 없는 글자 메일이면 비어 있다. */
    public static List<Slot> of(SystemMail kind) {
        return switch (kind) {
            case EMAIL_VERIFICATION -> SIGNUP_CODE;
            case PASSWORD_RESET -> PASSWORD_RESET;
            case WINTER_PREREG_CODE -> PREREG_CODE;
            case WINTER_PREREG_CONFIRMED -> PREREG_CONFIRMED;
            case WINTER_ORDER_PAID -> ORDER_PAID;
            case WINTER_PURCHASE_GUIDE -> PURCHASE_GUIDE;
            default -> List.of();
        };
    }

    public static boolean has(SystemMail kind) {
        return !of(kind).isEmpty();
    }

    public static Map<String, String> defaults(SystemMail kind) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Slot s : of(kind)) out.put(s.name(), s.defaultValue());
        return out;
    }

    /** 받은 값을 기본값 위에 얹는다. 모르는 칸 이름과 null은 버린다. 줄바꿈은 \n 하나로 맞춘다. */
    public static Map<String, String> merge(SystemMail kind, Map<String, ?> values) {
        Map<String, String> out = defaults(kind);
        if (values == null) return out;
        for (Slot s : of(kind)) {
            Object v = values.get(s.name());
            if (v instanceof String text) out.put(s.name(), normalize(text));
        }
        return out;
    }

    /** 기본값과 다른 칸만. 저장할 때 쓴다. */
    public static Map<String, String> changed(SystemMail kind, Map<String, String> slots) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Slot s : of(kind)) {
            String v = slots.get(s.name());
            if (v != null && !v.equals(s.defaultValue())) out.put(s.name(), v);
        }
        return out;
    }

    /**
     * 문제가 없으면 null. 칸이 비었거나 길거나, 한 줄 칸에 줄바꿈이 있거나, 꼭 있어야 할 자리표시가 본문 칸 어디에도 없으면 막는다.
     * 모르는 자리표시와 제목 규칙은 SystemMail.problem으로 본다(본문 자리에 칸으로 만든 글자 본문을 넣는다).
     */
    public static String problem(SystemMail kind, String subject, Map<String, String> slots) {
        for (Slot s : of(kind)) {
            String v = slots.get(s.name());
            if (v == null || v.isBlank()) return "'" + s.label() + "' 칸이 비어 있어요. 기본 문구로 두려면 칸 되돌리기를 눌러 주세요.";
            int max = s.multiline() ? MAX_MULTILINE : MAX_LINE;
            if (v.length() > max) return "'" + s.label() + "' 칸은 " + max + "자까지 쓸 수 있어요.";
            if (!s.multiline() && v.contains("\n")) return "'" + s.label() + "' 칸은 한 줄로 써 주세요.";
        }
        for (SystemMail.Token t : kind.tokens()) {
            // 받은편지함 미리보기는 본문에 보이지 않으니 세지 않는다.
            if (t.required() && slots.entrySet().stream()
                    .noneMatch(e -> !e.getKey().equals(PREHEADER) && e.getValue().contains(t.mark()))) {
                return t.mark() + "가 본문 칸 중 하나에 꼭 있어야 해요. " + t.description() + "가 들어가는 자리예요.";
            }
        }
        return kind.problem(subject, text(kind, slots, null));
    }

    /**
     * 칸 값으로 만든 글자 본문. 자리표시는 그대로 남는다(보낼 때 SystemMail.fill이 바꾼다).
     * product는 고른 상품(BASIC·PREMIUM). 사전신청 완료·할인 구매 안내 메일은 그 밖이면 두 가격을 다 쓰고,
     * 이용권 열림 메일은 PREMIUM일 때만 실물책 배송 항목을 넣는다.
     */
    public static String text(SystemMail kind, Map<String, String> slots, String product) {
        Map<String, String> s = merge(kind, slots);
        StringBuilder t = new StringBuilder();
        Product p = product(product);
        if (kind == SystemMail.WINTER_PREREG_CONFIRMED) {
            t.append(s.get("thanks")).append("\n\n")
                    .append(s.get("intro")).append("\n\n")
                    .append("[").append(oneLine(s.get("cardTitle"))).append("]\n")
                    .append("신청 이메일: {이메일}\n")
                    .append("이용권: ").append(s.get("pass")).append(p == null ? "" : " " + p.name()).append('\n');
            if (p == null) {
                t.append("사전 신청자 구매가: 기본형 ").append(BASIC.sale()).append("(일반 ").append(BASIC.list()).append("), 프리미엄 ")
                        .append(PREMIUM.sale()).append("(일반 ").append(PREMIUM.list()).append(")\n");
            } else {
                t.append("이용권 구성: ").append(p.makeup()).append('\n')
                        .append("일반 구매가: ").append(p.list()).append('\n')
                        .append("사전 신청자 구매가: ").append(p.sale()).append('\n');
            }
            t.append('\n').append(oneLine(s.get("meetTitle"))).append('\n');
            for (int i = 1; i <= 3; i++) {
                t.append(i).append(". ").append(s.get("step" + i + "Title")).append(' ').append(s.get("step" + i + "Text")).append('\n');
            }
            t.append('\n').append(s.get("helpTitle")).append('\n')
                    .append(s.get("helpText")).append('\n')
                    .append("신청 내역 보기: {링크}\n\n")
                    .append(s.get("footer")).append('\n');
        } else if (kind == SystemMail.WINTER_ORDER_PAID) {
            t.append(s.get("thanks")).append("\n\n")
                    .append(s.get("intro")).append("\n\n")
                    .append("[").append(s.get("cardTitle")).append("]\n")
                    .append("이용권: ").append(s.get("pass")).append('\n')
                    .append("실물 모험책: {실물책}\n")
                    .append("주문번호: {주문번호}\n")
                    .append("이용 계정: {계정}\n")
                    .append("이용 기간: {기간}\n")
                    .append("결제 방법: ").append(s.get("payMethod")).append('\n')
                    .append("사전 신청 할인: {할인}\n")
                    .append("결제 금액: {금액}\n")
                    .append("구매 내역 보기: {링크}\n\n")
                    .append("[").append(s.get("weekTitle")).append("] ").append(s.get("bookTitle")).append('\n');
            for (int i = 1; i <= 4; i++) {
                t.append(i).append(". ").append(s.get("day" + i + "Title")).append(": ").append(s.get("day" + i + "Text")).append('\n');
            }
            t.append('\n').append("[").append(s.get("infoTitle")).append("]\n");
            for (String k : orderInfoKeys(p == PREMIUM)) {
                t.append(s.get(k + "Title")).append('\n').append(s.get(k + "Text")).append("\n\n");
            }
            t.append(s.get("footer")).append('\n');
        } else if (kind == SystemMail.WINTER_PURCHASE_GUIDE) {
            boolean premium = p == PREMIUM;
            t.append(s.get("thanks")).append("\n\n")
                    .append(s.get("intro")).append("\n\n");
            if (p == null) {
                t.append("[사전 신청자 구매가]\n")
                        .append("4주 기본형 ").append(BASIC.sale()).append(" (일반 구매가 ").append(BASIC.list()).append("에서 ")
                        .append(BASIC.discount()).append(" 할인)\n")
                        .append("4주 프리미엄 ").append(PREMIUM.sale()).append(" (일반 구매가 ").append(PREMIUM.list()).append("에서 ")
                        .append(PREMIUM.discount()).append(" 할인)\n");
            } else {
                t.append("[").append(p.guideName()).append("] ").append(p.sale()).append('\n')
                        .append("일반 구매가 ").append(p.list()).append("에서 ").append(p.discount()).append(" 할인\n");
            }
            t.append(s.get("period")).append('\n')
                    .append(s.get("button")).append(": {링크}\n")
                    .append(s.get("ticketNote")).append("\n\n")
                    .append(oneLine(s.get("stepsTitle"))).append('\n');
            for (int i = 1; i <= 3; i++) {
                String text = i == 2 && premium ? s.get("step2TextPremium") : s.get("step" + i + "Text");
                t.append("STEP ").append(i).append(". ").append(s.get("step" + i + "Title")).append(' ').append(text).append('\n');
            }
            t.append("✓ ").append(s.get("doneTitle")).append(' ').append(s.get("doneText")).append("\n\n")
                    .append("[").append(p == null ? "4주 이용권" : p == PREMIUM ? "4주 프리미엄형" : "4주 기본형").append("]\n")
                    .append("새 그림책 4편 · 모험 1·2·3 활동 12회 · 독서 리포트 매주 · 그림책 모험록 1권\n");
            if (p == BASIC) {
                t.append(s.get("basicNote")).append('\n');
            } else {
                t.append(s.get("premiumTitle")).append(": 맞춤 PDF 1개 · 실물 모험책 1권")
                        .append(p == null ? "(프리미엄)" : "").append('\n')
                        .append(s.get("premiumNote")).append('\n');
            }
            t.append('\n').append(s.get("closing")).append("\n\n")
                    .append(s.get("footer")).append('\n')
                    .append(s.get("unsubscribe")).append(": {수신거부}\n");
        } else if (kind == SystemMail.PASSWORD_RESET) {
            // 글자 본문에는 버튼이 없으니 주소를 바로 쓴다. fallback 칸은 HTML 전용이다.
            t.append(oneLine(s.get("title"))).append("\n\n")
                    .append(s.get("guide")).append("\n\n")
                    .append("{링크}\n\n")
                    .append(s.get("validity")).append("\n\n")
                    .append(s.get("notice")).append("\n\n")
                    .append(s.get("footer")).append('\n');
        } else if (has(kind)) {
            t.append(oneLine(s.get("title"))).append("\n\n")
                    .append(s.get("guide")).append("\n\n")
                    .append("인증 코드: ").append(s.get("code")).append('\n')
                    .append(s.get("validity")).append("\n\n")
                    .append(s.get("notice")).append("\n\n")
                    .append(s.get("footer")).append('\n');
        }
        return t.toString();
    }

    /** 이용권 열림 메일의 이용 안내 항목 순서. 실물책 배송은 프리미엄에만 있다. */
    static List<String> orderInfoKeys(boolean premium) {
        return premium ? List.of("gets", "ship", "refund", "contact", "seller") : List.of("gets", "refund", "contact", "seller");
    }

    static String oneLine(String s) {
        return s == null ? "" : s.replace('\n', ' ');
    }

    private static String normalize(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }
}
