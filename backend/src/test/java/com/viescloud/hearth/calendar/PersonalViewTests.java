package com.viescloud.hearth.calendar;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PersonalViewTests extends GoogleIntegrationTest {

	static final String DECEMBER = "?from=2026-11-30T23:00:00Z&to=2026-12-31T23:00:00Z";

	String home;

	String connection;

	String personal;

	String school;

	@BeforeEach
	void connected() {
		this.home = (String) this.olivia.post("/api/households", Map.of("name", "Home")).get("id");
		this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "max"));
		familyCalendar();
		this.connection = connect(this.olivia, "olivia@example.org", null);
		List<Map<String, Object>> calendars = refresh(this.olivia, this.connection);
		this.personal = (String) calendars.get(0).get("id");
		this.school = (String) calendars.get(1).get("id");
	}

	private List<Map<String, Object>> events(TestApi browser, String range) {
		Response response = browser.get("/api/views/personal/events" + range);
		assertThat(response.status()).as(response.body()).isEqualTo(200);
		return response.jsonList();
	}

	private static String line(Map<String, Object> event) {
		Object start = (event.get("startAt") != null) ? event.get("startAt") : event.get("startDate");
		return event.get("summary") + " @ " + start;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> viewCalendars(Response view) {
		return (List<Map<String, Object>>) view.get("calendars");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> calendarOf(Map<String, Object> viewCalendar) {
		return (Map<String, Object>) viewCalendar.get("calendar");
	}

	private Response show(TestApi browser, String calendar, boolean shown) {
		return browser.put("/api/views/personal", Map.of("shown", Map.of(calendar, shown)));
	}

	/** Max connects his own account, with one event, and shares his calendar with Home. */
	private String maxSharesHisCalendar(String permission, Map<String, Object> event) {
		google.calendar("max@example.org", "max@example.org", "Max", "owner", true);
		google.event("max@example.org", event);
		String maxConnection = connect(this.max, "max@example.org", null);
		String maxCalendar = (String) refresh(this.max, maxConnection).get(0).get("id");
		Map<String, Object> body = new HashMap<>();
		body.put("permission", permission);
		assertThat(this.max.put("/api/calendars/" + maxCalendar + "/shares/" + this.home, body).status()).isEqualTo(200);
		return maxCalendar;
	}

	@Test
	void aPersonalViewStartsWithOnesOwnCalendarsAndStandardSettings() {
		Response view = this.olivia.get("/api/views/personal");
		assertThat(view.status()).isEqualTo(200);
		assertThat(view.json()).containsEntry("layout", "standard")
			.containsEntry("theme", "hearth")
			.containsEntry("colourBy", "CALENDAR");
		assertThat(viewCalendars(view))
			.extracting(c -> calendarOf(c).get("name") + ":" + calendarOf(c).get("level") + ":" + calendarOf(c).get("own")
					+ ":" + c.get("shown"))
			.containsExactly("Olivia:WRITE:true:true", "School:READ:true:true");
		// Someone with nothing connected has an empty view, not an error.
		assertThat(viewCalendars(this.max.get("/api/views/personal"))).isEmpty();
		assertThat(events(this.max, DECEMBER)).isEmpty();
		assertThat(browser().get("/api/views/personal").status()).isEqualTo(401);
	}

	@Test
	void eventsAreCombinedAndRepeatingOnesAreExpanded() {
		List<Map<String, Object>> december = events(this.olivia, DECEMBER);
		assertThat(december).extracting(PersonalViewTests::line)
			.containsExactly(
					// Swimming is every Tuesday at 17:00 Paris time (16:00 UTC in winter)...
					"Swimming @ 2026-12-01T16:00:00Z",
					// ...except the 8th, which was moved to the 9th...
					"Swimming (moved) @ 2026-12-09T16:00:00Z", "Dentist @ 2026-12-14T08:30:00Z",
					// ...the 15th, which was cancelled...
					"Term ends @ 2026-12-18", "Swimming @ 2026-12-22T16:00:00Z", "Holiday @ 2026-12-24"
			// ...and the 29th, which the rules exclude.
			);

		Map<String, Object> first = december.get(0);
		assertThat(first).containsEntry("id", "swimming_20261201T160000Z")
			.containsEntry("seriesId", "swimming")
			.containsEntry("recurring", true)
			.containsEntry("allDay", false)
			.containsEntry("endAt", "2026-12-01T17:00:00Z")
			.containsEntry("timeZone", "Europe/Paris")
			.containsEntry("calendarId", this.personal)
			.containsEntry("canWrite", true);
		assertThat((String) first.get("etag")).startsWith("\"etag-");
		assertThat(december.get(1)).containsEntry("id", "swimming_20261208T160000Z")
			.containsEntry("seriesId", "swimming")
			.containsEntry("recurring", true);
		assertThat(december.get(2)).containsEntry("id", "dentist").containsEntry("recurring", false);
		assertThat(december.get(2).get("seriesId")).isNull();
		// The school calendar is read-only at Google, so its events are too.
		assertThat(december.get(3)).containsEntry("canWrite", false).containsEntry("allDay", true);
		// All-day events carry dates; the end is the day after the last day.
		assertThat(december.get(5)).containsEntry("startDate", "2026-12-24").containsEntry("endDate", "2026-12-27");
		assertThat(december.get(5).get("startAt")).isNull();
		assertThat(december.toString()).doesNotContain("icalUid");
	}

	@Test
	void onlyThePeriodAskedForIsReturned() {
		assertThat(events(this.olivia, "?from=2026-12-14T00:00:00Z&to=2026-12-15T00:00:00Z"))
			.extracting(PersonalViewTests::line)
			.containsExactly("Dentist @ 2026-12-14T08:30:00Z");
		// A multi-day event is found from any day it covers.
		assertThat(events(this.olivia, "?from=2026-12-26T00:00:00Z&to=2026-12-26T12:00:00Z"))
			.extracting(PersonalViewTests::line)
			.containsExactly("Holiday @ 2026-12-24");
		// Far in the future the weekly series is still found, without listing everything in between.
		assertThat(events(this.olivia, "?from=2031-03-03T00:00:00Z&to=2031-03-10T00:00:00Z"))
			.extracting(PersonalViewTests::line)
			.containsExactly("Swimming @ 2031-03-04T16:00:00Z");

		assertThat(this.olivia.get("/api/views/personal/events?from=2026-01-01T00:00:00Z&to=2028-01-01T00:00:00Z")
			.get("code")).isEqualTo("invalid-range");
		assertThat(this.olivia.get("/api/views/personal/events?from=2026-12-02T00:00:00Z&to=2026-12-01T00:00:00Z")
			.status()).isEqualTo(400);
	}

	@Test
	void theOwnerChoosesWhichCalendarsAppearAndTheChoiceIsKept() {
		Response updated = show(this.olivia, this.school, false);
		assertThat(updated.status()).isEqualTo(200);
		assertThat(viewCalendars(updated)).extracting(c -> calendarOf(c).get("name") + ":" + c.get("shown"))
			.containsExactly("Olivia:true", "School:false");
		assertThat(events(this.olivia, DECEMBER)).extracting(e -> e.get("summary")).doesNotContain("Term ends");
		assertThat(viewCalendars(this.olivia.get("/api/views/personal")))
			.extracting(c -> calendarOf(c).get("name") + ":" + c.get("shown"))
			.containsExactly("Olivia:true", "School:false");

		show(this.olivia, this.school, true);
		assertThat(events(this.olivia, DECEMBER)).extracting(e -> e.get("summary")).contains("Term ends");
	}

	@Test
	void viewSettingsAreStoredAndLimitedToWhatExists() {
		assertThat(this.olivia.put("/api/views/personal", Map.of("colourBy", "PERSON")).json())
			.containsEntry("colourBy", "PERSON")
			.containsEntry("layout", "standard");
		assertThat(this.olivia.get("/api/views/personal").json()).containsEntry("colourBy", "PERSON");
		assertThat(this.olivia.put("/api/views/personal", Map.of("theme", "neon")).get("code"))
			.isEqualTo("no-such-theme");
		assertThat(this.olivia.put("/api/views/personal", Map.of("layout", "sideways")).get("code"))
			.isEqualTo("no-such-layout");
		// Each person has their own view.
		assertThat(this.max.get("/api/views/personal").json()).containsEntry("colourBy", "CALENDAR");
	}

	@Test
	void calendarsSharedByOthersAreOfferedButNotShownUntilChosen() {
		String maxCalendar = maxSharesHisCalendar("READ", Map.of("id", "gym", "summary", "Gym", "start",
				Map.of("date", "2026-12-12"), "end", Map.of("date", "2026-12-13")));

		Map<String, Object> offered = viewCalendars(this.olivia.get("/api/views/personal")).get(2);
		assertThat(offered).containsEntry("shown", false);
		assertThat(calendarOf(offered)).containsEntry("id", maxCalendar)
			.containsEntry("name", "Max")
			.containsEntry("own", false)
			.containsEntry("level", "READ")
			.containsEntry("householdId", this.home)
			.containsEntry("householdName", "Home");
		@SuppressWarnings("unchecked")
		Map<String, Object> person = (Map<String, Object>) calendarOf(offered).get("person");
		assertThat(person).containsEntry("name", "max");
		assertThat(events(this.olivia, DECEMBER)).extracting(e -> e.get("summary")).doesNotContain("Gym");

		show(this.olivia, maxCalendar, true);
		assertThat(events(this.olivia, DECEMBER)).filteredOn(e -> "Gym".equals(e.get("summary")))
			.singleElement()
			.satisfies(gym -> assertThat(gym).containsEntry("canWrite", false).containsEntry("calendarId", maxCalendar));

		// Sharing for changing makes its events editable by the household.
		this.max.put("/api/calendars/" + maxCalendar + "/shares/" + this.home, Map.of("permission", "WRITE"));
		assertThat(events(this.olivia, DECEMBER)).filteredOn(e -> "Gym".equals(e.get("summary")))
			.singleElement()
			.satisfies(gym -> assertThat(gym).containsEntry("canWrite", true));
	}

	@Test
	void aCalendarThatStopsBeingSharedVanishesFromTheViewAtOnce() {
		String maxCalendar = maxSharesHisCalendar("READ", Map.of("id", "gym", "summary", "Gym", "start",
				Map.of("date", "2026-12-12"), "end", Map.of("date", "2026-12-13")));
		show(this.olivia, maxCalendar, true);
		assertThat(events(this.olivia, DECEMBER)).extracting(e -> e.get("summary")).contains("Gym");

		this.max.delete("/api/calendars/" + maxCalendar + "/shares/" + this.home);
		assertThat(events(this.olivia, DECEMBER)).extracting(e -> e.get("summary")).doesNotContain("Gym");
		assertThat(viewCalendars(this.olivia.get("/api/views/personal"))).hasSize(2);

		// Nor can a view be pointed at a calendar its owner cannot see.
		String oliviasCalendar = this.personal;
		show(this.max, oliviasCalendar, true);
		assertThat(events(this.max, DECEMBER)).extracting(e -> e.get("summary")).doesNotContain("Dentist");
		assertThat(viewCalendars(this.max.get("/api/views/personal"))).extracting(c -> calendarOf(c).get("name"))
			.containsExactly("Max");
	}

	@Test
	void theSameEventInTwoCalendarsIsShownOnce() {
		// A dinner both were invited to: the same event, with the same identifier, in each person's calendar.
		Map<String, Object> dinner = new HashMap<>(Map.of("summary", "Dinner with friends", "iCalUID", "dinner@google.com",
				"start", Map.of("dateTime", "2026-12-19T19:00:00+01:00", "timeZone", "Europe/Paris"), "end",
				Map.of("dateTime", "2026-12-19T22:00:00+01:00", "timeZone", "Europe/Paris")));
		Map<String, Object> oliviasCopy = new HashMap<>(dinner);
		oliviasCopy.put("id", "dinner-olivia");
		google.event("olivia@example.org", oliviasCopy);
		refresh(this.olivia, this.connection);
		Map<String, Object> maxsCopy = new HashMap<>(dinner);
		maxsCopy.put("id", "dinner-max");
		String maxCalendar = maxSharesHisCalendar("READ", maxsCopy);
		show(this.olivia, maxCalendar, true);

		assertThat(events(this.olivia, DECEMBER)).filteredOn(e -> "Dinner with friends".equals(e.get("summary")))
			.singleElement()
			.satisfies(shown -> {
				assertThat(shown.get("calendarIds")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
					.containsExactlyInAnyOrder(this.personal, maxCalendar);
				// Edits go through the copy the viewer may change: her own.
				assertThat(shown).containsEntry("calendarId", this.personal)
					.containsEntry("id", "dinner-olivia")
					.containsEntry("canWrite", true);
			});

		// Hiding one of the two calendars leaves the event, now from the other.
		show(this.olivia, this.personal, false);
		assertThat(events(this.olivia, DECEMBER)).filteredOn(e -> "Dinner with friends".equals(e.get("summary")))
			.singleElement()
			.satisfies(shown -> assertThat(shown).containsEntry("calendarId", maxCalendar).containsEntry("canWrite", false));
	}

}
