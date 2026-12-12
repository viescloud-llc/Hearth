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

import com.viescloud.hearth.FakeGoogle;
import com.viescloud.hearth.IntegrationTest;
import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Base for tests that connect Google accounts: points Hearth at {@link FakeGoogle} and drives the flow. */
public abstract class GoogleIntegrationTest extends IntegrationTest {

	protected static final FakeGoogle google = FakeGoogle.INSTANCE;

	protected static final String BASE_URL = "https://hearth.example.org";

	@Autowired
	protected CalendarSync sync;

	protected TestApi admin;

	protected TestApi olivia;

	protected TestApi max;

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

	protected static Map<String, String> query(String url) {
		Map<String, String> query = new HashMap<>();
		for (String pair : URI.create(url).getRawQuery().split("&")) {
			String[] parts = pair.split("=", 2);
			query.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
		}
		return query;
	}

	protected static String location(Response response) {
		assertThat(response.status()).isEqualTo(302);
		return response.raw().headers().firstValue("Location").orElseThrow();
	}

	/** Starts the flow and returns the state Hearth expects back. */
	protected static String start(TestApi browser, String householdId) {
		Map<String, Object> body = new HashMap<>();
		body.put("householdId", householdId);
		Response started = browser.post("/api/connections/google/start", body);
		assertThat(started.status()).as(started.body()).isEqualTo(200);
		return query((String) started.get("authorizationUrl")).get("state");
	}

	protected static Response callback(TestApi browser, String email, String state) {
		return browser.get("/api/connections/google/callback?code="
				+ URLEncoder.encode("code:" + email, StandardCharsets.UTF_8) + "&state=" + state);
	}

	/** Runs the whole flow, as if the person approved at Google, and returns the connection's ID. */
	protected String connect(TestApi browser, String email, String householdId) {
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

	protected List<Map<String, Object>> refresh(TestApi browser, String connectionId) {
		Response refreshed = browser.post("/api/connections/" + connectionId + "/refresh", null);
		assertThat(refreshed.status()).as(refreshed.body()).isEqualTo(200);
		return refreshed.jsonList();
	}

	protected Map<String, Object> storedEvent(String providerEventId) {
		return this.jdbc.queryForMap("select * from event where provider_event_id = ?", providerEventId);
	}

	protected List<String> storedEventIds() {
		return this.jdbc.queryForList("select provider_event_id from event order by provider_event_id", String.class);
	}

	protected static Map<String, Object> timed(String id, String summary, String start, String end, String zone) {
		return new HashMap<>(Map.of("id", id, "summary", summary, "start", Map.of("dateTime", start, "timeZone", zone),
				"end", Map.of("dateTime", end, "timeZone", zone)));
	}

	/** A personal calendar with one of each kind of event Hearth must store correctly. */
	protected void familyCalendar() {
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

}
