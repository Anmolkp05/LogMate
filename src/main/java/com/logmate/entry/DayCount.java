package com.logmate.entry;

import java.time.LocalDate;

/** How many entries one person has on one date. */
public record DayCount(LocalDate date, long count) {}
