package com.qstory.backend.winterorder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.qstory.backend.adminmail.SystemMailTemplates;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class WinterOrderMailerTest {

    private final WinterOrderMailer mailer = new WinterOrderMailer(mock(EmailVerificationMailer.class),
            mock(SystemMailTemplates.class), Runnable::run, "https://demo.qstory.ai.kr/");

    private static WinterOrder order(String product, int discount, int amount) {
        WinterOrder o = new WinterOrder();
        o.setOrderNo("W0042");
        o.setProduct(product);
        o.setDiscount(discount);
        o.setAmount(amount);
        o.setAccountEmail("p@a.co");
        o.setAccessStartsOn(LocalDate.of(2027, 1, 4));
        o.setAccessEndsOn(LocalDate.of(2027, 2, 3));
        return o;
    }

    @Test
    void paidValuesComeFromTheOrder() {
        assertThat(mailer.paidValues(order("BASIC", 5_000, 19_900)))
                .containsEntry("주문번호", "W0042").containsEntry("상품", "기본형").containsEntry("계정", "p@a.co")
                .containsEntry("기간", "2027. 1. 4 – 2. 3").containsEntry("할인", "−5,000원").containsEntry("금액", "19,900원")
                .containsEntry("구성", "실물책은 포함되지 않아요.").containsEntry("실물책", "")
                .containsEntry("월일", "1월 4일").containsEntry("수일", "1월 6일").containsEntry("금일", "1월 8일").containsEntry("토일", "1월 9일")
                .containsEntry("링크", "https://demo.qstory.ai.kr/winter?step=buy");
        WinterOrder premium = order("PREMIUM", 0, 59_900);
        assertThat(mailer.paidValues(premium))
                .containsEntry("상품", "프리미엄").containsEntry("할인", "").containsEntry("금액", "59,900원").containsEntry("실물책", "1권");
        premium.setShipName("김보호");
        assertThat(mailer.paidValues(premium)).containsEntry("실물책", "김보호 · 1권");
        premium.setBookChildName(" 지우 ");
        assertThat(mailer.paidValues(premium)).containsEntry("실물책", "지우 · 1권");
    }
}
