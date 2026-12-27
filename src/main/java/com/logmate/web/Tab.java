package com.logmate.web;

import com.logmate.entry.EntryType;

import java.util.Locale;

/** The tabs of the dashboard, in the order they appear. Each one lists a single type of entry. */
enum Tab {

    TASKS(EntryType.TASK, "Tasks", "Task", "Revise binary search",
            "add a task to LogMate: revise binary search"),
    ACHIEVEMENTS(EntryType.ACHIEVEMENT, "Achievements", "Achievement", "Won the college hackathon",
            "add to LogMate: I won the college hackathon"),
    PROJECTS(EntryType.PROJECT, "Projects", "Project", "My weather app",
            "add my weather app to LogMate as a project"),
    LEARNINGS(EntryType.LEARNING, "Learnings", "Learning", "How a database index works",
            "note in LogMate that I learned how indexes work"),
    DIARY(EntryType.DIARY, "Diary", "Diary note", "A good day",
            "write in my LogMate diary: today was a good day");

    private final EntryType type;
    private final String label;
    private final String one;
    private final String sample;
    private final String example;

    Tab(EntryType type, String label, String one, String sample, String example) {
        this.type = type;
        this.label = label;
        this.one = one;
        this.sample = sample;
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

    /** The name for a single entry. */
    public String getOne() { return one; }

    /** A grey example in the title field. */
    public String getSample() { return sample; }

    /** The name of its picture in icons.svg, and of its colour in app.css. */
    public String getIcon() { return type.name().toLowerCase(Locale.ROOT); }

    /** What a person can say to Claude to fill an empty tab. */
    public String getExample() { return example; }
}
