package com.qstory.backend.winterorder;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * 그림책 모험대 가정별 일정. 이용권을 연 날(입금 확인일)이 그 가정의 1일 차다.
 *
 * <ul>
 *   <li>그날부터 한 달 동안 쓴다. 1월 4일에 열면 2월 3일까지다. 활동은 4주(28일) 안에 다 열리고 남은 날은 다시 보기용이다.</li>
 *   <li>주마다 1일 차에 그림책, 3일 차에 대화, 5일 차에 창작, 6일 차에 리포트·모험록이 열린다. 6·7일 차 이틀 동안 리포트를 보고 전달한다.</li>
 *   <li>한 번 열린 활동은 이용 기간 안에서 계속 열려 있다. 늦게 들어와도 지난 활동을 할 수 있다.</li>
 *   <li>형제자매는 보호자 계정 하나의 일정을 같이 쓴다. 진행 기록은 원래대로 아이마다 따로 쌓인다.</li>
 * </ul>
 */
public final class WinterAdventure {

    public static final int WEEKS = 4;
    public static final int DAYS = WEEKS * 7;

    private WinterAdventure() {}

    /** 한 주 안의 활동. day는 그 주의 몇째 날에 열리는지다. */
    public enum Step {
        READ(1, "그림책"),
        TALK(3, "대화"),
        CREATE(5, "창작"),
        REVIEW(6, "리포트·모험록");

        public final int day;
        public final String label;

        Step(int day, String label) {
            this.day = day;
            this.label = label;
        }
    }

    /** week주차 step이 열리는 날. week는 1부터다. */
    public static LocalDate opensOn(LocalDate firstDay, int week, Step step) {
        return firstDay.plusDays(7L * (week - 1) + step.day - 1);
    }

    /** 이용 마지막 날. 시작한 날부터 한 달이다. 1월 4일에 열면 2월 3일, 1월 31일에 열면 2월 27일이다. */
    public static LocalDate lastDay(LocalDate firstDay) {
        return firstDay.plusMonths(1).minusDays(1);
    }

    /** 오늘이 몇 일 차인지. 시작 전이면 0 이하, 끝난 뒤면 이용 일수보다 크다. */
    public static long dayNumber(LocalDate firstDay, LocalDate today) {
        return ChronoUnit.DAYS.between(firstDay, today) + 1;
    }

    /**
     * 입금을 확인한 날로 1일 차를 정한다. 프로그램 시작일(earliest) 전에 확인하면 시작일이 1일 차다.
     * 예를 들어 1월 10일에 확인하면 1월 10일, 1월 2일에 확인하면 1월 4일이다.
     */
    public static LocalDate firstDay(LocalDate confirmedOn, LocalDate earliest) {
        return confirmedOn.isBefore(earliest) ? earliest : confirmedOn;
    }
}
