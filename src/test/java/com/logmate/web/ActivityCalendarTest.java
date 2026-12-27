package com.logmate.web;

import com.logmate.entry.DayCount;
import com.logmate.web.ActivityCalendar.Day;
import com.logmate.web.ActivityCalendar.Week;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityCalendarTest {

    private static final LocalDate SUNDAY = LocalDate.of(2026, 12, 27);

    @ParameterizedTest(name = "on {0} the grid is {1} to {2}")
    @CsvSource({"2026-12-27,2026-06-29,2026-12-27", "2026-12-28,2026-07-06,2027-01-03"})
    void has26FullWeeksUntilTheEndOfThisWeek(LocalDate today, LocalDate first, LocalDate last) {
        List<Day> days = ActivityCalendar.of(List.of(), today).weeks().stream().flatMap(w -> w.days().stream()).toList();
        assertThat(days).hasSize(26 * 7);
        assertThat(days.getFirst().date()).isEqualTo(first).isEqualTo(ActivityCalendar.firstDay(today));
        assertThat(days.getLast().date()).isEqualTo(last).isEqualTo(ActivityCalendar.lastDay(today));
    }

    @ParameterizedTest(name = "{0} entries are level {1}")
    @CsvSource({"1,1", "2,2", "3,3", "4,3", "5,4", "5000,4"})
    void moreEntriesMakeABrighterSquare(long count, int level) {
        ActivityCalendar calendar = ActivityCalendar.of(List.of(new DayCount(SUNDAY, count)), SUNDAY);
        assertThat(calendar.total()).isEqualTo(count);
        assertThat(calendar.weeks().getLast().days().getLast()).isEqualTo(new Day(SUNDAY, count, level));
        assertThat(calendar.weeks().getFirst().days().getFirst().level()).isZero();
    }

    @Test
    void namesTheWeekInWhichAMonthStarts() {
        assertThat(ActivityCalendar.of(List.of(), SUNDAY).weeks().stream().map(Week::month).filter(Objects::nonNull))
                .containsExactly("Jul", "Aug", "Sep", "Oct", "Nov", "Dec");
    }
}
