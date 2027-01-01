package com.qstory.backend.mailoptout;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.parent.notification.service.NotificationSettingsService;
import com.qstory.backend.winterprereg.WinterPreregService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 메일 맨 아래 수신 거부 링크를 처리한다(2027-01-01). 로그인하지 않아도 된다. 열쇠 용도에 따라 끄는 것이 다르다.
 *
 * <ul>
 *   <li>PREREG_MAIL - 겨울방학 사전 신청의 구매 안내 메일만 끈다. 신청과 할인 자격은 그대로다.</li>
 *   <li>MARKETING - 그 계정의 마케팅 수신(새 동화·이벤트 소식)을 끈다.</li>
 * </ul>
 * 비회원 조회 열쇠(GUEST_PREREG)는 받지 않는다. 같은 링크를 여러 번 눌러도 결과가 같다.
 */
@Service
public class MailOptOutService {

    private static final Logger log = LoggerFactory.getLogger(MailOptOutService.class);

    /** kind: winter-prereg 또는 marketing. done=false면 이미 취소한 신청이나 탈퇴한 계정이라 더 보낼 메일이 없다는 뜻. */
    public record Result(String kind, boolean done) {}

    public record Request(String token) {}

    private final MailOptOut optOut;
    private final WinterPreregService prereg;
    private final NotificationSettingsService settings;

    public MailOptOutService(MailOptOut optOut, WinterPreregService prereg, NotificationSettingsService settings) {
        this.optOut = optOut;
        this.prereg = prereg;
        this.settings = settings;
    }

    public Result unsubscribe(Request request) {
        MailOptOut.Claim claim = optOut.read(request == null ? null : request.token())
                .filter(c -> c.purpose() != MailOptOut.Purpose.GUEST_PREREG)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.VALIDATION_FAILED,
                        "수신 거부 링크가 올바르지 않거나 기간이 지났어요. qstoryai@gmail.com으로 알려 주시면 바로 처리해 드릴게요."));
        Result result = switch (claim.purpose()) {
            case PREREG_MAIL -> new Result("winter-prereg", prereg.turnOffMailFromLink(claim.id()));
            case MARKETING -> new Result("marketing", settings.turnOffMarketingFromLink(claim.id()));
            case GUEST_PREREG -> throw new IllegalStateException();
        };
        log.info("mail-optout.done kind={} done={}", result.kind(), result.done());
        return result;
    }
}
