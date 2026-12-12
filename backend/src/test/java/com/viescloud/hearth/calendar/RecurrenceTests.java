package com.viescloud.hearth.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RecurrenceTests {

	static final ZoneId PARIS = ZoneId.of("Europe/Paris");

	static Instant paris(String local) {
		return ZonedDateTime.of(java.time.LocalDateTime.parse(local), PARIS).toInstant();
	}

	static List<String> inParis(List<Instant> instants) {
		return instants.stream().map(instant -> instant.atZone(PARIS).toLocalDateTime().toString()).toList();
	}

	@Test
	void weeklyEventKeepsItsLocalTimeAcrossTheClockChange() {
		// Clocks in Paris go forward on 29 March 2026.
		List<Instant> starts = Recurrence.timedStarts("RRULE:FREQ=WEEKLY;BYDAY=TU", paris("2026-03-17T17:00"), PARIS,
				paris("2026-03-16T00:00"), paris("2026-04-13T00:00"));
		assertThat(inParis(starts)).containsExactly("2026-03-17T17:00", "2026-03-24T17:00", "2026-03-31T17:00",
				"2026-04-07T17:00");
		// In UTC the event moves by an hour, which is exactly what keeping local time means.
		assertThat(starts.get(1)).isEqualTo(Instant.parse("2026-03-24T16:00:00Z"));
		assertThat(starts.get(2)).isEqualTo(Instant.parse("2026-03-31T15:00:00Z"));
	}

	@Test
	void onlyOccurrencesInsideTheRangeAreReturnedHoweverOldTheEvent() {
		List<Instant> starts = Recurrence.timedStarts("RRULE:FREQ=DAILY", paris("2015-01-01T08:00"), PARIS,
				paris("2026-12-10T00:00"), paris("2026-12-13T00:00"));
		assertThat(inParis(starts)).containsExactly("2026-12-10T08:00", "2026-12-11T08:00", "2026-12-12T08:00");
	}

	@Test
	void countAndUntilEndTheSeries() {
		assertThat(inParis(Recurrence.timedStarts("RRULE:FREQ=DAILY;COUNT=3", paris("2026-12-01T09:00"), PARIS,
				paris("2026-11-01T00:00"), paris("2027-01-01T00:00"))))
			.containsExactly("2026-12-01T09:00", "2026-12-02T09:00", "2026-12-03T09:00");
		assertThat(inParis(Recurrence.timedStarts("RRULE:FREQ=WEEKLY;UNTIL=20261215T225959Z", paris("2026-12-01T09:00"),
				PARIS, paris("2026-11-01T00:00"), paris("2027-01-01T00:00"))))
			.containsExactly("2026-12-01T09:00", "2026-12-08T09:00", "2026-12-15T09:00");
	}

	@Test
	void excludedAndAddedDatesAreHonouredInEveryWayTheyAreWritten() {
		String rules = String.join("\n", "RRULE:FREQ=WEEKLY;BYDAY=TU", "EXDATE;TZID=Europe/Paris:20261208T170000",
				"EXDATE:20261215T160000Z", "RDATE;TZID=Europe/Paris:20261210T170000,20261211T170000");
		List<Instant> starts = Recurrence.timedStarts(rules, paris("2026-12-01T17:00"), PARIS,
				paris("2026-12-01T00:00"), paris("2026-12-31T00:00"));
		assertThat(inParis(starts)).containsExactly("2026-12-01T17:00", "2026-12-10T17:00", "2026-12-11T17:00",
				"2026-12-22T17:00", "2026-12-29T17:00");
	}

	@Test
	void monthlyAndYearlyRules() {
		assertThat(inParis(Recurrence.timedStarts("RRULE:FREQ=MONTHLY;BYDAY=1MO", paris("2026-01-05T10:00"), PARIS,
				paris("2026-10-01T00:00"), paris("2027-01-01T00:00"))))
			.containsExactly("2026-10-05T10:00", "2026-11-02T10:00", "2026-12-07T10:00");
		assertThat(Recurrence.allDayStarts("RRULE:FREQ=YEARLY", LocalDate.of(2010, 12, 24), LocalDate.of(2025, 1, 1),
				LocalDate.of(2028, 1, 1)))
			.containsExactly(LocalDate.of(2025, 12, 24), LocalDate.of(2026, 12, 24), LocalDate.of(2027, 12, 24));
	}

	@Test
	void allDaySeriesUseDatesAndTheirExclusions() {
		String rules = "RRULE:FREQ=WEEKLY;INTERVAL=2\nEXDATE;VALUE=DATE:20261218";
		assertThat(Recurrence.allDayStarts(rules, LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 1),
				LocalDate.of(2027, 1, 20)))
			.containsExactly(LocalDate.of(2026, 12, 4), LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 15));
	}

	@Test
	void anUnreadableRuleDoesNotBreakTheRestOfTheCalendar() {
		assertThat(Recurrence.timedStarts("RRULE:FREQ=SOMETIMES", paris("2026-12-01T09:00"), PARIS,
				paris("2026-11-01T00:00"), paris("2027-01-01T00:00")))
			.containsExactly(paris("2026-12-01T09:00"));
	}

}
