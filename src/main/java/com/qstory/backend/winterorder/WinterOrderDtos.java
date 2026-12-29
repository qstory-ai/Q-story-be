package com.qstory.backend.winterorder;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 겨울방학 모험대 주문(189) 요청과 응답. 시각은 한국 시간(+09:00)이 붙은 ISO-8601 글자, 날짜는 yyyy-MM-dd다. */
public final class WinterOrderDtos {

    private WinterOrderDtos() {}

    /**
     * 주문 확인 화면(PAY-02)이 처음 부른다. open은 지금 이 계정이 주문할 수 있는 기간인지다(QA 테스트 계정은 늘 true).
     * preregApplied가 true면 discount가 붙는다. cohort와 이용 기간은 지금 주문하면 받는 값이다.
     * product·listPrice·discount·amount는 기본형 값이다. 고를 수 있는 상품 전부의 금액은 products에 있다.
     */
    public record Quote(boolean open, @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime opensAt,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime closesAt,
                        String product, int listPrice, int discount, int amount, boolean preregApplied,
                        String accountEmail, WinterCohort cohort,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate accessStartsOn,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate accessEndsOn, int depositHours,
                        List<ProductPrice> products) {}

    /** 상품 하나의 금액. product는 BASIC 또는 PREMIUM이다. */
    public record ProductPrice(String product, int listPrice, int discount, int amount) {}

    /** 입금 계좌. 서버 설정(QSTORY_WINTER_BANK_*)이 비어 있으면 ready=false이고 나머지는 null이다. */
    public record Bank(boolean ready, String bankName, String accountNumber, String holder) {}

    public record Order(UUID id, String orderNo, WinterOrderStatus status, String product, int listPrice, int discount,
                        int amount, WinterCohort cohort,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate accessStartsOn,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate accessEndsOn,
                        String accountEmail,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime depositDeadlineAt,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime createdAt,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime paidAt,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime refundRequestedAt,
                        UUID bookChildId, String bookChildName, ShippingInfo shipping, String refundReason,
                        Book book) {}

    /** 실물 모험책 제작 단계(202). 순서대로 모으기, 편집, 원고 확인, 인쇄, 배송이다. */
    public enum BookStage { COLLECTING, EDITING, PROOF, PRINTING, SHIPPING }

    /**
     * 프리미엄 주문의 실물 모험책(202). 기본형이면 Order.book이 null이다.
     * stage가 null이면 관리자가 아직 단계를 적지 않은 것이다. 화면은 이용 중이면 모으기, 끝났으면 편집으로 본다.
     * proofPages는 원고 확인 단계에서 관리자가 올린 쪽이다. 날짜는 정해지기 전에는 null이다.
     */
    public record Book(BookStage stage, List<ProofPage> proofPages,
                       @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate proofDueOn,
                       @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate shipExpectedOn,
                       @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime proofConfirmedAt,
                       String proofNote,
                       @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime proofNotedAt) {}

    /** 원고 한 쪽. label은 '표지', '1주차 · 내가 만난 이야기' 같은 이름이고 url은 https 그림 주소다. */
    public record ProofPage(String label, String url) {}

    /** 고칠 곳 보내기(MY-25). note는 꼭 적고 1000자까지다. */
    public record BookFixRequest(String note) {}

    /**
     * 관리자가 모험책 단계와 원고를 적는다(202). 값이 null인 칸은 그대로 둔다.
     * proofPages에 빈 목록을 보내면 원고를 비운다. 날짜는 yyyy-MM-dd다.
     */
    public record AdminBookUpdate(BookStage stage, List<ProofPage> proofPages,
                                  @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate proofDueOn,
                                  @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate shipExpectedOn) {}

    /** 프리미엄 실물책 배송지(195). phone은 숫자만, zip은 숫자 5자리다. addressDetail은 없으면 null이다. */
    public record ShippingInfo(String name, String phone, String zip, String address, String addressDetail) {}

    /**
     * 배송지 적기. 주문할 때 PlaceRequest.shipping으로 보내거나 나중에 PUT /v1/winter-order/me/shipping으로 보낸다.
     * agreed는 배송지 개인정보 수집·이용 동의이고 꼭 true다. phone은 '-'와 공백을 빼고 숫자 9~11자리, zip은 숫자 5자리다.
     * name은 40자, address는 200자, addressDetail은 100자까지다. addressDetail은 없어도 된다.
     */
    public record ShippingRequest(String name, String phone, String zip, String address, String addressDetail,
                                  Boolean agreed) {}

    /** 환불 요청 본문. reason은 SCHEDULE, NOT_INTERESTED, HARD_TO_USE, OTHER 중 하나이거나 없어도 된다. 본문 자체가 없어도 된다. */
    public record RefundRequest(String reason) {}

    /**
     * order는 이 계정의 가장 최근 주문이다(없으면 null). bank는 입금을 기다리거나 기한이 지난 주문에만 붙는다.
     * schedule은 이용권이 열려 있을 때만 붙는 가정별 4주 일정이다(WinterAdventure).
     */
    public record Mine(Order order, Bank bank, boolean passOpen, Schedule schedule) {}

    /**
     * 가정별 4주 일정. startsOn이 1일 차, endsOn은 그날부터 한 달째 되는 날의 전날이다. day는 오늘이 몇 일 차인지이고 기간 밖이면 null이다.
     * next는 다음에 열릴 활동이고 다 열렸으면 null이다. 홈의 "다음 활동은 ○일에 열려요"가 이 값을 쓴다.
     */
    public record Schedule(@JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate startsOn,
                           @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate endsOn,
                           @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate today,
                           Integer day, List<ScheduleWeek> weeks, NextStep next) {}

    /** storyId는 그 주의 그림책이다. 아직 정하지 않은 주차는 null이다. */
    public record ScheduleWeek(int week, String storyId, List<ScheduleStep> steps) {}

    public record ScheduleStep(WinterAdventure.Step step, String label,
                               @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate opensOn, boolean open) {}

    public record NextStep(int week, WinterAdventure.Step step, String label,
                           @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate opensOn) {}

    /** 관리자 "오늘 몇 일 차" 목록 한 줄. openedToday는 오늘 열린 활동(예: 1주차 대화)이고 없으면 빈 목록이다. */
    public record TodayItem(UUID id, String orderNo, String accountEmail,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate startsOn,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate endsOn,
                            int day, List<String> openedToday, boolean qaAccount) {}

    public record TodayList(@JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate today, List<TodayItem> items) {}

    /**
     * termsAgreed는 이용 기간·금액·취소·환불 규정 동의(PAY-02 필수).
     * entryFrom과 utm은 구매 화면에 들어온 경로다. 없어도 된다. 서버가 글자를 정리해서 주문에 남긴다.
     * product는 BASIC 또는 PREMIUM이다. 없으면 BASIC이다.
     * childId는 프리미엄 실물책을 만들 아이(parent_child.id)다. 프리미엄이면 꼭 있어야 하고 기본형이면 쓰지 않는다.
     * shipping은 프리미엄 실물책 배송지다(195). 프리미엄이면 꼭 있어야 하고 기본형이면 쓰지 않는다.
     */
    public record PlaceRequest(Boolean termsAgreed, String entryFrom, String utmSource, String utmMedium,
                               String utmCampaign, String product, UUID childId, ShippingRequest shipping) {
        public PlaceRequest(Boolean termsAgreed) {
            this(termsAgreed, null, null, null, null, null, null, null);
        }

        public PlaceRequest(Boolean termsAgreed, String entryFrom, String utmSource, String utmMedium,
                            String utmCampaign, String product, UUID childId) {
            this(termsAgreed, entryFrom, utmSource, utmMedium, utmCampaign, product, childId, null);
        }

        public PlaceRequest(Boolean termsAgreed, String entryFrom, String utmSource, String utmMedium,
                            String utmCampaign) {
            this(termsAgreed, entryFrom, utmSource, utmMedium, utmCampaign, null, null, null);
        }

        public PlaceRequest(Boolean termsAgreed, String entryFrom, String utmSource, String utmMedium,
                            String utmCampaign, String product) {
            this(termsAgreed, entryFrom, utmSource, utmMedium, utmCampaign, product, null, null);
        }
    }

    /** created=false면 이미 입금을 기다리는 주문을 그대로 돌려준 것이다. */
    public record PlaceResult(boolean created, Order order, Bank bank) {}

    /** 입금 정보 보내기(ORD-03). depositorName은 꼭, 나머지는 보호자가 적은 글자 그대로다. */
    public record CheckRequest(String depositorName, String depositedAt, String amount) {}

    public record AdminItem(UUID id, String orderNo, WinterOrderStatus status, String accountEmail, int amount,
                            int discount, WinterCohort cohort,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate accessStartsOn,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate accessEndsOn,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime createdAt,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime depositDeadlineAt,
                            String depositorName, String depositedAt, String depositedAmount,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime paidAt,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime refundRequestedAt,
                            String adminNote, String entryFrom, String utmSource, String utmMedium,
                            String utmCampaign, String product, UUID bookChildId, String bookChildName,
                            ShippingInfo shipping,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime shippingAgreedAt,
                            String refundReason, Book book) {}

    public record AdminPage(List<AdminItem> items, boolean hasNext) {}

    /** 관리자 사전신청 목록 한 줄. orderNo·orderStatus는 이어진 주문이 없으면 null이다. */
    public record AdminPreregItem(UUID id, String email, boolean member, String product, boolean purchaseMailOptIn,
                                  String entryFrom, String utmSource,
                                  @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime createdAt,
                                  @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime canceledAt,
                                  boolean confirmationSent, String orderNo, WinterOrderStatus orderStatus) {}

    /**
     * 취소하지 않은 신청 기준 숫자. canceled만 취소한 신청 수다. ordered는 살아 있는 주문이 있는 신청,
     * mailTargets는 1월 4일 안내 메일을 받기로 했고 아직 살아 있는 주문이 없는 신청이다.
     */
    public record AdminPreregSummary(int active, int canceled, int members, int guests, int mailOptIn, int ordered,
                                     int mailTargets) {}

    public record AdminPreregList(List<AdminPreregItem> items, AdminPreregSummary summary) {}

    /**
     * CONFIRM(입금 확인), CANCEL(주문 취소), REFUND(환불 끝), SET_START(1일 차 바꾸기), CHANGE_PRODUCT(상품 바꾸기).
     * expectedStatus가 지금 상태와 다르면 409다.
     * SET_START는 이용권이 열린 주문에서 startsOn을 꼭 보낸다. 끝나는 날은 서버가 시작일부터 한 달로 다시 맞춘다.
     * CHANGE_PRODUCT는 이용권이 열린 주문에서 product(BASIC|PREMIUM)를 꼭 보낸다. 금액은 그 상품 정가로 다시 맞추고,
     * 사전신청으로 이어진 주문이면 그 상품의 사전신청 할인을 다시 붙인다.
     */
    public enum AdminActionType { CONFIRM, CANCEL, REFUND, SET_START, CHANGE_PRODUCT }

    public record AdminAction(AdminActionType action, WinterOrderStatus expectedStatus, String note,
                              @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate startsOn, String product) {

        public AdminAction(AdminActionType action, WinterOrderStatus expectedStatus, String note, LocalDate startsOn) {
            this(action, expectedStatus, note, startsOn, null);
        }
    }

    /**
     * 관리자가 보호자 계정에 모험대 이용권을 바로 연다(결제 완료 주문을 만든다).
     * product는 BASIC 또는 PREMIUM, note는 사유(꼭 적는다). startsOn이 없으면 입금 확인과 같은 규칙으로 1일 차를 정한다.
     * expectedOrderId는 목록에서 본 그 계정의 가장 최근 주문 id다(주문이 없었으면 null). 그새 바뀌었으면 409다.
     */
    public record AdminGrant(String product, String note,
                             @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate startsOn, UUID expectedOrderId) {}

    /**
     * 모험대 이용권 탭의 보호자 한 줄. order는 그 계정의 가장 최근 주문(없으면 null), passOpen은 지금 이용권이 열려 있는지,
     * prereg는 사전신청한 계정인지(금액 미리보기용, 줄 때 서버가 다시 확인한다).
     */
    public record AdminPassItem(UUID userId, String name, String detail, boolean qaTestAccount, boolean prereg,
                                boolean passOpen, AdminItem order) {}

    /** products는 상품마다 정가와 사전신청 할인(discount)이다. amount는 사전신청 할인을 뺀 금액이다. */
    public record AdminPassPage(List<AdminPassItem> items, boolean hasNext, List<ProductPrice> products) {}
}
