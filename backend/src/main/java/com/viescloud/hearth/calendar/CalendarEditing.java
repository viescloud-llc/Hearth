package com.viescloud.hearth.calendar;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.Function;

import com.viescloud.hearth.calendar.CalendarAccess.Level;
import com.viescloud.hearth.calendar.CalendarProvider.AccessRejectedException;
import com.viescloud.hearth.calendar.CalendarProvider.EventChangedException;
import com.viescloud.hearth.calendar.CalendarProvider.EventDraft;
import com.viescloud.hearth.calendar.CalendarProvider.EventGoneException;
import com.viescloud.hearth.calendar.CalendarProvider.EventTime;
import com.viescloud.hearth.calendar.CalendarProvider.ProviderEvent;
import com.viescloud.hearth.calendar.CalendarProvider.Status;
import com.viescloud.hearth.calendar.CalendarProvider.WriteRefusedException;
import com.viescloud.hearth.calendar.CalendarStore.StoredCalendar;
import com.viescloud.hearth.calendar.CalendarStore.StoredEvent;
import com.viescloud.hearth.connection.Connection;
import com.viescloud.hearth.connection.Connections;
import com.viescloud.hearth.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Changes to events. Every change goes to the provider first, with the credentials of whoever owns
 * the connection; Hearth's copy is updated only from what the provider confirms.
 */
@Service
public class CalendarEditing {

	/** Which occurrences of a repeating event a change applies to. */
	public enum Scope {

		THIS, ALL

	}

	public enum Repeat {

		NONE(null), DAILY("RRULE:FREQ=DAILY"), WEEKLY("RRULE:FREQ=WEEKLY"), MONTHLY("RRULE:FREQ=MONTHLY"),
		YEARLY("RRULE:FREQ=YEARLY");

		private final String rule;

		Repeat(String rule) {
			this.rule = rule;
		}

	}

	/**
	 * What a person entered. All-day events give dates, the end being the day after the last day;
	 * timed events give local date-times and the zone they are meant in.
	 */
	public record EventContent(String summary, String description, String location, boolean allDay,
			LocalDate startDate, LocalDate endDate, LocalDateTime start, LocalDateTime end, String timeZone) {
	}

	/**
	 * Who is making a change. A signed-in user edits as themselves; on a kiosk nobody is signed in, and
	 * the change is made by the profile identified there, on that device.
	 */
	public record Editor(UUID userId, UUID profileId, UUID deviceId, UUID householdId) {

		public static Editor user(UUID userId) {
			return new Editor(userId, null, null, null);
		}

	}

	/** Published after every change made through Hearth, for the audit log. */
	public record EventEdited(UUID userId, UUID profileId, UUID deviceId, UUID householdId, UUID calendarId,
			String providerEventId, String action, String summary) {

		EventEdited(Editor editor, UUID calendarId, String providerEventId, String action, String summary) {
			this(editor.userId(), editor.profileId(), editor.deviceId(), editor.householdId(), calendarId,
					providerEventId, action, summary);
		}

	}

	private final CalendarStore store;

	private final CalendarAccess access;

	private final CalendarSync sync;

	private final Connections connections;

	private final ApplicationEventPublisher events;

	CalendarEditing(CalendarStore store, CalendarAccess access, CalendarSync sync, Connections connections,
			ApplicationEventPublisher events) {
		this.store = store;
		this.access = access;
		this.sync = sync;
		this.connections = connections;
		this.events = events;
	}

	/** Creates an event in the given calendar and returns its ID at the provider. */
	public String create(UUID userId, UUID calendarId, EventContent content, Repeat repeat) {
		return create(Editor.user(userId), this.access.levelFor(userId, calendarId), calendarId, content, repeat);
	}

	/**
	 * The same for an editor whose access the caller has established, such as a kiosk.
	 * @param level what that editor may do with the calendar
	 */
	public String create(Editor editor, Level level, UUID calendarId, EventContent content, Repeat repeat) {
		StoredCalendar calendar = writable(level, calendarId);
		validate(content);
		String rule = (repeat != null) ? repeat.rule : null;
		EventDraft draft = new EventDraft(content.summary(), content.description(), content.location(),
				start(content), end(content), rule);
		ProviderEvent created = call(calendar,
				(provider, token) -> provider.insertEvent(token, calendar.providerCalendarId(), draft));
		this.store.store(calendarId, created);
		this.sync.refreshCalendar(calendarId);
		this.events.publishEvent(new EventEdited(editor, calendarId, created.id(), "CREATED", created.summary()));
		return created.id();
	}

	/**
	 * Changes an event.
	 * @param eventId the event, or one occurrence of a repeating event
	 * @param scope for an occurrence: just that one, or the whole repeating event
	 * @param etag the version the person was looking at
	 */
	public void update(UUID userId, UUID calendarId, String eventId, Scope scope, String etag, EventContent content) {
		update(Editor.user(userId), this.access.levelFor(userId, calendarId), calendarId, eventId, scope, etag, content);
	}

	public void update(Editor editor, Level level, UUID calendarId, String eventId, Scope scope, String etag,
			EventContent content) {
		StoredCalendar calendar = writable(level, calendarId);
		validate(content);
		Target target = target(calendar, eventId, scope, etag);
		EventDraft draft;
		if (target.wholeSeries()) {
			draft = seriesDraft(calendar, target, content);
		}
		else {
			draft = new EventDraft(content.summary(), content.description(), content.location(), start(content),
					end(content), null);
		}
		ProviderEvent updated = change(calendar,
				(provider, token) -> provider.patchEvent(token, calendar.providerCalendarId(), target.providerEventId(),
						draft, target.expectedEtag()));
		this.store.store(calendarId, updated);
		this.sync.refreshCalendar(calendarId);
		this.events.publishEvent(new EventEdited(editor, calendarId, target.providerEventId(),
				target.wholeSeries() ? "UPDATED_ALL" : "UPDATED", content.summary()));
	}

	public void delete(UUID userId, UUID calendarId, String eventId, Scope scope, String etag) {
		delete(Editor.user(userId), this.access.levelFor(userId, calendarId), calendarId, eventId, scope, etag);
	}

	public void delete(Editor editor, Level level, UUID calendarId, String eventId, Scope scope, String etag) {
		StoredCalendar calendar = writable(level, calendarId);
		Target target = target(calendar, eventId, scope, etag);
		change(calendar, (provider, token) -> {
			provider.deleteEvent(token, calendar.providerCalendarId(), target.providerEventId(), target.expectedEtag());
			return null;
		});
		this.sync.refreshCalendar(calendarId);
		this.events.publishEvent(new EventEdited(editor, calendarId, target.providerEventId(),
				target.wholeSeries() ? "DELETED_ALL" : "DELETED", target.summary()));
	}

	// ---- Working out what is being changed

	/**
	 * @param providerEventId what to address at the provider
	 * @param expectedEtag the version to insist on there, when the target is a stored event
	 * @param shown the stored event the person was looking at: the event, its exception, or the rules
	 * @param shownStart when the occurrence they were looking at starts
	 * @param series the repeating event, when the whole of it is being changed
	 */
	private record Target(String providerEventId, String expectedEtag, StoredEvent shown, Object shownStart,
			StoredEvent series) {

		boolean wholeSeries() {
			return this.series != null;
		}

		String summary() {
			return this.shown.summary();
		}

	}

	private Target target(StoredCalendar calendar, String eventId, Scope scope, String etag) {
		// Look at the provider's latest first, so a stale screen is caught before anything is sent.
		this.sync.refreshCalendar(calendar.id());
		StoredEvent stored = this.store.findEvent(calendar.id(), eventId).orElse(null);
		StoredEvent series;
		Object shownStart;
		if (stored != null && stored.status() != Status.CANCELLED) {
			series = stored.repeats() ? stored
					: (stored.exception() ? this.store.findEvent(calendar.id(), stored.recurringEventId()).orElse(null)
							: null);
			shownStart = stored.allDay() ? stored.startDate() : stored.startAt();
		}
		else {
			// An occurrence that exists only through the rules: "<repeating event>_<start>".
			int separator = eventId.lastIndexOf('_');
			series = (stored == null && separator > 0)
					? this.store.findEvent(calendar.id(), eventId.substring(0, separator)).orElse(null) : null;
			if (series == null || !series.repeats()) {
				throw gone();
			}
			shownStart = occurrenceStart(eventId.substring(separator + 1));
			stored = null;
		}
		StoredEvent shown = (stored != null) ? stored : series;
		if (etag != null && !etag.equals(shown.etag())) {
			throw changed();
		}
		boolean all = (scope == Scope.ALL && series != null) || (stored != null && stored.repeats());
		if (all) {
			// The version check applies to the rules only if the rules are what the person was shown.
			return new Target(series.providerEventId(), (shown == series) ? series.etag() : null, shown, shownStart,
					series);
		}
		return new Target(eventId, (stored != null) ? stored.etag() : null, shown, shownStart, null);
	}

	private static Object occurrenceStart(String stamp) {
		try {
			if (stamp.length() == 8) {
				return LocalDate.parse(stamp, java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
			}
			return LocalDateTime.parse(stamp, java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"))
				.toInstant(java.time.ZoneOffset.UTC);
		}
		catch (java.time.DateTimeException ex) {
			throw gone();
		}
	}

	/**
	 * A change to "all events" is entered on one occurrence. Its content replaces the series'; a move
	 * of that occurrence (by days, to another time of day, to a different length) moves the first
	 * occurrence by the same amount, so every occurrence shifts alike.
	 */
	private EventDraft seriesDraft(StoredCalendar calendar, Target target, EventContent content) {
		StoredEvent series = target.series();
		ZoneId zone = content.allDay() ? java.time.ZoneOffset.UTC : zoneOf(content);
		ZoneId seriesZone = CalendarEvents.zone(series, calendar);
		LocalDate shownDay = (target.shownStart() instanceof LocalDate date) ? date
				: ((Instant) target.shownStart()).atZone(series.allDay() ? zone : seriesZone).toLocalDate();
		LocalDate firstDay = series.allDay() ? series.startDate() : series.startAt().atZone(seriesZone).toLocalDate();
		LocalDate enteredDay = content.allDay() ? content.startDate() : content.start().toLocalDate();
		LocalDate newFirstDay = firstDay.plusDays(ChronoUnit.DAYS.between(shownDay, enteredDay));
		EventTime start;
		EventTime end;
		if (content.allDay()) {
			long days = ChronoUnit.DAYS.between(content.startDate(), content.endDate());
			start = new EventTime(newFirstDay, null, null);
			end = new EventTime(newFirstDay.plusDays(days), null, null);
		}
		else {
			LocalDateTime first = newFirstDay.atTime(content.start().toLocalTime());
			Duration length = Duration.between(content.start(), content.end());
			start = new EventTime(null, first.atZone(zone).toInstant(), zone.getId());
			end = new EventTime(null, first.plus(length).atZone(zone).toInstant(), zone.getId());
		}
		return new EventDraft(content.summary(), content.description(), content.location(), start, end, null);
	}

	// ---- Content

	private static void validate(EventContent content) {
		if (content.summary() != null && content.summary().length() > 500) {
			throw ApiException.badRequest("invalid", "The title is too long.");
		}
		if (content.allDay()) {
			if (content.startDate() == null || content.endDate() == null
					|| !content.endDate().isAfter(content.startDate())) {
				throw ApiException.badRequest("invalid-times", "An all-day event needs a first and a last day, in order.");
			}
		}
		else {
			if (content.start() == null || content.end() == null || !content.end().isAfter(content.start())) {
				throw ApiException.badRequest("invalid-times", "The event must end after it starts.");
			}
			zoneOf(content);
		}
	}

	private static ZoneId zoneOf(EventContent content) {
		try {
			return ZoneId.of(content.timeZone());
		}
		catch (RuntimeException ex) {
			throw ApiException.badRequest("invalid-time-zone", "That time zone is not known.");
		}
	}

	private static EventTime start(EventContent content) {
		return content.allDay() ? new EventTime(content.startDate(), null, null)
				: new EventTime(null, content.start().atZone(zoneOf(content)).toInstant(), content.timeZone());
	}

	private static EventTime end(EventContent content) {
		return content.allDay() ? new EventTime(content.endDate(), null, null)
				: new EventTime(null, content.end().atZone(zoneOf(content)).toInstant(), content.timeZone());
	}

	// ---- Talking to the provider

	/** The calendar, if the level allows changing it; hidden entirely if the level allows nothing. */
	private StoredCalendar writable(Level level, UUID calendarId) {
		if (!level.canRead()) {
			throw CalendarAccess.noSuchCalendar();
		}
		if (!level.canWrite()) {
			throw ApiException.forbidden("read-only", "You can view this calendar but not change it.");
		}
		return this.store.find(calendarId).orElseThrow(CalendarAccess::noSuchCalendar);
	}

	@FunctionalInterface
	private interface ProviderCall<T> {

		T with(CalendarProvider provider, String token);

	}

	/** A change to an existing event: failures mean the screen is stale, so the copy is brought up to date. */
	private <T> T change(StoredCalendar calendar, ProviderCall<T> change) {
		try {
			return call(calendar, change);
		}
		catch (EventChangedException ex) {
			this.sync.refreshCalendar(calendar.id());
			throw changed();
		}
		catch (EventGoneException ex) {
			this.sync.refreshCalendar(calendar.id());
			throw gone();
		}
	}

	private <T> T call(StoredCalendar calendar, ProviderCall<T> call) {
		Connection connection = this.connections.find(calendar.connectionId())
			.orElseThrow(CalendarAccess::noSuchCalendar);
		CalendarProvider provider = this.sync.providerOf(connection);
		Function<String, T> attempt = token -> call.with(provider, token);
		try {
			try {
				return attempt.apply(this.connections.accessToken(connection.id()));
			}
			catch (AccessRejectedException ex) {
				this.connections.discardAccessToken(connection.id());
				return attempt.apply(this.connections.accessToken(connection.id()));
			}
		}
		catch (WriteRefusedException ex) {
			throw ApiException.forbidden("read-only", "The connected account is not allowed to change this calendar.");
		}
	}

	private static ApiException changed() {
		return ApiException.conflict("event-changed",
				"This event was changed somewhere else in the meantime. The latest version is shown now; make your change again if it is still needed.");
	}

	private static ApiException gone() {
		return ApiException.notFound("no-such-event", "This event no longer exists.");
	}

}
