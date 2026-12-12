package com.viescloud.hearth.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import com.viescloud.hearth.calendar.CalendarEditing.EventContent;
import com.viescloud.hearth.calendar.CalendarEditing.Repeat;

/** An event as a person entered it, for creating or changing one. */
@Schema(requiredProperties = "allDay")
public record EventInput(String summary, String description, String location,
		@NotNull(message = "Say whether the event lasts all day.") Boolean allDay,
		@Schema(description = "All-day events: the first day") LocalDate startDate,
		@Schema(description = "All-day events: the day after the last day") LocalDate endDate,
		@Schema(description = "Timed events: local date and time, such as 2026-12-14T09:30") LocalDateTime start,
		LocalDateTime end,
		@Schema(description = "Timed events: the zone the times are meant in, such as Europe/Paris") String timeZone,
		@Schema(description = "New events only: how the event repeats; absent means not at all") Repeat repeat,
		@Schema(description = "Changes only: the version the person was looking at") String etag) {

	public EventContent content() {
		return new EventContent(this.summary, this.description, this.location, this.allDay, this.startDate,
				this.endDate, this.start, this.end, this.timeZone);
	}

}
