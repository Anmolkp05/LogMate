package com.logmate.entry;

/** How many entries one person has of one type. The status splits the tasks, and is null for other types. */
public record TypeCount(EntryType type, TaskStatus status, long count) {}
