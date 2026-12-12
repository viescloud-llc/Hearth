package com.viescloud.hearth.calendar;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.viescloud.hearth.calendar.CalendarAccess.Level;
import com.viescloud.hearth.calendar.CalendarProvider.Status;
import com.viescloud.hearth.calendar.CalendarStore.StoredCalendar;
import com.viescloud.hearth.calendar.CalendarStore.StoredEvent;
import com.viescloud.hearth.web.ApiException;
import org.springframework.stereotype.Service;

/** Reads events from Hearth's copy, as occurrences ready to display. */
@Service
public class CalendarEvents {

	/** The longest span a single query may cover. */
	static final Duration MAX_RANGE = Duration.ofDays(400);

	private static final DateTimeFormatter INSTANCE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
		.withZone(ZoneOffset.UTC);

	private final CalendarStore store;

	private final CalendarAccess access;

	CalendarEvents(CalendarStore store, CalendarAccess access) {
		this.store = store;
		this.access = access;
	}

	/**
	 * Everything in the given calendars that happens in {@code [from, to)}, for this user. Calendars
	 * the user cannot read are silently left out. An event held by several of the calendars (the same
	 * invitation in two people's calendars) appears once, listing all of them.
	 */
	public List<Occurrence> occurrences(UUID userId, Collection<UUID> calendarIds, Instant from, Instant to) {
		return occurrences(calendarId -> this.access.levelFor(userId, calendarId), calendarIds, from, to);
	}

	/**
	 * The same for a household as a whole, as its family view and kiosks see it: only what is shared
	 * with the household, changeable only where both the share and the given ceiling allow.
	 */
	public List<Occurrence> occurrencesForHousehold(UUID householdId, Level ceiling, Collection<UUID> calendarIds,
			Instant from, Instant to) {
		return occurrences(calendarId -> this.access.levelForHousehold(householdId, calendarId).atMost(ceiling),
				calendarIds, from, to);
	}

	/**
	 * The general form: the caller says what may be done with each calendar. For viewers that are
	 * neither a user nor a household as a whole, such as a kiosk with someone identified on it.
	 */
	public List<Occurrence> occurrences(java.util.function.Function<UUID, Level> levelOf, Collection<UUID> calendarIds,
			Instant from, Instant to) {
		if (!from.isBefore(to) || Duration.between(from, to).compareTo(MAX_RANGE) > 0) {
			throw ApiException.badRequest("invalid-range", "Ask for a period of at most 400 days.");
		}
		Map<String, Occurrence> merged = new LinkedHashMap<>();
		for (UUID calendarId : new java.util.LinkedHashSet<>(calendarIds)) {
			Level level = levelOf.apply(calendarId);
			if (!level.canRead()) {
				continue;
			}
			StoredCalendar calendar = this.store.find(calendarId).orElseThrow();
			for (Occurrence occurrence : occurrences(calendar, level.canWrite(), from, to)) {
				String key = (occurrence.icalUid() == null) ? calendarId + "|" + occurrence.id()
						: occurrence.icalUid() + "|" + (occurrence.allDay() ? occurrence.startDate() : occurrence.startAt());
				merged.merge(key, occurrence, CalendarEvents::combine);
			}
		}
		return merged.values().stream().sorted(Comparator.comparing(Occurrence::sortKey)).toList();
	}

	/** The same event seen through two calendars: shown once, edited through one the viewer may change. */
	private static Occurrence combine(Occurrence first, Occurrence second) {
		List<UUID> calendars = new ArrayList<>(first.calendarIds());
		calendars.addAll(second.calendarIds());
		Occurrence base = (!first.canWrite() && second.canWrite()) ? second : first;
		return base.in(base.calendarId(), calendars, base.canWrite());
	}

	private List<Occurrence> occurrences(StoredCalendar calendar, boolean writable, Instant from, Instant to) {
		List<StoredEvent> rows = this.store.eventsTouching(calendar.id(), from, to);
		LocalDate fromDate = from.atZone(ZoneOffset.UTC).toLocalDate().minusDays(1);
		LocalDate toDate = to.atZone(ZoneOffset.UTC).toLocalDate().plusDays(2);

		// Occurrences that an exception replaces or cancels are not generated from the rules.
		Map<String, Set<Object>> replaced = new HashMap<>();
		for (StoredEvent row : rows) {
			if (row.exception()) {
				Object original = (row.originalStartAt() != null) ? row.originalStartAt() : row.originalStartDate();
				replaced.computeIfAbsent(row.recurringEventId(), id -> new HashSet<>()).add(original);
			}
		}

		List<Occurrence> result = new ArrayList<>();
		for (StoredEvent row : rows) {
			if (row.status() == Status.CANCELLED) {
				continue;
			}
			if (!row.repeats()) {
				if (overlaps(row, from, to, fromDate, toDate)) {
					result.add(occurrence(calendar, row, row.providerEventId(), row.recurringEventId(), writable,
							row.startDate(), row.endDate(), row.startAt(), row.endAt()));
				}
				continue;
			}
			Set<Object> skip = replaced.getOrDefault(row.providerEventId(), Set.of());
			if (row.allDay()) {
				long days = ChronoUnit.DAYS.between(row.startDate(), row.endDate());
				for (LocalDate start : Recurrence.allDayStarts(row.recurrence(), row.startDate(),
						fromDate.minusDays(days), toDate)) {
					if (!skip.contains(start)) {
						result.add(occurrence(calendar, row,
								row.providerEventId() + "_" + DateTimeFormatter.BASIC_ISO_DATE.format(start),
								row.providerEventId(), writable, start, start.plusDays(days), null, null));
					}
				}
			}
			else {
				Duration length = Duration.between(row.startAt(), row.endAt());
				for (Instant start : Recurrence.timedStarts(row.recurrence(), row.startAt(), zone(row, calendar),
						from.minus(length), to)) {
					if (!skip.contains(start) && start.plus(length).isAfter(from)) {
						result.add(occurrence(calendar, row, row.providerEventId() + "_" + INSTANCE_TIME.format(start),
								row.providerEventId(), writable, null, null, start, start.plus(length)));
					}
				}
			}
		}
		return result;
	}

	private static boolean overlaps(StoredEvent row, Instant from, Instant to, LocalDate fromDate, LocalDate toDate) {
		if (row.allDay()) {
			return row.startDate() != null && row.startDate().isBefore(toDate) && row.endDate().isAfter(fromDate);
		}
		return row.startAt() != null && row.startAt().isBefore(to) && row.endAt().isAfter(from);
	}

	private static Occurrence occurrence(StoredCalendar calendar, StoredEvent row, String id, String seriesId,
			boolean writable, LocalDate startDate, LocalDate endDate, Instant startAt, Instant endAt) {
		return new Occurrence(id, calendar.id(), List.of(calendar.id()), seriesId, row.summary(), row.description(),
				row.location(), row.allDay(), startDate, endDate, startAt, endAt,
				row.allDay() ? null : zone(row, calendar).getId(), seriesId != null,
				row.status() == Status.TENTATIVE, row.etag(), writable, row.htmlLink(), row.icalUid());
	}

	/** The zone an event's local times are meant in: its own, else its calendar's, else UTC. */
	static ZoneId zone(StoredEvent row, StoredCalendar calendar) {
		for (String candidate : new String[] { row.startTimeZone(), calendar.timeZone() }) {
			if (candidate != null) {
				try {
					return ZoneId.of(candidate);
				}
				catch (java.time.DateTimeException ex) {
					// Fall through to the next candidate.
				}
			}
		}
		return ZoneOffset.UTC;
	}

}
