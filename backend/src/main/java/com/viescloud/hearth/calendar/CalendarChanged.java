package com.viescloud.hearth.calendar;

import java.util.UUID;

/** Published when Hearth's copy of a calendar's events has changed, whatever the cause. */
public record CalendarChanged(UUID calendarId) {
}
