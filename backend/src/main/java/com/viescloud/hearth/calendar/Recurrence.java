package com.viescloud.hearth.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;

import org.dmfs.rfc5545.DateTime;
import org.dmfs.rfc5545.recur.InvalidRecurrenceRuleException;
import org.dmfs.rfc5545.recur.RecurrenceRule;
import org.dmfs.rfc5545.recur.RecurrenceRule.RfcMode;
import org.dmfs.rfc5545.recur.RecurrenceRuleIterator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Works out when a repeating event occurs. The rules are the lines a provider stores with the
 * event (RRULE, RDATE, EXDATE); the arithmetic is left to a library, and done in the event's own
 * time zone so that a 17:00 event stays at 17:00 across daylight-saving changes.
 */
final class Recurrence {

	private static final Logger log = LoggerFactory.getLogger(Recurrence.class);

	/** No single query needs more occurrences of one event than this; it bounds runaway rules. */
	private static final int MAX_OCCURRENCES = 1500;

	private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE;

	private static final DateTimeFormatter BASIC_DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");

	private Recurrence() {
	}

	/**
	 * Start instants of a timed repeating event that begin in {@code [from, to)}.
	 * @param firstStart when the first occurrence starts
	 * @param zone the zone the event was entered in
	 */
	static List<Instant> timedStarts(String rules, Instant firstStart, ZoneId zone, Instant from, Instant to) {
		Parsed parsed = Parsed.of(rules, zone);
		TreeSet<Instant> starts = new TreeSet<>();
		for (RecurrenceRule rule : parsed.rules) {
			try {
				RecurrenceRuleIterator iterator = rule.iterator(firstStart.toEpochMilli(), TimeZone.getTimeZone(zone));
				iterator.fastForward(from.toEpochMilli());
				for (int count = 0; iterator.hasNext() && count < MAX_OCCURRENCES; count++) {
					long millis = iterator.nextMillis();
					if (millis >= to.toEpochMilli()) {
						break;
					}
					starts.add(Instant.ofEpochMilli(millis));
				}
			}
			catch (RuntimeException ex) {
				log.warn("Could not expand recurrence rule {}", rule, ex);
			}
		}
		if (parsed.rules.isEmpty() && !firstStart.isBefore(from) && firstStart.isBefore(to)) {
			starts.add(firstStart);
		}
		parsed.addedInstants.stream().filter(extra -> !extra.isBefore(from) && extra.isBefore(to)).forEach(starts::add);
		starts.removeAll(parsed.excludedInstants);
		return new ArrayList<>(starts);
	}

	/** Start dates of an all-day repeating event that fall in {@code [from, to)}. */
	static List<LocalDate> allDayStarts(String rules, LocalDate firstStart, LocalDate from, LocalDate to) {
		Parsed parsed = Parsed.of(rules, ZoneOffset.UTC);
		TreeSet<LocalDate> starts = new TreeSet<>();
		for (RecurrenceRule rule : parsed.rules) {
			try {
				RecurrenceRuleIterator iterator = rule.iterator(allDay(firstStart));
				iterator.fastForward(allDay(from));
				for (int count = 0; iterator.hasNext() && count < MAX_OCCURRENCES; count++) {
					DateTime next = iterator.nextDateTime();
					LocalDate date = LocalDate.of(next.getYear(), next.getMonth() + 1, next.getDayOfMonth());
					if (!date.isBefore(to)) {
						break;
					}
					starts.add(date);
				}
			}
			catch (RuntimeException ex) {
				log.warn("Could not expand recurrence rule {}", rule, ex);
			}
		}
		if (parsed.rules.isEmpty() && !firstStart.isBefore(from) && firstStart.isBefore(to)) {
			starts.add(firstStart);
		}
		parsed.addedDates.stream().filter(extra -> !extra.isBefore(from) && extra.isBefore(to)).forEach(starts::add);
		starts.removeAll(parsed.excludedDates);
		return new ArrayList<>(starts);
	}

	private static DateTime allDay(LocalDate date) {
		return new DateTime(date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
	}

	/** The rule lines of one event, parsed. */
	private static final class Parsed {

		final List<RecurrenceRule> rules = new ArrayList<>();

		final Set<Instant> excludedInstants = new HashSet<>();

		final Set<LocalDate> excludedDates = new HashSet<>();

		final Set<Instant> addedInstants = new HashSet<>();

		final Set<LocalDate> addedDates = new HashSet<>();

		static Parsed of(String lines, ZoneId eventZone) {
			Parsed parsed = new Parsed();
			if (lines == null) {
				return parsed;
			}
			for (String line : lines.split("\\R")) {
				int colon = line.indexOf(':');
				if (colon < 0) {
					continue;
				}
				// The property name is case-insensitive; its parameters (a zone name, for one) are not.
				String property = line.substring(0, colon).strip();
				String name = property.toUpperCase();
				String value = line.substring(colon + 1).strip();
				try {
					if (name.equals("RRULE")) {
						parsed.rules.add(new RecurrenceRule(value, RfcMode.RFC5545_LAX));
					}
					else if (name.startsWith("EXDATE")) {
						parsed.dates(property, value, eventZone, parsed.excludedInstants, parsed.excludedDates);
					}
					else if (name.startsWith("RDATE")) {
						parsed.dates(property, value, eventZone, parsed.addedInstants, parsed.addedDates);
					}
					// EXRULE is long deprecated and no current provider writes it.
				}
				catch (InvalidRecurrenceRuleException | RuntimeException ex) {
					log.warn("Ignoring recurrence line that could not be read: {}", line, ex);
				}
			}
			return parsed;
		}

		/** Values are dates, UTC date-times ending in Z, or local date-times in the named or the event's zone. */
		private void dates(String property, String value, ZoneId eventZone, Set<Instant> instants, Set<LocalDate> dates) {
			ZoneId zone = eventZone;
			for (String parameter : property.split(";")) {
				if (parameter.regionMatches(true, 0, "TZID=", 0, 5)) {
					zone = ZoneId.of(parameter.substring("TZID=".length()));
				}
			}
			for (String item : value.split(",")) {
				String text = item.strip();
				if (text.isEmpty()) {
					continue;
				}
				if (!text.contains("T")) {
					dates.add(LocalDate.parse(text, BASIC_DATE));
				}
				else if (text.endsWith("Z")) {
					instants.add(LocalDateTime.parse(text.substring(0, text.length() - 1), BASIC_DATE_TIME)
						.toInstant(ZoneOffset.UTC));
				}
				else {
					instants.add(LocalDateTime.parse(text, BASIC_DATE_TIME).atZone(zone).toInstant());
				}
			}
		}

	}

}
