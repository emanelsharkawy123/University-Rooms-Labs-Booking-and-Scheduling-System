package com.unical.model;

public enum DayOfWeek {
    SATURDAY,
    SUNDAY,
    MONDAY,
    TUESDAY,
    WEDNESDAY,
    THURSDAY;

    public String databaseValue() {
        switch (this) {
            case SATURDAY: return "Saturday";
            case SUNDAY: return "Sunday";
            case MONDAY: return "Monday";
            case TUESDAY: return "Tuesday";
            case WEDNESDAY: return "Wednesday";
            case THURSDAY: return "Thursday";
            default: throw new IllegalStateException("Unsupported day of week: " + this);
        }
    }

    public static DayOfWeek fromDatabase(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Day-of-week database value must not be null");
        }
        switch (value) {
            case "Saturday": return SATURDAY;
            case "Sunday": return SUNDAY;
            case "Monday": return MONDAY;
            case "Tuesday": return TUESDAY;
            case "Wednesday": return WEDNESDAY;
            case "Thursday": return THURSDAY;
            default: throw new IllegalArgumentException("Unknown day-of-week database value: " + value);
        }
    }
}
