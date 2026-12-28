package com.qstory.backend.winterorder;

import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.winterprereg.WinterPrereg;
import com.qstory.backend.winterprereg.WinterPreregRepository;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 화면 사전신청 목록. 주문 관리와 같은 관리자(QaAccessService.requireManager)만 본다.
 *
 * <p>신청마다 이어진 주문을 같이 보인다. 주문의 prereg_id가 이 신청이거나, 주문 계정 이메일이 신청 이메일과 같거나,
 * 주문 계정이 신청 계정과 같으면 이어진 것으로 본다. 여럿이면 살아 있는 주문(WinterOrderStatus.ACTIVE)을 먼저, 그다음 최근 것을 쓴다.
 * 사전신청 주문 패키지가 신청 패키지를 쓰는 방향이라 이 화면도 주문 패키지에 둔다.
 *
 * <p>목록은 한 번에 다 내려준다. 신청은 기간이 일주일이라 수천 건을 넘기 어렵고, 관리자 화면이 같은 목록으로 CSV를 만든다.
 */
@Service
public class WinterPreregAdminService {

    private final WinterPreregRepository preregs;
    private final WinterOrderRepository orders;
    private final QaAccessService access;

    public WinterPreregAdminService(WinterPreregRepository preregs, WinterOrderRepository orders, QaAccessService access) {
        this.preregs = preregs;
        this.orders = orders;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public WinterOrderDtos.AdminPreregList list(boolean includeCanceled) {
        access.requireManager();
        List<WinterPrereg> rows = preregs.findByEventCodeOrderByCreatedAtDesc(WinterPreregService.EVENT_CODE);
        List<WinterOrder> all = orders.findByEventCode(WinterPreregService.EVENT_CODE);
        List<WinterOrderDtos.AdminPreregItem> items = new ArrayList<>();
        int active = 0, canceled = 0, members = 0, optIn = 0, ordered = 0, mailTargets = 0;
        for (WinterPrereg p : rows) {
            boolean isCanceled = p.getCanceledAt() != null;
            WinterOrder order = orderOf(p, all);
            boolean hasLiveOrder = order != null && WinterOrderStatus.ACTIVE.contains(order.getStatus());
            if (isCanceled) {
                canceled++;
            } else {
                active++;
                if (p.getUserId() != null) members++;
                if (p.isPurchaseMailOptIn()) optIn++;
                if (hasLiveOrder) ordered++;
                if (p.isPurchaseMailOptIn() && !hasLiveOrder) mailTargets++;
            }
            if (isCanceled && !includeCanceled) continue;
            items.add(new WinterOrderDtos.AdminPreregItem(p.getId(), p.getEmail(), p.getUserId() != null, p.getProduct(),
                    p.isPurchaseMailOptIn(), p.getEntryFrom(), p.getUtmSource(), WinterOrderService.kst(p.getCreatedAt()),
                    WinterOrderService.kst(p.getCanceledAt()), p.getConfirmationSentAt() != null,
                    order == null ? null : order.getOrderNo(), order == null ? null : order.getStatus()));
        }
        return new WinterOrderDtos.AdminPreregList(items,
                new WinterOrderDtos.AdminPreregSummary(active, canceled, members, active - members, optIn, ordered, mailTargets));
    }

    /** 이 신청에 이어진 주문. 살아 있는 주문을 먼저, 그다음 최근 주문. 없으면 null. */
    static WinterOrder orderOf(WinterPrereg p, List<WinterOrder> all) {
        String email = p.getEmail() == null ? null : p.getEmail().toLowerCase(Locale.ROOT);
        return all.stream()
                .filter(o -> p.getId().equals(o.getPreregId())
                        || (email != null && o.getAccountEmail() != null && email.equals(o.getAccountEmail().toLowerCase(Locale.ROOT)))
                        || (p.getUserId() != null && Objects.equals(p.getUserId(), o.getUserId())))
                .min(Comparator.comparing((WinterOrder o) -> !WinterOrderStatus.ACTIVE.contains(o.getStatus()))
                        .thenComparing(WinterOrder::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .orElse(null);
    }
}
