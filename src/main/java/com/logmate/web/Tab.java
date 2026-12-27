package com.logmate.web;

import com.logmate.entry.EntryType;

import java.util.Locale;

/** The tabs of the dashboard, in the order they appear. Each one lists a single type of entry. */
enum Tab {

    TASKS(EntryType.TASK, "Tasks", "add a task to LogMate: revise binary search"),
    ACHIEVEMENTS(EntryType.ACHIEVEMENT, "Achievements", "add to LogMate: I won the college hackathon"),
    PROJECTS(EntryType.PROJECT, "Projects", "add my weather app to LogMate as a project"),
    LEARNINGS(EntryType.LEARNING, "Learnings", "note in LogMate that I learned how indexes work"),
    DIARY(EntryType.DIARY, "Diary", "write in my LogMate diary: today was a good day");

    private final EntryType type;
    private final String label;
    private final String example;

    Tab(EntryType type, String label, String example) {
        this.type = type;
        this.label = label;
        this.example = example;
    }

    static Tab of(EntryType type) {
        for (Tab tab : values()) {
            if (tab.type == type) {
                return tab;
            }
        }
        throw new IllegalStateException("No tab for " + type);
    }

    public EntryType getType() { return type; }
    public String getLabel() { return label; }

    /** The name of its picture in icons.svg, and of its colour in app.css. */
    public String getIcon() { return type.name().toLowerCase(Locale.ROOT); }

    /** What a person can say to Claude to fill an empty tab. */
    public String getExample() { return example; }
}
