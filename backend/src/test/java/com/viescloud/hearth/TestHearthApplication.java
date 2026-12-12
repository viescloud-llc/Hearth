package com.viescloud.hearth;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.SpringApplication;

/**
 * Runs Hearth for development with nothing external: a throwaway PostgreSQL and a stand-in for
 * Google holding sample calendars. Build the frontend ({@code npm run build}), then start it with {@code ./mvnw spring-boot:test-run}; connecting a
 * Google account then succeeds at once, as the account {@code demo@example.org}.
 */
public class TestHearthApplication {

	private static final String ZONE = "Europe/Paris";

	public static void main(String[] args) {
		FakeGoogle google = FakeGoogle.INSTANCE;
		sampleCalendars(google);
		System.setProperty("hearth.google.auth-uri", google.url("/auth"));
		System.setProperty("hearth.google.token-uri", google.url("/token"));
		System.setProperty("hearth.google.revoke-uri", google.url("/revoke"));
		System.setProperty("hearth.google.userinfo-uri", google.url("/userinfo"));
		System.setProperty("hearth.google.calendar-api-uri", google.url("/calendar/v3"));
		// Serve the frontend from its build folder; the test fixtures on the classpath would shadow it.
		System.setProperty("hearth.frontend.location", "file:../frontend/dist/hearth/browser/");
		SpringApplication.from(HearthApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

	/** A family's fortnight around today, with one of each kind of event. */
	private static void sampleCalendars(FakeGoogle google) {
		String account = google.consentAs;
		google.calendar(account, account, "Demo", "owner", true);
		google.calendar(account, "school", "School", "reader", false);
		LocalDate today = LocalDate.now();
		LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

		google.event(account, timed("dentist", "Dentist", today, "09:30", "10:15", "High Street practice"));
		google.event(account, timed("lunch", "Lunch with Sam", today, "12:30", "13:30", null));
		google.event(account, timed("call", "Call the plumber", today, "12:45", "13:00", null));
		google.event(account, timed("cinema", "Cinema", today.plusDays(2), "20:00", "22:30", "Odeon"));
		google.event(account, allDay("trip", "Weekend away", monday.plusDays(5), monday.plusDays(7)));
		google.event(account, allDay("birthday", "Grandma's birthday", today.plusDays(1), today.plusDays(2)));

		Map<String, Object> swimming = timed("swimming", "Swimming", monday.minusWeeks(4).plusDays(1), "17:00", "18:00",
				"Pool");
		swimming.put("recurrence", List.of("RRULE:FREQ=WEEKLY;BYDAY=TU"));
		swimming.put("iCalUID", "swimming@google.com");
		google.event(account, swimming);

		google.event("school", allDay("term-ends", "Term ends", monday.plusDays(4), monday.plusDays(5)));
		google.event("school", timed("parents", "Parents' evening", today.plusDays(3), "18:30", "19:30", "School hall"));
	}

	private static Map<String, Object> timed(String id, String summary, LocalDate day, String from, String to,
			String location) {
		Map<String, Object> event = new HashMap<>();
		event.put("id", id);
		event.put("summary", summary);
		event.put("start", Map.of("dateTime", offset(day, from), "timeZone", ZONE));
		event.put("end", Map.of("dateTime", offset(day, to), "timeZone", ZONE));
		if (location != null) {
			event.put("location", location);
		}
		return event;
	}

	private static String offset(LocalDate day, String time) {
		return day.atTime(LocalTime.parse(time)).atZone(ZoneId.of(ZONE)).toOffsetDateTime().toString();
	}

	private static Map<String, Object> allDay(String id, String summary, LocalDate first, LocalDate dayAfterLast) {
		Map<String, Object> event = new HashMap<>();
		event.put("id", id);
		event.put("summary", summary);
		event.put("start", Map.of("date", first.toString()));
		event.put("end", Map.of("date", dayAfterLast.toString()));
		return event;
	}

}
