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

	/** The provider rejected the access token. */
	class AccessRejectedException extends RuntimeException {

	}

	/** The calendar no longer exists at the provider, or the account lost access to it. */
	class CalendarGoneException extends RuntimeException {

	}

}
