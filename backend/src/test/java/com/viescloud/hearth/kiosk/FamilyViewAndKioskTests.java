package com.viescloud.hearth.kiosk;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import com.viescloud.hearth.calendar.GoogleIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FamilyViewAndKioskTests extends GoogleIntegrationTest {

	static final String DECEMBER = "?from=2026-11-30T23:00:00Z&to=2026-12-31T23:00:00Z";

	TestApi mia;

	String home;

	String connection;

	/** Olivia's own calendar: shared with Home for changing. */
	String personal;

	/** Read-only at Google: shared with Home for viewing. */
	String school;

	@BeforeEach
	void household() {
		this.mia = createUserAndSignIn(this.admin, "mia");
		this.home = (String) this.olivia.post("/api/households", Map.of("name", "Home")).get("id");
		this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "max"));
		familyCalendar();
		this.connection = connect(this.olivia, "olivia@example.org", null);
		List<Map<String, Object>> calendars = refresh(this.olivia, this.connection);
		this.personal = (String) calendars.get(0).get("id");
		this.school = (String) calendars.get(1).get("id");
		share(this.personal, "WRITE");
		share(this.school, "READ");
	}

	private void share(String calendar, String permission) {
		assertThat(this.olivia.put("/api/calendars/" + calendar + "/shares/" + this.home, Map.of("permission", permission))
			.status()).isEqualTo(200);
	}

	private String view(String rest) {
		return "/api/households/" + this.home + "/view" + rest;
	}

	@SuppressWarnings("unchecked")
	private static List<String> calendars(Response view) {
		return ((List<Map<String, Object>>) view.get("calendars")).stream()
			.map(entry -> ((Map<String, Object>) entry.get("calendar")).get("name") + ":"
					+ ((Map<String, Object>) entry.get("calendar")).get("level") + ":" + entry.get("shown"))
			.toList();
	}

	private static Map<String, Object> named(Response events, String summary) {
		return events.jsonList().stream().filter(event -> summary.equals(event.get("summary"))).findFirst().orElseThrow();
	}

	private static List<Object> summaries(Response events) {
		assertThat(events.status()).as(events.body()).isEqualTo(200);
		return events.jsonList().stream().map(event -> event.get("summary")).distinct().toList();
	}

	/** Creates a kiosk link and returns its secret. */
	private String link(String name, String permission) {
		Response created = this.olivia.post("/api/households/" + this.home + "/kiosk-links",
				Map.of("name", name, "permission", permission));
		assertThat(created.status()).as(created.body()).isEqualTo(201);
		return (String) created.get("token");
	}

	/** A new device (browser) that opens the link. */
	private TestApi pair(String token) {
		TestApi device = browser();
		assertThat(device.post("/api/kiosk/pair", Map.of("token", token)).status()).isEqualTo(200);
		return device;
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> devices() {
		return this.olivia.get("/api/households/" + this.home + "/kiosk-links")
			.jsonList()
			.stream()
			.flatMap(link -> ((List<Map<String, Object>>) link.get("devices")).stream())
			.toList();
	}

	private static String next(BlockingQueue<String> events) throws InterruptedException {
		String event;
		do {
			event = events.poll(10, TimeUnit.SECONDS);
		}
		while ("ping".equals(event));
		return event;
	}

	// ---- Family view

	@Test
	void theFamilyViewShowsEverythingSharedWithTheHouseholdToItsMembers() {
		for (TestApi member : List.of(this.olivia, this.max)) {
			Response view = member.get(view(""));
			assertThat(view.status()).isEqualTo(200);
			assertThat(calendars(view)).containsExactly("Olivia:WRITE:true", "School:READ:true");
			assertThat(summaries(member.get(view("/events" + DECEMBER)))).contains("Dentist", "Swimming", "Term ends");
		}
		// What the household may change follows the share, for every member alike.
		assertThat(named(this.max.get(view("/events" + DECEMBER)), "Dentist")).containsEntry("canWrite", true);
		assertThat(named(this.max.get(view("/events" + DECEMBER)), "Term ends")).containsEntry("canWrite", false);

		for (TestApi outsider : List.of(this.mia, this.admin)) {
			assertThat(outsider.get(view("")).status()).isEqualTo(404);
			assertThat(outsider.get(view("/events" + DECEMBER)).status()).isEqualTo(404);
			assertThat(outsider.put(view(""), Map.of("colourBy", "PERSON")).status()).isEqualTo(404);
		}
	}

	@Test
	void onlyWhatIsSharedReachesTheFamilyViewEvenForItsOwner() {
		this.olivia.delete("/api/calendars/" + this.school + "/shares/" + this.home);
		assertThat(calendars(this.olivia.get(view("")))).containsExactly("Olivia:WRITE:true");
		assertThat(summaries(this.olivia.get(view("/events" + DECEMBER)))).doesNotContain("Term ends");
		// Her personal view still has it: it is her own calendar.
		assertThat(summaries(this.olivia.get("/api/views/personal/events" + DECEMBER))).contains("Term ends");
	}

	@Test
	void ownerAndMaintainersChooseWhatTheFamilyViewShows() {
		assertThat(this.max.put(view(""), Map.of("shown", Map.of(this.school, false))).status()).isEqualTo(403);

		Response updated = this.olivia.put(view(""), Map.of("shown", Map.of(this.school, false), "colourBy", "PERSON"));
		assertThat(updated.status()).isEqualTo(200);
		assertThat(updated.json()).containsEntry("colourBy", "PERSON");
		assertThat(calendars(updated)).containsExactly("Olivia:WRITE:true", "School:READ:false");
		// The choice holds for everyone looking at the family view, and leaves personal views alone.
		assertThat(summaries(this.max.get(view("/events" + DECEMBER)))).contains("Dentist").doesNotContain("Term ends");
		assertThat(this.max.get("/api/views/personal").json()).containsEntry("colourBy", "CALENDAR");

		String maxProfile = (String) this.max.get("/api/households/" + this.home).get("profileId");
		this.olivia.put("/api/households/" + this.home + "/profiles/" + maxProfile + "/role", Map.of("role", "MAINTAINER"));
		assertThat(this.max.put(view(""), Map.of("shown", Map.of(this.school, true))).status()).isEqualTo(200);
	}

	@Test
	void theHouseholdCanSetADefaultCalendarForNewEvents() {
		assertThat(this.olivia.get(view("")).get("defaultCalendarId")).isNull();
		// It has to be a calendar the household may change.
		assertThat(this.olivia.put(view(""), Map.of("defaultCalendarId", this.school)).get("code"))
			.isEqualTo("not-writable");
		assertThat(this.max.put(view(""), Map.of("defaultCalendarId", this.personal)).status()).isEqualTo(403);
		assertThat(this.olivia.put(view(""), Map.of("defaultCalendarId", this.personal)).json())
			.containsEntry("defaultCalendarId", this.personal);
		assertThat(this.max.get(view("")).json()).containsEntry("defaultCalendarId", this.personal);

		// It stops being offered when it can no longer be changed, and can be removed outright.
		share(this.personal, "READ");
		assertThat(this.max.get(view("")).get("defaultCalendarId")).isNull();
		share(this.personal, "WRITE");
		assertThat(this.max.get(view("")).json()).containsEntry("defaultCalendarId", this.personal);
		assertThat(this.olivia.put(view(""), Map.of("clearDefaultCalendar", true)).get("defaultCalendarId")).isNull();
	}

	// ---- Kiosk links and pairing

	@Test
	void ownerAndMaintainersCreateKioskLinksAndTheSecretIsShownOnce() {
		assertThat(this.max.post("/api/households/" + this.home + "/kiosk-links",
				Map.of("name", "Kitchen", "permission", "READ"))
			.status()).isEqualTo(403);
		assertThat(this.mia.get("/api/households/" + this.home + "/kiosk-links").status()).isEqualTo(404);
		assertThat(this.olivia.post("/api/households/" + this.home + "/kiosk-links", Map.of("name", "Kitchen")).status())
			.isEqualTo(400);

		String token = link("Kitchen", "READ");
		assertThat(token).hasSizeGreaterThan(40);
		Response listed = this.olivia.get("/api/households/" + this.home + "/kiosk-links");
		assertThat(listed.jsonList()).singleElement()
			.satisfies(link -> assertThat(link).containsEntry("name", "Kitchen")
				.containsEntry("permission", "READ")
				.containsEntry("devices", List.of()));
		assertThat(listed.body()).doesNotContain(token);
		// Only a hash is stored.
		assertThat(this.jdbc.queryForObject("select token_hash from kiosk_link", String.class)).hasSize(64)
			.isNotEqualTo(token);
		assertThat(this.max.get("/api/households/" + this.home + "/kiosk-links").status()).isEqualTo(403);
	}

	@Test
	void openingTheLinkPairsTheDeviceWhichThenNeedsNoSignIn() {
		String token = link("Kitchen", "WRITE");
		TestApi kiosk = browser();
		assertThat(kiosk.get("/api/kiosk/state").get("code")).isEqualTo("not-paired");
		assertThat(kiosk.get("/api/kiosk/view").status()).isEqualTo(401);

		Response paired = kiosk.post("/api/kiosk/pair", Map.of("token", token));
		assertThat(paired.status()).isEqualTo(200);
		assertThat(paired.json()).containsEntry("state", "APPROVED")
			.containsEntry("householdName", "Home")
			.containsEntry("deviceName", "Screen 1")
			.containsEntry("permission", "WRITE");
		// The device keeps its own secret in a cookie scripts cannot read; the link is no longer needed.
		assertThat(kiosk.cookie("HEARTH_KIOSK"))
			.hasValueSatisfying(cookie -> assertThat(cookie.isHttpOnly()).isTrue());
		assertThat(kiosk.cookie("HEARTH_KIOSK").get().getValue()).isNotEqualTo(token);
		assertThat(this.jdbc.queryForObject("select token_hash from kiosk_device", String.class))
			.isNotEqualTo(kiosk.cookie("HEARTH_KIOSK").get().getValue());

		assertThat(kiosk.get("/api/kiosk/state").json()).containsEntry("state", "APPROVED");
		assertThat(calendars(kiosk.get("/api/kiosk/view"))).containsExactly("Olivia:WRITE:true", "School:READ:true");
		assertThat(summaries(kiosk.get("/api/kiosk/events" + DECEMBER))).contains("Dentist", "Swimming", "Term ends");

		// It is a kiosk, not a user: nothing else of the API opens to it.
		for (String path : List.of("/api/households", "/api/households/" + this.home, "/api/views/personal",
				"/api/connections", "/api/auth/me", view(""))) {
			assertThat(kiosk.get(path).status()).as(path).isEqualTo(401);
		}
		assertThat(devices()).singleElement()
			.satisfies(device -> assertThat(device).containsEntry("name", "Screen 1").containsEntry("state", "APPROVED"));
		assertThat(devices().get(0).get("lastSeenAt")).isNotNull();
	}

	@Test
	void aSecondDeviceUsingTheSameLinkWaitsForApproval() {
		String token = link("Kitchen", "READ");
		pair(token);
		TestApi second = browser();
		Response waiting = second.post("/api/kiosk/pair", Map.of("token", token));
		assertThat(waiting.json()).containsEntry("state", "PENDING").containsEntry("deviceName", "Screen 2");
		assertThat(second.get("/api/kiosk/view").get("code")).isEqualTo("device-pending");
		assertThat(second.get("/api/kiosk/events" + DECEMBER).status()).isEqualTo(403);

		String deviceId = (String) devices().get(1).get("id");
		assertThat(devices().get(1)).containsEntry("state", "PENDING");
		assertThat(this.max.post("/api/households/" + this.home + "/kiosk-devices/" + deviceId + "/approval", null)
			.status()).isEqualTo(403);
		assertThat(this.olivia.post("/api/households/" + this.home + "/kiosk-devices/" + deviceId + "/approval", null)
			.status()).isEqualTo(204);
		assertThat(second.get("/api/kiosk/state").json()).containsEntry("state", "APPROVED");
		assertThat(second.get("/api/kiosk/view").status()).isEqualTo(200);

		// Opening the link again on a paired device changes nothing.
		assertThat(second.post("/api/kiosk/pair", Map.of("token", token)).json()).containsEntry("deviceName", "Screen 2");
		assertThat(devices()).hasSize(2);
	}

	@Test
	void guessingLinksIsRefusedAndLimited() {
		String token = link("Kitchen", "READ");
		TestApi stranger = browser();
		for (int i = 0; i < 5; i++) {
			assertThat(stranger.post("/api/kiosk/pair", Map.of("token", "guess-" + i)).get("code"))
				.isEqualTo("no-such-link");
		}
		assertThat(stranger.post("/api/kiosk/pair", Map.of("token", token)).status()).isEqualTo(429);
		assertThat(devices()).isEmpty();
	}

	@Test
	void devicesAndLinksCanBeRevoked() {
		String token = link("Kitchen", "READ");
		TestApi first = pair(token);
		TestApi second = pair(token);
		List<Map<String, Object>> devices = devices();

		// One device: the other keeps working.
		assertThat(this.max.delete("/api/households/" + this.home + "/kiosk-devices/" + devices.get(0).get("id")).status())
			.isEqualTo(403);
		assertThat(this.olivia.delete("/api/households/" + this.home + "/kiosk-devices/" + devices.get(0).get("id"))
			.status()).isEqualTo(204);
		assertThat(first.get("/api/kiosk/state").status()).isEqualTo(401);
		assertThat(first.get("/api/kiosk/events" + DECEMBER).status()).isEqualTo(401);
		assertThat(second.get("/api/kiosk/state").status()).isEqualTo(200);
		assertThat(devices()).hasSize(1);

		// The whole link: every device stops, and the link pairs nothing any more.
		String linkId = (String) this.olivia.get("/api/households/" + this.home + "/kiosk-links").jsonList().get(0).get("id");
		assertThat(this.olivia.delete("/api/households/" + this.home + "/kiosk-links/" + linkId).status()).isEqualTo(204);
		assertThat(second.get("/api/kiosk/state").status()).isEqualTo(401);
		assertThat(browser().post("/api/kiosk/pair", Map.of("token", token)).status()).isEqualTo(404);
		assertThat(this.olivia.get("/api/households/" + this.home + "/kiosk-links").jsonList()).isEmpty();
		assertThat(this.olivia.delete("/api/households/" + this.home + "/kiosk-links/" + linkId).status()).isEqualTo(404);
	}

	@Test
	void aKioskMayChangeOnlyWhatBothItsLinkAndTheShareAllow() {
		TestApi viewOnly = pair(link("Hallway", "READ"));
		TestApi readWrite = pair(link("Kitchen", "WRITE"));

		// A view-only link: nothing is changeable, whatever is shared for changing.
		assertThat(named(viewOnly.get("/api/kiosk/events" + DECEMBER), "Dentist")).containsEntry("canWrite", false);
		assertThat(named(viewOnly.get("/api/kiosk/events" + DECEMBER), "Term ends")).containsEntry("canWrite", false);
		// A view-and-change link: changeable only where the calendar was shared for changing.
		assertThat(named(readWrite.get("/api/kiosk/events" + DECEMBER), "Dentist")).containsEntry("canWrite", true);
		assertThat(named(readWrite.get("/api/kiosk/events" + DECEMBER), "Term ends")).containsEntry("canWrite", false);

		share(this.personal, "READ");
		assertThat(named(readWrite.get("/api/kiosk/events" + DECEMBER), "Dentist")).containsEntry("canWrite", false);
	}

	@Test
	void aKioskShowsTheFamilyViewAsConfiguredAndNothingUnshared() {
		TestApi kiosk = pair(link("Kitchen", "READ"));
		this.olivia.put(view(""), Map.of("shown", Map.of(this.school, false)));
		assertThat(summaries(kiosk.get("/api/kiosk/events" + DECEMBER))).contains("Dentist").doesNotContain("Term ends");

		this.olivia.delete("/api/calendars/" + this.personal + "/shares/" + this.home);
		assertThat(summaries(kiosk.get("/api/kiosk/events" + DECEMBER))).isEmpty();
		assertThat(calendars(kiosk.get("/api/kiosk/view"))).containsExactly("School:READ:false");
	}

	// ---- Live updates

	@Test
	void aKioskIsToldWhenSomethingItShowsChanges() throws Exception {
		TestApi kiosk = pair(link("Kitchen", "READ"));
		BlockingQueue<String> events = kiosk.stream("/api/kiosk/stream");
		assertThat(next(events)).isEqualTo("connected");

		// An event edited in Hearth.
		Map<String, Object> input = new HashMap<>(Map.of("summary", "Dentist (moved)", "allDay", false, "start",
				"2026-12-14T11:00", "end", "2026-12-14T11:30", "timeZone", "Europe/Paris"));
		assertThat(this.olivia.put("/api/calendars/" + this.personal + "/events/dentist", input).status()).isEqualTo(204);
		assertThat(next(events)).isEqualTo("changed");
		events.clear();

		// A change made at Google, picked up by a refresh.
		google.event("olivia@example.org", Map.of("id", "party", "summary", "Party", "start",
				Map.of("date", "2026-12-31"), "end", Map.of("date", "2027-01-01")));
		refresh(this.olivia, this.connection);
		assertThat(next(events)).isEqualTo("changed");
		events.clear();

		// The family view reconfigured, and a share changed.
		this.olivia.put(view(""), Map.of("colourBy", "PERSON"));
		assertThat(next(events)).isEqualTo("changed");
		events.clear();
		share(this.school, "READ");
		assertThat(next(events)).isEqualTo("changed");
		events.clear();

		// Things the household cannot see say nothing.
		String other = (String) this.mia.post("/api/households", Map.of("name", "Elsewhere")).get("id");
		this.mia.put("/api/households/" + other + "/view", Map.of("colourBy", "PERSON"));
		assertThat(events.poll(1, TimeUnit.SECONDS)).isIn(null, "ping");
	}

	@Test
	void aRevokedKiosksConnectionIsClosedAndAWaitingOneIsToldWhenApproved() throws Exception {
		String token = link("Kitchen", "READ");
		TestApi first = pair(token);
		TestApi second = pair(token);
		BlockingQueue<String> waiting = second.stream("/api/kiosk/stream");
		assertThat(next(waiting)).isEqualTo("connected");
		String secondId = (String) devices().get(1).get("id");
		this.olivia.post("/api/households/" + this.home + "/kiosk-devices/" + secondId + "/approval", null);
		assertThat(next(waiting)).isEqualTo("changed");

		BlockingQueue<String> events = first.stream("/api/kiosk/stream");
		assertThat(next(events)).isEqualTo("connected");
		this.olivia.delete("/api/households/" + this.home + "/kiosk-devices/" + devices().get(0).get("id"));
		assertThat(next(events)).isEqualTo("revoked");
		assertThat(next(events)).isEqualTo("closed");
		assertThat(browser().stream("/api/kiosk/stream").poll(10, TimeUnit.SECONDS)).isEqualTo("status:401");
	}

	@Test
	void deletingTheHouseholdRemovesItsKiosks() {
		TestApi kiosk = pair(link("Kitchen", "READ"));
		this.olivia.delete("/api/households/" + this.home);
		assertThat(kiosk.get("/api/kiosk/state").status()).isEqualTo(401);
		assertThat(this.jdbc.queryForObject("select count(*) from kiosk_device", Integer.class)).isZero();
	}

}
