package com.viescloud.hearth.calendar;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import com.viescloud.hearth.calendar.CalendarEditing.EventEdited;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EventEditingTests extends GoogleIntegrationTest {

	static final String DECEMBER = "?from=2026-11-30T23:00:00Z&to=2026-12-31T23:00:00Z";

	static final String G = "olivia@example.org";

	String home;

	String connection;

	String personal;

	String school;

	@BeforeEach
	void connected() {
		this.home = (String) this.olivia.post("/api/households", Map.of("name", "Home")).get("id");
		this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "max"));
		familyCalendar();
		this.connection = connect(this.olivia, G, null);
		List<Map<String, Object>> calendars = refresh(this.olivia, this.connection);
		this.personal = (String) calendars.get(0).get("id");
		this.school = (String) calendars.get(1).get("id");
		google.writes.clear();
	}

	private List<Map<String, Object>> events(TestApi browser) {
		Response response = browser.get("/api/views/personal/events" + DECEMBER);
		assertThat(response.status()).as(response.body()).isEqualTo(200);
		return response.jsonList();
	}

	private List<String> lines(TestApi browser) {
		return events(browser).stream().map(event -> {
			Object start = (event.get("startAt") != null) ? event.get("startAt") : event.get("startDate");
			return event.get("summary") + " @ " + start;
		}).toList();
	}

	private Map<String, Object> event(TestApi browser, String id) {
		return events(browser).stream().filter(event -> id.equals(event.get("id"))).findFirst().orElseThrow();
	}

	private static Map<String, Object> timed(String summary, String start, String end) {
		return new HashMap<>(Map.of("summary", summary, "allDay", false, "start", start, "end", end, "timeZone",
				"Europe/Paris"));
	}

	private String path(String calendar, String eventId) {
		return "/api/calendars/" + calendar + "/events" + ((eventId != null) ? "/" + eventId : "");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> start(Map<String, Object> googleEvent) {
		return (Map<String, Object>) googleEvent.get("start");
	}

	@Test
	void creatingAnEventWritesItToGoogleAndThenShowsIt() {
		Map<String, Object> input = timed("Parents' evening", "2026-12-16T18:30", "2026-12-16T19:30");
		input.put("location", "School hall");
		input.put("description", "Bring the form");
		Response created = this.olivia.post(path(this.personal, null), input);
		assertThat(created.status()).as(created.body()).isEqualTo(201);
		String id = (String) created.get("id");

		// Google holds it, in the zone it was entered in.
		Map<String, Object> atGoogle = google.stored(G, id);
		assertThat(atGoogle).containsEntry("summary", "Parents' evening")
			.containsEntry("location", "School hall")
			.containsEntry("description", "Bring the form");
		assertThat(start(atGoogle)).containsEntry("dateTime", "2026-12-16T18:30+01:00")
			.containsEntry("timeZone", "Europe/Paris");
		assertThat(google.writes).containsExactly("POST " + G);

		assertThat(event(this.olivia, id)).containsEntry("startAt", "2026-12-16T17:30:00Z")
			.containsEntry("endAt", "2026-12-16T18:30:00Z")
			.containsEntry("location", "School hall")
			.containsEntry("canWrite", true);
		assertThat(this.events.ofType(EventEdited.class)).singleElement()
			.satisfies(edit -> assertThat(edit.action()).isEqualTo("CREATED"));
	}

	@Test
	void allDayAndRepeatingEventsCanBeCreated() {
		Response trip = this.olivia.post(path(this.personal, null),
				Map.of("summary", "Trip", "allDay", true, "startDate", "2026-12-05", "endDate", "2026-12-07"));
		assertThat(trip.status()).isEqualTo(201);
		assertThat(start(google.stored(G, (String) trip.get("id")))).containsEntry("date", "2026-12-05")
			.doesNotContainKey("dateTime");

		Map<String, Object> input = timed("Piano", "2026-12-03T16:00", "2026-12-03T16:45");
		input.put("repeat", "WEEKLY");
		String piano = (String) this.olivia.post(path(this.personal, null), input).get("id");
		assertThat(google.stored(G, piano)).containsEntry("recurrence", List.of("RRULE:FREQ=WEEKLY"));
		assertThat(lines(this.olivia)).contains("Trip @ 2026-12-05", "Piano @ 2026-12-03T15:00:00Z",
				"Piano @ 2026-12-10T15:00:00Z", "Piano @ 2026-12-31T15:00:00Z");
	}

	@Test
	void eventContentIsChecked() {
		assertThat(this.olivia.post(path(this.personal, null), timed("Backwards", "2026-12-16T19:00", "2026-12-16T18:00"))
			.get("code")).isEqualTo("invalid-times");
		assertThat(this.olivia.post(path(this.personal, null),
				Map.of("summary", "No days", "allDay", true, "startDate", "2026-12-05", "endDate", "2026-12-05"))
			.get("code")).isEqualTo("invalid-times");
		Map<String, Object> badZone = timed("Where", "2026-12-16T18:00", "2026-12-16T19:00");
		badZone.put("timeZone", "Mars/Olympus");
		assertThat(this.olivia.post(path(this.personal, null), badZone).get("code")).isEqualTo("invalid-time-zone");
		assertThat(this.olivia.post(path(this.personal, null), Map.of("summary", "x")).status()).isEqualTo(400);
		assertThat(google.writes).isEmpty();
	}

	@Test
	void editingAnEventChangesItAtGoogle() {
		Map<String, Object> dentist = event(this.olivia, "dentist");
		Map<String, Object> input = timed("Dentist (check-up)", "2026-12-14T11:00", "2026-12-14T11:30");
		input.put("etag", dentist.get("etag"));
		assertThat(this.olivia.put(path(this.personal, "dentist"), input).status()).isEqualTo(204);

		assertThat(google.stored(G, "dentist")).containsEntry("summary", "Dentist (check-up)");
		assertThat(start(google.stored(G, "dentist"))).containsEntry("dateTime", "2026-12-14T11:00+01:00");
		assertThat(event(this.olivia, "dentist")).containsEntry("summary", "Dentist (check-up)")
			.containsEntry("startAt", "2026-12-14T10:00:00Z");
		assertThat((String) event(this.olivia, "dentist").get("etag")).isNotEqualTo(dentist.get("etag"));

		// Turning it into an all-day event replaces the times instead of keeping both forms.
		Map<String, Object> allDay = new HashMap<>(Map.of("summary", "Dentist day", "allDay", true, "startDate",
				"2026-12-14", "endDate", "2026-12-15", "etag", event(this.olivia, "dentist").get("etag")));
		assertThat(this.olivia.put(path(this.personal, "dentist"), allDay).status()).isEqualTo(204);
		assertThat(start(google.stored(G, "dentist"))).containsEntry("date", "2026-12-14").doesNotContainKey("dateTime");
		assertThat(event(this.olivia, "dentist")).containsEntry("allDay", true).containsEntry("startDate", "2026-12-14");
	}

	@Test
	void deletingAnEventRemovesItAtGoogle() {
		assertThat(this.olivia.delete(path(this.personal, "dentist")).status()).isEqualTo(204);
		assertThat(google.stored(G, "dentist")).containsEntry("status", "cancelled");
		assertThat(lines(this.olivia)).noneMatch(line -> line.startsWith("Dentist"));
		assertThat(this.olivia.delete(path(this.personal, "dentist")).get("code")).isEqualTo("no-such-event");
	}

	@Test
	void changingOneOccurrenceLeavesTheRestOfTheSeriesAlone() {
		Map<String, Object> occurrence = event(this.olivia, "swimming_20261222T160000Z");
		Map<String, Object> input = timed("Swimming gala", "2026-12-22T15:00", "2026-12-22T18:00");
		input.put("etag", occurrence.get("etag"));
		assertThat(this.olivia.put(path(this.personal, "swimming_20261222T160000Z"), input).status()).isEqualTo(204);

		// Google now holds an exception for that date; the rules are untouched.
		assertThat(google.stored(G, "swimming_20261222T160000Z")).containsEntry("summary", "Swimming gala")
			.containsEntry("recurringEventId", "swimming");
		assertThat(google.stored(G, "swimming")).containsEntry("summary", "Swimming");
		assertThat(lines(this.olivia)).contains("Swimming @ 2026-12-01T16:00:00Z", "Swimming gala @ 2026-12-22T14:00:00Z")
			.doesNotContain("Swimming @ 2026-12-22T16:00:00Z");

		// An occurrence that was already an exception is changed in place.
		Map<String, Object> moved = event(this.olivia, "swimming_20261208T160000Z");
		Map<String, Object> again = timed("Swimming (moved again)", "2026-12-10T17:00", "2026-12-10T18:00");
		again.put("etag", moved.get("etag"));
		assertThat(this.olivia.put(path(this.personal, "swimming_20261208T160000Z"), again).status()).isEqualTo(204);
		assertThat(lines(this.olivia)).contains("Swimming (moved again) @ 2026-12-10T16:00:00Z");
	}

	@Test
	void deletingOneOccurrenceLeavesTheRestOfTheSeriesAlone() {
		assertThat(this.olivia.delete(path(this.personal, "swimming_20261222T160000Z")).status()).isEqualTo(204);
		assertThat(google.stored(G, "swimming_20261222T160000Z")).containsEntry("status", "cancelled");
		assertThat(google.stored(G, "swimming")).containsEntry("status", "confirmed");
		assertThat(lines(this.olivia)).contains("Swimming @ 2026-12-01T16:00:00Z")
			.doesNotContain("Swimming @ 2026-12-22T16:00:00Z");
	}

	@Test
	void changingAllEventsMovesEveryOccurrenceAlike() {
		// Entered on the occurrence of the 22nd: an hour later, half an hour longer, new title.
		Map<String, Object> occurrence = event(this.olivia, "swimming_20261222T160000Z");
		Map<String, Object> input = timed("Swim club", "2026-12-22T18:00", "2026-12-22T19:30");
		input.put("etag", occurrence.get("etag"));
		assertThat(this.olivia.put(path(this.personal, "swimming_20261222T160000Z") + "?scope=ALL", input).status())
			.isEqualTo(204);

		// The repeating event itself changed: still starting on the 1st, now at 18:00, rules kept.
		Map<String, Object> series = google.stored(G, "swimming");
		assertThat(series).containsEntry("summary", "Swim club")
			.containsEntry("recurrence", List.of("RRULE:FREQ=WEEKLY;BYDAY=TU", "EXDATE;TZID=Europe/Paris:20261229T170000"));
		assertThat(start(series)).containsEntry("dateTime", "2026-12-01T18:00+01:00");
		assertThat(google.writes).containsExactly("PATCH " + G + "/swimming");
		assertThat(lines(this.olivia)).contains("Swim club @ 2026-12-01T17:00:00Z", "Swim club @ 2026-12-22T17:00:00Z");
		assertThat(event(this.olivia, "swimming_20261222T170000Z")).containsEntry("endAt", "2026-12-22T18:30:00Z");

		// Moving one occurrence by a day, for all events, moves the first by a day too.
		Map<String, Object> next = event(this.olivia, "swimming_20261222T170000Z");
		Map<String, Object> wednesday = timed("Swim club", "2026-12-23T18:00", "2026-12-23T19:30");
		wednesday.put("etag", next.get("etag"));
		this.olivia.put(path(this.personal, "swimming_20261222T170000Z") + "?scope=ALL", wednesday);
		assertThat(start(google.stored(G, "swimming"))).containsEntry("dateTime", "2026-12-02T18:00+01:00");
	}

	@Test
	void deletingAllEventsRemovesTheSeries() {
		assertThat(this.olivia.delete(path(this.personal, "swimming_20261222T160000Z") + "?scope=ALL").status())
			.isEqualTo(204);
		assertThat(google.stored(G, "swimming")).containsEntry("status", "cancelled");
		assertThat(lines(this.olivia)).noneMatch(line -> line.startsWith("Swimming"));
	}

	@Test
	void anEditBasedOnAnOutdatedVersionIsRejectedAndTheLatestIsShown() {
		Map<String, Object> seen = event(this.olivia, "dentist");
		// Meanwhile the event is changed in Google Calendar itself.
		Map<String, Object> elsewhere = new HashMap<>(google.stored(G, "dentist"));
		elsewhere.put("summary", "Dentist (rescheduled by the practice)");
		google.event(G, elsewhere);

		Map<String, Object> input = timed("Dentist!!", "2026-12-14T09:30", "2026-12-14T10:15");
		input.put("etag", seen.get("etag"));
		Response rejected = this.olivia.put(path(this.personal, "dentist"), input);
		assertThat(rejected.status()).isEqualTo(409);
		assertThat(rejected.get("code")).isEqualTo("event-changed");
		// Nothing was overwritten, and the view now shows what Google has.
		assertThat(google.stored(G, "dentist")).containsEntry("summary", "Dentist (rescheduled by the practice)");
		assertThat(google.writes).isEmpty();
		assertThat(event(this.olivia, "dentist")).containsEntry("summary", "Dentist (rescheduled by the practice)");

		// The same protection applies to deleting, and to an event deleted elsewhere.
		assertThat(this.olivia.delete(path(this.personal, "dentist") + "?etag=" + java.net.URLEncoder.encode(
				(String) seen.get("etag"), java.nio.charset.StandardCharsets.UTF_8))
			.status()).isEqualTo(409);
		google.cancel(G, "holiday");
		Map<String, Object> holiday = new HashMap<>(Map.of("summary", "Holiday", "allDay", true, "startDate",
				"2026-12-24", "endDate", "2026-12-28"));
		assertThat(this.olivia.put(path(this.personal, "holiday"), holiday).get("code")).isEqualTo("no-such-event");

		// With the current version the edit goes through.
		input.put("etag", event(this.olivia, "dentist").get("etag"));
		assertThat(this.olivia.put(path(this.personal, "dentist"), input).status()).isEqualTo(204);
	}

	@Test
	void onlyThoseAllowedToChangeACalendarCan() {
		Map<String, Object> input = timed("Sneaky", "2026-12-16T18:00", "2026-12-16T19:00");
		// Not shared at all: the calendar does not exist for Max.
		assertThat(this.max.post(path(this.personal, null), input).status()).isEqualTo(404);
		assertThat(this.max.put(path(this.personal, "dentist"), input).status()).isEqualTo(404);
		assertThat(this.max.delete(path(this.personal, "dentist")).status()).isEqualTo(404);

		// Shared for viewing: visible, not changeable.
		this.olivia.put("/api/calendars/" + this.personal + "/shares/" + this.home, Map.of("permission", "READ"));
		assertThat(this.max.post(path(this.personal, null), input).get("code")).isEqualTo("read-only");
		assertThat(this.max.put(path(this.personal, "dentist"), input).status()).isEqualTo(403);
		assertThat(this.max.delete(path(this.personal, "dentist")).status()).isEqualTo(403);

		// A calendar the account itself can only view stays read-only even for its owner.
		assertThat(this.olivia.post(path(this.school, null), input).get("code")).isEqualTo("read-only");
		assertThat(google.writes).isEmpty();
		assertThat(browser().post(path(this.personal, null), input).status()).isEqualTo(401);
	}

	@Test
	void aHouseholdMemberEditsASharedCalendarWithTheOwnersCredentials() {
		this.olivia.put("/api/calendars/" + this.personal + "/shares/" + this.home, Map.of("permission", "WRITE"));
		this.max.put("/api/views/personal", Map.of("shown", Map.of(this.personal, true)));

		Response created = this.max.post(path(this.personal, null),
				timed("Max picks up the kids", "2026-12-17T16:00", "2026-12-17T16:30"));
		assertThat(created.status()).as(created.body()).isEqualTo(201);
		// It lands in Olivia's Google calendar, and both of them see it.
		assertThat(google.stored(G, (String) created.get("id"))).containsEntry("summary", "Max picks up the kids");
		assertThat(lines(this.max)).contains("Max picks up the kids @ 2026-12-17T15:00:00Z");
		assertThat(lines(this.olivia)).contains("Max picks up the kids @ 2026-12-17T15:00:00Z");

		Map<String, Object> dentist = event(this.max, "dentist");
		Map<String, Object> input = timed("Dentist (Max drives)", "2026-12-14T09:30", "2026-12-14T10:15");
		input.put("etag", dentist.get("etag"));
		assertThat(this.max.put(path(this.personal, "dentist"), input).status()).isEqualTo(204);
		assertThat(this.max.delete(path(this.personal, "holiday")).status()).isEqualTo(204);

		// Hearth records who actually made each change, since Google sees only the owner.
		String maxId = id(this.max);
		assertThat(this.events.ofType(EventEdited.class)).extracting(edit -> edit.userId() + ":" + edit.action())
			.containsExactly(maxId + ":CREATED", maxId + ":UPDATED", maxId + ":DELETED");
	}

}
