package com.viescloud.hearth.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One thing to draw on a calendar: a single event, or one occurrence of a repeating event.
 * All-day occurrences carry dates (the end date is the day after the last day); timed ones carry instants.
 */
@Schema(requiredProperties = { "id", "calendarId", "calendarIds", "allDay", "recurring", "tentative", "canWrite" })
public record Occurrence(
		@Schema(description = "Identifies this occurrence at the provider; use it to edit or delete just this one") String id,
		@Schema(description = "The calendar edits are sent to") UUID calendarId,
		@Schema(description = "Every selected calendar that holds this same event") List<UUID> calendarIds,
		@Schema(description = "For an occurrence of a repeating event, the event that holds the rules") String seriesId,
		String summary, String description, String location, boolean allDay, LocalDate startDate, LocalDate endDate,
		Instant startAt, Instant endAt,
		@Schema(description = "The zone a timed event was entered in") String timeZone, boolean recurring,
		boolean tentative,
		@Schema(description = "Version marker to send back with an edit, so a conflicting change is noticed") String etag,
		@Schema(description = "Whether the viewer may change it") boolean canWrite, String htmlLink,
		@JsonIgnore @Schema(hidden = true) String icalUid) {

	Occurrence in(UUID calendar, List<UUID> calendars, boolean writable) {
		return new Occurrence(this.id, calendar, calendars, this.seriesId, this.summary, this.description,
				this.location, this.allDay, this.startDate, this.endDate, this.startAt, this.endAt, this.timeZone,
				this.recurring, this.tentative, this.etag, writable, this.htmlLink, this.icalUid);
	}

	/** Orders by when things begin; all-day entries lead their day. */
	Instant sortKey() {
		return this.allDay ? this.startDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().minusSeconds(1)
				: this.startAt;
	}

}
