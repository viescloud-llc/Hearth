package com.viescloud.hearth.calendar;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.viescloud.hearth.FakeGoogle;
import com.viescloud.hearth.IntegrationTest;
import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import com.viescloud.hearth.connection.ConnectionRemoved;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class GoogleConnectionTests extends IntegrationTest {

	static final FakeGoogle google = FakeGoogle.INSTANCE;

	static final String BASE_URL = "https://hearth.example.org";

	@Autowired
	CalendarSync sync;

	TestApi admin;

	TestApi olivia;

	TestApi max;

	@DynamicPropertySource
	static void pointAtFakeGoogle(DynamicPropertyRegistry registry) {
		registry.add("hearth.google.auth-uri", () -> google.url("/auth"));
		registry.add("hearth.google.token-uri", () -> google.url("/token"));
		registry.add("hearth.google.revoke-uri", () -> google.url("/revoke"));
		registry.add("hearth.google.userinfo-uri", () -> google.url("/userinfo"));
		registry.add("hearth.google.calendar-api-uri", () -> google.url("/calendar/v3"));
	}

	@BeforeEach
	void configuredInstance() {
		google.reset();
		this.admin = setUpInstance();
		assertThat(this.admin.put("/api/admin/settings", Map.of("baseUrl", BASE_URL, "googleClientId", "client-id",
				"googleClientSecret", "client-s3cret", "registrationEnabled", false)).status()).isEqualTo(200);
		this.olivia = createUserAndSignIn(this.admin, "olivia");
		this.max = createUserAndSignIn(this.admin, "max");
	}

	// ---- Helpers

	private static Map<String, String> query(String url) {
		Map<String, String> query = new HashMap<>();
		for (String pair : URI.create(url).getRawQuery().split("&")) {
			String[] parts = pair.split("=", 2);
			query.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
		}
		return query;
	}

	private static String location(Response response) {
		assertThat(response.status()).isEqualTo(302);
		return response.raw().headers().firstValue("Location").orElseThrow();
	}

	/** Starts the flow and returns the state Hearth expects back. */
	private static String start(TestApi browser, String householdId) {
		Map<String, Object> body = new HashMap<>();
		body.put("householdId", householdId);
		Response started = browser.post("/api/connections/google/start", body);
		assertThat(started.status()).as(started.body()).isEqualTo(200);
		return query((String) started.get("authorizationUrl")).get("state");
	}

	private static Response callback(TestApi browser, String email, String state) {
		return browser.get("/api/connections/google/callback?code="
				+ URLEncoder.encode("code:" + email, StandardCharsets.UTF_8) + "&state=" + state);
	}

	/** Runs the whole flow, as if the person approved at Google, and returns the connection's ID. */
	private String connect(TestApi browser, String email, String householdId) {
		assertThat(location(callback(browser, email, start(browser, householdId))))
			.isEqualTo("/connections?result=connected");
		return (String) browser.get("/api/connections")
			.jsonList()
			.stream()
			.filter(connection -> email.equals(connection.get("accountLabel")))
			.filter(connection -> java.util.Objects.equals(householdId, connection.get("householdId")))
			.findFirst()
			.orElseThrow()
			.get("id");
	}

	private List<Map<String, Object>> refresh(TestApi browser, String connectionId) {
		Response refreshed = browser.post("/api/connections/" + connectionId + "/refresh", null);
		assertThat(refreshed.status()).as(refreshed.body()).isEqualTo(200);
		return refreshed.jsonList();
	}

	private Map<String, Object> storedEvent(String providerEventId) {
		return this.jdbc.queryForMap("select * from event where provider_event_id = ?", providerEventId);
	}

	private List<String> storedEventIds() {
		return this.jdbc.queryForList("select provider_event_id from event order by provider_event_id", String.class);
	}

	private static Map<String, Object> timed(String id, String summary, String start, String end, String zone) {
		return new HashMap<>(Map.of("id", id, "summary", summary, "start", Map.of("dateTime", start, "timeZone", zone),
				"end", Map.of("dateTime", end, "timeZone", zone)));
	}

	/** A personal calendar with one of each kind of event Hearth must store correctly. */
	private void familyCalendar() {
		google.calendar("olivia@example.org", "olivia@example.org", "Olivia", "owner", true);
		google.calendar("olivia@example.org", "school", "School", "reader", false);
		google.calendar("olivia@example.org", "colleague", "Colleague", "freeBusyReader", false);

		// Entered in Paris; the offset in the timestamp is Paris winter time.
		google.event("olivia@example.org",
				timed("dentist", "Dentist", "2026-12-14T09:30:00+01:00", "2026-12-14T10:15:00+01:00", "Europe/Paris"));
		google.event("olivia@example.org", Map.of("id", "holiday", "summary", "Holiday", "start",
				Map.of("date", "2026-12-24"), "end", Map.of("date", "2026-12-27")));

		// Every Tuesday; one week moved to Wednesday, one week cancelled.
		Map<String, Object> swimming = timed("swimming", "Swimming", "2026-12-01T17:00:00+01:00",
				"2026-12-01T18:00:00+01:00", "Europe/Paris");
		swimming.put("recurrence", List.of("RRULE:FREQ=WEEKLY;BYDAY=TU", "EXDATE;TZID=Europe/Paris:20261229T170000"));
		swimming.put("iCalUID", "swimming@google.com");
		google.event("olivia@example.org", swimming);
		Map<String, Object> moved = timed("swimming_20261208T160000Z", "Swimming (moved)", "2026-12-09T17:00:00+01:00",
				"2026-12-09T18:00:00+01:00", "Europe/Paris");
		moved.put("recurringEventId", "swimming");
		moved.put("originalStartTime", Map.of("dateTime", "2026-12-08T17:00:00+01:00", "timeZone", "Europe/Paris"));
		google.event("olivia@example.org", moved);
		google.event("olivia@example.org",
				Map.of("id", "swimming_20261215T160000Z", "status", "cancelled", "recurringEventId", "swimming",
						"originalStartTime", Map.of("dateTime", "2026-12-15T17:00:00+01:00", "timeZone", "Europe/Paris")));

		google.event("school", Map.of("id", "term-ends", "summary", "Term ends", "start", Map.of("date", "2026-12-18"),
				"end", Map.of("date", "2026-12-19")));
	}

	// ---- Tests

	@Test
	void connectingNeedsTheInstanceToBeConfigured() {
		assertThat(this.olivia.get("/api/status").get("googleConfigured")).isEqualTo(true);
		this.admin.put("/api/admin/settings",
				Map.of("baseUrl", BASE_URL, "googleClientId", "", "registrationEnabled", false));
		assertThat(this.olivia.get("/api/status").get("googleConfigured")).isEqualTo(false);
		Response refused = this.olivia.post("/api/connections/google/start", Map.of());
		assertThat(refused.status()).isEqualTo(409);
		assertThat(refused.get("code")).isEqualTo("google-not-configured");
		assertThat(browser().post("/api/connections/google/start", Map.of()).status()).isEqualTo(401);
	}

	@Test
	void theConsentAddressAsksForCalendarAccessThatLasts() {
		Response started = this.olivia.post("/api/connections/google/start", Map.of());
		String url = (String) started.get("authorizationUrl");
		assertThat(url).startsWith(google.url("/auth?"));
		Map<String, String> query = query(url);
		assertThat(query).containsEntry("client_id", "client-id")
			// From the saved base URL, not from the address the test happens to use.
			.containsEntry("redirect_uri", BASE_URL + "/api/connections/google/callback")
			.containsEntry("response_type", "code")
			.containsEntry("access_type", "offline")
			.containsEntry("prompt", "consent");
		assertThat(query.get("scope")).contains("https://www.googleapis.com/auth/calendar").contains("email");
		assertThat(query.get("state")).hasSizeGreaterThan(30);
		assertThat(url).doesNotContain("client-s3cret");
	}

	@Test
	void theAnswerFromGoogleMustBelongToThisSession() {
		String state = start(this.olivia, null);
		// Someone else's browser, a made-up state, and a second use of a real one are all refused.
		assertThat(location(callback(this.max, "olivia@example.org", state)))
			.isEqualTo("/connections?result=state-mismatch");
		assertThat(location(callback(this.olivia, "olivia@example.org", "made-up")))
			.isEqualTo("/connections?result=state-mismatch");
		assertThat(location(callback(this.olivia, "olivia@example.org", state)))
			.isEqualTo("/connections?result=state-mismatch");
		assertThat(this.jdbc.queryForObject("select count(*) from connection", Integer.class)).isZero();
		assertThat(google.tokenRequests).isEmpty();

		String declined = start(this.olivia, null);
		assertThat(location(this.olivia.get("/api/connections/google/callback?error=access_denied&state=" + declined)))
			.isEqualTo("/connections?result=declined");
		assertThat(browser().get("/api/connections/google/callback?code=x&state=y").status()).isEqualTo(401);
	}

	@Test
	void connectingStoresTheAccountWithEncryptedCredentials() {
		String id = connect(this.olivia, "olivia@example.org", null);
		assertThat(this.olivia.get("/api/connections").jsonList()).singleElement()
			.satisfies(connection -> assertThat(connection).containsEntry("id", id)
				.containsEntry("provider", "google")
				.containsEntry("accountLabel", "olivia@example.org")
				.containsEntry("state", "ACTIVE")
				.containsEntry("householdId", null));
		assertThat(this.olivia.get("/api/connections").body()).doesNotContain("refresh:").doesNotContain("credentials");

		assertThat(google.tokenRequests.get(0)).containsEntry("grant_type", "authorization_code")
			.containsEntry("client_id", "client-id")
			.containsEntry("client_secret", "client-s3cret")
			.containsEntry("redirect_uri", BASE_URL + "/api/connections/google/callback");

		String credentials = this.jdbc.queryForObject("select credentials from connection", String.class);
		assertThat(credentials).startsWith("v1:").doesNotContain("refresh").doesNotContain("olivia");
		String clientSecret = this.jdbc
			.queryForObject("select value from instance_setting where key = 'google-client-secret'", String.class);
		assertThat(clientSecret).startsWith("v1:").doesNotContain("s3cret");

		// Private to its owner: nobody else sees or touches it, the instance admin included.
		for (TestApi other : List.of(this.max, this.admin)) {
			assertThat(other.get("/api/connections").jsonList()).isEmpty();
			assertThat(other.get("/api/connections/" + id + "/calendars").status()).isEqualTo(404);
			assertThat(other.post("/api/connections/" + id + "/refresh", null).status()).isEqualTo(404);
			assertThat(other.delete("/api/connections/" + id).status()).isEqualTo(404);
		}
	}

	@Test
	void aUserCanConnectSeveralAccountsAndConnectingTwiceKeepsOne() {
		String first = connect(this.olivia, "olivia@example.org", null);
		connect(this.olivia, "olivia.work@example.org", null);
		assertThat(connect(this.olivia, "olivia@example.org", null)).isEqualTo(first);
		assertThat(this.olivia.get("/api/connections").jsonList()).extracting(c -> c.get("accountLabel"))
			.containsExactly("olivia@example.org", "olivia.work@example.org");
		// The same Google account may also be connected by someone else, separately.
		connect(this.max, "olivia@example.org", null);
		assertThat(this.jdbc.queryForObject("select count(*) from connection", Integer.class)).isEqualTo(3);
	}

	@Test
	void calendarsAndEventsAreCopiedFaithfully() {
		familyCalendar();
		String id = connect(this.olivia, "olivia@example.org", null);
		List<Map<String, Object>> calendars = refresh(this.olivia, id);

		// The primary calendar first; the free/busy-only calendar is not copied.
		assertThat(calendars).extracting(c -> c.get("name") + ":" + c.get("access") + ":" + c.get("eventCount"))
			.containsExactly("Olivia:OWNER:4", "School:READER:1");
		assertThat(calendars.get(0)).containsEntry("primary", true).containsEntry("timeZone", "Europe/Paris");
		assertThat(calendars.get(0).get("lastSyncedAt")).isNotNull();

		Map<String, Object> dentist = storedEvent("dentist");
		assertThat(dentist).containsEntry("summary", "Dentist")
			.containsEntry("status", "CONFIRMED")
			.containsEntry("all_day", false)
			.containsEntry("start_time_zone", "Europe/Paris")
			.containsEntry("start_date", null);
		// 09:30 in Paris in winter is 08:30 UTC.
		assertThat(((java.sql.Timestamp) dentist.get("start_at")).toInstant())
			.isEqualTo(Instant.parse("2026-12-14T08:30:00Z"));
		assertThat(((java.sql.Timestamp) dentist.get("end_at")).toInstant())
			.isEqualTo(Instant.parse("2026-12-14T09:15:00Z"));
		assertThat((String) dentist.get("etag")).startsWith("\"etag-");

		Map<String, Object> holiday = storedEvent("holiday");
		assertThat(holiday).containsEntry("all_day", true).containsEntry("start_at", null);
		assertThat(((java.sql.Date) holiday.get("start_date")).toLocalDate()).isEqualTo(LocalDate.of(2026, 12, 24));
		// The end date is the day after the last day, as the provider gives it.
		assertThat(((java.sql.Date) holiday.get("end_date")).toLocalDate()).isEqualTo(LocalDate.of(2026, 12, 27));

		Map<String, Object> swimming = storedEvent("swimming");
		assertThat(swimming).containsEntry("recurrence",
				"RRULE:FREQ=WEEKLY;BYDAY=TU\nEXDATE;TZID=Europe/Paris:20261229T170000")
			.containsEntry("ical_uid", "swimming@google.com")
			.containsEntry("recurring_event_id", null);

		Map<String, Object> moved = storedEvent("swimming_20261208T160000Z");
		assertThat(moved).containsEntry("recurring_event_id", "swimming").containsEntry("summary", "Swimming (moved)");
		assertThat(((java.sql.Timestamp) moved.get("original_start_at")).toInstant())
			.isEqualTo(Instant.parse("2026-12-08T16:00:00Z"));
		assertThat(((java.sql.Timestamp) moved.get("start_at")).toInstant())
			.isEqualTo(Instant.parse("2026-12-09T16:00:00Z"));

		// A cancelled occurrence stays, so the rules know to skip that date.
		Map<String, Object> skipped = storedEvent("swimming_20261215T160000Z");
		assertThat(skipped).containsEntry("status", "CANCELLED").containsEntry("recurring_event_id", "swimming");
		assertThat(((java.sql.Timestamp) skipped.get("original_start_at")).toInstant())
			.isEqualTo(Instant.parse("2026-12-15T16:00:00Z"));

		assertThat(this.jdbc.queryForObject("select raw ->> 'summary' from event where provider_event_id = 'dentist'",
				String.class))
			.isEqualTo("Dentist");
	}

	@Test
	void laterRefreshesFetchOnlyWhatChanged() {
		familyCalendar();
		String id = connect(this.olivia, "olivia@example.org", null);
		refresh(this.olivia, id);
		google.eventListings.clear();

		google.event("olivia@example.org",
				timed("dentist", "Dentist (moved)", "2026-12-15T11:00:00+01:00", "2026-12-15T11:45:00+01:00", "Europe/Paris"));
		google.cancel("olivia@example.org", "holiday");
		google.event("olivia@example.org", Map.of("id", "party", "summary", "Party", "start",
				Map.of("date", "2026-12-31"), "end", Map.of("date", "2027-01-01")));
		// Deleting a repeating event takes its exceptions with it.
		google.cancel("olivia@example.org", "swimming");

		List<Map<String, Object>> calendars = refresh(this.olivia, id);
		assertThat(google.eventListings).allSatisfy(token -> assertThat(token).startsWith("t"));
		assertThat(storedEventIds()).containsExactly("dentist", "party", "term-ends");
		assertThat(storedEvent("dentist")).containsEntry("summary", "Dentist (moved)");
		assertThat(calendars.get(0)).containsEntry("eventCount", 2);

		// Nothing changed: nothing is rewritten.
		refresh(this.olivia, id);
		assertThat(storedEventIds()).containsExactly("dentist", "party", "term-ends");
	}

	@Test
	void aLostSyncPositionCausesACompleteRecopy() {
		familyCalendar();
		String id = connect(this.olivia, "olivia@example.org", null);
		refresh(this.olivia, id);
		google.cancel("olivia@example.org", "dentist");
		google.forgetSyncTokens = true;
		google.eventListings.clear();

		refresh(this.olivia, id);
		// Each calendar was asked with its token, refused, and listed again from scratch.
		assertThat(google.eventListings).filteredOn(String::isEmpty).hasSize(2);
		assertThat(storedEventIds()).doesNotContain("dentist").contains("holiday", "swimming", "term-ends");

		google.forgetSyncTokens = false;
		google.eventListings.clear();
		refresh(this.olivia, id);
		assertThat(google.eventListings).allSatisfy(token -> assertThat(token).startsWith("t"));
	}

	@Test
	void aCalendarRemovedAtGoogleDisappearsWithItsEvents() {
		familyCalendar();
		String id = connect(this.olivia, "olivia@example.org", null);
		refresh(this.olivia, id);
		google.removeCalendar("olivia@example.org", "school");
		assertThat(refresh(this.olivia, id)).extracting(c -> c.get("name")).containsExactly("Olivia");
		assertThat(storedEventIds()).doesNotContain("term-ends");
	}

	@Test
	void theScheduledRefreshCoversEveryActiveConnection() {
		familyCalendar();
		google.calendar("max@example.org", "max@example.org", "Max", "owner", true);
		String oliviaConnection = connect(this.olivia, "olivia@example.org", null);
		String maxConnection = connect(this.max, "max@example.org", null);
		refresh(this.olivia, oliviaConnection);
		refresh(this.max, maxConnection);

		google.event("olivia@example.org", Map.of("id", "party", "summary", "Party", "start",
				Map.of("date", "2026-12-31"), "end", Map.of("date", "2027-01-01")));
		google.event("max@example.org", Map.of("id", "gym", "summary", "Gym", "start", Map.of("date", "2026-12-12"),
				"end", Map.of("date", "2026-12-13")));
		this.sync.refreshAll();
		assertThat(storedEventIds()).contains("party", "gym");
	}

	@Test
	void withdrawnAccessIsDetectedAndReconnectingRestoresTheSameConnection() {
		familyCalendar();
		String id = connect(this.olivia, "olivia@example.org", null);
		refresh(this.olivia, id);
		google.withdrawAccess("olivia@example.org");

		Response refused = this.olivia.post("/api/connections/" + id + "/refresh", null);
		assertThat(refused.status()).isEqualTo(409);
		assertThat(refused.get("code")).isEqualTo("connection-needs-attention");
		assertThat(this.olivia.get("/api/connections").jsonList().get(0)).containsEntry("state", "NEEDS_ATTENTION");
		// The scheduled refresh leaves it alone, and the owner is told once.
		this.sync.refreshAll();
		this.olivia.post("/api/connections/" + id + "/refresh", null);
		assertThat(this.olivia.get("/api/notifications").jsonList()).extracting(n -> n.get("message"))
			.containsExactly(
					"Hearth can no longer reach the Google account olivia@example.org. Connect it again to keep its calendars up to date.");
		// The copy is kept while the connection waits.
		assertThat(storedEventIds()).contains("dentist");

		assertThat(connect(this.olivia, "olivia@example.org", null)).isEqualTo(id);
		assertThat(this.olivia.get("/api/connections").jsonList().get(0)).containsEntry("state", "ACTIVE");
		google.event("olivia@example.org", Map.of("id", "party", "summary", "Party", "start",
				Map.of("date", "2026-12-31"), "end", Map.of("date", "2027-01-01")));
		refresh(this.olivia, id);
		assertThat(storedEventIds()).contains("party");
	}

	@Test
	void disconnectingWithdrawsAccessAndDeletesEveryCopy() {
		familyCalendar();
		String id = connect(this.olivia, "olivia@example.org", null);
		refresh(this.olivia, id);
		assertThat(this.jdbc.queryForObject("select count(*) from event", Integer.class)).isPositive();

		assertThat(this.olivia.delete("/api/connections/" + id).status()).isEqualTo(204);
		assertThat(this.olivia.get("/api/connections").jsonList()).isEmpty();
		assertThat(this.jdbc.queryForObject("select count(*) from connection", Integer.class)).isZero();
		assertThat(this.jdbc.queryForObject("select count(*) from calendar", Integer.class)).isZero();
		assertThat(this.jdbc.queryForObject("select count(*) from event", Integer.class)).isZero();
		assertThat(google.revoked).containsExactly("refresh:olivia@example.org");
		assertThat(this.events.ofType(ConnectionRemoved.class)).containsExactly(new ConnectionRemoved(UUID.fromString(id)));
		assertThat(this.olivia.get("/api/connections/" + id + "/calendars").status()).isEqualTo(404);
	}

	@Test
	void aHouseholdCanOwnAConnectionManagedByItsOwnerAndMaintainers() {
		String home = (String) this.olivia.post("/api/households", Map.of("name", "Home")).get("id");
		String maxProfile = (String) this.olivia.post("/api/households/" + home + "/members", Map.of("username", "max"))
			.get("id");
		google.calendar("family@example.org", "family@example.org", "Family", "owner", true);

		// A member cannot connect on the household's behalf; an outsider cannot even tell it exists.
		assertThat(this.max.post("/api/connections/google/start", Map.of("householdId", home)).status()).isEqualTo(403);
		assertThat(this.admin.post("/api/connections/google/start", Map.of("householdId", home)).status())
			.isEqualTo(404);

		String id = connect(this.olivia, "family@example.org", home);
		assertThat(this.olivia.get("/api/connections").jsonList()).singleElement()
			.satisfies(connection -> assertThat(connection).containsEntry("householdId", home)
				.containsEntry("householdName", "Home"));
		assertThat(this.max.get("/api/connections").jsonList()).isEmpty();
		assertThat(this.max.get("/api/connections/" + id + "/calendars").status()).isEqualTo(404);

		// A maintainer manages it too, and it does not depend on the person who connected it.
		this.olivia.put("/api/households/" + home + "/profiles/" + maxProfile + "/role", Map.of("role", "MAINTAINER"));
		assertThat(this.max.get("/api/connections").jsonList()).hasSize(1);
		assertThat(refresh(this.max, id)).extracting(c -> c.get("name")).containsExactly("Family");
		this.olivia.post("/api/households/" + home + "/transfer-ownership", Map.of("profileId", maxProfile));
		String oliviaProfile = (String) this.olivia.get("/api/households/" + home).get("profileId");
		assertThat(this.olivia.delete("/api/households/" + home + "/profiles/" + oliviaProfile).status()).isEqualTo(204);
		assertThat(this.olivia.get("/api/connections").jsonList()).isEmpty();
		assertThat(this.max.get("/api/connections").jsonList()).hasSize(1);

		// Deleting the household takes its connection and copies with it.
		assertThat(this.max.delete("/api/households/" + home).status()).isEqualTo(204);
		assertThat(this.jdbc.queryForObject("select count(*) from connection", Integer.class)).isZero();
		assertThat(this.jdbc.queryForObject("select count(*) from calendar", Integer.class)).isZero();
	}

}
