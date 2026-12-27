package com.logmate.entry;

/** What kind of thing an entry is. Generic on purpose, so it fits any profession. */
public enum EntryType {
    PROJECT,      // something you built or worked on
    ACHIEVEMENT,  // award, certificate, promotion, hackathon win
    LEARNING,     // daily learning log: "learned binary search today"
    TASK,         // a todo item
    DIARY         // a personal note about the day: how it went, how it felt
}
