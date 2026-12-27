package com.logmate.web;

import com.logmate.entry.DayCount;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The grid of small squares on the overview: one column per week, one square per day.
 * It ends with the whole current week, so tasks planned for tomorrow already show.
 *
 * today = the number of entries of today.
 * streak = how many days in a row have an entry. A day without one yet does not break it until it is over.
 */
record ActivityCalendar(List<Week> weeks, long total, long today, int streak) {

    static final int WEEKS = 26;

    /** month is only set for the week in which a new month starts. */
    record Week(String month, List<Day> days) {}

    /** level goes from 0 (nothing) to 4 (5 or more entries). It picks the colour in app.css. */
    record Day(LocalDate date, long count, int level) {}

    static LocalDate firstDay(LocalDate today) {
        return lastDay(today).minusWeeks(WEEKS).plusDays(1);
    }

    static LocalDate lastDay(LocalDate today) {
        return today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
    }

    static ActivityCalendar of(List<DayCount> counts, LocalDate today) {
        Map<LocalDate, Long> perDay = counts.stream().collect(Collectors.toMap(DayCount::date, DayCount::count));
        List<Week> weeks = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            LocalDate monday = firstDay(today).plusWeeks(i);
            List<Day> days = IntStream.range(0, 7).mapToObj(monday::plusDays)
                    .map(date -> day(date, perDay.getOrDefault(date, 0L))).toList();
            weeks.add(new Week(monthStartingIn(days), days));
        }
        long total = weeks.stream().flatMap(week -> week.days().stream()).mapToLong(Day::count).sum();
        return new ActivityCalendar(weeks, total, perDay.getOrDefault(today, 0L), streak(perDay.keySet(), today));
    }

    private static int streak(Set<LocalDate> days, LocalDate today) {
        LocalDate day = days.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (days.contains(day)) {
            streak++;
            day = day.minusDays(1);
        }
        return streak;
    }

    private static Day day(LocalDate date, long count) {
        int level = count >= 5 ? 4 : count >= 3 ? 3 : (int) count;
        return new Day(date, count, level);
    }

    private static String monthStartingIn(List<Day> days) {
        return days.stream().map(Day::date).filter(date -> date.getDayOfMonth() == 1).findFirst()
                .map(date -> date.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH)).orElse(null);
    }
}
