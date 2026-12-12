package com.viescloud.hearth.calendar;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.viescloud.hearth.calendar.CalendarProvider.Access;
import com.viescloud.hearth.calendar.CalendarProvider.EventTime;
import com.viescloud.hearth.calendar.CalendarProvider.ProviderCalendar;
import com.viescloud.hearth.calendar.CalendarProvider.ProviderEvent;
import com.viescloud.hearth.calendar.CalendarProvider.Status;
import com.viescloud.hearth.connection.Shares;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Hearth's copy of calendars and events. */
@Repository
class CalendarStore {

	private final JdbcTemplate jdbc;

	private final Shares shares;

	private final ApplicationEventPublisher events;

	CalendarStore(JdbcTemplate jdbc, Shares shares, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.shares = shares;
		this.events = events;
	}

	record StoredCalendar(UUID id, UUID connectionId, String providerCalendarId, String name, String colour,
			String timeZone, Access access, boolean primary, String syncToken, Instant lastSyncedAt, int eventCount) {
	}

	private static final String SELECT = """
			select c.*, (select count(*) from event e where e.calendar_id = c.id and e.status <> 'CANCELLED') as events
			from calendar c
			""";

	List<StoredCalendar> calendarsOf(UUID connectionId) {
		return this.jdbc.query(SELECT + " where c.connection_id = ? order by c.is_primary desc, lower(c.name)",
				CalendarStore::map, connectionId);
	}

	Optional<StoredCalendar> find(UUID calendarId) {
		return this.jdbc.query(SELECT + " where c.id = ?", CalendarStore::map, calendarId).stream().findFirst();
	}

	private static StoredCalendar map(ResultSet row, int index) throws SQLException {
		Timestamp synced = row.getTimestamp("last_synced_at");
		return new StoredCalendar(row.getObject("id", UUID.class), row.getObject("connection_id", UUID.class),
				row.getString("provider_calendar_id"), row.getString("name"), row.getString("colour"),
				row.getString("time_zone"), Access.valueOf(row.getString("access")), row.getBoolean("is_primary"),
				row.getString("sync_token"), (synced != null) ? synced.toInstant() : null, row.getInt("events"));
	}

	/** One stored event row: a single event, the rules of a repeating one, or an exception to one. */
	record StoredEvent(String providerEventId, String etag, String icalUid, Status status, String summary,
			String description, String location, boolean allDay, LocalDate startDate, LocalDate endDate,
			Instant startAt, Instant endAt, String startTimeZone, String recurrence, String recurringEventId,
			LocalDate originalStartDate, Instant originalStartAt, String htmlLink) {

		boolean repeats() {
			return this.recurrence != null;
		}

		boolean exception() {
			return this.recurringEventId != null;
		}

	}

	private static final String EVENT_COLUMNS = """
			provider_event_id, etag, ical_uid, status, summary, description, location, all_day, start_date, end_date,
			start_at, end_at, start_time_zone, recurrence, recurring_event_id, original_start_date, original_start_at,
			html_link
			""";

	/**
	 * Every row that can contribute an occurrence to the range: events overlapping it, all repeating
	 * events, and exceptions whose replaced occurrence may fall in it.
	 */
	List<StoredEvent> eventsTouching(UUID calendarId, Instant from, Instant to) {
		Date fromDate = Date.valueOf(from.atZone(ZoneOffset.UTC).toLocalDate().minusDays(1));
		Date toDate = Date.valueOf(to.atZone(ZoneOffset.UTC).toLocalDate().plusDays(2));
		Timestamp fromAt = Timestamp.from(from);
		Timestamp toAt = Timestamp.from(to);
		// Exceptions are matched to their series by the start they replace, which may lie a little before the range.
		Timestamp exceptionsFrom = Timestamp.from(from.minus(Duration.ofDays(35)));
		Date exceptionDatesFrom = Date.valueOf(fromDate.toLocalDate().minusDays(35));
		return this.jdbc.query("select " + EVENT_COLUMNS + """
				from event where calendar_id = ? and (
				    recurrence is not null
				    or (start_at < ? and end_at > ?)
				    or (start_date < ? and end_date > ?)
				    or (original_start_at >= ? and original_start_at < ?)
				    or (original_start_date >= ? and original_start_date < ?)
				)
				""", CalendarStore::mapEvent, calendarId, toAt, fromAt, toDate, fromDate, exceptionsFrom, toAt,
				exceptionDatesFrom, toDate);
	}

	Optional<StoredEvent> findEvent(UUID calendarId, String providerEventId) {
		return this.jdbc
			.query("select " + EVENT_COLUMNS + " from event where calendar_id = ? and provider_event_id = ?",
					CalendarStore::mapEvent, calendarId, providerEventId)
			.stream()
			.findFirst();
	}

	private static StoredEvent mapEvent(ResultSet row, int index) throws SQLException {
		return new StoredEvent(row.getString("provider_event_id"), row.getString("etag"), row.getString("ical_uid"),
				Status.valueOf(row.getString("status")), row.getString("summary"), row.getString("description"),
				row.getString("location"), row.getBoolean("all_day"), localDate(row, "start_date"),
				localDate(row, "end_date"), instant(row, "start_at"), instant(row, "end_at"),
				row.getString("start_time_zone"), row.getString("recurrence"), row.getString("recurring_event_id"),
				localDate(row, "original_start_date"), instant(row, "original_start_at"), row.getString("html_link"));
	}

	private static LocalDate localDate(ResultSet row, String column) throws SQLException {
		Date date = row.getDate(column);
		return (date != null) ? date.toLocalDate() : null;
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		Timestamp timestamp = row.getTimestamp(column);
		return (timestamp != null) ? timestamp.toInstant() : null;
	}

	/** Stores one event as the provider returned it after a change made through Hearth. */
	@Transactional
	void store(UUID calendarId, ProviderEvent event) {
		upsert(calendarId, event);
		this.events.publishEvent(new CalendarChanged(calendarId));
	}

	/** Makes the stored calendars of a connection match the provider's list; copies of vanished ones go. */
	@Transactional
	void replaceCalendarList(UUID connectionId, List<ProviderCalendar> calendars) {
		List<String> keep = calendars.stream().map(ProviderCalendar::id).toList();
		for (StoredCalendar stored : calendarsOf(connectionId)) {
			if (!keep.contains(stored.providerCalendarId())) {
				deleteCalendar(stored.id());
			}
		}
		for (ProviderCalendar calendar : calendars) {
			this.jdbc.update("""
					insert into calendar (id, connection_id, provider_calendar_id, name, colour, time_zone, access, is_primary)
					values (?, ?, ?, ?, ?, ?, ?, ?)
					on conflict (connection_id, provider_calendar_id) do update set
					    name = excluded.name, colour = excluded.colour, time_zone = excluded.time_zone,
					    access = excluded.access, is_primary = excluded.is_primary
					""", UUID.randomUUID(), connectionId, calendar.id(), calendar.name(), calendar.colour(),
					calendar.timeZone(), calendar.access().name(), calendar.primary());
		}
	}

	/** Removes a calendar's copy and, since there is nothing left to share, its shares. */
	@Transactional
	void deleteCalendar(UUID calendarId) {
		this.shares.removeAllOf(calendarId);
		this.jdbc.update("delete from calendar where id = ?", calendarId);
	}

	/**
	 * Applies one complete listing from the provider in a single step, so readers never see half of it.
	 * @param fromScratch the listing is everything the calendar holds, so whatever is not in it is gone
	 */
	@Transactional
	void apply(UUID calendarId, List<ProviderEvent> events, boolean fromScratch, String nextSyncToken) {
		if (fromScratch) {
			this.jdbc.update("delete from event where calendar_id = ?", calendarId);
		}
		for (ProviderEvent event : events) {
			// A cancelled occurrence of a repeating event is kept: it marks a date the rules must skip.
			// Any other cancelled event has simply been deleted.
			if (event.status() == Status.CANCELLED && event.recurringEventId() == null) {
				this.jdbc.update("delete from event where calendar_id = ? and provider_event_id = ?", calendarId,
						event.id());
				// Its exceptions cannot outlive it.
				this.jdbc.update("delete from event where calendar_id = ? and recurring_event_id = ?", calendarId,
						event.id());
				continue;
			}
			upsert(calendarId, event);
		}
		this.jdbc.update("update calendar set sync_token = ?, last_synced_at = now() where id = ?", nextSyncToken,
				calendarId);
		if (fromScratch || !events.isEmpty()) {
			this.events.publishEvent(new CalendarChanged(calendarId));
		}
	}

	private void upsert(UUID calendarId, ProviderEvent event) {
		EventTime start = event.start();
		EventTime end = event.end();
		EventTime original = event.originalStart();
		boolean allDay = (start != null) ? start.allDay() : (original != null && original.allDay());
		this.jdbc.update("""
				insert into event (id, calendar_id, provider_event_id, etag, ical_uid, status, summary, description,
				    location, all_day, start_date, end_date, start_at, end_at, start_time_zone, end_time_zone,
				    recurrence, recurring_event_id, original_start_date, original_start_at, html_link,
				    provider_updated_at, raw)
				values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
				on conflict (calendar_id, provider_event_id) do update set
				    etag = excluded.etag, ical_uid = excluded.ical_uid, status = excluded.status,
				    summary = excluded.summary, description = excluded.description, location = excluded.location,
				    all_day = excluded.all_day, start_date = excluded.start_date, end_date = excluded.end_date,
				    start_at = excluded.start_at, end_at = excluded.end_at,
				    start_time_zone = excluded.start_time_zone, end_time_zone = excluded.end_time_zone,
				    recurrence = excluded.recurrence, recurring_event_id = excluded.recurring_event_id,
				    original_start_date = excluded.original_start_date, original_start_at = excluded.original_start_at,
				    html_link = excluded.html_link, provider_updated_at = excluded.provider_updated_at, raw = excluded.raw
				""", UUID.randomUUID(), calendarId, event.id(), event.etag(), event.icalUid(), event.status().name(),
				event.summary(), event.description(), event.location(), allDay, date(start), date(end), instant(start),
				instant(end), zone(start), zone(end), event.recurrence(), event.recurringEventId(), date(original),
				instant(original), event.htmlLink(), (event.updated() != null) ? Timestamp.from(event.updated()) : null,
				event.raw());
	}

	private static Date date(EventTime time) {
		return (time != null && time.date() != null) ? Date.valueOf(time.date()) : null;
	}

	private static Timestamp instant(EventTime time) {
		return (time != null && time.instant() != null) ? Timestamp.from(time.instant()) : null;
	}

	private static String zone(EventTime time) {
		return (time != null) ? time.timeZone() : null;
	}

}
