package com.logmate.web;

import com.logmate.entry.DayCount;
import com.logmate.web.ActivityCalendar.Day;
import com.logmate.web.ActivityCalendar.Week;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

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

    @ParameterizedTest(name = "entries {0} days ago make a streak of {1}")
    @CsvSource({"'',0", "0,1", "1,1", "2,0", "'0,1,2',3", "'1,2,3',3", "'0,2,3',1", "'-1',0", "'-1,0,1',2"})
    void aStreakCountsDaysInARow(String daysAgo, int streak) {
        List<DayCount> counts = Arrays.stream(daysAgo.split(",")).filter(text -> !text.isEmpty())
                .map(text -> new DayCount(SUNDAY.minusDays(Long.parseLong(text)), 2)).toList();
        assertThat(ActivityCalendar.of(counts, SUNDAY).streak()).isEqualTo(streak);
    }

    @Test
    void aStreakCanBeLongerThanTheGrid() {
        List<DayCount> counts = IntStream.range(0, 300).mapToObj(i -> new DayCount(SUNDAY.minusDays(i), 1)).toList();
        ActivityCalendar calendar = ActivityCalendar.of(counts, SUNDAY);
        assertThat(calendar.streak()).isEqualTo(300);
        assertThat(calendar.today()).isEqualTo(1);
        assertThat(calendar.total()).isEqualTo(26 * 7);   // only what the grid shows
    }

    @Test
    void namesTheWeekInWhichAMonthStarts() {
        assertThat(ActivityCalendar.of(List.of(), SUNDAY).weeks().stream().map(Week::month).filter(Objects::nonNull))
                .containsExactly("Jul", "Aug", "Sep", "Oct", "Nov", "Dec");
    }
}
