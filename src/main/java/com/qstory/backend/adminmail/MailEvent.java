package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 메일에 넣는 이벤트 안내(174-mail-event.sql). 예: Winter 1기(winter-2027-1).
 *
 * <p>이벤트는 기간(startsAt 이상 endsAt 미만)과 단계(phases)를 가진다. 단계는 시작 시각 순서이고, 끝 시각이 없으면 다음 단계 시작 전까지,
 * 마지막 단계면 이벤트가 끝날 때까지 이어진다. 블록(block)은 모든 단계가 같이 쓰는 안내 내용이고, 단계마다 안내 문구와 버튼만 다르다.
 *
 * <p>가입 안내 메일은 마케팅 수신 동의자에게만 진행 중인 이벤트 블록을 넣는다(광고). 진행 중은 켜져 있고, 기간 안이고, 지금 단계가 있는 것이다.
 * 여럿이면 시작이 가장 늦은 이벤트 하나만 쓴다. 블록 그리기는 EventBlockRenderer에 따로 두어 나중에 캠페인 메일도 같은 이벤트를 쓸 수 있다.
 */
public record MailEvent(UUID id, String code, String name, boolean enabled, Instant startsAt, Instant endsAt,
        Block block, List<Phase> phases, Instant createdAt, Instant updatedAt) {

    static final int MAX_PHASES = 10;
    static final int MAX_SCHEDULE = 7;
    static final String ICON_SNOW = "snow";

    /**
     * 모든 단계가 같이 쓰는 안내 블록. 본문 칸은 빈 줄로 문단을 나누고 **굵게**를 쓸 수 있다.
     * schedule은 요일·주차 같은 짧은 목록(예: 월 / 큐돌이와 새 그림책을 읽어요.), intro와 outro 사이에 들어간다.
     * icon은 제목 오른쪽 그림. "snow"(눈송이), 올린 사진 키(8자), 빈 값 중 하나.
     */
    public record Block(String eyebrow, String title, String intro, List<ScheduleItem> schedule, String outro, String icon) {
        public Block {
            eyebrow = nz(eyebrow);
            title = nz(title);
            intro = nz(intro);
            schedule = schedule == null ? List.of() : List.copyOf(schedule);
            outro = nz(outro);
            icon = nz(icon).trim();
        }
    }

    public record ScheduleItem(String label, String text) {
        public ScheduleItem {
            label = nz(label);
            text = nz(text);
        }
    }

    /** endsAt이 없으면 다음 단계 시작 전까지. 버튼은 글자와 주소를 둘 다 쓰거나 둘 다 비운다. 비우면 버튼 없이 나간다. */
    public record Phase(String name, Instant startsAt, Instant endsAt, String notice, String buttonLabel, String buttonUrl) {
        public Phase {
            name = nz(name);
            notice = nz(notice);
            buttonLabel = nz(buttonLabel);
            buttonUrl = nz(buttonUrl);
        }

        public boolean hasButton() {
            return !buttonLabel.isBlank() && !buttonUrl.isBlank();
        }
    }

    /** 메일 한 통에 넣을 이벤트와 단계. */
    public record Slot(MailEvent event, int phaseIndex) {
        public Phase phase() {
            return event.phases().get(phaseIndex);
        }
    }

    public MailEvent {
        phases = phases == null ? List.of() : List.copyOf(phases);
    }

    /** 단계 i가 끝나는 시각. 자기 끝 시각, 다음 단계 시작, 이벤트 끝 중 가장 이른 것. */
    public Instant phaseEndsAt(int i) {
        Instant end = endsAt;
        if (i + 1 < phases.size() && phases.get(i + 1).startsAt().isBefore(end)) end = phases.get(i + 1).startsAt();
        Instant own = phases.get(i).endsAt();
        return own != null && own.isBefore(end) ? own : end;
    }

    /** 지금 단계 번호. 기간 밖이거나 단계 사이 빈 시간이면 비어 있다. 켜짐 여부는 보지 않는다. */
    public Optional<Integer> phaseAt(Instant now) {
        if (now.isBefore(startsAt) || !now.isBefore(endsAt)) return Optional.empty();
        for (int i = phases.size() - 1; i >= 0; i--) {
            if (!now.isBefore(phases.get(i).startsAt())) {
                return now.isBefore(phaseEndsAt(i)) ? Optional.of(i) : Optional.empty();
            }
        }
        return Optional.empty();
    }

    /**
     * 지금 진행 중인 이벤트 하나와 그 단계. 켜져 있고 지금 단계가 있는 이벤트 가운데 시작이 가장 늦은 것.
     * 시작이 같으면 나중에 만든 것. 없으면 비어 있다.
     */
    public static Optional<Slot> active(List<MailEvent> events, Instant now) {
        return events.stream()
                .filter(MailEvent::enabled)
                .flatMap(e -> e.phaseAt(now).map(i -> new Slot(e, i)).stream())
                .max(Comparator.comparing((Slot s) -> s.event().startsAt())
                        .thenComparing(s -> s.event().createdAt() == null ? Instant.EPOCH : s.event().createdAt()));
    }

    /** 저장 전에 부른다. 문제가 있으면 400과 함께 어느 칸인지 알려 준다. */
    public void validate() {
        if (code == null || !code.matches("[a-z0-9][a-z0-9-]{1,59}")) {
            throw invalid("이벤트 코드는 영문 소문자, 숫자, -로 2~60자 써 주세요. 예: winter-2027-1");
        }
        WelcomeContent.line("이벤트 이름", nz(name), true);
        if (startsAt == null || endsAt == null) throw invalid("이벤트 시작과 끝 시각을 써 주세요.");
        if (!startsAt.isBefore(endsAt)) throw invalid("이벤트 끝 시각은 시작 시각보다 뒤여야 해요.");
        if (block == null) throw invalid("안내 블록 내용을 써 주세요.");
        WelcomeContent.line("머리 라벨", block.eyebrow(), false);
        WelcomeContent.body("블록 제목", block.title(), true);
        if (block.title().length() > WelcomeContent.MAX_LINE * 2) {
            throw invalid("블록 제목은 " + WelcomeContent.MAX_LINE * 2 + "자까지 쓸 수 있어요.");
        }
        WelcomeContent.body("블록 본문", block.intro(), false);
        WelcomeContent.body("블록 맺음 본문", block.outro(), false);
        if (block.schedule().size() > MAX_SCHEDULE) throw invalid("목록은 " + MAX_SCHEDULE + "줄까지 쓸 수 있어요.");
        for (ScheduleItem item : block.schedule()) {
            if (item.label().isBlank() || item.text().isBlank()) throw invalid("목록 줄마다 이름과 내용을 채워 주세요.");
            if (item.label().length() > 10) throw invalid("목록 이름은 10자까지 쓸 수 있어요.");
            WelcomeContent.line("목록 내용", item.text(), true);
        }
        if (!block.icon().isEmpty() && !ICON_SNOW.equals(block.icon()) && !block.icon().matches("[a-z0-9]{8}")) {
            throw invalid("그림은 눈송이(snow), 올린 사진, 없음 중에서 골라 주세요.");
        }
        if (phases.isEmpty()) throw invalid("단계를 하나 이상 넣어 주세요.");
        if (phases.size() > MAX_PHASES) throw invalid("단계는 " + MAX_PHASES + "개까지 넣을 수 있어요.");
        Instant prev = null;
        for (int i = 0; i < phases.size(); i++) {
            Phase p = phases.get(i);
            String n = (i + 1) + "단계 ";
            WelcomeContent.line(n + "이름", p.name(), true);
            if (p.startsAt() == null) throw invalid(n + "시작 시각을 써 주세요.");
            if (p.startsAt().isBefore(startsAt) || !p.startsAt().isBefore(endsAt)) {
                throw invalid(n + "시작 시각은 이벤트 기간 안이어야 해요.");
            }
            if (prev != null && !prev.isBefore(p.startsAt())) throw invalid("단계는 시작 시각 순서로 써 주세요(" + n + ").");
            if (p.endsAt() != null && !p.startsAt().isBefore(p.endsAt())) throw invalid(n + "끝 시각은 시작 시각보다 뒤여야 해요.");
            WelcomeContent.body(n + "안내 문구", p.notice(), false);
            if (p.buttonLabel().isBlank() != p.buttonUrl().isBlank()) {
                throw invalid(n + "버튼은 글자와 링크를 둘 다 쓰거나 둘 다 비워 주세요.");
            }
            if (p.hasButton()) {
                WelcomeContent.line(n + "버튼 글자", p.buttonLabel(), true);
                WelcomeContent.url(n + "버튼 링크", p.buttonUrl());
            }
            prev = p.startsAt();
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }
}
