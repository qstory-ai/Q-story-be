package com.qstory.backend.adminmail;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTML로 나가는 자동 메일(가입 인증번호, 사전신청 인증번호, 사전신청 완료)의 문구 칸.
 *
 * <p>칸은 시안에 실제로 있는 글 덩어리 하나씩이고 시안 순서대로 둔다. 관리자는 칸마다 문구를 고치고, 저장하면
 * mail_template.content에 {"slots":{칸 이름: 문구}}로 남는다. 기본값과 같은 칸은 저장하지 않는다.
 * 그래서 나중에 기본 문구를 바꾸면 손대지 않은 칸은 새 기본 문구를 따른다.
 *
 * <p>칸 안에서도 {코드} 같은 자리표시를 쓸 수 있다. 글자 본문(HTML을 못 보는 메일 앱용)도 이 칸 값으로 만든다(text).
 * 그래서 관리자는 한 곳만 고치면 되고 HTML과 글자 본문이 서로 다른 말을 하지 않는다.
 * 표의 항목 이름(신청 이메일, 오늘 결제한 금액 등), 가격, 머리 그림 속 글자는 칸이 아니다.
 */
public final class SystemMailSlots {

    /** name은 저장 키, label·description은 관리자 화면에 보이는 이름과 설명이다. multiline이면 줄을 바꿀 수 있다. */
    public record Slot(String name, String label, String description, String defaultValue, boolean multiline) {}

    static final String PREHEADER = "preheader";
    static final int MAX_LINE = 200;
    static final int MAX_MULTILINE = 600;

    /** 사전신청 완료 메일 글자 본문의 가격 줄. HTML은 고른 상품 하나만 보여 준다(SystemMailHtml). */
    static final String PRICE_BASIC = "기본형 19,900원(정가 24,900원)";
    static final String PRICE_PREMIUM = "프리미엄 49,900원(정가 59,900원)";

    private static final List<Slot> SIGNUP_CODE = codeSlots("Q-Story 회원가입\n인증번호예요",
            "회원가입 화면에 아래 번호를 입력해 주세요.");
    private static final List<Slot> PREREG_CODE = codeSlots("그림책 모험대 사전 신청\n인증번호예요",
            "사전 신청 화면에 아래 번호를 입력해 주세요.");
    private static final List<Slot> PREREG_CONFIRMED = List.of(
            line("preheader", "받은편지함 미리보기", "메일 목록에서 제목 옆에 보이는 한 줄이에요. 본문에는 보이지 않아요.",
                    "할인 신청이 잘 접수됐어요. 지금은 결제할 것이 없어요."),
            line("thanks", "인사 제목", "머리 그림 바로 아래 큰 글씨예요.", "보호자님, 신청해 주셔서 고마워요"),
            multi("intro", "안내 문단", "인사 제목 아래 문단이에요.",
                    "할인 신청이 잘 접수됐어요.\n지금은 결제할 것이 없고, 자동으로 결제되지도 않아요."),
            line("cardTitle", "신청 내역 제목", "보라색 카드 맨 위 제목이에요.", "신청 내역"),
            line("pass", "이용권 이름", "신청 내역 카드의 '이용권' 줄 오른쪽 값이에요.", "그림책 모험대 1기 · 4주"),
            multi("meetTitle", "구매 안내 제목", "하늘색 구역의 큰 제목이에요.", "1월 4일에\n다시 만나요!"),
            line("step1Title", "1단계 제목", "구매 순서 1번 굵은 글씨예요.", "1월 4일 월요일, 메일을 보내 드려요."),
            line("step1Text", "1단계 설명", "구매 순서 1번 아래 줄이에요.", "할인가로 살 수 있는 구매 안내 메일이에요."),
            line("step2Title", "2단계 제목", "구매 순서 2번 굵은 글씨예요.", "신청한 이메일로 로그인해요."),
            line("step2Text", "2단계 설명", "구매 순서 2번 아래 줄이에요.", "다른 계정에서는 할인이 적용되지 않아요."),
            line("step3Title", "3단계 제목", "구매 순서 3번 굵은 글씨예요.", "주문하고 계좌로 이체해요."),
            line("step3Text", "3단계 설명", "구매 순서 3번 아래 줄이에요.", "입금을 확인하면 이용권을 열어 드려요."),
            multi("schedule", "시작일 안내", "구매 순서 카드 아래 문단이에요.",
                    "1월 4일에 구매하면 그날 바로,\n5일~11일에 구매하면 1월 11일에 첫 모험을 시작해요."),
            line("helpTitle", "도움말 제목", "마을 그림 아래 제목이에요.", "신청을 바꾸고 싶다면"),
            multi("helpText", "도움말 문단", "도움말 제목 아래 문단이에요. " + SystemMailHtml.HELP_MAIL + "은 메일 링크가 돼요.",
                    "구매 안내 메일을 받지 않거나 사전 신청을 취소할 수 있어요.\n궁금한 점은 " + SystemMailHtml.HELP_MAIL + "으로 물어봐 주세요."),
            line("settingsLink", "설정 링크 글자", "신청 내역 화면으로 가는 첫 번째 링크예요.", "안내 메일 설정 바꾸기"),
            line("cancelLink", "취소 링크 글자", "신청 내역 화면으로 가는 두 번째 링크예요.", "사전 신청 취소"),
            line("footer", "맺음말", "맨 아래 보라색 띠의 글이에요.", "Q-Story · 그림책 모험대를 사전 신청하신 보호자님께 보내드려요."));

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
            case WINTER_PREREG_CODE -> PREREG_CODE;
            case WINTER_PREREG_CONFIRMED -> PREREG_CONFIRMED;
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
     * product는 사전신청 완료 메일에서 고른 상품(BASIC·PREMIUM). 그 밖이면 두 가격을 다 쓴다.
     */
    public static String text(SystemMail kind, Map<String, String> slots, String product) {
        Map<String, String> s = merge(kind, slots);
        StringBuilder t = new StringBuilder();
        if (kind == SystemMail.WINTER_PREREG_CONFIRMED) {
            String price = switch (product == null ? "" : product) {
                case "BASIC" -> PRICE_BASIC;
                case "PREMIUM" -> PRICE_PREMIUM;
                default -> PRICE_BASIC + ", " + PRICE_PREMIUM;
            };
            t.append(s.get("thanks")).append("\n\n")
                    .append(s.get("intro")).append("\n\n")
                    .append("[").append(oneLine(s.get("cardTitle"))).append("]\n")
                    .append("신청 이메일: {이메일}\n")
                    .append("이용권: ").append(s.get("pass")).append('\n')
                    .append("사전 신청 할인가: ").append(price).append('\n')
                    .append("1월 4일 구매 안내 메일: {구매안내}\n")
                    .append("오늘 결제한 금액: 0원\n\n")
                    .append(oneLine(s.get("meetTitle"))).append('\n');
            for (int i = 1; i <= 3; i++) {
                t.append(i).append(". ").append(s.get("step" + i + "Title")).append(' ').append(s.get("step" + i + "Text")).append('\n');
            }
            t.append('\n').append(s.get("schedule")).append("\n\n")
                    .append(s.get("helpTitle")).append('\n')
                    .append(s.get("helpText")).append('\n')
                    .append("신청 내역 보기: {링크}\n\n")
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

    static String oneLine(String s) {
        return s == null ? "" : s.replace('\n', ' ');
    }

    private static String normalize(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }
}
