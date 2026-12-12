package com.viescloud.hearth.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The boundary between Hearth and a calendar service. Everything Hearth knows about a provider's
 * calendars and events passes through this interface in Hearth's own terms, so another provider
 * (Nextcloud is planned) is added by implementing it, without touching synchronisation or storage.
 */
interface CalendarProvider {

	/** The provider name stored on connections, such as {@code google}. */
	String id();

	List<ProviderCalendar> listCalendars(String accessToken);

	/**
	 * One page of a calendar's events.
	 * @param syncToken the position returned by the previous complete listing, or null to list everything
	 * @param pageToken the continuation returned by the previous page, or null for the first page
	 * @throws SyncPositionLostException when the provider no longer honours the sync token
	 */
	EventPage listEvents(String accessToken, String providerCalendarId, String syncToken, String pageToken);

	/**
	 * Creates an event and returns it as the provider stored it.
	 * @throws WriteRefusedException when the account may not change this calendar
	 */
	ProviderEvent insertEvent(String accessToken, String providerCalendarId, EventDraft draft);

	/**
	 * Changes an event, or one occurrence of a repeating event when given that occurrence's ID.
	 * @param expectedEtag the version the change is based on, or null to change whatever is there
	 * @throws EventChangedException when the event is no longer at that version
	 * @throws EventGoneException when the event no longer exists
	 */
	ProviderEvent patchEvent(String accessToken, String providerCalendarId, String providerEventId, EventDraft draft,
			String expectedEtag);

	/** Deletes an event or one occurrence; the same conditions as {@link #patchEvent} apply. */
	void deleteEvent(String accessToken, String providerCalendarId, String providerEventId, String expectedEtag);

	/**
	 * The content of an event as someone entered it.
	 * @param recurrence rule lines for a new repeating event; null leaves an existing event's rules alone
	 */
	record EventDraft(String summary, String description, String location, EventTime start, EventTime end,
			String recurrence) {
	}

	enum Access {

		OWNER, WRITER, READER

	}

	enum Status {

		CONFIRMED, TENTATIVE, CANCELLED

	}

	/** @param access null when the account can only see free/busy blocks, which Hearth does not copy */
	record ProviderCalendar(String id, String name, String colour, String timeZone, Access access, boolean primary) {
	}

	/** A moment an event starts or ends: a calendar date for all-day events, otherwise an instant and its zone. */
	record EventTime(LocalDate date, Instant instant, String timeZone) {

		boolean allDay() {
			return this.date != null;
		}

	}

	/**
	 * @param recurrence rule lines of a repeating event, or null
	 * @param recurringEventId for an exception, the repeating event it belongs to
	 * @param originalStart for an exception, the occurrence it replaces
	 * @param raw the provider's own representation, as JSON
	 */
	record ProviderEvent(String id, String etag, String icalUid, Status status, String summary, String description,
			String location, EventTime start, EventTime end, String recurrence, String recurringEventId,
			EventTime originalStart, String htmlLink, Instant updated, String raw) {
	}

	/** @param nextSyncToken present on the last page only: the position to continue from next time */
	record EventPage(List<ProviderEvent> events, String nextPageToken, String nextSyncToken) {
	}

	/** The provider has forgotten the sync position; the calendar must be copied again from scratch. */
	class SyncPositionLostException extends RuntimeException {

	}

	/** Someone changed the event at the provider since the version the edit was based on. */
	class EventChangedException extends RuntimeException {

	}

	/** The event was deleted at the provider. */
	class EventGoneException extends RuntimeException {

	}

	/** The provider does not let this account change the calendar. */
	class WriteRefusedException extends RuntimeException {

	}

	/** The provider rejected the access token. */
	class AccessRejectedException extends RuntimeException {

	}

	/** The calendar no longer exists at the provider, or the account lost access to it. */
	class CalendarGoneException extends RuntimeException {

	}

}
